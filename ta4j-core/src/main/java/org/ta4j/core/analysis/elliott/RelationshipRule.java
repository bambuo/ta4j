/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import org.ta4j.core.BarSeries;

/**
 * 在拓扑候选者上有一个可独立选择的关系规则。
 *
 * <p>
 * 规则从不改变，拓扑提取也是如此；它们只观察一个候选对象，并返回结构化证据，因此每个前提都可以单独分离出来。
 */
interface RelationshipRule {

    /**
     * @return 在证据账本和报告中使用的稳定规则标识符。
     */
    String id();

    /**
     * 针对一个完整的拓扑候选项对这条规则进行评估。
     *
     * @param candidate 需要观察的对象；规则必须是其纯函数
     * @return 具有明确状态和理由的结构化证据
     */
    RuleEvidence evaluate(TopologyCandidate candidate);

    /**
     * 该规则将针对其 pivots
     * 被观测到的系列中的一个候选者进行评估。如动量指标等绑定于系列范围的规则必须覆盖此规则，并通过系列来指定其状态；默认情况下，这些规则由
     * {@link #evaluate(TopologyCandidate)} 管理。
     *
     * @param candidate 需要观察的候选对象
     * @param series    评估的系列，即候选者所提取的系列。
     * @return 具有明确状态和理由的结构化证据
     */
    default RuleEvidence evaluate(final TopologyCandidate candidate, final BarSeries series) {
        return evaluate(candidate);
    }
}
