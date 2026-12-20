/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 真实（K 线图）实体高度指标。
 *
 * <p>
 * 提供一根 K 线中开盘价与收盘价之间的（相对）差值。即：收盘价 - 开盘价。对于下跌的 K 线，该值为负数；对于上涨的 K 线，该值为正数。
 *
 * <p>
 * 当只需要关注数值本身时，这个传统的量化指标很容易被滥用。建议使用 {@link CandleBodyIndicator} 来表示基于数值的 K
 * 线图分析，而使用 {@link Bar#isBullish()} 或 {@link Bar#isBearish()} 来表示方向。
 * 此指标被保留下来，以便向后兼容，同时也为需要 signed close-to-open 变化的用户提供服务。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:chart_analysis:introduction_to_candlesticks#formation">
 *      http://stockcharts.com/school/doku.php?id=chart_school:chart_analysis:introduction_to_candlesticks#formation</a>
 * @deprecated 使用 {@link CandleBodyIndicator} 表示体块的大小，或者
 *             {@link Bar#isBullish()}/{@link Bar#isBearish()} 表示方向。
 */
@Deprecated
public class RealBodyIndicator extends CachedIndicator<Num> {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public RealBodyIndicator(BarSeries series) {
        super(series);
    }

    @Override
    protected Num calculate(int index) {
        Bar t = getBarSeries().getBar(index);
        return t.getClosePrice().minus(t.getOpenPrice());
    }

    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }
}
