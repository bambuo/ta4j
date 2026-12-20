/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 周期分析指标。
 *
 * <p>
 * 过滤出价格序列中的周期性部分，遵循 John F.的方法。 Ehlers 发表的方法：{@link SuperSmootherIndicator}
 * 去除短期噪声，而 {@link RoofingFilterIndicator} 还去除了趋势， sehingga 只有选定周期范围内的周期才被保留。
 * </p>
 *
 * @since 0.30.2
 */
package org.ta4j.core.indicators.cycles;
