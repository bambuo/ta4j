/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import org.ta4j.core.BarSeries;

/**
 * 计算在固定时间范围内预测的已实现结果。
 *
 * @param <P> 预测结果载荷类型
 * @param <O> 实现的结果类型
 * @since 0.22.4
 */
@FunctionalInterface
public interface OutcomeLabeler<P, O> {

    /**
     * 为某个预测构建实现结果
     *
     * @param fullSeries    完整输入序列
     * @param decisionIndex 决策索引
     * @param horizonBars   以 K 线数量表示的预测期
     * @param prediction    排名预测用于评估。
     * @return 实现结果。
     * @since 0.22.4
     */
    O label(BarSeries fullSeries, int decisionIndex, int horizonBars, RankedPrediction<P> prediction);
}
