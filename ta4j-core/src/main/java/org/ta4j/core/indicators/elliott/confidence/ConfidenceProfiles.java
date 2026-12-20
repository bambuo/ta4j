/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott.confidence;

import java.util.List;

import org.ta4j.core.indicators.elliott.ElliottConfidenceScorer;
import org.ta4j.core.indicators.elliott.ScenarioType;
import org.ta4j.core.num.NumFactory;

/**
 * 用于信心档案的辅助工具
 *
 * <p>
 * 使用这些辅助工具来构建默认或特定场景的配置文件，而无需手动配置每个因素及其权重。
 *
 * @since 0.22.2
 */
public final class ConfidenceProfiles {

    private ConfidenceProfiles() {
    }

    /**
     * 默认配置与现有的置信度权重相匹配。
     *
     * @param numFactory 数值工厂
     * @return 置信度配置文件
     * @since 0.22.2
     */
    public static ConfidenceProfile defaultProfile(final NumFactory numFactory) {
        return profileWithWeights(numFactory, ElliottConfidenceScorer.DEFAULT_FIBONACCI_WEIGHT,
                ElliottConfidenceScorer.DEFAULT_TIME_WEIGHT, ElliottConfidenceScorer.DEFAULT_ALTERNATION_WEIGHT,
                ElliottConfidenceScorer.DEFAULT_CHANNEL_WEIGHT, ElliottConfidenceScorer.DEFAULT_COMPLETENESS_WEIGHT);
    }

    /**
     * 默认模型在每个情景类型中使用相同的配置文件。
     *
     * @param numFactory 数值工厂
     * @return 置信度模型
     * @since 0.22.2
     */
    public static ScenarioTypeConfidenceModel defaultModel(final NumFactory numFactory) {
        ConfidenceProfile profile = defaultProfile(numFactory);
        return ScenarioTypeConfidenceModel.builder(numFactory).defaultProfile(profile).build();
    }

    /**
     * 具有模式感知能力的模型，对不同的纠正模式分别赋予不同的权重。
     *
     * @param numFactory 数值工厂
     * @return 置信度模型
     * @since 0.22.2
     */
    public static ScenarioTypeConfidenceModel patternAwareModel(final NumFactory numFactory) {
        ConfidenceProfile impulseProfile = defaultProfile(numFactory);
        ConfidenceProfile correctiveProfile = profileWithWeights(numFactory, 0.30, 0.25, 0.10, 0.20, 0.15);
        return ScenarioTypeConfidenceModel.builder(numFactory)
                .defaultProfile(impulseProfile)
                .overrideProfile(ScenarioType.CORRECTIVE_ZIGZAG, correctiveProfile)
                .overrideProfile(ScenarioType.CORRECTIVE_FLAT, correctiveProfile)
                .overrideProfile(ScenarioType.CORRECTIVE_TRIANGLE, correctiveProfile)
                .overrideProfile(ScenarioType.CORRECTIVE_COMPLEX, correctiveProfile)
                .build();
    }

    private static ConfidenceProfile profileWithWeights(final NumFactory numFactory, final double fibWeight,
            final double timeWeight, final double alternationWeight, final double channelWeight,
            final double completenessWeight) {
        ElliottConfidenceScorer scorer = new ElliottConfidenceScorer(numFactory);
        List<ConfidenceProfile.WeightedFactor> factors = List.of(
                new ConfidenceProfile.WeightedFactor(new FibonacciRelationshipFactor(), numFactory.numOf(fibWeight)),
                new ConfidenceProfile.WeightedFactor(new TimeProportionFactor(scorer), numFactory.numOf(timeWeight)),
                new ConfidenceProfile.WeightedFactor(new TimeAlternationFactor(scorer),
                        numFactory.numOf(alternationWeight)),
                new ConfidenceProfile.WeightedFactor(new ChannelAdherenceFactor(scorer),
                        numFactory.numOf(channelWeight)),
                new ConfidenceProfile.WeightedFactor(new StructureCompletenessFactor(scorer),
                        numFactory.numOf(completenessWeight)));
        return new ConfidenceProfile(factors);
    }
}
