/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.research;

import java.util.ArrayList;
import java.util.List;

/**
 * 确定性笛卡尔积搜索。
 *
 * <p>
 * 将声明的域空间进行迭代处理，作为里程计：第一个声明的域是最外层的（变化最慢），最后一个声明的域是最内层的（变化最快）。因此，迭代顺序与草案研究工作流中的
 * {@code collectCombinations} 顺序相同。引擎仅在提出每一种组合时才会报告
 * {@code SEARCH_SPACE_EXHAUSTED}。
 * </p>
 */
final class GridSearchEngine extends SearchEngine {

    // 批量上限：参见 SearchEngine.MAX_COHORT_SIZE。

    private final int[] indices;
    private long emitted;

    GridSearchEngine(List<DomainSpec> specs) {
        super(specs);
        indices = new int[specs.size()];
    }

    @Override
    List<ParameterResearch.ParameterSet> propose(int maxNew) {
        long totalSpace = totalSpace();
        if (emitted >= totalSpace) {
            terminate(ParameterResearch.TerminationReason.SEARCH_SPACE_EXHAUSTED);
            return List.of();
        }
        int batchSize = (int) Math.min(Math.min(maxNew, MAX_COHORT_SIZE), totalSpace - emitted);
        List<ParameterResearch.ParameterSet> batch = new ArrayList<>(batchSize);
        for (int i = 0; i < batchSize; i++) {
            batch.add(parameterSet(indices));
            advance();
            emitted++;
        }
        if (emitted >= totalSpace) {
            terminate(ParameterResearch.TerminationReason.SEARCH_SPACE_EXHAUSTED);
        }
        return batch;
    }

    @Override
    void observe(int occurrence, String rawId, ParameterResearch.EvaluatedCandidate evaluated) {
        // 网格搜索在批次之间是无状态的。
    }

    @Override
    protected boolean tracksProposals() {
        // 里程表从不重复访问某个组合，而消耗则通过发出的计数器来追踪，因此保留每一个提议的 ID
        // 只会浪费内存——当规范化器或验证器拒绝所有内容时，这种情况尤为明显，而且预算也永远不会减少。
        return false;
    }

    @Override
    void finalizeObserved() {
        // 网格搜索不保留批次之间的迭代状态。
    }

    private void advance() {
        for (int i = indices.length - 1; i >= 0; i--) {
            indices[i]++;
            if (indices[i] < specs().get(i).cardinality()) {
                return;
            }
            indices[i] = 0;
        }
    }
}
