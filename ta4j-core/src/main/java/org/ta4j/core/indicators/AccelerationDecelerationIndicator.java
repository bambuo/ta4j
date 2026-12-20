/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.MedianPriceIndicator;
import org.ta4j.core.num.Num;

/**
 * 加速-减速指标。
 */
public class AccelerationDecelerationIndicator extends CachedIndicator<Num> {

    private final int barCountSma1;
    private final int barCountSma2;
    private final transient AwesomeOscillatorIndicator awesome;
    private final transient SMAIndicator sma;

    /**
     * 构造方法。
     *
     * @param series       K 线序列
     * @param barCountSma1 {@link #awesome} 的 K 线计数
     * @param barCountSma2 {@link #sma} 的 K 线计数
     */
    public AccelerationDecelerationIndicator(BarSeries series, int barCountSma1, int barCountSma2) {
        super(series);
        this.barCountSma1 = barCountSma1;
        this.barCountSma2 = barCountSma2;
        this.awesome = new AwesomeOscillatorIndicator(new MedianPriceIndicator(series), barCountSma1, barCountSma2);
        this.sma = new SMAIndicator(awesome, barCountSma1);
    }

    /**
     * Constructor，其中 {@code barCountSma1} = 5 且 {@code barCountSma2} = 34。
     *
     * @param series K 线序列
     */
    public AccelerationDecelerationIndicator(BarSeries series) {
        this(series, 5, 34);
    }

    @Override
    protected Num calculate(int index) {
        return awesome.getValue(index).minus(sma.getValue(index));
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(awesome.getCountOfUnstableBars(), sma.getCountOfUnstableBars());
    }
}
