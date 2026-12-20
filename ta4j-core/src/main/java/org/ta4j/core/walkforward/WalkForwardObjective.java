/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.ta4j.core.analysis.WeightedValue;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 根据全局和各折的指标映射计算候选方案的目标得分。
 *
 * @since 0.22.4
 */
@FunctionalInterface
public interface WalkForwardObjective {

    /**
     * 候选者的评分
     *
     * @param globalMetrics 主要时间范围内的全局指标值
     * @param foldMetrics   主要预测期内各折的指标值
     * @return 目标得分
     * @since 0.22.4
     */
    Score evaluate(Map<String, Num> globalMetrics, Map<String, Map<String, Num>> foldMetrics);

    /**
     * 创建一个带有保护机制和折中-方差惩罚的加权多指标目标。
     *
     * @param metricWeights       用于目标聚合的指标权重
     * @param minimumMetricValues 最低警戒线（公制 {@code >= min}）
     * @param maximumMetricValues 最大警戒线（度量单位 {@code <= max}）
     * @param foldVariancePenalty 各折目标值方差的惩罚系数
     * @return 加权目标
     * @since 0.22.4
     */
    static WalkForwardObjective weighted(Map<String, Num> metricWeights, Map<String, Num> minimumMetricValues,
            Map<String, Num> maximumMetricValues, Num foldVariancePenalty) {
        List<WeightedValue<String>> immutableMetricWeights = toWeightedValues(
                Objects.requireNonNull(metricWeights, "metricWeights"));
        Map<String, Num> immutableMinimumMetricValues = Map
                .copyOf(minimumMetricValues == null ? Map.of() : minimumMetricValues);
        Map<String, Num> immutableMaximumMetricValues = Map
                .copyOf(maximumMetricValues == null ? Map.of() : maximumMetricValues);
        Num immutableFoldVariancePenalty = Objects.requireNonNull(foldVariancePenalty, "foldVariancePenalty");
        if (Num.isNaNOrNull(immutableFoldVariancePenalty) || immutableFoldVariancePenalty.isNegative()) {
            throw new IllegalArgumentException("foldVariancePenalty must be finite and >= 0.0");
        }

        return (globalMetrics, foldMetrics) -> {
            Objects.requireNonNull(globalMetrics, "globalMetrics");
            Objects.requireNonNull(foldMetrics, "foldMetrics");
            NumFactory factory = resolveFactory(globalMetrics, foldMetrics);

            List<String> violations = new ArrayList<>();

            for (Map.Entry<String, Num> entry : immutableMinimumMetricValues.entrySet()) {
                Num actual = normalizeMetric(globalMetrics.get(entry.getKey()), factory);
                Num minimum = normalizeMetric(entry.getValue(), factory);
                if (Num.isNaNOrNull(actual) || actual.isLessThan(minimum)) {
                    violations.add(entry.getKey() + " < " + entry.getValue());
                }
            }
            for (Map.Entry<String, Num> entry : immutableMaximumMetricValues.entrySet()) {
                Num actual = normalizeMetric(globalMetrics.get(entry.getKey()), factory);
                Num maximum = normalizeMetric(entry.getValue(), factory);
                if (Num.isNaNOrNull(actual) || actual.isGreaterThan(maximum)) {
                    violations.add(entry.getKey() + " > " + entry.getValue());
                }
            }

            Num weightedScore = weightedSum(immutableMetricWeights, globalMetrics, factory);

            List<Num> foldScores = new ArrayList<>();
            for (Map<String, Num> foldMetricMap : foldMetrics.values()) {
                foldScores.add(weightedSum(immutableMetricWeights, foldMetricMap, factory));
            }
            Num variance = variance(foldScores, factory);
            Num total = weightedScore
                    .minus(normalizeMetric(immutableFoldVariancePenalty, factory).multipliedBy(variance));

            boolean guardrailPassed = violations.isEmpty();
            if (!guardrailPassed) {
                total = NaN.NaN;
            }

            return new Score(total, weightedScore, variance, guardrailPassed, List.copyOf(violations),
                    Map.copyOf(globalMetrics));
        };
    }

    /**
     * 为某一候选者提供客观评估结果。
     *
     * @param totalScore      扣除惩罚后的最终目标得分
     * @param weightedScore   在施加惩罚前对指标求和
     * @param foldVariance    分层目标方差。
     * @param guardrailPassed 是否所有安全限制都得到满足
     * @param violations      护栏违规
     * @param metricValues    用于评分的度量值
     * @since 0.22.4
     */
    record Score(Num totalScore, Num weightedScore, Num foldVariance, boolean guardrailPassed, List<String> violations,
            Map<String, Num> metricValues) {
        public Score {
            violations = List.copyOf(Objects.requireNonNull(violations, "violations must not be null"));
            metricValues = Map.copyOf(Objects.requireNonNull(metricValues, "metricValues must not be null"));
        }

        public List<String> violations() {
            return List.copyOf(violations);
        }

        public Map<String, Num> metricValues() {
            return Map.copyOf(metricValues);
        }
    }

    private static Num weightedSum(List<WeightedValue<String>> metricWeights, Map<String, Num> values,
            NumFactory factory) {
        return WeightedValue.weightedSum(metricWeights, values::get, factory);
    }

    private static Num variance(List<Num> values, NumFactory factory) {
        if (values.isEmpty()) {
            return NaN.NaN;
        }
        Num mean = factory.zero();
        for (Num value : values) {
            mean = mean.plus(value);
        }
        mean = mean.dividedBy(factory.numOf(values.size()));

        Num squared = factory.zero();
        for (Num value : values) {
            Num delta = value.minus(mean);
            squared = squared.plus(delta.multipliedBy(delta));
        }
        return squared.dividedBy(factory.numOf(values.size()));
    }

    private static Num normalizeMetric(Num value, NumFactory factory) {
        if (value == null || value.isNaN()) {
            return NaN.NaN;
        }
        if (factory.produces(value)) {
            return value;
        }
        return factory.numOf(value.doubleValue());
    }

    private static NumFactory resolveFactory(Map<String, Num> globalMetrics,
            Map<String, Map<String, Num>> foldMetrics) {
        for (Num value : globalMetrics.values()) {
            if (!Num.isNaNOrNull(value)) {
                return value.getNumFactory();
            }
        }
        for (Map<String, Num> foldMetricMap : foldMetrics.values()) {
            for (Num value : foldMetricMap.values()) {
                if (!Num.isNaNOrNull(value)) {
                    return value.getNumFactory();
                }
            }
        }
        for (Num value : globalMetrics.values()) {
            if (value != null) {
                return value.getNumFactory();
            }
        }
        return DoubleNumFactory.getInstance();
    }

    private static List<WeightedValue<String>> toWeightedValues(Map<String, Num> metricWeights) {
        List<WeightedValue<String>> weightedValues = new ArrayList<>(metricWeights.size());
        for (Map.Entry<String, Num> entry : metricWeights.entrySet()) {
            weightedValues.add(new WeightedValue<>(Objects.requireNonNull(entry.getKey(), "metric name"),
                    Objects.requireNonNull(entry.getValue(), "metric weight")));
        }
        return List.copyOf(weightedValues);
    }
}
