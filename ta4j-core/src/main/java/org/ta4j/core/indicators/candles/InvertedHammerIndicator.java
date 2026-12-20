/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

/**
 * 倒锤烛形指标。
 *
 * <p>
 * 当指数 {@code i} 的 K 线图呈现倒锤形态时，即其阴线部分较短，上影线较长，下影线非常短，并且开盘价严格低于前一根 K 线的收盘价。
 *
 * <pre>
 * body_i &lt; 0.5 * average(body[i-averagePeriod] ... body[i-1])
 * upperShadow_i &gt; 2.0 * average(body[i-averagePeriod] ... body[i-1])
 * lowerShadow_i &lt;= 0.1 * average(range[i-averagePeriod] ... range[i-1])
 * open_i &lt; close_(i-1)
 * </pre>
 *
 * 实体部分与上影的比较为<em>严格</em>；下影比较在阈值处为<em>包含</em>，而缺口下降的比较为<em>严格</em>（与之前收盘价持平的开口不视为倒锤形线）。
 *
 * <p>
 * 该指标仅评估 K 线的几何形态，不评估趋势或方向背景。传统上，倒锤形柱只在上行趋势之后才被解释为看涨反转信号——这是该指标无法提供的背景信息。
 * 
 * @see <a href="https://www.investopedia.com/terms/i/invertedhammer.asp">
 *      https://www.investopedia.com/terms/i/invertedhammer.asp</a>
 */
public class InvertedHammerIndicator extends CandlePatternIndicator {

    /**
     * preceding candles 的数量被平均到 body 和 range baseline 中。
     */
    private final int averagePeriod;

    /** 当前 K 线的上影线，与内部支撑线共享。 */
    private final transient Indicator<Num> upperShadow;

    /** 当前 K 线的下影线，与内部支撑线共享。 */
    private final transient Indicator<Num> lowerShadow;

    /**
     * 构造方法，推荐的默认平均周期为 5 根 K 线周期。
     *
     * @param series K 线序列
     */
    public InvertedHammerIndicator(final BarSeries series) {
        this(series, CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD);
    }

    /**
     * 具有自定义平均期的构造方法。
     *
     * @param series        K 线序列
     * @param averagePeriod preceding candles 的数量被平均到每个基线上；至少必须为 1
     * @throws IllegalArgumentException 如果 {@code averagePeriod} 低于 1
     * @since 0.24.2
     */
    public InvertedHammerIndicator(final BarSeries series, final int averagePeriod) {
        super(series, CandleThresholdSupport.forSeries(series, averagePeriod));
        this.averagePeriod = averagePeriod;
        this.upperShadow = thresholds.upperShadow();
        this.lowerShadow = thresholds.lowerShadow();
    }

    @Override
    protected Boolean calculate(final int index) {
        if (index - 1 < getBarSeries().getBeginIndex()) {
            return false;
        }
        final Bar bar = getBarSeries().getBar(index);
        final Num priorClose = getBarSeries().getBar(index - 1).getClosePrice();
        final Num openPrice = bar.getOpenPrice();
        // 保护两个差距操作数：非有限的前收盘或开盘价不得出现。DoubleNum 订单的订单号下限为 -0.0，上限为 0.0，因此两个价格值均为零。
        // 将登记为下跌的缺口；相等的价格条件不适用。
        final boolean opensBelow = Num.isFinite(openPrice) && Num.isFinite(priorClose)
                && !(openPrice.isZero() && priorClose.isZero()) && openPrice.isLessThan(priorClose);

        return thresholds.isShortBody(index) && thresholds.isLongShadow(index, upperShadow)
                && thresholds.isShortShadow(index, lowerShadow) && opensBelow;
    }

    @Override
    public int getCountOfUnstableBars() {
        return averagePeriod;
    }
}
