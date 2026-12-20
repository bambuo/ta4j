/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.aroon;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * Aroon 振荡器
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:aroon_oscillator">
 *      http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:aroon_oscillator</a>
 */
public class AroonOscillatorIndicator extends CachedIndicator<Num> {

    private final int barCount;
    private final transient AroonUpIndicator aroonUpIndicator;
    private final transient AroonDownIndicator aroonDownIndicator;

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 用于这些指标的周期数量
     */
    public AroonOscillatorIndicator(BarSeries series, int barCount) {
        super(series);
        this.barCount = barCount;
        this.aroonUpIndicator = new AroonUpIndicator(series, barCount);
        this.aroonDownIndicator = new AroonDownIndicator(series, barCount);
    }

    @Override
    protected Num calculate(int index) {
        return aroonUpIndicator.getValue(index).minus(aroonDownIndicator.getValue(index));
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(aroonUpIndicator.getCountOfUnstableBars(), aroonDownIndicator.getCountOfUnstableBars());
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

    /** @return 该振荡器配置中 Aroon Up 指标的数值 */
    public AroonUpIndicator getAroonUpIndicator() {
        return new AroonUpIndicator(getBarSeries(), barCount);
    }

    /** @return 此振荡器配置下的 Aroon 下降指标 */
    public AroonDownIndicator getAroonDownIndicator() {
        return new AroonDownIndicator(getBarSeries(), barCount);
    }

}
