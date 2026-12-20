/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.num.Num;

/**
 * 高价格指标。
 *
 * <p>
 * 返回 K 线的最高价
 */
public class HighPriceIndicator extends AbstractIndicator<Num> {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public HighPriceIndicator(BarSeries series) {
        super(series);
    }

    @Override
    public Num getValue(int index) {
        return getBarSeries().getBar(index).getHighPrice();
    }

    /** @return {@code 0} */
    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }
}
