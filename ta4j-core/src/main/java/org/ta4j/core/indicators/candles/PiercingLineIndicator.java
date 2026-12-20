/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.num.Num;

/**
 * 穿透线模式指标。
 *
 * <p>
 * 在索引 {@code i} 处检测到，此时以 {@code i} 结束的两次 K 线序列满足以下条件：
 *
 * <pre>
 * first.isBearish() &amp;&amp; isLongBody(i - 1) &amp;&amp; second.isBullish() &amp;&amp; open(i) &lt; low(i - 1) &amp;&amp; close(i) &lt; open(i - 1)
 *         &amp;&amp; close(i) &gt;= bodyBottom(i - 1) + penetration * body(i - 1)
 * </pre>
 *
 * 其中，{@code bodyBottom = min(open, close)}、{@code body = |close - open|} 和
 * {@code isLongBody} 的要求是实体必须大于 {@code averagePeriod}-K 线之前的实体平均值（因子 1.0）。
 * 低于先前低点的差距是严格的（{@code <}），而先前形态的对位则是包容的（{@code >=}）：恰好在对位阈值上结束的情况仍然符合。
 * 收盘价也必须严格低于第一根 K 线的开盘价（{@code <}）：如果收盘价高于该价格，则属于“吞没第一根 K 线”的情况，而不是“穿透线”。
 *
 * <p>
 * 默认的 {@code averagePeriod} 是
 * {@value CandleThresholdSupport#DEFAULT_AVERAGE_PERIOD}K 线，而默认的
 * {@code penetration} 则是 {@value #DEFAULT_PENETRATION}。
 *
 * <p>
 * 该指标不评估趋势或方向背景：它仅报告两根 K 线的形态。在下降趋势之后出现的传统看涨反转形态，属于此类指标所无法描述的背景。
 *
 * @see <a href="https://www.investopedia.com/terms/p/piercing-pattern.asp">
 *      https://www.investopedia.com/terms/p/piercing-pattern.asp</a>
 * @since 0.22.3
 */
public class PiercingLineIndicator extends CandlePatternIndicator {

    private static final double DEFAULT_PENETRATION = 0.5;

    private final int averagePeriod;
    private final double penetration;
    private final transient Num penetrationValue;
    private final transient Num oneMinusPenetrationValue;

    /**
     * 使用默认周期 5 和穿透度 0.5 的构造方法。
     *
     * @param series K 线序列
     */
    public PiercingLineIndicator(final BarSeries series) {
        super(CandleThresholdSupport.validateSeriesAndAveragePeriodAndPartialPenetration(series,
                CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD, DEFAULT_PENETRATION),
                CandleThresholdSupport.forSeries(series, CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD));
        this.averagePeriod = CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD;
        this.penetration = DEFAULT_PENETRATION;
        this.penetrationValue = getBarSeries().numFactory().numOf(penetration);
        this.oneMinusPenetrationValue = getBarSeries().numFactory().one().minus(penetrationValue);
    }

    @Override
    int latestBaselineIndex(final int index) {
        return index - 1;
    }

    /**
     * 构造方法。
     *
     * @param series        K 线序列
     * @param averagePeriod 前一根 K 线的数量平均计入长体基线中（至少 1 个）。
     * @param penetration   第二收盘点必须穿透的第一波体的部分，排除 0，且低于 1
     * @throws IllegalArgumentException 如果 {@code averagePeriod} 低于 1，或者
     *                                  {@code penetration} 不是有限的，不是正的，或者不高于 1
     * @since 0.24.2
     */
    public PiercingLineIndicator(final BarSeries series, final int averagePeriod, final double penetration) {
        super(CandleThresholdSupport.validateSeriesAndAveragePeriodAndPartialPenetration(series, averagePeriod,
                penetration), CandleThresholdSupport.forSeries(series, averagePeriod));
        this.averagePeriod = averagePeriod;
        this.penetration = penetration;
        this.penetrationValue = getBarSeries().numFactory().numOf(penetration);
        this.oneMinusPenetrationValue = getBarSeries().numFactory().one().minus(penetrationValue);
    }

    @Override
    protected Boolean calculate(int index) {
        if (index - 1 < getBarSeries().getBeginIndex()) {
            // 穿透线是一种双烛式形态
            return false;
        }
        Bar firstBar = getBarSeries().getBar(index - 1);
        Bar secondBar = getBarSeries().getBar(index);
        Num firstLow = firstBar.getLowPrice();
        Num secondOpen = secondBar.getOpenPrice();
        // 在严格条款中，零签名被规范化：DoubleNum 订单
        // -0.0 以下 +0.0
        // 以上，因此数值上为零的两个端点不应被视为严格的价格差距。首先会计算有限范围的警戒值，这样在进行比较之前，缺失的价格数据就会被跳过。
        if (firstBar.isBearish() && thresholds.isLongBody(index - 1) && secondBar.isBullish() && Num.isFinite(firstLow)
                && Num.isFinite(secondOpen) && !(secondOpen.isZero() && firstLow.isZero())
                && secondOpen.isLessThan(firstLow)) {
            Num firstBodyBottom = firstBar.getOpenPrice().min(firstBar.getClosePrice());
            Num firstBodyTop = firstBar.getOpenPrice().max(firstBar.getClosePrice());
            Num secondClose = secondBar.getClosePrice();
            Num requiredClose = CandleThresholdSupport.weightedPoint(firstBodyBottom, oneMinusPenetrationValue,
                    firstBodyTop, penetrationValue);
            // 包容性穿透边界像严格条件那样对带符号的零进行规范化：DoubleNum 订单在 +0.0 以下时，即
            // -0.0，因此在此处，两个数值为零的关闭订单必须相等。
            return !(secondClose.isZero() && firstBodyTop.isZero()) && secondClose.isLessThan(firstBodyTop)
                    && (secondClose.isZero() && requiredClose.isZero()
                            || secondClose.isGreaterThanOrEqual(requiredClose));
        }
        return false;
    }

    @Override
    public int getCountOfUnstableBars() {
        return averagePeriod + 1;
    }

}
