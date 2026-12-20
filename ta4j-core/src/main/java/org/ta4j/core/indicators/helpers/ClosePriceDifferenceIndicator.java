/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.BarSeries;

/**
 * 计算当前价格与之前收盘价之间的差值。
 *
 * <pre>
 * ClosePriceDifference = currentBarClosePrice - previousBarClosePrice
 * </pre>
 *
 * @deprecated 请使用 {@link DifferenceIndicator}，而不是
 *             {@link ClosePriceIndicator}。这个类将在未来的版本中移除。
 */
@Deprecated
public class ClosePriceDifferenceIndicator extends DifferenceIndicator {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     * @deprecated 使用
     *             {@code new DifferenceIndicator(new ClosePriceIndicator(series))}
     *             代替。
     */
    @Deprecated
    public ClosePriceDifferenceIndicator(BarSeries series) {
        super(new ClosePriceIndicator(series));
    }
}
