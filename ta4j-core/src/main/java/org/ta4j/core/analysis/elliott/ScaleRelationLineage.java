/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * 跟踪观测值之间的活跃关系边，并在某个边出现、版本发生变化或不再活跃时发出不可更改的 {@link ScaleRelation.Event} 信号。
 *
 * <p>
 * 没有任何内容会被重写：经过修订的边缘会保留其关键部分并生成新版本，而已终止的边缘则会保留其最后版本。终止边缘的原因将区分于那些被修订、无效或退役的父级边缘，以及那些被撤下的子级边缘，以及那些仅停止列出该边缘的保留边缘上限。
 * 父母的消失并不能消除孩子的证据；孩子自己的证据和候选者不会受到这一类别的影响。
 */
final class ScaleRelationLineage {

    private final Map<String, ScaleRelation.Edge> active = new TreeMap<>();
    private final Map<String, String> parentSlotByEdgeKey = new TreeMap<>();

    /**
     * 父候选项的存在键。两个刻度可能会显示相同的位置，因此仅通过候选项键无法确定刻度的父级。
     *
     * @param scale        父级比例名称
     * @param candidateKey 父候选键
     * @return 复合键
     */
    static String parentRef(final String scale, final String candidateKey) {
        return scale + "|" + candidateKey;
    }

    private static String parentRef(final ScaleRelation.Edge edge) {
        return parentRef(edge.parentScale(), edge.parentCandidateKey());
    }

    /**
     * 提取层对当前观测结果的理解。
     *
     * @param currentParentSlots   当前存在的每个父候选片段，以 {@link #parentRef(String, String)}
     *                             为键
     * @param invalidatedScales    那些拓扑分析显示在此观察点存在明确无效的父级尺度
     * @param omittedEdgeKeys      由 cap 生成的边缘密钥，但被丢弃。
     * @param childEvidencePresent 是否所有存储的边缘子枢轴在子磁带上仍然保持确认状态，未发生变化
     */
    record Observation(Map<String, String> currentParentSlots, Set<String> invalidatedScales,
            Set<String> omittedEdgeKeys, Predicate<ScaleRelation.Edge> childEvidencePresent) {
        Observation {
            Objects.requireNonNull(currentParentSlots, "currentParentSlots");
            Objects.requireNonNull(invalidatedScales, "invalidatedScales");
            Objects.requireNonNull(omittedEdgeKeys, "omittedEdgeKeys");
            Objects.requireNonNull(childEvidencePresent, "childEvidencePresent");
        }
    }

    /**
     * 将一项观察结果纳入谱系中。
     *
     * @param asOfIndex   观察 K 线索引
     * @param retained    当前活跃的边界，在上限之后
     * @param observation 用于解释消失情况的上下文
     * @return 事件按确定性顺序进行：先按键结束边缘事件，然后按键结束活动边缘事件。
     */
    List<ScaleRelation.Event> advance(final int asOfIndex, final List<ScaleRelation.Edge> retained,
            final Observation observation) {
        final Map<String, ScaleRelation.Edge> next = new TreeMap<>();
        for (final ScaleRelation.Edge edge : retained) {
            next.put(edge.key(), edge);
        }
        final List<ScaleRelation.Event> events = new ArrayList<>();
        for (final Map.Entry<String, ScaleRelation.Edge> entry : active.entrySet()) {
            if (!next.containsKey(entry.getKey())) {
                final ScaleRelation.Edge ended = entry.getValue();
                events.add(new ScaleRelation.Event(asOfIndex, ScaleRelation.Lifecycle.ENDED,
                        endReason(ended, observation), ended));
            }
        }
        for (final Map.Entry<String, ScaleRelation.Edge> entry : next.entrySet()) {
            final ScaleRelation.Edge previous = active.get(entry.getKey());
            final ScaleRelation.Edge edge = entry.getValue();
            if (previous == null) {
                events.add(new ScaleRelation.Event(asOfIndex, ScaleRelation.Lifecycle.ACTIVE,
                        ScaleRelation.Reason.OBSERVED, edge));
            } else if (!previous.version().equals(edge.version())) {
                events.add(new ScaleRelation.Event(asOfIndex, ScaleRelation.Lifecycle.ACTIVE,
                        ScaleRelation.Reason.REVISED, edge));
            }
        }
        for (final ScaleRelation.Event event : events) {
            if (event.lifecycle() == ScaleRelation.Lifecycle.ENDED) {
                parentSlotByEdgeKey.remove(event.edge().key());
            }
        }
        for (final ScaleRelation.Edge edge : next.values()) {
            final String slot = observation.currentParentSlots().get(parentRef(edge));
            if (slot != null) {
                parentSlotByEdgeKey.put(edge.key(), slot);
            }
        }
        active.clear();
        active.putAll(next);
        return List.copyOf(events);
    }

    /** @return 最后一次观测后仍处于活跃状态的边数量 */
    int activeCount() {
        return active.size();
    }

    private ScaleRelation.Reason endReason(final ScaleRelation.Edge ended, final Observation observation) {
        if (observation.currentParentSlots().containsKey(parentRef(ended))) {
            if (observation.omittedEdgeKeys().contains(ended.key())) {
                return ScaleRelation.Reason.CAP_RETIRED;
            }
            return observation.childEvidencePresent().test(ended) ? ScaleRelation.Reason.SUPERSEDED
                    : ScaleRelation.Reason.CHILD_WITHDRAWN;
        }
        if (observation.invalidatedScales().contains(ended.parentScale())) {
            return ScaleRelation.Reason.PARENT_INVALIDATED;
        }
        final String slot = parentSlotByEdgeKey.get(ended.key());
        if (slot != null && observation.currentParentSlots().containsValue(slot)) {
            return ScaleRelation.Reason.PARENT_REVISED;
        }
        return ScaleRelation.Reason.PARENT_RETIRED;
    }
}
