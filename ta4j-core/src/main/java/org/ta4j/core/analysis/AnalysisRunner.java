/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import org.ta4j.core.BarSeries;

/**
 * 对序列和调用者提供的上下文执行一次性分析；
 *
 * @param <C> 分析上下文类型（例如程度、配置或请求对象）
 * @param <R> 分析结果类型
 * @since 0.22.4
 */
@FunctionalInterface
public interface AnalysisRunner<C, R> {

    /**
     * 对提供的序列和上下文进行分析。
     *
     * @param series  需要分析的系列
     * @param context 调用方提供的分析上下文
     * @return 分析结果
     * @since 0.22.4
     */
    R analyze(BarSeries series, C context);
}
