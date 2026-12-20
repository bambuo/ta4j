/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.serialization;

import java.io.IOException;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.indicators.orderbook.OrderBookIndicator;
import org.ta4j.core.named.NamedAssetKind;
import org.ta4j.core.named.NamedAssetRegistry;
import org.ta4j.core.num.Num;

/**
 * 将 {@link Indicator} 实例序列化为和反序列化为结构化的 {@link ComponentDescriptor} 载荷。
 *
 * <p>
 * <b>安全考虑事项：</b>
 * </p>
 * <ul>
 * <li>广泛使用反射机制；可能需要适当的安全权限或模块打开指令。</li>
 * <li>仅实例化来自 {@code org.ta4j.core.indicators} 包中的类</li>
 * <li>应从可信来源进行反序列化操作，这一过程应在应用程序级别进行验证。</li>
 * </ul>
 *
 * @since 0.19
 */

public final class IndicatorSerialization {

    /**
     * 将数字参数转换为最长的纯十进制形式；较大数量级的数据仍保持科学表示形式。
     */
    private static final int MAX_PLAIN_DECIMAL_DIGITS = 1_000;

    private static final Logger log = LoggerFactory.getLogger(IndicatorSerialization.class);
    private static final String INDICATOR_PACKAGE = "org.ta4j.core.indicators";
    private static final String PACKAGE_PATH = INDICATOR_PACKAGE.replace('.', '/');
    private static final ConcurrentMap<String, List<Class<?>>> INDICATOR_TYPES = new ConcurrentHashMap<>();
    private static final Object INDICATOR_TYPES_LOCK = new Object();
    private static final Set<String> IGNORED_CHILD_INDICATORS = Set.of();

    private static final Set<String> IGNORED_CHILD_FIELDS = Set.of();
    private static final Object NO_PARAMETER_VALUE = new Object();

    private IndicatorSerialization() {
    }

    /**
     * 将 {@link Indicator} 序列化为 JSON 格式的数据。
     *
     * @param indicator 指标实例
     * @return JSON 表示形式
     * @throws IndicatorSerializationException 如果序列化因反射错误、类加载问题或 JSON 生成问题而失败，请处理。
     */
    public static String toJson(Indicator<?> indicator) {
        try {
            return ComponentSerialization.toJson(describe(indicator));
        } catch (RuntimeException e) {
            if (e instanceof IndicatorSerializationException) {
                throw e;
            }
            throw new IndicatorSerializationException(
                    "Failed to serialize indicator to JSON: " + indicator.getClass().getName(), e);
        }
    }

    /**
     * 将 {@link Indicator} 转换为 {@link ComponentDescriptor} 的层次结构。
     *
     * @param indicator 指标实例
     * @return 描述符代表指标。
     * @throws IndicatorSerializationException 如果由于反射错误、类加载问题或循环引用问题导致描述符创建失败，请继续处理。
     */
    public static ComponentDescriptor describe(Indicator<?> indicator) {
        if (indicator == null) {
            throw new IndicatorSerializationException("Indicator cannot be null");
        }
        try {
            IdentityHashMap<Indicator<?>, ComponentDescriptor> visited = new IdentityHashMap<>();
            return describe(indicator, visited);
        } catch (RuntimeException e) {
            if (e instanceof IndicatorSerializationException) {
                throw e;
            }
            throw new IndicatorSerializationException(
                    "Failed to create descriptor for indicator: " + indicator.getClass().getName(), e);
        }
    }

    /**
     * 从 JSON 负载中重建指标。
     *
     * @param series 要附加到指标中的 K 线序列
     * @param json   {@link #toJson(Indicator)} 生成的 JSON 表示形式
     * @return 重建的指标
     * @throws IndicatorSerializationException 如果由于无效的
     *                                         JSON、未知的指标类型、缺少参数、实例化失败或类加载问题导致反序列化失败，请处理。
     */
    public static Indicator<?> fromJson(BarSeries series, String json) {
        try {
            ComponentDescriptor descriptor = ComponentSerialization.parse(json);
            return fromDescriptor(series, descriptor);
        } catch (RuntimeException e) {
            if (e instanceof IndicatorSerializationException) {
                throw e;
            }
            throw new IndicatorSerializationException("Failed to deserialize indicator from JSON", e);
        }
    }

    /**
     * 当默认注册表识别到某个描述符时，将指标以简洁的命名简式表达形式呈现。
     *
     * @param indicator 指标实例
     * @return 简洁表达
     * @throws IllegalArgumentException 如果无简写绑定可以表示该指标
     * @since 0.23.1
     */
    public static String toExpression(Indicator<?> indicator) {
        return toExpression(indicator, NamedAssetRegistry.defaultRegistry());
    }

    /**
     * 当提供的注册表识别到某个描述符时，将指标以简洁的命名简式表达形式呈现。
     *
     * @param indicator 指标实例
     * @param registry  命名资产注册表
     * @return 简洁表达
     * @throws IllegalArgumentException 如果无简写绑定可以表示该指标
     * @since 0.23.1
     */
    public static String toExpression(Indicator<?> indicator, NamedAssetRegistry registry) {
        Objects.requireNonNull(registry, "registry");
        ComponentDescriptor descriptor = describe(indicator);
        return registry.toExpression(NamedAssetKind.INDICATOR, descriptor)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No named indicator shorthand registered for descriptor: " + descriptor));
    }

    /**
     * 使用默认注册表，从名为“简写”的简略表达中重建一个指标。
     *
     * @param series     要附加到指标中的 K 线序列
     * @param expression 简写表达式
     * @return 重建的指标
     * @since 0.23.1
     */
    public static Indicator<?> fromExpression(BarSeries series, String expression) {
        return fromExpression(series, expression, NamedAssetRegistry.defaultRegistry());
    }

    /**
     * 使用提供的注册表，从简洁的命名简写表达式中重建一个指标。
     *
     * @param series     要附加到指标中的 K 线序列
     * @param expression 简写表达式
     * @param registry   命名资产注册表
     * @return 重建的指标
     * @since 0.23.1
     */
    public static Indicator<?> fromExpression(BarSeries series, String expression, NamedAssetRegistry registry) {
        Objects.requireNonNull(registry, "registry");
        ComponentDescriptor descriptor = registry.toDescriptor(NamedAssetKind.INDICATOR, expression);
        return fromDescriptor(series, descriptor);
    }

    /**
     * 从描述树中重建一个指标。
     *
     * @param series     要附加到指标中的 K 线序列
     * @param descriptor 描述该指标的描述符
     * @return 重建的指标
     * @throws IndicatorSerializationException 如果由于未知的指标类型、缺失参数、构造方法错误或类加载问题导致实例化失败，则执行此操作。
     */
    public static Indicator<?> fromDescriptor(BarSeries series, ComponentDescriptor descriptor) {
        if (series == null || descriptor == null) {
            throw new IndicatorSerializationException("Series and descriptor cannot be null");
        }
        try {
            return instantiate(series, descriptor);
        } catch (RuntimeException | LinkageError e) {
            if (e instanceof IndicatorSerializationException) {
                throw e;
            }
            throw new IndicatorSerializationException(
                    "Failed to instantiate indicator from descriptor: " + descriptor.getType(), e);
        }
    }

    private static ComponentDescriptor describe(Indicator<?> indicator,
            IdentityHashMap<Indicator<?>, ComponentDescriptor> visited) {
        if (indicator instanceof OrderBookIndicator) {
            throw new IndicatorSerializationException(
                    "OrderBookIndicator requires an explicitly bound external history; configuration serialization is unsupported");
        }
        ComponentDescriptor cached = visited.get(indicator);
        if (cached != null) {
            return cached;
        }

        // 首先提取类型和参数
        String type = indicator.getClass().getSimpleName();
        // 对称门：如果读取端无法解析此类指标（org.ta4j.core.indicators 之外的第一方指标、第三方或匿名指标类），则写入时失败
        Class<?> resolvedType = resolveIndicatorClass(type);
        if (resolvedType == null) {
            throw new IndicatorSerializationException("Unknown indicator type: " + type);
        }
        // 一个第三方类，其简单名称与内置类型冲突，将会被写入内置类型的名称之下，并且由于错误的指标，会导致写入失败。
        if (!resolvedType.equals(indicator.getClass())) {
            throw new IndicatorSerializationException("Indicator type " + indicator.getClass().getName()
                    + " collides with the built-in simple name: " + type);
        }
        Map<String, Object> parameters = extractNumericParameters(indicator);

        // 创建一个占位符描述符，包含类型和参数（目前没有子元素），并将其插入到访问路径中，在访问路径之前进行处理，以防止在循环指标图中出现无限递归
        ComponentDescriptor.Builder placeholderBuilder = ComponentDescriptor.builder().withType(type);
        if (!parameters.isEmpty()) {
            placeholderBuilder.withParameters(parameters);
        }
        ComponentDescriptor placeholder = placeholderBuilder.build();
        visited.put(indicator, placeholder);

        // 现在处理子节点——如果我们遇到循环引用，我们会找到已访问过的占位符并返回它，从而打破循环。
        ComponentDescriptor.Builder builder = ComponentDescriptor.builder().withType(type);
        if (!parameters.isEmpty()) {
            builder.withParameters(parameters);
        }

        List<ChildView> childIndicators = extractChildIndicators(indicator);
        for (ChildView child : childIndicators) {
            ComponentDescriptor childDescriptor = describe(child.indicator(), visited);
            // 指标不使用标签——直接添加组件，无需标签。
            builder.addComponent(childDescriptor);
        }

        // 用所有子项构建最终描述符，并替换占位符
        ComponentDescriptor descriptor = builder.build();
        visited.put(indicator, descriptor);
        return descriptor;
    }

    private static Indicator<?> instantiate(BarSeries series, ComponentDescriptor descriptor) {
        Class<?> type;
        try {
            type = resolveIndicatorClass(descriptor.getType());
        } catch (RuntimeException e) {
            if (e instanceof IndicatorSerializationException) {
                throw e;
            }
            throw new IndicatorSerializationException("Failed to resolve indicator class: " + descriptor.getType(), e);
        }
        if (type == null) {
            throw new IndicatorSerializationException("Unknown indicator type: " + descriptor.getType());
        }
        if (type == OrderBookIndicator.class) {
            throw new IndicatorSerializationException(
                    "OrderBookIndicator requires an explicitly bound external history; configuration reconstruction is unsupported");
        }
        List<Indicator<?>> components = new ArrayList<>();
        for (ComponentDescriptor componentDescriptor : descriptor.getComponents()) {
            components.add(instantiate(series, componentDescriptor));
        }

        Map<String, Object> parameters = descriptor.getParameters();
        Object instance;
        try {
            instance = tryInstantiate(type, series, components, parameters);
        } catch (RuntimeException e) {
            if (e instanceof IndicatorSerializationException) {
                throw e;
            }
            throw new IndicatorSerializationException("Failed to instantiate indicator: " + type.getName(), e);
        }
        if (!(instance instanceof Indicator<?> indicator)) {
            throw new IndicatorSerializationException(
                    "Constructed type does not implement Indicator: " + type.getName());
        }
        return indicator;
    }

    private static Object tryInstantiate(Class<?> type, BarSeries series, List<Indicator<?>> components,
            Map<String, Object> parameters) {
        Constructor<?>[] constructors = type.getDeclaredConstructors();
        Arrays.sort(constructors,
                (left, right) -> Integer.compare(right.getParameterCount(), left.getParameterCount()));
        Map<String, Object> parameterValues = parameters == null ? Map.of() : new LinkedHashMap<>(parameters);
        boolean hasIndicatorConstructor = Arrays.stream(constructors)
                .filter(constructor -> !Modifier.isPrivate(constructor.getModifiers()))
                .anyMatch(IndicatorSerialization::constructorConsumesIndicators);
        InvocationPlan bestPlan = null;
        for (Constructor<?> constructor : constructors) {
            if (Modifier.isPrivate(constructor.getModifiers())) {
                continue;
            }
            Optional<InvocationPlan> plan = tryInvoke(constructor, series, components, parameterValues,
                    hasIndicatorConstructor);
            if (plan.isEmpty()) {
                continue;
            }
            InvocationPlan candidate = plan.get();
            if (bestPlan == null || isBetterMatch(candidate, bestPlan, components.size())) {
                bestPlan = candidate;
            }
        }
        if (bestPlan != null) {
            try {
                bestPlan.constructor().setAccessible(true);
            } catch (SecurityException ignored) {
                // 忽略 - 继续现有的可访问性设置
            }
            try {
                return bestPlan.constructor().newInstance(bestPlan.arguments());
            } catch (InstantiationException | IllegalAccessException | InvocationTargetException e) {
                throw new IndicatorSerializationException("Unable to instantiate indicator: " + type.getName(), e);
            }
        }
        throw new IndicatorSerializationException(
                "Unable to instantiate indicator: " + type.getName() + " - no suitable constructor found");
    }

    private static Optional<InvocationPlan> tryInvoke(Constructor<?> constructor, BarSeries series,
            List<Indicator<?>> components, Map<String, Object> parameters, boolean hasIndicatorConstructor) {
        if (components == null) {
            return Optional.empty();
        }
        Class<?>[] parameterTypes = constructor.getParameterTypes();
        Parameter[] parameterMetadata = constructor.getParameters();
        Type[] genericParameterTypes = constructor.getGenericParameterTypes();
        Object[] args = new Object[parameterTypes.length];
        int componentIndex = 0;
        int componentSpecificity = 0;
        boolean bulkConsumed = false;
        boolean constructorUsesIndicators = false;
        LinkedHashMap<String, Object> parameterPool = parameters == null ? new LinkedHashMap<>()
                : new LinkedHashMap<>(parameters);
        List<NumericParameterRequest> numericRequests = new ArrayList<>();

        for (int i = 0; i < parameterTypes.length; i++) {
            Class<?> parameterType = parameterTypes[i];
            Parameter parameter = parameterMetadata.length > i ? parameterMetadata[i] : null;
            if (BarSeries.class.isAssignableFrom(parameterType)) {
                args[i] = series;
            } else if (Indicator.class.isAssignableFrom(parameterType)) {
                constructorUsesIndicators = true;
                if (componentIndex >= components.size()) {
                    return Optional.empty();
                }
                Indicator<?> component = components.get(componentIndex++);
                if (!parameterType.isInstance(component)) {
                    return Optional.empty();
                }
                componentSpecificity += indicatorParameterSpecificity(parameterType);
                args[i] = component;
            } else if (parameterType.isArray() && Indicator.class.isAssignableFrom(parameterType.getComponentType())) {
                constructorUsesIndicators = true;
                if (bulkConsumed) {
                    return Optional.empty();
                }
                Indicator<?>[] remaining = components.subList(componentIndex, components.size())
                        .toArray(Indicator[]::new);
                for (Indicator<?> component : remaining) {
                    if (!parameterType.getComponentType().isInstance(component)) {
                        return Optional.empty();
                    }
                    componentSpecificity += indicatorParameterSpecificity(parameterType.getComponentType());
                }
                args[i] = remaining;
                componentIndex = components.size();
                bulkConsumed = true;
            } else if (List.class.isAssignableFrom(parameterType)) {
                Type genericType = i < genericParameterTypes.length ? genericParameterTypes[i] : null;
                Class<?> listElementType = getListElementType(genericType);
                if (listElementType != null && Indicator.class.isAssignableFrom(listElementType)) {
                    constructorUsesIndicators = true;
                    if (bulkConsumed) {
                        return Optional.empty();
                    }
                    List<Indicator<?>> remaining = new ArrayList<>(
                            components.subList(componentIndex, components.size()));
                    for (Indicator<?> component : remaining) {
                        if (!listElementType.isInstance(component)) {
                            return Optional.empty();
                        }
                        componentSpecificity += indicatorParameterSpecificity(listElementType);
                    }
                    args[i] = remaining;
                    componentIndex = components.size();
                    bulkConsumed = true;
                } else {
                    numericRequests.add(new NumericParameterRequest(i, parameterType, parameter));
                }
            } else {
                numericRequests.add(new NumericParameterRequest(i, parameterType, parameter));
            }
        }

        Map<Integer, Object> resolvedValues = new HashMap<>();
        for (NumericParameterRequest request : numericRequests) {
            Object value = extractNamedParameterValue(request.parameter(), parameterPool);
            if (value != NO_PARAMETER_VALUE) {
                resolvedValues.put(request.index(), value);
            }
        }

        for (NumericParameterRequest request : numericRequests) {
            if (resolvedValues.containsKey(request.index())) {
                continue;
            }
            Object value = pollNextParameterValue(parameterPool);
            if (value == NO_PARAMETER_VALUE) {
                return Optional.empty();
            }
            resolvedValues.put(request.index(), value);
        }

        for (NumericParameterRequest request : numericRequests) {
            Object value = resolvedValues.get(request.index());
            Object converted;
            try {
                converted = convertNumericValue(value, request.type(), series);
            } catch (IllegalArgumentException | ArithmeticException exception) {
                return Optional.empty();
            }
            if (converted == null) {
                return Optional.empty();
            }
            args[request.index()] = converted;
        }

        boolean hasComponents = !components.isEmpty();
        if (componentIndex != components.size()) {
            return Optional.empty();
        }
        if (hasUnconsumedConstructorParameters(parameterPool)) {
            return Optional.empty();
        }
        if (!constructorUsesIndicators && hasComponents && hasIndicatorConstructor) {
            return Optional.empty();
        }

        return Optional.of(
                new InvocationPlan(constructor, args, componentIndex, constructorUsesIndicators, componentSpecificity));
    }

    private static int indicatorParameterSpecificity(Class<?> parameterType) {
        return parameterType == Indicator.class ? 0 : 1;
    }

    private static boolean hasUnconsumedConstructorParameters(Map<String, Object> parameters) {
        if (parameters == null || parameters.isEmpty()) {
            return false;
        }
        return parameters.keySet().stream().anyMatch(parameter -> !parameter.startsWith("__enumType_"));
    }

    private static boolean constructorConsumesIndicators(Constructor<?> constructor) {
        Class<?>[] parameterTypes = constructor.getParameterTypes();
        Type[] genericTypes = constructor.getGenericParameterTypes();
        for (int i = 0; i < parameterTypes.length; i++) {
            Class<?> parameterType = parameterTypes[i];
            if (Indicator.class.isAssignableFrom(parameterType)) {
                return true;
            }
            if (parameterType.isArray() && Indicator.class.isAssignableFrom(parameterType.getComponentType())) {
                return true;
            }
            if (List.class.isAssignableFrom(parameterType)) {
                Type genericType = i < genericTypes.length ? genericTypes[i] : null;
                Class<?> elementType = getListElementType(genericType);
                if (elementType != null && Indicator.class.isAssignableFrom(elementType)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isBetterMatch(InvocationPlan candidate, InvocationPlan current, int totalComponents) {
        if (current == null) {
            return true;
        }
        boolean candidateUsesAll = totalComponents > 0 && candidate.consumedComponents() >= totalComponents;
        boolean currentUsesAll = totalComponents > 0 && current.consumedComponents() >= totalComponents;
        if (candidateUsesAll && !currentUsesAll) {
            return true;
        }
        if (currentUsesAll && !candidateUsesAll) {
            return false;
        }
        if (candidate.consumedComponents() != current.consumedComponents()) {
            return candidate.consumedComponents() > current.consumedComponents();
        }
        if (candidate.usesIndicators() && !current.usesIndicators()) {
            return true;
        }
        if (candidate.componentSpecificity() != current.componentSpecificity()) {
            return candidate.componentSpecificity() > current.componentSpecificity();
        }
        return false;
    }

    private static Class<?> getListElementType(Type genericType) {
        if (genericType instanceof ParameterizedType parameterizedType) {
            Type[] typeArguments = parameterizedType.getActualTypeArguments();
            if (typeArguments.length > 0) {
                Type elementType = typeArguments[0];
                if (elementType instanceof Class<?> clazz) {
                    return clazz;
                } else if (elementType instanceof ParameterizedType parameterizedElementType) {
                    Type rawType = parameterizedElementType.getRawType();
                    if (rawType instanceof Class<?> clazz) {
                        return clazz;
                    }
                }
            }
        }
        return null;
    }

    private static Object extractNamedParameterValue(Parameter parameter, LinkedHashMap<String, Object> parameters) {
        if (parameters == null || parameters.isEmpty() || parameter == null || !parameter.isNamePresent()) {
            return NO_PARAMETER_VALUE;
        }
        String name = parameter.getName();
        if (parameters.containsKey(name)) {
            return parameters.remove(name);
        }
        Iterator<Map.Entry<String, Object>> iterator = parameters.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Object> entry = iterator.next();
            if (entry.getKey().equalsIgnoreCase(name)) {
                iterator.remove();
                return entry.getValue();
            }
        }
        String normalizedName = normalizeName(name);
        if (normalizedName.isEmpty()) {
            return NO_PARAMETER_VALUE;
        }
        iterator = parameters.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Object> entry = iterator.next();
            String normalizedKey = normalizeName(entry.getKey());
            if (normalizedKey.startsWith(normalizedName)) {
                iterator.remove();
                return entry.getValue();
            }
        }
        return NO_PARAMETER_VALUE;
    }

    private static Object pollNextParameterValue(LinkedHashMap<String, Object> parameters) {
        if (parameters == null || parameters.isEmpty()) {
            return NO_PARAMETER_VALUE;
        }
        Iterator<Map.Entry<String, Object>> iterator = parameters.entrySet().iterator();
        if (!iterator.hasNext()) {
            return NO_PARAMETER_VALUE;
        }
        Map.Entry<String, Object> entry = iterator.next();
        iterator.remove();
        return entry.getValue();
    }

    private static String normalizeName(String name) {
        StringBuilder builder = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            if (Character.isLetterOrDigit(ch)) {
                builder.append(Character.toLowerCase(ch));
            }
        }
        return builder.toString();
    }

    private static Object convertNumericValue(Object value, Class<?> targetType, BarSeries series) {
        if (value == null) {
            return null;
        }
        if (targetType == boolean.class || targetType == Boolean.class) {
            if (value instanceof Boolean bool) {
                return bool;
            }
            if (value instanceof String string) {
                return Boolean.parseBoolean(string);
            }
            return null;
        }
        if (targetType.isArray()) {
            return convertNumericArrayValue(value, targetType, series);
        }
        if (targetType == String.class) {
            return value.toString();
        }
        if (targetType.isEnum()) {
            String name = value.toString();
            for (Object constant : targetType.getEnumConstants()) {
                if (((Enum<?>) constant).name().equals(name)) {
                    return constant;
                }
            }
            throw new IllegalArgumentException("No enum constant " + targetType.getCanonicalName() + "." + name);
        }
        if (Num.class.isAssignableFrom(targetType)) {
            BigDecimal decimal = JsonNumberConversions.parseFiniteJsonNumber(value.toString(), "numeric parameter");
            return series.numFactory().numOf(decimal.toString());
        }
        if (targetType == Object.class) {
            Object converted = JsonNumberConversions.convertJsonNumber(value, targetType);
            if (converted != null) {
                return series.numFactory().numOf(converted.toString());
            }
            return value;
        }
        return JsonNumberConversions.convertJsonNumber(value, targetType);
    }

    private static Object convertNumericArrayValue(Object value, Class<?> arrayType, BarSeries series) {
        Class<?> componentType = arrayType.getComponentType();
        List<?> elements;
        if (value instanceof List<?> list) {
            elements = list;
        } else if (value != null && value.getClass().isArray()) {
            int length = Array.getLength(value);
            List<Object> copied = new ArrayList<>(length);
            for (int i = 0; i < length; i++) {
                copied.add(Array.get(value, i));
            }
            elements = copied;
        } else {
            elements = List.of(value);
        }
        Object array = Array.newInstance(componentType, elements.size());
        for (int i = 0; i < elements.size(); i++) {
            Object converted = convertNumericValue(elements.get(i), componentType, series);
            if (converted == null) {
                return null;
            }
            Array.set(array, i, converted);
        }
        return array;
    }

    private static Map<String, Object> extractNumericParameters(Indicator<?> indicator) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        for (FieldView field : collectFields(indicator)) {
            if (!field.isNumeric()) {
                Object raw = field.value();
                if (raw instanceof Enum<?> enumValue) {
                    parameters.put(field.label(), enumValue.name());
                } else if (raw instanceof List<?> list && isNumericList(list)) {
                    parameters.put(field.label(), formatNumericList(list));
                } else if (raw != null && raw.getClass().isArray() && isNumericArray(raw)) {
                    parameters.put(field.label(), formatNumericArray(raw));
                } else if (raw instanceof List<?> list && isBooleanList(list)) {
                    parameters.put(field.label(), formatBooleanList(list));
                } else if (raw != null && raw.getClass().isArray() && isBooleanArray(raw)) {
                    parameters.put(field.label(), formatBooleanArray(raw));
                } else if (raw instanceof Boolean) {
                    parameters.put(field.label(), raw);
                }
                continue;
            }
            Object formatted = formatNumericValue(field.value());
            if (formatted != null) {
                parameters.put(field.label(), formatted);
            }
        }
        return parameters;
    }

    private static List<ChildView> extractChildIndicators(Indicator<?> indicator) {
        List<ChildView> children = new ArrayList<>();
        for (FieldView field : collectFields(indicator)) {
            if (!field.isIndicator()) {
                continue;
            }
            Object value = field.value();
            if (value instanceof Indicator<?> child && child != indicator) {
                if (!shouldIgnoreChild(child) && !shouldIgnoreChildField(field.label(), indicator)) {
                    children.add(new ChildView(field.label(), child));
                }
            } else if (value instanceof List<?> list) {
                int index = 0;
                for (Object element : list) {
                    if (element instanceof Indicator<?> child) {
                        if (!shouldIgnoreChild(child)) {
                            children.add(new ChildView(field.label() + "[" + index + "]", child));
                        }
                        index++;
                    }
                }
            } else if (value != null && value.getClass().isArray()
                    && Indicator.class.isAssignableFrom(value.getClass().getComponentType())) {
                Indicator<?>[] array = (Indicator<?>[]) value;
                for (int i = 0; i < array.length; i++) {
                    Indicator<?> child = array[i];
                    if (child != null && !shouldIgnoreChild(child)) {
                        children.add(new ChildView(field.label() + "[" + i + "]", child));
                    }
                }
            }
        }
        return children;
    }

    private static boolean shouldIgnoreChild(Indicator<?> indicator) {
        return IGNORED_CHILD_INDICATORS.contains(indicator.getClass().getName());
    }

    private static boolean shouldIgnoreChildField(String fieldName, Indicator<?> parent) {
        String fullName = parent.getClass().getName() + "$" + fieldName;
        return IGNORED_CHILD_FIELDS.contains(fullName);
    }

    private static Object formatNumericValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Num num) {
            if (Num.isNaNOrNull(num) || !Num.isFinite(num)) {
                throw new IndicatorSerializationException("Non-finite numeric parameter cannot be serialized: " + num);
            }
            return trimDecimal(num.getDelegate().toString());
        }
        if (value instanceof BigDecimal decimal) {
            return trimDecimal(decimal.toString());
        }
        if (value instanceof Double || value instanceof Float) {
            BigDecimal decimal = BigDecimal.valueOf(((Number) value).doubleValue());
            return trimDecimal(decimal.toPlainString());
        }
        if (value instanceof Number) {
            return value;
        }
        return null;
    }

    private static boolean isNumericArray(Object array) {
        int length = Array.getLength(array);
        for (int i = 0; i < length; i++) {
            Object element = Array.get(array, i);
            if (!isNumericElement(element)) {
                return false;
            }
        }
        return length > 0;
    }

    private static boolean isNumericList(List<?> list) {
        if (list.isEmpty()) {
            return false;
        }
        for (Object element : list) {
            if (!isNumericElement(element)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isNumericElement(Object value) {
        if (value == null) {
            return false;
        }
        return value instanceof Num || value instanceof Number || value instanceof String;
    }

    private static List<Object> formatNumericList(List<?> list) {
        List<Object> formatted = new ArrayList<>(list.size());
        for (Object element : list) {
            formatted.add(formatNumericValue(element));
        }
        return formatted;
    }

    private static List<Object> formatNumericArray(Object array) {
        int length = Array.getLength(array);
        List<Object> formatted = new ArrayList<>(length);
        for (int i = 0; i < length; i++) {
            formatted.add(formatNumericValue(Array.get(array, i)));
        }
        return formatted;
    }

    private static boolean isBooleanArray(Object array) {
        int length = Array.getLength(array);
        for (int i = 0; i < length; i++) {
            if (!(Array.get(array, i) instanceof Boolean)) {
                return false;
            }
        }
        return length > 0;
    }

    private static boolean isBooleanList(List<?> list) {
        if (list.isEmpty()) {
            return false;
        }
        for (Object element : list) {
            if (!(element instanceof Boolean)) {
                return false;
            }
        }
        return true;
    }

    private static List<Boolean> formatBooleanList(List<?> list) {
        List<Boolean> formatted = new ArrayList<>(list.size());
        for (Object element : list) {
            formatted.add((Boolean) element);
        }
        return formatted;
    }

    private static List<Boolean> formatBooleanArray(Object array) {
        int length = Array.getLength(array);
        List<Boolean> formatted = new ArrayList<>(length);
        for (int i = 0; i < length; i++) {
            formatted.add((Boolean) Array.get(array, i));
        }
        return formatted;
    }

    private static String trimDecimal(String value) {
        try {
            BigDecimal decimal = new BigDecimal(value);
            if (plainLength(decimal) > MAX_PLAIN_DECIMAL_DIGITS) {
                // 像 1e999999999 这样的紧凑指数将展开为十亿。
                // 保持科学式的格式，这样能准确解析出含义。
                return decimal.toString();
            }
            decimal = decimal.stripTrailingZeros();
            if (decimal.scale() < 0) {
                decimal = decimal.setScale(0);
            }
            return decimal.toPlainString();
        } catch (NumberFormatException | ArithmeticException e) {
            return value;
        }
    }

    /**
     * 数字 {@link BigDecimal#toPlainString()} 的上限，在未展开数值的情况下进行计算。
     */
    private static long plainLength(BigDecimal decimal) {
        long precision = decimal.precision();
        long scale = decimal.scale();
        return scale <= 0 ? precision - scale : Math.max(precision, scale) + 1;
    }

    private static List<FieldView> collectFields(Indicator<?> indicator) {
        List<FieldView> fields = new ArrayList<>();
        Class<?> type = indicator.getClass();
        while (type != null && type != Object.class && type != AbstractIndicator.class && type != CachedIndicator.class
                && type != RecursiveCachedIndicator.class) {
            Field[] declared = type.getDeclaredFields();
            for (Field field : declared) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()
                        || Modifier.isTransient(field.getModifiers())) {
                    continue;
                }
                field.setAccessible(true);
                try {
                    Object value = field.get(indicator);
                    fields.add(new FieldView(field.getName(), value, field.getType()));
                } catch (IllegalAccessException e) {
                    log.warn("Unable to access field '{}' in class '{}' for indicator serialization", field.getName(),
                            type.getName(), e);
                }
            }
            type = type.getSuperclass();
        }
        return fields;
    }

    private static Class<?> resolveIndicatorClass(String simpleName) {
        if (simpleName == null || simpleName.isBlank()) {
            return null;
        }
        ensureTypeCache();
        List<Class<?>> types = INDICATOR_TYPES.get(simpleName);
        if (types == null || types.isEmpty()) {
            return null;
        }
        if (types.size() > 1) {
            Class<?> preferredType = null;
            int nonDeprecatedCount = 0;
            for (Class<?> type : types) {
                if (!type.isAnnotationPresent(Deprecated.class)) {
                    nonDeprecatedCount++;
                    preferredType = type;
                }
            }
            if (nonDeprecatedCount == 1) {
                return preferredType;
            }
            throw new IndicatorSerializationException(
                    "Multiple indicator classes share the simple name: " + simpleName);
        }
        return types.getFirst();
    }

    private static void ensureTypeCache() {
        if (!INDICATOR_TYPES.isEmpty()) {
            return;
        }
        synchronized (INDICATOR_TYPES_LOCK) {
            if (!INDICATOR_TYPES.isEmpty()) {
                return;
            }
            try {
                ClassLoader loader = Thread.currentThread().getContextClassLoader();
                if (loader == null) {
                    loader = IndicatorSerialization.class.getClassLoader();
                }
                if (loader == null) {
                    throw new IndicatorSerializationException(
                            "No ClassLoader available: both Thread.currentThread().getContextClassLoader() "
                                    + "and IndicatorSerialization.class.getClassLoader() returned null. "
                                    + "Cannot initialize indicator type cache.");
                }
                Enumeration<URL> resources = loader.getResources(PACKAGE_PATH);
                while (resources.hasMoreElements()) {
                    URL resource = resources.nextElement();
                    scanResource(loader, resource);
                }
            } catch (IOException e) {
                throw new IndicatorSerializationException("Failed to scan indicator classes", e);
            }
        }
    }

    private static void scanResource(ClassLoader loader, URL resource) {
        String protocol = resource.getProtocol();
        if ("file".equals(protocol)) {
            try {
                Path root = Paths.get(resource.toURI());
                scanDirectory(loader, root, INDICATOR_PACKAGE);
            } catch (IOException | URISyntaxException e) {
                throw new IndicatorSerializationException("Failed to scan indicator directory", e);
            }
        } else if ("jar".equals(protocol)) {
            try {
                JarURLConnection connection = (JarURLConnection) resource.openConnection();
                try (JarFile jarFile = connection.getJarFile()) {
                    scanJar(loader, jarFile, PACKAGE_PATH);
                }
            } catch (IOException e) {
                throw new IndicatorSerializationException("Failed to scan indicator jar", e);
            }
        }
    }

    private static void scanDirectory(ClassLoader loader, Path root, String packageName) throws IOException {
        try (Stream<Path> paths = Files.walk(root)) {
            paths.filter(path -> Files.isRegularFile(path) && path.toString().endsWith(".class")).forEach(path -> {
                Path relative = root.relativize(path);
                String className = packageName + '.' + toClassName(relative);
                registerIfIndicator(loader, className);
            });
        }
    }

    private static void scanJar(ClassLoader loader, JarFile jarFile, String packagePath) {
        jarFile.stream()
                .filter(entry -> !entry.isDirectory() && entry.getName().startsWith(packagePath)
                        && entry.getName().endsWith(".class"))
                .forEach(entry -> {
                    String className = entry.getName().replace('/', '.').replaceAll("\\.class$", "");
                    registerIfIndicator(loader, className);
                });
    }

    private static String toClassName(Path relative) {
        String joined = relative.toString().replace('/', '.').replace('\\', '.');
        return joined.substring(0, joined.length() - ".class".length());
    }

    private static void registerIfIndicator(ClassLoader loader, String className) {
        if (className.contains("$")) {
            return;
        }
        try {
            Class<?> type = Class.forName(className, false, loader);
            if (!Indicator.class.isAssignableFrom(type) || Modifier.isAbstract(type.getModifiers())) {
                return;
            }
            INDICATOR_TYPES.compute(type.getSimpleName(), (key, existing) -> {
                List<Class<?>> list = existing == null ? new ArrayList<>() : new ArrayList<>(existing);
                list.add(type);
                return list;
            });
        } catch (ClassNotFoundException | LinkageError ignored) {
            // 忽略无法加载的类别
        }
    }

    private record FieldView(String label, Object value, Class<?> type) {

        boolean isIndicator() {
            if (value instanceof Indicator<?> || value instanceof List<?>) {
                return true;
            }
            if (value != null && value.getClass().isArray()) {
                return Indicator.class.isAssignableFrom(value.getClass().getComponentType());
            }
            return Indicator.class.isAssignableFrom(type);
        }

        boolean isNumeric() {
            if (value instanceof Num) {
                return true;
            }
            if (type.isPrimitive()) {
                return type != boolean.class && type != char.class;
            }
            return Number.class.isAssignableFrom(type) || value instanceof Number;
        }
    }

    private record ChildView(String label, Indicator<?> indicator) {
    }

    private record NumericParameterRequest(int index, Class<?> type, Parameter parameter) {
    }

    private record InvocationPlan(Constructor<?> constructor, Object[] arguments, int consumedComponents,
            boolean usesIndicators, int componentSpecificity) {
    }
}
