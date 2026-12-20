/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.analysis.elliott.swing.SwingPivotType;

/**
 * 在研究的观察流中，因果性候选事件注册。
 *
 * <p>
 * 记录器是一个 {@link StudyObserver}：它仅记录跑步者已经产生的观察结果，而不会将任何信息反馈到识别系统中。在 {@code h1}
 * 假设的完整或模糊的 {@code MOTIVE_5} 候选者（或所选空成员的 {@code MOTIVE_5}
 * 流）中，一旦在第一次观察中显示出其完整的枢轴位置，该候选者就会成为 {@link Event}。
 * 后来对同一位置进行的观察不再被记录，而一个已更改的位置则被视为一个新的事件。流通过
 * {@code (null block, null member, partition)}
 * 进行标识，因此从某个事件派生的标签永远无法读取其自身分区之外的内容，而空成员则保持其身份不变。
 * </p>
 *
 * <p>
 * 对于每一个被记录的事件，记录器会追踪从后来对同一数据流进行的观察中得出的因果关系：<em>取款、</em>（放置的枢轴点已不再可见）、<em>显示退休、</em>（尽管每个枢轴点仍然可见，但该放置点已不再被报告；仅用于信息目的）、<em>无效枢轴点、</em>（在推动浪起始价格之后确认的反向枢轴点）、以及<em>修正完成、</em>（所选结构模式的第一个观察结果，其
 * {@code CYCLE_5_3} 候选点恰好包含被记录的六个枢轴点，并且没有失败、待定或不可用的活动规则）。 地平线分类本身位于
 * {@link ElliottResearchOutcomes} 中。 实例不具备线程安全性。
 * </p>
 *
 * @since 0.26.1
 */
final class ElliottResearchEvents implements StudyObserver {

    /** 已注册推动浪放置的枢轴点计数。 */
    static final int MOTIVE_PIVOTS = 6;

    private final String structuralMode;
    private final int maxHorizon;
    private final Map<StreamKey, Stream> streams = new LinkedHashMap<>();
    private final Map<StreamKey, Tape> nullTapes = new HashMap<>();
    private Tape realTape;

    /**
     * @param structuralMode 研究模式，其 {@code CYCLE_5_3} 观测值定义了修正的完成。
     * @param maxHorizon     在生命周期被追踪的 K 线中，最长的持有期限
     * @since 0.26.1
     */
    ElliottResearchEvents(final String structuralMode, final int maxHorizon) {
        this.structuralMode = Objects.requireNonNull(structuralMode, "structuralMode");
        if (maxHorizon < 1) {
            throw new IllegalArgumentException("maxHorizon must be positive, was " + maxHorizon);
        }
        this.maxHorizon = maxHorizon;
    }

    /**
     * 将一份观测流分发给多个观察者；跳过 {@code null} 个成员。
     *
     * @param observers 接收观察员按调用顺序排列
     * @return 当没有观察者时，即 {@code null}
     * @since 0.26.1
     */
    static StudyObserver tee(final StudyObserver... observers) {
        final List<StudyObserver> present = new ArrayList<>(observers.length);
        for (final StudyObserver observer : observers) {
            if (observer != null) {
                present.add(observer);
            }
        }
        if (present.isEmpty()) {
            return null;
        }
        if (present.size() == 1) {
            return present.get(0);
        }
        return new StudyObserver() {
            @Override
            public void topology(final Scope scope, final String partition, final int recordedIndex,
                    final Instant asOfEnd, final List<ConfirmedPivot> visiblePivots, final TopologyAnalysis analysis,
                    final List<List<RuleEvidence>> candidateEvidence) {
                present.forEach(observer -> observer.topology(scope, partition, recordedIndex, asOfEnd, visiblePivots,
                        analysis, candidateEvidence));
            }

            @Override
            public void alternative(final Scope scope, final String partition, final int recordedIndex,
                    final Instant asOfEnd, final List<ConfirmedPivot> visiblePivots, final String outcome,
                    final Set<String> labels) {
                present.forEach(observer -> observer.alternative(scope, partition, recordedIndex, asOfEnd,
                        visiblePivots, outcome, labels));
            }

            @Override
            public void nullTape(final int nullBlockLength, final int nullMemberIndex, final String partition,
                    final int sourceOffset, final BarSeries member) {
                present.forEach(observer -> observer.nullTape(nullBlockLength, nullMemberIndex, partition, sourceOffset,
                        member));
            }

            @Override
            public void nullBar(final Scope scope, final String partition, final int recordedIndex, final Bar bar) {
                present.forEach(observer -> observer.nullBar(scope, partition, recordedIndex, bar));
            }
        };
    }

    /**
     * 绑定了真实流标签所读取的真实磁带。该系列仅在运行后用于标签读取；识别系统从未通过此记录器看到过它。
     *
     * @param series 真实源系列
     * @since 0.26.1
     */
    void bindRealTape(final BarSeries series) {
        this.realTape = new Tape(series, 0);
    }

    /**
     * @return 数据流按首次观测顺序排列
     * @since 0.26.1
     */
    List<Stream> streams() {
        return List.copyOf(streams.values());
    }

    /**
     * @param stream 观察到的数据流
     * @return 那些标签显示为“stream”的磁带，或者在没有公告时显示为“{@code null}”的磁带
     * @since 0.26.1
     */
    Tape tapeOf(final Stream stream) {
        return stream.key().real() ? realTape : nullTapes.get(stream.key());
    }

    /** @since 0.26.1 */
    @Override
    public void nullTape(final int nullBlockLength, final int nullMemberIndex, final String partition,
            final int sourceOffset, final BarSeries member) {
        nullTapes.put(new StreamKey(nullBlockLength, nullMemberIndex, partition), new Tape(member, sourceOffset));
    }

    /** @since 0.26.1 */
    @Override
    public void topology(final Scope scope, final String partition, final int recordedIndex, final Instant asOfEnd,
            final List<ConfirmedPivot> visiblePivots, final TopologyAnalysis analysis,
            final List<List<RuleEvidence>> candidateEvidence) {
        final boolean real = scope.nullBlockLength() < 0;
        final String motive = TopologyGrammar.MOTIVE_5.name();
        final String cycle = TopologyGrammar.CYCLE_5_3.name();
        if (motive.equals(scope.grammar()) && (real ? "h1".equals(scope.section())
                : "null".equals(scope.section()) && motive.equals(scope.mode()))) {
            enroll(scope, partition, recordedIndex, asOfEnd, visiblePivots, analysis, candidateEvidence);
        } else if (cycle.equals(scope.grammar()) && structuralMode.equals(scope.mode())
                && (real ? "h2".equals(scope.section()) : "null".equals(scope.section()))) {
            complete(scope, partition, recordedIndex, analysis, candidateEvidence);
        }
    }

    /** @since 0.26.1 */
    @Override
    public void alternative(final Scope scope, final String partition, final int recordedIndex, final Instant asOfEnd,
            final List<ConfirmedPivot> visiblePivots, final String outcome, final Set<String> labels) {
        // 不同的语法规则从未定义过事件
    }

    private void enroll(final Scope scope, final String partition, final int index, final Instant asOfEnd,
            final List<ConfirmedPivot> visible, final TopologyAnalysis analysis,
            final List<List<RuleEvidence>> evidence) {
        final Stream stream = streams.computeIfAbsent(
                new StreamKey(scope.nullBlockLength(), scope.nullMemberIndex(), partition), Stream::new);
        stream.observe(index);
        final List<TopologyCandidate> candidates = analysis.candidates();
        final List<String> placements = new ArrayList<>(candidates.size());
        for (final TopologyCandidate candidate : candidates) {
            placements.add(placement(candidate.direction(), candidate.pivots()));
        }
        final Iterator<Event> tracked = stream.tracked.iterator();
        while (tracked.hasNext()) {
            final Event event = tracked.next();
            if (index > (long) event.enrollIndex + maxHorizon) {
                tracked.remove();
                continue;
            }
            if (!visibleAll(event.pivots, visible)) {
                event.withdrawnIndex = index;
                tracked.remove();
                continue;
            }
            if (event.retiredIndex < 0 && !placements.contains(event.placement)) {
                event.retiredIndex = index;
            }
            if (event.pivotInvalidationIndex < 0 && invalidatedBy(event, visible)) {
                event.pivotInvalidationIndex = index;
            }
        }
        if (analysis.status() != TopologyStatus.COMPLETE && analysis.status() != TopologyStatus.AMBIGUOUS) {
            return;
        }
        final List<String> motiveKeys = new ArrayList<>(candidates.size());
        final List<Integer> motiveSlots = new ArrayList<>(candidates.size());
        for (int slot = 0; slot < candidates.size(); slot++) {
            final TopologyCandidate candidate = candidates.get(slot);
            if (candidate.grammar() == TopologyGrammar.MOTIVE_5 && candidate.pivots().size() == MOTIVE_PIVOTS
                    && !stream.byPlacement.containsKey(placements.get(slot))) {
                motiveSlots.add(slot);
            }
        }
        if (motiveSlots.isEmpty()) {
            return;
        }
        for (final TopologyCandidate candidate : candidates) {
            if (candidate.grammar() == TopologyGrammar.MOTIVE_5) {
                motiveKeys.add(ElliottResearchTrace.candidateKey(candidate));
            }
        }
        for (final int slot : motiveSlots) {
            final TopologyCandidate candidate = candidates.get(slot);
            final String key = ElliottResearchTrace.candidateKey(candidate);
            final List<RuleEvidence> rules = slot < evidence.size() ? evidence.get(slot) : List.of();
            final String version = ElliottResearchTrace.candidateVersion(candidate, rules);
            final TreeSet<String> tied = new TreeSet<>(motiveKeys);
            tied.remove(key);
            final Event event = new Event(stream.key, key, version, candidate.direction(), candidate.pivots(),
                    placements.get(slot), index, asOfEnd, analysis.status(), List.copyOf(tied));
            if (invalidatedBy(event, visible)) {
                event.pivotInvalidationIndex = index;
            }
            stream.events.add(event);
            stream.tracked.add(event);
            stream.byPlacement.put(event.placement, event);
        }
    }

    private void complete(final Scope scope, final String partition, final int index, final TopologyAnalysis analysis,
            final List<List<RuleEvidence>> evidence) {
        final Stream stream = streams.get(new StreamKey(scope.nullBlockLength(), scope.nullMemberIndex(), partition));
        if (stream == null || stream.events.isEmpty() || analysis.candidates().isEmpty()) {
            return;
        }
        while (stream.cursor < stream.events.size()
                && index > (long) stream.events.get(stream.cursor).enrollIndex + maxHorizon) {
            stream.cursor++;
        }
        final List<TopologyCandidate> candidates = analysis.candidates();
        for (int at = stream.cursor; at < stream.events.size(); at++) {
            final Event event = stream.events.get(at);
            if (event.enrollIndex > index) {
                break;
            }
            if (event.completionIndex >= 0 || event.withdrawnIndex >= 0 && index >= event.withdrawnIndex) {
                continue;
            }
            for (int slot = 0; slot < candidates.size(); slot++) {
                final TopologyCandidate candidate = candidates.get(slot);
                final List<RuleEvidence> rules = slot < evidence.size() ? evidence.get(slot) : List.of();
                if (candidate.grammar() == TopologyGrammar.CYCLE_5_3 && candidate.direction() == event.direction
                        && startsWith(candidate.pivots(), event.pivots) && rulesSatisfied(rules)) {
                    event.completionIndex = index;
                    event.completionVersion = ElliottResearchTrace.candidateVersion(candidate, rules);
                    break;
                }
            }
        }
    }

    private static boolean rulesSatisfied(final List<RuleEvidence> rules) {
        for (final RuleEvidence rule : rules) {
            if (rule.state() != EvidenceState.PASS && rule.state() != EvidenceState.NOT_APPLICABLE) {
                return false;
            }
        }
        return true;
    }

    private static boolean startsWith(final List<ConfirmedPivot> cycle, final List<ConfirmedPivot> motive) {
        if (cycle.size() < motive.size()) {
            return false;
        }
        for (int at = 0; at < motive.size(); at++) {
            if (!samePivot(cycle.get(at), motive.get(at))) {
                return false;
            }
        }
        return true;
    }

    private static boolean samePivot(final ConfirmedPivot left, final ConfirmedPivot right) {
        return left.pivotIndex() == right.pivotIndex() && left.type() == right.type()
                && left.price().compareTo(right.price()) == 0;
    }

    /**
     * 每个放置枢轴点是否仍然在可见的已确认枢轴点中。
     */
    private static boolean visibleAll(final List<ConfirmedPivot> placement, final List<ConfirmedPivot> visible) {
        for (int at = placement.size() - 1; at >= 0; at--) {
            final ConfirmedPivot wanted = placement.get(at);
            boolean found = false;
            for (int scan = visible.size() - 1; scan >= 0; scan--) {
                final ConfirmedPivot candidate = visible.get(scan);
                if (candidate.pivotIndex() < wanted.pivotIndex()) {
                    break;
                }
                if (samePivot(candidate, wanted)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    /**
     * 在推动浪端位于推动浪起始价格之后时，是否进行确认性的反向操作。
     */
    private static boolean invalidatedBy(final Event event, final List<ConfirmedPivot> visible) {
        final ConfirmedPivot origin = event.origin();
        final ConfirmedPivot end = event.end();
        for (int scan = visible.size() - 1; scan >= 0; scan--) {
            final ConfirmedPivot pivot = visible.get(scan);
            if (pivot.pivotIndex() <= end.pivotIndex()) {
                break;
            }
            if (event.direction == WaveDirection.BULLISH
                    ? pivot.type() == SwingPivotType.LOW && pivot.price().isLessThan(origin.price())
                    : pivot.type() == SwingPivotType.HIGH && pivot.price().isGreaterThan(origin.price())) {
                return true;
            }
        }
        return false;
    }

    private static String placement(final WaveDirection direction, final List<ConfirmedPivot> pivots) {
        final StringBuilder text = new StringBuilder(direction.name());
        for (final ConfirmedPivot pivot : pivots) {
            text.append('|')
                    .append(pivot.pivotIndex())
                    .append(':')
                    .append(pivot.type().name())
                    .append(':')
                    .append(pivot.price());
        }
        return text.toString();
    }

    /**
     * 价格条带的标签以源坐标表示，并在其中进行说明。
     *
     * @param series       K 线
     * @param sourceOffset 该序列索引的源索引为零
     */
    record Tape(BarSeries series, int sourceOffset) {

        Tape {
            Objects.requireNonNull(series, "series");
        }

        int first() {
            return series.getBeginIndex() + sourceOffset;
        }

        int last() {
            return series.getEndIndex() + sourceOffset;
        }

        Bar bar(final int sourceIndex) {
            return series.getBar(sourceIndex - sourceOffset);
        }
    }

    /**
     * 一个观测流的同一性：一个真实分割或某个空成员的分割。
     *
     * @param nullBlockLength 空块长度，或 {@code -1} 用于真实数据
     * @param nullMemberIndex 空成员索引，或真实数据中的 {@code -1}
     * @param partition       锁定分区的名称。
     */
    record StreamKey(int nullBlockLength, int nullMemberIndex, String partition) {

        boolean real() {
            return nullBlockLength < 0;
        }

        /** @return {@code real} 或 {@code null-b<block>-m<member>} */
        String label() {
            return real() ? "real" : "null-b" + nullBlockLength + "-m" + nullMemberIndex;
        }
    }

    /** 事件和观察到的一种流的范围。 */
    static final class Stream {
        private final StreamKey key;
        private final List<Event> events = new ArrayList<>();
        private final List<Event> tracked = new ArrayList<>();
        private final Map<String, Event> byPlacement = new HashMap<>();
        private int first = -1;
        private int last = -1;
        private int cursor;

        Stream(final StreamKey key) {
            this.key = key;
        }

        private void observe(final int index) {
            if (first < 0) {
                first = index;
            }
            last = Math.max(last, index);
        }

        StreamKey key() {
            return key;
        }

        /** @return 按注册顺序登记的事件 */
        List<Event> events() {
            return List.copyOf(events);
        }

        /** @return 源坐标中首次观测到的索引 */
        int firstObserved() {
            return first;
        }

        /**
         * @return 在源坐标中最后一次观测到的索引：该分区的标签范围，在此范围之后将无法读取未来的 K 线。
         */
        int lastObserved() {
            return last;
        }
    }

    /**
     * 一个具有冻结决策时间特性的注册推动浪候选者，以及之后观察到的生命周期事实。
     */
    static final class Event {
        final StreamKey stream;
        final String candidateKey;
        final String version;
        final WaveDirection direction;
        final List<ConfirmedPivot> pivots;
        final int enrollIndex;
        final Instant enrollTime;
        final TopologyStatus status;
        final List<String> tiedCandidateKeys;
        private final String placement;
        int withdrawnIndex = -1;
        int retiredIndex = -1;
        int pivotInvalidationIndex = -1;
        int completionIndex = -1;
        String completionVersion;

        Event(final StreamKey stream, final String candidateKey, final String version, final WaveDirection direction,
                final List<ConfirmedPivot> pivots, final String placement, final int enrollIndex,
                final Instant enrollTime, final TopologyStatus status, final List<String> tiedCandidateKeys) {
            this.stream = stream;
            this.candidateKey = candidateKey;
            this.version = version;
            this.direction = direction;
            this.pivots = List.copyOf(pivots);
            this.placement = placement;
            this.enrollIndex = enrollIndex;
            this.enrollTime = enrollTime;
            this.status = status;
            this.tiedCandidateKeys = tiedCandidateKeys;
        }

        /** @return 推动浪的第一个转折点，其价格为起点 */
        ConfirmedPivot origin() {
            return pivots.get(0);
        }

        /** @return 第 4 浪拐点，即调整目标价位 */
        ConfirmedPivot wave4() {
            return pivots.get(MOTIVE_PIVOTS - 2);
        }

        /** @return 标志驱动浪结束的第 5 浪拐点 */
        ConfirmedPivot end() {
            return pivots.get(MOTIVE_PIVOTS - 1);
        }

        /**
         * @return 第一个索引，即整个交易计划被确认的位置；在多个枢轴点中，这是最新的确认，因为较旧的枢轴点可以在较新的枢轴点之后被确认；早于
         *         {@link #enrollIndex}，当时交易计划已经在分割后的第一次观察中被确认了。
         */
        int availableIndex() {
            int available = Integer.MIN_VALUE;
            for (final ConfirmedPivot pivot : pivots) {
                available = Math.max(available, pivot.confirmationIndex());
            }
            return available;
        }

        boolean carriedIn() {
            return availableIndex() < enrollIndex;
        }

        /**
         * @return 在注册时放置与歧义相关的条件时为真
         */
        boolean ambiguous() {
            return status == TopologyStatus.AMBIGUOUS;
        }
    }
}
