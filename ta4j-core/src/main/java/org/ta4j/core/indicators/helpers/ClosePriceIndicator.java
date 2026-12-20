/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.num.Num;

/**
 * 收盘价指标。
 *
 * <p>
 * 返回指定 K 线的收盘价。
 */
public class ClosePriceIndicator extends AbstractIndicator<Num> {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public ClosePriceIndicator(BarSeries series) {
        super(series);
    }

    @Override
    public Num getValue(int index) {
        return getBarSeries().getBar(index).getClosePrice();
    }

    /** @return {@code 0} */
    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }
}
