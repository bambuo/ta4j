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
 * 得分通道依从性。
 *
 * <p>
 * 该因素用于评估波段 pivots 在预测的艾略特通道内的稳定性。在构建自定义置信度配置文件或需要强调遵循通道结构的时，可以使用该因素。
 *
 * @since 0.22.2
 */
public final class ChannelAdherenceFactor implements ConfidenceFactor {

    private final ElliottConfidenceScorer scorer;

    /**
     * @param scorer 置信度评分器
     * @since 0.22.2
     */
    public ChannelAdherenceFactor(final ElliottConfidenceScorer scorer) {
        this.scorer = Objects.requireNonNull(scorer, "scorer");
    }

    @Override
    public String name() {
        return "Channel adherence";
    }

    @Override
    public ConfidenceFactorCategory category() {
        return ConfidenceFactorCategory.CHANNEL;
    }

    @Override
    public ConfidenceFactorResult score(final ElliottConfidenceContext context) {
        Num score = scorer.scoreChannel(context.swings(), context.channel());
        Map<String, Number> diagnostics = new LinkedHashMap<>();
        diagnostics.put("withinChannelRatio", score.doubleValue());
        return ConfidenceFactorResult.of(name(), category(), score, diagnostics, "Channel adherence");
    }
}
