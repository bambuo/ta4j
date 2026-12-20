/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 金额指标。
 *
 * <p>
 * 返回一根 K 线的数量。
 */
public class AmountIndicator extends CachedIndicator<Num> {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public AmountIndicator(BarSeries series) {
        super(series);
    }

    @Override
    protected Num calculate(int index) {
        return getBarSeries().getBar(index).getAmount();
    }

    /** @return {@code 0} */
    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }
}