/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 根据一个关系规则对一个候选者进行评估后得到的结构化结果。
 *
 * @param ruleId       稳定的规则标识符
 * @param state        明确的证据状态
 * @param score        {@code [0, 1]} 中的可选标准化证据得分； 用于结构性的通过/失败状态，以及
 *                     {@code UNAVAILABLE}/{@code PENDING}；在 {@link #EPSILON}
 *                     范围内的值会被限制在其范围内
 * @param observations 原始测量值，决策源自这些数据
 * @param explanation  可确定性的、人类可读的 rationale
 */
record RuleEvidence(String ruleId, EvidenceState state, Optional<Double> score, List<String> observations,
        String explanation) {

    private static final double EPSILON = 1e-9;

    RuleEvidence {
        Objects.requireNonNull(ruleId, "ruleId");
        Objects.requireNonNull(state, "state");
        score = score == null ? Optional.empty() : score;
        if (state != EvidenceState.PASS && score.isPresent()) {
            throw new IllegalArgumentException("score is only valid for PASS evidence");
        }
        score = score.map(value -> {
            if (!Double.isFinite(value) || value < -EPSILON || value > 1 + EPSILON) {
                throw new IllegalArgumentException("score must be within [0, 1]: " + value);
            }
            // 与 Epsilon 相邻的算术噪声在开仓时是允许的，但绝不会存储超出范围的数值：下游报告指标会拒绝任何超出严格[0, 1]区间范围的得分。
            return Math.min(1.0d, Math.max(0.0d, value));
        });
        observations = observations == null ? List.of() : List.copyOf(observations);
        Objects.requireNonNull(explanation, "explanation");
    }

    static RuleEvidence pass(final String ruleId, final List<String> observations, final String explanation) {
        return new RuleEvidence(ruleId, EvidenceState.PASS, Optional.empty(), observations, explanation);
    }

    static RuleEvidence fail(final String ruleId, final List<String> observations, final String explanation) {
        return new RuleEvidence(ruleId, EvidenceState.FAIL, Optional.empty(), observations, explanation);
    }

    static RuleEvidence pending(final String ruleId, final List<String> observations, final String explanation) {
        return new RuleEvidence(ruleId, EvidenceState.PENDING, Optional.empty(), observations, explanation);
    }

    static RuleEvidence unavailable(final String ruleId, final String explanation) {
        return new RuleEvidence(ruleId, EvidenceState.UNAVAILABLE, Optional.empty(), List.of(), explanation);
    }

    static RuleEvidence notApplicable(final String ruleId, final String explanation) {
        return new RuleEvidence(ruleId, EvidenceState.NOT_APPLICABLE, Optional.empty(), List.of(), explanation);
    }

    static RuleEvidence scored(final String ruleId, final double score, final List<String> observations,
            final String explanation) {
        return new RuleEvidence(ruleId, EvidenceState.PASS, Optional.of(score), observations, explanation);
    }
}
