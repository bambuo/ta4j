/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.num.Num;

/**
 * 三根内部下跌 K 线指标。
 *
 * <p>
 * 默认情况下，Harami 基线会平均处理前一段时间的
 * {@link CandleThresholdSupport#DEFAULT_AVERAGE_PERIOD}K 线形态；可以使用
 * {@link #ThreeInsideDownIndicator(BarSeries, int)} 来调整此功能。
 *
 * <p>
 * 与文档中记录的 {@code index} 处三根 K 线的“三 K 线内下趋势”形态相匹配，适用于 {@code index - 2}（第一根 K
 * 线）、{@code index - 1}（第二根 K 线）和 {@code index}（第三根 K 线）。
 *
 * <pre>
 * 前两根 K 线在 index - 1 处构成看跌孕线形态：
 *     BearishHaramiIndicator(index - 1)
 * 第三根为阴线，收盘价严格低于第一根的开盘价，确认形态：
 *     close(third) &lt; open(first)
 * </pre>
 *
 * <p>
 * Harami 条件会重复使用 {@link BearishHaramiIndicator}，并且 {@code averagePeriod}
 * 相同，因此会评估长阳型的第一根阳线、短阴型的第二根阴线，以及共享的适应性阳线阈值。第三根 K
 * 线的确认关闭和熊市趋势是严格的，而且非连续的开始或结束时间从未与第三根 K 线的时间匹配。
 *
 * <p>
 * 默认构造方法使用 5 根 K 线计算基准（{@code averagePeriod} = 5）。
 *
 * <p>
 * 该指标在 {@code averagePeriod + 2} 根 K 线之后保持稳定，即“harami”模式的不稳定计数加一，作为确认的第三根 K
 * 线。在之前的边界，或者当保留的历史数据无法追溯到第一根 K 线时，该指标将返回 {@code false}。
 *
 * <p>
 * 传统上，黄昏星出现在上涨趋势之后时被视为看跌反转信号。本指标不判断前期趋势或其他方向条件，调用方须显式组合相应规则才能判断反转背景。
 *
 * @see <a href="https://www.investopedia.com/terms/t/three-inside-updown.asp">
 *      https://www.investopedia.com/terms/t/three-inside-updown.asp</a>
 * @since 0.22.2
 */
public class ThreeInsideDownIndicator extends CandlePatternIndicator {

    private final int averagePeriod;

    final transient BearishHaramiIndicator harami;

    /**
     * 默认平均期的构造方法
     *
     * @param series K 线序列
     */
    public ThreeInsideDownIndicator(final BarSeries series) {
        super(CandleThresholdSupport.validateSeriesAndAveragePeriod(series,
                CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD),
                CandleThresholdSupport.forSeries(series, CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD));

        this.averagePeriod = CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD;
        this.harami = new BearishHaramiIndicator(series, averagePeriod);
    }

    /**
     * 具有自定义平均期的构造方法。
     *
     * @param series        K 线序列
     * @param averagePeriod 之前 K 线的数量平均到每个实体的基线中
     * @throws IllegalArgumentException 如果 {@code averagePeriod} 低于 1 或高于
     *                                  {@link CandleThresholdSupport#MAX_AVERAGE_PERIOD}
     * @since 0.24.2
     */
    public ThreeInsideDownIndicator(final BarSeries series, final int averagePeriod) {
        super(CandleThresholdSupport.validateSeriesAndAveragePeriod(series, averagePeriod),
                CandleThresholdSupport.forSeries(series, averagePeriod));

        this.averagePeriod = averagePeriod;
        this.harami = new BearishHaramiIndicator(series, averagePeriod);
    }

    @Override
    int latestBaselineIndex(final int index) {
        return index - 2;
    }

    @Override
    protected Boolean calculate(int index) {
        BarSeries series = getBarSeries();
        if (index < getCountOfUnstableBars() || index - 2 < series.getBeginIndex()) {
            return false;
        }
        Bar firstBar = series.getBar(index - 2);
        Bar thirdBar = series.getBar(index);

        return harami.getValue(index - 1) && Num.isFinite(thirdBar.getOpenPrice())
                && Num.isFinite(thirdBar.getClosePrice())
                && thirdBar.getClosePrice().isLessThan(firstBar.getOpenPrice()) && thirdBar.isBearish();
    }

    @Override
    public int getCountOfUnstableBars() {
        return harami.getCountOfUnstableBars() + 1;
    }
}
