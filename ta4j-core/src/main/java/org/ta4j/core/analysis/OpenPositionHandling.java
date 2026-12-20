/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

/**
 * 控制分析计算中如何处理未平仓头寸。
 *
 * @since 0.22.2
 */
public enum OpenPositionHandling {

    /**
     * 包括未平仓头寸，并在最终指数时将其标记为市场状态。
     *
     * @since 0.22.2
     */
    MARK_TO_MARKET,

    /**
     * 忽略未平仓头寸。
     *
     * @since 0.22.2
     */
    IGNORE
}
