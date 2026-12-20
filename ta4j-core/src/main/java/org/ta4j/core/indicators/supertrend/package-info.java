/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 超级趋势（SuperTrend）指标及其组成部分。
 *
 * <p>
 * SuperTrend 是由 Olivier Seban 开发的一种流行的趋势跟随指标。 它使用
 * ATR（平均真实波幅）来创建动态支撑和阻力带，这些支撑和阻力带能够适应市场的波动率。
 *
 * <p>
 * 该包包含：
 * <ul>
 * <li>{@link org.ta4j.core.indicators.supertrend.SuperTrendIndicator} - 提供当前
 * SuperTrend 数值和趋势方向的主要指标</li>
 * <li>{@link org.ta4j.core.indicators.supertrend.SuperTrendUpperBandIndicator}
 * - 动态阻力带（用于下降趋势）</li>
 * <li>{@link org.ta4j.core.indicators.supertrend.SuperTrendLowerBandIndicator}
 * - 动态支撑带（用于上升趋势）</li>
 * </ul>
 *
 * @see <a href="https://www.investopedia.com/supertrend-indicator-7976167">
 *      Investopedia: 超级趋势（SuperTrend）指标</a>
 */
package org.ta4j.core.indicators.supertrend;
