/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.ta4j.core.BarSeries;
import org.ta4j.core.num.Num;

/**
 * 通过对一个或多个级别进行艾略特波浪分析后得出的结果。
 *
 * <p>
 * 由 {@link ElliottWaveAnalysisRunner} 生成。结果中每个分析等级包含一个
 * {@link ElliottAnalysisResult}，此外还提供了经过交叉等级验证后的基础等级情景的重新排序视图。
 *
 * @param baseDegree          驱动场景排名的基础程度
 * @param analyses            按等级进行的分析快照（包括基础数据）。
 * @param rankedBaseScenarios 按综合得分排序的基度情景
 * @param notes               易于理解的描述（历史数据不足、跳过的等级等）
 * @since 0.22.4
 */
public record ElliottWaveAnalysisResult(ElliottDegree baseDegree, List<DegreeAnalysis> analyses,
        List<BaseScenarioAssessment> rankedBaseScenarios, List<String> notes) {

    public ElliottWaveAnalysisResult {
        Objects.requireNonNull(baseDegree, "baseDegree");
        analyses = analyses == null ? List.of() : List.copyOf(analyses);
        rankedBaseScenarios = rankedBaseScenarios == null ? List.of() : List.copyOf(rankedBaseScenarios);
        notes = notes == null ? List.of() : List.copyOf(notes);
    }

    /**
     * @return 如果存在，则推荐的基础度等级情景评估（最高综合得分）
     * @since 0.22.4
     */
    public Optional<BaseScenarioAssessment> recommendedScenario() {
        return rankedBaseScenarios.isEmpty() ? Optional.empty() : Optional.of(rankedBaseScenarios.get(0));
    }

    /**
     * @return 推荐的基准等级情景（最高综合得分），如果存在
     * @since 0.22.4
     */
    public Optional<ElliottScenario> recommendedBaseScenario() {
        return recommendedScenario().map(BaseScenarioAssessment::scenario);
    }

    /**
     * 返回给定程度的分析快照
     *
     * @param degree 需要查询的等级
     * @return 匹配分析快照
     * @since 0.22.4
     */
    public Optional<DegreeAnalysis> analysisFor(final ElliottDegree degree) {
        Objects.requireNonNull(degree, "degree");
        for (final DegreeAnalysis analysis : analyses) {
            if (analysis.degree() == degree) {
                return Optional.of(analysis);
            }
        }
        return Optional.empty();
    }

    /**
     * 返回基础场景的重新排序，以显示它们与目标锚定窗口的关联程度。
     *
     * <p>
     * 这对于需要针对已知的开端/终点段的最佳情景进行研究和报告流程非常有用，而不是针对整个分析前缀的全球最佳情景。那些在 {@code startIndex}
     * 附近开始并在 {@code endIndex} 附近结束的情景，在更广泛的排名中更受青睐。
     *
     * @param startIndex 预期场景的起始枢轴指数
     * @param endIndex   预期情景终端枢轴点索引
     * @return 不可变的基础场景视图，按锚点跨度优先排序，其次为综合得分
     * @since 0.22.4
     */
    public List<BaseScenarioAssessment> rankedBaseScenariosForSpan(final int startIndex, final int endIndex) {
        if (startIndex < 0) {
            throw new IllegalArgumentException("startIndex must be >= 0");
        }
        if (endIndex < startIndex) {
            throw new IllegalArgumentException("endIndex must be >= startIndex");
        }
        if (rankedBaseScenarios.isEmpty()) {
            return List.of();
        }
        return rankedBaseScenarios.stream()
                .sorted(Comparator
                        .comparingDouble((BaseScenarioAssessment assessment) -> anchorSpanScore(assessment.scenario(),
                                startIndex, endIndex))
                        .reversed()
                        .thenComparing(Comparator.comparingDouble(BaseScenarioAssessment::compositeScore).reversed())
                        .thenComparing(assessment -> assessment.scenario().id()))
                .toList();
    }

    /**
     * 返回针对目标锚窗和场景模板重新排序的基础场景。
     *
     * <p>
     * 这是针对需要特定类型计数的研究流程的跨度感知选择入口点，例如看涨的五波上涨或看跌的修正
     * {@code A-B-C}，与已知的锚点跨度相关联。返回列表经过筛选，只保留与请求模板匹配的情景，然后根据锚点匹配程度进行排序，最后再计算综合评分。
     *
     * @param startIndex         预期场景的起始枢轴指数
     * @param endIndex           预期情景终端枢轴点索引
     * @param scenarioType       所需的场景族，或者 {@code null} 以保留与剩余模板匹配的任何场景族
     * @param terminalPhase      所需的终端阶段
     * @param waveCount          所需的波形数量
     * @param bullishDirection   所需的方向；{@code null} 跳过方向过滤
     * @param maxAnchorDriftBars 在排名过程中使用的软锚点容忍度；较小的数值会更严格地惩罚偏差。
     * @return 不可变过滤基础场景视图，按锚点条件模板适配程度排序，其次按综合得分排序
     * @since 0.22.4
     */
    public List<BaseScenarioAssessment> rankedBaseScenariosForSpan(final int startIndex, final int endIndex,
            final ScenarioType scenarioType, final ElliottPhase terminalPhase, final int waveCount,
            final Boolean bullishDirection, final int maxAnchorDriftBars) {
        if (startIndex < 0) {
            throw new IllegalArgumentException("startIndex must be >= 0");
        }
        if (endIndex < startIndex) {
            throw new IllegalArgumentException("endIndex must be >= startIndex");
        }
        Objects.requireNonNull(terminalPhase, "terminalPhase");
        if (waveCount <= 0) {
            throw new IllegalArgumentException("waveCount must be > 0");
        }
        if (maxAnchorDriftBars < 0) {
            throw new IllegalArgumentException("maxAnchorDriftBars must be >= 0");
        }
        if (rankedBaseScenarios.isEmpty()) {
            return List.of();
        }
        return rankedBaseScenarios.stream()
                .filter(assessment -> matchesScenarioTemplate(assessment.scenario(), scenarioType, terminalPhase,
                        waveCount, bullishDirection))
                .sorted(Comparator
                        .comparingDouble((BaseScenarioAssessment assessment) -> anchorTemplateScore(
                                assessment.scenario(), startIndex, endIndex, maxAnchorDriftBars))
                        .reversed()
                        .thenComparing(Comparator.comparingDouble(BaseScenarioAssessment::compositeScore).reversed())
                        .thenComparing(Comparator.comparingDouble(BaseScenarioAssessment::confidenceScore).reversed())
                        .thenComparing(assessment -> assessment.scenario().id()))
                .toList();
    }

    /**
     * 返回目标持续时间和场景模板的最高排名基础场景，如果存在的话。
     *
     * @param startIndex         预期场景的起始枢轴指数
     * @param endIndex           预期情景终端枢轴点索引
     * @param scenarioType       所需的场景族
     * @param terminalPhase      所需的终端阶段
     * @param waveCount          所需的波形数量
     * @param bullishDirection   所需的方向；{@code null} 跳过方向过滤
     * @param maxAnchorDriftBars 在排名过程中使用的软锚点容忍度。
     * @return 如果有的话，选择最匹配的场景评估。
     * @since 0.22.4
     */
    public Optional<BaseScenarioAssessment> recommendedBaseScenarioForSpan(final int startIndex, final int endIndex,
            final ScenarioType scenarioType, final ElliottPhase terminalPhase, final int waveCount,
            final Boolean bullishDirection, final int maxAnchorDriftBars) {
        return rankedBaseScenariosForSpan(startIndex, endIndex, scenarioType, terminalPhase, waveCount,
                bullishDirection, maxAnchorDriftBars).stream().findFirst();
    }

    /**
     * 返回针对目标锚窗重新排序的基础场景，使用提供的序列来验证转折点的重要性以及波动趋势的进展。
     *
     * <p>
     * 这是锚定研究和实时周期拟合的核心入口点。它更倾向于以下场景：
     * <ul>
     * <li>在请求的窗口边界附近开始和结束。</li>
     * <li>在波段序列中交替方向清晰可见</li>
     * <li>使用在局部波幅范围内形成的主导高/低点的 pivots 指标</li>
     * </ul>
     *
     * @param series             根系列，即场景与之对应的索引
     * @param startIndex         预期场景的起始枢轴指数
     * @param endIndex           预期情景终端枢轴点索引
     * @param scenarioType       所需的场景族，或者 {@code null} 以保留与剩余模板匹配的任何场景族
     * @param terminalPhase      所需的终端阶段
     * @param waveCount          所需的波形数量
     * @param bullishDirection   所需的方向；{@code null} 跳过方向过滤
     * @param maxAnchorDriftBars 在排名过程中使用的软锚点容忍度。
     * @return 不可变过滤基础情景视图，按锚定窗口适配优先，复合得分其次进行排序
     * @since 0.22.4
     */
    public List<WindowScenarioAssessment> rankedBaseScenariosForWindow(final BarSeries series, final int startIndex,
            final int endIndex, final ScenarioType scenarioType, final ElliottPhase terminalPhase, final int waveCount,
            final Boolean bullishDirection, final int maxAnchorDriftBars) {
        Objects.requireNonNull(series, "series");
        if (series.isEmpty()) {
            throw new IllegalArgumentException("series cannot be empty");
        }
        if (startIndex < series.getBeginIndex()) {
            throw new IllegalArgumentException("startIndex must be >= series begin index");
        }
        if (endIndex > series.getEndIndex()) {
            throw new IllegalArgumentException("endIndex must be <= series end index");
        }
        return rankedBaseScenariosForSpan(startIndex, endIndex, scenarioType, terminalPhase, waveCount,
                bullishDirection, maxAnchorDriftBars).stream()
                .map(assessment -> toWindowAssessment(series, assessment, startIndex, endIndex, maxAnchorDriftBars))
                .filter(assessment -> assessment.windowFitScore() > 0.0)
                .sorted(Comparator.comparingDouble(WindowScenarioAssessment::windowFitScore)
                        .reversed()
                        .thenComparing(Comparator.comparingDouble(WindowScenarioAssessment::compositeScore).reversed())
                        .thenComparing(Comparator.comparingDouble(WindowScenarioAssessment::confidenceScore).reversed())
                        .thenComparing(assessment -> assessment.scenario().id()))
                .toList();
    }

    /**
     * 如果目标模板中存在，则返回最高排名的锚定窗口场景。
     *
     * @param series             根系列，即场景与之对应的索引
     * @param startIndex         预期场景的起始枢轴指数
     * @param endIndex           预期情景终端枢轴点索引
     * @param scenarioType       所需的场景族
     * @param terminalPhase      所需的终端阶段
     * @param waveCount          所需的波形数量
     * @param bullishDirection   所需的方向；{@code null} 跳过方向过滤
     * @param maxAnchorDriftBars 在排名过程中使用的软锚点容忍度。
     * @return 如果有的话，将进行最匹配的锚定窗口场景评估。
     * @since 0.22.4
     */
    public Optional<WindowScenarioAssessment> recommendedBaseScenarioForWindow(final BarSeries series,
            final int startIndex, final int endIndex, final ScenarioType scenarioType, final ElliottPhase terminalPhase,
            final int waveCount, final Boolean bullishDirection, final int maxAnchorDriftBars) {
        return rankedBaseScenariosForWindow(series, startIndex, endIndex, scenarioType, terminalPhase, waveCount,
                bullishDirection, maxAnchorDriftBars).stream().findFirst();
    }

    /**
     * 返回第一个满足所提供的接受阈值的锚定窗口评估。如果没有评估满足这些阈值，则返回最強的锚定適配得分作為替代方案。
     *
     * <p>
     * 这保留了核心中传统的 BTC
     * 宏观选择合约：被接受的匹配项遵循固定的窗口排序顺序，而回退报告则在所有候选者都未能通过验收时，仍然会显示与演示功能最兼容的最佳匹配得分。
     *
     * @param series                根系列，即场景与之对应的索引
     * @param startIndex            预期场景的起始枢轴指数
     * @param endIndex              预期情景终端枢轴点索引
     * @param scenarioType          所需的场景族
     * @param terminalPhase         所需的终端阶段
     * @param waveCount             所需的波形数量
     * @param bullishDirection      所需的方向；{@code null} 跳过方向过滤
     * @param maxAnchorDriftBars    在排名和接受过程中使用的软锚点容忍度
     * @param minimumFitScore       最小混合拟合得分
     * @param minimumRuleScore      最低规则质量得分
     * @param minimumStartAlignment 允许的最小起始对齐方式
     * @param minimumEndAlignment   允许的最小结束对齐方式
     * @return 首先接受基于锚点的窗口评估，否则采用最强的回退拟合
     * @since 0.22.4
     */
    Optional<WindowScenarioAssessment> recommendedAcceptedOrFallbackBaseScenarioForWindow(final BarSeries series,
            final int startIndex, final int endIndex, final ScenarioType scenarioType, final ElliottPhase terminalPhase,
            final int waveCount, final Boolean bullishDirection, final int maxAnchorDriftBars,
            final double minimumFitScore, final double minimumRuleScore, final double minimumStartAlignment,
            final double minimumEndAlignment) {
        WindowScenarioAssessment bestFallback = null;
        for (final WindowScenarioAssessment assessment : rankedBaseScenariosForWindow(series, startIndex, endIndex,
                scenarioType, terminalPhase, waveCount, bullishDirection, maxAnchorDriftBars)) {
            if (assessment.passesAnchoredWindowAcceptance(startIndex, endIndex, minimumFitScore, minimumRuleScore,
                    minimumStartAlignment, minimumEndAlignment, maxAnchorDriftBars)) {
                return Optional.of(assessment);
            }
            if (bestFallback == null || prefersFallbackAssessment(assessment, bestFallback)) {
                bestFallback = assessment;
            }
        }
        return Optional.ofNullable(bestFallback);
    }

    private static double anchorSpanScore(final ElliottScenario scenario, final int startIndex, final int endIndex) {
        if (scenario == null || scenario.swings().isEmpty()) {
            return 0.0;
        }
        final int actualStart = scenario.swings().getFirst().fromIndex();
        final int actualEnd = scenario.swings().getLast().toIndex();
        final double span = Math.max(1.0, endIndex - startIndex);
        final double startAlignment = 1.0 - Math.min(1.0, Math.abs(actualStart - startIndex) / span);
        final double endAlignment = 1.0 - Math.min(1.0, Math.abs(actualEnd - endIndex) / span);
        return (startAlignment + endAlignment) / 2.0;
    }

    private static boolean matchesScenarioTemplate(final ElliottScenario scenario, final ScenarioType scenarioType,
            final ElliottPhase terminalPhase, final int waveCount, final Boolean bullishDirection) {
        if (scenario == null) {
            return false;
        }
        if (scenarioType != null && scenario.type() != scenarioType) {
            return false;
        }
        if (scenario.currentPhase() != terminalPhase || scenario.waveCount() != waveCount) {
            return false;
        }
        if (bullishDirection == null) {
            return true;
        }
        return scenario.hasKnownDirection() && scenario.isBullish() == bullishDirection.booleanValue();
    }

    private static double anchorTemplateScore(final ElliottScenario scenario, final int startIndex, final int endIndex,
            final int maxAnchorDriftBars) {
        if (scenario == null || scenario.swings().isEmpty()) {
            return 0.0;
        }
        final int actualStart = scenario.swings().getFirst().fromIndex();
        final int actualEnd = scenario.swings().getLast().toIndex();
        final double spanAlignment = anchorSpanScore(scenario, startIndex, endIndex);
        final double driftScale = Math.max(1.0, maxAnchorDriftBars);
        final double startGap = Math.abs(actualStart - startIndex);
        final double endGap = Math.abs(actualEnd - endIndex);
        final double startDriftScore = 1.0 - Math.min(1.0, startGap / driftScale);
        final double endDriftScore = 1.0 - Math.min(1.0, endGap / driftScale);
        final double completionScore = scenario.expectsCompletion() ? 1.0 : 0.5;
        return (spanAlignment + startDriftScore + endDriftScore + completionScore) / 4.0;
    }

    private static WindowScenarioAssessment toWindowAssessment(final BarSeries series,
            final BaseScenarioAssessment assessment, final int startIndex, final int endIndex,
            final int maxAnchorDriftBars) {
        final ElliottScenario scenario = assessment.scenario();
        final double anchorFitScore = anchorTemplateScore(scenario, startIndex, endIndex, maxAnchorDriftBars);
        final double progressionScore = alternatingProgressionScore(scenario);
        final double pivotDominanceScore = pivotDominanceScore(series, scenario);
        final double windowFitScore = clamp(
                (0.45 * anchorFitScore) + (0.35 * pivotDominanceScore) + (0.20 * progressionScore), 0.0, 1.0);
        return new WindowScenarioAssessment(assessment, windowFitScore, anchorFitScore, pivotDominanceScore,
                progressionScore);
    }

    private static double alternatingProgressionScore(final ElliottScenario scenario) {
        if (scenario == null || scenario.swings().isEmpty()) {
            return 0.0;
        }
        final List<ElliottSwing> swings = scenario.swings();
        for (int index = 1; index < swings.size(); index++) {
            final ElliottSwing previous = swings.get(index - 1);
            final ElliottSwing current = swings.get(index);
            if (previous.toIndex() != current.fromIndex()) {
                return 0.0;
            }
            if (previous.toPrice().compareTo(current.fromPrice()) != 0) {
                return 0.0;
            }
            if (previous.isRising() == current.isRising()) {
                return 0.0;
            }
        }
        return 1.0;
    }

    private static double pivotDominanceScore(final BarSeries series, final ElliottScenario scenario) {
        if (scenario == null || scenario.swings().isEmpty()) {
            return 0.0;
        }
        final List<ElliottSwing> swings = scenario.swings();
        final List<Integer> pivotIndices = new ArrayList<>(swings.size() + 1);
        final List<Boolean> highPivots = new ArrayList<>(swings.size() + 1);
        pivotIndices.add(swings.getFirst().fromIndex());
        highPivots.add(Boolean.valueOf(!swings.getFirst().isRising()));

        for (int index = 1; index < swings.size(); index++) {
            final ElliottSwing previous = swings.get(index - 1);
            final ElliottSwing current = swings.get(index);
            if (previous.isRising() == current.isRising()) {
                return 0.0;
            }
            if (previous.toIndex() != current.fromIndex()) {
                return 0.0;
            }
            pivotIndices.add(previous.toIndex());
            highPivots.add(Boolean.valueOf(previous.isRising()));
        }

        pivotIndices.add(swings.getLast().toIndex());
        highPivots.add(Boolean.valueOf(swings.getLast().isRising()));

        double total = 0.0;
        for (int pointIndex = 0; pointIndex < pivotIndices.size(); pointIndex++) {
            final int pivotIndex = pivotIndices.get(pointIndex);
            if (pivotIndex < series.getBeginIndex() || pivotIndex > series.getEndIndex()) {
                return 0.0;
            }
            final int spanStart = pointIndex == 0 ? pivotIndices.getFirst() : pivotIndices.get(pointIndex - 1);
            final int spanEnd = pointIndex == pivotIndices.size() - 1 ? pivotIndices.getLast()
                    : pivotIndices.get(pointIndex + 1);
            final boolean highPivot = highPivots.get(pointIndex).booleanValue();
            final double pivotPrice = highPivot ? series.getBar(pivotIndex).getHighPrice().doubleValue()
                    : series.getBar(pivotIndex).getLowPrice().doubleValue();
            final double spanExtreme = highPivot ? highestHigh(series, spanStart, spanEnd)
                    : lowestLow(series, spanStart, spanEnd);
            final double spanRange = Math.max(1e-9, segmentRange(series, spanStart, spanEnd));
            total += clamp(1.0 - (Math.abs(spanExtreme - pivotPrice) / spanRange), 0.0, 1.0);
        }
        return total / pivotIndices.size();
    }

    private static double segmentRange(final BarSeries series, final int startIndex, final int endIndex) {
        return Math.max(1e-9, highestHigh(series, startIndex, endIndex) - lowestLow(series, startIndex, endIndex));
    }

    private static double highestHigh(final BarSeries series, final int startIndex, final int endIndex) {
        final int fromIndex = Math.max(series.getBeginIndex(), Math.min(startIndex, endIndex));
        final int toIndex = Math.min(series.getEndIndex(), Math.max(startIndex, endIndex));
        double highest = Double.NEGATIVE_INFINITY;
        for (int index = fromIndex; index <= toIndex; index++) {
            highest = Math.max(highest, series.getBar(index).getHighPrice().doubleValue());
        }
        return highest;
    }

    private static double lowestLow(final BarSeries series, final int startIndex, final int endIndex) {
        final int fromIndex = Math.max(series.getBeginIndex(), Math.min(startIndex, endIndex));
        final int toIndex = Math.min(series.getEndIndex(), Math.max(startIndex, endIndex));
        double lowest = Double.POSITIVE_INFINITY;
        for (int index = fromIndex; index <= toIndex; index++) {
            lowest = Math.min(lowest, series.getBar(index).getLowPrice().doubleValue());
        }
        return lowest;
    }

    private static double clamp(final double value, final double min, final double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double average(final double... values) {
        if (values == null || values.length == 0) {
            return 0.0;
        }
        double total = 0.0;
        for (final double value : values) {
            total += value;
        }
        return total / values.length;
    }

    private static boolean prefersFallbackAssessment(final WindowScenarioAssessment candidate,
            final WindowScenarioAssessment currentBest) {
        final int fitComparison = Double.compare(candidate.fitScore(), currentBest.fitScore());
        if (fitComparison != 0) {
            return fitComparison > 0;
        }
        return candidate.scenario().id().compareTo(currentBest.scenario().id()) < 0;
    }

    private static double safeConfidenceScore(final double score) {
        return Double.isFinite(score) ? clamp(score, 0.0, 1.0) : 0.0;
    }

    private static double safeConfidenceScore(final Num score) {
        if (score == null || score.isNaN()) {
            return 0.0;
        }
        return safeConfidenceScore(score.doubleValue());
    }

    private static double alignmentScore(final int actualIndex, final int expectedIndex, final double totalSpan) {
        return 1.0 - Math.min(1.0, Math.abs(actualIndex - expectedIndex) / Math.max(1.0, totalSpan));
    }

    private static double scenarioSpacingScore(final ElliottScenario scenario) {
        if (scenario == null || scenario.swings().isEmpty()) {
            return 0.0;
        }
        final List<Integer> pivotIndices = new ArrayList<>(scenario.swings().size() + 1);
        pivotIndices.add(scenario.swings().getFirst().fromIndex());
        for (final ElliottSwing swing : scenario.swings()) {
            pivotIndices.add(swing.toIndex());
        }
        double shortestSpacing = Double.POSITIVE_INFINITY;
        double totalSpacing = 0.0;
        for (int index = 1; index < pivotIndices.size(); index++) {
            final int spacing = pivotIndices.get(index) - pivotIndices.get(index - 1);
            if (spacing <= 0) {
                return 0.0;
            }
            shortestSpacing = Math.min(shortestSpacing, spacing);
            totalSpacing += spacing;
        }
        final double averageSpacing = totalSpacing / Math.max(1, pivotIndices.size() - 1);
        return clamp(shortestSpacing / Math.max(1.0, averageSpacing), 0.0, 1.0);
    }

    /**
     * 验证得分是否为有限值，并且位于单位区间内。
     *
     * @param fieldName 错误消息的字段名称
     * @param score     验证得分
     */
    private static void validateUnitIntervalScore(final String fieldName, final double score) {
        if (Double.isNaN(score) || Double.isInfinite(score) || score < 0.0 || score > 1.0) {
            throw new IllegalArgumentException(fieldName + " must be in [0.0, 1.0]");
        }
    }

    /**
     * 单度分析运行的快照，包括系列元数据。
     *
     * @param degree          分析程度
     * @param index           评估的 K 线索引（在分析的序列中）
     * @param barCount        用于分析的 K 线数量
     * @param barDuration     用于分析的 K 线持续时间
     * @param historyFitScore K 线跨度与程度的匹配程度（0.0 - 1.0）
     * @param analysis        度级的分析结果
     * @since 0.22.4
     */
    public record DegreeAnalysis(ElliottDegree degree, int index, int barCount, Duration barDuration,
            double historyFitScore, ElliottAnalysisResult analysis) {

        public DegreeAnalysis {
            Objects.requireNonNull(degree, "degree");
            Objects.requireNonNull(analysis, "analysis");
            Objects.requireNonNull(barDuration, "barDuration");
            if (barCount < 0) {
                throw new IllegalArgumentException("barCount must be >= 0");
            }
            validateUnitIntervalScore("historyFitScore", historyFitScore);
        }
    }

    /**
     * 针对基础度场景的交叉度评估。
     *
     * @param scenario          基础度情景
     * @param confidenceScore   基础度情景置信度得分（0.0 - 1.0）
     * @param crossDegreeScore  聚合的兼容性得分
     * @param compositeScore    结合原始置信度、结构优先级和交叉度支持的混合排名分数
     * @param supportingMatches 按支持度排序的最佳匹配快照
     * @param diagnostics       分析中的场景生成诊断
     * @since 0.22.4
     */
    public record BaseScenarioAssessment(ElliottScenario scenario, double confidenceScore, double crossDegreeScore,
            double compositeScore, List<SupportingScenarioMatch> supportingMatches,
            ElliottAnalysisResult.AnalysisDiagnostics diagnostics) {

        public BaseScenarioAssessment(ElliottScenario scenario, double confidenceScore, double crossDegreeScore,
                double compositeScore, List<SupportingScenarioMatch> supportingMatches) {
            this(scenario, confidenceScore, crossDegreeScore, compositeScore, supportingMatches,
                    ElliottAnalysisResult.AnalysisDiagnostics.empty());
        }

        public BaseScenarioAssessment {
            Objects.requireNonNull(scenario, "scenario");
            validateUnitIntervalScore("confidenceScore", confidenceScore);
            validateUnitIntervalScore("crossDegreeScore", crossDegreeScore);
            validateUnitIntervalScore("compositeScore", compositeScore);
            supportingMatches = supportingMatches == null ? List.of() : List.copyOf(supportingMatches);
            diagnostics = diagnostics == null ? ElliottAnalysisResult.AnalysisDiagnostics.empty() : diagnostics;
        }
    }

    /**
     * 基于锚定窗口的基情景评估视图。
     *
     * <p>
     * 这通过调用者提供的序列窗口，增加了基础交叉度评估，包括起始/结束跨度适应性、转折点优势以及波动进展质量。
     *
     * @param baseAssessment      基础情景评估
     * @param windowFitScore      聚合的锚定窗口得分（0.0 - 1.0）
     * @param anchorFitScore      起始/结束锚点对齐得分（0.0 - 1.0）
     * @param pivotDominanceScore 在整个场景的局部波动范围内，枢轴点的主导性为 0.0 至 1.0 之间。
     * @param progressionScore    交替/连续波段进展得分（0.0 - 1.0）
     * @since 0.22.4
     */
    public record WindowScenarioAssessment(BaseScenarioAssessment baseAssessment, double windowFitScore,
            double anchorFitScore, double pivotDominanceScore, double progressionScore) {

        public WindowScenarioAssessment {
            Objects.requireNonNull(baseAssessment, "baseAssessment");
            validateUnitIntervalScore("windowFitScore", windowFitScore);
            validateUnitIntervalScore("anchorFitScore", anchorFitScore);
            validateUnitIntervalScore("pivotDominanceScore", pivotDominanceScore);
            validateUnitIntervalScore("progressionScore", progressionScore);
        }

        /**
         * @return 基础艾略特情景
         * @since 0.22.4
         */
        public ElliottScenario scenario() {
            return baseAssessment.scenario();
        }

        /**
         * @return 基础置信度得分
         * @since 0.22.4
         */
        public double confidenceScore() {
            return baseAssessment.confidenceScore();
        }

        /**
         * @return 交叉度兼容性评分
         * @since 0.22.4
         */
        public double crossDegreeScore() {
            return baseAssessment.crossDegreeScore();
        }

        /**
         * @return 混合基础综合评分
         * @since 0.22.4
         */
        public double compositeScore() {
            return baseAssessment.compositeScore();
        }

        /**
         * @return 结合置信度结构因素和锚定窗口拟合质量的混合结构得分
         * @since 0.22.4
         */
        public double structureScore() {
            final ElliottConfidence confidence = scenario().confidence();
            return average(safeConfidenceScore(confidence.fibonacciScore()),
                    safeConfidenceScore(confidence.timeProportionScore()),
                    safeConfidenceScore(confidence.completenessScore()), anchorFitScore, pivotDominanceScore);
        }

        /**
         * @return 锚定窗口的融合规则质量评分
         * @since 0.22.4
         */
        public double ruleScore() {
            final ElliottConfidence confidence = scenario().confidence();
            return average(safeConfidenceScore(confidence.alternationScore()),
                    safeConfidenceScore(confidence.channelScore()), progressionScore);
        }

        /**
         * @return 间距得分，用于奖励锚定窗口内均匀分布的枢轴间距
         * @since 0.22.4
         */
        public double spacingScore() {
            return average(scenarioSpacingScore(scenario()), anchorFitScore, pivotDominanceScore);
        }

        /**
         * @return 基于基础信心、交叉度支持、综合排名以及完成质量，综合评估交易强度得分
         * @since 0.22.4
         */
        public double strengthScore() {
            return average(confidenceScore(), crossDegreeScore(), compositeScore(),
                    safeConfidenceScore(scenario().confidence().completenessScore()));
        }

        /**
         * @return 基于基础复合指标、强度指标和锚定窗口拟合指标得出的与演示兼容的锚定拟合得分
         * @since 0.22.4
         */
        public double fitScore() {
            return average(compositeScore(), strengthScore(), windowFitScore);
        }

        /**
         * @param startIndex 预期的锚定起始索引
         * @param endIndex   预期锚定结束索引
         * @return 此场景下起始锚点对齐得分
         * @since 0.22.4
         */
        public double startAlignmentScore(final int startIndex, final int endIndex) {
            if (scenario().swings().isEmpty()) {
                return 0.0;
            }
            final double span = Math.max(1.0, endIndex - startIndex);
            return alignmentScore(scenario().swings().getFirst().fromIndex(), startIndex, span);
        }

        /**
         * @param startIndex 预期的锚定起始索引
         * @param endIndex   预期锚定结束索引
         * @return 此情景的结束锚点对齐得分
         * @since 0.22.4
         */
        public double endAlignmentScore(final int startIndex, final int endIndex) {
            if (scenario().swings().isEmpty()) {
                return 0.0;
            }
            final double span = Math.max(1.0, endIndex - startIndex);
            return alignmentScore(scenario().swings().getLast().toIndex(), endIndex, span);
        }

        /**
         * 使用调用方提供的阈值进行通用的锚定窗口接受检查。
         *
         * @param startIndex            预期的锚定起始索引
         * @param endIndex              预期锚定结束索引
         * @param minimumFitScore       最小混合拟合得分
         * @param minimumRuleScore      最低规则质量得分
         * @param minimumStartAlignment 允许的最小起始对齐方式
         * @param minimumEndAlignment   允许的最小结束对齐方式
         * @param maxAnchorDriftBars    任何边缘处允许的最大 K 线漂移量。
         * @return 当情景满足所有提供的阈值时，返回 {@code true}
         * @since 0.22.4
         */
        boolean passesAnchoredWindowAcceptance(final int startIndex, final int endIndex, final double minimumFitScore,
                final double minimumRuleScore, final double minimumStartAlignment, final double minimumEndAlignment,
                final int maxAnchorDriftBars) {
            validateUnitIntervalScore("minimumFitScore", minimumFitScore);
            validateUnitIntervalScore("minimumRuleScore", minimumRuleScore);
            validateUnitIntervalScore("minimumStartAlignment", minimumStartAlignment);
            validateUnitIntervalScore("minimumEndAlignment", minimumEndAlignment);
            if (maxAnchorDriftBars < 0 || scenario().swings().isEmpty()) {
                return false;
            }
            final int startGapBars = Math.abs(scenario().swings().getFirst().fromIndex() - startIndex);
            final int endGapBars = Math.abs(scenario().swings().getLast().toIndex() - endIndex);
            return fitScore() >= minimumFitScore && ruleScore() >= minimumRuleScore
                    && startAlignmentScore(startIndex, endIndex) >= minimumStartAlignment
                    && endAlignmentScore(startIndex, endIndex) >= minimumEndAlignment
                    && startGapBars <= maxAnchorDriftBars && endGapBars <= maxAnchorDriftBars;
        }
    }

    /**
     * 由规范结构搜索选定的一个已完成的历史交易段
     *
     * <p>
     * 这揭示了从系列原生规范搜索中发现的有序的看涨和看跌宏观结构，以便更高层可以在不从外部锚点注册表中重建结构窗口的情况下，呈现完整的历史数据。
     *
     * @param startIndex 包含阶段起始索引
     * @param endIndex   包含性交易结束索引
     * @param bullish    对于看涨的上涨趋势，{@code true} 代表上涨趋势的起始阶段；对于看跌的回调阶段，{@code false}
     *                   代表回调阶段的起始点。
     * @param assessment 本次交易段选择的锚定窗口评估
     * @param accepted   该阶段是否通过了锚定窗口的验收标准
     * @since 0.22.4
     */
    public record HistoricalLegAssessment(int startIndex, int endIndex, boolean bullish,
            WindowScenarioAssessment assessment, boolean accepted) {

        public HistoricalLegAssessment {
            Objects.requireNonNull(assessment, "assessment");
            if (endIndex <= startIndex) {
                throw new IllegalArgumentException("endIndex must be > startIndex");
            }
        }

        /**
         * @return 本次交易的选定情景
         * @since 0.22.4
         */
        public ElliottScenario scenario() {
            return assessment.scenario();
        }

        /**
         * @return 融合腿型拟合得分
         * @since 0.22.4
         */
        public double fitScore() {
            return assessment.fitScore();
        }
    }

    /**
     * 由规范结构搜索选出的一个已完成的看涨加看跌宏观周期。
     *
     * @param bullishLeg 已完成的看涨趋势阶段
     * @param bearishLeg 已完成的下跌修正阶段
     * @since 0.22.4
     */
    public record HistoricalCycleAssessment(HistoricalLegAssessment bullishLeg, HistoricalLegAssessment bearishLeg) {

        public HistoricalCycleAssessment {
            Objects.requireNonNull(bullishLeg, "bullishLeg");
            Objects.requireNonNull(bearishLeg, "bearishLeg");
            if (!bullishLeg.bullish()) {
                throw new IllegalArgumentException("bullishLeg must be bullish");
            }
            if (bearishLeg.bullish()) {
                throw new IllegalArgumentException("bearishLeg must be bearish");
            }
        }
    }

    /**
     * 通过规范的内置搜索功能，发现已完成的历史结构。
     *
     * @param legs   通过规范搜索发现的已确认完成的子任务，包括较低级别的从属子任务。
     * @param cycles 已排序的看涨/看跌宏观周期
     * @since 0.22.4
     */
    public record HistoricalStructureAssessment(List<HistoricalLegAssessment> legs,
            List<HistoricalCycleAssessment> cycles) {

        public HistoricalStructureAssessment {
            legs = legs == null ? List.of() : List.copyOf(legs);
            cycles = cycles == null ? List.of() : List.copyOf(cycles);
        }
    }

    /**
     * 针对实时或开放式窗口的当前阶段拟合。
     *
     * <p>
     * 这是旧版 demo-local
     * 当前波拟合的核心部分。它保留了所选场景、解释后的终端阶段、混合拟合得分、锚定周期起始价格，以及结构和特定阶段的无效价格，这样用户可以在不重新构建这些细节的情况下生成图表或摘要。
     *
     * @param scenario               选定的场景
     * @param currentPhase           当前阶段的解释
     * @param fitScore               混合锚定窗口拟合得分（0.0 - 1.0）
     * @param startPrice             锚定周期起始价
     * @param countLabel             易于理解的海浪计数标签
     * @param invalidationPrice      拟合的结构性无效价格
     * @param phaseInvalidationPrice 适用于特定阶段的无效价格
     * @since 0.22.4
     */
    public record CurrentPhaseAssessment(ElliottScenario scenario, ElliottPhase currentPhase, double fitScore,
            Num startPrice, String countLabel, Num invalidationPrice,
            Num phaseInvalidationPrice) implements Comparable<CurrentPhaseAssessment> {

        public CurrentPhaseAssessment {
            Objects.requireNonNull(scenario, "scenario");
            Objects.requireNonNull(currentPhase, "currentPhase");
            Objects.requireNonNull(startPrice, "startPrice");
            Objects.requireNonNull(countLabel, "countLabel");
            Objects.requireNonNull(phaseInvalidationPrice, "phaseInvalidationPrice");
            validateUnitIntervalScore("fitScore", fitScore);
        }

        @Override
        public int compareTo(final CurrentPhaseAssessment other) {
            return Double.compare(other.fitScore, fitScore);
        }
    }

    /**
     * 根据发现的起始枢轴点，对当前周期候选者进行排名。
     *
     * @param startIndex  锚定周期起始索引
     * @param startPrice  锚定周期起始价
     * @param fit         适用于此起始锚点的选定阶段。
     * @param anchorScore 发现的起始锚点评分（0.0 - 1.0）
     * @param totalScore  锚点、跨度与相位拟合混合后的总候选得分（0.0 - 1.0）
     * @param rationale   人类可理解的候选理由
     * @since 0.22.4
     */
    public record CurrentCycleCandidate(int startIndex, Num startPrice, CurrentPhaseAssessment fit, double anchorScore,
            double totalScore, String rationale) implements Comparable<CurrentCycleCandidate> {

        public CurrentCycleCandidate {
            Objects.requireNonNull(startPrice, "startPrice");
            Objects.requireNonNull(fit, "fit");
            Objects.requireNonNull(rationale, "rationale");
            validateUnitIntervalScore("anchorScore", anchorScore);
            validateUnitIntervalScore("totalScore", totalScore);
        }

        @Override
        public int compareTo(final CurrentCycleCandidate other) {
            final int totalComparison = Double.compare(other.totalScore, totalScore);
            if (totalComparison != 0) {
                return totalComparison;
            }
            final int fitComparison = fit.compareTo(other.fit);
            if (fitComparison != 0) {
                return fitComparison;
            }
            return Integer.compare(startIndex, other.startIndex);
        }
    }

    /**
     * 对开放窗口序列进行当前周期分析。
     *
     * <p>
     * 该分析工具能够从提供的序列中直接发现合理的起始锚点，对实时右边缘的看涨候选指标进行排序，并在完整的候选指标集合中展示首选和备选解释。
     *
     * @param startIndex 通过获胜候选者选定的周期起始索引，或者在没有候选者被接受时，选择最低点作为备选序列。
     * @param primary    如果存在，则采用当前周期的最佳拟合
     * @param alternate  具有不同相位的备用周期拟合，如果存在的话
     * @param candidates 排名候选列表
     * @since 0.22.4
     */
    public record CurrentCycleAssessment(int startIndex, CurrentPhaseAssessment primary,
            CurrentPhaseAssessment alternate, List<CurrentCycleCandidate> candidates) {

        public CurrentCycleAssessment {
            candidates = candidates == null ? List.of() : List.copyOf(candidates);
        }

        /**
         * 返回按排名排序的当前周期候选者，这些候选者被折叠为不同的场景，同时保留每个场景 ID 的首次出现。
         *
         * <p>
         * 这保留了核心中传统的预设显示行为，因此封装程序可以请求“基础情况加上不同的替代方案”，而无需重新实现候选项的去重功能。
         *
         * @param maxCandidates 返回的不同候选者的最大数量
         * @return 按排名顺序排列的不可变独特候选列表
         * @since 0.22.4
         */
        public List<CurrentCycleCandidate> distinctCandidates(final int maxCandidates) {
            if (candidates.isEmpty() || maxCandidates <= 0) {
                return List.of();
            }
            final List<CurrentCycleCandidate> selected = new ArrayList<>(Math.min(maxCandidates, candidates.size()));
            final Set<String> seenScenarioIds = new HashSet<>();
            for (final CurrentCycleCandidate candidate : candidates) {
                final String scenarioId = candidate.fit().scenario().id();
                if (!seenScenarioIds.add(scenarioId)) {
                    continue;
                }
                selected.add(candidate);
                if (selected.size() == maxCandidates) {
                    break;
                }
            }
            return List.copyOf(selected);
        }
    }

    /**
     * 与支持度相匹配的最佳快照。
     *
     * @param degree                支持程度
     * @param scenarioId            支持度中的最佳匹配场景 ID
     * @param scenarioConfidence    对支持性场景的信心程度
     * @param compatibilityScore    基础场景与支持场景之间的兼容性评分（0.0 - 1.0）
     * @param weightedCompatibility 根据支持场景的置信度进行加权兼容性评估（0.0 - 1.0）
     * @param historyFitScore       支持度序列的历史拟合得分（0.0 - 1.0）
     * @since 0.22.4
     */
    public record SupportingScenarioMatch(ElliottDegree degree, String scenarioId, double scenarioConfidence,
            double compatibilityScore, double weightedCompatibility, double historyFitScore) {

        public SupportingScenarioMatch {
            Objects.requireNonNull(degree, "degree");
            Objects.requireNonNull(scenarioId, "scenarioId");
            validateUnitIntervalScore("scenarioConfidence", scenarioConfidence);
            validateUnitIntervalScore("compatibilityScore", compatibilityScore);
            validateUnitIntervalScore("weightedCompatibility", weightedCompatibility);
            validateUnitIntervalScore("historyFitScore", historyFitScore);
        }
    }
}
