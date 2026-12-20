/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott.walkforward;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.elliott.ElliottWaveAnalysisResult;
import org.ta4j.core.num.Num;
import org.ta4j.core.walkforward.PredictionProvider;
import org.ta4j.core.walkforward.RankedPrediction;
import org.ta4j.core.walkforward.WalkForwardMetric;

/**
 * 适用于通用滚动前推引擎的 Elliott 特定预测提供程序。
 *
 * <p>
 * 这个适配器在预选的系列上运行
 * {@link org.ta4j.core.indicators.elliott.ElliottWaveAnalysisRunner}，并将排名靠前的基础场景映射到
 * {@link RankedPrediction} 行中。
 *
 * @since 0.22.4
 */
public final class ElliottWavePredictionProvider
        implements PredictionProvider<ElliottWaveWalkForwardContext, ElliottWaveAnalysisResult.BaseScenarioAssessment> {

    @Override
    public List<RankedPrediction<ElliottWaveAnalysisResult.BaseScenarioAssessment>> predict(BarSeries fullSeries,
            int decisionIndex, ElliottWaveWalkForwardContext context) {
        Objects.requireNonNull(fullSeries, "fullSeries");
        Objects.requireNonNull(context, "context");

        BarSeries selected = context.selectSeries(fullSeries, decisionIndex);
        if (selected == null || selected.isEmpty()) {
            return List.of();
        }

        ElliottWaveAnalysisResult result = context.runner().analyze(selected);
        List<ElliottWaveAnalysisResult.BaseScenarioAssessment> scenarios = result.rankedBaseScenarios();
        if (scenarios.isEmpty()) {
            return List.of();
        }

        int max = Math.min(context.maxPredictions(), scenarios.size());
        List<RankedPrediction<ElliottWaveAnalysisResult.BaseScenarioAssessment>> predictions = new ArrayList<>(max);
        for (int i = 0; i < max; i++) {
            ElliottWaveAnalysisResult.BaseScenarioAssessment assessment = scenarios.get(i);
            String id = assessment.scenario().id();
            Num probability = WalkForwardMetric.normalizeAndClamp01(assessment.compositeScore(), selected.numFactory());
            Num confidence = WalkForwardMetric.normalizeAndClamp01(assessment.confidenceScore(), selected.numFactory());
            predictions.add(new RankedPrediction<>(id, i + 1, probability, confidence, assessment));
        }
        return List.copyOf(predictions);
    }
}
