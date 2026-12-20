/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.*;
import org.ta4j.core.num.Num;

/**
 * 随机振荡器K。
 */
public class StochasticOscillatorKIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final Indicator<Num> highPriceIndicator;
    private final Indicator<Num> lowPriceIndicator;
    private final int barCount;
    private final transient HighestValueIndicator highestHigh;
    private final transient LowestValueIndicator lowestLow;

    /**
     * 使用以下默认参数构造指标：
     *
     * <ul>
     * <li>{@code indicator} = {@link ClosePriceIndicator}
     * <li>{@code highPriceIndicator} = {@link HighPriceIndicator}
     * <li>{@code lowPriceIndicator} = {@link LowPriceIndicator}
     * </ul>
     *
     * @param barSeries K 线序列
     * @param barCount  计算周期
     */
    public StochasticOscillatorKIndicator(BarSeries barSeries, int barCount) {
        this(new ClosePriceIndicator(barSeries), barCount, new HighPriceIndicator(barSeries),
                new LowPriceIndicator(barSeries));
    }

    /**
     * 构造方法。
     *
     * @param indicator          输入指标 {@link Indicator}
     * @param barCount           计算周期
     * @param highPriceIndicator 输入指标 {@link Indicator}
     * @param lowPriceIndicator  输入指标 {@link Indicator}
     */
    public StochasticOscillatorKIndicator(Indicator<Num> indicator, int barCount, Indicator<Num> highPriceIndicator,
            Indicator<Num> lowPriceIndicator) {
        super(indicator, highPriceIndicator, lowPriceIndicator);
        this.indicator = indicator;
        this.barCount = barCount;
        this.highPriceIndicator = highPriceIndicator;
        this.lowPriceIndicator = lowPriceIndicator;
        this.highestHigh = new HighestValueIndicator(highPriceIndicator, barCount);
        this.lowestLow = new LowestValueIndicator(lowPriceIndicator, barCount);
    }

    @Override
    protected Num calculate(int index) {
        Num highestHighPrice = highestHigh.getValue(index);
        Num lowestLowPrice = lowestLow.getValue(index);

        return indicator.getValue(index)
                .minus(lowestLowPrice)
                .dividedBy(highestHighPrice.minus(lowestLowPrice))
                .multipliedBy(getBarSeries().numFactory().hundred());
    }

    @Override
    public int getCountOfUnstableBars() {
        int baseUnstable = Math.max(indicator.getCountOfUnstableBars(),
                Math.max(highPriceIndicator.getCountOfUnstableBars(), lowPriceIndicator.getCountOfUnstableBars()));
        return baseUnstable + barCount - 1;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }
}
