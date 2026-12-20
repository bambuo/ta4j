/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 用于离散度、平滑处理、归一化、相关性和依赖性分析的统计指标。
 *
 * <p>
 * 当您需要具有波动率意识或分布意识的信号塑形、滚动关系分析或条件比较时，请使用此包。 常见的进入点包括
 * {@link org.ta4j.core.indicators.statistics.StandardDeviationIndicator}、{@link org.ta4j.core.indicators.statistics.HurstExponentIndicator}
 * 和
 * {@link org.ta4j.core.indicators.statistics.SimpleLinearRegressionIndicator}。
 * 相关性分析的入口包括
 * {@link org.ta4j.core.indicators.statistics.CorrelationCoefficientIndicator}、{@link org.ta4j.core.indicators.statistics.SpearmanRankCorrelationIndicator}、{@link org.ta4j.core.indicators.statistics.KendallTauIndicator}、{@link org.ta4j.core.indicators.statistics.LaggedCorrelationIndicator}、{@link org.ta4j.core.indicators.statistics.DistanceCorrelationIndicator}、{@link org.ta4j.core.indicators.statistics.MutualInformationIndicator}、{@link org.ta4j.core.indicators.statistics.RegimeSegmentedCorrelationIndicator}。
 * {@link org.ta4j.core.indicators.statistics.LeadLagCorrelationIndicator}
 * 将滞后区间扫描为完整的相关性分布图，而
 * {@link org.ta4j.core.indicators.statistics.DynamicTimeWarpingDistanceIndicator}
 * 则测量时间轴扭曲下的形状相似性。 稀疏的几乎同时发生的布尔事件流被标记为
 * {@link org.ta4j.core.indicators.statistics.event.EventSynchronizationIndicator}，这是一种用于确定性一对一事件匹配的滚动F1
 * 评分器；事件同步机制位于 {@link org.ta4j.core.indicators.statistics.event}
 * 子包中，而事件依赖性评估（包括预测器的互信息及其配置、结果和分箱策略）则位于 {@link org.ta4j.core.analysis.event}
 * 中。
 * </p>
 */
package org.ta4j.core.indicators.statistics;
