/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.serialization;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.Rule;
import org.ta4j.core.named.NamedAssetKind;
import org.ta4j.core.named.NamedAssetRegistry;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.helpers.CrossIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.rules.helper.ChainLink;
import org.ta4j.core.rules.named.NamedRule;

import java.lang.reflect.*;
import java.util.*;

/**
 * 将 {@link Rule} 实例序列化为和反序列化为结构化的 {@link ComponentDescriptor} 载荷。
 *
 * <p>
 * 该实现执行了基于内省的最佳效果反射，以捕获用于构建规则的结构参数。
 * 只有那些能够保留对构造方法参数引用的规则类（无论是直接引用还是通过嵌套的帮助类）才能被重构。
 * 那些将输入数据快速转换为衍生指标的规则，而不保留原始构造方法的参数，可能无法得到完全的支持。
 *
 * <p>
 * <b>Trust boundary.</b> 描述符默认不受信任：
 * {@link #fromDescriptor(BarSeries, ComponentDescriptor)} 仅构建由 ta4j
 * 传输的规则（{@code org.ta4j.core}
 * 以下的类型），在类名称加载之前会拒绝其他完全限定的类名称，并且仅会推断公共构造方法。对于由你自己代码控制的自定义规则，应使用
 * {@link #fromTrustedDescriptor(BarSeries, ComponentDescriptor)}。
 *
 * @since 0.19
 */
public final class RuleSerialization {

    private static final String RULE_PACKAGE = "org.ta4j.core.rules";
    /** 以简单名称记录并报告的类型为包。 */
    private static final Set<String> SIMPLE_NAME_PACKAGES = Set.of("org.ta4j.core", RULE_PACKAGE,
            "org.ta4j.core.indicators", "org.ta4j.core.num", "java.lang");
    private static final String RULE_ARRAY_PREFIX = "__ruleArray_";

    private RuleSerialization() {
    }

    /**
     * 检查某个规则是否支持序列化和反序列化。
     * <p>
     * 该方法试图找到规则的支持构造方法签名。如果可以匹配到构造方法，则支持序列化。否则，规则无法被序列化，尝试序列化将会抛出
     * {@link RuleSerializationException} 错误。
     *
     * @param rule 检查规则
     * @return {@code true}：如果规则支持序列化；{@code false}：否则
     * @throws NullPointerException 如果规则为空
     */
    public static boolean isSerializationSupported(Rule rule) {
        Objects.requireNonNull(rule, "rule");
        return ConstructorMatch.locate(rule) != null;
    }

    /**
     * 简化常见类型的类名称，以减少 JSON 文件的大小。规则、指标以及常见的 java.lang 类型都使用简单的名称。
     *
     * @param clazz 简化类。
     * @return 如果不是常见的类型，则使用简化的类名或完全限定的名称。
     */
    private static String simplifyClassName(Class<?> clazz) {
        if (clazz.isPrimitive() || clazz.isArray() && clazz.getComponentType().isPrimitive()) {
            return clazz.getName();
        }
        return SIMPLE_NAME_PACKAGES.contains(clazz.getPackageName()) ? clazz.getSimpleName() : clazz.getName();
    }

    /**
     * 将 {@link Rule} 转换为 {@link ComponentDescriptor} 的层次结构
     *
     * @param rule 规则实例
     * @return 描述规则的描述符
     * @throws RuleSerializationException 如果规则不支持序列化。在调用此方法之前，请使用
     *                                    {@link #isSerializationSupported(Rule)}
     *                                    检查支持情况。
     * @throws NullPointerException       如果规则为空
     */
    public static ComponentDescriptor describe(Rule rule) {
        Objects.requireNonNull(rule, "rule");
        return describe(rule, new IdentityHashMap<>());
    }

    /**
     * 当默认注册表识别到该描述符时，将规则以简洁的命名简写形式呈现。
     *
     * @param rule 规则实例
     * @return 简洁表达
     * @throws IllegalArgumentException 如果没有简写绑定能够表示该规则
     * @since 0.23.1
     */
    public static String toExpression(Rule rule) {
        return toExpression(rule, NamedAssetRegistry.defaultRegistry());
    }

    /**
     * 当提供的注册表识别其描述符时，将规则以简洁的命名简写形式呈现。
     *
     * @param rule     规则实例
     * @param registry 命名资产注册表
     * @return 简洁表达
     * @throws IllegalArgumentException 如果没有简写绑定能够表示该规则
     * @since 0.23.1
     */
    public static String toExpression(Rule rule, NamedAssetRegistry registry) {
        Objects.requireNonNull(registry, "registry");
        ComponentDescriptor descriptor = describe(rule);
        return registry.toExpression(NamedAssetKind.RULE, descriptor)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No named rule shorthand registered for descriptor: " + descriptor));
    }

    /**
     * 使用默认注册表，从名为简写的表达式重建一条规则。
     *
     * @param series     用于指标构建的 K 线序列
     * @param expression 简写表达式
     * @return 重构规则
     * @since 0.23.1
     */
    public static Rule fromExpression(BarSeries series, String expression) {
        return fromExpression(series, expression, NamedAssetRegistry.defaultRegistry());
    }

    /**
     * 使用提供的注册表，从简洁的简写表达式构建规则。
     *
     * @param series     用于指标构建的 K 线序列
     * @param expression 简写表达式
     * @param registry   命名资产注册表
     * @return 重构规则
     * @since 0.23.1
     */
    public static Rule fromExpression(BarSeries series, String expression, NamedAssetRegistry registry) {
        Objects.requireNonNull(registry, "registry");
        ComponentDescriptor descriptor = registry.toDescriptor(NamedAssetKind.RULE, expression);
        return fromDescriptor(series, descriptor);
    }

    private static ComponentDescriptor describe(Rule rule, IdentityHashMap<Rule, ComponentDescriptor> visited) {
        ComponentDescriptor cached = visited.get(rule);
        if (cached != null) {
            return cached;
        }

        ConstructorMatch match = ConstructorMatch.locate(rule);
        if (match == null) {
            String ruleClassName = rule.getClass().getSimpleName();
            String message = String.format(
                    "Rule '%s' does not support serialization. Serialization support has not yet been implemented for this rule type. "
                            + "See the TODO comment in the %s class for implementation details. "
                            + "Use RuleSerialization.isSerializationSupported(rule) to check if a rule supports serialization before attempting to serialize it.",
                    ruleClassName, ruleClassName);
            throw new RuleSerializationException(message);
        }

        Class<?> ruleClass = rule.getClass();
        String typeName = ruleClass.getPackageName().equals("org.ta4j.core.rules") ? ruleClass.getSimpleName()
                : ruleClass.getName();
        ComponentDescriptor.Builder builder = ComponentDescriptor.builder().withType(typeName);

        Map<String, Object> parameters = new LinkedHashMap<>();
        List<ComponentDescriptor> components = new ArrayList<>();

        ArgumentContext context = new ArgumentContext(parameters, components, visited);
        for (Argument argument : match.arguments) {
            argument.serialize(context);
        }

        // 序列化组件和参数；反序列化时从这些参数中推断出构造方法的签名
        if (!parameters.isEmpty()) {
            builder.withParameters(parameters);
        }
        for (ComponentDescriptor component : components) {
            builder.addComponent(component);
        }

        ComponentDescriptor descriptor = builder.build();

        boolean hasCustomName = false;
        String customName = null;
        if (rule instanceof org.ta4j.core.rules.AbstractRule abstractRule) {
            hasCustomName = abstractRule.hasCustomName();
            if (hasCustomName) {
                customName = abstractRule.getName();
            }
        } else {
            String currentName = rule.getName();
            if (currentName != null && !currentName.isBlank() && !currentName.equals(rule.getClass().getSimpleName())) {
                hasCustomName = true;
                customName = currentName;
            }
        }

        if (hasCustomName && customName != null) {
            Map<String, Object> params = new LinkedHashMap<>(descriptor.getParameters());
            params.put("__customName", customName);
            builder.withParameters(params);
            if (descriptor.getLabel() == null) {
                builder.withLabel(customName);
            }
            descriptor = builder.build();
        }

        visited.put(rule, descriptor);
        return descriptor;
    }

    /**
     * 从描述符树中重建规则。
     *
     * @param series     用于 {@link Num} 重建和指标生成器的系列数据
     * @param descriptor 描述规则的描述符
     * @return 重构规则
     * @throws RuleSerializationException      如果规则类型不支持反序列化（例如，找不到匹配的构造方法）
     * @throws IllegalStateException           如果构建失败，包括解析类型中不可用的依赖项或嵌套规则
     * @throws IndicatorSerializationException 如果嵌套指标无法重建，因为其某个依赖项不可用
     * @throws NullPointerException            如果系列或描述符为空
     */
    public static Rule fromDescriptor(BarSeries series, ComponentDescriptor descriptor) {
        return fromDescriptor(series, descriptor, null);
    }

    /**
     * 从描述树中重建任何规则，包括 ta4j 之外的自定义规则，该描述树由调用者信任。
     * <p>
     * 命名类被初始化，包括非公共构造方法的构造方法被调用，用于此规则以及每一个嵌套规则和策略组件。 仅传递您的代码生成或能够控制的描述符；使用
     * {@link #fromDescriptor(BarSeries, ComponentDescriptor)} 表示外部输入。
     *
     * @param series     用于 {@link Num} 重建和指标生成器的系列数据
     * @param descriptor 描述规则的可信描述符
     * @return 重构规则
     * @throws NullPointerException 如果系列或描述符为空
     * @since 0.30.2
     */
    public static Rule fromTrustedDescriptor(BarSeries series, ComponentDescriptor descriptor) {
        return DescriptorTrust.trusted(() -> fromDescriptor(series, descriptor, null));
    }

    /**
     * 从描述符树中重建规则，可选地提供父上下文以解析策略级别的组件。
     *
     * @param series        用于 {@link Num} 重建和指标生成器的系列数据
     * @param descriptor    描述规则的描述符
     * @param parentContext 用于解析共享组件的可选父上下文
     * @return 重构规则
     * @throws RuleSerializationException      如果规则类型不支持反序列化（例如，找不到匹配的构造方法）
     * @throws IllegalStateException           如果构建失败，包括解析类型中不可用的依赖项或嵌套规则
     * @throws IndicatorSerializationException 如果嵌套指标无法重建，因为其某个依赖项不可用
     * @throws NullPointerException            如果系列或描述符为空
     */
    public static Rule fromDescriptor(BarSeries series, ComponentDescriptor descriptor,
            ReconstructionContext parentContext) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(descriptor, "descriptor");

        String type = descriptor.getType();
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("Rule descriptor missing type: " + descriptor);
        }

        Class<? extends Rule> ruleType = resolveRuleType(type);

        try {
            // 从子项和参数中推断出构造方法的签名。
            ReconstructionContext context = new ReconstructionContext(series, descriptor, parentContext);
            DeserializationMatch match = inferConstructor(ruleType, descriptor, context);

            try {
                match.constructor.setAccessible(true);
            } catch (SecurityException ex) {
                // SecurityManager 可能防止可访问性的更改。
                // 在不改变可访问性的情况下继续——如果构造方法已经存在
                // 如果 accessible 为 newInstance，则操作会成功；否则会抛出 IllegalAccessException，该异常会在下面被捕获。
            }
            Rule rule = match.constructor.newInstance(match.arguments);

            // 如果存在，则恢复自定义名称。自定义名称可以存储为：
            // 1. 标签（用于顶级规则）
            // 2. "__customName"参数（用于子规则，其中 label 用于表示标签）
            // 匹配)
            String customName = null;
            Map<String, Object> params = descriptor.getParameters();
            if (params.containsKey("__customName")) {
                customName = String.valueOf(params.get("__customName"));
            } else {
                String label = descriptor.getLabel();
                if (label != null && !isSimpleIdentifier(label)) {
                    // 标签不是一个简单的标识符，因此可能是一个自定义名称。
                    customName = label;
                }
            }

            if (customName != null) {
                rule.setName(customName);
            }

            return rule;
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException | LinkageError ex) {
            throw new IllegalStateException("Failed to construct rule: " + ruleType.getName(), ex);
        }
    }

    /**
     * 解决了一个描述符规则类型，但没有初始化非规则类。缺少一个类，以及一个未实现 {@link Rule}
     * 的类，都会导致同样的错误，因此描述符输入无法探测类路径。
     *
     * @param type 在 {@code org.ta4j.core.rules} 中，完全合格的名称或简单名称
     * @return 已解决的规则类型
     * @throws IllegalArgumentException 如果不存在匹配的 {@link Rule} 类型
     */
    static Class<? extends Rule> resolveRuleType(String type) {
        Class<? extends Rule> ruleType = DescriptorTrust.resolve(type, Rule.class, RULE_PACKAGE);
        if (ruleType == null) {
            ruleType = registeredNamedRule(type);
        }
        if (ruleType == null) {
            throw new IllegalArgumentException("Unknown rule type: " + type);
        }
        return ruleType;
    }

    /**
     * 返回在描述符名称下注册的 {@link NamedRule} 类型。 注册是通过应用程序代码进行的明确选择，类似于已注册的
     * {@link NamedAssetRegistry} 别名，因此即使注册的规则位于 ta4j 之外或不是公开的，也能从不可信的描述符中恢复出来。
     *
     * @param type 描述符类型名称，简单或完全限定
     * @return 注册的类型，或者如果无匹配项，则使用 {@code null}
     */
    private static Class<? extends Rule> registeredNamedRule(String type) {
        // 嵌套类型以二进制名称描述，但注册时使用简单名称。而简单名称本身可能包含'$'，因此会尝试每个'$'边界。
        String candidate = type.substring(type.lastIndexOf('.') + 1);
        while (true) {
            if (!candidate.isEmpty()) {
                Class<? extends NamedRule> registered = NamedRule.lookup(candidate)
                        .filter(match -> match.getName().equals(type) || match.getSimpleName().equals(type))
                        .orElse(null);
                if (registered != null) {
                    return registered;
                }
            }
            int boundary = candidate.indexOf('$');
            if (boundary < 0) {
                return null;
            }
            candidate = candidate.substring(boundary + 1);
        }
    }

    private static boolean isRegisteredNamedRule(Class<? extends Rule> ruleType) {
        return NamedRule.lookup(ruleType.getSimpleName()).orElse(null) == ruleType;
    }

    private static final class DeserializationMatch {
        final Constructor<? extends Rule> constructor;
        final Object[] arguments;
        final Class<?>[] parameterTypes;

        DeserializationMatch(Constructor<? extends Rule> constructor, Object[] arguments, Class<?>[] parameterTypes) {
            this.constructor = constructor;
            this.arguments = arguments;
            this.parameterTypes = parameterTypes;
        }
    }

    /**
     * 从组件和参数中推断出构造方法的签名。将组件（指标/规则）和参数（数字、字符串等）与构造方法的参数进行匹配。
     */
    private static DeserializationMatch inferConstructor(Class<? extends Rule> ruleType, ComponentDescriptor descriptor,
            ReconstructionContext context) {
        List<ComponentDescriptor> components = descriptor.getComponents();
        Map<String, Object> parameters = descriptor.getParameters();

        // 过滤掉内部元数据参数（枚举类型等）
        Map<String, Object> filteredParams = new LinkedHashMap<>();
        Map<String, Object> metadataParams = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : parameters.entrySet()) {
            if (entry.getKey().startsWith("__")) {
                metadataParams.put(entry.getKey(), entry.getValue());
            } else {
                filteredParams.put(entry.getKey(), entry.getValue());
            }
        }
        Map<String, List<Integer>> ruleArrayComponents = extractRuleArrayComponents(components, metadataParams);
        int totalArgs = computeTotalArgumentCount(components.size(), filteredParams.size(), ruleArrayComponents);

        // 按确定性优先级顺序尝试不同的构造方法：
        // 1) 最高参数计数
        // 2) 最具体的参数类型（如 Num 超过 Number 等）
        // 3) 稳定的签名排序
        Constructor<?>[] constructors = ruleType.getDeclaredConstructors();
        List<Constructor<?>> orderedConstructors = new ArrayList<>(constructors.length);
        for (Constructor<?> constructor : constructors) {
            if (DescriptorTrust.mayInvoke(constructor) || isRegisteredNamedRule(ruleType)) {
                orderedConstructors.add(constructor);
            }
        }
        orderedConstructors.sort((left, right) -> {
            int countComparison = Integer.compare(right.getParameterCount(), left.getParameterCount());
            if (countComparison != 0) {
                return countComparison;
            }
            int specificityComparison = Integer.compare(constructorSpecificity(right), constructorSpecificity(left));
            if (specificityComparison != 0) {
                return specificityComparison;
            }
            return left.toGenericString().compareTo(right.toGenericString());
        });

        List<DeserializationMatch> matches = new ArrayList<>();
        List<Constructor<?>> matchedConstructors = new ArrayList<>();
        for (Constructor<?> constructor : orderedConstructors) {
            Class<?>[] paramTypes = constructor.getParameterTypes();
            java.lang.reflect.Parameter[] params = constructor.getParameters();

            // 检查第一个参数是否为 BarSeries（常见模式）
            int startIndex = 0;
            if (paramTypes.length > 0 && paramTypes[0].equals(BarSeries.class)) {
                startIndex = 1;
            }

            // 尝试匹配剩余的参数
            Map<String, List<Integer>> ruleArrayCopy = copyRuleArrayComponents(ruleArrayComponents);
            DeserializationMatch match = tryMatchConstructor(constructor, paramTypes, params, startIndex, components,
                    filteredParams, context, ruleArrayCopy, totalArgs);
            if (match != null) {
                matches.add(match);
                matchedConstructors.add(constructor);
            }
        }

        if (!matches.isEmpty()) {
            if (matches.size() > 1) {
                Constructor<?> best = matchedConstructors.get(0);
                Constructor<?> secondBest = matchedConstructors.get(1);
                if (best.getParameterCount() == secondBest.getParameterCount()
                        && constructorSpecificity(best) == constructorSpecificity(secondBest)) {
                    throw new RuleSerializationException(
                            "Ambiguous constructor inference for rule type: " + ruleType.getName() + ". Candidates: "
                                    + best.toGenericString() + " and " + secondBest.toGenericString());
                }
            }
            return matches.get(0);
        }

        String ruleClassName = ruleType.getSimpleName();
        String baseMessage = buildConstructorNotFoundMessage(ruleType, components, filteredParams, constructors);
        String message = String.format(
                "Rule '%s' does not support deserialization. %s "
                        + "See the TODO comment in the %s class for implementation details.",
                ruleClassName, baseMessage, ruleClassName);
        throw new RuleSerializationException(message);
    }

    private static int constructorSpecificity(Constructor<?> constructor) {
        int score = 0;
        for (Class<?> type : constructor.getParameterTypes()) {
            score += parameterSpecificity(type);
        }
        return score;
    }

    private static int parameterSpecificity(Class<?> type) {
        if (type.equals(BarSeries.class)) {
            return 80;
        }
        if (type.equals(ATRIndicator.class)) {
            return 100;
        }
        if (Rule.class.isAssignableFrom(type) || Indicator.class.isAssignableFrom(type)) {
            return 70;
        }
        if (Num.class.isAssignableFrom(type)) {
            return 60;
        }
        if (type.isEnum()) {
            return 50;
        }
        if (type.equals(boolean.class) || type.equals(Boolean.class)) {
            return 45;
        }
        if (type.isArray()) {
            return 40 + parameterSpecificity(type.getComponentType());
        }
        if (type.isPrimitive()) {
            return 35;
        }
        if (type.equals(String.class)) {
            return 30;
        }
        if (type.equals(Number.class)) {
            return 5;
        }
        if (Number.class.isAssignableFrom(type)) {
            return 25;
        }
        return 10;
    }

    /**
     * 当找不到兼容的构造方法时，会生成描述性的错误消息。 消息中包含了关于所发现的内容（组件和参数）以及可用的构造方法签名的详细信息。
     */
    private static String buildConstructorNotFoundMessage(Class<? extends Rule> ruleType,
            List<ComponentDescriptor> components, Map<String, Object> filteredParams, Constructor<?>[] constructors) {
        StringBuilder msg = new StringBuilder();
        msg.append("No compatible constructor found for rule type: ").append(ruleType.getName());
        msg.append("\n  Found: ").append(components.size()).append(" component(s)");
        if (!components.isEmpty()) {
            msg.append(" [");
            for (int i = 0; i < components.size(); i++) {
                if (i > 0) {
                    msg.append(", ");
                }
                ComponentDescriptor comp = components.get(i);
                String type = comp != null && comp.getType() != null ? comp.getType() : "null";
                msg.append(type);
            }
            msg.append("]");
        }
        msg.append(", ").append(filteredParams.size()).append(" parameter(s)");
        if (!filteredParams.isEmpty()) {
            msg.append(" [");
            boolean first = true;
            for (Map.Entry<String, Object> entry : filteredParams.entrySet()) {
                if (!first) {
                    msg.append(", ");
                }
                first = false;
                msg.append(entry.getKey())
                        .append(": ")
                        .append(entry.getValue() != null ? entry.getValue().getClass().getSimpleName() : "null");
            }
            msg.append("]");
        }
        msg.append("\n  Looking for a constructor that accepts: ");
        if (!components.isEmpty() || !filteredParams.isEmpty()) {
            List<String> expectedParams = new ArrayList<>();
            for (ComponentDescriptor comp : components) {
                if (comp != null && comp.getType() != null) {
                    if (comp.getType().contains("Rule")) {
                        expectedParams.add("Rule");
                    } else if (comp.getType().contains("Indicator")) {
                        expectedParams.add("Indicator<Num>");
                    } else {
                        expectedParams.add(comp.getType());
                    }
                }
            }
            for (Map.Entry<String, Object> entry : filteredParams.entrySet()) {
                Object value = entry.getValue();
                if (value != null) {
                    Class<?> valueClass = value.getClass();
                    if (Num.class.isAssignableFrom(valueClass)) {
                        expectedParams.add("Num");
                    } else if (Number.class.isAssignableFrom(valueClass) || valueClass.isPrimitive()) {
                        expectedParams.add(valueClass.getSimpleName());
                    } else if (value instanceof String) {
                        expectedParams.add("String");
                    } else {
                        expectedParams.add(valueClass.getSimpleName());
                    }
                } else {
                    expectedParams.add(entry.getKey() + " (unknown type)");
                }
            }
            msg.append(String.join(", ", expectedParams));
        } else {
            msg.append("(no arguments)");
        }
        msg.append("\n  Available constructors:");
        for (Constructor<?> constructor : constructors) {
            Class<?>[] paramTypes = constructor.getParameterTypes();
            java.lang.reflect.Parameter[] params = constructor.getParameters();
            msg.append("\n    ");
            int startIndex = 0;
            if (paramTypes.length > 0 && paramTypes[0].equals(BarSeries.class)) {
                msg.append("(BarSeries");
                startIndex = 1;
                if (paramTypes.length > 1) {
                    msg.append(", ");
                }
            } else {
                msg.append("(");
            }
            for (int i = startIndex; i < paramTypes.length; i++) {
                if (i > startIndex) {
                    msg.append(", ");
                }
                msg.append(simplifyParameterType(paramTypes[i]));
                if (i < params.length && params[i].isNamePresent()) {
                    msg.append(" ").append(params[i].getName());
                }
            }
            msg.append(")");
        }
        return msg.toString();
    }

    /**
     * 为错误消息简化参数类型名称。
     */
    private static String simplifyParameterType(Class<?> paramType) {
        if (paramType.isArray()) {
            return simplifyParameterType(paramType.getComponentType()) + "[]";
        }
        return SIMPLE_NAME_PACKAGES.contains(paramType.getPackageName()) ? paramType.getSimpleName()
                : paramType.getName();
    }

    private static DeserializationMatch tryMatchConstructor(Constructor<?> constructor, Class<?>[] paramTypes,
            java.lang.reflect.Parameter[] params, int startIndex, List<ComponentDescriptor> components,
            Map<String, Object> parameters, ReconstructionContext context,
            Map<String, List<Integer>> ruleArrayComponents, int totalArgs) {
        int paramCount = paramTypes.length - startIndex;

        // 必须与总参数数量匹配
        if (paramCount != totalArgs) {
            return null;
        }

        Object[] arguments = new Object[paramTypes.length];
        Class<?>[] argumentTypes = new Class<?>[paramTypes.length];

        // 如果存在，请设置 BarSeries
        if (startIndex > 0) {
            arguments[0] = context.series;
            argumentTypes[0] = BarSeries.class;
        }

        // 追踪我们使用的组件和参数
        boolean[] componentsUsed = new boolean[components.size()];
        java.util.Set<String> paramsUsed = new java.util.HashSet<>();

        // 尝试匹配每个构造方法参数。
        for (int i = startIndex; i < paramTypes.length; i++) {
            Class<?> paramType = paramTypes[i];
            java.lang.reflect.Parameter parameter = params.length > i ? params[i] : null;
            String paramName = parameterName(parameter, i);

            // 先尝试匹配组件（指标/规则）
            boolean matched = false;
            for (int j = 0; j < components.size(); j++) {
                if (componentsUsed[j]) {
                    continue;
                }
                ComponentDescriptor component = components.get(j);
                if (component == null) {
                    continue;
                }

                // 检查组件类型是否与参数类型匹配
                if (isAssignableFrom(paramType, component)) {
                    Object componentValue = resolveComponent(component, paramType, context);
                    if (componentValue != null && paramType.isInstance(componentValue)) {
                        arguments[i] = componentValue;
                        argumentTypes[i] = paramType;
                        componentsUsed[j] = true;
                        matched = true;
                        break;
                    }
                }
            }

            if (!matched && paramType.isArray() && Rule.class.isAssignableFrom(paramType.getComponentType())) {
                List<Integer> indexes = ruleArrayComponents.remove(paramName);
                if (indexes == null) {
                    return null;
                }
                Object array = Array.newInstance(paramType.getComponentType(), indexes.size());
                for (int idx = 0; idx < indexes.size(); idx++) {
                    int componentIndex = indexes.get(idx);
                    ComponentDescriptor child = components.get(componentIndex);
                    Rule childRule = resolveRuleComponent(child, context);
                    if (childRule == null || !paramType.getComponentType().isInstance(childRule)) {
                        return null;
                    }
                    Array.set(array, idx, childRule);
                    componentsUsed[componentIndex] = true;
                }
                arguments[i] = array;
                argumentTypes[i] = paramType;
                matched = true;
                continue;
            }

            if (!matched && List.class.isAssignableFrom(paramType)) {
                Class<?> elementType = getListElementType(parameter);
                if (elementType != null && Rule.class.isAssignableFrom(elementType)) {
                    List<Integer> indexes = ruleArrayComponents.remove(paramName);
                    if (indexes == null) {
                        return null;
                    }
                    List<Rule> ruleList = new ArrayList<>(indexes.size());
                    for (int componentIndex : indexes) {
                        ComponentDescriptor child = components.get(componentIndex);
                        Rule childRule = resolveRuleComponent(child, context);
                        if (childRule == null || !elementType.isInstance(childRule)) {
                            return null;
                        }
                        ruleList.add(childRule);
                        componentsUsed[componentIndex] = true;
                    }
                    arguments[i] = ruleList;
                    argumentTypes[i] = paramType;
                    matched = true;
                    continue;
                }
            }

            // 如果组件类型不匹配，尝试使用参数
            if (!matched) {
                // 首先尝试精确匹配参数名称
                if (parameters.containsKey(paramName)) {
                    Object paramValue = resolveParameter(parameters.get(paramName), paramType, paramName, context);
                    if (paramValue != null) {
                        arguments[i] = paramValue;
                        argumentTypes[i] = paramType;
                        paramsUsed.add(paramName);
                        matched = true;
                    }
                } else {
                    // 尝试从剩余参数中按类型进行匹配
                    for (Map.Entry<String, Object> entry : parameters.entrySet()) {
                        if (paramsUsed.contains(entry.getKey())) {
                            continue;
                        }
                        Object paramValue = resolveParameter(entry.getValue(), paramType, entry.getKey(), context);
                        if (paramValue != null) {
                            arguments[i] = paramValue;
                            argumentTypes[i] = paramType;
                            paramsUsed.add(entry.getKey());
                            matched = true;
                            break;
                        }
                    }
                }
            }

            if (!matched) {
                return null; // 无法匹配此构造方法
            }
        }

        // 验证所有组件和参数均被正确使用
        for (boolean used : componentsUsed) {
            if (!used) {
                return null;
            }
        }
        if (paramsUsed.size() != parameters.size()) {
            return null;
        }
        if (!ruleArrayComponents.isEmpty()) {
            return null;
        }

        @SuppressWarnings("unchecked")
        Constructor<? extends Rule> ruleConstructor = (Constructor<? extends Rule>) constructor;
        return new DeserializationMatch(ruleConstructor, arguments, argumentTypes);
    }

    private static String parameterName(java.lang.reflect.Parameter parameter, int index) {
        if (parameter != null && parameter.isNamePresent()) {
            return parameter.getName();
        }
        return "arg" + index;
    }

    private static Rule resolveRuleComponent(ComponentDescriptor component, ReconstructionContext context) {
        try {
            if (component.getLabel() != null) {
                try {
                    return context.resolveRule(component.getLabel());
                } catch (IllegalArgumentException ignored) {
                    // 通过描述符重构实现故障转移
                }
            }
            return RuleSerialization.fromDescriptor(context.series, component, context);
        } catch (RuntimeException ex) {
            throw new RuleSerializationException("Failed to resolve rule component: " + component.getType(), ex);
        }
    }

    private static Class<?> getListElementType(java.lang.reflect.Parameter parameter) {
        if (parameter == null) {
            return null;
        }
        Type genericType = parameter.getParameterizedType();
        if (genericType instanceof ParameterizedType parameterized) {
            Type[] arguments = parameterized.getActualTypeArguments();
            if (arguments.length == 1 && arguments[0] instanceof Class<?> clazz) {
                return clazz;
            }
        }
        return null;
    }

    private static int computeTotalArgumentCount(int componentCount, int parameterCount,
            Map<String, List<Integer>> ruleArrayComponents) {
        int adjustedComponents = componentCount;
        for (List<Integer> indexes : ruleArrayComponents.values()) {
            if (indexes != null && indexes.size() > 1) {
                adjustedComponents -= indexes.size() - 1;
            }
        }
        return adjustedComponents + parameterCount;
    }

    private static Map<String, List<Integer>> extractRuleArrayComponents(List<ComponentDescriptor> components,
            Map<String, Object> metadataParams) {
        if (metadataParams.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, Integer> labelIndex = new LinkedHashMap<>();
        for (int i = 0; i < components.size(); i++) {
            ComponentDescriptor component = components.get(i);
            if (component != null && component.getLabel() != null) {
                labelIndex.put(component.getLabel(), i);
            }
        }
        Map<String, List<Integer>> grouped = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : metadataParams.entrySet()) {
            if (!entry.getKey().startsWith(RULE_ARRAY_PREFIX)) {
                continue;
            }
            Object raw = entry.getValue();
            if (!(raw instanceof List<?> labels) || labels.isEmpty()) {
                continue;
            }
            String name = entry.getKey().substring(RULE_ARRAY_PREFIX.length());
            List<Integer> indexes = new ArrayList<>(labels.size());
            for (Object labelObj : labels) {
                if (!(labelObj instanceof String label)) {
                    continue;
                }
                Integer index = labelIndex.get(label);
                if (index != null) {
                    indexes.add(index);
                }
            }
            if (!indexes.isEmpty()) {
                grouped.put(name, indexes);
            }
        }
        return grouped;
    }

    private static Map<String, List<Integer>> copyRuleArrayComponents(Map<String, List<Integer>> original) {
        if (original.isEmpty()) {
            return new LinkedHashMap<>();
        }
        Map<String, List<Integer>> copy = new LinkedHashMap<>(original.size());
        for (Map.Entry<String, List<Integer>> entry : original.entrySet()) {
            copy.put(entry.getKey(), new ArrayList<>(entry.getValue()));
        }
        return copy;
    }

    private static boolean isAssignableFrom(Class<?> paramType, ComponentDescriptor child) {
        String childType = child.getType();
        if (childType == null) {
            return false;
        }

        // 检查子节点是否为指标，并且 paramType 是否为指标
        if (childType.contains("Indicator") && !childType.contains("Rule")) {
            return Indicator.class.isAssignableFrom(paramType);
        }

        // 检查子节点是否为规则，并且 paramType 是否为规则
        if (childType.contains("Rule")) {
            return Rule.class.isAssignableFrom(paramType);
        }

        return false;
    }

    /**
     * 识别构造方法匹配中不应被误认为是描述符不匹配的失败情况。反射构造方法调用会将它们的目标异常，包括意外失败，包装在序列化器异常中。预期的配置失败仍然允许再次匹配。
     */
    private static boolean isUnrecoverableComponentFailure(Throwable failure) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = failure; cause != null && visited.add(cause); cause = cause.getCause()) {
            if (cause instanceof LinkageError) {
                return true;
            }
            if (cause instanceof InvocationTargetException invocation) {
                Throwable target = invocation.getTargetException();
                if (!(target instanceof IllegalArgumentException) && !(target instanceof IllegalStateException)
                        && !(target instanceof RuleSerializationException)
                        && !(target instanceof IndicatorSerializationException)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Object resolveComponent(ComponentDescriptor component, Class<?> paramType,
            ReconstructionContext context) {
        try {
            if (Indicator.class.isAssignableFrom(paramType)) {
                if (component.getLabel() != null) {
                    try {
                        return context.resolveIndicator(component.getLabel());
                    } catch (IllegalArgumentException ignored) {
                        // 如果标签在 JSON 往返过程中被剥离，或者无法映射到命名组件，则采用基于描述符的重建方式。
                    }
                }
                return IndicatorSerialization.fromDescriptor(context.series, component);
            } else if (Rule.class.isAssignableFrom(paramType)) {
                // 在构造匹配过程中，对于规则组件，我们可以直接获取组件描述符，因此需要对它进行反序列化。组件描述符包含了所有嵌套的组件（如指标），因此可以单独进行反序列化。基于标签的查找仅需要在策略上下文中的交叉引用时使用，而不是用于直接的组件匹配。
                // 将当前上下文作为父级，以便嵌套组件能够解析：
                // 1. 当前规则上下文中的组件（对于嵌套规则/指标）
                // 2. 通过父链实现策略级组件
                return RuleSerialization.fromDescriptor(context.series, component, context);
            }
        } catch (RuleSerializationException | IndicatorSerializationException | IllegalArgumentException
                | IllegalStateException e) {
            if (isUnrecoverableComponentFailure(e)) {
                throw e;
            }
            return null; // 无法解析，请尝试下一个匹配项
        }
        return null;
    }

    private static Object resolveParameter(Object value, Class<?> paramType, String paramName,
            ReconstructionContext context) {
        if (value == null) {
            return null;
        }

        if (paramType.equals(ChainLink[].class)) {
            try {
                return deserializeChainLinks(value, context);
            } catch (RuleSerializationException | IndicatorSerializationException | IllegalStateException e) {
                if (isUnrecoverableComponentFailure(e)) {
                    throw e;
                }
                return null;
            }
        }

        try {
            // 处理 BarSeries（在这里不应该发生，但以防万一）
            if (paramType.equals(BarSeries.class)) {
                return context.series;
            }

            // 首先处理布尔值（在原始检查之前，因为布尔值是原始类型）
            if (paramType.equals(Boolean.class) || paramType.equals(boolean.class)) {
                return context.resolveBoolean(paramName);
            }

            // 处理数量
            if (paramType.equals(Num.class)) {
                return context.resolveNum(paramName);
            }

            // 处理数字（但不是布尔值，后者已在上文中处理）
            if (Number.class.isAssignableFrom(paramType)
                    || (paramType.isPrimitive() && !paramType.equals(boolean.class))) {
                return context.resolveNumber(paramName, paramType);
            }

            // 处理字符串
            if (paramType.equals(String.class)) {
                return context.resolveString(paramName);
            }

            // 处理枚举。声明的构造方法类型具有权威性；已序列化
            // __enumType_* 元数据永远不会被解析，因此描述符输入无法在此处加载类。
            if (paramType.isEnum()) {
                return context.resolveEnum(paramName, paramType);
            }

            // 处理数组
            if (paramType.isArray()) {
                Class<?> componentType = paramType.getComponentType();
                if (componentType.equals(boolean.class) || componentType.equals(Boolean.class)) {
                    return context.resolveBooleanArray(paramName, paramType);
                } else if (Number.class.isAssignableFrom(componentType) || componentType.isPrimitive()) {
                    return context.resolveNumberArray(paramName, paramType);
                } else if (componentType.isEnum()) {
                    return context.resolveEnumArray(paramName, componentType);
                }
            }
        } catch (Exception e) {
            if (isUnrecoverableComponentFailure(e)) {
                throw e;
            }
            return null; // 无法解析，请尝试下一个匹配项
        }

        return null;
    }

    private static ChainLink[] deserializeChainLinks(Object raw, ReconstructionContext context) {
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("Chain link parameter must be a list but was " + raw);
        }
        ChainLink[] links = new ChainLink[list.size()];
        for (int i = 0; i < list.size(); i++) {
            Object entry = list.get(i);
            if (entry == null) {
                throw new IllegalArgumentException("Chain link entry cannot be null");
            }
            if (!(entry instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("Chain link entry must be an object but was " + entry);
            }
            Object ruleValue = map.get("rule");
            if (ruleValue == null) {
                throw new IllegalArgumentException("Chain link rule cannot be null");
            }
            ComponentDescriptor ruleDescriptor = parseChainLinkRule(ruleValue);
            if (ruleDescriptor == null) {
                throw new IllegalArgumentException("Chain link rule cannot be null");
            }
            Rule linkRule = RuleSerialization.fromDescriptor(context.series, ruleDescriptor, context);
            int threshold = 0;
            Object thresholdValue = map.get("threshold");
            if (thresholdValue != null) {
                Object converted = convertNumber(thresholdValue, Integer.class);
                if (converted instanceof Number number) {
                    threshold = number.intValue();
                } else if (converted != null) {
                    threshold = Integer.parseInt(String.valueOf(converted));
                } else {
                    throw new IllegalArgumentException("Invalid chain link threshold: " + thresholdValue);
                }
            }
            links[i] = new ChainLink(linkRule, threshold);
        }
        return links;
    }

    private static ComponentDescriptor parseChainLinkRule(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof ComponentDescriptor descriptor) {
            return descriptor;
        }
        if (value instanceof String json) {
            return ComponentSerialization.parse(json);
        }
        throw new IllegalArgumentException("Unsupported chain link rule payload: " + value);
    }

    private static final class ArgumentContext {

        private final Map<String, Object> parameters;
        private final List<ComponentDescriptor> components;
        private final IdentityHashMap<Rule, ComponentDescriptor> visited;

        private ArgumentContext(Map<String, Object> parameters, List<ComponentDescriptor> components,
                IdentityHashMap<Rule, ComponentDescriptor> visited) {
            this.parameters = parameters;
            this.components = components;
            this.visited = visited;
        }
    }

    static final class ReconstructionContext {

        private final BarSeries series;
        private final ComponentDescriptor descriptor;
        private final Map<String, ComponentDescriptor> componentsByLabel;
        private final ReconstructionContext parentContext;

        ReconstructionContext(BarSeries series, ComponentDescriptor descriptor) {
            this(series, descriptor, null);
        }

        ReconstructionContext(BarSeries series, ComponentDescriptor descriptor, ReconstructionContext parentContext) {
            this.series = series;
            this.descriptor = descriptor;
            this.parentContext = parentContext;
            if (descriptor.getComponents().isEmpty()) {
                this.componentsByLabel = Collections.emptyMap();
            } else {
                Map<String, ComponentDescriptor> map = new LinkedHashMap<>();
                for (ComponentDescriptor component : descriptor.getComponents()) {
                    if (component != null && component.getLabel() != null) {
                        map.put(component.getLabel(), component);
                    }
                }
                this.componentsByLabel = map;
            }
        }

        private Rule resolveRule(String label) {
            ComponentDescriptor component = componentsByLabel.get(label);
            if (component == null) {
                // 如果可用，请检查父上下文（适用于策略级组件）
                if (parentContext != null) {
                    return parentContext.resolveRule(label);
                }
                throw new IllegalArgumentException("Missing rule component descriptor: " + label);
            }
            // 将当前上下文作为父级，以便嵌套组件能够解析策略级组件。
            return RuleSerialization.fromDescriptor(series, component, this);
        }

        private Indicator<?> resolveIndicator(String label) {
            ComponentDescriptor component = componentsByLabel.get(label);
            if (component == null) {
                // 如果可用，请检查父上下文（适用于策略级组件）
                if (parentContext != null) {
                    return parentContext.resolveIndicator(label);
                }
                throw new IllegalArgumentException("Missing indicator component descriptor: " + label);
            }
            // 对于指标，我们不需要传递上下文，因为它们没有需要策略级解析的嵌套组件。
            return IndicatorSerialization.fromDescriptor(series, component);
        }

        private Num resolveNum(String name) {
            Object value = descriptor.getParameters().get(name);
            if (value == null) {
                throw new IllegalArgumentException("Missing numeric parameter: " + name);
            }
            return series.numFactory()
                    .numOf(JsonNumberConversions.parseFiniteJsonNumber(String.valueOf(value), name).toString());
        }

        private Object resolveNumber(String name, Class<?> targetType) {
            Object raw = descriptor.getParameters().get(name);
            if (raw == null) {
                throw new IllegalArgumentException("Missing numeric parameter: " + name);
            }
            return convertNumber(raw, targetType);
        }

        private Object resolveNumberArray(String name, Class<?> targetType) {
            Object raw = descriptor.getParameters().get(name);
            if (!(raw instanceof List<?> list)) {
                throw new IllegalArgumentException("Missing numeric array parameter: " + name);
            }
            Class<?> componentType = targetType.getComponentType();
            Object array = Array.newInstance(componentType, list.size());
            for (int i = 0; i < list.size(); i++) {
                Object element = list.get(i);
                Object converted = convertNumber(element, componentType);
                if (converted == null) {
                    throw new IllegalArgumentException(
                            "Invalid numeric array parameter '" + name + "' at index " + i + ": " + element);
                }
                Array.set(array, i, converted);
            }
            return array;
        }

        private Object resolveBooleanArray(String name, Class<?> targetType) {
            Object raw = descriptor.getParameters().get(name);
            if (!(raw instanceof List<?> list)) {
                throw new IllegalArgumentException("Missing boolean array parameter: " + name);
            }
            Class<?> componentType = targetType.getComponentType();
            Object array = Array.newInstance(componentType, list.size());
            for (int i = 0; i < list.size(); i++) {
                Object converted = convertBoolean(list.get(i));
                Array.set(array, i, converted);
            }
            return array;
        }

        private String resolveString(String name) {
            Object value = descriptor.getParameters().get(name);
            return value == null ? null : String.valueOf(value);
        }

        private Boolean resolveBoolean(String name) {
            Object value = descriptor.getParameters().get(name);
            if (value == null) {
                throw new IllegalArgumentException("Missing boolean parameter: " + name);
            }
            return (Boolean) convertBoolean(value);
        }

        @SuppressWarnings({ "unchecked", "rawtypes" })
        private Object resolveEnum(String name, Class<?> enumType) {
            Object raw = descriptor.getParameters().get(name);
            if (raw == null) {
                throw new IllegalArgumentException("Missing enum parameter: " + name);
            }
            return Enum.valueOf((Class) enumType, String.valueOf(raw));
        }

        @SuppressWarnings({ "unchecked", "rawtypes" })
        private Object resolveEnumArray(String name, Class<?> enumType) {
            Object raw = descriptor.getParameters().get(name);
            if (!(raw instanceof List<?> list)) {
                throw new IllegalArgumentException("Missing enum array parameter: " + name);
            }
            Object array = Array.newInstance(enumType, list.size());
            for (int i = 0; i < list.size(); i++) {
                Object element = list.get(i);
                Object value = element == null ? null : Enum.valueOf((Class) enumType, String.valueOf(element));
                Array.set(array, i, value);
            }
            return array;
        }
    }

    private static Object convertBoolean(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        return Boolean.parseBoolean(String.valueOf(value));
    }

    private static Object convertNumber(Object value, Class<?> targetType) {
        Object converted = JsonNumberConversions.convertJsonNumber(value, targetType);
        if (converted != null || targetType.equals(Number.class) || targetType.equals(Object.class)
                || Number.class.isAssignableFrom(targetType) || targetType.isPrimitive()) {
            return converted;
        }
        throw new IllegalStateException("Unsupported numeric target type: " + targetType.getName());
    }

    private static final class ConstructorMatch {

        private final Constructor<?> constructor;
        private final List<Argument> arguments;

        private ConstructorMatch(Constructor<?> constructor, List<Argument> arguments) {
            this.constructor = constructor;
            this.arguments = arguments;
        }

        private static ConstructorMatch locate(Rule rule) {
            Constructor<?>[] constructors = rule.getClass().getDeclaredConstructors();
            List<Constructor<?>> ordered = new ArrayList<>(constructors.length);
            Collections.addAll(ordered, constructors);
            ordered.sort((left, right) -> {
                int countComparison = Integer.compare(right.getParameterCount(), left.getParameterCount());
                if (countComparison != 0) {
                    return countComparison;
                }
                int specificityComparison = Integer.compare(constructorSpecificity(right),
                        constructorSpecificity(left));
                if (specificityComparison != 0) {
                    return specificityComparison;
                }
                return left.toGenericString().compareTo(right.toGenericString());
            });

            Map<String, Object> values = FieldExtractor.extract(rule);
            for (Constructor<?> constructor : ordered) {
                Optional<List<Argument>> arguments = match(rule, constructor, values);
                if (arguments.isPresent()) {
                    return new ConstructorMatch(constructor, arguments.get());
                }
            }
            return null;
        }

        private static int constructorSpecificity(Constructor<?> constructor) {
            int score = 0;
            for (Class<?> type : constructor.getParameterTypes()) {
                score += parameterSpecificity(type);
            }
            return score;
        }

        private static int parameterSpecificity(Class<?> type) {
            if (type.equals(BarSeries.class)) {
                return 80;
            }
            if (type.equals(ATRIndicator.class)) {
                return 100;
            }
            if (Rule.class.isAssignableFrom(type) || Indicator.class.isAssignableFrom(type)) {
                return 70;
            }
            if (Num.class.isAssignableFrom(type)) {
                return 60;
            }
            if (type.isEnum()) {
                return 50;
            }
            if (type.equals(boolean.class) || type.equals(Boolean.class)) {
                return 45;
            }
            if (type.isArray()) {
                return 40 + parameterSpecificity(type.getComponentType());
            }
            if (type.isPrimitive()) {
                return 35;
            }
            if (type.equals(String.class)) {
                return 30;
            }
            if (type.equals(Number.class)) {
                return 5;
            }
            if (Number.class.isAssignableFrom(type)) {
                return 25;
            }
            return 10;
        }

        private static Optional<List<Argument>> match(Rule rule, Constructor<?> constructor,
                Map<String, Object> values) {
            Parameter[] parameters = constructor.getParameters();
            List<Argument> arguments = new ArrayList<>(parameters.length);
            Set<String> used = new LinkedHashSet<>();

            for (int index = 0; index < parameters.length; index++) {
                Parameter parameter = parameters[index];
                Class<?> type = parameter.getType();
                String name = parameterName(parameter, index);

                if (BarSeries.class.isAssignableFrom(type)) {
                    arguments.add(Argument.series(name, type));
                    continue;
                }

                if (Rule.class.isAssignableFrom(type)) {
                    Match match = findMatch(values, used, value -> value instanceof Rule && value != rule);
                    if (match == null) {
                        return Optional.empty();
                    }
                    arguments.add(Argument.rule(name, type, (Rule) match.value, match.label()));
                    continue;
                }

                if (Indicator.class.isAssignableFrom(type)) {
                    Match match = findIndicatorMatch(values, used, parameter);
                    if (match == null) {
                        return Optional.empty();
                    }
                    arguments.add(Argument.indicator(name, type, (Indicator<?>) match.value, match.label()));
                    continue;
                }

                if (Num.class.isAssignableFrom(type)) {
                    Match match = findMatchByName(values, used, name, Num.class::isInstance);
                    if (match == null) {
                        match = findMatch(values, used, Num.class::isInstance);
                    }
                    if (match == null) {
                        return Optional.empty();
                    }
                    arguments.add(Argument.num(name, type, (Num) match.value));
                    continue;
                }

                if (type.isArray()) {
                    Match match = findArrayMatch(values, used, type);
                    if (match == null) {
                        return Optional.empty();
                    }
                    Class<?> componentType = type.getComponentType();
                    if (componentType.equals(boolean.class) || componentType.equals(Boolean.class)) {
                        arguments.add(Argument.boolArray(name, type, match.value));
                        continue;
                    }
                    if (componentType.isEnum()) {
                        arguments.add(Argument.enumArray(name, type, match.value));
                        continue;
                    }
                    if (Rule.class.isAssignableFrom(componentType)) {
                        arguments.add(Argument.ruleArray(name, type, (Rule[]) match.value, name));
                        continue;
                    }
                    if (isNumericType(componentType)) {
                        arguments.add(Argument.numberArray(name, type, match.value));
                        continue;
                    }
                    if (componentType.equals(ChainLink.class)) {
                        arguments.add(Argument.chainLinks(name, (ChainLink[]) match.value));
                        continue;
                    }
                    return Optional.empty();
                }

                if (type.isEnum()) {
                    Match match = findMatchByName(values, used, name, type::isInstance);
                    if (match == null) {
                        match = findMatch(values, used, type::isInstance);
                    }
                    if (match == null) {
                        return Optional.empty();
                    }
                    @SuppressWarnings("unchecked")
                    Class<? extends Enum<?>> enumType = (Class<? extends Enum<?>>) type;
                    arguments.add(Argument.enumValue(name, enumType, (Enum<?>) match.value));
                    continue;
                }

                if (type.equals(String.class)) {
                    Match match = findMatchByName(values, used, name, value -> value instanceof String);
                    if (match == null) {
                        match = findMatch(values, used, value -> value instanceof String);
                    }
                    if (match == null) {
                        return Optional.empty();
                    }
                    arguments.add(Argument.string(name, match.value));
                    continue;
                }

                if (type.equals(boolean.class) || type.equals(Boolean.class)) {
                    Match match = findMatchByName(values, used, name, value -> value instanceof Boolean);
                    if (match == null) {
                        match = findMatch(values, used, value -> value instanceof Boolean);
                    }
                    if (match == null) {
                        return Optional.empty();
                    }
                    arguments.add(Argument.bool(name, type, (Boolean) match.value));
                    continue;
                }

                if (Number.class.isAssignableFrom(type) || type.isPrimitive()) {
                    Match match = findNumericMatch(values, used, name);
                    if (match == null) {
                        return Optional.empty();
                    }
                    arguments.add(Argument.number(name, type, match.value));
                    continue;
                }

                return Optional.empty();
            }

            return Optional.of(arguments);
        }

        private static String parameterName(Parameter parameter, int index) {
            if (parameter.isNamePresent()) {
                return parameter.getName();
            }
            return "arg" + index;
        }

        private static Match findIndicatorMatch(Map<String, Object> values, Set<String> used, Parameter parameter) {
            for (Map.Entry<String, Object> entry : values.entrySet()) {
                if (used.contains(entry.getKey())) {
                    continue;
                }
                Object value = entry.getValue();
                if (!(value instanceof Indicator<?> indicator)) {
                    continue;
                }
                if (!indicatorAccepts(parameter, indicator)) {
                    continue;
                }
                used.add(entry.getKey());
                return new Match(entry.getKey(), indicator);
            }
            return null;
        }

        private static boolean indicatorAccepts(Parameter parameter, Indicator<?> indicator) {
            if (!parameter.getType().isInstance(indicator)) {
                return false;
            }
            Type parameterized = parameter.getParameterizedType();
            if (parameterized instanceof ParameterizedType type) {
                Type[] arguments = type.getActualTypeArguments();
                if (arguments.length == 1) {
                    Type argument = arguments[0];
                    if (argument instanceof Class<?> clazz) {
                        Class<?> actual = IndicatorIntrospector.resolveValueType(indicator.getClass());
                        if (actual != null && !clazz.isAssignableFrom(actual)) {
                            return false;
                        }
                    }
                }
            }
            return true;
        }

        private static Match findNumericMatch(Map<String, Object> values, Set<String> used, String preferredKey) {
            Match preferred = findMatchByName(values, used, preferredKey,
                    value -> value instanceof Number || value instanceof Num);
            if (preferred != null) {
                return preferred;
            }
            for (Map.Entry<String, Object> entry : values.entrySet()) {
                if (used.contains(entry.getKey())) {
                    continue;
                }
                Object value = entry.getValue();
                if (value instanceof Number || value instanceof Num) {
                    used.add(entry.getKey());
                    return new Match(entry.getKey(), value);
                }
            }
            return null;
        }

        private static Match findMatchByName(Map<String, Object> values, Set<String> used, String key,
                java.util.function.Predicate<Object> filter) {
            if (key == null || key.isBlank() || used.contains(key)) {
                return null;
            }
            Object value = values.get(key);
            if (value != null && filter.test(value)) {
                used.add(key);
                return new Match(key, value);
            }
            return null;
        }

        private static Match findMatch(Map<String, Object> values, Set<String> used,
                java.util.function.Predicate<Object> filter) {
            for (Map.Entry<String, Object> entry : values.entrySet()) {
                if (used.contains(entry.getKey())) {
                    continue;
                }
                Object value = entry.getValue();
                if (value != null && filter.test(value)) {
                    used.add(entry.getKey());
                    return new Match(entry.getKey(), value);
                }
            }
            return null;
        }

        private static Match findArrayMatch(Map<String, Object> values, Set<String> used, Class<?> arrayType) {
            for (Map.Entry<String, Object> entry : values.entrySet()) {
                if (used.contains(entry.getKey())) {
                    continue;
                }
                Object value = entry.getValue();
                if (value == null) {
                    continue;
                }
                if (arrayType.isInstance(value)) {
                    used.add(entry.getKey());
                    return new Match(entry.getKey(), copyArray(value, arrayType));
                }
                if (value instanceof Collection<?> collection) {
                    Class<?> componentType = arrayType.getComponentType();
                    if (componentType != null && !componentType.isPrimitive()) {
                        Object array = collectionToArray(collection, componentType);
                        if (array != null) {
                            used.add(entry.getKey());
                            return new Match(entry.getKey(), array);
                        }
                    }
                }
            }
            return null;
        }

        private static boolean isNumericType(Class<?> type) {
            if (type.isPrimitive()) {
                return type.equals(int.class) || type.equals(long.class) || type.equals(double.class)
                        || type.equals(float.class) || type.equals(short.class) || type.equals(byte.class);
            }
            return Number.class.isAssignableFrom(type);
        }

        private static Object copyArray(Object source, Class<?> arrayType) {
            int length = Array.getLength(source);
            Object copy = Array.newInstance(arrayType.getComponentType(), length);
            System.arraycopy(source, 0, copy, 0, length);
            return copy;
        }

        private static Object collectionToArray(Collection<?> collection, Class<?> componentType) {
            Object array = Array.newInstance(componentType, collection.size());
            int index = 0;
            for (Object element : collection) {
                if (element != null && !componentType.isInstance(element)) {
                    return null;
                }
                Array.set(array, index++, element);
            }
            return array;
        }
    }

    private record Match(String key, Object value) {
        private String label() {
            int lastDot = key.lastIndexOf('.');
            return lastDot >= 0 ? key.substring(lastDot + 1) : key;
        }
    }

    private enum ArgumentKind {
        SERIES, RULE, RULE_ARRAY, INDICATOR, NUM, NUMBER, INT, LONG, DOUBLE, BOOLEAN, STRING, ENUM, NUMBER_ARRAY,
        INT_ARRAY, LONG_ARRAY, DOUBLE_ARRAY, BOOLEAN_ARRAY, ENUM_ARRAY, CHAIN_LINKS
    }

    private static final class Argument {

        private final ArgumentKind kind;
        private final String name;
        private final Class<?> targetType;
        private final Object value;
        private final String label;

        private Argument(ArgumentKind kind, String name, Class<?> targetType, Object value, String label) {
            this.kind = kind;
            this.name = name;
            this.targetType = targetType;
            this.value = value;
            this.label = label;
        }

        private static Argument series(String name, Class<?> targetType) {
            return new Argument(ArgumentKind.SERIES, name, targetType, null, name);
        }

        private static Argument rule(String name, Class<?> targetType, Rule rule, String label) {
            return new Argument(ArgumentKind.RULE, name, targetType, rule, label);
        }

        private static Argument ruleArray(String name, Class<?> targetType, Rule[] rules, String label) {
            return new Argument(ArgumentKind.RULE_ARRAY, name, targetType, rules, label);
        }

        private static Argument indicator(String name, Class<?> targetType, Indicator<?> indicator, String label) {
            return new Argument(ArgumentKind.INDICATOR, name, targetType, indicator, label);
        }

        private static Argument num(String name, Class<?> targetType, Num value) {
            return new Argument(ArgumentKind.NUM, name, targetType, value, name);
        }

        private static Argument chainLinks(String name, ChainLink[] value) {
            return new Argument(ArgumentKind.CHAIN_LINKS, name, ChainLink[].class, value, name);
        }

        private static Argument enumValue(String name, Class<? extends Enum<?>> targetType, Enum<?> value) {
            return new Argument(ArgumentKind.ENUM, name, targetType, value, name);
        }

        private static Argument string(String name, Object value) {
            return new Argument(ArgumentKind.STRING, name, String.class, value, name);
        }

        private static Argument bool(String name, Class<?> targetType, Boolean value) {
            return new Argument(ArgumentKind.BOOLEAN, name, targetType, value, name);
        }

        private static Argument boolArray(String name, Class<?> targetType, Object value) {
            return new Argument(ArgumentKind.BOOLEAN_ARRAY, name, targetType, value, name);
        }

        private static Argument number(String name, Class<?> targetType, Object value) {
            ArgumentKind kind = determineNumericKind(targetType);
            return new Argument(kind, name, targetType, value, name);
        }

        private static Argument numberArray(String name, Class<?> targetType, Object value) {
            ArgumentKind kind = determineNumericArrayKind(targetType.getComponentType());
            return new Argument(kind, name, targetType, value, name);
        }

        private static Argument enumArray(String name, Class<?> targetType, Object value) {
            return new Argument(ArgumentKind.ENUM_ARRAY, name, targetType, value, name);
        }

        private static ArgumentKind determineNumericKind(Class<?> targetType) {
            if (targetType.equals(int.class) || targetType.equals(Integer.class)) {
                return ArgumentKind.INT;
            }
            if (targetType.equals(long.class) || targetType.equals(Long.class)) {
                return ArgumentKind.LONG;
            }
            if (targetType.equals(double.class) || targetType.equals(Double.class)) {
                return ArgumentKind.DOUBLE;
            }
            return ArgumentKind.NUMBER;
        }

        private static ArgumentKind determineNumericArrayKind(Class<?> componentType) {
            if (componentType.equals(int.class) || componentType.equals(Integer.class)) {
                return ArgumentKind.INT_ARRAY;
            }
            if (componentType.equals(long.class) || componentType.equals(Long.class)) {
                return ArgumentKind.LONG_ARRAY;
            }
            if (componentType.equals(double.class) || componentType.equals(Double.class)) {
                return ArgumentKind.DOUBLE_ARRAY;
            }
            return ArgumentKind.NUMBER_ARRAY;
        }

        private void serialize(ArgumentContext context) {
            // 序列化组件和参数；反序列化时从这些参数中推断出构造方法的签名
            switch (kind) {
            case SERIES:
                // 系列数据以隐式方式传递，而非序列化形式
                break;
            case RULE:
                Rule rule = (Rule) value;
                ComponentDescriptor ruleDescriptor = RuleSerialization.describe(rule, context.visited);
                context.components.add(applyLabel(ruleDescriptor, label));
                break;
            case RULE_ARRAY:
                Rule[] rules = (Rule[]) value;
                List<String> labels = new ArrayList<>(rules.length);
                for (int i = 0; i < rules.length; i++) {
                    Rule element = rules[i];
                    if (element == null) {
                        continue;
                    }
                    ComponentDescriptor descriptor = RuleSerialization.describe(element, context.visited);
                    String elementLabel = label + "Idx" + i;
                    labels.add(elementLabel);
                    context.components.add(applyLabel(descriptor, elementLabel));
                }
                context.parameters.put("__ruleArray_" + name, labels);
                break;
            case INDICATOR:
                Indicator<?> indicator = (Indicator<?>) value;
                ComponentDescriptor indicatorDescriptor = IndicatorSerialization.describe(indicator);
                // 在反序列化过程中应用标签进行匹配
                ComponentDescriptor labeledDescriptor = applyLabel(indicatorDescriptor, label);
                context.components.add(labeledDescriptor);
                break;
            case NUM:
                if (value instanceof Num num && (Num.isNaNOrNull(num) || !Num.isFinite(num))) {
                    throw new IllegalArgumentException("Non-finite numeric parameter cannot be serialized: " + name);
                }
                context.parameters.put(name, value == null ? null : String.valueOf(value));
                break;
            case ENUM:
                Enum<?> enumValue = (Enum<?>) value;
                context.parameters.put(name, enumValue == null ? null : enumValue.name());
                // 在参数名称中使用特殊的前缀来存储枚举类型，以便于反序列化。
                context.parameters.put("__enumType_" + name, simplifyClassName(targetType));
                break;
            case STRING:
                context.parameters.put(name, value);
                break;
            case BOOLEAN:
                context.parameters.put(name, value);
                break;
            case BOOLEAN_ARRAY:
                context.parameters.put(name, serializeBooleanArray(value));
                break;
            case NUMBER:
            case INT:
            case LONG:
            case DOUBLE:
                context.parameters.put(name, serializeNumber(value));
                break;
            case NUMBER_ARRAY:
            case INT_ARRAY:
            case LONG_ARRAY:
            case DOUBLE_ARRAY:
                context.parameters.put(name, serializeNumberArray(value));
                break;
            case ENUM_ARRAY:
                // 数值是一个数组，而不是列表。
                List<String> serialized = serializeEnumArray(value);
                context.parameters.put(name, serialized);
                // 在参数名称中使用特殊的前缀来存储枚举类型，以便于反序列化。
                Class<?> componentType = targetType.getComponentType();
                if (componentType != null) {
                    context.parameters.put("__enumType_" + name, simplifyClassName(componentType));
                }
                break;
            case CHAIN_LINKS:
                context.parameters.put(name, serializeChainLinks((ChainLink[]) value, context));
                break;
            default:
                throw new IllegalStateException("Unsupported argument kind: " + kind);
            }
        }

        private static Object serializeNumber(Object value) {
            if (value instanceof Num num) {
                return String.valueOf(num);
            }
            return value;
        }

        private static List<Object> serializeNumberArray(Object array) {
            int length = Array.getLength(array);
            List<Object> serialized = new ArrayList<>(length);
            for (int i = 0; i < length; i++) {
                Object element = Array.get(array, i);
                serialized.add(serializeNumber(element));
            }
            return serialized;
        }

        private static List<Object> serializeBooleanArray(Object array) {
            int length = Array.getLength(array);
            List<Object> serialized = new ArrayList<>(length);
            for (int i = 0; i < length; i++) {
                serialized.add(Array.get(array, i));
            }
            return serialized;
        }

        private static List<String> serializeEnumArray(Object array) {
            int length = Array.getLength(array);
            List<String> serialized = new ArrayList<>(length);
            for (int i = 0; i < length; i++) {
                Object element = Array.get(array, i);
                if (element == null) {
                    serialized.add(null);
                } else {
                    Enum<?> enumValue = (Enum<?>) element;
                    serialized.add(enumValue.name());
                }
            }
            return serialized;
        }

        private static List<Map<String, Object>> serializeChainLinks(ChainLink[] links, ArgumentContext context) {
            List<Map<String, Object>> serialized = new ArrayList<>(links.length);
            for (ChainLink link : links) {
                if (link == null) {
                    throw new IllegalArgumentException("Chain link entry cannot be null");
                }
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("threshold", serializeNumber(link.getThreshold()));
                Rule linkRule = Objects.requireNonNull(link.getRule(), "chain link rule cannot be null");
                ComponentDescriptor descriptor = RuleSerialization.describe(linkRule, context.visited);
                payload.put("rule", ComponentSerialization.toJson(descriptor));
                serialized.add(payload);
            }
            return serialized;
        }
    }

    private static ComponentDescriptor applyLabel(ComponentDescriptor descriptor, String label) {
        if (descriptor == null) {
            return null;
        }
        ComponentDescriptor.Builder builder = ComponentDescriptor.builder()
                .withType(descriptor.getType())
                .withLabel(label);
        if (!descriptor.getParameters().isEmpty()) {
            builder.withParameters(descriptor.getParameters());
        }
        for (ComponentDescriptor component : descriptor.getComponents()) {
            builder.addComponent(component);
        }
        ComponentDescriptor result = builder.build();

        // 保留原始描述符中的 __customName（规则有自定义名称时，该字段由 describe() 设置）
        Object customName = descriptor.getParameters().get("__customName");
        if (customName != null) {
            Map<String, Object> params = new LinkedHashMap<>(result.getParameters());
            params.put("__customName", customName);
            builder.withParameters(params);
            result = builder.build();
        }

        return result;
    }

    /**
     * 检查一个字符串是否是一个简单的标识符（如“rule1”、“entry”、“exit”），该标识符用于参数匹配，而不是一个自定义名称。
     */
    private static boolean isSimpleIdentifier(String str) {
        if (str == null || str.isEmpty()) {
            return false;
        }
        // 简单标识符通常是以一个字母开头，后面跟着字母或数字。
        // 并且不包含出现在 JSON 中的特殊字符，如“{”、“[”等。
        return str.matches("^[a-zA-Z][a-zA-Z0-9]*$");
    }

    /**
     * 比较两个 ComponentDescriptor 对象是否相等，忽略标签字段。用于确定一条规则的名称是否与默认名称匹配。
     */
    private static boolean descriptorsEqualIgnoringLabel(ComponentDescriptor d1, ComponentDescriptor d2) {
        if (d1 == d2) {
            return true;
        }
        if (d1 == null || d2 == null) {
            return false;
        }
        // 比较类型
        if (!Objects.equals(d1.getType(), d2.getType())) {
            return false;
        }
        // 比较参数（忽略我们添加的__customName）
        Map<String, Object> params1 = new LinkedHashMap<>(d1.getParameters());
        params1.remove("__customName");
        Map<String, Object> params2 = new LinkedHashMap<>(d2.getParameters());
        params2.remove("__customName");
        if (!Objects.equals(params1, params2)) {
            return false;
        }
        // 比较组件（递归地，忽略标签）
        List<ComponentDescriptor> comps1 = d1.getComponents();
        List<ComponentDescriptor> comps2 = d2.getComponents();
        if (comps1.size() != comps2.size()) {
            return false;
        }
        for (int i = 0; i < comps1.size(); i++) {
            if (!descriptorsEqualIgnoringLabel(comps1.get(i), comps2.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static final class FieldExtractor {

        private static Map<String, Object> extract(Rule rule) {
            Map<String, Object> values = new LinkedHashMap<>();
            Class<?> type = rule.getClass();
            while (type != null && !type.equals(Object.class)) {
                for (Field field : type.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || Modifier.isTransient(field.getModifiers())
                            || field.isSynthetic()) {
                        continue;
                    }
                    Class<?> declaringClass = field.getDeclaringClass();
                    if (declaringClass.equals(Rule.class) || Modifier.isAbstract(declaringClass.getModifiers())) {
                        continue;
                    }
                    field.setAccessible(true);
                    Object value;
                    try {
                        value = field.get(rule);
                    } catch (IllegalAccessException ex) {
                        continue;
                    }
                    if (value == null) {
                        continue;
                    }
                    if (shouldIgnore(field.getName())) {
                        continue;
                    }
                    String key = field.getName();
                    values.put(key, value);
                    // 从复合指标/规则中提取嵌套组件。有些规则将复合指标（如 CrossIndicator）作为字段存储，但其构造方法会接收各个单独的组件。我们需要通过
                    // getter 方法提取这些嵌套组件，以便与构造方法的签名相匹配。
                    extractNestedComponents(value, key, values);
                }
                type = type.getSuperclass();
            }
            return values;
        }

        /**
         * 通过反射机制从复合指标或规则中提取嵌套组件。
         *
         * <p>
         * 有些规则将复合指标（如
         * {@link CrossIndicator}）作为字段进行存储，但其构造方法会分别接收各个组成部分作为参数。例如，{@link CrossedUpIndicatorRule}
         * 存储一个 {@code CrossIndicator} 字段，但其构造方法需要两个独立的 {@code Indicator<Num>} 参数。
         *
         * <p>
         * 该方法通过反射技术来查找返回 {@link Indicator} 或 {@link Rule} 类型的 getter
         * 方法，并提取这些嵌套组件，以便在反序列化过程中与构造方法的参数进行匹配。
         *
         * @param value    字段值（可能是复合指标或规则）
         * @param fieldKey 该字段名称将用作嵌套组件键的前缀。
         * @param values   将提取的组件添加到地图中
         */
        private static void extractNestedComponents(Object value, String fieldKey, Map<String, Object> values) {
            if (value == null) {
                return;
            }

            Class<?> valueClass = value.getClass();
            Method[] methods = valueClass.getMethods();

            // 按名称对排序方法进行排序，以确保一致的排序顺序
            Arrays.sort(methods, Comparator.comparing(Method::getName));

            for (Method method : methods) {
                // 查找获取方法（无参数，返回类型为 Indicator 或 Rule）
                if (method.getParameterCount() != 0) {
                    continue;
                }

                String methodName = method.getName();
                // 如果不符合获取器要求（不以“get”开头或返回类型错误），则跳过
                if (!methodName.startsWith("get") || methodName.length() <= 3) {
                    continue;
                }

                Class<?> returnType = method.getReturnType();
                // 检查返回类型是否为 Indicator 或 Rule（或可以从它们赋值得到）
                boolean isIndicator = Indicator.class.isAssignableFrom(returnType);
                boolean isRule = Rule.class.isAssignableFrom(returnType);

                if (!isIndicator && !isRule) {
                    continue;
                }

                // 如果这只是字段自身的获取器（会导致无限递归），则跳过。我们寻找的是返回嵌套组件的获取器，而不是字段本身。
                if (methodName.equals("getClass") || methodName.equals("getBarSeries")) {
                    continue;
                }

                try {
                    Object nestedValue = method.invoke(value);
                    if (nestedValue != null) {
                        // 使用方法名称（不带“get”前缀，小写字母）作为后缀。
                        String suffix = methodName.substring(3); // 删除“get”前缀
                        String nestedKey = fieldKey + "." + Character.toLowerCase(suffix.charAt(0))
                                + suffix.substring(1);
                        values.put(nestedKey, nestedValue);
                    }
                } catch (IllegalAccessException | InvocationTargetException ex) {
                    // 跳过无法调用的方法
                    continue;
                }
            }
        }

        private static boolean shouldIgnore(String name) {
            // 忽略常量（所有大写字段名称）
            return name.equals(name.toUpperCase());
        }
    }

    private static final class IndicatorIntrospector {

        private static Class<?> resolveValueType(Class<?> indicatorType) {
            for (Class<?> current = indicatorType; current != null
                    && !current.equals(Object.class); current = current.getSuperclass()) {
                Type generic = current.getGenericSuperclass();
                if (generic instanceof ParameterizedType parameterized) {
                    Type raw = parameterized.getRawType();
                    if (raw instanceof Class<?> rawClass && Indicator.class.isAssignableFrom(rawClass)) {
                        Type[] arguments = parameterized.getActualTypeArguments();
                        if (arguments.length == 1 && arguments[0] instanceof Class<?> valueType) {
                            return valueType;
                        }
                    }
                }
            }
            return null;
        }
    }
}
