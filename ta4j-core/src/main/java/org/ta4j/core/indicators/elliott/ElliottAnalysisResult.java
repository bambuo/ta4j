/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import static org.ta4j.core.num.NaN.NaN;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.ta4j.core.indicators.elliott.confidence.ElliottConfidenceBreakdown;

/**
 * 艾略特波浪分析的结果
 *
 * <p>
 * 由 {@link ElliottWaveAnalysisRunner} 生成，以捕捉给定 K
 * 线索引的分析流程的完整快照。在需要查看原始数据与处理后的数据、情景排名、置信度分解、预测通道以及整体趋势倾向时，可以使用此记录。
 *
 * @param degree               用于分析的 Elliott 度
 * @param index                K 线索引已计算
 * @param rawSwings            原始检测到的波动
 * @param processedSwings      在可选的过滤/压缩和回溯窗口处理之后，用于情景生成的波段
 * @param scenarios            由 {@code processedSwings} 生成的情景集
 * @param confidenceBreakdowns 根据场景 ID 划分的置信度分解
 * @param channel              预测艾略特通道
 * @param trendBias            综合情景趋势偏差
 * @param waveCount            在情景窗口裁剪之前，已确认和临时的波数统计
 * @param diagnostics          此分析的情景生成诊断。
 * @since 0.22.2
 */
public record ElliottAnalysisResult(ElliottDegree degree, int index, List<ElliottSwing> rawSwings,
        List<ElliottSwing> processedSwings, ElliottScenarioSet scenarios,
        Map<String, ElliottConfidenceBreakdown> confidenceBreakdowns, ElliottChannel channel,
        ElliottTrendBias trendBias, WaveCount waveCount, AnalysisDiagnostics diagnostics) {

    /**
     * 为向后兼容的调用者创建一个分析结果，其中诊断信息为空。
     *
     * @since 0.22.4
     */
    public ElliottAnalysisResult(ElliottDegree degree, int index, List<ElliottSwing> rawSwings,
            List<ElliottSwing> processedSwings, ElliottScenarioSet scenarios,
            Map<String, ElliottConfidenceBreakdown> confidenceBreakdowns, ElliottChannel channel,
            ElliottTrendBias trendBias) {
        this(degree, index, rawSwings, processedSwings, scenarios, confidenceBreakdowns, channel, trendBias, null,
                null);
    }

    /**
     * 创建一份分析结果，其中处理后的波形均被确认。
     *
     * @since 0.23.1
     */
    public ElliottAnalysisResult(ElliottDegree degree, int index, List<ElliottSwing> rawSwings,
            List<ElliottSwing> processedSwings, ElliottScenarioSet scenarios,
            Map<String, ElliottConfidenceBreakdown> confidenceBreakdowns, ElliottChannel channel,
            ElliottTrendBias trendBias, AnalysisDiagnostics diagnostics) {
        this(degree, index, rawSwings, processedSwings, scenarios, confidenceBreakdowns, channel, trendBias, null,
                diagnostics);
    }

    /**
     * 规范化可空结果集合，并验证波数快照。
     *
     * @since 0.23.1
     */
    public ElliottAnalysisResult {
        Objects.requireNonNull(degree, "degree");
        rawSwings = rawSwings == null ? List.of() : List.copyOf(rawSwings);
        processedSwings = processedSwings == null ? List.of() : List.copyOf(processedSwings);
        scenarios = scenarios == null ? ElliottScenarioSet.empty(index) : scenarios;
        confidenceBreakdowns = confidenceBreakdowns == null ? Map.of() : Map.copyOf(confidenceBreakdowns);
        channel = channel == null ? new ElliottChannel(NaN, NaN, NaN) : channel;
        trendBias = trendBias == null ? ElliottTrendBias.unknown() : trendBias;
        waveCount = waveCount == null ? WaveCount.confirmed(processedSwings.size()) : waveCount;
        if (waveCount.hasProvisional() && processedSwings.isEmpty()) {
            throw new IllegalArgumentException("a provisional wave requires a processed terminal swing");
        }
        diagnostics = diagnostics == null ? AnalysisDiagnostics.empty() : diagnostics;
    }

    /**
     * @return 已确认且临时处理的波数统计
     * @since 0.23.1
     */
    public WaveCount waveCount() {
        return waveCount;
    }

    /**
     * 如果有人参与了场景生成，则返回由内置运行器附加的形成的终端波段。
     *
     * <p>
     * 返回的波动是窗口化 {@link #processedSwings()} 列表的最终元素。{@link WaveCount#confirmed()}
     * 继续报告在场景窗口裁剪之前的完整确认数量。
     *
     * @return 形成终端波动，或仅用于确认性分析的空白区域
     * @since 0.23.1
     */
    public Optional<ElliottSwing> provisionalTerminalSwing() {
        if (!waveCount.hasProvisional()) {
            return Optional.empty();
        }
        return Optional.of(processedSwings.getLast());
    }

    /**
     * 测试某个场景是否使用了该结果中的形态性终端波动。
     *
     * @param scenario 要检查的情景
     * @return {@code true} 当场景包含临时终止波段时；{@code false} 适用于仅包含已确认数据的场景
     * @since 0.23.1
     */
    public boolean usesProvisionalTerminal(final ElliottScenario scenario) {
        if (scenario == null || scenario.swings().isEmpty()) {
            return false;
        }
        final ElliottSwing scenarioTerminal = scenario.swings().getLast();
        return provisionalTerminalSwing().filter(provisional -> scenarioTerminal.degree() == provisional.degree()
                && scenarioTerminal.toIndex() == provisional.toIndex()
                && scenarioTerminal.toPrice().compareTo(provisional.toPrice()) == 0).isPresent();
    }

    /**
     * 返回特定情景下的置信区间。
     *
     * @param scenario 需要查找的场景
     * @return 置信度分解，如果可用
     * @since 0.22.2
     */
    public Optional<ElliottConfidenceBreakdown> breakdownFor(final ElliottScenario scenario) {
        if (scenario == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(confidenceBreakdowns.get(scenario.id()));
    }

    /**
     * 在场景窗口裁剪之前，统计过滤/压缩后的波形数量，将那些可以安全视为确认波形的波形与仍在形成的可选终端波形分开。
     *
     * <p>
     * 临时终端波对于实时分析和图表制作非常有用，但交易规则可以使用 {@link #confirmed()} 来避免对尚未确认的反转进行交易。
     *
     * @param confirmed   以确认的检测器转折点结束的波浪数量
     * @param provisional 附加的终端波的数量（目前为零或一）
     * @since 0.23.1
     */
    public record WaveCount(int confirmed, int provisional) {

        /**
         * 验证已确认的计数和临时计数。
         *
         * @since 0.23.1
         */
        public WaveCount {
            if (confirmed < 0) {
                throw new IllegalArgumentException("confirmed must be non-negative");
            }
            if (provisional < 0 || provisional > 1) {
                throw new IllegalArgumentException("provisional must be zero or one");
            }
            if ((long) confirmed + provisional > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("total wave count must fit in an int");
            }
        }

        /**
         * 仅包含已确认的波浪数量。
         *
         * @param confirmed 已确认的波段数量
         * @return 仅确认计数
         * @since 0.23.1
         */
        public static WaveCount confirmed(final int confirmed) {
            return new WaveCount(confirmed, 0);
        }

        /**
         * @return 确认的波浪加上可选的形成终端波浪
         * @since 0.23.1
         */
        public int includingProvisional() {
            return confirmed + provisional;
        }

        /**
         * @return 在情景分析中是否包含一个形成的终端波
         * @since 0.23.1
         */
        public boolean hasProvisional() {
            return provisional == 1;
        }
    }

    /**
     * 在一次分析过程中捕获的情景生成诊断信息。
     *
     * @param candidateScenarioCountBeforePrune        修剪前产生的场景
     * @param retainedScenarioCount                    在修剪后仍然保留
     * @param impulseDecompositionBranchCount          探索了脉冲分解的树枝结构
     * @param correctiveDecompositionBranchCount       探索了修正性分解的叶节点结构
     * @param impulseDecompositionPrunedBranchCount    冲动分解的叶枝在完全评分之前被修剪
     * @param correctiveDecompositionPrunedBranchCount 修正性分解，在完全评分之前修剪了叶节点
     * @since 0.22.4
     */
    public record AnalysisDiagnostics(int candidateScenarioCountBeforePrune, int retainedScenarioCount,
            int impulseDecompositionBranchCount, int correctiveDecompositionBranchCount,
            int impulseDecompositionPrunedBranchCount, int correctiveDecompositionPrunedBranchCount) {

        /**
         * 创建经过验证的分析诊断工具
         */
        public AnalysisDiagnostics {
            if (candidateScenarioCountBeforePrune < 0) {
                throw new IllegalArgumentException("candidateScenarioCountBeforePrune must be >= 0");
            }
            if (retainedScenarioCount < 0) {
                throw new IllegalArgumentException("retainedScenarioCount must be >= 0");
            }
            if (impulseDecompositionBranchCount < 0) {
                throw new IllegalArgumentException("impulseDecompositionBranchCount must be >= 0");
            }
            if (correctiveDecompositionBranchCount < 0) {
                throw new IllegalArgumentException("correctiveDecompositionBranchCount must be >= 0");
            }
            if (impulseDecompositionPrunedBranchCount < 0) {
                throw new IllegalArgumentException("impulseDecompositionPrunedBranchCount must be >= 0");
            }
            if (correctiveDecompositionPrunedBranchCount < 0) {
                throw new IllegalArgumentException("correctiveDecompositionPrunedBranchCount must be >= 0");
            }
        }

        /**
         * @return 在修剪之前，已考虑过脉冲分解的叶节点分支
         * @since 0.22.4
         */
        public int totalImpulseDecompositionBranchCount() {
            return impulseDecompositionBranchCount + impulseDecompositionPrunedBranchCount;
        }

        /**
         * @return 在修剪之前，需要考虑修正性分解的叶节点
         * @since 0.22.4
         */
        public int totalCorrectiveDecompositionBranchCount() {
            return correctiveDecompositionBranchCount + correctiveDecompositionPrunedBranchCount;
        }

        /**
         * @return `[0,1]`中的脉冲分解剪枝命中率
         * @since 0.22.4
         */
        public double impulsePruningHitRate() {
            int total = totalImpulseDecompositionBranchCount();
            return total == 0 ? 0.0 : impulseDecompositionPrunedBranchCount / (double) total;
        }

        /**
         * @return 在`[0,1]`中，纠正性分解的命中率
         * @since 0.22.4
         */
        public double correctivePruningHitRate() {
            int total = totalCorrectiveDecompositionBranchCount();
            return total == 0 ? 0.0 : correctiveDecompositionPrunedBranchCount / (double) total;
        }

        /**
         * @return 空诊断信息
         * @since 0.22.4
         */
        public static AnalysisDiagnostics empty() {
            return new AnalysisDiagnostics(0, 0, 0, 0, 0, 0);
        }
    }
}
