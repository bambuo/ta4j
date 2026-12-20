/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 该指标在不稳定的 K 线中返回 {@link NaN#NaN
 * NaN}。在预热期会评估源数据，因此递归源可以在有界序列中保留其种子值；只有该指标的输出会被屏蔽。
 */
public class UnstableIndicator extends CachedIndicator<Num> {

    private final int unstableBars;
    private final Indicator<Num> indicator;

    /**
     * 构造方法。
     *
     * @param indicator    指标
     * @param unstableBars barSeries 系列的第一根 K 线是否不稳定的数量
     */
    public UnstableIndicator(Indicator<Num> indicator, int unstableBars) {
        super(indicator);
        this.indicator = indicator;
        this.unstableBars = unstableBars;
    }

    @Override
    protected Num calculate(int index) {
        Num value = indicator.getValue(index);
        if (index < unstableBars) {
            return NaN.NaN;
        }
        return value;
    }

    /** @return {@link #unstableBars} */
    @Override
    public int getCountOfUnstableBars() {
        return Math.max(unstableBars, indicator.getCountOfUnstableBars());
    }
}
