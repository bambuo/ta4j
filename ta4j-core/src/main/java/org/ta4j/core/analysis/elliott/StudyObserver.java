/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;

/**
 * 用于每 K 线研究的包级私有流式 sink。
 *
 * <p>
 * {@link StudyRunner} 在部分周期 K 线分析和研究模式下，每次评估时都会调用一次观察者，这一操作发生在 K
 * 线被分类之后，并且在该结果被整合到该模式的指标之前。 观察员只是只读的见证者：他们接收精确的分析，并负责审查所消耗的指标，绝无法修改报告内容。
 * 回调会以确定的顺序在评估线程中返回，因此将每个观测值流式传输到磁盘的观察者无需在内存中保留成员时间栏。
 * </p>
 *
 * @since 0.25.1
 */
interface StudyObserver {

    /**
     * 接收到一个内核语法观测值。
     *
     * @param scope             记录 K 线的研究部分和模式
     * @param partition         锁定分区的名称。
     * @param recordedIndex     源坐标中的 K 线索引
     * @param asOfEnd           评估后的 K 线的结束时间
     * @param visiblePivots     从当前 K 线开始，已确认的枢轴点可见；在源坐标系统中。
     * @param analysis          拓扑分析已纳入指标中，候选位置以源坐标为准
     * @param candidateEvidence 每个分析候选者对应的活跃规则证据，按候选者顺序排列；仅用于拓扑模式的内部列表为空
     */
    void topology(Scope scope, String partition, int recordedIndex, Instant asOfEnd, List<ConfirmedPivot> visiblePivots,
            TopologyAnalysis analysis, List<List<RuleEvidence>> candidateEvidence);

    /**
     * 接收到一个替代语法或变点基线观测值。
     *
     * @param scope         记录 K 线的研究部分和模式
     * @param partition     锁定分区的名称。
     * @param recordedIndex 源坐标中的 K 线索引
     * @param asOfEnd       评估后的 K 线的结束时间
     * @param visiblePivots 已确认的转折点在当前 K 线中可见；对于无转折点的变化点，则显示为空。
     * @param outcome       记录的结果（{@code complete}、{@code ambiguous}、{@code forming}、{@code no-match}
     *                      或 {@code insufficient-history}）
     * @param labels        在结果后面添加或更改标签
     */
    void alternative(Scope scope, String partition, int recordedIndex, Instant asOfEnd,
            List<ConfirmedPivot> visiblePivots, String outcome, Set<String> labels);

    /**
     * 宣布刚刚生成的磁带中的一个空集合成员即将为某个分区重新播放，在该磁带的任何观测结果之前。
     *
     * <p>
     * 成员序列的基准点重置为索引零；将 {@code sourceOffset} 加到成员索引上，以获得观测报告所报告的源坐标。磁带在分区的最后一根 K
     * 线结束，因此，标记观测结果未来的观察者永远无法读取超出该分区的信息。默认情况下，该公告被忽略。
     * </p>
     *
     * @param nullBlockLength 空块长度
     * @param nullMemberIndex 空集合成员索引
     * @param partition       磁带所属的锁定分区名称
     * @param sourceOffset    成员的第一根 K 线的来源索引
     * @param member          成员的原因前缀磁带
     * @since 0.27.1
     */
    default void nullTape(final int nullBlockLength, final int nullMemberIndex, final String partition,
            final int sourceOffset, final BarSeries member) {
        // 默认情况下无基于磁带感知的观察者
    }

    /**
     * 在 {@link #topology} 观测值记录之前，立即收到空集合成员的价格 K 线数据。空成员是重新生成的重采样磁带，其价格在数据集中不存在；
     * 那些能够生成空成员追踪的观察者，可以将它们与观察结果一起保存。默认情况下，会忽略 bar。
     *
     * @param scope         即将记录 K 线的研究部分和模式。
     * @param partition     锁定分区的名称。
     * @param recordedIndex 源坐标中的 K 线索引
     * @param bar           在 {@code recordedIndex} 处评估的成员 K 线
     * @since 0.27.1
     */
    default void nullBar(Scope scope, String partition, int recordedIndex, Bar bar) {
        // 真实数据的观察者对成员价格没有用处
    }

    /**
     * 记录观察结果的观察模式身份。
     *
     * @param section         报告部分（{@code h1}、{@code h2}、{@code competing}、{@code robustness}
     *                        或 {@code null}）
     * @param mode            报告模式名称
     * @param grammar         评估的语法名称
     * @param activeRules     评估顺序中的活跃关系规则 ID
     * @param detector        检测器配置名称
     * @param nullBlockLength 空块长度，或 {@code -1} 用于真实数据
     * @param nullMemberIndex 空集合成员索引，或真实数据中的 {@code -1}
     * @since 0.25.1
     */
    record Scope(String section, String mode, String grammar, List<String> activeRules, String detector,
            int nullBlockLength, int nullMemberIndex) {

        public Scope {
            Objects.requireNonNull(section, "section");
            Objects.requireNonNull(mode, "mode");
            Objects.requireNonNull(grammar, "grammar");
            activeRules = List.copyOf(Objects.requireNonNull(activeRules, "activeRules"));
            Objects.requireNonNull(detector, "detector");
        }

        static Scope real(final String section, final String mode, final String grammar, final List<String> activeRules,
                final String detector) {
            return new Scope(section, mode, grammar, activeRules, detector, -1, -1);
        }
    }
}
