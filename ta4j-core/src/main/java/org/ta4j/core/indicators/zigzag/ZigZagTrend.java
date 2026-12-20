/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.zigzag;

/**
 * 表示 ZigZag 模式中的当前趋势方向。
 * <p>
 * ZigZag 指标通过过滤低于特定阈值的价格波动，来识别重要的价格反转信号。这个枚举值记录了 ZigZag 算法所追踪的趋势的当前方向。
 *
 * @see ZigZagStateIndicator
 * @since 0.20
 */
public enum ZigZagTrend {
    /**
     * 趋势正在上升。ZigZag 正在追踪上升的走势，并寻找一个波段高点，这个高点将在价格至少下跌到反转阈值时得到确认。
     */
    UP,

    /**
     * 趋势正在向下移动。ZigZag 正在追踪下跌趋势，并寻找一个支撑位，该支撑位将在价格至少回升到反转阈值时得到确认。
     */
    DOWN,

    /**
     * 趋势方向尚未确定。这种情况发生在 K 线序列的开始阶段，在第一个反转阈值尚未达到之前出现。
     */
    UNDEFINED
}
