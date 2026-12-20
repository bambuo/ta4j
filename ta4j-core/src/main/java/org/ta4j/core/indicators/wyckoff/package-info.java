/*
 * SPDX-License-Identifier: MIT
 */
/**
 * Wyckoff 周期分析指标。
 *
 * <p>
 * Wyckoff 方法是一种技术分析方法，通过解读价格、成交量和结构来将市场阶段划分为积累和分配周期（通常标记为A 至E 阶段）。
 *
 * <p>
 * <b>进入点</b>:
 * <ul>
 * <li>{@link org.ta4j.core.indicators.wyckoff.WyckoffCycleFacade}:
 * 采用指标式呈现，针对策略组合提供每根 K 线的数据访问权限。</li>
 * <li>{@link org.ta4j.core.indicators.wyckoff.WyckoffCycleAnalysisRunner}:
 * 一次性分析，返回 {@link org.ta4j.core.indicators.wyckoff.WyckoffCycleAnalysisResult}
 * 快照，可以选择在多个程度/配置下进行。</li>
 * </ul>
 *
 * @see <a href=
 *      "https://www.investopedia.com/terms/w/wyckoff-method.asp">Investopedia:
 *      怀科夫方法</a>
 * @since 0.22.3
 */
package org.ta4j.core.indicators.wyckoff;
