/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.donchian;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * * https://www.investopedia.com/terms/d/donchianchannels.asp
 */
public class DonchianChannelMiddleIndicator extends CachedIndicator<Num> {

    private final int barCount;
    private final transient DonchianChannelLowerIndicator lower;
    private final transient DonchianChannelUpperIndicator upper;

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 计算周期
     */
    public DonchianChannelMiddleIndicator(BarSeries series, int barCount) {
        super(series);
        this.barCount = barCount;
        this.lower = new DonchianChannelLowerIndicator(series, barCount);
        this.upper = new DonchianChannelUpperIndicator(series, barCount);
    }

    public DonchianChannelMiddleIndicator(BarSeries series, int barCount,
            DonchianChannelLowerIndicator donchianChannelLowerIndicator,
            DonchianChannelUpperIndicator donchianChannelUpperIndicator) {
        super(series);
        this.barCount = barCount;
        this.lower = donchianChannelLowerIndicator.copy();
        this.upper = donchianChannelUpperIndicator.copy();
    }

    @Override
    protected Num calculate(int index) {
        return (this.lower.getValue(index).plus(this.upper.getValue(index)))
                .dividedBy(getBarSeries().numFactory().two());
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(lower.getCountOfUnstableBars(), upper.getCountOfUnstableBars());
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "barCount: " + barCount;
    }

}
