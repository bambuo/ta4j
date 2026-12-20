/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 确定性事件流相互信息评估。
 *
 * <p>
 * {@link org.ta4j.core.analysis.event.EventMutualInformationEvaluator}
 * 量化了连续预测因子在明确未来的 K 线窗口中减少事件不确定性的程度，报告了原始和归一化的互信息，以及出现概率和分箱诊断信息。
 * {@link org.ta4j.core.analysis.event.EventMutualInformationConfig}
 * 控制分箱、历史策略以及前进目标窗口；历史策略是共享的
 * {@link org.ta4j.core.analysis.AnalysisContext.MissingHistoryPolicy}。
 *
 * <p>
 * 该工具包适用于离线研究，例如根据因果性波段确认事件来评分，以判断零交叉事件是否存在；它不是用于交易记录的性能分析指标。事件流同步和F1 评分在
 * {@link org.ta4j.core.indicators.statistics.event.EventSynchronizationIndicator}
 * 中有所体现。
 *
 * @see org.ta4j.core.analysis.event.EventMutualInformationEvaluator
 * @since 0.24.2
 */
package org.ta4j.core.analysis.event;
