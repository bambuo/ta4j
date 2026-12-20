/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 周期结束的警示要素：便宜的、因果性的、每根 K 线指标，用于判断当前趋势周期是否即将结束。
 *
 * <p>
 * 每个指标只读取到评估索引之前的 K 线，不会读取更晚的 K 线，并且不自行检查该索引对应的 K 线是否已经关闭：一个正在形成的终端 K
 * 线会以当前状态被读取。 调用方应在 K 线 {@code i} 关闭后评估索引 {@code i}，并使用该值作为决策依据，以决定 K 线
 * {@code i + 1} 的情况。 K 线计数与时间周期无关：默认设置遵循每日 K 线的文献，而日内 K 线的调用者会对其进行缩放（例如，将每日计数乘以
 * 24，以适用于持续交易的 1 小时加密货币 K 线）。
 *
 * <ul>
 * <li>{@link org.ta4j.core.indicators.regime.MomentumDisagreementIndicator}:
 * 快速趋势与慢速趋势相对立（Goulding、Harvey 和 Mazzoleni）。</li>
 * <li>{@link org.ta4j.core.indicators.regime.VolatilityExpansionIndicator} 和
 * {@link org.ta4j.core.indicators.regime.VolatilityOfVolatilityIndicator}：
 * 短期波动从其较长的基线趋势中分离出来。</li>
 * <li>{@link org.ta4j.core.indicators.regime.EfficiencyDecayIndicator} 和
 * {@link org.ta4j.core.indicators.regime.TrendDecelerationIndicator}：趋势的效率和陡峭度下降。</li>
 * <li>{@link org.ta4j.core.indicators.forecast.ChangePointProbabilityIndicator}:
 * 贝叶斯在线变点概率。</li>
 * </ul>
 *
 * <p>
 * 将任何组件按照
 * {@link org.ta4j.core.indicators.statistics.ZScoreIndicator#ofRolling(org.ta4j.core.Indicator, int)}
 * 的标准进行归一化处理。
 *
 * @since 0.30.2
 */
package org.ta4j.core.indicators.regime;
