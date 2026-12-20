/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import org.ta4j.core.AnalysisCriterion;

/**
 * 标记用于指示实际策略或持仓收益率的分析指标。
 *
 * <p>
 * 实施计划以 {@link ReturnRepresentation} 表示收益率。 仅适用于 {@link ReturnRepresentation}
 * 分析指标的格式比率、命中率、曝光百分比、风险度量或其他非返回数量的情况，不应实现此接口。
 *
 * <p>
 * {@link ActiveReturnCriterion} 使用这个标记，与
 * {@link AbstractAnalysisCriterion#getReturnRepresentation()}
 * 一起，来拒绝在建设阶段所提出的非返回比例。
 *
 * @since 0.22.7
 */
public interface ReturnCriterion extends AnalysisCriterion {
}
