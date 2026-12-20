/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import org.ta4j.core.BarSeries;

/**
 * 选择用于一次性分析的序列窗口或转换后的序列。
 *
 * @param <C> 选择器上下文类型（例如：度数、时间周期或偏移量）
 * @since 0.22.4
 */
@FunctionalInterface
public interface SeriesSelector<C> {

    /**
     * 选择用于分析的系列，以提供的上下文为准。
     *
     * @param series  根输入序列
     * @param context 调用者提供的选择器上下文
     * @return 选定的系列（可能是子系列或转换后的系列）
     * @since 0.22.4
     */
    BarSeries select(BarSeries series, C context);
}
