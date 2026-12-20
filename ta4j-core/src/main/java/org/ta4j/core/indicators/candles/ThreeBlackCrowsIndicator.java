/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

/**
 * 三只乌鸦形态指标。
 *
 * <p>
 * 在 {@code index} 处检查连续四根 K 线是否构成三只乌鸦形态。{@code index - 3} 处为阳线，随后
 * {@code index - 2}、{@code index - 1} 和 {@code index} 处为三根阴线：
 *
 * <pre>
 * 索引 index - 3 处为阳线
 * 对 k ∈ {index - 2, index - 1, index}，每根 K 线均为阴线，且
 *     下影线很短：
 *         lowerShadow(k) &lt;= 0.1 * priorAverageRange(k)
 * 第一根阴线的开盘价严格低于前一根阳线的最高价：
 *     open(index - 2) &lt; high(index - 3)
 * 第二根和第三根阴线的开盘价均位于前一根实体内，收盘价严格
 *     低于前一根的收盘价：
 *         open(k) &lt; open(k - 1) &amp;&amp; open(k) &gt; close(k - 1)
 *         close(k) &lt; close(k - 1)
 * </pre>
 *
 * <p>
 * 下影线条件包含边界，长度恰好等于自适应阈值时也满足条件。开盘价与前一根实体的相对位置以及收盘价的递减关系均采用严格比较。 短影线阈值使用此前
 * {@code averagePeriod} 根 K 线的共享自适应基准计算。
 *
 * <p>
 * 默认构造方法使用 5 根 K 线计算基准（{@code averagePeriod} = 5）。
 *
 * <p>
 * 偏移量 0 至 2 处的三根阴线都需检查阈值，因此经过 {@code averagePeriod + 2} 根 K 线后指标才稳定。偏移量 3
 * 处的阳线只需检查几何形态，不需要预热，但必须保留该根 K 线。指标尚未稳定或历史数据已不包含该阳线时，返回 {@code false}。
 *
 * <p>
 * 传统上，黄昏星出现在上涨趋势之后时被视为看跌反转信号。本指标不判断前期趋势或其他方向条件，调用方须显式组合相应规则才能判断反转背景。
 *
 * @see <a href="http://www.investopedia.com/terms/t/three_black_crows.asp">
 *      http://www.investopedia.com/terms/t/three_black_crows.asp</a>
 */
public class ThreeBlackCrowsIndicator extends CandlePatternIndicator {

    /** preceding candles 的数量被平均到下影线的基线中。 */
    private final int averagePeriod;

    private final transient Indicator<Num> lowerShadow;

    /**
     * 默认平均期的构造方法
     *
     * @param series K 线序列
     * @since 0.24.2
     */
    public ThreeBlackCrowsIndicator(BarSeries series) {
        super(CandleThresholdSupport.validateSeriesAndAveragePeriod(series,
                CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD),
                CandleThresholdSupport.forSeries(series, CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD));
        this.averagePeriod = CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD;
        this.lowerShadow = thresholds.lowerShadow();
    }

    @Override
    int latestBaselineIndex(final int index) {
        return index - 2;
    }

    /**
     * 具有自定义平均期的构造方法。
     *
     * @param series        K 线序列
     * @param averagePeriod 前一支 K 线的数量被平均到下影线基线中
     * @throws IllegalArgumentException 如果 {@code averagePeriod} 低于 1 或高于
     *                                  {@link CandleThresholdSupport#MAX_AVERAGE_PERIOD}
     * @since 0.24.2
     */
    public ThreeBlackCrowsIndicator(BarSeries series, int averagePeriod) {
        super(CandleThresholdSupport.validateSeriesAndAveragePeriod(series, averagePeriod),
                CandleThresholdSupport.forSeries(series, averagePeriod));
        this.averagePeriod = averagePeriod;
        this.lowerShadow = thresholds.lowerShadow();
    }

    @Override
    protected Boolean calculate(int index) {
        BarSeries series = getBarSeries();
        if (index < getCountOfUnstableBars() || index - 3 < series.getBeginIndex()) {
            // 我们需要 4 根 K 线：1 根白色 K 线，3 根黑色 K 线
            return false;
        }
        Bar firstCrow = series.getBar(index - 2);
        Bar secondCrow = series.getBar(index - 1);
        Bar thirdCrow = series.getBar(index);
        // 可选的 OHLC 端点不携带下影几何信息；影线指标会在非有限保护区内引用空价格。
        if (firstCrow.getOpenPrice() == null || firstCrow.getClosePrice() == null || firstCrow.getLowPrice() == null
                || secondCrow.getOpenPrice() == null || secondCrow.getClosePrice() == null
                || secondCrow.getLowPrice() == null || thirdCrow.getOpenPrice() == null
                || thirdCrow.getClosePrice() == null || thirdCrow.getLowPrice() == null) {
            return false;
        }

        if (!Num.isFinite(lowerShadow.getValue(index - 2)) || !Num.isFinite(lowerShadow.getValue(index - 1))
                || !Num.isFinite(lowerShadow.getValue(index))) {
            return false;
        }

        Bar leadingBar = series.getBar(index - 3);
        if (!Num.isFinite(leadingBar.getOpenPrice()) || !Num.isFinite(leadingBar.getClosePrice())
                || !Num.isFinite(leadingBar.getHighPrice())) {
            return false;
        }

        return leadingBar.isBullish() && isBlackCrow(index - 2) && isBlackCrow(index - 1) && isBlackCrow(index);
    }

    @Override
    public int getCountOfUnstableBars() {
        return averagePeriod + 2;
    }

    /**
     * @param index 当前 K 线/K 线图索引
     * @return 如果当前 K 线为黑色，则为真；否则为假。
     */
    private boolean isBlackCrow(int index) {
        Bar prevBar = getBarSeries().getBar(index - 1);
        Bar currBar = getBarSeries().getBar(index);
        if (currBar.isBearish()) {
            if (prevBar.isBullish()) {
                // 第一个 Crow 案例
                return thresholds.isShortShadow(index, lowerShadow)
                        && currBar.getOpenPrice().isLessThan(prevBar.getHighPrice());
            } else {
                return thresholds.isShortShadow(index, lowerShadow) && isDeclining(index);
            }
        }
        return false;
    }

    /**
     * @param index 当前 K 线/K 线图索引
     * @return 如果当前 K 线处于下跌趋势，则值为 true；否则为 false。
     */
    private boolean isDeclining(int index) {
        Bar prevBar = getBarSeries().getBar(index - 1);
        Bar currBar = getBarSeries().getBar(index);
        final Num prevOpenPrice = prevBar.getOpenPrice();
        final Num prevClosePrice = prevBar.getClosePrice();
        final Num currOpenPrice = currBar.getOpenPrice();
        final Num currClosePrice = currBar.getClosePrice();

        // 在前一 K 线的体内打开
        return currOpenPrice.isLessThan(prevOpenPrice) && currOpenPrice.isGreaterThan(prevClosePrice)
        // 收盘价低于前一日收盘价
                && currClosePrice.isLessThan(prevClosePrice);
    }
}
