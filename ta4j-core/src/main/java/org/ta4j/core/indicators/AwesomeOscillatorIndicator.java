/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.MedianPriceIndicator;
import org.ta4j.core.num.Num;

/**
 * Awesome Oscillator（AO）指标。
 *
 * @see <a href=
 *      "https://www.tradingview.com/wiki/Awesome_Oscillator_(AO)">TradingView:
 *      - Awesome Oscillator</a>
 */
public class AwesomeOscillatorIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int barCountSma1;
    private final int barCountSma2;
    private final transient SMAIndicator sma5;
    private final transient SMAIndicator sma34;

    /**
     * 构造方法。
     *
     * @param indicator    （通常 {@link MedianPriceIndicator}）
     * @param barCountSma1 (通常为 5)
     * @param barCountSma2 （通常为 34 行）
     */
    public AwesomeOscillatorIndicator(Indicator<Num> indicator, int barCountSma1, int barCountSma2) {
        super(indicator);
        this.indicator = indicator;
        this.barCountSma1 = barCountSma1;
        this.barCountSma2 = barCountSma2;
        this.sma5 = new SMAIndicator(indicator, barCountSma1);
        this.sma34 = new SMAIndicator(indicator, barCountSma2);
    }

    /**
     * 使用以下默认参数构造指标：
     *
     * <ul>
     * <li>{@code barCountSma1} = 5
     * <li>{@code barCountSma2} = 34
     * </ul>
     *
     * @param indicator （通常 {@link MedianPriceIndicator}）
     */
    public AwesomeOscillatorIndicator(Indicator<Num> indicator) {
        this(indicator, 5, 34);
    }

    /**
     * 使用以下默认参数构造指标：
     *
     * <ul>
     * <li>{@code indicator} = {@link MedianPriceIndicator}
     * <li>{@code barCountSma1} = 5
     * <li>{@code barCountSma2} = 34
     * </ul>
     *
     * @param series K 线序列
     */
    public AwesomeOscillatorIndicator(BarSeries series) {
        this(new MedianPriceIndicator(series), 5, 34);
    }

    @Override
    protected Num calculate(int index) {
        return sma5.getValue(index).minus(sma34.getValue(index));
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(sma5.getCountOfUnstableBars(), sma34.getCountOfUnstableBars());
    }
}
