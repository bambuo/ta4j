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
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

import org.ta4j.core.BarSeries;

/**
 * 将已声明的规模链重复一次，并针对每个父级候选者和每个选定的 {@link CorrectiveFamily} 配置文件，从
 * {@link ScaleRelationExtractor} 边缘中构建出一个因果判断。
 *
 * <p>
 * 层级逻辑在此不再重复：父级数据来源于更粗略的 {@link TopologyAnalyzer} 层级的结果，子级数据来自同一提取器，因果确认过程与
 * {@link ScaleRelationStudy} 相同，而校准数据则来自 {@link StudyRunner} 层级。
 * 该研究仅选择每个父语法规则所测试的子语法规则。
 * 需要相同父语法和子语法（常规和扩展平面）的配置文件共享一个提取路径；具有不同子级别的配置文件将获得自己的提取路径和自己的边缘预算，因此一个配置文件的更改不会影响到另一个配置文件的证据。
 * 即使没有任何子证据，父证据仍然会被认定有效（{@code shape-compatible} 与所有 {@code no-evidence}
 * 的腿）；证据的缺失并不能说明任何问题。
 *
 * <p>
 * 边界：该政策的边缘上限和分解边界适用于每个提取组；每当某个组的搜索未完成时，那些尚未被其边界框验证或排除的 verdicts 将被视为
 * {@code unavailable}。
 *
 * @since 0.27.1
 */
final class CorrectiveFamilyStudy {

    /** 为什么一个判决成为或停止成为当前的观点 */
    enum Reason {
        /** 对判决的首次观察 */
        OBSERVED,
        /** 相同的配置文件和父级，新的状态或证据。 */
        REVISED,
        /** 父候选者不再被报告 */
        RETIRED,
        /** 父级比例被明确无效。 */
        PARENT_INVALIDATED
    }

    /**
     * 在现行裁决中发生了一项不可更改的变化。
     *
     * @param asOfIndex 观察 K 线索引
     * @param lifecycle 该判决是否成为或停止生效
     * @param reason    原因
     * @param verdict   该裁决版本涉及的内容
     */
    record Event(int asOfIndex, ScaleRelation.Lifecycle lifecycle, Reason reason, CorrectiveFamily.Verdict verdict) {
        Event {
            Objects.requireNonNull(lifecycle, "lifecycle");
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(verdict, "verdict");
        }
    }

    /**
     * 对某一组数据在某一观察点进行了精确的提取和记录。
     *
     * @param group    群体身份
     * @param coverage 提取覆盖范围
     */
    record GroupCoverage(String group, ScaleRelation.Coverage coverage) {
        GroupCoverage {
            Objects.requireNonNull(group, "group");
            Objects.requireNonNull(coverage, "coverage");
        }
    }

    /**
     * 一个观察结果改变了判决集或某个组的覆盖范围。
     *
     * @param partition K 线的分区名称
     * @param asOfIndex 观察 K 线索引
     * @param asOfTime  观测所用 K 线的结束时间
     * @param coverage  按组顺序排列每个组的覆盖范围
     * @param events    本次观察中的裁决生命周期事件
     */
    record Frame(String partition, int asOfIndex, Instant asOfTime, List<GroupCoverage> coverage, List<Event> events) {
        Frame {
            coverage = List.copyOf(coverage);
            events = List.copyOf(events);
        }
    }

    /** 具有相同的父语法和子语法签名的配置文件。 */
    record Group(String id, TopologyGrammar parentGrammar, List<TopologyGrammar> childGrammars,
            List<CorrectiveFamily.Spec> specs) {
        Group {
            childGrammars = List.copyOf(childGrammars);
            specs = List.copyOf(specs);
        }
    }

    /**
     * 为什么家庭研究拒绝了一项允许儿童序列跳过内部枢轴点的政策。
     */
    static final String INTERIOR_REJECTION = "corrective-family experiments require contiguous child subdivision:"
            + " interior anchors must be contiguous because a family child sequence may not skip pivots"
            + " (a skipped interior pair would hide extra waves inside a leg)";

    private final List<ScaleRelation.Scale> scales;
    private final List<ScaleRelationStudy.ScaleInput> inputs;
    private final List<Group> groups;
    private final List<RelationshipRule> childRules;
    private final List<ScaleRelation.Policy> policies;
    private final int maxCompositions;
    private final StudyRunner.Partitions partitions;
    private final ScaleRelationExtractor.Identity identity;

    /**
     * @param inputs          有序的刻度，父级优先
     * @param basePolicy      每个群组共有的内部边界、边缘上限和分解界限。
     * @param childRules      每个子分解规则必须得到满足
     * @param identity        候选项身份
     * @param partitions      分区协议
     * @param specs           选定的个人资料，至少一个，无重复的个人资料
     * @param maxCompositions 大多数组合都有一个评分列表。
     */
    CorrectiveFamilyStudy(final List<ScaleRelationStudy.ScaleInput> inputs, final ScaleRelation.Policy basePolicy,
            final List<RelationshipRule> childRules, final ScaleRelationExtractor.Identity identity,
            final StudyRunner.Partitions partitions, final List<CorrectiveFamily.Spec> specs,
            final int maxCompositions) {
        this.inputs = List.copyOf(Objects.requireNonNull(inputs, "inputs"));
        final List<ScaleRelation.Scale> declared = new ArrayList<>(this.inputs.size());
        for (int i = 0; i < this.inputs.size(); i++) {
            declared.add(new ScaleRelation.Scale(this.inputs.get(i).name(), i));
        }
        this.scales = ScaleRelation.validateScales(declared);
        ScaleRelation.validateLinks(scales, ScaleRelation.adjacentLinks(scales));
        Objects.requireNonNull(basePolicy, "basePolicy");
        if (basePolicy.interior() != ScaleRelation.Interior.CONTIGUOUS) {
            throw new IllegalArgumentException(INTERIOR_REJECTION);
        }
        this.identity = Objects.requireNonNull(identity, "identity");
        this.partitions = Objects.requireNonNull(partitions, "partitions");
        if (maxCompositions < 1) {
            throw new IllegalArgumentException("maxCompositions must be positive");
        }
        this.maxCompositions = maxCompositions;
        this.groups = groupSpecs(Objects.requireNonNull(specs, "specs"));
        this.childRules = List.copyOf(Objects.requireNonNull(childRules, "childRules"));
        final List<ScaleRelation.Policy> builtPolicies = new ArrayList<>(groups.size());
        for (final Group group : groups) {
            final List<TopologyGrammar> signature = group.childGrammars();
            builtPolicies.add(new ScaleRelation.Policy(group.parentGrammar(), basePolicy.interior(),
                    basePolicy.edgeCap(), basePolicy.maxDecompositionsPerLeg(), basePolicy.nodeBudgetPerLeg(),
                    (parent, leg) -> parent == group.parentGrammar() && leg < signature.size()
                            ? List.of(signature.get(leg))
                            : List.of()));
        }
        this.policies = List.copyOf(builtPolicies);
    }

    /**
     * @param specs 选定配置文件
     * @return 按 ID 顺序对提取组进行排序，每个组按其顺序保留其配置文件。
     */
    static List<Group> groupSpecs(final List<CorrectiveFamily.Spec> specs) {
        if (specs.isEmpty()) {
            throw new IllegalArgumentException("at least one corrective-family profile is required");
        }
        final Set<CorrectiveFamily.Profile> seen = new HashSet<>();
        final Map<String, List<CorrectiveFamily.Spec>> byId = new TreeMap<>();
        final Map<String, CorrectiveFamily.Profile> exemplar = new LinkedHashMap<>();
        for (final CorrectiveFamily.Spec spec : specs) {
            if (!seen.add(spec.profile())) {
                throw new IllegalArgumentException("duplicate corrective-family profile " + spec.profile().id());
            }
            final String id = groupId(spec.profile());
            byId.computeIfAbsent(id, key -> new ArrayList<>()).add(spec);
            exemplar.putIfAbsent(id, spec.profile());
        }
        final List<Group> groups = new ArrayList<>(byId.size());
        for (final Map.Entry<String, List<CorrectiveFamily.Spec>> entry : byId.entrySet()) {
            final CorrectiveFamily.Profile profile = exemplar.get(entry.getKey());
            groups.add(new Group(entry.getKey(), profile.parentGrammar(), profile.childGrammars(), entry.getValue()));
        }
        return List.copyOf(groups);
    }

    /** @return 个人资料提取签名的身份 */
    static String groupId(final CorrectiveFamily.Profile profile) {
        final List<String> children = new ArrayList<>();
        for (final TopologyGrammar grammar : profile.childGrammars()) {
            children.add(grammar.name().toLowerCase(Locale.ROOT).replace('_', '-'));
        }
        return profile.parentGrammar().name().toLowerCase(Locale.ROOT).replace('_', '-') + ">"
                + String.join(",", children);
    }

    /** @return 按报告顺序排列的提取组 */
    List<Group> groups() {
        return groups;
    }

    /**
     * 在 {@code [start, end]} 时重新运行研究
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
        for (final ScaleRelationStudy.ScaleInput input : inputs) {
            replayList.add(replays.replay(series, input.detector(), end));
        }
        final TopologyAnalyzer analyzer = new TopologyAnalyzer();
        final List<ScaleRelationExtractor> extractors = new ArrayList<>(groups.size());
        for (final ScaleRelation.Policy policy : policies) {
            extractors.add(new ScaleRelationExtractor(policy, childRules, identity));
        }
        final Map<String, CorrectiveFamily.Verdict> active = new TreeMap<>();
        List<GroupCoverage> lastCoverage = emptyCoverage();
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
                final Set<String> invalidated = new HashSet<>();
                final Map<String, CorrectiveFamily.Verdict> current = new TreeMap<>();
                final List<GroupCoverage> coverage = new ArrayList<>(groups.size());
                for (int g = 0; g < groups.size(); g++) {
                    coverage.add(
                            observeGroup(g, extractors.get(g), analyzer, series, index, tapes, invalidated, current));
                }
                final List<Event> events = advance(index, active, current, invalidated);
                if (!events.isEmpty() || !coverage.equals(lastCoverage)) {
                    sink.accept(new Frame(partitions.entries().get(partitionIndex).name(), index,
                            series.getBar(index).getEndTime(), coverage, events));
                    emitted++;
                    lastCoverage = coverage;
                }
            }
            if (index == end) {
                break;
            }
        }
        return emitted;
    }

    private List<GroupCoverage> emptyCoverage() {
        final List<GroupCoverage> empty = new ArrayList<>(groups.size());
        for (int g = 0; g < groups.size(); g++) {
            empty.add(new GroupCoverage(groups.get(g).id(),
                    new ScaleRelation.Coverage(0, 0, 0, 0, 0, policies.get(g).edgeCap(), 0)));
        }
        return empty;
    }

    private GroupCoverage observeGroup(final int groupIndex, final ScaleRelationExtractor extractor,
            final TopologyAnalyzer analyzer, final BarSeries series, final int index,
            final List<List<ConfirmedPivot>> tapes, final Set<String> invalidated,
            final Map<String, CorrectiveFamily.Verdict> sink) {
        final Group group = groups.get(groupIndex);
        final ScaleRelation.Policy policy = policies.get(groupIndex);
        final List<ScaleRelation.Edge> generated = new ArrayList<>();
        final List<Map.Entry<ScaleRelation.Scale, List<ScaleRelationExtractor.Parent>>> parentsByScale = new ArrayList<>();
        int parentCandidates = 0;
        int legs = 0;
        int truncatedLegs = 0;
        for (int i = 0; i + 1 < scales.size(); i++) {
            final ScaleRelation.Scale parentScale = scales.get(i);
            final TopologyAnalysis analysis = analyzer.analyze(group.parentGrammar(), tapes.get(i), index);
            if (analysis.status() == TopologyStatus.INVALIDATED) {
                invalidated.add(invalidationKey(group.parentGrammar(), parentScale.name()));
            }
            final List<ScaleRelationExtractor.Parent> parents = new ArrayList<>();
            for (final TopologyCandidate candidate : analysis.candidates()) {
                parents.add(new ScaleRelationExtractor.Parent(candidate, identity.key(candidate),
                        identity.version(candidate, List.of())));
            }
            parentCandidates += parents.size();
            parentsByScale.add(Map.entry(parentScale, parents));
            final ScaleRelationExtractor.Result result = extractor.extract(parentScale, scales.get(i + 1), parents,
                    tapes.get(i + 1), series);
            generated.addAll(result.edges());
            legs += result.legsChecked();
            truncatedLegs += result.decompositionLegsTruncated();
        }
        final List<ScaleRelation.Edge> ordered = new ArrayList<>(generated);
        ordered.sort(Comparator.comparingInt(ScaleRelation.Edge::availableAt)
                .reversed()
                .thenComparing(ScaleRelation.Edge::parentScale)
                .thenComparing(ScaleRelation.Edge::key));
        final int retainedCount = Math.min(policy.edgeCap(), ordered.size());
        final List<ScaleRelation.Edge> retained = ordered.subList(0, retainedCount);
        final ScaleRelation.Coverage coverage = new ScaleRelation.Coverage(parentCandidates, legs, ordered.size(),
                retainedCount, ordered.size() - retainedCount, policy.edgeCap(), truncatedLegs);
        final boolean complete = !coverage.incomplete();
        for (final Map.Entry<ScaleRelation.Scale, List<ScaleRelationExtractor.Parent>> entry : parentsByScale) {
            for (final ScaleRelationExtractor.Parent parent : entry.getValue()) {
                final List<ScaleRelation.Edge> own = retained.stream()
                        .filter(edge -> edge.parentScale().equals(entry.getKey().name())
                                && edge.parentCandidateKey().equals(parent.key()))
                        .toList();
                for (final CorrectiveFamily.Spec spec : group.specs()) {
                    final CorrectiveFamily.Verdict verdict = CorrectiveFamily.evaluate(spec, entry.getKey().name(),
                            parent, own, complete, maxCompositions);
                    sink.put(verdict.key(), verdict);
                }
            }
        }
        return new GroupCoverage(group.id(), coverage);
    }

    static List<Event> advance(final int index, final Map<String, CorrectiveFamily.Verdict> active,
            final Map<String, CorrectiveFamily.Verdict> current, final Set<String> invalidated) {
        final List<Event> events = new ArrayList<>();
        for (final Map.Entry<String, CorrectiveFamily.Verdict> previous : active.entrySet()) {
            if (!current.containsKey(previous.getKey())) {
                final CorrectiveFamily.Verdict verdict = previous.getValue();
                events.add(new Event(index, ScaleRelation.Lifecycle.ENDED,
                        invalidated.contains(
                                invalidationKey(verdict.spec().profile().parentGrammar(), verdict.parentScale()))
                                        ? Reason.PARENT_INVALIDATED
                                        : Reason.RETIRED,
                        verdict));
            }
        }
        for (final Map.Entry<String, CorrectiveFamily.Verdict> entry : current.entrySet()) {
            final CorrectiveFamily.Verdict before = active.get(entry.getKey());
            if (before == null) {
                events.add(new Event(index, ScaleRelation.Lifecycle.ACTIVE, Reason.OBSERVED, entry.getValue()));
            } else if (!before.version().equals(entry.getValue().version())) {
                events.add(new Event(index, ScaleRelation.Lifecycle.ACTIVE, Reason.REVISED, entry.getValue()));
            }
        }
        active.clear();
        active.putAll(current);
        return events;
    }

    /**
     * 无效化是一个父语法在某一尺度上的属性：{@code MOTIVE_5} 级别的无效化不得重新标记仅在同一尺度上不再被报告的
     * {@code CORRECTIVE_3} 级别的父语法。
     */
    static String invalidationKey(final TopologyGrammar parentGrammar, final String parentScale) {
        return parentGrammar.name() + '@' + parentScale;
    }
}
