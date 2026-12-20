/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.research;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.analysis.event.EventMutualInformationConfig;
import org.ta4j.core.analysis.event.EventMutualInformationEvaluator;
import org.ta4j.core.analysis.event.EventMutualInformationResult;
import org.ta4j.core.indicators.statistics.DynamicTimeWarpingDistanceIndicator;
import org.ta4j.core.indicators.statistics.LeadLagCorrelationIndicator;
import org.ta4j.core.indicators.statistics.event.EventSynchronizationIndicator;
import org.ta4j.core.num.Num;

/**
 * 将高级关系指标（事件同步、领先/滞后相关性、动态时间扭曲以及事件互信息）与统一的参数搜索工作流相结合的客观函数。
 *
 * <p>
 * 被搜索的指标从工作流中的候选工厂中传来；每个工厂只处理构建参考（或目标）指标的 {@link Function}，该指标来自一个窗口子系列。
 * 引用构建器仅应用于评估窗口的子序列，因此没有任何评估能够读取其窗口之外的 K 线。 未定义的结果会被报告为失败的评估，并附带一个实际原因，而不是默默地排名
 * {@code NaN} 值。
 * </p>
 *
 * @since 0.24.2
 */
final class RelationshipObjectives {

    private RelationshipObjectives() {
    }

    /**
     * 在滚动窗口内，最大化预测事件流与参考事件流之间的事件同步F1 分数。
     *
     * @param referenceBuilder 构建基于窗口子序列的参考事件指标
     * @param barCount         以 K 线表示的滚动窗口大小
     * @param toleranceBars    K 线中的对称事件匹配容差，{@code >= 0}
     * @return 在预测事件指标上定义目标函数
     * @throws NullPointerException     如果引用构建器为 null
     * @throws IllegalArgumentException 如果 {@code barCount <= 0} 或
     *                                  {@code toleranceBars < 0}
     * @since 0.24.2
     */
    static ParameterResearch.ObjectiveFunction<Indicator<Boolean>> eventSynchronizationF1(
            Function<BarSeries, Indicator<Boolean>> referenceBuilder, int barCount, int toleranceBars) {
        Objects.requireNonNull(referenceBuilder, "referenceBuilder");
        if (barCount <= 0) {
            throw new IllegalArgumentException("barCount must be > 0");
        }
        if (toleranceBars < 0) {
            throw new IllegalArgumentException("toleranceBars must be >= 0");
        }
        return (predicted, window) -> {
            try {
                Indicator<Boolean> reference = referenceBuilder.apply(window.series());
                EventSynchronizationIndicator synchronization = new EventSynchronizationIndicator(predicted, reference,
                        barCount, toleranceBars);
                EventSynchronizationIndicator.Result result = synchronization.getResult(window.series().getEndIndex());
                if (result.predictedCount() == 0 && result.referenceCount() == 0) {
                    return ParameterResearch.ObjectiveEvaluation.failed("no events in the evaluation window");
                }
                Num f1Score = result.f1Score();
                if (!Num.isFinite(f1Score)) {
                    return ParameterResearch.ObjectiveEvaluation
                            .failed("F1 score is undefined in the evaluation window");
                }
                return ParameterResearch.ObjectiveEvaluation.of(f1Score,
                        finiteMetrics("precision", result.precision(), "recall", result.recall()));
            } catch (RuntimeException ex) {
                return ParameterResearch.ObjectiveEvaluation
                        .failed("event synchronization evaluation failed" + message(ex));
            }
        };
    }

    /**
     * 最大化搜索指标与参考指标在滚动窗口中的绝对领先/滞后相关性。
     *
     * <p>
     * 滞后值由
     * {@link LeadLagCorrelationIndicator.LagSelectionPolicy#MAXIMUM_ABSOLUTE_CORRELATION}
     * 选择，其得分是该相关性的绝对值；有符号的相关性在 {@code selectedCorrelation} 指标中有所报告。
     * </p>
     *
     * @param referenceBuilder 构建基于窗口子序列的参考指标
     * @param barCount         以 K 线表示的 K 线中的对齐样本窗口大小
     * @param minimumLag       包含性的较低延迟界限
     * @param maximumLag       包含性的上界限制
     * @return 搜索指标的目标函数
     * @throws NullPointerException     如果引用构建器为 null
     * @throws IllegalArgumentException 如果 {@code barCount < 2} 或
     *                                  {@code minimumLag > maximumLag}
     * @since 0.24.2
     */
    static ParameterResearch.ObjectiveFunction<Indicator<Num>> leadLagCorrelation(
            Function<BarSeries, Indicator<Num>> referenceBuilder, int barCount, int minimumLag, int maximumLag) {
        Objects.requireNonNull(referenceBuilder, "referenceBuilder");
        if (barCount < 2) {
            throw new IllegalArgumentException("barCount must be at least 2");
        }
        if (minimumLag > maximumLag) {
            throw new IllegalArgumentException("minimumLag cannot be greater than maximumLag");
        }
        return (candidate, window) -> {
            try {
                if (window.series().getBarCount() < 2) {
                    return ParameterResearch.ObjectiveEvaluation.failed("window has fewer than 2 bars");
                }
                Indicator<Num> reference = referenceBuilder.apply(window.series());
                LeadLagCorrelationIndicator indicator = new LeadLagCorrelationIndicator(candidate, reference, barCount,
                        minimumLag, maximumLag,
                        LeadLagCorrelationIndicator.LagSelectionPolicy.MAXIMUM_ABSOLUTE_CORRELATION);
                LeadLagCorrelationIndicator.Profile profile = indicator.getProfile(window.series().getEndIndex());
                if (profile.points().stream().anyMatch(point -> !point.isDefined())) {
                    return ParameterResearch.ObjectiveEvaluation
                            .failed("not all lags are defined in the evaluation window");
                }
                if (profile.selectedLag().isEmpty()) {
                    return ParameterResearch.ObjectiveEvaluation.failed("no defined lag in the evaluation window");
                }
                Num correlation = profile.selectedCorrelation();
                if (correlation == null || !Num.isFinite(correlation)) {
                    return ParameterResearch.ObjectiveEvaluation
                            .failed("selected correlation is undefined in the evaluation window");
                }
                int selectedLag = profile.selectedLag().getAsInt();
                int sampleCount = profile.points()
                        .stream()
                        .filter(point -> point.lag() == selectedLag)
                        .findFirst()
                        .map(LeadLagCorrelationIndicator.Point::sampleCount)
                        .orElse(0);
                Map<String, Num> metrics = new LinkedHashMap<>();
                metrics.put("selectedCorrelation", correlation);
                metrics.put("selectedLag", window.series().numFactory().numOf(selectedLag));
                metrics.put("sampleCount", window.series().numFactory().numOf(sampleCount));
                return ParameterResearch.ObjectiveEvaluation.of(correlation.abs(), metrics);

            } catch (RuntimeException ex) {
                return ParameterResearch.ObjectiveEvaluation
                        .failed("lead/lag correlation evaluation failed" + message(ex));
            }
        };
    }

    /**
     * 最小化搜索指标与参考指标在滚动窗口期间的动态时间扭曲距离。
     *
     * @param referenceBuilder 构建基于窗口子序列的参考指标
     * @param barCount         以 K 线表示的滚动窗口大小
     * @param config           距离配置
     * @return 搜索指标的目标函数
     * @throws NullPointerException     如果引用构建器或配置为 null
     * @throws IllegalArgumentException 如果 {@code barCount < 2}
     * @since 0.24.2
     */
    static ParameterResearch.ObjectiveFunction<Indicator<Num>> dynamicTimeWarpingDistance(
            Function<BarSeries, Indicator<Num>> referenceBuilder, int barCount,
            DynamicTimeWarpingDistanceIndicator.Config config) {
        Objects.requireNonNull(referenceBuilder, "referenceBuilder");
        Objects.requireNonNull(config, "config");
        if (barCount < 2) {
            throw new IllegalArgumentException("barCount must be at least 2");
        }
        return (candidate, window) -> {
            try {
                Indicator<Num> reference = referenceBuilder.apply(window.series());
                DynamicTimeWarpingDistanceIndicator indicator = new DynamicTimeWarpingDistanceIndicator(candidate,
                        reference, barCount, config);
                Num distance = indicator.getValue(window.series().getEndIndex());
                if (!Num.isFinite(distance)) {
                    return ParameterResearch.ObjectiveEvaluation
                            .failed("distance is undefined in the evaluation window");
                }
                return ParameterResearch.ObjectiveEvaluation.of(distance);
            } catch (RuntimeException ex) {
                return ParameterResearch.ObjectiveEvaluation
                        .failed("dynamic time warping evaluation failed" + message(ex));
            }
        };
    }

    /**
     * 在指定的 K 线窗口内，最大化搜索到的连续预测变量与布尔事件目标之间的互信息。
     *
     * @param targetBuilder 从窗口子序列构建布尔事件目标指标
     * @param config        分箱和目标窗口配置
     * @param useNormalized 是否使用归一化的互信息而不是原始互信息来评分
     * @return 预测指标上的目标函数
     * @throws NullPointerException 如果目标构建器或配置为空
     * @since 0.24.2
     */
    static ParameterResearch.ObjectiveFunction<Indicator<Num>> eventMutualInformation(
            Function<BarSeries, Indicator<Boolean>> targetBuilder, EventMutualInformationConfig config,
            boolean useNormalized) {
        Objects.requireNonNull(targetBuilder, "targetBuilder");
        Objects.requireNonNull(config, "config");
        return (predictor, window) -> {
            try {
                Indicator<Boolean> target = targetBuilder.apply(window.series());
                EventMutualInformationResult result = new EventMutualInformationEvaluator().evaluate(predictor, target,
                        window.series().getBeginIndex(), window.series().getEndIndex(), config);
                Num score = useNormalized ? result.normalizedMutualInformation() : result.mutualInformationNats();
                if (!Num.isFinite(score)) {
                    return ParameterResearch.ObjectiveEvaluation
                            .failed("mutual information is undefined in the evaluation window");
                }
                Map<String, Num> metrics = new LinkedHashMap<>();
                putIfFinite(metrics, "mutualInformationNats", result.mutualInformationNats());
                putIfFinite(metrics, "normalizedMutualInformation", result.normalizedMutualInformation());
                putIfFinite(metrics, "targetEntropyNats", result.targetEntropyNats());
                metrics.put("sampleCount", window.series().numFactory().numOf(result.sampleCount()));
                putIfFinite(metrics, "positiveTargetRate", result.positiveTargetRate());
                return ParameterResearch.ObjectiveEvaluation.of(score, metrics);

            } catch (RuntimeException ex) {
                return ParameterResearch.ObjectiveEvaluation
                        .failed("event mutual information evaluation failed" + message(ex));
            }
        };
    }

    private static Map<String, Num> finiteMetrics(String nameA, Num valueA, String nameB, Num valueB) {
        Map<String, Num> metrics = new LinkedHashMap<>();
        if (Num.isFinite(valueA)) {
            metrics.put(nameA, valueA);
        }
        if (Num.isFinite(valueB)) {
            metrics.put(nameB, valueB);
        }
        return metrics;
    }

    private static void putIfFinite(Map<String, Num> metrics, String name, Num value) {
        if (Num.isFinite(value)) {
            metrics.put(name, value);
        }
    }

    private static String message(RuntimeException ex) {
        String message = ex.getMessage();
        return message == null ? "" : ": " + message;
    }
}
