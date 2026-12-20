/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.wyckoff;

/**
 * 列举在 Wyckoff 分析中提到的结构和成交量事件。
 *
 * @since 0.22.3
 */
public enum WyckoffEvent {

    /** 初步支持。 */
    PRELIMINARY_SUPPORT,
    /** 初步供应。 */
    PRELIMINARY_SUPPLY,
    /** 销售高潮期 */
    SELLING_CLIMAX,
    /** 买入高潮期。 */
    BUYING_CLIMAX,
    /** 自动反弹 */
    AUTOMATIC_RALLY,
    /** 自动反应。 */
    AUTOMATIC_REACTION,
    /** 交易范围内的次级测试。 */
    SECONDARY_TEST,
    /** 力量标志（SOS）。 */
    SIGN_OF_STRENGTH,
    /** 上升幅度。 */
    UPTHRUST,
    /** 分配后的上升趋势（UTAD）。 */
    UPTHRUST_AFTER_DISTRIBUTION,
    /** 春季。 */
    SPRING,
    /** 最后的支撑点。 */
    LAST_POINT_OF_SUPPORT,
    /** 最后一个供应点 */
    LAST_POINT_OF_SUPPLY,
    /** 区间突破 */
    RANGE_BREAKOUT,
    /** 区间突破 */
    RANGE_BREAKDOWN
}
