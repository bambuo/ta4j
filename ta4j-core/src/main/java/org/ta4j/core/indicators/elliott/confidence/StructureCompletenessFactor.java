/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott.confidence;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.ta4j.core.indicators.elliott.ElliottConfidenceScorer;
import org.ta4j.core.indicators.elliott.ElliottPhase;
import org.ta4j.core.num.Num;

/**
 * 评分波结构完整性
 *
 * <p>
 * 该因素用于衡量在当前阶段有多少预期波动被确认。当您希望将未完全形成的或早期阶段的形态评分低于完全形成的结构时，可以使用该因素。
 *
 * @since 0.22.2
 */
public final class StructureCompletenessFactor implements ConfidenceFactor {

    private final ElliottConfidenceScorer scorer;

    /**
     * @param scorer 置信度评分器
     * @since 0.22.2
     */
    public StructureCompletenessFactor(final ElliottConfidenceScorer scorer) {
        this.scorer = Objects.requireNonNull(scorer, "scorer");
    }

    @Override
    public String name() {
        return "Structure completeness";
    }

    @Override
    public ConfidenceFactorCategory category() {
        return ConfidenceFactorCategory.COMPLETENESS;
    }

    @Override
    public ConfidenceFactorResult score(final ElliottConfidenceContext context) {
        Num score = scorer.scoreCompleteness(context.swings(), context.phase());
        Map<String, Number> diagnostics = new LinkedHashMap<>();
        diagnostics.put("actualWaves", context.swings().size());
        diagnostics.put("expectedWaves", expectedWaves(context.phase()));
        return ConfidenceFactorResult.of(name(), category(), score, diagnostics, "Structure completeness");
    }

    private int expectedWaves(final ElliottPhase phase) {
        if (phase.isImpulse()) {
            return 5;
        }
        if (phase.isCorrective()) {
            return 3;
        }
        return 0;
    }
}
