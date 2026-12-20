/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott.confidence;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.ta4j.core.indicators.elliott.ElliottConfidenceScorer;
import org.ta4j.core.indicators.elliott.ElliottPhase;
import org.ta4j.core.indicators.elliott.ElliottSwing;
import org.ta4j.core.num.Num;

/**
 * 计算时间比例一致性。
 *
 * <p>
 * 该因素会检查波浪的持续时间是否符合预期的艾略特关系。在需要基于时间的结构检查来影响信心评分时，可以使用此功能。
 *
 * @since 0.22.2
 */
public final class TimeProportionFactor implements ConfidenceFactor {

    private final ElliottConfidenceScorer scorer;

    /**
     * 使用提供的评分器创建该因素。
     *
     * @param scorer 置信度评分器
     * @since 0.22.2
     */
    public TimeProportionFactor(final ElliottConfidenceScorer scorer) {
        this.scorer = Objects.requireNonNull(scorer, "scorer");
    }

    @Override
    public String name() {
        return "Time proportions";
    }

    @Override
    public ConfidenceFactorCategory category() {
        return ConfidenceFactorCategory.TIME;
    }

    @Override
    public ConfidenceFactorResult score(final ElliottConfidenceContext context) {
        List<ElliottSwing> swings = context.swings();
        ElliottPhase phase = context.phase();
        Num score = scorer.scoreTimeProportions(swings, phase);

        Map<String, Number> diagnostics = new LinkedHashMap<>();
        if (swings.size() >= 1) {
            diagnostics.put("wave1Bars", swings.get(0).length());
        }
        if (swings.size() >= 3) {
            diagnostics.put("wave3Bars", swings.get(2).length());
        }
        if (swings.size() >= 5) {
            diagnostics.put("wave5Bars", swings.get(4).length());
        }

        return ConfidenceFactorResult.of(name(), category(), score, diagnostics, "Time proportions");
    }
}
