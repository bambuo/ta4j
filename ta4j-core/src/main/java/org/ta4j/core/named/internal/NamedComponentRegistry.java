/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.named.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.ta4j.core.BarSeries;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * {@link org.ta4j.core.rules.named.NamedRule} 和
 * {@link org.ta4j.core.strategy.named.NamedStrategy} 界面共享的注册和包扫描支持功能。
 *
 * <p>
 * 这种功能之所以是公开的，是因为这两个界面位于不同的包中。 这不是一个扩展点。通过界面来注册、查找和标记组件，而不是构建注册表。
 * </p>
 *
 * <p>
 * 每个组件族都拥有一个注册实例，该实例配置了其组件基础类型、默认要扫描的包，以及用于验证和查找错误中的消息名词。
 * 该注册表将简单类名称映射到具体的组件实现，并通过扫描类路径中的包（包括目录和 JAR 文件）来发现实现。
 * 扫描是懒惰的：默认包在首次使用时，会在注册表的初始化锁下进行一次扫描，因此并发的初始化调用会等待正在进行的扫描，而不是相互竞争。
 * </p>
 *
 * <p>
 * 注册信息需遵循以下紧凑标签规范：组件类名称必须为非空白的简单名称，不得使用下划线作为分隔符。
 * 通过扫描发现，那些未能通过验证的类别将被跳过，并会在调试日志中记录这一情况。 两个扫描到的类共享一个简单的名称，因此无法通过扫描，得到
 * {@link IllegalStateException} 的结果，因为标签可以根据类路径的顺序重新构建不同的类。
 * 失败的包裹不会增加注册次数，在下次初始化时会被重新扫描；来自成功包裹的注册记录以及明确的注册信息会被保留。
 * </p>
 *
 * @param <T> 该注册表所拥有的命名组件基础类型
 * @since 0.29.1
 */
public final class NamedComponentRegistry<T> {

    private static final Logger LOGGER = LoggerFactory.getLogger(NamedComponentRegistry.class);

    private final Class<T> componentType;
    private final String componentNoun;
    private final String facadeName;
    private final Class<?> loaderFallbackOwner;
    private final String[] defaultScanPackages;

    private final Map<String, Class<? extends T>> registry = new ConcurrentHashMap<>();
    private final Set<String> scannedPackages = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean defaultPackagesInitialized = new AtomicBoolean();
    private final Object initializationLock = new Object();

    /**
     * 为某个名为组件族的注册表创建
     *
     * @param componentType       必须扩展的组件基础类型，用于发现类
     * @param componentNoun       在验证、查找和扫描消息中使用的小写名词（例如 {@code "rule"}）
     * @param facadeName          暴露此注册表的 facade 的简单名称（例如 {@code "NamedRule"}）
     * @param loaderFallbackOwner 当线程上下文类加载器不存在时，使用其 {@link ClassLoader} 类型。
     * @param defaultScanPackages 在首次注册时使用延迟打包方式。
     * @since 0.29.1
     */
    public NamedComponentRegistry(Class<T> componentType, String componentNoun, String facadeName,
            Class<?> loaderFallbackOwner, String... defaultScanPackages) {
        this.componentType = Objects.requireNonNull(componentType, "componentType");
        this.componentNoun = Objects.requireNonNull(componentNoun, "componentNoun");
        this.facadeName = Objects.requireNonNull(facadeName, "facadeName");
        this.loaderFallbackOwner = Objects.requireNonNull(loaderFallbackOwner, "loaderFallbackOwner");
        this.defaultScanPackages = Objects.requireNonNull(defaultScanPackages, "defaultScanPackages").clone();
    }

    /**
     * 确保默认包已扫描，并注册任何发现的组件，然后扫描提供的额外包。并发初始化调用在等待正在进行的扫描完成之前不会返回。
     *
     * @param basePackages 可选的额外扫描包
     * @since 0.29.1
     */
    public void initializeRegistry(String... basePackages) {
        ensureDefaultRegistryInitialized();
        if (basePackages == null || basePackages.length == 0) {
            return;
        }
        scanPackages(basePackages);
    }

    /**
     * 注册一个命名组件实现。
     *
     * @param type 组件子类型
     * @throws IllegalArgumentException 当类型名称无法形成有效的简略标签时
     * @throws IllegalStateException    当同一个简单名称下已经注册了不同的组件时
     * @since 0.29.1
     */
    public void registerImplementation(Class<? extends T> type) {
        Objects.requireNonNull(type, "type");
        String key = buildLabel(type);
        synchronized (initializationLock) {
            checkConflict(key, registry.get(key), type);
            registry.put(key, type);
        }
    }

    private void checkConflict(String name, Class<? extends T> existing, Class<? extends T> type) {
        if (existing != null && existing != type) {
            throw new IllegalStateException("Named " + componentNoun + " already registered for simple name " + name
                    + ": " + existing.getName());
        }
    }

    /**
     * 取消注册一个已命名的组件实现。这主要用于测试。
     *
     * @param type 组件子类型需要取消注册
     * @return {@code true} 当组件被移除时，{@code false} 当同一简单名称下注册了不同的类别或不存在注册时
     * @since 0.29.1
     */
    public boolean unregisterImplementation(Class<? extends T> type) {
        Objects.requireNonNull(type, "type");
        synchronized (initializationLock) {
            return registry.remove(type.getSimpleName(), type);
        }
    }

    /**
     * 解决一个已注册的名称组件类型，首先初始化默认注册表，以便通过默认包扫描注册的组件能够在普通查找中可见。
     *
     * @param simpleName 简单类别名称
     * @return 可选参数包含已注册的类型
     * @since 0.29.1
     */
    public Optional<Class<? extends T>> lookup(String simpleName) {
        if (simpleName == null || simpleName.isBlank()) {
            return Optional.empty();
        }
        ensureDefaultRegistryInitialized();
        return Optional.ofNullable(registry.get(simpleName));
    }

    /**
     * 使用简单的类名和可选参数构建紧凑的标签。
     *
     * @param type       具体组件类型
     * @param parameters 构造方法参数以字符串形式编码。
     * @return 紧凑的组件标签
     * @throws IllegalArgumentException 当组件类型为匿名或具有空白的简单名称时，或者当组件类型或参数包含下划线作为标签分隔符时
     * @since 0.29.1
     */
    public String buildLabel(Class<? extends T> type, String... parameters) {
        Objects.requireNonNull(type, "type");
        String simpleName = type.getSimpleName();
        if (simpleName.isBlank()) {
            throw new IllegalArgumentException("Named " + componentNoun
                    + " types must have a non-blank simple name (anonymous classes are not supported): " + type);
        }
        if (simpleName.indexOf('_') >= 0) {
            throw new IllegalArgumentException(
                    "Named " + componentNoun + " class names cannot contain underscores: " + simpleName);
        }
        if (parameters == null || parameters.length == 0) {
            return simpleName;
        }
        for (int i = 0; i < parameters.length; i++) {
            String parameter = Objects.requireNonNull(parameters[i], "parameters[" + i + "]");
            if (parameter.indexOf('_') >= 0) {
                throw new IllegalArgumentException(
                        "Named " + componentNoun + " parameters cannot contain underscores: parameters[" + i + "]");
            }
        }
        return simpleName + '_' + String.join("_", parameters);
    }

    /**
     * 将紧凑的标签拆分为简单的类名和参数标记。
     *
     * @param label 序列化标签
     * @return 不可变标记列表
     * @throws IllegalArgumentException 当标签为空时
     * @since 0.29.1
     */
    public List<String> splitLabel(String label) {
        Objects.requireNonNull(label, "label");
        if (label.isBlank()) {
            throw new IllegalArgumentException("Named " + componentNoun + " label cannot be blank");
        }
        return Collections.unmodifiableList(Arrays.asList(label.split("_", -1)));
    }

    /**
     * 解析已注册的名称组件类型，或抛出描述性错误。
     *
     * @param simpleName 命名的组件为简单的类名。
     * @return 注册类型
     * @throws IllegalArgumentException 当简单名称未知时
     * @since 0.29.1
     */
    public Class<? extends T> requireRegistered(String simpleName) {
        ensureDefaultRegistryInitialized();
        return lookup(simpleName).orElseThrow(() -> new IllegalArgumentException(
                "Unknown named " + componentNoun + " '" + simpleName + "'. Ensure it is registered via " + facadeName
                        + ".registerImplementation() or initializeRegistry()."));
    }

    /**
     * 通过调用组件的 {@code (BarSeries, String...)} 构造方法，并传入标签的参数标记，从其简体标签中重建一个已注册的组件。
     *
     * @param series 该组件基于的 K 线序列
     * @param label  简洁的标签，例如 {@code RsiThresholdRule_BELOW_14_30}
     * @return 重建的组件，其标签在构造方法规范地编码其参数时等于 {@code label}
     * @throws NullPointerException     当 {@code series} 或 {@code label} 为空时
     * @throws IllegalArgumentException 当标签为空、名称指向未注册的成分，或者其参数被组件构造方法拒绝时。
     * @throws IllegalStateException    当组件没有可访问的 {@code (BarSeries, String...)}
     *                                  构造方法，或者构造方法因其他原因失败时
     * @since 0.29.1
     */
    public T fromLabel(BarSeries series, String label) {
        Objects.requireNonNull(series, "series");
        List<String> tokens = splitLabel(label);
        String simpleName = tokens.get(0);
        if (simpleName.isBlank()) {
            throw new IllegalArgumentException(
                    "Named " + componentNoun + " label is missing its class name: label='" + label + "'");
        }
        Class<? extends T> type = requireRegistered(simpleName);
        String[] parameters = tokens.subList(1, tokens.size()).toArray(String[]::new);
        Constructor<? extends T> constructor;
        try {
            constructor = type.getDeclaredConstructor(BarSeries.class, String[].class);
            constructor.setAccessible(true);
        } catch (NoSuchMethodException | RuntimeException ex) {
            throw new IllegalStateException("Named " + componentNoun
                    + " has no accessible (BarSeries, String...) constructor: " + type.getName(), ex);
        }
        try {
            return constructor.newInstance(series, parameters);
        } catch (InvocationTargetException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof IllegalArgumentException) {
                throw new IllegalArgumentException(
                        "Invalid named " + componentNoun + " label '" + label + "': " + cause.getMessage(), cause);
            }
            throw new IllegalStateException(
                    "Failed to build named " + componentNoun + " " + type.getName() + " from label '" + label + "'",
                    cause);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(
                    "Failed to build named " + componentNoun + " " + type.getName() + " from label '" + label + "'",
                    ex);
        }
    }

    /**
     * 恢复默认扫描基线：清除已扫描的包集和初始化的标志，以便下一次查找或初始化调用能够重新扫描。
     * 已注册的实现不会被移除。主要用于测试环境以及那些在注册表使用之间重新定义类路径的环境中。
     *
     * @since 0.29.1
     */
    public void resetScanState() {
        synchronized (initializationLock) {
            scannedPackages.clear();
            defaultPackagesInitialized.set(false);
        }
    }

    private void ensureDefaultRegistryInitialized() {
        if (defaultPackagesInitialized.get()) {
            return;
        }
        synchronized (initializationLock) {
            if (!defaultPackagesInitialized.get()) {
                scanPackages(defaultScanPackages);
                defaultPackagesInitialized.set(true);
            }
        }
    }

    private void scanPackages(String... basePackages) {
        if (basePackages == null || basePackages.length == 0) {
            return;
        }
        synchronized (initializationLock) {
            ClassLoader loader = detectClassLoader();
            for (String basePackage : basePackages) {
                String normalized = normalizePackage(basePackage);
                if (normalized.isEmpty() || !scannedPackages.add(normalized)) {
                    continue;
                }
                try {
                    Map<String, Class<? extends T>> discovered = new LinkedHashMap<>();
                    scanPackage(normalized, loader, discovered);
                    for (Map.Entry<String, Class<? extends T>> entry : discovered.entrySet()) {
                        checkConflict(entry.getKey(), registry.get(entry.getKey()), entry.getValue());
                    }
                    registry.putAll(discovered);
                } catch (RuntimeException ex) {
                    scannedPackages.remove(normalized);
                    throw ex;
                }
            }
        }
    }

    private ClassLoader detectClassLoader() {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        if (loader == null) {
            loader = loaderFallbackOwner.getClassLoader();
        }
        return loader;
    }

    private static String normalizePackage(String basePackage) {
        if (basePackage == null) {
            return "";
        }
        return basePackage.trim().replace('/', '.');
    }

    private void scanPackage(String basePackage, ClassLoader loader, Map<String, Class<? extends T>> discovered) {
        String path = basePackage.replace('.', '/');
        try {
            Enumeration<URL> resources = loader.getResources(path);
            while (resources.hasMoreElements()) {
                URL url = resources.nextElement();
                try {
                    String protocol = url.getProtocol();
                    if ("file".equals(protocol)) {
                        scanDirectory(basePackage, Paths.get(url.toURI()), loader, discovered);
                    } else if ("jar".equals(protocol)) {
                        scanJar(basePackage, url, loader, discovered);
                    }
                } catch (URISyntaxException ex) {
                    LOGGER.debug("Invalid URI while scanning package {}", basePackage, ex);
                } catch (IOException ex) {
                    LOGGER.debug("Failed to scan package {} from {}", basePackage, url, ex);
                }
            }
        } catch (IOException ex) {
            LOGGER.debug("Unable to enumerate resources for package {}", basePackage, ex);
        }
    }

    private void scanDirectory(String basePackage, Path directory, ClassLoader loader,
            Map<String, Class<? extends T>> discovered) throws IOException {
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(directory)) {
            stream.filter(path -> Files.isRegularFile(path) && path.getFileName().toString().endsWith(".class"))
                    .forEach(path -> {
                        String className = toClassName(basePackage, directory, path);
                        loadComponent(className, loader, discovered);
                    });
        }
    }

    private static String toClassName(String basePackage, Path root, Path file) {
        Path relative = root.relativize(file);
        String name = relative.toString().replace('/', '.').replace('\\', '.');
        if (name.endsWith(".class")) {
            name = name.substring(0, name.length() - 6);
        }
        if (name.isEmpty()) {
            return basePackage;
        }
        return basePackage + '.' + name;
    }

    private void scanJar(String basePackage, URL packageUrl, ClassLoader loader,
            Map<String, Class<? extends T>> discovered) throws IOException {
        java.net.URLConnection connection = packageUrl.openConnection();
        if (!(connection instanceof JarURLConnection jarConnection)) {
            return;
        }
        jarConnection.setUseCaches(false);
        try (JarFile jarFile = jarConnection.getJarFile()) {
            String packagePath = basePackage.replace('.', '/') + '/';
            Enumeration<JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName();
                if (!name.endsWith(".class") || !name.startsWith(packagePath)) {
                    continue;
                }
                String className = name.substring(0, name.length() - 6).replace('/', '.');
                loadComponent(className, loader, discovered);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void loadComponent(String className, ClassLoader loader, Map<String, Class<? extends T>> discovered) {
        if (className == null || className.isBlank()) {
            return;
        }
        try {
            Class<?> candidate = Class.forName(className, false, loader);
            if (candidate == componentType || candidate.isInterface()
                    || Modifier.isAbstract(candidate.getModifiers())) {
                return;
            }
            if (componentType.isAssignableFrom(candidate)) {
                Class<? extends T> type = (Class<? extends T>) candidate;
                String key = buildLabel(type);
                checkConflict(key, discovered.get(key), type);
                discovered.put(key, type);
            }
        } catch (ClassNotFoundException | LinkageError ex) {
            LOGGER.debug("Unable to inspect named {} class {}", componentNoun, className, ex);
        } catch (IllegalArgumentException ex) {
            LOGGER.debug("Skipping invalid named {} class {}", componentNoun, className, ex);
        }
    }
}
