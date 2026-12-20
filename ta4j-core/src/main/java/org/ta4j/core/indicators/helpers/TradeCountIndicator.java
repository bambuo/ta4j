/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;

/**
 * 交易次数指标。
 *
 * <p>
 * 返回某一 K 线的交易数量。
 */
public class TradeCountIndicator extends CachedIndicator<Long> {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public TradeCountIndicator(BarSeries series) {
        super(series);
    }

    @Override
    protected Long calculate(int index) {
        return getBarSeries().getBar(index).getTrades();
    }

    /** @return {@code 0} */
    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }
}