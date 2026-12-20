/*
 * SPDX-License-Identifier: MIT
 */
/**
 * ZigZag 和波段分割指标
 *
 * <p>
 * 使用此工具包将价格走势压缩为结构性波段拐点，以便用于模式和趋势线分析。
 * {@link org.ta4j.core.indicators.zigzag.ZigZagStateIndicator} 允许在 OHLC 感知的
 * pivots 和动态反转阈值中采用不同的高低值来源，因此后续的波动变化不能改变确认边界。
 * </p>
 */
package org.ta4j.core.indicators.zigzag;
