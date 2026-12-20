/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.num.Num;

/**
 * 看涨孕线（Harami）形态指标。
 * <p>
 * 在索引 {@code i} 处检查以 {@code i} 结尾的两根 K 线。满足以下条件时识别出该形态。
 *
 * <pre>
 * prev.isBearish() &amp;&amp; isLongBody(i - 1) &amp;&amp; curr.isBullish() &amp;&amp; isShortBody(i) &amp;&amp; bodyTop(i) &lt;= bodyTop(i - 1)
 *         &amp;&amp; bodyBottom(i) &gt;= bodyBottom(i - 1)
 * </pre>
 *
 * 实体上沿为 {@code bodyTop = max(open, close)}，下沿为
 * {@code bodyBottom = min(open, close)}。 {@code isLongBody} 要求实体长度严格大于此前
 * {@code averagePeriod} 根 K 线的平均实体长度（系数 1.0）。 {@code isShortBody}
 * 要求实体长度严格小于此前平均实体长度的一半（系数 0.5）。当前实体须包含在前一实体内，允许端点重合。
 * <p>
 * {@code averagePeriod} 默认为
 * {@value CandleThresholdSupport#DEFAULT_AVERAGE_PERIOD} 根 K 线。
 * <p>
 * 第一根 K 线决定孕线形态的方向。看涨孕线要求第一根为阴线，第二根为阳线。
 * <p>
 * 此指标只识别两根 K 线构成的形态。若要按传统用法将该形态解读为下跌趋势后的看涨反转信号，调用方还需判断此前的趋势。
 *
 * @see <a href="http://www.investopedia.com/terms/b/bullishharami.asp">
 *      http://www.investopedia.com/terms/b/bullishharami.asp</a>
 */
public class BullishHaramiIndicator extends CandlePatternIndicator {

    private final int averagePeriod;

    /**
     * 使用默认周期为 5 天的自适应基线。
     *
     * @param series K 线序列
     */
    public BullishHaramiIndicator(BarSeries series) {
        this(series, CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD);
    }

    /**
     * 构造方法。
     *
     * @param series        K 线序列
     * @param averagePeriod 前一根 K 线的数量被平均到长空/空仓的基线中（至少 1 个）
     * @since 0.24.2
     */
    public BullishHaramiIndicator(BarSeries series, int averagePeriod) {
        super(series, CandleThresholdSupport.forSeries(series, averagePeriod));
        this.averagePeriod = averagePeriod;
    }

    @Override
    int latestBaselineIndex(final int index) {
        return index - 1;
    }

    @Override
    protected Boolean calculate(int index) {
        if (index - 1 < getBarSeries().getBeginIndex()) {
            // Harami 是一种双烛线形态
            return false;
        }
        Bar prevBar = getBarSeries().getBar(index - 1);
        Bar currBar = getBarSeries().getBar(index);
        if (prevBar.isBearish() && thresholds.isLongBody(index - 1) && currBar.isBullish()
                && thresholds.isShortBody(index)) {
            Num prevBodyTop = prevBar.getOpenPrice().max(prevBar.getClosePrice());
            Num prevBodyBottom = prevBar.getOpenPrice().min(prevBar.getClosePrice());
            Num currBodyTop = currBar.getOpenPrice().max(currBar.getClosePrice());
            Num currBodyBottom = currBar.getOpenPrice().min(currBar.getClosePrice());
            // 在包含性子句中，带符号的零被规范化：DoubleNum 订单在 -0.0 以下，即小于
            // +0.0，因此两个数值为零的端点仍然被视为相等（包含性意味着两者相等）。
            boolean topContained = currBodyTop.isLessThanOrEqual(prevBodyTop)
                    || (currBodyTop.isZero() && prevBodyTop.isZero());
            boolean bottomContained = currBodyBottom.isGreaterThanOrEqual(prevBodyBottom)
                    || (currBodyBottom.isZero() && prevBodyBottom.isZero());
            return topContained && bottomContained;
        }
        return false;
    }

    @Override
    public int getCountOfUnstableBars() {
        return averagePeriod + 1;
    }
}
