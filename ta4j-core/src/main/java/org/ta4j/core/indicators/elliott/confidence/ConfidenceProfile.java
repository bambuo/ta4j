/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott.confidence;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.ta4j.core.analysis.WeightedValue;
import org.ta4j.core.indicators.elliott.ElliottConfidence;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 定义了一组加权置信度因素。
 *
 * <p>
 * 使用此记录通过结合 {@link ConfidenceFactor} 实例和明确的权重来构建自定义评分配置文件。这些配置文件被
 * {@link ConfidenceModel} 实现所使用。
 *
 * @param factors 加权因子列表
 * @since 0.22.2
 */
public record ConfidenceProfile(List<WeightedFactor> factors) {

    public ConfidenceProfile {
        factors = factors == null ? List.of() : List.copyOf(factors);
    }

    /**
     * 为给定上下文计算所有因素的值。
     *
     * @param context 置信度上下文
     * @return 聚合的置信度分解
     * @since 0.22.2
     */
    public ElliottConfidenceBreakdown score(final ElliottConfidenceContext context) {
        Objects.requireNonNull(context, "context");
        if (factors.isEmpty()) {
            ElliottConfidence confidence = ElliottConfidence.zero(context.numFactory());
            return new ElliottConfidenceBreakdown(confidence, List.of());
        }

        final List<ConfidenceFactorResult> results = new ArrayList<>(factors.size());
        final NumFactory numFactory = context.numFactory();
        Num weightedSum = numFactory.zero();
        Num weightSum = numFactory.zero();

        final Map<ConfidenceFactorCategory, CategoryTotals> categoryTotals = new EnumMap<>(
                ConfidenceFactorCategory.class);

        ConfidenceFactorResult topContributor = null;
        Num topContribution = null;

        // 累计加权因子对总评分的贡献
        for (final WeightedFactor factor : factors) {
            WeightedValue<ConfidenceFactor> weightedFactor = factor.asWeightedValue(numFactory);
            ConfidenceFactorResult rawResult = weightedFactor.value().score(context);
            Num weight = weightedFactor.weight();
            ConfidenceFactorResult weightedResult = rawResult.withWeight(weight);
            results.add(weightedResult);

            Num contribution = weightedResult.score().multipliedBy(weight);
            weightedSum = weightedSum.plus(contribution);
            weightSum = weightSum.plus(weight);

            if (topContribution == null || contribution.isGreaterThan(topContribution)) {
                topContribution = contribution;
                topContributor = weightedResult;
            }

            categoryTotals.computeIfAbsent(weightedResult.category(), unused -> new CategoryTotals(numFactory))
                    .add(weightedResult.score(), weight);
        }

        Num overallNum = weightSum.isPositive() ? weightedSum.dividedBy(weightSum) : numFactory.zero();

        Num fibScore = scoreFor(categoryTotals, ConfidenceFactorCategory.FIBONACCI, context);
        Num timeScore = scoreFor(categoryTotals, ConfidenceFactorCategory.TIME, context);
        Num altScore = scoreFor(categoryTotals, ConfidenceFactorCategory.ALTERNATION, context);
        Num channelScore = scoreFor(categoryTotals, ConfidenceFactorCategory.CHANNEL, context);
        Num compScore = scoreFor(categoryTotals, ConfidenceFactorCategory.COMPLETENESS, context);

        String reason = topContributor == null ? "Insufficient data"
                : (topContributor.summary() == null || topContributor.summary().isBlank() ? topContributor.name()
                        : topContributor.summary());

        ElliottConfidence confidence = new ElliottConfidence(overallNum, fibScore, timeScore, altScore, channelScore,
                compScore, reason);

        return new ElliottConfidenceBreakdown(confidence, results);
    }

    private Num scoreFor(final Map<ConfidenceFactorCategory, CategoryTotals> totals,
            final ConfidenceFactorCategory category, final ElliottConfidenceContext context) {
        CategoryTotals accumulator = totals.get(category);
        if (accumulator == null || accumulator.weightSum.isZero()) {
            return context.numFactory().zero();
        }
        return accumulator.weightedSum.dividedBy(accumulator.weightSum);
    }

    private static final class CategoryTotals {
        private Num weightedSum;
        private Num weightSum;

        private CategoryTotals(final NumFactory numFactory) {
            weightedSum = numFactory.zero();
            weightSum = numFactory.zero();
        }

        private void add(final Num score, final Num weight) {
            weightedSum = weightedSum.plus(score.multipliedBy(weight));
            weightSum = weightSum.plus(weight);
        }
    }

    /**
     * 加权因子开仓。
     *
     * @param factor 置信度因素
     * @param weight 应用于因素得分的权重
     * @since 0.22.2
     */
    public record WeightedFactor(ConfidenceFactor factor, Num weight) {

        public WeightedFactor {
            new WeightedValue<>(Objects.requireNonNull(factor, "factor"), Objects.requireNonNull(weight, "weight"));
            if (weight.isNegative()) {
                throw new IllegalArgumentException("weight must be >= 0");
            }
        }

        /**
         * 从原始权重中创建一个加权因子。
         *
         * @param factor 置信度因素
         * @param weight 非负有限权重
         * @since 0.22.4
         */
        public WeightedFactor(ConfidenceFactor factor, double weight) {
            this(factor, DoubleNumFactory.getInstance().numOf(weight));
        }

        private WeightedValue<ConfidenceFactor> asWeightedValue(NumFactory numFactory) {
            Num normalizedWeight = numFactory.produces(weight) ? weight : numFactory.numOf(weight.doubleValue());
            return new WeightedValue<>(factor, normalizedWeight);
        }
    }
}
