/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import java.util.List;

import org.ta4j.core.BarSeries;

/**
 * 为决策索引生成排名预测。
 *
 * @param <C> 提供者上下文类型
 * @param <P> 预测结果载荷类型
 * @since 0.22.4
 */
@FunctionalInterface
public interface PredictionProvider<C, P> {

    /**
     * 为提供的决策索引生成排名排序的预测结果
     *
     * @param fullSeries    完整输入序列
     * @param decisionIndex 用于评估的决策索引
     * @param context       提供程序上下文
     * @return 排名预测（最佳排名排在第一位）
     * @since 0.22.4
     */
    List<RankedPrediction<P>> predict(BarSeries fullSeries, int decisionIndex, C context);
}
