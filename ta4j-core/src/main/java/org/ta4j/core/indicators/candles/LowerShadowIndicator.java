/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 下影线高度指标。
 *
 * <p>
 * 提供 K 线体最低价与 K 线低价格之间的（绝对）差值。即：最低价（开盘价）- 低价格。该值为 K 线的较低部分的长度，对于结构良好的 OHLCK
 * 线图来说，该值始终为非负。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:chart_analysis:introduction_to_candlesticks#formation">
 *      http://stockcharts.com/school/doku.php?id=chart_school:chart_analysis:introduction_to_candlesticks#formation</a>
 */
public class LowerShadowIndicator extends CachedIndicator<Num> {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public LowerShadowIndicator(BarSeries series) {
        super(series);
    }

    @Override
    protected Num calculate(int index) {
        Bar t = getBarSeries().getBar(index);
        final Num openPrice = t.getOpenPrice();
        final Num closePrice = t.getClosePrice();
        if (closePrice.isGreaterThan(openPrice)) {
            // 看涨
            return openPrice.minus(t.getLowPrice());
        } else {
            // 看跌
            return closePrice.minus(t.getLowPrice());
        }
    }

    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }
}
