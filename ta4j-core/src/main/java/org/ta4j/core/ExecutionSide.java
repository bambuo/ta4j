/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

/**
 * 实时成交的执行侧
 *
 * @since 0.22.2
 */
public enum ExecutionSide {

    /**
     * 买方执行
     *
     * @since 0.22.2
     */
    BUY,

    /**
     * 卖方执行
     *
     * @since 0.22.2
     */
    SELL;

    /**
     * @return 对应的 {@link Trade.TradeType}
     * @since 0.22.2
     */
    public Trade.TradeType toTradeType() {
        return this == BUY ? Trade.TradeType.BUY : Trade.TradeType.SELL;
    }
}
