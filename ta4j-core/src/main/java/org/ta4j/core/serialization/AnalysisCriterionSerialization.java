/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.serialization;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.named.NamedAssetKind;
import org.ta4j.core.named.NamedAssetRegistry;

/**
 * 将 {@link AnalysisCriterion} 实例序列化和反序列化，这些实例具有与指标、规则和策略所使用的相同的描述符和命名约定。
 * <p>
 * 描述符序列化是无损的——或者失败：当可以安全地映射时，包含构造方法状态，而不支持的状态化条件则会被拒绝，而不是像默认实例那样默默地输出。
 * <p>
 * <b>信任边界。</b> 描述符 {@code type} 字符串默认不可信任。 {@link #fromJson(String)} 和
 * {@link #fromDescriptor(ComponentDescriptor)} 仅构建由 ta4j 自身在
 * {@code org.ta4j.core.criteria} 包树中提供的分析指标；任何其他完全限定的类名称在初始化或构建之前都会被拒绝。
 * 简写表达式也可以构造在提供的 {@link NamedAssetRegistry} 中注册的别名所生成的类型，因为注册是 Java 代码明确做出的决定。
 * 从自己控制的数据中恢复自定义条件的调用者可以选择使用 {@link #fromTrustedJson(String)} 或
 * {@link #fromTrustedDescriptor(ComponentDescriptor)}；切勿将这些方法用于传递外部输入。
 *
 * @since 0.23.1
 */
public final class AnalysisCriterionSerialization {

    private static final String CRITERIA_PACKAGE = "org.ta4j.core.criteria";
    private static final String[] CRITERIA_PACKAGES = { CRITERIA_PACKAGE, CRITERIA_PACKAGE + ".pnl",
            CRITERIA_PACKAGE + ".drawdown", CRITERIA_PACKAGE + ".commissions", CRITERIA_PACKAGE + ".helpers",
            CRITERIA_PACKAGE + ".risk" };
    private static final Object MISSING_PARAMETER = new Object();

    private AnalysisCriterionSerialization() {
    }

    /**
     * 将分析指标序列化为规范的描述符 JSON 格式。
     *
     * @param criterion 分析指标实例
     * @return JSON 表示形式
     * @throws IllegalArgumentException 如果该分析指标具有无法安全表示的构造状态
     * @since 0.23.1
     */
    public static String toJson(AnalysisCriterion criterion) {
        return ComponentSerialization.toJson(describe(criterion));
    }

    /**
     * 将分析指标转换为描述符。
     *
     * @param criterion 分析指标实例
     * @return 描述符
     * @throws IllegalArgumentException 如果该分析指标具有无法安全表示的构造状态
     * @since 0.23.1
     */
    public static ComponentDescriptor describe(AnalysisCriterion criterion) {
        Objects.requireNonNull(criterion, "criterion");
        String type = simplifyCriterionType(criterion.getClass());
        Map<String, Object> parameters = describeParameters(criterion);
        ComponentDescriptor.Builder builder = ComponentDescriptor.builder().withType(type);
        if (!parameters.isEmpty()) {
            builder.withParameters(parameters);
        }
        return builder.build();
    }

    /**
     * 从规范的描述符 JSON 中重建 ta4j 分析指标。
     * <p>
     * JSON 被视为不可信任：只能恢复 {@code org.ta4j.core.criteria}
     * 包树中的分析指标。如需使用来自可信数据的自定义分析指标，请使用 {@link #fromTrustedJson(String)}。
     *
     * @param json JSON 负载
     * @return 重建的分析指标
     * @throws IllegalArgumentException 如果类型未知或不符合 TA4J 分析指标
     * @since 0.23.1
     */
    public static AnalysisCriterion fromJson(String json) {
        ComponentDescriptor descriptor = ComponentSerialization.parse(json);
        return fromDescriptor(descriptor);
    }

    /**
     * 从描述符中重建一个 ta4j 分析指标。
     * <p>
     * 该描述符被视为不可信任：只能恢复 {@code org.ta4j.core.criteria} 包树中的条件。如需使用来自可信数据的自定义条件，请使用
     * {@link #fromTrustedDescriptor(ComponentDescriptor)}。
     *
     * @param descriptor 描述符
     * @return 重建的分析指标
     * @throws IllegalArgumentException 如果类型未知或不符合 TA4J 分析指标
     * @throws IllegalStateException    如果某个已确定的分析指标具有不可用的依赖性
     * @since 0.23.1
     */
    public static AnalysisCriterion fromDescriptor(ComponentDescriptor descriptor) {
        return fromDescriptor(descriptor, false);
    }

    /**
     * 重建任何分析指标，包括调用者所信任的规范描述 JSON 中的自定义分析指标，这些分析指标位于 ta4j 之外。
     * <p>
     * 被命名的类被初始化，其构造方法之一被调用，包括非公共的构造方法。只需传递你自己代码生成的或能够控制的 JSON 数据；使用
     * {@link #fromJson(String)} 进行外部输入。
     *
     * @param json 可信的 JSON 负载
     * @return 重建的分析指标
     * @since 0.30.2
     */
    public static AnalysisCriterion fromTrustedJson(String json) {
        ComponentDescriptor descriptor = ComponentSerialization.parse(json);
        return fromTrustedDescriptor(descriptor);
    }

    /**
     * 从调用者所信任的描述符中重新构建任何分析指标，包括 ta4j 之外的自定义分析指标。
     * <p>
     * 被命名的类被初始化，其构造方法之一被调用，包括非公共的构造方法。只需传递你自己代码生成的或者可以控制的描述符；对于外部输入，请使用
     * {@link #fromDescriptor(ComponentDescriptor)}。
     *
     * @param descriptor 可信描述符
     * @return 重建的分析指标
     * @throws IllegalStateException 如果某个已确定的分析指标具有不可用的依赖性
     * @since 0.30.2
     */
    public static AnalysisCriterion fromTrustedDescriptor(ComponentDescriptor descriptor) {
        return fromDescriptor(descriptor, true);
    }

    private static AnalysisCriterion fromDescriptor(ComponentDescriptor descriptor, boolean trusted) {
        Objects.requireNonNull(descriptor, "descriptor");
        Class<? extends AnalysisCriterion> criterionType = resolveCriterionClass(descriptor.getType(), trusted);
        try {
            return instantiate(criterionType, descriptor);
        } catch (LinkageError ex) {
            throw new IllegalStateException("Failed to construct analysis criterion: " + criterionType.getName(), ex);
        }
    }

    /**
     * 使用默认的注册表，将分析指标表示为一个简洁的简称表达。
     *
     * @param criterion 分析指标实例
     * @return 简洁表达
     * @since 0.23.1
     */
    public static String toExpression(AnalysisCriterion criterion) {
        return toExpression(criterion, NamedAssetRegistry.defaultRegistry());
    }

    /**
     * 使用提供的注册表，将分析指标表示为一个简洁的简称表达。
     *
     * @param criterion 分析指标实例
     * @param registry  命名资产注册表
     * @return 简洁表达
     * @since 0.23.1
     */
    public static String toExpression(AnalysisCriterion criterion, NamedAssetRegistry registry) {
        Objects.requireNonNull(registry, "registry");
        ComponentDescriptor descriptor = describe(criterion);
        return registry.toExpression(NamedAssetKind.ANALYSIS_CRITERION, descriptor)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No named analysis criterion shorthand registered for descriptor: " + descriptor));
    }

    /**
     * 使用默认注册表，从名为“短式”的简略表达中重建分析指标。
     *
     * @param expression 简写表达式
     * @return 重建的分析指标
     * @since 0.23.1
     */
    public static AnalysisCriterion fromExpression(String expression) {
        return fromExpression(expression, NamedAssetRegistry.defaultRegistry());
    }

    /**
     * 根据提供的注册表，从名为“短式表达”的分析指标中重建一个分析指标。
     * <p>
     * 已注册的别名可以生成任何分析指标类型，因为注册它是由 Java 代码决定的。未注册的别名则会回退到分析指标类型名称，并被视为不受信任的，例如
     * {@link #fromJson(String)}。
     *
     * @param expression 简写表达式
     * @param registry   命名资产注册表
     * @return 重建的分析指标
     * @since 0.23.1
     */
    public static AnalysisCriterion fromExpression(String expression, NamedAssetRegistry registry) {
        Objects.requireNonNull(registry, "registry");
        ComponentDescriptor descriptor = registry.toDescriptor(NamedAssetKind.ANALYSIS_CRITERION, expression);
        return fromDescriptor(descriptor, registry.isRegistered(NamedAssetKind.ANALYSIS_CRITERION, alias(expression)));
    }

    private static String alias(String expression) {
        String trimmed = expression == null ? "" : expression.strip();
        int argumentsStart = trimmed.indexOf('(');
        return argumentsStart < 0 ? trimmed : trimmed.substring(0, argumentsStart).strip();
    }

    private static String simplifyCriterionType(Class<?> type) {
        String packageName = type.getPackageName();
        for (String candidatePackage : CRITERIA_PACKAGES) {
            if (candidatePackage.equals(packageName)) {
                return type.getSimpleName();
            }
        }
        return type.getName();
    }

    private static Map<String, Object> describeParameters(AnalysisCriterion criterion) {
        SerializableState currentState = serializableState(criterion);
        Optional<AnalysisCriterion> defaultCriterion = instantiateDefault(criterion.getClass());
        if (defaultCriterion.isPresent() && currentState.complete()
                && currentState.equals(serializableState(defaultCriterion.get()))) {
            return Map.of();
        }
        List<Constructor<?>> constructors = constructorsByParameterCount(criterion.getClass());
        for (Constructor<?> constructor : constructors) {
            if (constructor.getParameterCount() == 0) {
                continue;
            }
            Map<String, Object> currentValues = constructorParameterValues(criterion, constructor);
            if (currentValues == null) {
                continue;
            }
            if (rebuildsSerializableState(criterion.getClass(), currentValues, currentState)) {
                return currentValues;
            }
        }
        throw new IllegalArgumentException(
                "Analysis criterion state cannot be serialized safely: " + criterion.getClass().getName());
    }

    private static boolean rebuildsSerializableState(Class<? extends AnalysisCriterion> criterionType,
            Map<String, Object> parameters, SerializableState expectedState) {
        if (!expectedState.complete()) {
            return false;
        }
        try {
            ComponentDescriptor descriptor = ComponentDescriptor.builder()
                    .withType(criterionType.getName())
                    .withParameters(parameters)
                    .build();
            AnalysisCriterion rebuilt = instantiate(criterionType, descriptor);
            SerializableState rebuiltState = serializableState(rebuilt);
            return rebuiltState.complete() && expectedState.equals(rebuiltState);
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static Optional<AnalysisCriterion> instantiateDefault(Class<?> criterionType) {
        try {
            Constructor<?> constructor = criterionType.getDeclaredConstructor();
            constructor.setAccessible(true);
            return Optional.of((AnalysisCriterion) constructor.newInstance());
        } catch (NoSuchMethodException ex) {
            return Optional.empty();
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException(
                    "Failed to construct default analysis criterion: " + criterionType.getName(), ex);
        }
    }

    private static List<Constructor<?>> constructorsByParameterCount(Class<?> criterionType) {
        Constructor<?>[] constructors = criterionType.getDeclaredConstructors();
        List<Constructor<?>> orderedConstructors = new ArrayList<>(constructors.length);
        for (Constructor<?> constructor : constructors) {
            orderedConstructors.add(constructor);
        }
        orderedConstructors.sort(Comparator.comparingInt(Constructor::getParameterCount));
        return orderedConstructors;
    }

    private static Map<String, Object> constructorParameterValues(AnalysisCriterion criterion,
            Constructor<?> constructor) {
        LinkedHashMap<String, Object> values = new LinkedHashMap<>();
        java.lang.reflect.Parameter[] parameterMetadata = constructor.getParameters();
        for (int index = 0; index < constructor.getParameterCount(); index++) {
            if (parameterMetadata.length <= index || !parameterMetadata[index].isNamePresent()) {
                return null;
            }
            String parameterName = parameterMetadata[index].getName();
            Optional<Object> value = fieldValue(criterion, parameterName, new IdentityHashMap<>(), 0);
            if (value.isEmpty()) {
                value = uniqueFieldValueByType(criterion, constructor.getParameterTypes()[index]);
            }
            if (value.isEmpty()) {
                return null;
            }
            values.put(parameterName, descriptorParameterValue(value.get()));
        }
        return values;
    }

    private static Optional<Object> uniqueFieldValueByType(Object source, Class<?> parameterType) {
        List<Object> candidates = new ArrayList<>();
        collectFieldValuesByType(source, parameterType, new IdentityHashMap<>(), 0, candidates);
        if (candidates.size() == 1) {
            return Optional.of(candidates.get(0));
        }
        return Optional.empty();
    }

    private static void collectFieldValuesByType(Object source, Class<?> parameterType,
            IdentityHashMap<Object, Boolean> visited, int depth, List<Object> candidates) {
        if (source == null || visited.containsKey(source) || depth > 2) {
            return;
        }
        visited.put(source, Boolean.TRUE);
        for (Class<?> type = source.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                    continue;
                }
                Object value = readField(field, source);
                if (value != null && isDescriptorParameterValue(value)
                        && isCompatibleParameterValue(parameterType, value)) {
                    candidates.add(value);
                }
                if (value != null && shouldSearchNestedValue(value)) {
                    collectFieldValuesByType(value, parameterType, visited, depth + 1, candidates);
                }
            }
        }
    }

    private static Optional<Object> fieldValue(Object source, String name, IdentityHashMap<Object, Boolean> visited,
            int depth) {
        if (source == null || visited.containsKey(source) || depth > 2) {
            return Optional.empty();
        }
        visited.put(source, Boolean.TRUE);
        for (Class<?> type = source.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                    continue;
                }
                Object value = readField(field, source);
                if (field.getName().equals(name) && value != null && isDescriptorParameterValue(value)) {
                    return Optional.of(value);
                }
                if (value != null && shouldSearchNestedValue(value)) {
                    Optional<Object> nestedValue = fieldValue(value, name, visited, depth + 1);
                    if (nestedValue.isPresent()) {
                        return nestedValue;
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static SerializableState serializableState(Object source) {
        LinkedHashMap<String, Object> values = new LinkedHashMap<>();
        boolean complete = collectSerializableState(source, "", new IdentityHashMap<>(), 0, values);
        return new SerializableState(Map.copyOf(values), complete);
    }

    private static boolean collectSerializableState(Object source, String prefix,
            IdentityHashMap<Object, Boolean> visited, int depth, Map<String, Object> values) {
        if (source == null || visited.containsKey(source)) {
            return true;
        }
        if (depth > 2) {
            return false;
        }
        visited.put(source, Boolean.TRUE);
        boolean complete = true;
        for (Class<?> type = source.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                    continue;
                }
                Object value = readField(field, source);
                String key = prefix + field.getName();
                if (value != null && isDescriptorParameterValue(value)) {
                    values.put(key, descriptorParameterValue(value));
                } else if (value != null && shouldSearchNestedValue(value)) {
                    complete &= collectSerializableState(value, key + ".", visited, depth + 1, values);
                } else if (value != null) {
                    complete = false;
                }
            }
        }
        return complete;
    }

    private static Object readField(Field field, Object source) {
        try {
            field.setAccessible(true);
            return field.get(source);
        } catch (IllegalAccessException ex) {
            throw new IllegalStateException("Failed to read analysis criterion field: " + field.getName(), ex);
        }
    }

    private static boolean shouldSearchNestedValue(Object value) {
        Package valuePackage = value.getClass().getPackage();
        return valuePackage != null && valuePackage.getName().startsWith("org.ta4j.core")
                && !isDescriptorParameterValue(value);
    }

    private static boolean isDescriptorParameterValue(Object value) {
        return value instanceof String || value instanceof Number || value instanceof Boolean
                || value instanceof Enum<?> || value instanceof ZoneId;
    }

    private static boolean isCompatibleParameterValue(Class<?> parameterType, Object value) {
        Class<?> boxedType = boxedType(parameterType);
        if (boxedType.isInstance(value)) {
            return true;
        }
        if (boxedType == String.class) {
            return value instanceof String;
        }
        if (Number.class.isAssignableFrom(boxedType)) {
            return value instanceof Number;
        }
        if (boxedType.isEnum()) {
            return value instanceof Enum<?> enumValue && boxedType.isInstance(enumValue);
        }
        return boxedType == ZoneId.class && value instanceof ZoneId;
    }

    private static Class<?> boxedType(Class<?> type) {
        if (!type.isPrimitive()) {
            return type;
        }
        if (type == boolean.class) {
            return Boolean.class;
        }
        if (type == int.class) {
            return Integer.class;
        }
        if (type == long.class) {
            return Long.class;
        }
        if (type == double.class) {
            return Double.class;
        }
        if (type == float.class) {
            return Float.class;
        }
        if (type == short.class) {
            return Short.class;
        }
        if (type == byte.class) {
            return Byte.class;
        }
        if (type == char.class) {
            return Character.class;
        }
        return type;
    }

    private static Object descriptorParameterValue(Object value) {
        if (value instanceof Enum<?> enumValue) {
            return enumValue.name();
        }
        if (value instanceof ZoneId zoneId) {
            return zoneId.getId();
        }
        return value;
    }

    private static Class<? extends AnalysisCriterion> resolveCriterionClass(String type, boolean trusted) {
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("Analysis criterion descriptor missing type");
        }
        Class<? extends AnalysisCriterion> criterionType;
        if (trusted) {
            criterionType = ComponentDescriptor.resolveSubtype(type, AnalysisCriterion.class, CRITERIA_PACKAGES);
        } else if (type.indexOf('.') < 0) {
            // 简单名称仅在 ta4j 的分析指标包中解析，永远不会在默认包中解析。
            criterionType = null;
            for (int i = 0; criterionType == null && i < CRITERIA_PACKAGES.length; i++) {
                criterionType = ComponentDescriptor.resolveSubtype(CRITERIA_PACKAGES[i] + '.' + type,
                        AnalysisCriterion.class);
            }
        } else {
            // 在类加载之前，会检查不可信任的完全限定名称，因此被拒绝的类永远不会被初始化或构造。
            criterionType = type.startsWith(CRITERIA_PACKAGE + '.')
                    ? ComponentDescriptor.resolveSubtype(type, AnalysisCriterion.class)
                    : null;
        }
        if (criterionType == null) {
            throw new IllegalArgumentException("Unknown analysis criterion type: " + type);
        }
        return criterionType;
    }

    private static AnalysisCriterion instantiate(Class<? extends AnalysisCriterion> criterionType,
            ComponentDescriptor descriptor) {
        initializeCriterionClass(criterionType);
        List<Constructor<?>> orderedConstructors = constructorsByParameterCount(criterionType);
        orderedConstructors.sort((left, right) -> Integer.compare(right.getParameterCount(), left.getParameterCount()));
        for (Constructor<?> constructor : orderedConstructors) {
            Object[] arguments = matchConstructor(constructor, descriptor.getParameters());
            if (arguments == null) {
                continue;
            }
            try {
                constructor.setAccessible(true);
                Object instance = constructor.newInstance(arguments);
                return (AnalysisCriterion) instance;
            } catch (InstantiationException | IllegalAccessException | InvocationTargetException ex) {
                throw new IllegalStateException("Failed to construct analysis criterion: " + criterionType.getName(),
                        ex);
            }
        }
        throw new IllegalArgumentException(
                "No compatible constructor found for analysis criterion: " + criterionType.getName());
    }

    private static void initializeCriterionClass(Class<? extends AnalysisCriterion> criterionType) {
        try {
            Class.forName(criterionType.getName(), true, criterionType.getClassLoader());
        } catch (ClassNotFoundException | LinkageError ex) {
            throw new IllegalStateException("Failed to initialize analysis criterion: " + criterionType.getName(), ex);
        }
    }

    private static Object[] matchConstructor(Constructor<?> constructor, Map<String, Object> parameters) {
        Map<String, Object> remaining = parameters == null ? Map.of() : new LinkedHashMap<>(parameters);
        if (constructor.getParameterCount() != remaining.size()) {
            return null;
        }
        Object[] arguments = new Object[constructor.getParameterCount()];
        java.lang.reflect.Parameter[] parameterMetadata = constructor.getParameters();
        for (int index = 0; index < constructor.getParameterCount(); index++) {
            Class<?> parameterType = constructor.getParameterTypes()[index];
            Object rawValue = pollParameterValue(remaining, parameterMetadata, index);
            if (rawValue == MISSING_PARAMETER) {
                return null;
            }
            Object converted = convertValue(rawValue, parameterType);
            if (converted == null && rawValue != null) {
                return null;
            }
            arguments[index] = converted;
        }
        return remaining.isEmpty() ? arguments : null;
    }

    private static Object pollParameterValue(Map<String, Object> remaining,
            java.lang.reflect.Parameter[] parameterMetadata, int index) {
        if (remaining.isEmpty()) {
            return MISSING_PARAMETER;
        }
        if (parameterMetadata.length > index && parameterMetadata[index].isNamePresent()) {
            String parameterName = parameterMetadata[index].getName();
            if (remaining.containsKey(parameterName)) {
                return remaining.remove(parameterName);
            }
            return MISSING_PARAMETER;
        }
        String fallbackName = "arg" + index;
        if (remaining.containsKey(fallbackName)) {
            return remaining.remove(fallbackName);
        }
        String firstKey = remaining.keySet().iterator().next();
        return remaining.remove(firstKey);
    }

    private static Object convertValue(Object value, Class<?> targetType) {
        if (value == null) {
            return null;
        }
        if (targetType.isInstance(value)) {
            return value;
        }
        if (targetType == String.class) {
            return value.toString();
        }
        if (targetType == boolean.class || targetType == Boolean.class) {
            String text = value.toString();
            if ("true".equalsIgnoreCase(text) || "false".equalsIgnoreCase(text)) {
                return Boolean.parseBoolean(text);
            }
            return null;
        }
        if (targetType.isEnum()) {
            return enumValue(targetType, value);
        }
        if (targetType == ZoneId.class) {
            return ZoneId.of(value.toString());
        }
        return JsonNumberConversions.convertJsonNumber(value, targetType);
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static Object enumValue(Class<?> targetType, Object value) {
        return Enum.valueOf((Class<? extends Enum>) targetType, value.toString());
    }

    private record SerializableState(Map<String, Object> values, boolean complete) {
    }
}
