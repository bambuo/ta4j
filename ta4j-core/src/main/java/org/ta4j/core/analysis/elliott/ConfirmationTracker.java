/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.ta4j.core.BarSeries;
import org.ta4j.core.analysis.elliott.swing.SwingDetector;
import org.ta4j.core.analysis.elliott.swing.SwingPivot;

/**
 * 能够将任意无度量的 {@link SwingDetector} 通过明确的确认来源转换为 {@link PivotHistory} 的因果观察者。
 *
 * <p>
 * 该跟踪器在上升的指数上重放检测器的数据，并记录在第一个检测器报告该数据的索引处。检测器的修订是确定性处理的：
 * <ul>
 * <li>当一个后续元素未被确认时，其后面的枢轴元素将被丢弃；</li>
 * <li>一个价格或类型已修订的后续枢轴点会被替换，其确认指标会移动到修订 K 线位置；</li>
 * <li>任何与冻结非尾随枢轴点相矛盾的尝试均将被拒绝。</li>
 * </ul>
 *
 * <p>
 * 艾略特层次结构不会改变检测器的灵敏度，也不会重新扫描 K 线以恢复计数。
 */
final class ConfirmationTracker {

    private final SwingDetector detector;

    ConfirmationTracker(final SwingDetector detector) {
        this.detector = Objects.requireNonNull(detector, "detector");
    }

    /**
     * 注意整个序列，并生成已确认的冻结转折历史。
     *
     * <p>
     * 返回的历史数据仅反映最终的和解状态。需要评估早期 K 线的消费者应使用 {@link #observeReplay(BarSeries)}
     * 进行因果分析，以便后续提款不会重新定义早期的视图。
     *
     * @param series 需要观察的序列
     * @return 经过验证的确认来源，已标准化历史数据
     */
    PivotHistory observe(final BarSeries series) {
        return observeReplay(series).history();
    }

    /**
     * 观察整个序列，并额外记录每一个中间确认的关键点状态，这样任何过去的 K 线都可以原封不动地重现。
     *
     * <p>
     * 每当被跟踪的订单发生变化时，会存储一个快照；未改变的 K 线则保留之前的版本，内存占用与状态变化的次数成正比，而不是与 K 线的数量成正比。
     *
     * <p>
     * 已知的局限性：基于波段技术的检测器仅在存在波段对时才会揭示转折点，因此历史数据中的第一个转折点在第二个转折点出现时才会被确认，而其确认延迟会被该波段对延迟所夸大。采用转折点检测器视图可以消除这种偏差，但叉形检测则与基于指标的真实情况相关，而本研究使用的检测器视图则采用这种基于指标的真实情况，因此这里不再讨论这一点。
     *
     * @param series 需要观察的序列
     * @return 最终的归一化历史记录加上每根 K 线的因果重放
     */
    CausalReplay observeReplay(final BarSeries series) {
        return observeReplay(series, series.getEndIndex());
    }

    /**
     * 如 {@link #observeReplay(BarSeries)} 所示，但在请求的 K 线停止观测后，出现矛盾，因此检测器仅在
     * {@code endIndex} 之后才产生结果，无法中止对更早时间段的评估。
     *
     * @param series   需要观察的序列
     * @param endIndex 需要观察的最后一 K 线索引，包括在内
     * @return 最终的归一化历史记录加上每根 K 线的因果重放
     */
    CausalReplay observeReplay(final BarSeries series, final int endIndex) {
        Objects.requireNonNull(series, "series");
        final Map<Integer, ConfirmedPivot> known = new HashMap<>();
        // 通过快照合并将指标标准化，并映射到主导它们的枢轴点。累积检测器持续报告被主导的情况。
        // 它们只有在其主导者仍然被追踪时才会被压制，一旦主导者撤退，它们就会重新被考虑。
        final Map<Integer, Integer> collapsed = new HashMap<>();
        final List<ConfirmedPivot> order = new ArrayList<>();
        final int begin = Math.max(series.getBeginIndex(), 0);
        final int end = Math.min(series.getEndIndex(), endIndex);
        final List<Integer> versionAsOf = new ArrayList<>();
        final List<ReplayVersion> versions = new ArrayList<>();
        List<ConfirmedPivot> previousVersion = List.of();
        List<SwingPivot> previousReportedSnapshot = null;
        if (begin <= end) {
            for (int asOf = begin;; asOf++) {
                final List<SwingPivot> reported = detector.detectPivots(series, asOf);
                if (previousReportedSnapshot == null || !reported.equals(previousReportedSnapshot)) {
                    final boolean changed = reconcile(order, known, reported, asOf, collapsed);
                    if (changed) {
                        final ReplayVersion parent = versions.isEmpty() ? null : versions.get(versions.size() - 1);
                        versions.add(ReplayVersion.of(parent, previousVersion, order, versions.size()));
                        versionAsOf.add(asOf);
                        previousVersion = List.copyOf(order);
                    }
                    previousReportedSnapshot = List.copyOf(reported);
                }
                if (asOf == end) {
                    break;
                }
            }
        }
        return new CausalReplay(PivotHistory.of(order), versions,
                versionAsOf.stream().mapToInt(Integer::intValue).toArray());
    }

    private boolean reconcile(final List<ConfirmedPivot> order, final Map<Integer, ConfirmedPivot> known,
            final List<SwingPivot> reported, final int asOf, final Map<Integer, Integer> collapsed) {
        boolean changed = false;
        // 针对最新报告的列表，会进行成员查找操作，每次操作一次。
        // 通过逐条扫描列表来追踪每个枢轴点；线性扫描列表时，未改变的协调过程在枢轴点历史中呈二次方增长。
        // 还有一个更新方面必须保持内部一致性：两个具有相同索引的条目，如果其类型或价格不同，则属于矛盾的情况。如果先承认第一个条目而同时忽略第二个条目，则会导致部分历史信息的记录。对同一主题的重复陈述是可以接受的。
        final Map<Integer, SwingPivot> reportedByIndex = new HashMap<>(reported.size() * 2);
        for (final SwingPivot pivot : reported) {
            final SwingPivot previous = reportedByIndex.put(pivot.index(), pivot);
            if (previous != null
                    && (previous.type() != pivot.type() || previous.price().compareTo(pivot.price()) != 0)) {
                throw new IllegalStateException(
                        "detector reported contradictory pivots at index " + pivot.index() + " at bar " + asOf);
            }
        }
        final Set<Integer> reportedIndices = reportedByIndex.keySet();
        // 只有最新的被追踪的枢轴是可缩回的：在它之前的所有枢轴，在确认枢轴之后就已经被冻结了。因此，如果一个检测器在一次更新中检测到多个被报告的枢轴，那么冻结的历史记录将被重新记录，并且必须发出明显的警报，而不是依次被弹出。
        final int retractableIndex = order.isEmpty() ? -1 : order.get(order.size() - 1).pivotIndex();
        // 在任何后续撤回之前，先捕获冻结的枢轴。如果可伸缩的尾部被撤回，其前导部分仍会被该尾部之前的确认冻结，不得因接受替代报告而使其恢复正常。
        final Set<Integer> frozenBeforeAdmission = new HashSet<>();
        for (int index = 0; index + 1 < order.size(); index++) {
            frozenBeforeAdmission.add(order.get(index).pivotIndex());
        }
        while (!order.isEmpty() && !reportedIndices.contains(order.get(order.size() - 1).pivotIndex())) {
            final ConfirmedPivot removed = order.remove(order.size() - 1);
            if (retractableIndex != -1 && removed.pivotIndex() != retractableIndex) {
                throw new IllegalStateException("detector withdrew frozen pivot " + removed.pivotIndex() + " at bar "
                        + asOf + "; only the newest tracked pivot may be withdrawn");
            }
            known.remove(removed.pivotIndex());
            // 一个曾经霸道的统治者不再压制那些被其统治过的枢纽：如果探测器仍然能够检测到这些枢纽，那么这些枢纽必须重新被考虑，而不是永远保持不可见的状态。
            collapsed.values().removeIf(dominator -> dominator.equals(removed.pivotIndex()));
            changed = true;
        }
        // 对已经跟踪的 pivots 进行首次修正，以确保主导地位
        // 以今天的定价标准进行评判；然后承认那些针对这些固定定价的压制性或新的报告。
        for (final SwingPivot pivot : reported) {
            final ConfirmedPivot existing = known.get(pivot.index());
            if (existing == null) {
                continue;
            }
            if (existing.type() == pivot.type() && existing.price().compareTo(pivot.price()) == 0) {
                continue;
            }
            if (retractableIndex != -1 && retractableIndex == existing.pivotIndex()) {
                final ConfirmedPivot revised = new ConfirmedPivot(pivot.index(), asOf, pivot.price(), pivot.type());
                // 重新输入的追踪枢轴点可以使其同类别的数据恢复正常
                // 冻结的前任；该前任已经因此次枢轴点的原始确认而被冻结，因此修订会默默地重写已确认的历史记录。首先进行更改的投影处理，当除修订后的枢轴点之外的任何内容消失时，则关闭失败。
                final List<ConfirmedPivot> projected = new ArrayList<>(order);
                projected.set(projected.size() - 1, revised);
                final Set<Integer> keptBefore = new HashSet<>();
                for (final ConfirmedPivot tracked : order) {
                    keptBefore.add(tracked.pivotIndex());
                }
                final Set<Integer> keptAfter = new HashSet<>();
                for (final ConfirmedPivot normalizedPivot : PivotHistory.of(projected).pivots()) {
                    keptAfter.add(normalizedPivot.pivotIndex());
                }
                for (final Integer index : keptBefore) {
                    if (index.intValue() != revised.pivotIndex() && !keptAfter.contains(index)) {
                        throw new IllegalStateException("detector revision at bar " + asOf
                                + " would normalize away frozen pivot " + index + "; rejecting retyped trailing pivot");
                    }
                }
                known.put(pivot.index(), revised);
                order.set(order.size() - 1, revised);
                changed = true;
                continue;
            }
            throw new IllegalStateException("detector contradicted frozen pivot history at index " + pivot.index());
        }
        for (final SwingPivot pivot : reported) {
            if (known.containsKey(pivot.index())) {
                continue;
            }
            final Integer dominatorIndex = collapsed.get(pivot.index());
            if (dominatorIndex != null) {
                final ConfirmedPivot dominator = known.get(dominatorIndex);
                // 压制状态仅会在主导者至今仍占主导地位且两者在当前报告中形成不间断的同类型连续形态时持续存在：修正可以重新赋予主导地位，重新指定的主导者则根本从未占据过这种类型，而后期出现的对立类型转折点插入到两者之间，就会打破这种连续形态，从而导致快照标准化值的改变。
                // 将保留两个枢轴点。
                if (dominator != null && dominates(dominator, pivot)
                        && uninterruptedSameTypeRun(reported, pivot, dominator)) {
                    continue;
                }
                // 陈旧的主导地位无论怎样都是无用的；未来的重新崩溃将在标准化过程中以全新的形式呈现出来。
                collapsed.remove(pivot.index());
            }
            final ConfirmedPivot confirmed = new ConfirmedPivot(pivot.index(), asOf, pivot.price(), pivot.type());
            known.put(pivot.index(), confirmed);
            // 重新考虑的支配性转折点可能比之前的转折点更古老，
            // 保持排序顺序为升序，以便快照的折叠能够呈现与探测器报告相同的时间顺序形态。
            int at = order.size();
            while (at > 0 && order.get(at - 1).pivotIndex() > pivot.index()) {
                at--;
            }
            order.add(at, confirmed);
            changed = true;
        }
        // 重新考虑的折叠枢轴点可能会比之前使用的枢轴点更具优势。
        // 压制它；无条件快照崩溃将使得那个曾经的霸主失去力量，即使之后的确认操作已经使其无法行动。
        // 首先进行标准化处理，并在出现失败时关闭所有在此更新之前被追踪的条目——只有在此 K 线处被允许的枢轴点才会保留下来。
        final List<ConfirmedPivot> projectedOrder = new ArrayList<>(order);
        final Map<Integer, ConfirmedPivot> projectedKnown = new HashMap<>(known);
        final Map<Integer, Integer> projectedCollapsed = new HashMap<>();
        normalizeOrder(projectedOrder, projectedKnown, projectedCollapsed);
        final Set<Integer> keptAfterNormalization = new HashSet<>();
        for (final ConfirmedPivot kept : projectedOrder) {
            keptAfterNormalization.add(kept.pivotIndex());
        }
        for (final Integer index : frozenBeforeAdmission) {
            if (!keptAfterNormalization.contains(index)) {
                throw new IllegalStateException("detector admission at bar " + asOf
                        + " would normalize away frozen pivot " + index + "; rejecting collapsed-pivot readmission");
            }
        }
        if (normalizeOrder(order, known, collapsed)) {
            changed = true;
        }
        for (int i = 0; i < order.size(); i++) {
            if (!reportedIndices.contains(order.get(i).pivotIndex())) {
                throw new IllegalStateException("detector withdrew non-trailing pivot " + order.get(i).pivotIndex()
                        + " at bar " + asOf + "; frozen histories must never lose interior pivots");
            }
        }
        return changed;
    }

    /**
     * 将跟踪订单中连续出现相同类型的 pivots 合并为更极端的一种，以反映应用于已发布的快照的规范化处理。
     * 如果没有这个机制，那么一个在快照标准化下被主导的枢轴点检测器，可能会被误判为历史违规，即使没有任何已发布的视图包含该违规。
     *
     * @param collapsedSink 记录通过折叠移除的每个索引，以及主导该索引的支点，因此后来关于这些被主导的支点的报告将被忽略，而它们的主导者仍会被持续追踪。
     * @return 如果订单通过标准化操作发生了变化，则结果为“true”
     */
    private static boolean normalizeOrder(final List<ConfirmedPivot> order, final Map<Integer, ConfirmedPivot> known,
            final Map<Integer, Integer> collapsedSink) {
        if (order.size() < 2) {
            return false;
        }
        final List<ConfirmedPivot> normalized = PivotHistory.of(order).pivots();
        if (normalized.size() == order.size()) {
            return false;
        }
        final Set<Integer> kept = new HashSet<>();
        for (final ConfirmedPivot pivot : normalized) {
            kept.add(pivot.pivotIndex());
        }
        // 通过将原始顺序与标准化快照进行比较，来推导显式优势：每个被丢弃的枢轴点都属于同一个类型的运行，该类型的代表是该运行中最近的保持邻居。
        int keptCursor = 0;
        for (final ConfirmedPivot pivot : order) {
            if (keptCursor < normalized.size() && normalized.get(keptCursor).pivotIndex() == pivot.pivotIndex()) {
                keptCursor++;
            } else {
                final ConfirmedPivot dominator = keptCursor < normalized.size()
                        && normalized.get(keptCursor).type() == pivot.type() ? normalized.get(keptCursor)
                                : normalized.get(Math.max(0, keptCursor - 1));
                collapsedSink.put(pivot.pivotIndex(), dominator.pivotIndex());
            }
        }
        collapsedSink.values().removeIf(dominator -> !kept.contains(dominator));
        known.keySet().removeIf(index -> !kept.contains(index));
        order.clear();
        order.addAll(normalized);
        return true;
    }

    private static boolean dominates(final ConfirmedPivot dominator, final SwingPivot dominated) {
        if (dominator.type() != dominated.type()) {
            return false;
        }
        // 规范化操作会保持 LATER
        // 作为等价格、同类型走势的转折点，因此平等性被视为一种优势：否则，累积检测机制会重新接纳被保留的等价格转折点，这会在每次重放时再次使该转折点失效，从而破坏变化比例快照机制。
        return switch (dominator.type()) {
        case HIGH -> dominated.price().compareTo(dominator.price()) <= 0;
        case LOW -> dominated.price().compareTo(dominator.price()) >= 0;
        };
    }

    /**
     * 该指标用于判断当前报告是否仍然包含仅在被抑制的枢轴点与其记录的支配点之间严格对立的枢轴点。快照折叠仅合并同一类型连续出现中的枢轴点，因此即使两个枢轴点仍然被记录，但在支配关系的两端出现较晚的对立类型枢轴点。
     */
    private static boolean uninterruptedSameTypeRun(final List<SwingPivot> reported, final SwingPivot dominated,
            final ConfirmedPivot dominator) {
        final int low = Math.min(dominated.index(), dominator.pivotIndex());
        final int high = Math.max(dominated.index(), dominator.pivotIndex());
        for (final SwingPivot other : reported) {
            final int index = other.index();
            if (index > low && index < high && other.type() != dominated.type()) {
                return false;
            }
        }
        return true;
    }

    /**
     * 在序列重放期间观察到的每根 K 线中的最终冻结历史数据以及精确的每根 K 线转折点。
     */
    record CausalReplay(PivotHistory history, List<ReplayVersion> versions, int[] versionAsOf) {
        CausalReplay {
            Objects.requireNonNull(history, "history");
            versions = versions == null ? List.of() : List.copyOf(versions);
            versionAsOf = versionAsOf == null ? new int[0] : versionAsOf.clone();
        }

        /**
         * 返回防御性副本，以防止调用方破坏 {@link #at(int)} 二进制搜索所依赖的排序。
         */
        @Override
        public int[] versionAsOf() {
            return versionAsOf.clone();
        }

        /**
         * 返回在 {@code asOfIndex} 时刻已知的确认 pivots。
         *
         * @param asOfIndex 重现的 K 线索引
         * @return 不可变焦点列表，在該 K 线中可见
         */
        List<ConfirmedPivot> at(final int asOfIndex) {
            int low = 0;
            int high = versionAsOf.length - 1;
            int found = -1;
            while (low <= high) {
                final int mid = (low + high) >>> 1;
                if (versionAsOf[mid] <= asOfIndex) {
                    found = mid;
                    low = mid + 1;
                } else {
                    high = mid - 1;
                }
            }
            return found < 0 ? List.of() : versions.get(found).snapshot();
        }
    }

    private static final int REPLAY_CHECKPOINT_INTERVAL = 32;

    private static final class ReplayVersion {

        private final ReplayVersion parent;
        private final int prefixLength;
        private final List<ConfirmedPivot> suffix;
        private final List<ConfirmedPivot> checkpoint;
        private final int size;
        private final List<ConfirmedPivot> snapshot;

        private ReplayVersion(final ReplayVersion parent, final int prefixLength, final List<ConfirmedPivot> suffix,
                final List<ConfirmedPivot> checkpoint, final int size) {
            this.parent = parent;
            this.prefixLength = prefixLength;
            this.suffix = suffix;
            this.checkpoint = checkpoint;
            this.size = size;
            this.snapshot = new ReplaySnapshot(this);
        }

        private static ReplayVersion of(final ReplayVersion parent, final List<ConfirmedPivot> previous,
                final List<ConfirmedPivot> pivots, final int versionIndex) {
            int prefixLength = 0;
            while (prefixLength < previous.size() && prefixLength < pivots.size()
                    && previous.get(prefixLength).equals(pivots.get(prefixLength))) {
                prefixLength++;
            }
            final List<ConfirmedPivot> suffix = List.copyOf(pivots.subList(prefixLength, pivots.size()));
            final List<ConfirmedPivot> checkpoint = versionIndex % REPLAY_CHECKPOINT_INTERVAL == 0 ? List.copyOf(pivots)
                    : null;
            return new ReplayVersion(parent, prefixLength, suffix, checkpoint, pivots.size());
        }

        private List<ConfirmedPivot> snapshot() {
            return snapshot;
        }
    }

    private static final class ReplaySnapshot extends AbstractList<ConfirmedPivot> {

        private final ReplayVersion version;

        private ReplaySnapshot(final ReplayVersion version) {
            this.version = version;
        }

        @Override
        public ConfirmedPivot get(final int index) {
            Objects.checkIndex(index, version.size);
            ReplayVersion current = version;
            while (current.checkpoint == null) {
                if (index >= current.prefixLength) {
                    return current.suffix.get(index - current.prefixLength);
                }
                current = current.parent;
            }
            return current.checkpoint.get(index);
        }

        @Override
        public int size() {
            return version.size;
        }
    }
}
