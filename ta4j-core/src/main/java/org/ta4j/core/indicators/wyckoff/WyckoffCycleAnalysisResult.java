/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.wyckoff;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.ta4j.core.num.Num;

/**
 * 通过在一个或多个级别或配置中运行 Wyckoff 周期分析得出的结果。
 *
 * <p>
 * 由 {@link WyckoffCycleAnalysisRunner} 生成。结果中每个请求的度数对应一个分析快照。
 *
 * @param baseDegreeOffset 驱动推荐访问模式（通常表示为 {@code 0}）的度偏移
 * @param analyses         按等级进行的分析快照（包括基础数据）。
 * @param notes            人类可读的注释（省略的度数等）
 * @since 0.22.3
 */
public record WyckoffCycleAnalysisResult(int baseDegreeOffset, List<DegreeAnalysis> analyses, List<String> notes) {

    public WyckoffCycleAnalysisResult {
        analyses = analyses == null ? List.of() : List.copyOf(analyses);
        notes = notes == null ? List.of() : List.copyOf(notes);
    }

    /**
     * 返回给定度差的分析快照。
     *
     * @param degreeOffset 要查询的度数偏移
     * @return 匹配分析快照，如果存在
     * @since 0.22.3
     */
    public Optional<DegreeAnalysis> analysisFor(final int degreeOffset) {
        for (final DegreeAnalysis analysis : analyses) {
            if (analysis != null && analysis.degreeOffset() == degreeOffset) {
                return Optional.of(analysis);
            }
        }
        return Optional.empty();
    }

    /**
     * @return 如果存在，则显示基础度分析快照。
     * @since 0.22.3
     */
    public Optional<DegreeAnalysis> baseAnalysis() {
        return analysisFor(baseDegreeOffset);
    }

    /**
     * 单度分析运行的快照，包括系列元数据。
     *
     * @param degreeOffset  分析程度偏移
     * @param barCount      用于分析的 K 线数量
     * @param barDuration   用于分析的 K 线持续时间
     * @param configuration 应用于此级别的配置
     * @param cycleSnapshot 计算周期快照
     * @since 0.22.3
     */
    public record DegreeAnalysis(int degreeOffset, int barCount, Duration barDuration,
            DegreeConfiguration configuration, CycleSnapshot cycleSnapshot) {

        public DegreeAnalysis {
            Objects.requireNonNull(barDuration, "barDuration");
            Objects.requireNonNull(configuration, "configuration");
            Objects.requireNonNull(cycleSnapshot, "cycleSnapshot");
            if (barCount < 0) {
                throw new IllegalArgumentException("barCount must be >= 0");
            }
        }
    }

    /**
     * 用于单周期分析的标准化配置。
     *
     * @param precedingSwingBars    Swing 点之前的 K 线
     * @param followingSwingBars    Swing 点之后的 K 线
     * @param allowedEqualSwingBars 在波段检测中允许存在的相等 K 线的数量
     * @param volumeShortWindow     短期成交量 SMA 窗口
     * @param volumeLongWindow      长期成交量 SMA 窗口
     * @param breakoutTolerance     应用于区间边界的突破容忍度。
     * @param retestTolerance       应用于区间边界的重新测试容忍度
     * @param climaxThreshold       超过该比例的数据量被视为高潮期
     * @param dryUpThreshold        将低于此比例的成交量视为正在减少
     * @since 0.22.3
     */
    public record DegreeConfiguration(int precedingSwingBars, int followingSwingBars, int allowedEqualSwingBars,
            int volumeShortWindow, int volumeLongWindow, Num breakoutTolerance, Num retestTolerance,
            Num climaxThreshold, Num dryUpThreshold) {

        public DegreeConfiguration {
            Objects.requireNonNull(breakoutTolerance, "breakoutTolerance");
            Objects.requireNonNull(retestTolerance, "retestTolerance");
            Objects.requireNonNull(climaxThreshold, "climaxThreshold");
            Objects.requireNonNull(dryUpThreshold, "dryUpThreshold");
        }
    }

    /**
     * 阶段转变的总结以及推断出的最新状态。
     *
     * @param startIndex          首次分析的索引（预热后）
     * @param endIndex            上次分析的索引
     * @param unstableBars        为配置好的指标准备的预热数据
     * @param finalPhase          推断阶段在 {@code endIndex}
     * @param tradingRangeLow     {@code endIndex} 处的交易范围较低
     * @param tradingRangeHigh    交易区间最高价在 {@code endIndex}
     * @param lastTransitionIndex {@code endIndex} 处的最后一个相变索引
     * @param transitions         检测到的相变列表
     * @since 0.22.3
     */
    public record CycleSnapshot(int startIndex, int endIndex, int unstableBars, WyckoffPhase finalPhase,
            Num tradingRangeLow, Num tradingRangeHigh, int lastTransitionIndex, List<PhaseTransition> transitions) {

        public CycleSnapshot {
            Objects.requireNonNull(finalPhase, "finalPhase");
            Objects.requireNonNull(tradingRangeLow, "tradingRangeLow");
            Objects.requireNonNull(tradingRangeHigh, "tradingRangeHigh");
            transitions = transitions == null ? List.of() : List.copyOf(transitions);
        }
    }

    /**
     * 捕获在分析过程中检测到的单一相变。
     *
     * @param index            观察到转换发生的 K 线索引
     * @param phase            推断阶段在 {@code index}
     * @param tradingRangeLow  {@code index} 处的交易范围较低
     * @param tradingRangeHigh 交易区间最高价在 {@code index}
     * @since 0.22.3
     */
    public record PhaseTransition(int index, WyckoffPhase phase, Num tradingRangeLow, Num tradingRangeHigh) {

        public PhaseTransition {
            Objects.requireNonNull(phase, "phase");
            Objects.requireNonNull(tradingRangeLow, "tradingRangeLow");
            Objects.requireNonNull(tradingRangeHigh, "tradingRangeHigh");
        }
    }
}
