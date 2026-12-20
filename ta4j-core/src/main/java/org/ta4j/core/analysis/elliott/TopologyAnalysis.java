/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.util.List;
import java.util.Objects;

/**
 * 一个拓扑评估的不可更改结果。
 *
 * @param status               明确的结果；并非强制性的计数
 * @param direction            {@link TopologyStatus#COMPLETE}
 *                             的唯一候选项的方向，{@link TopologyStatus#FORMING}
 *                             的构成后缀的方向，其他情况为 {@code null}
 * @param candidates           有界候选列表；仅适用于 {@link TopologyStatus#COMPLETE} 和
 *                             {@link TopologyStatus#AMBIGUOUS} 时为空。
 * @param explanation          描述为何达到该状态的确定性人类可读原因。
 * @param formingStartBarIndex 在已报告的构成后缀中出现的第一个转向 K 线，或者当结果不是
 *                             {@link TopologyStatus#FORMING} 时，为 {@code -1}
 * @param formingEndBarIndex   在已报告的构成后缀中的最后一个转向 K 线，或者当结果不是
 *                             {@link TopologyStatus#FORMING} 时，为 {@code -1}
 */
record TopologyAnalysis(TopologyStatus status, WaveDirection direction, List<TopologyCandidate> candidates,
        String explanation, int formingStartBarIndex, int formingEndBarIndex) {

    private static final int MAX_CANDIDATES = 64;

    TopologyAnalysis {
        Objects.requireNonNull(status, "status");
        candidates = candidates == null ? List.of() : List.copyOf(candidates);
        Objects.requireNonNull(explanation, "explanation");
        validateCandidateCount(status, candidates.size());
        validateDirection(status, direction, status == TopologyStatus.COMPLETE ? candidates.get(0).direction() : null);
        if (status == TopologyStatus.FORMING) {
            if (formingStartBarIndex < 0 || formingEndBarIndex < formingStartBarIndex) {
                throw new IllegalArgumentException("FORMING requires an ordered pivot range");
            }
        } else if (formingStartBarIndex != -1 || formingEndBarIndex != -1) {
            throw new IllegalArgumentException("only FORMING may carry a pivot range");
        }
    }

    static void validateCandidateCount(final TopologyStatus status, final int count) {
        if (count > MAX_CANDIDATES) {
            throw new IllegalArgumentException("candidate bound exceeded: " + count);
        }
        if (status == TopologyStatus.COMPLETE && count != 1) {
            throw new IllegalArgumentException("COMPLETE requires exactly one candidate");
        }
        if (status == TopologyStatus.AMBIGUOUS && count < 2) {
            throw new IllegalArgumentException("AMBIGUOUS requires at least two tied candidates");
        }
        if (status != TopologyStatus.COMPLETE && status != TopologyStatus.AMBIGUOUS && count != 0) {
            throw new IllegalArgumentException(status + " cannot carry candidates");
        }
    }

    static void validateDirection(final TopologyStatus status, final WaveDirection direction,
            final WaveDirection candidateDirection) {
        if (status == TopologyStatus.COMPLETE) {
            if (direction == null || direction != candidateDirection) {
                throw new IllegalArgumentException("COMPLETE direction must match its candidate");
            }
        } else if (status == TopologyStatus.FORMING) {
            Objects.requireNonNull(direction, "FORMING direction");
        } else if (direction != null) {
            throw new IllegalArgumentException(status + " cannot carry a direction");
        }
    }

    static TopologyAnalysis insufficientHistory(final String explanation) {
        return new TopologyAnalysis(TopologyStatus.INSUFFICIENT_HISTORY, null, List.of(), explanation, -1, -1);
    }

    static TopologyAnalysis noMatch(final String explanation) {
        return new TopologyAnalysis(TopologyStatus.NO_MATCH, null, List.of(), explanation, -1, -1);
    }

    static TopologyAnalysis forming(final WaveDirection direction, final int startBarIndex, final int endBarIndex,
            final String explanation) {
        return new TopologyAnalysis(TopologyStatus.FORMING, direction, List.of(), explanation, startBarIndex,
                endBarIndex);
    }

    static TopologyAnalysis invalidated(final String explanation) {
        return new TopologyAnalysis(TopologyStatus.INVALIDATED, null, List.of(), explanation, -1, -1);
    }
}
