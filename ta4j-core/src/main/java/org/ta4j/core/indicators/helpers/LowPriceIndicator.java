/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.num.Num;

/**
 * 最低价指标。
 *
 * <p>
 * 返回某根 K 线的低价格。
 */
public class LowPriceIndicator extends AbstractIndicator<Num> {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public LowPriceIndicator(BarSeries series) {
        super(series);
    }

    @Override
    public Num getValue(int index) {
        return getBarSeries().getBar(index).getLowPrice();
    }

    /** @return {@code 0} */
    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }
}
