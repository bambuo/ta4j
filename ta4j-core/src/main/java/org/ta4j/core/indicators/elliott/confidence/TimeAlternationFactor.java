/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott.confidence;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.ta4j.core.indicators.elliott.ElliottConfidenceScorer;
import org.ta4j.core.num.Num;

/**
 * 比分波 2/4 交替进行，并附有时间诊断。
 *
 * <p>
 * 利用这一因素来强调修正波之间的交替特性。它借鉴了 {@link ElliottConfidenceScorer}
 * 中的交替诊断功能，并在诊断图中提供详细的时序说明。
 *
 * @since 0.22.2
 */
public final class TimeAlternationFactor implements ConfidenceFactor {

    private final ElliottConfidenceScorer scorer;

    /**
     * @param scorer 置信度评分器
     * @since 0.22.2
     */
    public TimeAlternationFactor(final ElliottConfidenceScorer scorer) {
        this.scorer = Objects.requireNonNull(scorer, "scorer");
    }

    @Override
    public String name() {
        return "Time alternation";
    }

    @Override
    public ConfidenceFactorCategory category() {
        return ConfidenceFactorCategory.ALTERNATION;
    }

    @Override
    public ConfidenceFactorResult score(final ElliottConfidenceContext context) {
        ElliottConfidenceScorer.AlternationDiagnostics diagnosticsData = scorer.alternationDiagnostics(context.swings(),
                context.phase());
        Num score = context.numFactory().numOf(diagnosticsData.score());
        Map<String, Number> diagnostics = new LinkedHashMap<>();
        diagnostics.put("barsWave2", diagnosticsData.barsWave2());
        diagnostics.put("barsWave4", diagnosticsData.barsWave4());
        diagnostics.put("durationRatio", diagnosticsData.durationRatio());
        diagnostics.put("depthDifference", diagnosticsData.depthDifference());
        diagnostics.put("timeDifference", diagnosticsData.timeDifference());
        return ConfidenceFactorResult.of(name(), category(), score, diagnostics, "Wave alternation");
    }
}
