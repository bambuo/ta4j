/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.wyckoff;

import java.util.Objects;

/**
 * 描述了该 K 线对应的 Wyckoff 阶段。
 *
 * @param cycleType        更广泛的 Wyckoff 周期（积累或分配）
 * @param phaseType        Wyckoff 阶段字母标识 (A-E)
 * @param confidence       {@code 0.0} 和 {@code 1.0} 之间的置信度得分
 * @param latestEventIndex 支持推理的最新结构事件的索引，如果无则使用 {@code -1}
 *
 * @since 0.22.3
 */
public record WyckoffPhase(WyckoffCycleType cycleType, WyckoffPhaseType phaseType, double confidence,
        int latestEventIndex) {

    /**
     * 描述一个不确定阶段的常量，其置信度为零。
     *
     * <p>
     * {@link WyckoffPhaseType#PHASE_A} 被用作占位符，因为 {@link WyckoffPhaseType}
     * 没有定义明确的未知值。
     */
    public static final WyckoffPhase UNKNOWN = new WyckoffPhase(WyckoffCycleType.UNKNOWN, WyckoffPhaseType.PHASE_A, 0.0,
            -1);

    /**
     * 验证记录不变性。
     *
     * @throws IllegalArgumentException 如果置信度等于 NaN、无穷大，或者超过 {@code [0.0, 1.0]}
     * @throws NullPointerException     如果周期或阶段为 {@code null}
     */
    public WyckoffPhase {
        cycleType = Objects.requireNonNull(cycleType, "cycleType");
        phaseType = Objects.requireNonNull(phaseType, "phaseType");
        if (!Double.isFinite(confidence) || confidence < 0.0 || confidence > 1.0) {
            throw new IllegalArgumentException("confidence must be finite and between 0.0 and 1.0");
        }
    }

    /**
     * 根据提供的置信度值返回一个新的阶段。
     *
     * @param confidenceValue 应用的信心。
     * @return 一个具有更新后的置信度的副本
     * @since 0.22.3
     */
    public WyckoffPhase withConfidence(double confidenceValue) {
        return new WyckoffPhase(cycleType, phaseType, confidenceValue, latestEventIndex);
    }

    /**
     * 返回一个新的阶段，记录所提供的最后一个事件索引。
     *
     * @param eventIndex 最新结构性事件的索引
     * @return 一个指向所提供的事件索引的副本。
     * @since 0.22.3
     */
    public WyckoffPhase withLatestEventIndex(int eventIndex) {
        return new WyckoffPhase(cycleType, phaseType, confidence, eventIndex);
    }
}
