/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.num.Num;

/**
 * 随机振荡器D。
 */
public class StochasticOscillatorDIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;

    /**
     * 构造方法，{@code indicator} = {@link SMAIndicator SMAIndicator(3)}。
     *
     * @param k StochasticOscillatorKIndicator 与 {@link SMAIndicator} 的关系
     */
    public StochasticOscillatorDIndicator(StochasticOscillatorKIndicator k) {
        this(new SMAIndicator(k, 3));
    }

    /**
     * 构造方法。
     *
     * @param indicator 输入指标 {@link Indicator}
     */
    public StochasticOscillatorDIndicator(Indicator<Num> indicator) {
        super(indicator);
        this.indicator = indicator;
    }

    @Override
    protected Num calculate(int index) {
        return indicator.getValue(index);
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars();
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " " + indicator;
    }
}
