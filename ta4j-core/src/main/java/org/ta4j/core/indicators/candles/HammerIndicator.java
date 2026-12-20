/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

/**
 * 锤子线指标。
 *
 * <p>
 * 当指数 {@code i} 的 K 线图具有短体、长下影、非常短的上影，并且其体底位于前一根 K 线的低点附近时，这种 K 线形态被称为“锤子”。
 *
 * <pre>
 * body_i &lt; 0.5 * average(body[i-averagePeriod] ... body[i-1])
 * lowerShadow_i &gt; 2.0 * average(body[i-averagePeriod] ... body[i-1])
 * upperShadow_i &lt;= 0.1 * average(range[i-averagePeriod] ... range[i-1])
 * |min(open_i, close_i) - low_(i-1)| &lt;= 0.1 * average(range[i-averagePeriod] ... range[i-1])
 * </pre>
 *
 * 实体部分与下影线的比较为<em>严格</em>；上影线与实体位置比较的阈值则达到<em> inclusive </em>。
 *
 * <p>
 * 该指标仅评估 K 线图的几何形态，不评估趋势或方向背景。传统上，锤子形态只有在下跌趋势之后才被解释为看涨反转信号——这是该指标无法处理的背景情况。
 *
 * @see <a href="https://www.investopedia.com/terms/h/hammer.asp">
 *      https://www.investopedia.com/terms/h/hammer.asp</a>
 */
public class HammerIndicator extends CandlePatternIndicator {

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
    public HammerIndicator(final BarSeries series) {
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
    public HammerIndicator(final BarSeries series, final int averagePeriod) {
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
        final Num priorLow = getBarSeries().getBar(index - 1).getLowPrice();
        if (!Num.isFinite(priorLow)) {
            return false;
        }
        final Num open = bar.getOpenPrice();
        final Num close = bar.getClosePrice();
        if (open == null || close == null || !Num.isFinite(open) || !Num.isFinite(close)) {
            return false;
        }
        final Num bodyBottom = open.min(close);

        return thresholds.isShortBody(index) && thresholds.isLongShadow(index, lowerShadow)
                && thresholds.isShortShadow(index, upperShadow) && thresholds.isNear(index, bodyBottom, priorLow);
    }

    @Override
    public int getCountOfUnstableBars() {
        return averagePeriod;
    }
}
