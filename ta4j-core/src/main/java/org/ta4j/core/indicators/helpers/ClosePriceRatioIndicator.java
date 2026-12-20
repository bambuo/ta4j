/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 计算当前收盘价与之前收盘价之间的比例。
 *
 * <pre>
 * ClosePriceRatio = currentBarClosePrice / previousBarClosePrice
 * </pre>
 */
public class ClosePriceRatioIndicator extends CachedIndicator<Num> {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public ClosePriceRatioIndicator(BarSeries series) {
        super(series);
    }

    /**
     * 计算当前收盘价与之前收盘价之间的比例。
     *
     * @param index 当前 K 线索引
     * @return 收盘价之间的比例
     */
    @Override
    protected Num calculate(int index) {
        // 获取上一个时间段的收盘价
        Num previousBarClosePrice = getBarSeries().getBar(Math.max(0, index - 1)).getClosePrice();

        // 获取当前 K 线的收盘价。
        Num currentBarClosePrice = getBarSeries().getBar(index).getClosePrice();

        // 计算收盘价之间的比例
        return currentBarClosePrice.dividedBy(previousBarClosePrice);
    }

    /** @return {@code 1} */
    @Override
    public int getCountOfUnstableBars() {
        return 1;
    }
}
