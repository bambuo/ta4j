/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 分析指标
 *
 * <p>
 * 该数据包包含不同的分析指标，可用于计算 {@link org.ta4j.core.Strategy trading strategy}的性能，并比较两个
 * {@link org.ta4j.core.Strategy trading strategies} 之间的差异。
 * <p>
 * <b>收益表示系统：</b>
 * <p>
 * 基于收益率和比率的生产分析指标使用统一的表示系统来格式化收益率和比率：
 * <ul>
 * <li><b>{@link ReturnRepresentation}</b>：定义返回格式类型（乘法、十进制、百分比、对数），并提供格式之间的转换方法。
 * <li><b>{@link ReturnRepresentationPolicy}</b>：管理在所有分析指标中使用全局默认收益率表示方式。可以通过系统属性
 * {@code -Dta4j.returns.representation=DECIMAL} 进行配置，或者通过编程方式实现。
 * <li><b>{@link org.ta4j.core.analysis.Returns}</b>：根据持仓/交易记录计算收益率，并根据指定的格式进行格式化。
 * </ul>
 * <p>
 * <b>基于收益率的分析指标：</b>（例如，{@link org.ta4j.core.criteria.pnl.NetReturnCriterion}）默认设置为<em>乘法型；</em>收益率（中性值
 * {@code 1.0}）。该默认设置可以通过 {@link ReturnRepresentationPolicy}
 * 全局更改，或者通过向分析指标构造方法传递 {@link ReturnRepresentation} 来按分析指标单独更改。
 * <p>
 * <b>主动收益率分析指标：</b>（例如，{@link ActiveReturnCriterion} 和
 * {@link ActiveReturnVersusEnterAndHoldCriterion}）将两个 {@link ReturnCriterion
 * return criteria}转换为基于 0 的费率，从主要费率中减去基准费率，并默认使用<em>十进制</em>表示方式。在
 * DECIMAL/PERCENTAGE 输出中，Parity 为 {@code 0.0}；在 MULTIPLICATIVE 输出中，Parity 为
 * {@code 1.0}。
 * <p>
 * <b>产生比率的分析指标</b>（例如，{@link VersusEnterAndHoldCriterion}、{@link org.ta4j.core.criteria.drawdown.ReturnOverMaxDrawdownCriterion}、{@link PositionsRatioCriterion}）默认为<em>十进制表示法</em>（比率通常用十进制表示，例如
 * 0.5 表示 50%）。 这些分析指标将比率输出转换为配置好的表示格式。 例如，0.5 的比例（即好 50%）可以表示为：
 * <ul>
 * <li>十进制：0.5（优于 50%）
 * <li>百分比：50.0（优于 50%的情况）
 * <li>乘法系数：1.5（1 + 0.5 = 1.5，意味着性能提升 50%）
 * </ul>
 * 请查看每个产生比率的分析指标的 javadoc，以获取具体的示例和使用指南。
 * <p>
 * <b>风险调整比率</b>包括
 * {@link SharpeRatioCriterion}、{@link SortinoRatioCriterion}、{@link CalmarRatioCriterion}
 * 和 {@link OmegaRatioCriterion}，这些比率结合了收益率观察结果、波动率、回撤幅度、亏损或阈值不对称性等要素。
 */
package org.ta4j.core.criteria;
