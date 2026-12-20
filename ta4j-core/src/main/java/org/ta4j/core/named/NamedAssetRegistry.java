/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.named;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import org.ta4j.core.BaseStrategy;
import org.ta4j.core.serialization.ComponentDescriptor;
import org.ta4j.core.strategy.named.NamedStrategy;

/**
 * 不可变注册表，用于紧凑型、命名的 Ta4j 组件简写形式。
 * <p>
 * 该注册表将诸如 {@code SMA(7)} 或 {@code CrossedUp(SMA(7),SMA(21))} 这样的表达式扩展为规范的
 * {@link ComponentDescriptor} 树结构。序列化与重建仍然使用现有的描述符模型；简写形式仅用于编写和压缩导出。
 * <p>
 * 别名是通过 {@link NamedAssetKind} 来划分范围的，因此当上下文能够明确表达含义时，相同的别名可以重复用于不同的组件族。
 *
 * @since 0.23.1
 */
public final class NamedAssetRegistry {

    private static final Pattern JSON_NUMBER_LITERAL = Pattern
            .compile("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?");
    private static final Pattern JSON_INTEGER_LITERAL = Pattern.compile("-?(?:0|[1-9]\\d*)");
    private static final int MAX_PLAIN_NUMBER_SCALE = 1024;
    private static final AtomicReference<NamedAssetRegistry> DEFAULT_REGISTRY = new AtomicReference<>();

    private final Map<NamedAssetKind, Map<String, Binding>> bindings;

    private NamedAssetRegistry(Map<NamedAssetKind, ? extends Map<String, Binding>> bindings) {
        EnumMap<NamedAssetKind, Map<String, Binding>> copied = new EnumMap<>(NamedAssetKind.class);
        for (NamedAssetKind kind : NamedAssetKind.values()) {
            Map<String, Binding> byAlias = bindings.get(kind);
            if (byAlias == null) {
                byAlias = Map.of();
            }
            copied.put(kind, Collections.unmodifiableMap(new LinkedHashMap<>(byAlias)));
        }
        this.bindings = Collections.unmodifiableMap(copied);
    }

    /**
     * 返回包含 ta4j 内置简写绑定以及通过 {@link ServiceLoader} 可获得的任何 {@link NamedAssetProvider}
     * 绑定的默认注册表。
     *
     * @return 不可变默认注册表
     * @since 0.23.1
     */
    public static NamedAssetRegistry defaultRegistry() {
        NamedAssetRegistry existing = DEFAULT_REGISTRY.get();
        if (existing != null) {
            return existing;
        }
        Builder builder = builder().withDefaults();
        for (NamedAssetProvider provider : ServiceLoader.load(NamedAssetProvider.class)) {
            provider.registerNamedAssets(builder);
        }
        NamedAssetRegistry created = builder.build();
        if (DEFAULT_REGISTRY.compareAndSet(null, created)) {
            return created;
        }
        return DEFAULT_REGISTRY.get();
    }

    /**
     * 创建一个新的可修改的构建器。构建的注册表是不可修改的。
     *
     * @return 构建器
     * @since 0.23.1
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * 将简略表达扩展为描述性文本。
     *
     * @param kind       自有资产家族
     * @param expression 简写表达式
     * @return 规范描述符
     * @since 0.23.1
     */
    public ComponentDescriptor toDescriptor(NamedAssetKind kind, String expression) {
        return toDescriptor(kind, expression, kind.name().toLowerCase());
    }

    /**
     * 将简略表达扩展为描述性文本。
     *
     * @param kind       自有资产家族
     * @param expression 简写表达式
     * @param location   在验证错误中使用的位置
     * @return 规范描述符
     * @since 0.23.1
     */
    public ComponentDescriptor toDescriptor(NamedAssetKind kind, String expression, String location) {
        Objects.requireNonNull(kind, "kind");
        ParsedExpression parsed = new Parser(expression, location).parseExpressionDocument();
        return toDescriptor(kind, parsed, location);
    }

    /**
     * 返回该资产家族是否注册了别名。
     *
     * @param kind  自有资产家族
     * @param alias 简写别名，无参数
     * @return {@code true} 当别名存在绑定时
     * @since 0.30.2
     */
    public boolean isRegistered(NamedAssetKind kind, String alias) {
        Objects.requireNonNull(kind, "kind");
        return alias != null && bindings.getOrDefault(kind, Map.of()).containsKey(alias);
    }

    /**
     * 尝试将描述符转换为简洁的表达形式。
     *
     * @param kind       自有资产家族
     * @param descriptor 要渲染的描述符。
     * @return 当注册的格式器识别到该描述符时的简写表达式
     * @since 0.23.1
     */
    public Optional<String> toExpression(NamedAssetKind kind, ComponentDescriptor descriptor) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(descriptor, "descriptor");
        Map<String, Binding> byAlias = bindings.getOrDefault(kind, Map.of());
        for (Binding binding : byAlias.values()) {
            Optional<String> expression = binding.formatter().format(descriptor, this);
            if (expression.isPresent()) {
                return expression;
            }
        }
        return Optional.empty();
    }

    /**
     * 在逗号分隔的简写列表中，不要将逗号分割到函数调用或字符串字面量中的嵌套部分。
     *
     * @param text 列表文本
     * @return 不可更改的顶级条目列表。
     * @since 0.23.1
     */
    public List<String> splitTopLevel(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return Collections.unmodifiableList(Parser.splitTopLevel(text, "expression list"));
    }

    /**
     * 以确定的注册顺序，返回某一资产家族的注册别名。
     *
     * <p>
     * 此只读视图支持诸如命令行目录之类的发现界面，而不会暴露注册表绑定或重建的内部机制。
     *
     * @param kind 资产家族
     * @return 不可修改的注册别名列表
     * @since 0.29.1
     */
    public List<String> aliases(NamedAssetKind kind) {
        Objects.requireNonNull(kind, "kind");
        return List.copyOf(bindings.getOrDefault(kind, Map.of()).keySet());
    }

    private ComponentDescriptor toDescriptor(NamedAssetKind kind, ParsedExpression parsed, String location) {
        Binding binding = bindings.getOrDefault(kind, Map.of()).get(parsed.alias());
        if (binding == null) {
            if (kind == NamedAssetKind.STRATEGY && parsed.arguments().isEmpty() && parsed.alias().contains("_")) {
                return ComponentDescriptor.builder()
                        .withType(NamedStrategy.SERIALIZED_TYPE)
                        .withLabel(parsed.alias())
                        .build();
            }
            if (kind == NamedAssetKind.ANALYSIS_CRITERION && parsed.arguments().isEmpty()) {
                return ComponentDescriptor.typeOnly(parsed.alias());
            }
            throw new IllegalArgumentException(
                    "Unknown named " + displayKind(kind) + " alias at " + location + ": " + parsed.alias());
        }
        Arguments arguments = new Arguments(this, binding, parsed.arguments(), location);
        return binding.factory().create(arguments);
    }

    private static String displayKind(NamedAssetKind kind) {
        return switch (kind) {
        case ANALYSIS_CRITERION -> "analysis criterion";
        case INDICATOR -> "indicator";
        case RULE -> "rule";
        case STRATEGY -> "strategy";
        };
    }

    private static ComponentDescriptor descriptor(String type) {
        return ComponentDescriptor.builder().withType(type).build();
    }

    private static ComponentDescriptor indicatorDescriptor(String type, ComponentDescriptor base, int barCount) {
        return ComponentDescriptor.builder()
                .withType(type)
                .withParameters(Map.of("barCount", barCount))
                .addComponent(base)
                .build();
    }

    private static ComponentDescriptor constantDescriptor(String value) {
        return ComponentDescriptor.builder()
                .withType("ConstantIndicator")
                .withParameters(Map.of("value", value))
                .build();
    }

    private static ComponentDescriptor comparisonRule(String type, Arguments arguments) {
        arguments.requireCount(2);
        ComponentDescriptor first = arguments.indicatorDescriptor(0);
        ComponentDescriptor second = arguments.indicatorOrNumericDescriptor(1);
        return ComponentDescriptor.builder().withType(type).addComponent(first).addComponent(second).build();
    }

    private static ComponentDescriptor compositeRule(String type, Arguments arguments) {
        arguments.requireCount(2);
        ComponentDescriptor first = arguments.ruleDescriptor(0);
        ComponentDescriptor second = arguments.ruleDescriptor(1);
        return ComponentDescriptor.builder().withType(type).addComponent(first).addComponent(second).build();
    }

    private static ComponentDescriptor stopRule(String type, String parameter, Arguments arguments) {
        arguments.requireCount(1);
        return ComponentDescriptor.builder()
                .withType(type)
                .withParameters(Map.of(parameter, arguments.finiteNumberText(0)))
                .addComponent(descriptor("ClosePriceIndicator"))
                .build();
    }

    private static ComponentDescriptor smaStrategy(Arguments arguments) {
        arguments.requireCount(2);
        int fast = arguments.positiveInt(0);
        int slow = arguments.positiveInt(1);
        ComponentDescriptor fastSma = indicatorDescriptor("SMAIndicator", descriptor("ClosePriceIndicator"), fast);
        ComponentDescriptor slowSma = indicatorDescriptor("SMAIndicator", descriptor("ClosePriceIndicator"), slow);
        ComponentDescriptor entry = ComponentDescriptor.builder()
                .withType("CrossedUpIndicatorRule")
                .withLabel("entry")
                .addComponent(fastSma)
                .addComponent(slowSma)
                .build();
        ComponentDescriptor exit = ComponentDescriptor.builder()
                .withType("CrossedDownIndicatorRule")
                .withLabel("exit")
                .addComponent(fastSma)
                .addComponent(slowSma)
                .build();
        return ComponentDescriptor.builder()
                .withType(BaseStrategy.class.getSimpleName())
                .withLabel("SMA(" + fast + "," + slow + ")")
                .withParameters(Map.of("unstableBars", slow))
                .addComponent(entry)
                .addComponent(exit)
                .build();
    }

    private static ComponentDescriptor movingAverageIndicator(String type, Arguments arguments) {
        if (arguments.size() == 1) {
            int barCount = arguments.positiveInt(0);
            return indicatorDescriptor(type, descriptor("ClosePriceIndicator"), barCount);
        }
        arguments.requireCount(2);
        ComponentDescriptor base = arguments.indicatorDescriptor(0);
        int barCount = arguments.positiveInt(1);
        return indicatorDescriptor(type, base, barCount);
    }

    private static Optional<String> closePriceExpression(ComponentDescriptor descriptor, NamedAssetRegistry registry) {
        if ("ClosePriceIndicator".equals(descriptor.getType()) && descriptor.getComponents().isEmpty()
                && descriptor.getParameters().isEmpty()) {
            return Optional.of("ClosePrice");
        }
        return Optional.empty();
    }

    private static Optional<String> movingAverageExpression(String alias, String type, ComponentDescriptor descriptor,
            NamedAssetRegistry registry) {
        if (!type.equals(descriptor.getType()) || descriptor.getComponents().size() != 1) {
            return Optional.empty();
        }
        Integer barCount = intParameter(descriptor, "barCount");
        if (barCount == null) {
            return Optional.empty();
        }
        ComponentDescriptor base = descriptor.getComponents().get(0);
        if (isClosePrice(base)) {
            return Optional.of(alias + "(" + barCount + ")");
        }
        Optional<String> baseExpression = registry.toExpression(NamedAssetKind.INDICATOR, base);
        return baseExpression.map(expression -> alias + "(" + expression + "," + barCount + ")");
    }

    private static Optional<String> comparisonRuleExpression(String alias, String type, ComponentDescriptor descriptor,
            NamedAssetRegistry registry) {
        if (!type.equals(descriptor.getType()) || descriptor.getComponents().size() != 2) {
            return Optional.empty();
        }
        Optional<String> first = registry.toExpression(NamedAssetKind.INDICATOR, descriptor.getComponents().get(0));
        Optional<String> second = indicatorOrConstantExpression(descriptor.getComponents().get(1), registry);
        if (first.isPresent() && second.isPresent()) {
            return Optional.of(alias + "(" + first.get() + "," + second.get() + ")");
        }
        return Optional.empty();
    }

    private static Optional<String> compositeRuleExpression(String alias, String type, ComponentDescriptor descriptor,
            NamedAssetRegistry registry) {
        if (!type.equals(descriptor.getType()) || descriptor.getComponents().size() != 2) {
            return Optional.empty();
        }
        Optional<String> first = registry.toExpression(NamedAssetKind.RULE, descriptor.getComponents().get(0));
        Optional<String> second = registry.toExpression(NamedAssetKind.RULE, descriptor.getComponents().get(1));
        if (first.isPresent() && second.isPresent()) {
            return Optional.of(alias + "(" + first.get() + "," + second.get() + ")");
        }
        return Optional.empty();
    }

    private static Optional<String> smaCrossRuleExpression(String alias, String type, ComponentDescriptor descriptor,
            boolean reverseComponents) {
        if (!type.equals(descriptor.getType()) || descriptor.getComponents().size() != 2) {
            return Optional.empty();
        }
        ComponentDescriptor first = reverseComponents ? descriptor.getComponents().get(1)
                : descriptor.getComponents().get(0);
        ComponentDescriptor second = reverseComponents ? descriptor.getComponents().get(0)
                : descriptor.getComponents().get(1);
        Integer fast = simpleSmaBarCount(first);
        Integer slow = simpleSmaBarCount(second);
        if (fast == null || slow == null) {
            return Optional.empty();
        }
        return Optional.of(alias + "(" + fast + "," + slow + ")");
    }

    private static Optional<String> stopRuleExpression(String alias, String type, String parameter,
            ComponentDescriptor descriptor) {
        if (!type.equals(descriptor.getType()) || descriptor.getComponents().size() != 1
                || !isClosePrice(descriptor.getComponents().get(0))) {
            return Optional.empty();
        }
        Object value = descriptor.getParameters().get(parameter);
        if (value == null) {
            return Optional.empty();
        }
        return Optional.of(alias + "(" + value + ")");
    }

    private static Optional<String> smaStrategyExpression(ComponentDescriptor descriptor) {
        if (!BaseStrategy.class.getSimpleName().equals(descriptor.getType())
                || descriptor.getComponents().size() != 2) {
            return Optional.empty();
        }
        ComponentDescriptor entry = descriptor.getComponents().get(0);
        ComponentDescriptor exit = descriptor.getComponents().get(1);
        if (!"entry".equals(entry.getLabel()) || !"exit".equals(exit.getLabel())) {
            return Optional.empty();
        }
        if (!"CrossedUpIndicatorRule".equals(entry.getType()) || !"CrossedDownIndicatorRule".equals(exit.getType())) {
            return Optional.empty();
        }
        Integer entryFast = entry.getComponents().size() == 2 ? simpleSmaBarCount(entry.getComponents().get(0)) : null;
        Integer entrySlow = entry.getComponents().size() == 2 ? simpleSmaBarCount(entry.getComponents().get(1)) : null;
        Integer exitFast = exit.getComponents().size() == 2 ? simpleSmaBarCount(exit.getComponents().get(0)) : null;
        Integer exitSlow = exit.getComponents().size() == 2 ? simpleSmaBarCount(exit.getComponents().get(1)) : null;
        boolean exitMatchesSameOrder = entryFast != null && entrySlow != null && entryFast.equals(exitFast)
                && entrySlow.equals(exitSlow);
        boolean exitMatchesSerializedCrossDownOrder = entryFast != null && entrySlow != null
                && entryFast.equals(exitSlow) && entrySlow.equals(exitFast);
        if (!exitMatchesSameOrder && !exitMatchesSerializedCrossDownOrder) {
            return Optional.empty();
        }
        return Optional.of("SMA(" + entryFast + "," + entrySlow + ")");
    }

    private static Optional<String> criterionExpression(String alias, String type, ComponentDescriptor descriptor) {
        String descriptorType = descriptor.getType();
        String simpleType = type.substring(type.lastIndexOf('.') + 1);
        if (type.equals(descriptorType) || simpleType.equals(descriptorType)
                || descriptorType != null && descriptorType.endsWith('.' + simpleType)) {
            if (descriptor.getParameters().isEmpty() && descriptor.getComponents().isEmpty()) {
                return Optional.of(alias);
            }
        }
        return Optional.empty();
    }

    private static Optional<String> indicatorOrConstantExpression(ComponentDescriptor descriptor,
            NamedAssetRegistry registry) {
        if ("ConstantIndicator".equals(descriptor.getType())) {
            Object value = descriptor.getParameters().get("value");
            if (value != null) {
                return Optional.of(value.toString());
            }
        }
        return registry.toExpression(NamedAssetKind.INDICATOR, descriptor);
    }

    private static boolean isClosePrice(ComponentDescriptor descriptor) {
        return descriptor != null && "ClosePriceIndicator".equals(descriptor.getType())
                && descriptor.getComponents().isEmpty();
    }

    private static Integer simpleSmaBarCount(ComponentDescriptor descriptor) {
        if (descriptor == null || !"SMAIndicator".equals(descriptor.getType()) || descriptor.getComponents().size() != 1
                || !isClosePrice(descriptor.getComponents().get(0))) {
            return null;
        }
        return intParameter(descriptor, "barCount");
    }

    private static Integer intParameter(ComponentDescriptor descriptor, String key) {
        Object value = descriptor.getParameters().get(key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value != null) {
            try {
                return Integer.parseInt(value.toString());
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }

    /**
     * 为不可变命名资产注册表提供构建工具。
     *
     * @since 0.23.1
     */
    public static final class Builder {

        private final EnumMap<NamedAssetKind, LinkedHashMap<String, Binding>> bindings = new EnumMap<>(
                NamedAssetKind.class);

        private Builder() {
            for (NamedAssetKind kind : NamedAssetKind.values()) {
                bindings.put(kind, new LinkedHashMap<>());
            }
        }

        /**
         * 添加了 ta4j 的内置简写绑定。
         *
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder withDefaults() {
            registerIndicator("ClosePrice", List.of(), args -> {
                args.requireCount(0);
                return descriptor("ClosePriceIndicator");
            }, NamedAssetRegistry::closePriceExpression);
            registerIndicator("ClosePriceIndicator", List.of(), args -> {
                args.requireCount(0);
                return descriptor("ClosePriceIndicator");
            }, DescriptorFormatter.none());
            registerIndicator("SMA", List.of("barCount"), args -> movingAverageIndicator("SMAIndicator", args),
                    (descriptor, registry) -> movingAverageExpression("SMA", "SMAIndicator", descriptor, registry));
            registerIndicator("EMA", List.of("barCount"), args -> movingAverageIndicator("EMAIndicator", args),
                    (descriptor, registry) -> movingAverageExpression("EMA", "EMAIndicator", descriptor, registry));
            registerIndicator("RSI", List.of("barCount"), args -> movingAverageIndicator("RSIIndicator", args),
                    (descriptor, registry) -> movingAverageExpression("RSI", "RSIIndicator", descriptor, registry));

            registerRule("SmaCrossUp", List.of("fast", "slow"), args -> {
                args.requireCount(2);
                ComponentDescriptor fast = indicatorDescriptor("SMAIndicator", descriptor("ClosePriceIndicator"),
                        args.positiveInt(0));
                ComponentDescriptor slow = indicatorDescriptor("SMAIndicator", descriptor("ClosePriceIndicator"),
                        args.positiveInt(1));
                return ComponentDescriptor.builder()
                        .withType("CrossedUpIndicatorRule")
                        .addComponent(fast)
                        .addComponent(slow)
                        .build();
            }, (descriptor, registry) -> smaCrossRuleExpression("SmaCrossUp", "CrossedUpIndicatorRule", descriptor,
                    false));
            registerRule("SmaCrossDown", List.of("fast", "slow"), args -> {
                args.requireCount(2);
                ComponentDescriptor fast = indicatorDescriptor("SMAIndicator", descriptor("ClosePriceIndicator"),
                        args.positiveInt(0));
                ComponentDescriptor slow = indicatorDescriptor("SMAIndicator", descriptor("ClosePriceIndicator"),
                        args.positiveInt(1));
                return ComponentDescriptor.builder()
                        .withType("CrossedDownIndicatorRule")
                        .addComponent(fast)
                        .addComponent(slow)
                        .build();
            }, (descriptor, registry) -> smaCrossRuleExpression("SmaCrossDown", "CrossedDownIndicatorRule", descriptor,
                    false));
            registerRule("And", List.of("left", "right"), args -> compositeRule("AndRule", args),
                    (descriptor, registry) -> compositeRuleExpression("And", "AndRule", descriptor, registry));
            registerRule("AndRule", List.of("left", "right"), args -> compositeRule("AndRule", args),
                    DescriptorFormatter.none());
            registerRule("Or", List.of("left", "right"), args -> compositeRule("OrRule", args),
                    (descriptor, registry) -> compositeRuleExpression("Or", "OrRule", descriptor, registry));
            registerRule("OrRule", List.of("left", "right"), args -> compositeRule("OrRule", args),
                    DescriptorFormatter.none());
            registerRule("CrossedUp", List.of("indicator", "thresholdOrIndicator"),
                    args -> comparisonRule("CrossedUpIndicatorRule", args),
                    (descriptor, registry) -> comparisonRuleExpression("CrossedUp", "CrossedUpIndicatorRule",
                            descriptor, registry));
            registerRule("CrossedUpIndicatorRule", List.of("indicator", "thresholdOrIndicator"),
                    args -> comparisonRule("CrossedUpIndicatorRule", args), DescriptorFormatter.none());
            registerRule("CrossedDown", List.of("indicator", "thresholdOrIndicator"),
                    args -> comparisonRule("CrossedDownIndicatorRule", args),
                    (descriptor, registry) -> comparisonRuleExpression("CrossedDown", "CrossedDownIndicatorRule",
                            descriptor, registry));
            registerRule("CrossedDownIndicatorRule", List.of("indicator", "thresholdOrIndicator"),
                    args -> comparisonRule("CrossedDownIndicatorRule", args), DescriptorFormatter.none());
            registerRule("Over", List.of("indicator", "thresholdOrIndicator"),
                    args -> comparisonRule("OverIndicatorRule", args), (descriptor,
                            registry) -> comparisonRuleExpression("Over", "OverIndicatorRule", descriptor, registry));
            registerRule("OverIndicatorRule", List.of("indicator", "thresholdOrIndicator"),
                    args -> comparisonRule("OverIndicatorRule", args), DescriptorFormatter.none());
            registerRule("Under", List.of("indicator", "thresholdOrIndicator"),
                    args -> comparisonRule("UnderIndicatorRule", args), (descriptor,
                            registry) -> comparisonRuleExpression("Under", "UnderIndicatorRule", descriptor, registry));
            registerRule("UnderIndicatorRule", List.of("indicator", "thresholdOrIndicator"),
                    args -> comparisonRule("UnderIndicatorRule", args), DescriptorFormatter.none());
            registerRule("StopLoss", List.of("lossPercentage"),
                    args -> stopRule("StopLossRule", "lossPercentage", args), (descriptor,
                            registry) -> stopRuleExpression("StopLoss", "StopLossRule", "lossPercentage", descriptor));
            registerRule("StopLossRule", List.of("lossPercentage"),
                    args -> stopRule("StopLossRule", "lossPercentage", args), DescriptorFormatter.none());
            registerRule("StopGain", List.of("gainPercentage"),
                    args -> stopRule("StopGainRule", "gainPercentage", args), (descriptor,
                            registry) -> stopRuleExpression("StopGain", "StopGainRule", "gainPercentage", descriptor));
            registerRule("StopGainRule", List.of("gainPercentage"),
                    args -> stopRule("StopGainRule", "gainPercentage", args), DescriptorFormatter.none());

            registerStrategy("SMA", List.of("fast", "slow"), NamedAssetRegistry::smaStrategy,
                    (descriptor, registry) -> smaStrategyExpression(descriptor));

            registerCriterion("NetProfit", "org.ta4j.core.criteria.pnl.NetProfitCriterion");
            registerCriterion("GrossReturn", "org.ta4j.core.criteria.pnl.GrossReturnCriterion");
            registerCriterion("NetReturn", "org.ta4j.core.criteria.pnl.NetReturnCriterion");
            registerCriterion("MaximumDrawdown", "org.ta4j.core.criteria.drawdown.MaximumDrawdownCriterion");
            registerCriterion("ReturnOverMaxDrawdown",
                    "org.ta4j.core.criteria.drawdown.ReturnOverMaxDrawdownCriterion");
            registerCriterion("SharpeRatio", "org.ta4j.core.criteria.SharpeRatioCriterion");
            registerCriterion("SortinoRatio", "org.ta4j.core.criteria.SortinoRatioCriterion");
            registerCriterion("TotalFees", "org.ta4j.core.criteria.commissions.TotalFeesCriterion");
            registerCriterion("NumberOfPositions", "org.ta4j.core.criteria.NumberOfPositionsCriterion");
            return this;
        }

        /**
         * 注册一个指标简写绑定。
         *
         * @param alias          简写别名
         * @param parameterNames 已记录的参数名称
         * @param factory        描述符工厂
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder registerIndicator(String alias, List<String> parameterNames, DescriptorFactory factory) {
            return register(NamedAssetKind.INDICATOR, alias, parameterNames, factory);
        }

        /**
         * 注册一个指标简写绑定。
         *
         * @param alias          简写别名
         * @param parameterNames 已记录的参数名称
         * @param factory        描述符工厂
         * @param formatter      可选的紧凑格式器
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder registerIndicator(String alias, List<String> parameterNames, DescriptorFactory factory,
                DescriptorFormatter formatter) {
            return register(NamedAssetKind.INDICATOR, alias, parameterNames, factory, formatter);
        }

        /**
         * 注册了一个规则简写绑定。
         *
         * @param alias          简写别名
         * @param parameterNames 已记录的参数名称
         * @param factory        描述符工厂
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder registerRule(String alias, List<String> parameterNames, DescriptorFactory factory) {
            return register(NamedAssetKind.RULE, alias, parameterNames, factory);
        }

        /**
         * 注册了一个规则简写绑定。
         *
         * @param alias          简写别名
         * @param parameterNames 已记录的参数名称
         * @param factory        描述符工厂
         * @param formatter      可选的紧凑格式器
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder registerRule(String alias, List<String> parameterNames, DescriptorFactory factory,
                DescriptorFormatter formatter) {
            return register(NamedAssetKind.RULE, alias, parameterNames, factory, formatter);
        }

        /**
         * 注册策略简写绑定。
         *
         * @param alias          简写别名
         * @param parameterNames 已记录的参数名称
         * @param factory        描述符工厂
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder registerStrategy(String alias, List<String> parameterNames, DescriptorFactory factory) {
            return register(NamedAssetKind.STRATEGY, alias, parameterNames, factory);
        }

        /**
         * 注册策略简写绑定。
         *
         * @param alias          简写别名
         * @param parameterNames 已记录的参数名称
         * @param factory        描述符工厂
         * @param formatter      可选的紧凑格式器
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder registerStrategy(String alias, List<String> parameterNames, DescriptorFactory factory,
                DescriptorFormatter formatter) {
            return register(NamedAssetKind.STRATEGY, alias, parameterNames, factory, formatter);
        }

        /**
         * 注册了一个分析指标的简写绑定。
         *
         * @param alias          简写别名
         * @param parameterNames 已记录的参数名称
         * @param factory        描述符工厂
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder registerAnalysisCriterion(String alias, List<String> parameterNames, DescriptorFactory factory) {
            return register(NamedAssetKind.ANALYSIS_CRITERION, alias, parameterNames, factory);
        }

        /**
         * 注册了一个分析指标的简写绑定。
         *
         * @param alias          简写别名
         * @param parameterNames 已记录的参数名称
         * @param factory        描述符工厂
         * @param formatter      可选的紧凑格式器
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder registerAnalysisCriterion(String alias, List<String> parameterNames, DescriptorFactory factory,
                DescriptorFormatter formatter) {
            return register(NamedAssetKind.ANALYSIS_CRITERION, alias, parameterNames, factory, formatter);
        }

        /**
         * 记录了简写绑定信息。
         *
         * @param kind           资产类型
         * @param alias          简写别名
         * @param parameterNames 已记录的参数名称
         * @param factory        描述符工厂
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder register(NamedAssetKind kind, String alias, List<String> parameterNames,
                DescriptorFactory factory) {
            return register(kind, alias, parameterNames, factory, DescriptorFormatter.none());
        }

        /**
         * 记录了简写绑定信息。
         *
         * @param kind           资产类型
         * @param alias          简写别名
         * @param parameterNames 已记录的参数名称
         * @param factory        描述符工厂
         * @param formatter      可选的紧凑格式器
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder register(NamedAssetKind kind, String alias, List<String> parameterNames,
                DescriptorFactory factory, DescriptorFormatter formatter) {
            Objects.requireNonNull(kind, "kind");
            requireAlias(alias);
            Objects.requireNonNull(parameterNames, "parameterNames");
            Objects.requireNonNull(factory, "factory");
            Objects.requireNonNull(formatter, "formatter");
            LinkedHashMap<String, Binding> byAlias = bindings.get(kind);
            if (byAlias.containsKey(alias)) {
                throw new IllegalArgumentException(
                        "Named " + displayKind(kind) + " alias already registered: " + alias);
            }
            byAlias.put(alias, new Binding(alias, List.copyOf(parameterNames), factory, formatter));
            return this;
        }

        /**
         * 构建不可更改的注册表。
         *
         * @return 注册
         * @since 0.23.1
         */
        public NamedAssetRegistry build() {
            return new NamedAssetRegistry(bindings);
        }

        private Builder registerCriterion(String alias, String type) {
            return registerAnalysisCriterion(alias, List.of(), args -> {
                args.requireCount(0);
                return ComponentDescriptor.typeOnly(type);
            }, (descriptor, registry) -> criterionExpression(alias, type, descriptor));
        }

        private static void requireAlias(String alias) {
            if (alias == null || alias.isBlank()) {
                throw new IllegalArgumentException("Named asset alias cannot be blank");
            }
            if (!Parser.isIdentifier(alias)) {
                throw new IllegalArgumentException("Invalid named asset alias: " + alias);
            }
        }
    }

    /**
     * 将解析表达式参数转换为描述符的函数。
     *
     * @since 0.23.1
     */
    @FunctionalInterface
    public interface DescriptorFactory {

        /**
         * 从解析的表达式参数构建描述符。
         *
         * @param arguments 解析参数
         * @return 描述符
         * @since 0.23.1
         */
        ComponentDescriptor create(Arguments arguments);
    }

    /**
     * 在可能的情况下，将描述符渲染为简洁的表达式的格式化器。
     *
     * @since 0.23.1
     */
    @FunctionalInterface
    public interface DescriptorFormatter {

        /**
         * 永不匹配的格式化器。
         *
         * @return 无操作格式化器
         * @since 0.23.1
         */
        static DescriptorFormatter none() {
            return (descriptor, registry) -> Optional.empty();
        }

        /**
         * 尝试渲染描述符。
         *
         * @param descriptor 描述符
         * @param registry   注册嵌套描述符格式
         * @return 匹配表达式
         * @since 0.23.1
         */
        Optional<String> format(ComponentDescriptor descriptor, NamedAssetRegistry registry);
    }

    /**
     * 对解析后的简式参数进行类型化视图处理。
     *
     * @since 0.23.1
     */
    public static final class Arguments {

        private final NamedAssetRegistry registry;
        private final Binding binding;
        private final List<ParsedArgument> arguments;
        private final String location;

        private Arguments(NamedAssetRegistry registry, Binding binding, List<ParsedArgument> arguments,
                String location) {
            this.registry = registry;
            this.binding = binding;
            this.arguments = arguments;
            this.location = location;
        }

        /**
         * @return 解析参数的数量
         * @since 0.23.1
         */
        public int size() {
            return arguments.size();
        }

        /**
         * @return 别名正在扩展中
         * @since 0.23.1
         */
        public String alias() {
            return binding.alias();
        }

        /**
         * 需要精确的参数数量。
         *
         * @param expected 预期计数
         * @since 0.23.1
         */
        public void requireCount(int expected) {
            if (arguments.size() != expected) {
                throw new IllegalArgumentException("Expected " + expected + " argument(s) at " + location + " for "
                        + binding.alias() + " but found " + arguments.size());
            }
        }

        /**
         * 读取一个正整数参数。
         *
         * @param index 参数索引
         * @return 正整数
         * @since 0.23.1
         */
        public int positiveInt(int index) {
            int value = intValue(index);
            if (value <= 0) {
                throw new IllegalArgumentException(
                        "Expected integer value > 0 at " + argLocation(index) + ": " + value);
            }
            return value;
        }

        /**
         * 读取一个整数参数。
         *
         * @param index 参数索引
         * @return 整数
         * @since 0.23.1
         */
        public int intValue(int index) {
            String text = literalText(index);
            if (!isIntegerLiteral(text)) {
                throw new IllegalArgumentException("Expected integer value at " + argLocation(index) + ": " + text);
            }
            try {
                return Integer.parseInt(text);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Expected integer value at " + argLocation(index) + ": " + text, ex);
            }
        }

        /**
         * 读取一个字面字符串参数。
         * <p>
         * 引用的值在返回时不会进行转义处理。原始值会原封不动地返回，因此自定义绑定可以使用类似枚举的变量，如 {@code LONG}，而无需使用引号。
         *
         * @param index 参数索引
         * @return 字符串参数
         * @since 0.23.1
         */
        public String stringValue(int index) {
            return literalText(index);
        }

        /**
         * 将有限制的 JSON 格式数字作为文本读取。
         *
         * @param index 参数索引
         * @return 标准化数字文本，在需要时使用科学计数法，以避免展开较大的指数
         * @since 0.23.1
         */
        public String finiteNumberText(int index) {
            String text = literalText(index);
            if (text.endsWith("%")) {
                text = text.substring(0, text.length() - 1).trim();
            }
            return normalizeFiniteNumber(text, argLocation(index));
        }

        /**
         * 解决一个指标参数问题。
         *
         * @param index 参数索引
         * @return 指标描述符。
         * @since 0.23.1
         */
        public ComponentDescriptor indicatorDescriptor(int index) {
            return descriptorValue(index, NamedAssetKind.INDICATOR);
        }

        /**
         * 解决了一个规则问题。
         *
         * @param index 参数索引
         * @return 规则描述符
         * @since 0.23.1
         */
        public ComponentDescriptor ruleDescriptor(int index) {
            return descriptorValue(index, NamedAssetKind.RULE);
        }

        private ComponentDescriptor indicatorOrNumericDescriptor(int index) {
            ParsedArgument argument = argument(index);
            if (!argument.isExpression() && looksNumeric(argument.literal())) {
                return constantDescriptor(finiteNumberText(index));
            }
            return indicatorDescriptor(index);
        }

        private ComponentDescriptor descriptorValue(int index, NamedAssetKind descriptorKind) {
            ParsedArgument argument = argument(index);
            if (argument.isExpression()) {
                return registry.toDescriptor(descriptorKind, argument.expression(), argLocation(index));
            }
            return registry.toDescriptor(descriptorKind, argument.literal(), argLocation(index));
        }

        private String literalText(int index) {
            ParsedArgument argument = argument(index);
            if (argument.isExpression()) {
                throw new IllegalArgumentException(
                        "Expected literal value at " + argLocation(index) + " but found " + argument.source());
            }
            return argument.literal();
        }

        private ParsedArgument argument(int index) {
            if (index < 0 || index >= arguments.size()) {
                throw new IllegalArgumentException("Missing argument at " + argLocation(index) + " for "
                        + binding.alias() + " expected " + binding.parameterNames());
            }
            return arguments.get(index);
        }

        private String argLocation(int index) {
            return location + ".args[" + index + "]";
        }

    }

    private record Binding(String alias, List<String> parameterNames, DescriptorFactory factory,
            DescriptorFormatter formatter) {
    }

    private record ParsedExpression(String alias, List<ParsedArgument> arguments, String source) {
    }

    private record ParsedArgument(ParsedExpression expression, String literal, String source) {

        boolean isExpression() {
            return expression != null;
        }
    }

    private static final class Parser {

        private final String text;
        private final String location;
        private int index;

        private Parser(String text, String location) {
            this.text = text == null ? "" : text.trim();
            this.location = location;
        }

        static boolean isIdentifier(String value) {
            if (value == null || value.isEmpty()) {
                return false;
            }
            for (int i = 0; i < value.length(); i++) {
                char character = value.charAt(i);
                boolean valid = i == 0 ? isIdentifierStart(character) : isIdentifierPart(character);
                if (!valid) {
                    return false;
                }
            }
            return true;
        }

        static List<String> splitTopLevel(String value, String location) {
            List<String> entries = new ArrayList<>();
            int depth = 0;
            boolean inString = false;
            boolean escaping = false;
            int start = 0;
            for (int i = 0; i < value.length(); i++) {
                char character = value.charAt(i);
                if (inString) {
                    if (escaping) {
                        escaping = false;
                    } else if (character == '\\') {
                        escaping = true;
                    } else if (character == '"') {
                        inString = false;
                    }
                    continue;
                }
                if (character == '"') {
                    inString = true;
                } else if (character == '(') {
                    depth++;
                } else if (character == ')') {
                    depth--;
                    if (depth < 0) {
                        throw new IllegalArgumentException("Unexpected ')' at " + location);
                    }
                } else if (character == ',' && depth == 0) {
                    addSplitEntry(entries, value.substring(start, i), location);
                    start = i + 1;
                }
            }
            if (inString) {
                throw new IllegalArgumentException("Unterminated string in " + location);
            }
            if (depth != 0) {
                throw new IllegalArgumentException("Unbalanced parentheses in " + location);
            }
            addSplitEntry(entries, value.substring(start), location);
            return entries;
        }

        private static void addSplitEntry(List<String> entries, String raw, String location) {
            String trimmed = raw.trim();
            if (trimmed.isEmpty()) {
                throw new IllegalArgumentException("Empty entry in " + location);
            }
            entries.add(trimmed);
        }

        ParsedExpression parseExpressionDocument() {
            if (text.isEmpty()) {
                throw new IllegalArgumentException("Empty shorthand expression at " + location);
            }
            ParsedExpression expression = parseExpression();
            skipWhitespace();
            if (!isEnd()) {
                throw new IllegalArgumentException(
                        "Unexpected trailing input at " + location + ": " + text.substring(index));
            }
            return expression;
        }

        private ParsedExpression parseExpression() {
            skipWhitespace();
            int start = index;
            String alias = parseIdentifier();
            skipWhitespace();
            List<ParsedArgument> arguments = List.of();
            if (peek('(')) {
                index++;
                arguments = parseArguments();
            }
            String source = text.substring(start, index).trim();
            return new ParsedExpression(alias, List.copyOf(arguments), source);
        }

        private List<ParsedArgument> parseArguments() {
            List<ParsedArgument> arguments = new ArrayList<>();
            skipWhitespace();
            if (peek(')')) {
                index++;
                return arguments;
            }
            while (true) {
                arguments.add(parseArgument());
                skipWhitespace();
                if (peek(',')) {
                    index++;
                    skipWhitespace();
                    if (peek(')')) {
                        throw new IllegalArgumentException("Empty argument at " + location);
                    }
                    continue;
                }
                if (peek(')')) {
                    index++;
                    return arguments;
                }
                throw new IllegalArgumentException(
                        "Expected ',' or ')' at " + location + " near " + text.substring(index));
            }
        }

        private ParsedArgument parseArgument() {
            skipWhitespace();
            int start = index;
            if (isEnd()) {
                throw new IllegalArgumentException("Missing argument at " + location);
            }
            if (peek('"')) {
                String literal = parseQuotedString();
                return new ParsedArgument(null, literal, text.substring(start, index));
            }
            if (isIdentifierStart(current())) {
                String token = parseIdentifier();
                skipWhitespace();
                if (peek('(')) {
                    index = start;
                    ParsedExpression expression = parseExpression();
                    return new ParsedArgument(expression, null, expression.source());
                }
                return new ParsedArgument(null, token, token);
            }
            String literal = parseBareLiteral();
            return new ParsedArgument(null, literal, literal);
        }

        private String parseIdentifier() {
            if (isEnd() || !isIdentifierStart(current())) {
                throw new IllegalArgumentException(
                        "Expected identifier at " + location + " near " + (isEnd() ? "<end>" : text.substring(index)));
            }
            int start = index++;
            while (!isEnd() && isIdentifierPart(current())) {
                index++;
            }
            return text.substring(start, index);
        }

        private String parseQuotedString() {
            StringBuilder builder = new StringBuilder();
            index++;
            boolean escaping = false;
            while (!isEnd()) {
                char character = current();
                index++;
                if (escaping) {
                    builder.append(switch (character) {
                    case '"', '\\', '/' -> character;
                    case 'b' -> '\b';
                    case 'f' -> '\f';
                    case 'n' -> '\n';
                    case 'r' -> '\r';
                    case 't' -> '\t';
                    default -> throw new IllegalArgumentException(
                            "Unsupported string escape at " + location + ": \\" + character);
                    });
                    escaping = false;
                } else if (character == '\\') {
                    escaping = true;
                } else if (character == '"') {
                    return builder.toString();
                } else {
                    builder.append(character);
                }
            }
            throw new IllegalArgumentException("Unterminated string at " + location);
        }

        private String parseBareLiteral() {
            int start = index;
            while (!isEnd() && current() != ',' && current() != ')') {
                index++;
            }
            String literal = text.substring(start, index).trim();
            if (literal.isEmpty()) {
                throw new IllegalArgumentException("Empty argument at " + location);
            }
            return literal;
        }

        private void skipWhitespace() {
            while (!isEnd() && Character.isWhitespace(current())) {
                index++;
            }
        }

        private boolean peek(char expected) {
            return !isEnd() && current() == expected;
        }

        private char current() {
            return text.charAt(index);
        }

        private boolean isEnd() {
            return index >= text.length();
        }

        private static boolean isIdentifierStart(char character) {
            return Character.isLetter(character) || character == '_' || character == '$';
        }

        private static boolean isIdentifierPart(char character) {
            return Character.isLetterOrDigit(character) || character == '_' || character == '$' || character == '.';
        }
    }

    private static boolean looksNumeric(String text) {
        String trimmed = text == null ? "" : text.trim();
        if (trimmed.endsWith("%")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
        }
        return JSON_NUMBER_LITERAL.matcher(trimmed).matches();
    }

    private static boolean isIntegerLiteral(String value) {
        return value != null && JSON_INTEGER_LITERAL.matcher(value).matches();
    }

    private static String normalizeFiniteNumber(String value, String location) {
        String trimmed = value == null ? "" : value.trim();
        if (!JSON_NUMBER_LITERAL.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("Invalid numeric argument at " + location + ": " + trimmed);
        }
        try {
            BigDecimal decimal = new BigDecimal(trimmed).stripTrailingZeros();
            return Math.abs((long) decimal.scale()) <= MAX_PLAIN_NUMBER_SCALE ? decimal.toPlainString()
                    : decimal.toString();
        } catch (NumberFormatException | ArithmeticException ex) {
            throw new IllegalArgumentException("Invalid numeric argument at " + location + ": " + trimmed, ex);
        }
    }
}
