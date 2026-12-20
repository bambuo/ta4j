/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.rules;

import org.ta4j.core.BarSeries;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.rules.named.NamedRule;

import java.util.Objects;

/**
 * 为探索性 CLI 和示例工作流制定了名为“RSI 阈值规则”的规范。
 *
 * <p>
 * 标签遵循 {@code RsiThresholdRule_<ABOVE|BELOW>_<period>_<threshold>}。 例如，当
 * RSI(14)严格低于 {@code 30} 时，{@code RsiThresholdRule_BELOW_14_30} 得到满足。
 * </p>
 *
 * @since 0.29.1
 */
public final class RsiThresholdRule extends NamedRule {

    static {
        registerImplementation(RsiThresholdRule.class);
    }

    private final ClosePriceIndicator closePriceIndicator;
    private final int period;
    private final Num threshold;
    private final ThresholdDirection direction;
    private transient RSIIndicator rsiIndicator;

    /**
     * 从易于重建的组件中创建一个具有名称的 RSI 阈值规则。
     *
     * @param closePriceIndicator 关闭价格指标
     * @param period              RSI 周期
     * @param threshold           需要比较的阈值；必须是一个有限值。
     * @param direction           比较方向
     * @throws IllegalArgumentException 如果 {@code threshold} 不是一个有限值
     * @since 0.29.1
     */
    public RsiThresholdRule(ClosePriceIndicator closePriceIndicator, int period, Num threshold,
            ThresholdDirection direction) {
        super(RsiThresholdRule.class, labelParameters(Objects.requireNonNull(direction, "direction"),
                validatePeriod(period),
                normalizeThreshold(Objects.requireNonNull(closePriceIndicator, "closePriceIndicator"), threshold)));
        this.closePriceIndicator = Objects.requireNonNull(closePriceIndicator, "closePriceIndicator");
        this.period = validatePeriod(period);
        this.threshold = normalizeThreshold(closePriceIndicator, threshold);
        this.direction = direction;
        this.rsiIndicator = new RSIIndicator(this.closePriceIndicator, this.period);
    }

    /**
     * 从强类型参数中创建具有名称的 RSI 阈值规则。
     *
     * @param series    支撑 K 线序列
     * @param direction 比较方向
     * @param period    RSI 周期
     * @param threshold 用于比较的阈值
     * @since 0.29.1
     */
    public RsiThresholdRule(BarSeries series, ThresholdDirection direction, int period, double threshold) {
        this(new ClosePriceIndicator(Objects.requireNonNull(series, "series")), period,
                series.numFactory().numOf(threshold), direction);
    }

    /**
     * 从简洁的标签参数中重构规则。
     *
     * @param series 支撑 K 线序列
     * @param params 简洁标签参数
     * @since 0.29.1
     */
    public RsiThresholdRule(BarSeries series, String... params) {
        this(new ClosePriceIndicator(Objects.requireNonNull(series, "series")), parsePeriod(params),
                parseThreshold(series, params), parseDirection(params));
    }

    /**
     * 测试 RSI 值是否高于或低于配置的阈值。
     *
     * @param index         K 线索引
     * @param tradingRecord 交易记录上下文
     * @return {@code true} 当阈值条件满足时
     * @since 0.29.1
     */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        Num value = getRsiIndicator().getValue(index);
        boolean satisfied = direction == ThresholdDirection.ABOVE ? value.isGreaterThan(threshold)
                : value.isLessThan(threshold);
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }

    private RSIIndicator getRsiIndicator() {
        if (rsiIndicator == null) {
            rsiIndicator = new RSIIndicator(closePriceIndicator, period);
        }
        return rsiIndicator;
    }

    private static String[] labelParameters(ThresholdDirection direction, int period, Num threshold) {
        return new String[] { direction.name(), String.valueOf(period), formatThreshold(threshold) };
    }

    private static int validatePeriod(int period) {
        if (period <= 0) {
            throw new IllegalArgumentException("RsiThresholdRule period must be greater than zero.");
        }
        return period;
    }

    private static Num validateThreshold(Num threshold) {
        Objects.requireNonNull(threshold, "threshold");
        if (!Num.isFinite(threshold)) {
            throw new IllegalArgumentException("RsiThresholdRule threshold must be a finite value");
        }
        return threshold;
    }

    private static Num normalizeThreshold(ClosePriceIndicator closePriceIndicator, Num threshold) {
        // 阈值可以以与通常不同的 NumFactory 格式提供。
        // 支持关闭价格序列；比较和标签重建必须都使用该序列工厂，因此跨工厂的 Num 实例永远不会泄漏到 isSatisfied 或到循环遍历的标签中。
        Num validated = validateThreshold(threshold);
        return validateThreshold(closePriceIndicator.getBarSeries().numFactory().numOf(validated.getDelegate()));
    }

    private static ThresholdDirection parseDirection(String... params) {
        validateParams(params);
        try {
            return ThresholdDirection.valueOf(params[0]);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("RsiThresholdRule direction must be ABOVE or BELOW.", ex);
        }
    }

    private static int parsePeriod(String... params) {
        validateParams(params);
        try {
            int period = Integer.parseInt(params[1]);
            return validatePeriod(period);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("RsiThresholdRule period must be an integer.", ex);
        }
    }

    private static Num parseThreshold(BarSeries series, String... params) {
        validateParams(params);
        try {
            return validateThreshold(series.numFactory().numOf(params[2]));
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("RsiThresholdRule threshold must be a finite value", ex);
        }
    }

    private static String formatThreshold(Num threshold) {
        String canonical = threshold.toString();
        // 仅在规范的小数字符串为精确整数时才保持紧凑。
        // 切勿对双精度数值进行四舍五入处理：像“30.0000000000000000000001”这样的高精度数值会被缩放到“30”，并且会破坏通过 JSON
        // 格式重建时的标签精度。
        try {
            java.math.BigDecimal value = new java.math.BigDecimal(canonical);
            if (value.stripTrailingZeros().scale() <= 0) {
                return value.toBigIntegerExact().toString();
            }
        } catch (NumberFormatException ignored) {
            // 非十进制规范形式（例如，自定义的 Num toString）；
            // 保持规范字符串原样。
        }
        return canonical;
    }

    private static void validateParams(String... params) {
        if (params == null || params.length != 3) {
            throw new IllegalArgumentException("RsiThresholdRule expects [direction, period, threshold].");
        }
    }

    /**
     * 用于阈值比较的方向。
     *
     * @since 0.29.1
     */
    public enum ThresholdDirection {
        ABOVE, BELOW
    }
}
