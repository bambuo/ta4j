/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 看涨吞没形态指标。
 * <p>
 * 在索引 {@code i} 处检查以 {@code i} 结尾的两根 K 线。满足以下条件时识别出该形态。
 *
 * <pre>
 * prev.isBearish() &amp;&amp; curr.isBullish() &amp;&amp; bodyTop(curr) &gt;= bodyTop(prev) &amp;&amp; bodyBottom(curr) &lt;= bodyBottom(prev)
 *         &amp;&amp; (bodyTop(curr) &gt; bodyTop(prev) || bodyBottom(curr) &lt; bodyBottom(prev))
 * </pre>
 *
 * 实体上沿为 {@code bodyTop = max(open, close)}，下沿为
 * {@code bodyBottom = min(open, close)}。 当前阳线的实体必须包含前一根阴线的实体。比较使用 {@code >=} 和
 * {@code <=}，允许一端重合，但至少一端必须超出前一实体，因此两个实体完全重合时不成立。
 * <p>
 * 此指标只识别两根 K 线构成的形态。若要按传统用法将该形态解读为下跌趋势后的看涨反转信号，调用方还需判断此前的趋势。
 *
 * @see <a href=
 *      "http://www.investopedia.com/terms/b/bullishengulfingpattern.asp">
 *      http://www.investopedia.com/terms/b/bullishengulfingpattern.asp</a>
 */
public class BullishEngulfingIndicator extends CachedIndicator<Boolean> {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public BullishEngulfingIndicator(BarSeries series) {
        super(series);
    }

    @Override
    protected Boolean calculate(int index) {
        if (index - 1 < getBarSeries().getBeginIndex()) {
            // 吞没形态由两根 K 线构成
            return false;
        }
        Bar prevBar = getBarSeries().getBar(index - 1);
        Bar currBar = getBarSeries().getBar(index);
        if (prevBar.isBearish() && currBar.isBullish() && Num.isFinite(prevBar.getOpenPrice())
                && Num.isFinite(prevBar.getClosePrice()) && Num.isFinite(currBar.getOpenPrice())
                && Num.isFinite(currBar.getClosePrice())) {
            Num prevBodyTop = prevBar.getOpenPrice().max(prevBar.getClosePrice());
            Num prevBodyBottom = prevBar.getOpenPrice().min(prevBar.getClosePrice());
            Num currBodyTop = currBar.getOpenPrice().max(currBar.getClosePrice());
            Num currBodyBottom = currBar.getOpenPrice().min(currBar.getClosePrice());
            // 在严格条款中，零签名被规范化：DoubleNum 订单
            // -0.0 以下 +0.0 以上，因此两个数值为零的端点不应被视为严格的差异（Javadoc 排除了相同主体的情况）。
            boolean topDiffers = !(currBodyTop.isZero() && prevBodyTop.isZero())
                    && currBodyTop.isGreaterThan(prevBodyTop);
            boolean bottomDiffers = !(currBodyBottom.isZero() && prevBodyBottom.isZero())
                    && currBodyBottom.isLessThan(prevBodyBottom);
            // 在包含性子句中也对带符号的零进行了规范化处理：DoubleNum 的值在-0.0 到+0.0
            // 之间，因此两个数值上为零的端点仍然被视为包含关系（Javadoc 允许共享端点）。
            boolean topContains = currBodyTop.isGreaterThanOrEqual(prevBodyTop)
                    || (currBodyTop.isZero() && prevBodyTop.isZero());
            boolean bottomContains = currBodyBottom.isLessThanOrEqual(prevBodyBottom)
                    || (currBodyBottom.isZero() && prevBodyBottom.isZero());
            return topContains && bottomContains && (topDiffers || bottomDiffers);

        }
        return false;
    }

    @Override
    public int getCountOfUnstableBars() {
        return 1;
    }
}
