/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.num.Num;

/**
 * 开盘价指标。
 *
 * <p>
 * 返回 K 线的开盘价
 */
public class OpenPriceIndicator extends AbstractIndicator<Num> {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public OpenPriceIndicator(BarSeries series) {
        super(series);
    }

    @Override
    public Num getValue(int index) {
        return getBarSeries().getBar(index).getOpenPrice();
    }

    /** @return {@code 0} */
    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }
}