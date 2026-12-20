/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 损失指标
 *
 * <p>
 * 如果当前 K 线的指标值小于前一期 K 线的指标值，则返回当前 K 线与前一期 K 线指标值的差值（否则返回 {@code Num.zero()}）。
 */
public class LossIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;

    /**
     * 构造方法。
     *
     * @param indicator 输入指标 {@link Indicator}
     */
    public LossIndicator(Indicator<Num> indicator) {
        super(indicator);
        this.indicator = indicator;
    }

    @Override
    protected Num calculate(int index) {
        if (index == 0) {
            return getBarSeries().numFactory().zero();
        }
        Num actualValue = indicator.getValue(index);
        Num previousValue = indicator.getValue(index - 1);
        return actualValue.isLessThan(previousValue) ? previousValue.minus(actualValue)
                : getBarSeries().numFactory().zero();
    }

    /** @return {@code 1} */
    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + 1;
    }
}
