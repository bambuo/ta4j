/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

/**
 * 倒V 型 K 线指标
 *
 * <p>
 * 当指数 {@code i} 的 K 线图具有短小的实体、较长的下影线、非常短的上影线，并且其实体的顶端位于前一根 K 线的高点附近时，这种 K
 * 线图被称为“悬挂人”。
 *
 * <pre>
 * body_i &lt; 0.5 * average(body[i-averagePeriod] ... body[i-1])
 * lowerShadow_i &gt; 2.0 * average(body[i-averagePeriod] ... body[i-1])
 * upperShadow_i &lt;= 0.1 * average(range[i-averagePeriod] ... range[i-1])
 * |max(open_i, close_i) - high_(i-1)| &lt;= 0.1 * average(range[i-averagePeriod] ... range[i-1])
 * </pre>
 *
 * 实体部分与下影线的比较为<em>严格</em>；上影线与实体位置比较的阈值则达到<em> inclusive </em>。
 *
 * <p>
 * 该指标仅评估 K 线图的几何形态，不评估趋势或方向背景。通常认为，倒挂阳线只有在上涨趋势之后才被视为熊势反转信号——而该指标并不具备判断这种背景的能力。
 *
 * @see <a href="https://www.investopedia.com/terms/h/hangingman.asp">
 *      https://www.investopedia.com/terms/h/hangingman.asp</a>
 */
public class HangingManIndicator extends CandlePatternIndicator {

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
    public HangingManIndicator(final BarSeries series) {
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
    public HangingManIndicator(final BarSeries series, final int averagePeriod) {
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
        final Num priorHigh = getBarSeries().getBar(index - 1).getHighPrice();
        if (!Num.isFinite(priorHigh)) {
            return false;
        }
        final Num open = bar.getOpenPrice();
        final Num close = bar.getClosePrice();
        if (open == null || close == null || !Num.isFinite(open) || !Num.isFinite(close)) {
            return false;
        }
        final Num bodyTop = open.max(close);
        return thresholds.isShortBody(index) && thresholds.isLongShadow(index, lowerShadow)
                && thresholds.isShortShadow(index, upperShadow) && thresholds.isNear(index, bodyTop, priorHigh);
    }

    @Override
    public int getCountOfUnstableBars() {
        return averagePeriod;
    }
}
