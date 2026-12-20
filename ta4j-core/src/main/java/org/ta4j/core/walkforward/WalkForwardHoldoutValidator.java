/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 验证保留指标以做出发布批准决策。
 *
 * @since 0.22.4
 */
public final class WalkForwardHoldoutValidator {

    /**
     * 验证本次运行的主要时间范围内的持有指标。
     *
     * @param runResult           包含分折指标的运行结果。
     * @param candidateId         报告的候选对象 ID
     * @param minimumMetricValues 最低阈值（度量单位 {@code >= min}）
     * @param maximumMetricValues 最大阈值（度量单位 {@code <= max}）
     * @return 持有期验证报告
     * @since 0.22.4
     */
    public Report validate(WalkForwardRunResult<?, ?> runResult, String candidateId,
            Map<String, Num> minimumMetricValues, Map<String, Num> maximumMetricValues) {
        Objects.requireNonNull(runResult, "runResult");
        Objects.requireNonNull(candidateId, "candidateId");

        int primaryHorizon = runResult.config().primaryHorizonBars();
        Map<String, Map<String, Num>> perFold = runResult.foldMetricsForHorizon(primaryHorizon);
        Map<String, Num> holdoutMetrics = perFold.getOrDefault("holdout", Map.of());

        List<String> notes = new ArrayList<>();
        if (holdoutMetrics.isEmpty()) {
            notes.add("holdout metrics unavailable");
            return new Report(candidateId, primaryHorizon, Map.of(), false, notes);
        }

        Map<String, Num> minValues = minimumMetricValues == null ? Map.of() : minimumMetricValues;
        Map<String, Num> maxValues = maximumMetricValues == null ? Map.of() : maximumMetricValues;

        boolean passed = true;
        for (Map.Entry<String, Num> entry : minValues.entrySet()) {
            Num actual = holdoutMetrics.get(entry.getKey());
            Num minimum = normalizeThreshold(entry.getValue(), actual);
            if (Num.isNaNOrNull(actual) || Num.isNaNOrNull(minimum) || actual.isLessThan(minimum)) {
                notes.add(entry.getKey() + " < " + entry.getValue());
                passed = false;
            }
        }
        for (Map.Entry<String, Num> entry : maxValues.entrySet()) {
            Num actual = holdoutMetrics.get(entry.getKey());
            Num maximum = normalizeThreshold(entry.getValue(), actual);
            if (Num.isNaNOrNull(actual) || Num.isNaNOrNull(maximum) || actual.isGreaterThan(maximum)) {
                notes.add(entry.getKey() + " > " + entry.getValue());
                passed = false;
            }
        }

        if (passed) {
            notes.add("holdout metrics satisfied all guardrails");
        }

        return new Report(candidateId, primaryHorizon, holdoutMetrics, passed, List.copyOf(notes));
    }

    /**
     * 针对调整后的候选者进行保留样本验证总结。
     *
     * @param candidateId  候选 ID
     * @param horizonBars  用于验证的视野
     * @param metricValues 保留指标值
     * @param passed       是否所有安全限制都得到满足
     * @param notes        验证说明及护栏违规情况
     * @since 0.22.4
     */
    public record Report(String candidateId, int horizonBars, Map<String, Num> metricValues, boolean passed,
            List<String> notes) {
        public Report {
            metricValues = Map.copyOf(Objects.requireNonNull(metricValues, "metricValues must not be null"));
            notes = List.copyOf(Objects.requireNonNull(notes, "notes must not be null"));
        }

        public Map<String, Num> metricValues() {
            return Map.copyOf(metricValues);
        }

        public List<String> notes() {
            return List.copyOf(notes);
        }
    }

    private static Num normalizeThreshold(Num threshold, Num actual) {
        if (Num.isNaNOrNull(threshold) || Num.isNaNOrNull(actual)) {
            return NaN.NaN;
        }
        if (actual.getNumFactory().produces(threshold)) {
            return threshold;
        }
        return actual.getNumFactory().numOf(threshold.doubleValue());
    }
}
