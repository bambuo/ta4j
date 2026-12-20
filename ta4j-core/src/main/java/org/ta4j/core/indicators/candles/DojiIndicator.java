/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 十字星形态指标。
 *
 * <p>
 * 当某只股票的 K 线在指数 {@code i} 时，如果其实体大小不超过其前两根 K 线的 {@code averagePeriod}K
 * 线的平均高低区间的 {@code rangeFactor} 倍，则称为“doji”。
 *
 * <pre>
 * |close_i - open_i| &lt;= rangeFactor * average(range[i-averagePeriod] ... range[i-1])
 * </pre>
 *
 * 比较结果为<em> inclusive </em>：如果实体长度正好等于阈值（包括零实体在零范围基线情况下的情况），则仍视为“多空”。
 *
 * <p>
 * 对于正范围因子，来自畸形高低数据的负先前范围永远不符合条件。明确的零因子分支仍然是一个精确的零体检查。
 * <p>
 * 对于除标准十分之一之外的自定义正范围因子，通过将体积极范围因子
 * {@code |open_i - close_i| / rangeFactor <= priorAverage}
 * 重新缩放，可以比较低于正常比率区域之外的有限体积极范围差异。 这避免了将超过其包含阈值的实体舍入到比例边界以下。
 * 无论基线有多小，一个零体（开盘价等于收盘价）仍然保持为零，符合“十字星”的定义。 一个会低于正常下限的比率，其 dividends
 * 会被先缩放到正常范围内，因此比较会保持正常范围的相对精度，而不是崩溃到包含边界上。 只有当原始差异超过 {@link Num}
 * 类型（有限端点的间距大于可表示的数量级）时，才在求差异之前将每个操作数除以基线，即
 * {@code |open_i / priorAverage - close_i / priorAverage| <= rangeFactor}。这样可以保持溢出情况下的精确顺序，并符合
 * DecimalNum 在 DoubleNum 下的精确算术规则。
 *
 * <p>
 * 标准十分之一的因子归属于 {@link CandleThresholdSupport}，其融合的原始十倍比较保留了包容性边界，这一边界在
 * {@code DoubleNum} 下会被四舍五入的 quotient 所抹除。
 *
 * 直接使用有限的原始全尺度历史平均值，而不是从其半尺度表示中重建，因此可表示的次正常范围边界仍然保持有序。
 *
 * <p>
 * 当恢复的全尺度历史平均数据本身溢出（即基线窗口溢出）时，比较结果仍保持在保留的半尺度上：
 * {@code |open_i / 2 - close_i / 2| <= rangeFactor * halfPriorAverage}.
 * 即使在恢复全尺寸体和阈值溢出时也能保持精确的排序。不确定的半尺寸操作数会被保守地拒绝。
 *
 * <p>
 * 该指标仅评估 K 线的几何形态；它并不评估趋势或方向背景。传统上，十字星被解释为市场犹豫不决的迹象，但是否意味着反转则取决于相关背景。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:chart_analysis:introduction_to_candlesticks#doji">
 *      http://stockcharts.com/school/doku.php?id=chart_school:chart_analysis:introduction_to_candlesticks#doji</a>
 */
public class DojiIndicator extends CandlePatternIndicator {

    /** 之前的所有 K 线价格的平均值计入范围基线中。 */
    private final int averagePeriod;

    /**
     * 将因子应用于之前的均值范围，以得出“十字星体”的阈值。
     */
    private final double rangeFactor;

    /**
     * {@code 2^53}：将比率调整至低于低于正常水平的下限，使其处于正常范围内，从而保持完整的相对精度。
     */
    private static final double RATIO_SCALE = 0x1p53;

    /**
     * {@code 2^-1022}：最小的正正常幅度；低于此幅度的为次正常幅度，且呈圆形分布，次正常幅度之间的间隔较宽。
     */
    private static final double MIN_NORMAL_MAGNITUDE = 0x1p-1022;

    /**
     * 采用推荐默认设置的结构化数据：5 根 K 线图范围基线，以及 0.1 的范围因子。
     *
     * @param series K 线序列
     * @since 0.24.2
     */
    public DojiIndicator(BarSeries series) {
        super(validateConfiguration(series, CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD,
                CandleThresholdSupport.DOJI_RANGE_FACTOR),
                CandleThresholdSupport.forSeries(series, CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD));
        this.averagePeriod = CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD;
        this.rangeFactor = CandleThresholdSupport.DOJI_RANGE_FACTOR;
    }

    /**
     * 具有自定义平均周期和区间因子的构造方法。
     *
     * @param series        K 线序列
     * @param averagePeriod 前置 K 线的数量平均在基线范围内；必须介于 1 到
     *                      {@link CandleThresholdSupport#MAX_AVERAGE_PERIOD}（包括
     *                      0）之间。
     * @param rangeFactor   应用于之前的平均值的因子；必须是有限的且非负；带符号的零被规范为正零，因此 {@code == 0} 在每次
     *                      {@link Num} 实施中的行为是相同的
     * @throws IllegalArgumentException 如果 {@code averagePeriod} 低于 1 或高于
     *                                  {@link CandleThresholdSupport#MAX_AVERAGE_PERIOD}，或者如果
     *                                  {@code rangeFactor} 不是有限的或者为负数
     */

    public DojiIndicator(BarSeries series, int averagePeriod, double rangeFactor) {
        super(validateConfiguration(series, averagePeriod, rangeFactor),
                CandleThresholdSupport.forSeries(series, averagePeriod));
        this.averagePeriod = averagePeriod;

        // 规范化带符号的零值：DoubleNum 的 Double.compare 方法在-0.0 以上时返回 0.0，这将翻转零值形态下的包含性“多空线”阈值。
        this.rangeFactor = rangeFactor == 0d ? 0d : rangeFactor;
    }

    @Override
    protected Boolean calculate(int index) {
        if (!thresholds.isValid(index)) {
            return false;
        }
        final Bar bar = getBarSeries().getBar(index);
        final Num open = bar.getOpenPrice();
        final Num close = bar.getClosePrice();
        if (open == null || close == null || !Num.isFinite(open) || !Num.isFinite(close)) {
            // 不可用的 K 线端点（例如 NaN 开盘或收盘）会使实体的大小无法定义：在这种情况下，不将其视为“十字星”形态。
            return false;
        }
        final NumFactory numFactory = getBarSeries().numFactory();
        final Num bodyMagnitude = open.minus(close).abs();
        if (rangeFactor == 0d) {
            // 一个零范围因子只允许一个完全没有幅度的实体存在。
            // 以下的比例比较表明，在 DoubleNum 的情况下，一个非零的次正态体会低于零，并且会被误分类为“十字星”形态。
            // 直接比较原始体的幅度；在每次执行 Num 函数时，当 open 等于 close 时，该幅度始终为零。
            return !bodyMagnitude.isPositive();
        }
        if (Double.compare(rangeFactor, CandleThresholdSupport.DOJI_RANGE_FACTOR) == 0) {
            return thresholds.isDoji(index);
        }
        final Num rawPriorAverage = thresholds.rawPriorAverageRange().getValue(index);
        final Num priorAverage = Num.isFinite(rawPriorAverage) ? rawPriorAverage
                : thresholds.priorAverageRange().getValue(index);
        if (!Num.isFinite(priorAverage)) {
            // 将双方都保持在保留的半比例上。在比较之前先恢复阈值，这样即使它们的确切量级有所不同，但在 DoubleNum
            // 条件下，溢出比较时，主体和阈值的比较结果仍然相等。
            final Num two = numFactory.numOf(2);
            final Num halfBodyMagnitude = open.dividedBy(two).minus(close.dividedBy(two)).abs();
            final Num halfThreshold = thresholds.halfPriorAverageRange()
                    .getValue(index)
                    .multipliedBy(numFactory.numOf(rangeFactor));
            if (Num.isNaNOrNull(halfBodyMagnitude) || Num.isNaNOrNull(halfThreshold)) {
                return false;
            }
            return !halfBodyMagnitude.isGreaterThan(halfThreshold);
        }
        if (priorAverage.isNegative()) {
            // 异常的负区间并不构成距离阈值
            return false;
        }
        if (priorAverage.isZero()) {
            // 零区间的基线没有缩放参考：只有完全没有 body 的 K 线才能符合这一条件。
            return !bodyMagnitude.isPositive();
        }
        final Num difference = open.minus(close);
        if (Num.isFinite(difference)) {
            // 两个端点共享一个有限的尺度：一个零体（开放等于关闭）始终保持为零，因此无论基线有多小，它都符合“十字星”的定义。
            final Num factor = numFactory.numOf(rangeFactor);
            if (bodyMagnitude.isLessThan(priorAverage.multipliedBy(numFactory.numOf(MIN_NORMAL_MAGNITUDE)))) {
                // 该比例会低于次正常下限，其中一个向下取整的商可能会落在因子下方的包含边界上：首先将被除数缩放到正常范围内，这样比较才能保持正常范围内的相对精度。一个溢出的缩放因子（即超过
                // MAX / 2^53 的因子）只能超过次正常比例，因此……
                // 缩放比较仍然会得出“doji”判断结果。
                final Num ratioScale = numFactory.numOf(RATIO_SCALE);
                final Num scaledRatio = bodyMagnitude.multipliedBy(ratioScale).dividedBy(priorAverage);
                final Num scaledFactor = factor.multipliedBy(ratioScale);
                if (thresholds.isWithinUlpBoundary(scaledRatio, scaledFactor)) {
                    return thresholds.isAtMostCanonicalFactorOfPriorAverageRange(index, bodyMagnitude.doubleValue(),
                            rangeFactor);
                }
                return !scaledRatio.isGreaterThan(scaledFactor);
            }
            final Num scaledBodyMagnitude = bodyMagnitude.dividedBy(factor);
            if (thresholds.isWithinUlpBoundary(scaledBodyMagnitude, priorAverage)) {
                return thresholds.isAtMostCanonicalFactorOfPriorAverageRange(index, bodyMagnitude.doubleValue(),
                        rangeFactor);
            }
            return !scaledBodyMagnitude.isGreaterThan(priorAverage);
        }
        // 尽管端点是有限的，但原始差异仍然超过了数值类型的表示范围。在求差异之前，先对每个操作数除以基准值。
        // 保持精确的顺序；超出无穷大的比例差异只能超过一个有限的范围因子，这与 DecimalNum 的精确算术运算相符。
        final Num scaledBody = open.dividedBy(priorAverage).minus(close.dividedBy(priorAverage)).abs();
        return !scaledBody.isGreaterThan(numFactory.numOf(rangeFactor));
    }

    @Override
    public int getCountOfUnstableBars() {
        return averagePeriod;
    }

    private static BarSeries validateConfiguration(BarSeries series, int averagePeriod, double rangeFactor) {
        BarSeries validatedSeries = CandleThresholdSupport.validateSeriesAndAveragePeriod(series, averagePeriod);
        if (!Double.isFinite(rangeFactor) || rangeFactor < 0d) {
            throw new IllegalArgumentException("rangeFactor must be finite and >= 0, but was: " + rangeFactor);
        }
        return validatedSeries;
    }
}
