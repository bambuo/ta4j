/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 上影高度指标。
 *
 * <p>
 * 提供 K 线体最高价与最高价之间的（绝对）差值。即：最高价 - 最高开盘价 - 最高收盘价。 该值表示上支线的长度，对于格式正确的 OHLCK
 * 线来说，该值始终为非负数。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:chart_analysis:introduction_to_candlesticks#formation">
 *      http://stockcharts.com/school/doku.php?id=chart_school:chart_analysis:introduction_to_candlesticks#formation</a>
 */
public class UpperShadowIndicator extends CachedIndicator<Num> {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public UpperShadowIndicator(BarSeries series) {
        super(series);
    }

    @Override
    protected Num calculate(int index) {
        Bar t = getBarSeries().getBar(index);
        final Num openPrice = t.getOpenPrice();
        final Num closePrice = t.getClosePrice();
        if (closePrice.isGreaterThan(openPrice)) {
            // 看涨
            return t.getHighPrice().minus(closePrice);
        } else {
            // 看跌
            return t.getHighPrice().minus(openPrice);
        }
    }

    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }
}
