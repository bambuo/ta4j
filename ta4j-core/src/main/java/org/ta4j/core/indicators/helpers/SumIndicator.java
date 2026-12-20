/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 计算所有指标值的总和。
 *
 * <pre>
 * Sum = summand0 + summand1 + ... + summandN
 * </pre>
 */
public class SumIndicator extends CachedIndicator<Num> {

    private final Indicator<Num>[] summands;

    /**
     * 构造方法。
     *
     * @param summands 需要求和的指标
     */
    @SafeVarargs
    public SumIndicator(Indicator<Num>... summands) {
        super(summands);
        this.summands = summands;
    }

    @Override
    protected Num calculate(int index) {
        Num sum = getBarSeries().numFactory().zero();
        for (Indicator<Num> summand : summands) {
            sum = sum.plus(summand.getValue(index));
        }
        return sum;
    }

    @Override
    public int getCountOfUnstableBars() {
        int unstableBars = 0;
        for (Indicator<Num> summand : summands) {
            unstableBars = Math.max(unstableBars, summand.getCountOfUnstableBars());
        }
        return unstableBars;
    }
}
