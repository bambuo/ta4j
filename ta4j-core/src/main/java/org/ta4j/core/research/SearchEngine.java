/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.research;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 内部合同，用于候选项提案引擎。
 *
 * <p>
 * 该流程严格按批处理周期驱动每个引擎：它请求一个不超过剩余预算的提案批量，评估每个提案，并通过
 * {@link #observe(int, String, EvaluatedCandidate)} 报告每个结果，然后再请求下一个批量。 引擎通过设置
 * {@link ParameterResearch.TerminationReason} 来终止；{@code null} 原因与空批次由管道处理。
 * </p>
 *
 * <p>
 * 基础类还会跟踪运行过程中的每一个不同的规范提案，这样引擎就可以避免提出已见过的候选项，而处理流程即使在引擎继续提出已见过的候选项而不是返回空结果集时，也能检测到搜索空间已用尽。
 * </p>
 */
abstract class SearchEngine {

    /**
     * 任何单一队列在一项提案周期（即一个网格批次、一个生成或一群）中实现的实际上限：超过此上限的队列规模在计划制定阶段将被拒绝，而由预算驱动的批次则被限制在此上限内。因此，在第一次评估之前，任何提案都无法预先分配无限量的资源。
     */
    static final int MAX_COHORT_SIZE = 65536;

    private final List<DomainSpec> specs;
    private final long totalSpace;
    private final Set<String> proposedIds = new HashSet<>();
    private ParameterResearch.TerminationReason terminationReason;
    private int iterationsCompleted;

    SearchEngine(List<DomainSpec> specs) {
        this.specs = List.copyOf(specs);
        long space = 1L;
        for (DomainSpec spec : specs) {
            space = saturatedMultiply(space, spec.cardinality());
        }
        totalSpace = space;
    }

    /**
     * 提出了多达 {@code maxNew} 的候选项，这些候选项在本轮中尚未被看到。
     *
     * @param maxNew 用于唯一评估的剩余预算
     * @return 提案批次，在引擎终止时可能为空
     */
    abstract List<ParameterResearch.ParameterSet> propose(int maxNew);

    /**
     * 将评估或缓存后的结果反馈给引擎。
     *
     * <p>
     * {@code rawId} 是引擎在原始提案的 {@link ParameterResearch.ParameterSet#stableId()}
     * 基础上提出的身份确认，而 {@code evaluated}
     * 可能包含不同的、标准化的身份：管道在标准化的身份空间中保持运行级记账（缓存和排行榜），因此修复后的提案会通过其规范值进行去重。但是，引擎必须遵循它们实际提出的身份，否则它们的内部记账（基因组、批次）将无法与提案的评估结果相匹配。
     * {@code occurrence} 是最近一次 {@link #propose(int)} 调用中返回批次内提案的零基位置：在批次中，那些提出同一个原始
     * ID
     * 的多个出现的引擎（将两个粒子投影到同一个网格点），必须为每个结果分配其对应的出现次数，因为状态化的规范化器或验证器可能会拒绝其中一个出现，而不是另一个。
     * </p>
     *
     * @param occurrence 该提案在其批次中的零基位置
     * @param rawId      用于引擎内部查找的原始提案标识
     * @param evaluated  评估过的候选项
     */
    abstract void observe(int occurrence, String rawId, ParameterResearch.EvaluatedCandidate evaluated);

    /**
     * 如果引擎最近观察到的批次尚未完成，则完成该批次的处理。 引擎通常会在下一个 {@link #propose(int)}
     * 调用的开始阶段完成上一批的处理，但在批次之间的运行停止时，管道会直接调用此操作，因此最后的评估仍然会反映在迭代和停滞的日志记录中。
     * 实现必须具有幂等性：在没有待处理的批次时调用此函数应不产生任何操作。
     */
    abstract void finalizeObserved();

    /**
     * @return 终止原因，或者当引擎仍然能够提出时，使用 {@code null}
     */
    final ParameterResearch.TerminationReason terminationReason() {
        return terminationReason;
    }

    /**
     * @return 已完成的引擎迭代次数（网格搜索为 0）
     */
    final int iterationsCompleted() {
        return iterationsCompleted;
    }

    /**
     * @return 引擎领域规格
     */
    final List<DomainSpec> specs() {
        return specs;
    }

    /**
     * @return 在已声明的搜索空间中，规范候选项的总数（当饱和时，{@link Long#MAX_VALUE}）
     */
    final long totalSpace() {
        return totalSpace;
    }

    /**
     * @return {@code true} 当已至少提出一次声明中的每个标准候选方案时，进一步的提案将无法产生新的评估结果
     */
    final boolean exhausted() {
        return proposedIds.size() >= totalSpace;
    }

    /**
     * @param canonicalId 规范候选项 ID
     * @return {@code true} 当本次运行中已经提出了标准候选方案时
     */
    final boolean proposed(String canonicalId) {
        return proposedIds.contains(canonicalId);
    }

    /**
     * 为每个维度生成一个值索引的规范 ID，无需注册提案。
     *
     * @param indices 每个维度一个索引
     * @return 规范 ID
     */
    final String canonicalId(int[] indices) {
        StringBuilder id = new StringBuilder();
        for (int i = 0; i < specs.size(); i++) {
            if (i > 0) {
                id.append('|');
            }
            id.append(ParameterResearch.canonicalToken(specs.get(i).name(), specs.get(i).valueAt(indices[i])));
        }
        return id.toString();
    }

    /**
     * 记录终端原因。最先记录的原因优先。
     *
     * @param reason 终止原因
     */
    final void terminate(ParameterResearch.TerminationReason reason) {
        if (terminationReason == null) {
            terminationReason = reason;
        }
    }

    /**
     * 记录一个已完成的迭代。
     */
    final void completeIteration() {
        iterationsCompleted++;
    }

    /**
     * @return {@code true} 当此引擎保留每个提案的规范 ID，以便去重和计数完毕时
     */
    protected boolean tracksProposals() {
        return true;
    }

    /**
     * 根据每个维度的一个标准值索引构建原始提案，并在引擎跟踪提案时将其登记为已提出的提案。
     *
     * @param indices 每个维度一个索引
     * @return 提案
     */
    final ParameterResearch.ParameterSet parameterSet(int[] indices) {
        List<ParameterResearch.ParameterValue> values = new ArrayList<>(specs.size());
        for (int i = 0; i < specs.size(); i++) {
            DomainSpec spec = specs.get(i);
            values.add(new ParameterResearch.ParameterValue(spec.name(), spec.valueAt(indices[i]), false, ""));
        }
        ParameterResearch.ParameterSet set = new ParameterResearch.ParameterSet(values);
        if (tracksProposals()) {
            proposedIds.add(set.stableId());
        }
        return set;
    }

    private static long saturatedMultiply(long a, long b) {
        if (a != 0 && b > Long.MAX_VALUE / a) {
            return Long.MAX_VALUE;
        }
        return a * b;
    }
}
