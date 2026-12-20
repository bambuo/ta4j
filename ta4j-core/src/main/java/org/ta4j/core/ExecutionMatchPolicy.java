/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

/**
 * 将平仓交易与未平仓批次配对的匹配策略。
 *
 * @since 0.22.2
 */
public enum ExecutionMatchPolicy {

    /**
     * 先进先出（FIFO），优先平掉最早开仓的批次。
     *
     * @since 0.22.2
     */
    FIFO,

    /**
     * 后进先出（LIFO），优先平掉最近开仓的批次。
     *
     * @since 0.22.2
     */
    LIFO,

    /**
     * 平均成本匹配；进入订单被合并为单个订单，而平仓订单则采用加权平均成本基准。
     *
     * @since 0.22.2
     */
    AVG_COST,

    /**
     * 使用 correlationId 或 orderId 指定特定交易单的平仓操作；平仓金额不得超过所匹配的交易单金额。
     *
     * @since 0.22.2
     */
    SPECIFIC_ID
}
