/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott.walkforward;

import org.ta4j.core.num.Num;

/**
 * 艾略特情景评估的固定期限实现结果。
 *
 * @param eventOutcome         事件排序结果
 * @param phaseProgression     粗略阶段进展的代理
 * @param realizedReturn       决策时的预期收益率与结束时的预期收益率
 * @param reachedPrimaryTarget 无论主要目标是否在预期时间内实现。
 * @param breachedInvalidation 在水平线处是否突破无效状态
 * @since 0.22.4
 */
public record ElliottWaveOutcome(EventOutcome eventOutcome, PhaseProgression phaseProgression, Num realizedReturn,
        boolean reachedPrimaryTarget, boolean breachedInvalidation) {

    /**
     * 固定期限评估的事件排序结果。
     *
     * @since 0.22.4
     */
    public enum EventOutcome {
        TARGET_FIRST, INVALIDATION_FIRST, NEITHER
    }

    /**
     * 粗相位进展代理。
     *
     * @since 0.22.4
     */
    public enum PhaseProgression {
        ADVANCING, STALLED, REVERSING, UNKNOWN
    }
}
