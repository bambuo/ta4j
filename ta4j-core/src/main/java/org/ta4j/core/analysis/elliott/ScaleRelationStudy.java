/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.ta4j.core.BarSeries;
import org.ta4j.core.analysis.elliott.swing.SwingDetector;

/**
 * 在一系列数据中，重复两个或三个时间尺度的有序序列，并报告每对相邻时间尺度之间的因果关系。
 *
 * <p>
 * 每个刻度都是一个名为“swing detector”的复现器，通过 {@link ConfirmationTracker} 进行播放，因此每根 K
 * 线都能准确看到在那根 K 线时刻被确认的转折点。 相邻对中的父级候选者源自较粗糙的 {@link TopologyAnalyzer}
 * 结果；较精细的级别仅提供其已确认的转折点。 校准日期的守卫和分区成员资格是 {@link StudyRunner}
 * 所使用的，因此相关研究无法涉及该协议所禁止的日期。
 *
 * <p>
 * 限制：最多为 {@value ScaleRelation#MAX_SCALES}
 * 个规模，每个观测值中政策规定的边缘保留上限（生成的、保留的以及省略的计数均有所报告），并且每个父级分支的分解搜索也是有限的。
 */
final class ScaleRelationStudy {

    /** 声明的一个比例：其名称和检测器的供应商。 */
    record ScaleInput(String name, Supplier<SwingDetector> detector) {
        ScaleInput {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("scale name must not be blank");
            }
            Objects.requireNonNull(detector, "detector");
        }
    }

    /**
     * 某个观测结果改变了关系集或其覆盖范围。
     *
     * @param partition K 线的分区名称
     * @param asOfIndex 观察 K 线索引
     * @param asOfTime  观测所用 K 线的结束时间
     * @param coverage  本次观察的精确提取记录
     * @param events    本次观察中的相关生命周期事件
     */
    record Frame(String partition, int asOfIndex, Instant asOfTime, ScaleRelation.Coverage coverage,
            List<ScaleRelation.Event> events) {
        Frame {
            events = List.copyOf(events);
        }
    }

    private final List<ScaleRelation.Scale> scales;
    private final List<ScaleInput> inputs;
    private final ScaleRelation.Policy policy;
    private final List<RelationshipRule> childRules;
    private final ScaleRelationExtractor.Identity identity;
    private final StudyRunner.Partitions partitions;

    ScaleRelationStudy(final List<ScaleInput> inputs, final ScaleRelation.Policy policy,
            final List<RelationshipRule> childRules, final ScaleRelationExtractor.Identity identity,
            final StudyRunner.Partitions partitions) {
        this.inputs = List.copyOf(Objects.requireNonNull(inputs, "inputs"));
        final List<ScaleRelation.Scale> declared = new ArrayList<>(this.inputs.size());
        for (int i = 0; i < this.inputs.size(); i++) {
            declared.add(new ScaleRelation.Scale(this.inputs.get(i).name(), i));
        }
        this.scales = ScaleRelation.validateScales(declared);
        ScaleRelation.validateLinks(scales, ScaleRelation.adjacentLinks(scales));
        this.policy = Objects.requireNonNull(policy, "policy");
        this.childRules = List.copyOf(Objects.requireNonNull(childRules, "childRules"));
        this.identity = Objects.requireNonNull(identity, "identity");
        this.partitions = Objects.requireNonNull(partitions, "partitions");
    }

    /**
     * 在 {@code [start, end]} 时重新运行研究
     *
     * @param series 在每个刻度上检测到的序列
     * @param start  首次观察到的 K 线
     * @param end    最后观察到的 K 线
     * @param sink   以 K 线顺序接收每个变化的观测值
     * @return 发出的观测数量
     */
    int run(final BarSeries series, final int start, final int end, final Consumer<Frame> sink) {
        return run(series, start, end, DetectorReplays.uncached(), sink);
    }

    /**
     * 如 {@link #run(BarSeries, int, int, Consumer)} 所示，从 {@code replays}
     * 开始绘制每个比例的因果重放，因此已经观察到的研究结果不会再次被检测到。
     *
     * @param series  在每个刻度上检测到的序列
     * @param start   首次观察到的 K 线
     * @param end     最后观察到的 K 线
     * @param replays 重放缓存；仅对系列共享，并且与结束位置绑定
     * @param sink    以 K 线顺序接收每个变化的观测值
     * @return 发出的观测数量
     */
    int run(final BarSeries series, final int start, final int end, final DetectorReplays replays,
            final Consumer<Frame> sink) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(replays, "replays");
        Objects.requireNonNull(sink, "sink");
        if (start > end) {
            return 0;
        }
        final List<ConfirmationTracker.CausalReplay> replayList = new ArrayList<>(inputs.size());
        for (final ScaleInput input : inputs) {
            replayList.add(replays.replay(series,
                    Objects.requireNonNull(input.detector(), "detector supplier for scale " + input.name()), end));
        }
        final TopologyAnalyzer analyzer = new TopologyAnalyzer();
        final ScaleRelationExtractor extractor = new ScaleRelationExtractor(policy, childRules, identity);
        final ScaleRelationLineage lineage = new ScaleRelationLineage();
        ScaleRelation.Coverage lastCoverage = emptyCoverage();
        int emitted = 0;
        for (int index = start;; index++) {
            final int partitionIndex = StudyRunner.partitionIndex(series, index, partitions);
            if (partitionIndex >= 0) {
                final LocalDate date = StudyRunner.barDate(series, index);
                partitions.assertCalibrationDateAllowed(date);
                final List<List<ConfirmedPivot>> tapes = new ArrayList<>(inputs.size());
                for (final ConfirmationTracker.CausalReplay replay : replayList) {
                    tapes.add(replay.at(index));
                }
                final Observed observed = observe(analyzer, extractor, series, index, tapes);
                final List<ScaleRelation.Event> events = lineage.advance(index, observed.retained(),
                        new ScaleRelationLineage.Observation(observed.parentSlots(), observed.invalidatedScales(),
                                observed.omittedKeys(), edge -> childEvidencePresent(edge, tapes)));
                if (!events.isEmpty() || !observed.coverage().equals(lastCoverage)) {
                    sink.accept(new Frame(partitions.entries().get(partitionIndex).name(), index,
                            series.getBar(index).getEndTime(), observed.coverage(), events));
                    emitted++;
                    lastCoverage = observed.coverage();
                }
            }
            if (index == end) {
                break;
            }
        }
        return emitted;
    }

    private record Observed(List<ScaleRelation.Edge> retained, Set<String> omittedKeys, Map<String, String> parentSlots,
            Set<String> invalidatedScales, ScaleRelation.Coverage coverage) {
    }

    private Observed observe(final TopologyAnalyzer analyzer, final ScaleRelationExtractor extractor,
            final BarSeries series, final int index, final List<List<ConfirmedPivot>> tapes) {
        final List<ScaleRelation.Edge> generated = new ArrayList<>();
        final Map<String, String> parentSlots = new LinkedHashMap<>();
        final Set<String> invalidated = new HashSet<>();
        int parentCandidates = 0;
        int legs = 0;
        int truncatedLegs = 0;
        for (int i = 0; i + 1 < scales.size(); i++) {
            final ScaleRelation.Scale parentScale = scales.get(i);
            final ScaleRelation.Scale childScale = scales.get(i + 1);
            final TopologyAnalysis analysis = analyzer.analyze(policy.parentGrammar(), tapes.get(i), index);
            if (analysis.status() == TopologyStatus.INVALIDATED) {
                invalidated.add(parentScale.name());
            }
            final List<ScaleRelationExtractor.Parent> parents = new ArrayList<>();
            for (final TopologyCandidate candidate : analysis.candidates()) {
                final String key = identity.key(candidate);
                parents.add(new ScaleRelationExtractor.Parent(candidate, key, identity.version(candidate, List.of())));
                parentSlots.put(ScaleRelationLineage.parentRef(parentScale.name(), key), parentScale.name() + "|"
                        + candidate.startBarIndex() + "|" + candidate.direction() + "|" + candidate.grammar());
            }
            parentCandidates += parents.size();
            final ScaleRelationExtractor.Result result = extractor.extract(parentScale, childScale, parents,
                    tapes.get(i + 1), series);
            generated.addAll(result.edges());
            legs += result.legsChecked();
            truncatedLegs += result.decompositionLegsTruncated();
        }
        final List<ScaleRelation.Edge> ordered = new ArrayList<>(generated);
        // 最新的证据优先，然后是整体顺序，因此标签是确定性的，会丢弃最旧的关系，而不是任意选择的一部分关系。
        ordered.sort(Comparator.comparingInt(ScaleRelation.Edge::availableAt)
                .reversed()
                .thenComparing(ScaleRelation.Edge::parentScale)
                .thenComparing(ScaleRelation.Edge::key));
        final int retainedCount = Math.min(policy.edgeCap(), ordered.size());
        final List<ScaleRelation.Edge> retained = new ArrayList<>(ordered.subList(0, retainedCount));
        final Set<String> omitted = new HashSet<>();
        for (final ScaleRelation.Edge edge : ordered.subList(retainedCount, ordered.size())) {
            omitted.add(edge.key());
        }
        final ScaleRelation.Coverage coverage = new ScaleRelation.Coverage(parentCandidates, legs, ordered.size(),
                retainedCount, ordered.size() - retainedCount, policy.edgeCap(), truncatedLegs);
        return new Observed(retained, omitted, parentSlots, invalidated, coverage);
    }

    private ScaleRelation.Coverage emptyCoverage() {
        return new ScaleRelation.Coverage(0, 0, 0, 0, 0, policy.edgeCap(), 0);
    }

    private boolean childEvidencePresent(final ScaleRelation.Edge edge, final List<List<ConfirmedPivot>> tapes) {
        int childRank = -1;
        for (final ScaleRelation.Scale scale : scales) {
            if (scale.name().equals(edge.childScale())) {
                childRank = scale.rank();
            }
        }
        if (childRank < 0) {
            return false;
        }
        final List<ConfirmedPivot> tape = tapes.get(childRank);
        for (final ConfirmedPivot pivot : edge.childPivots()) {
            boolean found = false;
            for (final ConfirmedPivot candidate : tape) {
                if (candidate.pivotIndex() == pivot.pivotIndex()) {
                    found = candidate.type() == pivot.type() && candidate.price().compareTo(pivot.price()) == 0;
                    break;
                }
                if (candidate.pivotIndex() > pivot.pivotIndex()) {
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }
}
