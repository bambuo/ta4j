/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

/**
 * 指定权益曲线的计算方式。
 * <p>
 * {@link #MARK_TO_MARKET} 按每根 K 线对应的价格盯市，计入未实现盈亏。 {@link #REALIZED}
 * 仅在平仓时更新权益，持仓期间曲线保持不变。
 * </p>
 *
 * @since 0.22.2
 */
public enum EquityCurveMode {

    /**
     * 每根 K 线都会更新权益曲线，包括未实现盈亏。
     */
    MARK_TO_MARKET,

    /**
     * 仅在平仓时更新权益曲线，反映已实现的盈亏。
     */
    REALIZED
}