/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.serialization;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseStrategy;
import org.ta4j.core.Indicator;
import org.ta4j.core.Rule;
import org.ta4j.core.Strategy;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.named.NamedAssetKind;
import org.ta4j.core.named.NamedAssetRegistry;
import org.ta4j.core.num.Num;
import org.ta4j.core.rules.AndRule;
import org.ta4j.core.rules.CrossedDownIndicatorRule;
import org.ta4j.core.rules.CrossedUpIndicatorRule;
import org.ta4j.core.rules.OrRule;
import org.ta4j.core.rules.OverIndicatorRule;
import org.ta4j.core.rules.StopGainRule;
import org.ta4j.core.rules.StopLossRule;
import org.ta4j.core.rules.UnderIndicatorRule;
import org.ta4j.core.strategy.named.NamedStrategy;

/**
 * 将 {@link Strategy} 实例序列化为和反序列化为结构化的 {@link ComponentDescriptor} 载荷。
 * <p>
 * 序列化过程还接受一个可选的 {@code version: 2} 编写信封，并在重建之前将其标准化为规范的描述符表示形式。
 * <p>
 * <b>信任边界。</b> 默认情况下，负载不可信任： {@link #fromJson(BarSeries, String)} 和
 * {@link #fromDescriptor(BarSeries, ComponentDescriptor)} 仅构建由 ta4j
 * 承载的策略和规则类型（在 {@code org.ta4j.core} 下），在加载之前会拒绝其他完全限定的类名，并且仅推断公共构造方法。 使用
 * {@link #fromTrustedJson(BarSeries, String)} 或
 * {@link #fromTrustedDescriptor(BarSeries, ComponentDescriptor)}
 * 表示由自己代码控制的自定义类型。
 *
 * @since 0.19
 */
public final class StrategySerialization {

    private static final String ENTRY_LABEL = "entry";
    private static final String EXIT_LABEL = "exit";
    private static final String STRATEGY_PACKAGE = "org.ta4j.core";
    private static final String UNSTABLE_BARS_KEY = "unstableBars";
    private static final String STARTING_TYPE_KEY = "startingType";
    private static final String ARGS_KEY = "__args";
    private static final String VERSION_KEY = "version";
    private static final String STRATEGY_KEY = "strategy";
    private static final String NAME_KEY = "name";
    private static final String TYPE_KEY = "type";
    private static final String ENTRY_RULE_KEY = "entryRule";
    private static final String EXIT_RULE_KEY = "exitRule";
    private static final String RULES_KEY = "rules";
    private static final String LABEL_KEY = "label";
    private static final String PARAMETERS_KEY = "parameters";
    private static final String COMPONENTS_KEY = "components";
    private static final String V2_ARGS_KEY = "args";
    private static final String DEFAULT_V2_STRATEGY_TYPE = "BaseStrategy";
    private static final int SUPPORTED_V2_VERSION = 2;
    private static final Pattern JSON_INTEGER_LITERAL = Pattern.compile("-?(?:0|[1-9]\\d*)");
    private static final Pattern JSON_NUMBER_LITERAL = Pattern
            .compile("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?");

    private StrategySerialization() {
    }

    /**
     * 将 {@link Strategy} 序列化为 JSON 负载。
     *
     * @param strategy 策略实例
     * @return JSON 表示形式
     */
    public static String toJson(Strategy strategy) {
        return ComponentSerialization.toJson(describe(strategy));
    }

    /**
     * 将 {@link Strategy} 序列化到紧凑的 opt-in 策略 JSON v2 表单中，使用默认的命名资产注册表。
     *
     * @param strategy 策略实例
     * @return 紧凑的 JSON v2 表示形式。
     * @since 0.23.1
     */
    public static String toCompactJson(Strategy strategy) {
        return toCompactJson(strategy, NamedAssetRegistry.defaultRegistry());
    }

    /**
     * 将 {@link Strategy} 序列化到名为“短式表达”的 JSON v2 策略格式中，使用提供的名为“资产注册表”的数据结构。
     *
     * @param strategy 策略实例
     * @param registry 命名资产注册表
     * @return 紧凑的 JSON v2 表示形式。
     * @since 0.23.1
     */
    public static String toCompactJson(Strategy strategy, NamedAssetRegistry registry) {
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(registry, "registry");

        ComponentDescriptor descriptor = describe(strategy);
        JsonObject object = new JsonObject();
        object.addProperty(VERSION_KEY, SUPPORTED_V2_VERSION);

        Optional<String> strategyExpression = registry.toExpression(NamedAssetKind.STRATEGY, descriptor);
        if (strategyExpression.isPresent()) {
            object.addProperty(STRATEGY_KEY, strategyExpression.get());
            addStrategyOverrides(object, descriptor, strategyExpression.get(), registry);
            return object.toString();
        }

        if (descriptor.getLabel() != null && !descriptor.getLabel().isBlank()) {
            object.addProperty(NAME_KEY, descriptor.getLabel());
        }
        addParameterOverrides(object, descriptor.getParameters());
        object.add(ENTRY_RULE_KEY, compactRuleElement(extractChild(descriptor, ENTRY_LABEL), registry));
        object.add(EXIT_RULE_KEY, compactRuleElement(extractChild(descriptor, EXIT_LABEL), registry));
        return object.toString();
    }

    /**
     * 将策略以简洁的命名简写形式呈现，使用 ta4j 的默认命名资产注册表。
     *
     * @param strategy 策略实例
     * @return 紧凑策略的简写表达
     * @since 0.23.1
     */
    public static String toExpression(Strategy strategy) {
        return toExpression(strategy, NamedAssetRegistry.defaultRegistry());
    }

    /**
     * 使用提供的命名资产注册表，将策略以简洁的命名简式表达形式呈现。
     *
     * @param strategy 策略实例
     * @param registry 命名资产注册表
     * @return 紧凑策略的简写表达
     * @since 0.23.1
     */
    public static String toExpression(Strategy strategy, NamedAssetRegistry registry) {
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(registry, "registry");
        ComponentDescriptor descriptor = describe(strategy);
        return registry.toExpression(NamedAssetKind.STRATEGY, descriptor)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No named strategy shorthand registered for descriptor: " + descriptor.getType()));
    }

    /**
     * 使用 ta4j 的默认命名资产注册表，从简洁的命名简写中构建策略。
     *
     * @param series     支持系列，用于附加到重建的策略中
     * @param expression 简写表达式
     * @return 重建策略
     * @since 0.23.1
     */
    public static Strategy fromExpression(BarSeries series, String expression) {
        return fromExpression(series, expression, NamedAssetRegistry.defaultRegistry());
    }

    /**
     * 根据提供的命名资源库，构建相应的策略。
     *
     * @param series     支持系列，用于附加到重建的策略中
     * @param expression 简写表达式
     * @param registry   命名资产注册表
     * @return 重建策略
     * @since 0.23.1
     */
    public static Strategy fromExpression(BarSeries series, String expression, NamedAssetRegistry registry) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(registry, "registry");
        ComponentDescriptor descriptor = registry.toDescriptor(NamedAssetKind.STRATEGY, expression);
        return fromDescriptor(series, descriptor);
    }

    /**
     * 将 {@link Strategy} 转换为 {@link ComponentDescriptor} 的层次结构
     *
     * @param strategy 策略实例
     * @return 代表该策略的描述符
     */
    public static ComponentDescriptor describe(Strategy strategy) {
        Objects.requireNonNull(strategy, "strategy");

        if (strategy instanceof NamedStrategy) {
            return strategy.toDescriptor();
        }

        ComponentDescriptor entryDescriptor = RuleSerialization.describe(strategy.getEntryRule());
        ComponentDescriptor exitDescriptor = RuleSerialization.describe(strategy.getExitRule());

        Class<?> strategyClass = strategy.getClass();
        String typeName = strategyClass.getPackageName().equals(STRATEGY_PACKAGE) ? strategyClass.getSimpleName()
                : strategyClass.getName();
        ComponentDescriptor.Builder builder = ComponentDescriptor.builder().withType(typeName);

        String name = strategy.getName();
        if (name != null && !name.isBlank()) {
            builder.withLabel(name);
        }

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put(UNSTABLE_BARS_KEY, strategy.getUnstableBars());
        if (strategy.getStartingType() != TradeType.BUY) {
            parameters.put(STARTING_TYPE_KEY, strategy.getStartingType().name());
        }
        builder.withParameters(parameters);

        if (entryDescriptor != null) {
            builder.addComponent(applyLabel(entryDescriptor, ENTRY_LABEL));
        }
        if (exitDescriptor != null) {
            builder.addComponent(applyLabel(exitDescriptor, EXIT_LABEL));
        }

        return builder.build();
    }

    /**
     * 从 JSON 负载中重建策略
     *
     * @param series 要附加到策略中的 K 线序列
     * @param json   由 {@link #toJson(Strategy)} 或可选的 {@code version: 2} 编写器生成的规范
     *               JSON 表示形式
     * @return 重建策略
     */
    public static Strategy fromJson(BarSeries series, String json) {
        return fromJson(series, json, NamedAssetRegistry.defaultRegistry());
    }

    /**
     * 根据提供的命名资产注册表，从规范描述 JSON 或可选的 {@code version: 2} 创作负载中重建策略。
     *
     * @param series   要附加到策略中的 K 线序列
     * @param json     规范或v2 JSON 有效载荷
     * @param registry 命名资产注册表
     * @return 重建策略
     * @since 0.23.1
     */
    public static Strategy fromJson(BarSeries series, String json, NamedAssetRegistry registry) {
        Objects.requireNonNull(registry, "registry");
        ComponentDescriptor v2Descriptor = tryParseV2Descriptor(series, json, registry);
        if (v2Descriptor != null) {
            return fromDescriptor(series, v2Descriptor);
        }
        ComponentDescriptor descriptor = ComponentSerialization.parse(json);
        return fromDescriptor(series, descriptor);
    }

    /**
     * 从调用者信任的规范或 {@code version: 2} JSON 格式中重建任何策略，包括自定义策略和规则类型，这些策略位于 ta4j 之外。
     * <p>
     * 命名类被初始化，包括非公共构造方法的构造方法也被调用。只需传递你自己代码生成的或能够控制的 JSON 数据；对于外部输入，请使用
     * {@link #fromJson(BarSeries, String)}。
     *
     * @param series 要附加到策略中的 K 线序列
     * @param json   可信的规范或v2 JSON 格式的数据
     * @return 重建策略
     * @since 0.30.2
     */
    public static Strategy fromTrustedJson(BarSeries series, String json) {
        return fromTrustedJson(series, json, NamedAssetRegistry.defaultRegistry());
    }

    /**
     * 使用提供的命名资产注册表，从可信的规范或 {@code version: 2} JSON 格式的策略中重建策略。有关信任要求，请参阅
     * {@link #fromTrustedJson(BarSeries, String)}。
     *
     * @param series   要附加到策略中的 K 线序列
     * @param json     可信的规范或v2 JSON 格式的数据
     * @param registry 命名资产注册表
     * @return 重建策略
     * @since 0.30.2
     */
    public static Strategy fromTrustedJson(BarSeries series, String json, NamedAssetRegistry registry) {
        return DescriptorTrust.trusted(() -> fromJson(series, json, registry));
    }

    /**
     * 从描述符树中重建任何策略，包括不在 ta4j 中的自定义策略和规则类型，该描述符树由调用者信任。有关信任要求，请参见
     * {@link #fromTrustedJson(BarSeries, String)}。
     *
     * @param series     要附加到策略中的 K 线序列
     * @param descriptor 描述策略的受信任描述符
     * @return 重建策略
     * @since 0.30.2
     */
    public static Strategy fromTrustedDescriptor(BarSeries series, ComponentDescriptor descriptor) {
        return DescriptorTrust.trusted(() -> fromDescriptor(series, descriptor));
    }

    private static ComponentDescriptor tryParseV2Descriptor(BarSeries series, String json,
            NamedAssetRegistry registry) {
        if (json == null || json.trim().isEmpty()) {
            return null;
        }
        // 检测解析对象中的包封装，而不是原始文本：使用 JSON 转义序列（例如 "\u0076ersion"）拼写的关键字仍然为 "version"。
        JsonElement root;
        try {
            root = JsonParser.parseString(json);
        } catch (JsonSyntaxException ex) {
            return null;
        }

        if (!root.isJsonObject()) {
            return null;
        }

        JsonObject object = root.getAsJsonObject();
        if (!object.has(VERSION_KEY)) {
            return null;
        }
        if (!looksLikeV2Envelope(object)) {
            return null;
        }

        int version = readRequiredInt(object.get(VERSION_KEY), VERSION_KEY);
        if (version != SUPPORTED_V2_VERSION) {
            throw new IllegalArgumentException("Unsupported strategy JSON version: " + version);
        }

        Strategy strategy = buildV2Strategy(series, object, registry);
        return describe(strategy);
    }

    private static Strategy buildV2Strategy(BarSeries series, JsonObject object, NamedAssetRegistry registry) {
        if (object.has(STRATEGY_KEY) && !object.get(STRATEGY_KEY).isJsonNull()) {
            requireOnlyFields(object, "strategy", VERSION_KEY, STRATEGY_KEY, NAME_KEY, UNSTABLE_BARS_KEY,
                    STARTING_TYPE_KEY);
            String expression = readRequiredString(object, STRATEGY_KEY);
            ComponentDescriptor descriptor = registry.toDescriptor(NamedAssetKind.STRATEGY, expression, STRATEGY_KEY);
            return fromDescriptor(series, applyV2StrategyOverrides(descriptor, object));
        }

        requireOnlyFields(object, "strategy", VERSION_KEY, TYPE_KEY, NAME_KEY, UNSTABLE_BARS_KEY, STARTING_TYPE_KEY,
                ENTRY_RULE_KEY, EXIT_RULE_KEY);
        String strategyType = readOptionalString(object, TYPE_KEY);
        if (strategyType != null && !DEFAULT_V2_STRATEGY_TYPE.equals(strategyType)
                && !BaseStrategy.class.getName().equals(strategyType)) {
            throw new IllegalArgumentException("Unsupported v2 strategy type: " + strategyType);
        }

        String name = readOptionalString(object, NAME_KEY);
        Rule entryRule = buildV2Rule(series, object.get(ENTRY_RULE_KEY), ENTRY_RULE_KEY, registry);
        Rule exitRule = buildV2Rule(series, object.get(EXIT_RULE_KEY), EXIT_RULE_KEY, registry);
        int unstableBars = readOptionalInt(object, UNSTABLE_BARS_KEY, 0);
        requireNonNegativeInt(unstableBars, UNSTABLE_BARS_KEY);
        TradeType startingType = readOptionalTradeType(object, STARTING_TYPE_KEY, TradeType.BUY);

        if (startingType == TradeType.BUY) {
            return new BaseStrategy(name, entryRule, exitRule, unstableBars);
        }
        return new BaseStrategy(name, entryRule, exitRule, unstableBars, startingType);
    }

    private static Rule buildV2Rule(BarSeries series, JsonElement element, String location,
            NamedAssetRegistry registry) {
        if (element == null || element.isJsonNull()) {
            throw new IllegalArgumentException("Expected rule at " + location);
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            ComponentDescriptor descriptor = registry.toDescriptor(NamedAssetKind.RULE, element.getAsString(),
                    location);
            return RuleSerialization.fromDescriptor(series, descriptor);
        }
        JsonObject object = requireObject(element, location);
        if (looksLikeCanonicalRuleDescriptor(object)) {
            ComponentDescriptor descriptor = ComponentSerialization.parse(object.toString());
            return RuleSerialization.fromDescriptor(series, descriptor);
        }
        String type = readRequiredString(object, TYPE_KEY, location + "." + TYPE_KEY);
        JsonElement rulesElement = object.get(RULES_KEY);
        if (rulesElement != null && !rulesElement.isJsonNull()) {
            requireOnlyFields(object, location, TYPE_KEY, RULES_KEY);
            JsonArray rulesArray = requireArray(rulesElement, location + "." + RULES_KEY);
            if (rulesArray.size() != 2) {
                throw new IllegalArgumentException(
                        "V2 composite rules require exactly 2 child rules at " + location + "." + RULES_KEY);
            }
            Rule left = buildV2Rule(series, rulesArray.get(0), location + "." + RULES_KEY + "[0]", registry);
            Rule right = buildV2Rule(series, rulesArray.get(1), location + "." + RULES_KEY + "[1]", registry);
            return switch (type) {
            case "And", "AndRule" -> new AndRule(left, right);
            case "Or", "OrRule" -> new OrRule(left, right);
            default -> throw new IllegalArgumentException("Unsupported v2 composite rule type: " + type);
            };
        }

        requireOnlyFields(object, location, TYPE_KEY, V2_ARGS_KEY);
        JsonArray args = requireArray(object.get(V2_ARGS_KEY), location + "." + V2_ARGS_KEY);
        return switch (type) {
        case "CrossedUp", "CrossedUpIndicatorRule" -> buildCrossedUpRule(series, args, location, registry);
        case "CrossedDown", "CrossedDownIndicatorRule" -> buildCrossedDownRule(series, args, location, registry);
        case "Over", "OverIndicatorRule" -> buildOverRule(series, args, location, registry);
        case "Under", "UnderIndicatorRule" -> buildUnderRule(series, args, location, registry);
        case "StopLoss", "StopLossRule" -> buildStopLossRule(series, args, location);
        case "StopGain", "StopGainRule" -> buildStopGainRule(series, args, location);
        default -> throw new IllegalArgumentException("Unsupported v2 rule type: " + type);
        };
    }

    private static Rule buildCrossedUpRule(BarSeries series, JsonArray args, String location,
            NamedAssetRegistry registry) {
        ensureArgCount(args, 2, location);
        Indicator<Num> indicator = buildV2Indicator(series, args.get(0), location + ".args[0]", registry);
        JsonElement thresholdOrIndicator = args.get(1);
        if (looksLikeIndicator(thresholdOrIndicator)) {
            Indicator<Num> secondIndicator = buildV2Indicator(series, thresholdOrIndicator, location + ".args[1]",
                    registry);
            return new CrossedUpIndicatorRule(indicator, secondIndicator);
        }
        return new CrossedUpIndicatorRule(indicator, parseNumericArgument(thresholdOrIndicator, location + ".args[1]"));
    }

    private static Rule buildCrossedDownRule(BarSeries series, JsonArray args, String location,
            NamedAssetRegistry registry) {
        ensureArgCount(args, 2, location);
        Indicator<Num> indicator = buildV2Indicator(series, args.get(0), location + ".args[0]", registry);
        JsonElement thresholdOrIndicator = args.get(1);
        if (looksLikeIndicator(thresholdOrIndicator)) {
            Indicator<Num> secondIndicator = buildV2Indicator(series, thresholdOrIndicator, location + ".args[1]",
                    registry);
            return new CrossedDownIndicatorRule(indicator, secondIndicator);
        }
        return new CrossedDownIndicatorRule(indicator,
                parseNumericArgument(thresholdOrIndicator, location + ".args[1]"));
    }

    private static Rule buildOverRule(BarSeries series, JsonArray args, String location, NamedAssetRegistry registry) {
        ensureArgCount(args, 2, location);
        Indicator<Num> indicator = buildV2Indicator(series, args.get(0), location + ".args[0]", registry);
        JsonElement thresholdOrIndicator = args.get(1);
        if (looksLikeIndicator(thresholdOrIndicator)) {
            Indicator<Num> secondIndicator = buildV2Indicator(series, thresholdOrIndicator, location + ".args[1]",
                    registry);
            return new OverIndicatorRule(indicator, secondIndicator);
        }
        return new OverIndicatorRule(indicator, parseNumericArgument(thresholdOrIndicator, location + ".args[1]"));
    }

    private static Rule buildUnderRule(BarSeries series, JsonArray args, String location, NamedAssetRegistry registry) {
        ensureArgCount(args, 2, location);
        Indicator<Num> indicator = buildV2Indicator(series, args.get(0), location + ".args[0]", registry);
        JsonElement thresholdOrIndicator = args.get(1);
        if (looksLikeIndicator(thresholdOrIndicator)) {
            Indicator<Num> secondIndicator = buildV2Indicator(series, thresholdOrIndicator, location + ".args[1]",
                    registry);
            return new UnderIndicatorRule(indicator, secondIndicator);
        }
        return new UnderIndicatorRule(indicator, parseNumericArgument(thresholdOrIndicator, location + ".args[1]"));
    }

    private static Rule buildStopLossRule(BarSeries series, JsonArray args, String location) {
        ensureArgCount(args, 1, location);
        ClosePriceIndicator closePriceIndicator = new ClosePriceIndicator(series);
        return new StopLossRule(closePriceIndicator, parseNumericArgument(args.get(0), location + ".args[0]"));
    }

    private static Rule buildStopGainRule(BarSeries series, JsonArray args, String location) {
        ensureArgCount(args, 1, location);
        ClosePriceIndicator closePriceIndicator = new ClosePriceIndicator(series);
        return new StopGainRule(closePriceIndicator, parseNumericArgument(args.get(0), location + ".args[0]"));
    }

    private static Indicator<Num> buildV2Indicator(BarSeries series, JsonElement element, String location,
            NamedAssetRegistry registry) {
        if (element == null || element.isJsonNull()) {
            throw new IllegalArgumentException("Missing indicator expression at " + location);
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            ComponentDescriptor descriptor = registry.toDescriptor(NamedAssetKind.INDICATOR, element.getAsString(),
                    location);
            return castNumIndicator(IndicatorSerialization.fromDescriptor(series, descriptor), location);
        }
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException("Unsupported v2 indicator payload at " + location + ": " + element);
        }

        JsonObject object = element.getAsJsonObject();
        String type = readRequiredString(object, TYPE_KEY, location + "." + TYPE_KEY);
        String normalizedType = normalizeIndicatorType(type);

        if ("ClosePriceIndicator".equals(normalizedType)) {
            requireOnlyFields(object, location, TYPE_KEY);
            return new ClosePriceIndicator(series);
        }

        requireOnlyFields(object, location, TYPE_KEY, V2_ARGS_KEY);
        JsonArray args = requireArray(object.get(V2_ARGS_KEY), location + "." + V2_ARGS_KEY);
        if (args.size() == 1) {
            Indicator<Num> closePriceIndicator = new ClosePriceIndicator(series);
            int barCount = readRequiredInt(args.get(0), location + ".args[0]");
            return instantiateParameterizedIndicator(normalizedType, closePriceIndicator, barCount, location,
                    location + ".args[0]");
        }
        if (args.size() == 2) {
            Indicator<Num> baseIndicator = buildV2Indicator(series, args.get(0), location + ".args[0]", registry);
            int barCount = readRequiredInt(args.get(1), location + ".args[1]");
            return instantiateParameterizedIndicator(normalizedType, baseIndicator, barCount, location,
                    location + ".args[1]");
        }

        throw new IllegalArgumentException("Unsupported v2 indicator arg count at " + location + ": " + args.size());
    }

    private static Indicator<Num> instantiateParameterizedIndicator(String type, Indicator<Num> baseIndicator,
            int barCount, String location, String barCountLocation) {
        return switch (type) {
        case "SMAIndicator" -> {
            requirePositiveInt(barCount, barCountLocation);
            yield new SMAIndicator(baseIndicator, barCount);
        }
        case "EMAIndicator" -> {
            requirePositiveInt(barCount, barCountLocation);
            yield new EMAIndicator(baseIndicator, barCount);
        }
        case "RSIIndicator" -> {
            requirePositiveInt(barCount, barCountLocation);
            yield new RSIIndicator(baseIndicator, barCount);
        }
        default -> throw new IllegalArgumentException("Unsupported v2 indicator type at " + location + ": " + type);
        };
    }

    private static String normalizeIndicatorType(String type) {
        if (type == null) {
            return null;
        }
        return switch (type) {
        case "SMA" -> "SMAIndicator";
        case "EMA" -> "EMAIndicator";
        case "RSI" -> "RSIIndicator";
        case "ClosePrice" -> "ClosePriceIndicator";
        default -> type;
        };
    }

    @SuppressWarnings("unchecked")
    private static Indicator<Num> castNumIndicator(Indicator<?> indicator, String location) {
        if (indicator == null) {
            throw new IllegalArgumentException("Missing indicator expression at " + location);
        }
        BarSeries series = indicator.getBarSeries();
        if (series != null && series.getBeginIndex() <= series.getEndIndex()) {
            Object value = indicator.getValue(series.getBeginIndex());
            if (value != null && !(value instanceof Num)) {
                throw new IllegalArgumentException("Expected numeric indicator at " + location + " but "
                        + indicator.getClass().getSimpleName() + " returned " + value.getClass().getSimpleName());
            }
        }
        return (Indicator<Num>) indicator;
    }

    private static boolean looksLikeIndicator(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return false;
        }
        if (element.isJsonObject()) {
            return true;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            return false;
        }
        String value = element.getAsString().trim();
        String numericValue = value.endsWith("%") ? value.substring(0, value.length() - 1).trim() : value;
        return !JSON_NUMBER_LITERAL.matcher(numericValue).matches();
    }

    private static Number parseNumericArgument(JsonElement element, String location) {
        if (element == null || element.isJsonNull()) {
            throw new IllegalArgumentException("Missing numeric argument at " + location);
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
            return parseFiniteNumber(element.getAsString(), location);
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            String text = element.getAsString().trim();
            if (text.endsWith("%")) {
                text = text.substring(0, text.length() - 1).trim();
            }
            return parseFiniteNumber(text, location);
        }
        throw new IllegalArgumentException("Unsupported numeric argument at " + location + ": " + element);
    }

    private static JsonObject requireObject(JsonElement element, String location) {
        if (element == null || element.isJsonNull() || !element.isJsonObject()) {
            throw new IllegalArgumentException("Expected object at " + location);
        }
        return element.getAsJsonObject();
    }

    private static JsonArray requireArray(JsonElement element, String location) {
        if (element == null || element.isJsonNull() || !element.isJsonArray()) {
            throw new IllegalArgumentException("Expected array at " + location);
        }
        return element.getAsJsonArray();
    }

    private static String readRequiredString(JsonObject object, String key) {
        return readRequiredString(object, key, key);
    }

    private static String readRequiredString(JsonObject object, String key, String location) {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("Expected string at " + location);
        }
        String value = element.getAsString().trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("Expected non-blank string at " + location);
        }
        return value;
    }

    private static String readOptionalString(JsonObject object, String key) {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return null;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("Expected string at " + key);
        }
        String value = element.getAsString().trim();
        return value.isEmpty() ? null : value;
    }

    private static int readOptionalInt(JsonObject object, String key, int defaultValue) {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return defaultValue;
        }
        return readRequiredInt(element, key);
    }

    private static int readRequiredInt(JsonElement element, String location) {
        if (element == null || element.isJsonNull()) {
            throw new IllegalArgumentException("Missing integer value at " + location);
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
            return parseInt(element.getAsString(), location);
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            return parseInt(element.getAsString().trim(), location);
        }
        throw new IllegalArgumentException("Expected integer value at " + location);
    }

    private static int parseInt(String value, String location) {
        String trimmed = value == null ? "" : value.trim();
        if (!isIntegerLiteral(trimmed)) {
            throw new IllegalArgumentException("Expected integer value at " + location + ": " + trimmed);
        }
        try {
            return Integer.parseInt(trimmed);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Expected integer value at " + location + ": " + trimmed, ex);
        }
    }

    private static TradeType readOptionalTradeType(JsonObject object, String key, TradeType defaultValue) {
        String value = readOptionalString(object, key);
        if (value == null) {
            return defaultValue;
        }
        try {
            return TradeType.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported trade type at " + key + ": " + value, ex);
        }
    }

    private static void ensureArgCount(JsonArray args, int expectedCount, String location) {
        if (args.size() != expectedCount) {
            throw new IllegalArgumentException(
                    "Expected " + expectedCount + " args at " + location + " but found " + args.size());
        }
    }

    private static void requireOnlyFields(JsonObject object, String location, String... allowedKeys) {
        for (String key : object.keySet()) {
            boolean allowed = false;
            for (String allowedKey : allowedKeys) {
                if (allowedKey.equals(key)) {
                    allowed = true;
                    break;
                }
            }
            if (!allowed) {
                throw new IllegalArgumentException("Unexpected field at " + location + "." + key);
            }
        }
    }

    private static boolean looksLikeCanonicalRuleDescriptor(JsonObject object) {
        return !object.has(V2_ARGS_KEY) && !object.has(RULES_KEY)
                && (object.has(LABEL_KEY) || object.has(PARAMETERS_KEY) || object.has(COMPONENTS_KEY));
    }

    private static boolean looksLikeV2Envelope(JsonObject object) {
        return object.has(STRATEGY_KEY) || object.has(NAME_KEY) || object.has(ENTRY_RULE_KEY)
                || object.has(EXIT_RULE_KEY);
    }

    private static boolean isIntegerLiteral(String value) {
        return value != null && JSON_INTEGER_LITERAL.matcher(value).matches();
    }

    private static BigDecimal parseFiniteNumber(String value, String location) {
        return JsonNumberConversions.parseFiniteJsonNumber(value, location);
    }

    private static void requireNonNegativeInt(int value, String location) {
        if (value < 0) {
            throw new IllegalArgumentException("Expected integer value >= 0 at " + location + ": " + value);
        }
    }

    private static void requirePositiveInt(int value, String location) {
        if (value <= 0) {
            throw new IllegalArgumentException("Expected integer value > 0 at " + location + ": " + value);
        }
    }

    /**
     * 从描述树中重建策略
     * <p>
     * 如果指定的策略类型无法解析或实例化，将会抛出一个异常，并提示所请求的类型；此时不会执行任何隐式的 {@link BaseStrategy} 替换操作。
     *
     * @param series     要附加到策略中的 K 线序列
     * @param descriptor 描述策略的描述符
     * @return 重建策略
     * @throws IllegalArgumentException 如果描述符类型无法解析
     * @throws IllegalStateException    如果解析的类型没有合适的构造方法，或者存在无法使用的依赖项
     */
    public static Strategy fromDescriptor(BarSeries series, ComponentDescriptor descriptor) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(descriptor, "descriptor");

        String descriptorType = descriptor.getType();
        try {
            if (NamedStrategy.SERIALIZED_TYPE.equals(descriptorType)
                    || NamedStrategy.class.getName().equals(descriptorType)) {
                return instantiateNamedStrategy(series, descriptor, null);
            }

            Class<? extends Strategy> strategyType = resolveStrategyClass(descriptorType);
            if (NamedStrategy.class.isAssignableFrom(strategyType)) {
                return instantiateNamedStrategy(series, descriptor, strategyType);
            }

            // 创建一个策略级上下文，其中包含所有策略组件。这允许规则反序列化时解析策略级指标和规则。目前，将 null
            // 作为父上下文——规则组件包含其所有依赖项，在构造方法匹配过程中不需要进行策略级解析。
            Rule entryRule = instantiateRule(series, extractChild(descriptor, ENTRY_LABEL), null);
            Rule exitRule = instantiateRule(series, extractChild(descriptor, EXIT_LABEL), null);

            String name = descriptor.getLabel();
            TradeType startingType = extractStartingType(descriptor.getParameters().get(STARTING_TYPE_KEY));
            int unstableBars = extractUnstableBars(descriptor.getParameters().get(UNSTABLE_BARS_KEY));

            Strategy strategy = instantiateStrategy(strategyType, name, entryRule, exitRule, unstableBars,
                    startingType);
            strategy.setUnstableBars(unstableBars);
            return strategy;
        } catch (LinkageError ex) {
            throw new IllegalStateException("Failed to construct strategy: " + descriptorType, ex);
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
        return builder.build();
    }

    private static ComponentDescriptor extractChild(ComponentDescriptor descriptor, String label) {
        for (ComponentDescriptor component : descriptor.getComponents()) {
            if (label.equals(component.getLabel())) {
                return cloneWithoutLabel(component);
            }
        }
        throw new IllegalArgumentException("Missing strategy " + label + " rule descriptor");
    }

    private static ComponentDescriptor cloneWithoutLabel(ComponentDescriptor descriptor) {
        if (descriptor == null) {
            return null;
        }
        ComponentDescriptor.Builder builder = ComponentDescriptor.builder().withType(descriptor.getType());
        if (!descriptor.getParameters().isEmpty()) {
            builder.withParameters(descriptor.getParameters());
        }
        for (ComponentDescriptor component : descriptor.getComponents()) {
            builder.addComponent(component);
        }
        return builder.build();
    }

    private static JsonElement compactRuleElement(ComponentDescriptor descriptor, NamedAssetRegistry registry) {
        Optional<String> expression = registry.toExpression(NamedAssetKind.RULE, descriptor);
        if (expression.isPresent()) {
            return new com.google.gson.JsonPrimitive(expression.get());
        }
        return JsonParser.parseString(ComponentSerialization.toJson(descriptor));
    }

    private static void addStrategyOverrides(JsonObject object, ComponentDescriptor descriptor, String expression,
            NamedAssetRegistry registry) {
        ComponentDescriptor defaults = registry.toDescriptor(NamedAssetKind.STRATEGY, expression, STRATEGY_KEY);
        if (descriptor.getLabel() != null && !descriptor.getLabel().isBlank()
                && !descriptor.getLabel().equals(defaults.getLabel())) {
            object.addProperty(NAME_KEY, descriptor.getLabel());
        } else if ((descriptor.getLabel() == null || descriptor.getLabel().isBlank()) && defaults.getLabel() != null
                && !defaults.getLabel().isBlank()) {
            object.add(NAME_KEY, JsonNull.INSTANCE);
        }
        Object unstableBars = descriptor.getParameters().get(UNSTABLE_BARS_KEY);
        Object defaultUnstableBars = defaults.getParameters().get(UNSTABLE_BARS_KEY);
        if (unstableBars != null
                && !Objects.equals(String.valueOf(unstableBars), String.valueOf(defaultUnstableBars))) {
            object.addProperty(UNSTABLE_BARS_KEY, extractUnstableBars(unstableBars));
        }
        Object startingType = descriptor.getParameters().get(STARTING_TYPE_KEY);
        Object defaultStartingType = defaults.getParameters().get(STARTING_TYPE_KEY);
        TradeType effectiveStartingType = extractStartingType(startingType);
        TradeType effectiveDefaultStartingType = extractStartingType(defaultStartingType);
        if (effectiveStartingType != effectiveDefaultStartingType) {
            object.addProperty(STARTING_TYPE_KEY, effectiveStartingType.name());
        }
    }

    private static void addParameterOverrides(JsonObject object, Map<String, Object> parameters) {
        Object unstableBars = parameters.get(UNSTABLE_BARS_KEY);
        if (unstableBars != null) {
            int value = extractUnstableBars(unstableBars);
            if (value != 0) {
                object.addProperty(UNSTABLE_BARS_KEY, value);
            }
        }
        Object startingType = parameters.get(STARTING_TYPE_KEY);
        if (startingType != null) {
            object.addProperty(STARTING_TYPE_KEY, String.valueOf(startingType));
        }
    }

    private static ComponentDescriptor applyV2StrategyOverrides(ComponentDescriptor descriptor, JsonObject object) {
        String name = descriptor.getLabel();
        if (object.has(NAME_KEY)) {
            name = object.get(NAME_KEY).isJsonNull() ? null : readRequiredString(object, NAME_KEY);
        }
        Map<String, Object> parameters = new LinkedHashMap<>(descriptor.getParameters());
        if (object.has(UNSTABLE_BARS_KEY) && !object.get(UNSTABLE_BARS_KEY).isJsonNull()) {
            int unstableBars = readRequiredInt(object.get(UNSTABLE_BARS_KEY), UNSTABLE_BARS_KEY);
            requireNonNegativeInt(unstableBars, UNSTABLE_BARS_KEY);
            parameters.put(UNSTABLE_BARS_KEY, unstableBars);
        }
        if (object.has(STARTING_TYPE_KEY) && !object.get(STARTING_TYPE_KEY).isJsonNull()) {
            parameters.put(STARTING_TYPE_KEY, readOptionalTradeType(object, STARTING_TYPE_KEY, TradeType.BUY).name());
        }

        ComponentDescriptor.Builder builder = ComponentDescriptor.builder().withType(descriptor.getType());
        if (name != null && !name.isBlank()) {
            builder.withLabel(name);
        }
        if (!parameters.isEmpty()) {
            builder.withParameters(parameters);
        }
        for (ComponentDescriptor component : descriptor.getComponents()) {
            builder.addComponent(component);
        }
        return builder.build();
    }

    private static int extractUnstableBars(Object value) {
        if (value == null) {
            throw new IllegalArgumentException("Missing integer value at " + UNSTABLE_BARS_KEY);
        }
        String text = String.valueOf(value).trim();
        final int unstableBars;
        if (value instanceof Number) {
            try {
                unstableBars = new BigDecimal(text).intValueExact();
            } catch (NumberFormatException | ArithmeticException ex) {
                throw new IllegalArgumentException("Expected integer value at " + UNSTABLE_BARS_KEY + ": " + text, ex);
            }
        } else {
            if (!isIntegerLiteral(text)) {
                throw new IllegalArgumentException("Expected integer value at " + UNSTABLE_BARS_KEY + ": " + text);
            }
            try {
                unstableBars = Integer.parseInt(text);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Expected integer value at " + UNSTABLE_BARS_KEY + ": " + text, ex);
            }
        }
        requireNonNegativeInt(unstableBars, UNSTABLE_BARS_KEY);
        return unstableBars;
    }

    private static TradeType extractStartingType(Object value) {
        if (value == null) {
            return TradeType.BUY;
        }
        if (value instanceof TradeType tradeType) {
            return tradeType;
        }
        String text = String.valueOf(value).trim();
        try {
            return TradeType.valueOf(text.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported starting type at " + STARTING_TYPE_KEY + ": " + text, ex);
        }
    }

    private static Rule instantiateRule(BarSeries series, ComponentDescriptor descriptor,
            RuleSerialization.ReconstructionContext parentContext) {
        if (descriptor == null) {
            throw new IllegalArgumentException("Rule descriptor cannot be null");
        }

        // 检查这是否是类型名称规则（包含“Rule”）
        String type = descriptor.getType();
        if (type != null && type.contains("Rule")) {
            return RuleSerialization.fromDescriptor(series, descriptor, parentContext);
        }

        // 对 __args 进行传统检查（用于向后兼容）
        if (descriptor.getParameters().containsKey(ARGS_KEY)) {
            return RuleSerialization.fromDescriptor(series, descriptor, parentContext);
        }

        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("Rule descriptor missing type: " + descriptor);
        }
        Class<? extends Rule> ruleType = RuleSerialization.resolveRuleType(type);

        Optional<Rule> instance = invokeFactory(ruleType, series, descriptor);
        if (instance.isPresent()) {
            return instance.get();
        }

        if (!descriptor.getComponents().isEmpty()) {
            List<Rule> components = new ArrayList<>(descriptor.getComponents().size());
            for (ComponentDescriptor component : descriptor.getComponents()) {
                components.add(instantiateRule(series, component, parentContext));
            }
            Optional<Rule> composite = tryCompositeConstructor(ruleType, components);
            if (composite.isPresent()) {
                return composite.get();
            }
        }

        Optional<Rule> constructed = tryDescriptorConstructor(ruleType, series, descriptor);
        if (constructed.isPresent()) {
            return constructed.get();
        }

        throw new IllegalArgumentException("Unable to instantiate rule type: " + type);
    }

    private static Optional<Rule> invokeFactory(Class<? extends Rule> ruleType, BarSeries series,
            ComponentDescriptor descriptor) {
        try {
            Method factory = ruleType.getDeclaredMethod("fromDescriptor", BarSeries.class, ComponentDescriptor.class);
            factory.setAccessible(true);
            return Optional.of((Rule) factory.invoke(null, series, descriptor));
        } catch (NoSuchMethodException ex) {
            // 忽略并尝试下一个选项
        } catch (IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException("Failed to invoke factory on rule type: " + ruleType.getName(), ex);
        }

        try {
            Method factory = ruleType.getDeclaredMethod("fromDescriptor", ComponentDescriptor.class);
            factory.setAccessible(true);
            return Optional.of((Rule) factory.invoke(null, descriptor));
        } catch (NoSuchMethodException ex) {
            // 忽略，尝试下一个
        } catch (IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException("Failed to invoke factory on rule type: " + ruleType.getName(), ex);
        }

        return Optional.empty();
    }

    private static Optional<Rule> tryCompositeConstructor(Class<? extends Rule> ruleType, List<Rule> components) {
        Constructor<?>[] constructors = ruleType.getDeclaredConstructors();
        for (Constructor<?> constructor : constructors) {
            Class<?>[] parameterTypes = constructor.getParameterTypes();
            if (parameterTypes.length != components.size() || !DescriptorTrust.mayInvoke(constructor)) {
                continue;
            }
            boolean matches = true;
            for (Class<?> parameterType : parameterTypes) {
                if (!Rule.class.isAssignableFrom(parameterType)) {
                    matches = false;
                    break;
                }
            }
            if (!matches) {
                continue;
            }
            try {
                constructor.setAccessible(true);
                return Optional.of((Rule) constructor.newInstance(components.toArray()));
            } catch (InstantiationException | IllegalAccessException | InvocationTargetException ex) {
                throw new IllegalStateException("Failed to construct composite rule: " + ruleType.getName(), ex);
            }
        }
        return Optional.empty();
    }

    private static Optional<Rule> tryDescriptorConstructor(Class<? extends Rule> ruleType, BarSeries series,
            ComponentDescriptor descriptor) {
        try {
            Constructor<? extends Rule> constructor = ruleType.getDeclaredConstructor(BarSeries.class,
                    ComponentDescriptor.class);
            constructor.setAccessible(true);
            return Optional.of(constructor.newInstance(series, descriptor));
        } catch (NoSuchMethodException ex) {
            // 忽略
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException("Failed to construct rule: " + ruleType.getName(), ex);
        }

        try {
            Constructor<? extends Rule> constructor = ruleType.getDeclaredConstructor(ComponentDescriptor.class);
            constructor.setAccessible(true);
            return Optional.of(constructor.newInstance(descriptor));
        } catch (NoSuchMethodException ex) {
            // 忽略
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException("Failed to construct rule: " + ruleType.getName(), ex);
        }

        try {
            Constructor<? extends Rule> constructor = inferable(ruleType.getDeclaredConstructor());
            constructor.setAccessible(true);
            return Optional.of(constructor.newInstance());
        } catch (NoSuchMethodException ex) {
            // 忽略
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException("Failed to construct rule: " + ruleType.getName(), ex);
        }

        return Optional.empty();
    }

    /**
     * 解决了一个描述符策略类型，但没有初始化非策略类。缺少一个类，以及一个未实现 {@link Strategy}
     * 的类，都会导致同样的错误，因此描述符输入无法探测类路径。
     */
    private static Class<? extends Strategy> resolveStrategyClass(String type) {
        if (type == null || type.isBlank()) {
            return BaseStrategy.class;
        }
        Class<? extends Strategy> strategyType = DescriptorTrust.resolve(type, Strategy.class, STRATEGY_PACKAGE);
        if (strategyType == null) {
            throw new IllegalArgumentException("Unknown strategy type: " + type);
        }
        return strategyType;
    }

    /**
     * 尝试使用不同的构造模式来实例化指定类型的策略。
     * <p>
     * 此方法会按顺序尝试多个构造方法签名。
     * <ol>
     * <li>{@code (String, Rule, Rule, int, TradeType)} -
     * 名称、开仓点、平仓点、unstableBars、startingType</li>
     * <li>{@code (String, Rule, Rule, TradeType)} - 名称、进入、平仓、startingType（通过 setter
     * 设置 unstableBars）</li>
     * <li>{@code (Rule, Rule, int, TradeType)} -
     * 进入、平仓，unstableBars、startingType</li>
     * <li>{@code (Rule, Rule, TradeType)} - 开仓，平仓，startingType（通过 setter 方法设置
     * unstableBars）</li>
     * <li>{@code (String, Rule, Rule, int)} - 名称，进入，平仓，unstableBars</li>
     * <li>{@code (String, Rule, Rule)} - 名称、开仓点、平仓点（unstableBars 通过设置器进行设置）</li>
     * <li>{@code (Rule, Rule, int)} - 进入、平仓，unstableBars</li>
     * <li>{@code (Rule, Rule)} - 开仓点，平仓点（unstableBars 通过设置器设置）</li>
     * </ol>
     * <strong>失败行为：</strong> 如果找不到上述任何构造方法，则会抛出
     * {@link IllegalStateException}，并指定所请求的类型，而不是默默地替换一个
     * {@link BaseStrategy}，后者的类型及其特定行为与声明中的策略不同。
     * <p>
     *
     * @param strategyType 要实例化的策略类别
     * @param name         策略名称（可能为空）
     * @param entryRule    开仓规则（必填）。
     * @param exitRule     平仓规则（必填）
     * @param unstableBars 不稳定 K 线的数量
     * @param startingType 策略开仓交易类型
     * @return 实例化策略。
     * @throws IllegalStateException 如果没有找到适用于所请求类型的合适构造方法
     */
    private static Strategy instantiateStrategy(Class<? extends Strategy> strategyType, String name, Rule entryRule,
            Rule exitRule, int unstableBars, TradeType startingType) {
        try {
            Constructor<? extends Strategy> constructor = inferable(strategyType.getDeclaredConstructor(String.class,
                    Rule.class, Rule.class, int.class, TradeType.class));
            constructor.setAccessible(true);
            return constructor.newInstance(name, entryRule, exitRule, unstableBars, startingType);
        } catch (NoSuchMethodException ex) {
            // 忽略并尝试下一个选项
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException("Failed to construct strategy: " + strategyType.getName(), ex);
        }

        try {
            Constructor<? extends Strategy> constructor = inferable(
                    strategyType.getDeclaredConstructor(String.class, Rule.class, Rule.class, TradeType.class));
            constructor.setAccessible(true);
            Strategy strategy = constructor.newInstance(name, entryRule, exitRule, startingType);
            strategy.setUnstableBars(unstableBars);
            return strategy;
        } catch (NoSuchMethodException ex) {
            // 忽略并尝试下一个选项
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException("Failed to construct strategy: " + strategyType.getName(), ex);
        }

        try {
            Constructor<? extends Strategy> constructor = inferable(
                    strategyType.getDeclaredConstructor(Rule.class, Rule.class, int.class, TradeType.class));
            constructor.setAccessible(true);
            return constructor.newInstance(entryRule, exitRule, unstableBars, startingType);
        } catch (NoSuchMethodException ex) {
            // 忽略并尝试下一个选项
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException("Failed to construct strategy: " + strategyType.getName(), ex);
        }

        try {
            Constructor<? extends Strategy> constructor = inferable(
                    strategyType.getDeclaredConstructor(Rule.class, Rule.class, TradeType.class));
            constructor.setAccessible(true);
            Strategy strategy = constructor.newInstance(entryRule, exitRule, startingType);
            strategy.setUnstableBars(unstableBars);
            return strategy;
        } catch (NoSuchMethodException ex) {
            // 忽略并尝试下一个选项
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException("Failed to construct strategy: " + strategyType.getName(), ex);
        }

        try {
            Constructor<? extends Strategy> constructor = inferable(
                    strategyType.getDeclaredConstructor(String.class, Rule.class, Rule.class, int.class));
            constructor.setAccessible(true);
            return constructor.newInstance(name, entryRule, exitRule, unstableBars);
        } catch (NoSuchMethodException ex) {
            // 忽略并尝试下一个选项
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException("Failed to construct strategy: " + strategyType.getName(), ex);
        }

        try {
            Constructor<? extends Strategy> constructor = inferable(
                    strategyType.getDeclaredConstructor(String.class, Rule.class, Rule.class));
            constructor.setAccessible(true);
            Strategy strategy = constructor.newInstance(name, entryRule, exitRule);
            strategy.setUnstableBars(unstableBars);
            return strategy;
        } catch (NoSuchMethodException ex) {
            // 忽略
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException("Failed to construct strategy: " + strategyType.getName(), ex);
        }

        try {
            Constructor<? extends Strategy> constructor = inferable(
                    strategyType.getDeclaredConstructor(Rule.class, Rule.class, int.class));
            constructor.setAccessible(true);
            Strategy strategy = constructor.newInstance(entryRule, exitRule, unstableBars);
            return strategy;
        } catch (NoSuchMethodException ex) {
            // 忽略
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException("Failed to construct strategy: " + strategyType.getName(), ex);
        }

        try {
            Constructor<? extends Strategy> constructor = inferable(
                    strategyType.getDeclaredConstructor(Rule.class, Rule.class));
            constructor.setAccessible(true);
            Strategy strategy = constructor.newInstance(entryRule, exitRule);
            strategy.setUnstableBars(unstableBars);
            return strategy;
        } catch (NoSuchMethodException ex) {
            // 忽略
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException("Failed to construct strategy: " + strategyType.getName(), ex);
        }

        // 失败的声音：默默地用 BaseStrategy 替换声明的类型，将会改变策略的类型以及类型特定的行为。
        throw new IllegalStateException("No suitable constructor found for strategy type: " + strategyType.getName());
    }

    private static Strategy instantiateNamedStrategy(BarSeries series, ComponentDescriptor descriptor,
            Class<? extends Strategy> resolvedType) {
        String label = descriptor.getLabel();
        if (label == null || label.isBlank()) {
            throw new IllegalArgumentException(
                    "Named strategy descriptor missing label (type=" + descriptor.getType() + ")");
        }

        List<String> labelTokens = NamedStrategy.splitLabel(label);
        if (labelTokens.isEmpty()) {
            throw new IllegalArgumentException(
                    "Named strategy label missing strategy identifier: label='" + label + "'");
        }

        String simpleName = labelTokens.get(0);
        if (simpleName == null || simpleName.isBlank()) {
            throw new IllegalArgumentException(
                    "Named strategy label missing strategy identifier (leading underscore or empty token): label='"
                            + label + "'");
        }

        String[] parameters = labelTokens.size() == 1 ? new String[0]
                : labelTokens.subList(1, labelTokens.size()).toArray(new String[0]);

        Class<? extends NamedStrategy> strategyType = resolveNamedStrategyType(simpleName, resolvedType);
        Constructor<? extends Strategy> constructor = findNamedStrategyConstructor(strategyType);
        try {
            return constructor.newInstance(new Object[] { series, parameters });
        } catch (InstantiationException | IllegalAccessException ex) {
            throw new IllegalStateException(
                    "Failed to construct named strategy: " + strategyType.getName() + " (label='" + label + "')", ex);
        } catch (InvocationTargetException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof IllegalArgumentException) {
                throw new IllegalArgumentException("Named strategy reconstruction failed for label='" + label
                        + "' params=" + Arrays.toString(parameters) + ": " + cause.getMessage(), cause);
            }
            throw new IllegalStateException(
                    "Failed to construct named strategy: " + strategyType.getName() + " (label='" + label + "')",
                    cause);
        }
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends NamedStrategy> resolveNamedStrategyType(String simpleName,
            Class<? extends Strategy> resolvedType) {
        if (resolvedType != null && resolvedType != NamedStrategy.class
                && NamedStrategy.class.isAssignableFrom(resolvedType)) {
            return (Class<? extends NamedStrategy>) resolvedType;
        }
        return NamedStrategy.requireRegistered(simpleName);
    }

    private static Constructor<? extends Strategy> findNamedStrategyConstructor(
            Class<? extends NamedStrategy> strategyType) {
        try {
            Constructor<? extends Strategy> constructor = strategyType.getDeclaredConstructor(BarSeries.class,
                    String[].class);
            constructor.setAccessible(true);
            return constructor;
        } catch (NoSuchMethodException ex) {
            throw new IllegalStateException(
                    "Named strategy missing (BarSeries, String...) constructor: " + strategyType.getName(), ex);
        }
    }

    /**
     * 拒绝了一个构造方法，该构造方法推断出的重建方法不得用于不受信任的描述符，因此调用者尝试下一个候选方案。
     */
    private static <T> Constructor<T> inferable(Constructor<T> constructor) throws NoSuchMethodException {
        if (!DescriptorTrust.mayInvoke(constructor)) {
            throw new NoSuchMethodException("Non-public constructor requires trusted reconstruction: " + constructor);
        }
        return constructor;
    }

}
