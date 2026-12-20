/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.wyckoff;

/**
 * 列举规范的 Wyckoff 市场周期
 *
 * @since 0.22.3
 */
public enum WyckoffCycleType {

    /**
     * 表示在上涨前，资金会悄悄建立持仓的积累周期。
     */
    ACCUMULATION,

    /**
     * 表示在降价前，聪明资金会提前平仓的分配周期。
     */
    DISTRIBUTION,

    /**
     * 当缺乏足够的证据时，表示是一个未知或不确定的周期。
     */
    UNKNOWN
}
