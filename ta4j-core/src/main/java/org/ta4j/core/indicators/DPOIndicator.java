/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.PreviousValueIndicator;
import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.num.Num;

/**
 * 去趋势价格振荡器（DPO）指标。
 *
 * <p>
 * 去趋势价格振荡器（DPO）是一种旨在去除价格趋势并简化周期识别的指标。DPO
 * 并不适用于最后的数据，因为它基于位移移动平均线。然而，与最新数据的对齐并不成问题，因为 DPO 并非动量振荡器。相反，DPO
 * 用于识别周期的高点/低点和估计周期长度。
 *
 * <p>
 * 简而言之，DPO(20)等于 11 天前的价格减去 20 天的简单移动平均线。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:detrended_price_osci">
 *      http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:detrended_price_osci</a>
 */
public class DPOIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> price;
    private final int barCount;
    private final transient BinaryOperationIndicator indicatorMinusPreviousSMAIndicator;
    private final String name;

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 计算周期
     */
    public DPOIndicator(BarSeries series, int barCount) {
        this(new ClosePriceIndicator(series), barCount);
    }

    /**
     * 构造方法。
     *
     * @param price    价格
     * @param barCount 计算周期
     */
    public DPOIndicator(Indicator<Num> price, int barCount) {
        super(price);
        this.price = price;
        this.barCount = barCount;
        this.indicatorMinusPreviousSMAIndicator = createIndicatorMinusPreviousSMAIndicator(price, barCount);
        this.name = String.format("%s barCount: %s", getClass().getSimpleName(), barCount);
    }

    private static BinaryOperationIndicator createIndicatorMinusPreviousSMAIndicator(Indicator<Num> price,
            int barCount) {
        final int timeFrame = barCount / 2 + 1;
        final SMAIndicator simpleMovingAverage = new SMAIndicator(price, barCount);
        final PreviousValueIndicator previousSimpleMovingAverage = new PreviousValueIndicator(simpleMovingAverage,
                timeFrame);
        return BinaryOperationIndicator.difference(price, previousSimpleMovingAverage);
    }

    @Override
    protected Num calculate(int index) {
        return indicatorMinusPreviousSMAIndicator.getValue(index);
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicatorMinusPreviousSMAIndicator.getCountOfUnstableBars();
    }

    @Override
    public String toString() {
        return name;
    }
}
