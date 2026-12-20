/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 适用于满板式 K 线图形态指标的共享逻辑。
 *
 * <p>
 * 在索引 {@code i} 的平顶 K 线是一种方向性 K 线，其实体部分严格大于
 * 1.0（CandleThresholdSupport.LONG_BODY_FACTOR）乘以前三个 {@code averagePeriod}K
 * 线的平均实体部分，且其上影线和下影线分别不超过
 * 0.1（CandleThresholdSupport.SHORT_SHADOW_RANGE_FACTOR）乘以同一前一个窗口内的平均高低范围。
 *
 * <pre>
 * body_i &gt; 1.0 * average(body[i-averagePeriod] ... body[i-1])
 * upperShadow_i &lt;= 0.1 * average(range[i-averagePeriod] ... range[i-1])
 * lowerShadow_i &lt;= 0.1 * average(range[i-averagePeriod] ... range[i-1])
 * </pre>
 *
 * 实体长度采用<em>严格</em>比较，上下影线的比较均<em>包含</em>阈值。具体子类决定要求阳线（收盘价 &gt; 开盘价）还是阴线（开盘价
 * &gt; 收盘价）。实体为零（开盘价等于收盘价）时两者都不满足。
 *
 * <p>
 * 该指标仅评估 K 线图的几何形态，不评估趋势或方向背景。传统上，直线型 K
 * 线图被解释为单向趋势的强烈信号，但是否能够预测趋势的延续则取决于使用该指标的上下文。
 *
 * @since 0.19
 */
abstract class AbstractMarubozuIndicator extends CandlePatternIndicator {

    /**
     * preceding candles 的数量被平均到 body 和 range baseline 中。
     */
    private final int averagePeriod;

    /**
     * 自定义体块阈值，或者当此指标使用标准共享阈值时的 {@code null}。
     */
    private final Num bodyToAverageBodyRatio;

    /** 自定义上影线与主体部分的阈值。 */
    private final Num upperShadowToBodyRatio;

    /** 自定义下影线与主体部分的阈值。 */
    private final Num lowerShadowToBodyRatio;

    /** 当前 K 线的上影线，与内部支撑线共享。 */
    private final transient Indicator<Num> upperShadow;

    /** 当前 K 线的下影线，与内部支撑线共享。 */
    private final transient Indicator<Num> lowerShadow;

    /**
     * 构造方法，推荐的默认平均周期为 5 根 K 线周期。
     *
     * @param series K 线序列
     */
    AbstractMarubozuIndicator(final BarSeries series) {
        this(series, CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD);
    }

    /**
     * 具有自定义平均期的构造方法。
     *
     * @param series        K 线序列
     * @param averagePeriod preceding candles 的数量被平均到每个基线上；至少必须为 1
     * @throws IllegalArgumentException 如果 {@code averagePeriod} 低于 1
     */
    AbstractMarubozuIndicator(final BarSeries series, final int averagePeriod) {
        super(series, CandleThresholdSupport.forSeries(series, averagePeriod));
        this.averagePeriod = averagePeriod;
        this.upperShadow = thresholds.upperShadow();
        this.lowerShadow = thresholds.lowerShadow();
        this.bodyToAverageBodyRatio = null;
        this.upperShadowToBodyRatio = null;
        this.lowerShadowToBodyRatio = null;
    }

    /**
     * 具有自定义主体和主体相对影线阈值的兼容性构建器。
     *
     * @param series                 K 线序列
     * @param averagePeriod          preceding candles 的数量被平均到主体基线中；至少必须为 1
     * @param bodyToAverageBodyRatio 严格超过的体到体比；必须有限且为正
     * @param upperShadowToBodyRatio 包含性的上影与体積比例；必须是有限且非负的。
     * @param lowerShadowToBodyRatio 包含性的下影与体積比例；必须是有限且非负的。
     * @throws IllegalArgumentException 如果阈值超出其有效范围
     */
    AbstractMarubozuIndicator(final BarSeries series, final int averagePeriod, final double bodyToAverageBodyRatio,
            final double upperShadowToBodyRatio, final double lowerShadowToBodyRatio) {
        this(validatedConfiguration(series, averagePeriod, bodyToAverageBodyRatio, upperShadowToBodyRatio,
                lowerShadowToBodyRatio));
    }

    private AbstractMarubozuIndicator(final Configuration configuration) {
        super(configuration.series(),
                CandleThresholdSupport.forSeries(configuration.series(), configuration.averagePeriod()));
        this.averagePeriod = configuration.averagePeriod();
        this.bodyToAverageBodyRatio = configuration.bodyToAverageBodyRatio();
        this.upperShadowToBodyRatio = configuration.upperShadowToBodyRatio();
        this.lowerShadowToBodyRatio = configuration.lowerShadowToBodyRatio();
        this.upperShadow = thresholds.upperShadow();
        this.lowerShadow = thresholds.lowerShadow();
    }

    @Override
    protected Boolean calculate(final int index) {
        if (bodyToAverageBodyRatio == null) {
            return thresholds.isLongBody(index) && thresholds.isShortShadow(index, upperShadow)
                    && thresholds.isShortShadow(index, lowerShadow) && hasExpectedDirection(index);
        }
        return thresholds.isLongBody(index, bodyToAverageBodyRatio)
                && thresholds.isShortShadowRelativeToBody(index, upperShadow, upperShadowToBodyRatio)
                && thresholds.isShortShadowRelativeToBody(index, lowerShadow, lowerShadowToBodyRatio)
                && hasExpectedDirection(index);
    }

    @Override
    public int getCountOfUnstableBars() {
        return averagePeriod;
    }

    private boolean hasExpectedDirection(final int index) {
        final Bar bar = getBarSeries().getBar(index);
        return isBullish() ? bar.isBullish() : bar.isBearish();
    }

    private static Configuration validatedConfiguration(final BarSeries series, final int averagePeriod,
            final double bodyToAverageBodyRatio, final double upperShadowToBodyRatio,
            final double lowerShadowToBodyRatio) {
        final BarSeries validatedSeries = CandleThresholdSupport.validateSeriesAndAveragePeriod(series, averagePeriod);
        validatePositiveFactor(bodyToAverageBodyRatio, "bodyToAverageBodyRatio");
        validateNonNegativeFactor(upperShadowToBodyRatio, "upperShadowToBodyRatio");
        validateNonNegativeFactor(lowerShadowToBodyRatio, "lowerShadowToBodyRatio");

        final NumFactory numFactory = validatedSeries.numFactory();
        return new Configuration(validatedSeries, averagePeriod, numFactory.numOf(bodyToAverageBodyRatio),
                numFactory.numOf(upperShadowToBodyRatio == 0d ? 0d : upperShadowToBodyRatio),
                numFactory.numOf(lowerShadowToBodyRatio == 0d ? 0d : lowerShadowToBodyRatio));
    }

    private static void validatePositiveFactor(final double factor, final String name) {
        if (!Double.isFinite(factor) || factor <= 0d) {
            throw new IllegalArgumentException(name + " must be finite and > 0, but was: " + factor);
        }
    }

    private static void validateNonNegativeFactor(final double factor, final String name) {
        if (!Double.isFinite(factor) || factor < 0d) {
            throw new IllegalArgumentException(name + " must be finite and >= 0, but was: " + factor);
        }
    }

    private record Configuration(BarSeries series, int averagePeriod, Num bodyToAverageBodyRatio,
            Num upperShadowToBodyRatio, Num lowerShadowToBodyRatio) {
    }

    /**
     * @return {@code true}：如果满仓 K 线需要上涨趋势（收盘价&gt;） 开盘时，如果需要出现阴线，则设置为
     *         {@code false}；如果需要出现阳线，则设置为&gt; (关闭)。
     * @since 0.19
     */

    protected abstract boolean isBullish();
}
