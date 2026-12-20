/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

/**
 * 实验性拓扑识别的明确结果。
 *
 * <p>
 * 所有状态都是一流的分析结果：引擎不会强制进行计数，{@code NO_MATCH} 和 {@code AMBIGUOUS} 都是有效的答案。
 */
enum TopologyStatus {

    /** 尝试所要求的语法时，确认的枢轴点数量不足。 */
    INSUFFICIENT_HISTORY,

    /** 有足够的历史数据，但没有任何候选指标满足语法要求。 */
    NO_MATCH,

    /** 该语法的部分前缀存在，但不完整。 */
    FORMING,

    /** 恰好有一个候选者符合在平局政策下的语法规则。 */
    COMPLETE,

    /** 受限制的候选指标在约束政策下仍然受到实质性约束。 */
    AMBIGUOUS,

    /** 之前已完成的架构被后续的确认枢轴点所破坏。 */
    INVALIDATED
}
