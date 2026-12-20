/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.analysis.elliott.swing.SwingDetector;
import org.ta4j.core.analysis.elliott.swing.SwingPivotType;

/**
 * 包级私有，协议无关的第 3 阶段研究引擎。
 *
 * <p>
 * 调用者提供检测器、语法和关系规则。运行者仅评估在提供的锁定区域内的 K
 * 线，从不查询真实锚点或运行时注册表。具有确认意识的内核始终通过“截至当前”的视角进行评估。
 * </p>
 *
 * <p>
 * 实际数据的执行是故意由调用者控制的：在示例/测试数据平面中加载一个类路径或文件支持的 {@link BarSeries}，然后调用
 * {@link #evaluateAndWrite(String, BarSeries, int, int, Path)}。这个核心测试范围不会下载或生成市场数据。
 * </p>
 *
 * @since 0.25.1
 */
final class StudyRunner {

    /**
     * 在内核默认配置中使用的来源令牌。这不是内容哈希：冻结协议测试资源会记录其自身的指纹。 报告绝不能伪造摘要
     */
    private static final String DEFAULT_FINGERPRINT = "in-kernel-default-unpinned";

    private final Supplier<SwingDetector> detectorFactory;
    private final List<TopologyGrammar> grammars;
    private final List<RelationshipRule> rules;
    private final List<RuleAblation.Mode> ablationModes;
    private static final List<String> STRUCTURAL_COMPETING_MODES = List.of("3+3", "5+5", "change-point-baseline");
    private static final List<TopologyGrammar> NULL_GRAMMARS = List.of(TopologyGrammar.MOTIVE_5,
            TopologyGrammar.CYCLE_5_3);

    private final Configuration configuration;

    StudyRunner(final Supplier<SwingDetector> detectorFactory, final List<TopologyGrammar> grammars,
            final List<RelationshipRule> rules) {
        this(detectorFactory, grammars, rules, Configuration.lockedDefault());
    }

    StudyRunner(final Supplier<SwingDetector> detectorFactory, final List<TopologyGrammar> grammars,
            final List<RelationshipRule> rules, final Configuration configuration) {
        this(detectorFactory, grammars, rules, configuration, false);
    }

    private StudyRunner(final Supplier<SwingDetector> detectorFactory, final List<TopologyGrammar> grammars,
            final List<RelationshipRule> rules, final Configuration configuration,
            final boolean frozenAblationProtocol) {
        this.detectorFactory = Objects.requireNonNull(detectorFactory, "detectorFactory");
        this.grammars = validateGrammars(grammars);
        this.rules = validateRules(rules);
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.ablationModes = frozenAblationProtocol ? RuleAblation.frozenModes(this.rules)
                : RuleAblation.modes(this.rules);
    }

    /**
     * 创建一个预加载了预注册的经典关系阶梯的 Runner（三个硬性规则加上协议配置的波 5 发散动量），应用于推动浪和循环语法。
     *
     * <p>
     * 这是冻结测试平台工具包专用的执行界面。规则和语法类型属于该工具包的内部内容。
     * </p>
     *
     * @param detectorFactory      主要检测器供应商
     * @param wave5MomentumFactory 每序列动量指标工厂
     * @param configuration        锁定研究配置
     * @param declaredAblationSet  协议声明的冻结消融标签
     * @return 与提供的配置相关的运行器限制；
     * @since 0.25.1
     */
    static StudyRunner frozenPreregistered(final Supplier<SwingDetector> detectorFactory,
            final Function<BarSeries, Indicator<Num>> wave5MomentumFactory, final Configuration configuration,
            final List<String> declaredAblationSet) {
        final List<String> declared = List.copyOf(Objects.requireNonNull(declaredAblationSet, "declaredAblationSet"));
        if (!RuleAblation.frozenModeNames().equals(declared)) {
            throw new IllegalArgumentException("declaredAblationSet must match the frozen protocol ladder");
        }
        return new StudyRunner(detectorFactory, List.of(TopologyGrammar.MOTIVE_5, TopologyGrammar.CYCLE_5_3),
                ClassicalRelationshipRules.classicalRelationships(wave5MomentumFactory), configuration, true);
    }

    /**
     * 在提供的索引范围内评估已锁定的研究。
     *
     * @param series    源 K 线
     * @param fromIndex 第一个被请求的索引，包括在内
     * @param toIndex   最后一次请求的索引，包括在内
     * @return 不可修改的研究报告
     */
    StudyReport evaluate(final BarSeries series, final int fromIndex, final int toIndex) {
        return evaluate("series", series, fromIndex, toIndex);
    }

    /**
     * 评估并持续跟踪一个名为资产的确定性 JSON 报告。
     *
     * @param assetId   报告资产标识符
     * @param series    源 K 线
     * @param fromIndex 第一个被请求的索引，包括在内
     * @param toIndex   最后一次请求的索引，包括在内
     * @param path      调用者选定的输出路径
     * @return 提交给 {@code path} 的报告
     */
    StudyReport evaluateAndWrite(final String assetId, final BarSeries series, final int fromIndex, final int toIndex,
            final Path path) {
        final StudyReport report = evaluate(assetId, series, fromIndex, toIndex);
        report.write(path);
        return report;
    }

    /**
     * 评估一个名为资产的状况。该名称被记录在报告中，因此不同的转移资产可以分别识别，并且永远不会与 BTC 合并。
     *
     * @param assetId   报告资产标识符
     * @param series    源 K 线
     * @param fromIndex 第一个被请求的索引，包括在内
     * @param toIndex   最后一次请求的索引，包括在内
     * @return 不可修改的研究报告
     * @since 0.25.1
     */
    StudyReport evaluate(final String assetId, final BarSeries series, final int fromIndex, final int toIndex) {
        return evaluate(assetId, series, fromIndex, toIndex, null);
    }

    /**
     * 在将每个实际数据观测值传输给可选的观察者时，评估一个名为该资产的资产。
     *
     * <p>
     * 观察者见证了H1、H2 的消融过程、竞争过程以及探测器的鲁棒性部分；这里的空集合永远不会被导出（参见
     * {@link #replayNullMember}）。返回的报告与观察者存在或不存在时都是相同的。
     * </p>
     *
     * @param assetId   报告资产标识符
     * @param series    源 K 线
     * @param fromIndex 第一个被请求的索引，包括在内
     * @param toIndex   最后一次请求的索引，包括在内
     * @param observer  可选的观测 sink，或 {@code null}
     * @return 不可修改的研究报告
     * @since 0.25.1
     */
    StudyReport evaluate(final String assetId, final BarSeries series, final int fromIndex, final int toIndex,
            final StudyObserver observer) {
        return evaluate(assetId, series, fromIndex, toIndex, observer, DetectorReplays.uncached());
    }

    /**
     * 如 {@link #evaluate(String, BarSeries, int, int, StudyObserver)} 所示，从
     * {@code replays} 中重新绘制 {@code series}
     * 的每个检测器重放，因此需要再次进行相同因果观察的调用者可以重用这些观察结果，而无需重新检测。
     *
     * @param assetId   报告资产标识符
     * @param series    源 K 线
     * @param fromIndex 第一个被请求的索引，包括在内
     * @param toIndex   最后一次请求的索引，包括在内
     * @param observer  可选的观测 sink，或 {@code null}
     * @param replays   与 {@code series} 绑定的重放缓存
     * @return 不可修改的研究报告
     * @since 0.27.1
     */
    StudyReport evaluate(final String assetId, final BarSeries series, final int fromIndex, final int toIndex,
            final StudyObserver observer, final DetectorReplays replays) {
        if (assetId == null || assetId.isBlank()) {
            throw new IllegalArgumentException("assetId must not be blank");
        }
        Objects.requireNonNull(series, "series");
        validateRange(series, fromIndex, toIndex);
        configuration.partitions().assertCalibrationConfiguration();

        final int start = Math.max(fromIndex, series.getBeginIndex());
        final int end = Math.min(toIndex, series.getEndIndex());
        final List<StudyReport.ModeReport> h1Modes = new ArrayList<>();
        // H1 正是预注册的 MOTIVE_5 拓扑声明；其他调用语法属于下方的竞争语法部分，绝不得出现在推动浪标签假设报告中。
        h1Modes.add(evaluateTopologyMode(series, start, end, configuration.partitions(), detectorFactory,
                TopologyGrammar.MOTIVE_5, "topology-only", observer,
                realScope("h1", "topology-only", TopologyGrammar.MOTIVE_5.name(), List.of()), replays));

        final List<StudyReport.ModeReport> ablations = new ArrayList<>();
        final List<StudyReport.AmbiguousCandidateEvidence> ambiguousCandidateEvidence = new ArrayList<>();
        for (final RuleAblation.Mode mode : ablationModes) {
            ablations.add(evaluateMode(series, start, end, configuration.partitions(), detectorFactory,
                    TopologyGrammar.CYCLE_5_3, mode.name(), mode.rules(),
                    "classical-all".equals(mode.name()) ? ambiguousCandidateEvidence : null, observer,
                    realScope("h2", mode.name(), TopologyGrammar.CYCLE_5_3.name(), activeRuleIds(mode.rules())),
                    replays));
        }

        final List<StudyReport.ModeReport> competing = new ArrayList<>();
        final Set<String> competingNames = new LinkedHashSet<>();
        if (configuration.competingModes() != null) {
            // 一个冻结的协议会严格执行其声明的竞争集合；
            // 未声明的内核实验不计入报告范围内。
            competingNames.addAll(configuration.competingModes());
        } else {
            for (final TopologyGrammar grammar : TopologyGrammar.values()) {
                competingNames.add(grammar.name());
            }
            for (final TopologyGrammar grammar : grammars) {
                competingNames.add(grammar.name());
            }
            competingNames.addAll(STRUCTURAL_COMPETING_MODES);
        }
        for (final String grammarName : competingNames) {
            final StudyReport.ModeReport mode;
            if ("change-point-baseline".equals(grammarName)) {
                mode = evaluateChangePointBaseline(series, start, end, configuration.partitions(), observer,
                        realScope("competing", "competing-change-point-baseline", "change-point-baseline", List.of()));
            } else {
                final TopologyGrammar grammar = parseKernelGrammar(grammarName);
                if (grammar != null) {
                    mode = evaluateTopologyMode(series, start, end, configuration.partitions(), detectorFactory,
                            grammar, "competing-" + grammarName, observer,
                            realScope("competing", "competing-" + grammarName, grammarName, List.of()), replays);
                } else {
                    mode = evaluateAlternativeGrammar(series, start, end, configuration.partitions(), detectorFactory,
                            grammarName, observer,
                            realScope("competing", "competing-" + grammarName, grammarName, List.of()), replays);
                }
            }
            competing.add(mode);
        }

        final StudyReport.RobustnessReport robustness = DetectorRobustnessMatrix.evaluate(series, start, end,
                configuration.partitions(), configuration.robustnessDetectors(), observer, replays);
        final List<StudyReport.NullReport> nullReports = evaluateNulls(series, start, end);
        final StudyReport.HypothesisReport h1 = new StudyReport.HypothesisReport("H1", TopologyGrammar.MOTIVE_5.name(),
                h1Modes);
        // H2 模式实际上就是预注册的消融阶梯，其第一级已经是仅基于拓扑结构的基线。
        final StudyReport.HypothesisReport h2 = new StudyReport.HypothesisReport("H2", TopologyGrammar.CYCLE_5_3.name(),
                ablations);
        final List<StudyReport.PartitionSpec> partitionSpecs = configuration.partitions()
                .entries()
                .stream()
                .map(entry -> new StudyReport.PartitionSpec(entry.name(), entry.start(), entry.end()))
                .toList();
        return new StudyReport(assetId, configuration.protocolFingerprint(), configuration.seed(),
                configuration.primaryDetector(), partitionSpecs, configuration.partitions().forbiddenCalibrationStart(),
                h1, h2, competing, ablations, robustness, nullReports, ambiguousCandidateEvidence);
    }

    private StudyObserver.Scope realScope(final String section, final String mode, final String grammar,
            final List<String> activeRules) {
        return StudyObserver.Scope.real(section, mode, grammar, activeRules, configuration.primaryDetector());
    }

    private List<StudyReport.NullReport> evaluateNulls(final BarSeries source, final int start, final int end) {
        final List<StudyReport.NullReport> reports = new ArrayList<>();
        final Partitions partitions = configuration.partitions();
        for (final int blockLength : configuration.nullBlockLengths()) {
            final Map<TopologyGrammar, List<MetricAccumulator>> totalsByGrammar = new LinkedHashMap<>();
            final Map<TopologyGrammar, List<List<MetricAccumulator>>> memberTotalsByGrammar = new LinkedHashMap<>();
            for (final TopologyGrammar grammar : NULL_GRAMMARS) {
                totalsByGrammar.put(grammar, newAccumulators(List.of(), partitions));
                final List<List<MetricAccumulator>> memberTotals = new ArrayList<>(configuration.nullEnsembleSize());
                for (int memberIndex = 0; memberIndex < configuration.nullEnsembleSize(); memberIndex++) {
                    memberTotals.add(newAccumulators(List.of(), partitions));
                }
                memberTotalsByGrammar.put(grammar, memberTotals);
            }
            final List<List<MetricAccumulator>> h2Totals = new ArrayList<>(ablationModes.size());
            final List<List<List<MetricAccumulator>>> h2MemberTotals = new ArrayList<>(ablationModes.size());
            for (final RuleAblation.Mode mode : ablationModes) {
                h2Totals.add(newAccumulators(mode.rules(), partitions));
                final List<List<MetricAccumulator>> memberTotals = new ArrayList<>(configuration.nullEnsembleSize());
                for (int memberIndex = 0; memberIndex < configuration.nullEnsembleSize(); memberIndex++) {
                    memberTotals.add(newAccumulators(mode.rules(), partitions));
                }
                h2MemberTotals.add(memberTotals);
            }
            replayNullOutcomes(source, start, end, blockLength, -1, null,
                    (partition, memberIndex, grammar, topologyMetrics, modeMetrics) -> {
                        totalsByGrammar.get(grammar).get(partition).mergeFrom(topologyMetrics);
                        memberTotalsByGrammar.get(grammar).get(memberIndex).get(partition).mergeFrom(topologyMetrics);
                        for (int modeIndex = 0; modeIndex < modeMetrics.size(); modeIndex++) {
                            h2Totals.get(modeIndex).get(partition).mergeFrom(modeMetrics.get(modeIndex));
                            h2MemberTotals.get(modeIndex)
                                    .get(memberIndex)
                                    .get(partition)
                                    .mergeFrom(modeMetrics.get(modeIndex));
                        }
                    });
            for (final TopologyGrammar grammar : NULL_GRAMMARS) {
                final List<StudyReport.NullModeReport> modes = grammar == TopologyGrammar.CYCLE_5_3
                        ? nullModeReports(ablationModes, h2Totals, h2MemberTotals, partitions)
                        : List.of();
                reports.add(new StudyReport.NullReport(grammar.name(), blockLength, configuration.nullEnsembleSize(),
                        configuration.seed(), metrics(totalsByGrammar.get(grammar), partitions),
                        memberMetrics(memberTotalsByGrammar.get(grammar), partitions), modes));
            }
        }
        return List.copyOf(reports);
    }

    /**
     * 仅重新生成一个已配置的空集合成员，并通过精确的每个分区因果前缀、索引转换以及完整集合评估中的简并单条语义来重现它。
     *
     * <p>
     * 返回的每个分区指标等于该成员在完整报告的空部分中的条目。可选的观察者仅接收该成员的所有观测数据；不会生成或导出其他成员的数据。
     * </p>
     *
     * @param series      源 K 线
     * @param fromIndex   第一个被请求的索引，包括在内
     * @param toIndex     最后一次请求的索引，包括在内
     * @param blockLength 配置为空的块长度
     * @param memberIndex 配置好的集合成员索引
     * @param observer    可选的观测 sink，或 {@code null}
     * @return 基于空语法和H2 消融模式的成员指标
     * @since 0.25.1
     */
    List<NullMemberReplay> replayNullMember(final BarSeries series, final int fromIndex, final int toIndex,
            final int blockLength, final int memberIndex, final StudyObserver observer) {
        Objects.requireNonNull(series, "series");
        validateRange(series, fromIndex, toIndex);
        configuration.partitions().assertCalibrationConfiguration();
        if (!configuration.nullBlockLengths().contains(blockLength)) {
            throw new IllegalArgumentException("blockLength " + blockLength + " is not configured; expected one of "
                    + configuration.nullBlockLengths());
        }
        if (memberIndex < 0 || memberIndex >= configuration.nullEnsembleSize()) {
            throw new IllegalArgumentException(
                    "memberIndex must be in [0, " + configuration.nullEnsembleSize() + "), was " + memberIndex);
        }
        final Partitions partitions = configuration.partitions();
        final Map<TopologyGrammar, List<MetricAccumulator>> topology = new LinkedHashMap<>();
        for (final TopologyGrammar grammar : NULL_GRAMMARS) {
            topology.put(grammar, newAccumulators(List.of(), partitions));
        }
        final List<List<MetricAccumulator>> modes = new ArrayList<>(ablationModes.size());
        for (final RuleAblation.Mode mode : ablationModes) {
            modes.add(newAccumulators(mode.rules(), partitions));
        }
        replayNullOutcomes(series, Math.max(fromIndex, series.getBeginIndex()), Math.min(toIndex, series.getEndIndex()),
                blockLength, memberIndex, observer,
                (partition, ignoredMemberIndex, grammar, topologyMetrics, modeMetrics) -> {
                    topology.get(grammar).get(partition).mergeFrom(topologyMetrics);
                    for (int modeIndex = 0; modeIndex < modeMetrics.size(); modeIndex++) {
                        modes.get(modeIndex).get(partition).mergeFrom(modeMetrics.get(modeIndex));
                    }
                });
        final List<NullMemberReplay> replays = new ArrayList<>(NULL_GRAMMARS.size() + ablationModes.size());
        for (final TopologyGrammar grammar : NULL_GRAMMARS) {
            replays.add(new NullMemberReplay(grammar.name(), null, List.of(),
                    memberMetrics(List.of(topology.get(grammar)), partitions, memberIndex)));
        }
        for (int modeIndex = 0; modeIndex < ablationModes.size(); modeIndex++) {
            final RuleAblation.Mode mode = ablationModes.get(modeIndex);
            replays.add(new NullMemberReplay(TopologyGrammar.CYCLE_5_3.name(), mode.name(), activeRuleIds(mode.rules()),
                    memberMetrics(List.of(modes.get(modeIndex)), partitions, memberIndex)));
        }
        return List.copyOf(replays);
    }

    /**
     * 接收到一个分区的全新记录指标，以及一个空语法，按确定的评估顺序进行传递。
     */
    @FunctionalInterface
    private interface NullOutcomeSink {
        void accept(int partitionIndex, int memberIndex, TopologyGrammar grammar, MetricAccumulator topologyMetrics,
                List<MetricAccumulator> modeMetrics);
    }

    /**
     * 在无需预测的情况下，对空集合进行驱动，并应用于分区前缀。
     *
     * @param selectedMember 成员单独再生，或者 {@code -1} 用于完整的配置好的组合
     */
    private void replayNullOutcomes(final BarSeries source, final int start, final int end, final int blockLength,
            final int selectedMember, final StudyObserver observer, final NullOutcomeSink sink) {
        // 在系列记录开始或结束之前的评估窗口中，没有实际意义。
        // 拓扑学；无论如何，生成完整的零序列集合时，需要将非空的零分区与空的实数分区进行比较。相反，应该让两边都保持对称性的空状态。
        if (start > end) {
            return;
        }
        final Partitions partitions = configuration.partitions();
        final int sourceBegin = source.getBeginIndex();
        final BarSeries causalSource = subSeriesThrough(source, sourceBegin, end);
        // 无预测性采样：每个分区的样本仅来自该分区最后一栏中可用的数据，因此，校准分区的空基线永远无法包含验证或保留样本。共享的种子确保了不同磁带上的 RNG
        // 流在各个分区中保持一致。
        for (int partitionIndex = 0; partitionIndex < partitions.entries().size(); partitionIndex++) {
            final int partitionLastBar = lastBarInPartition(causalSource, partitions, partitionIndex);
            if (partitionLastBar < causalSource.getBeginIndex()) {
                continue;
            }
            if (partitionLastBar == causalSource.getBeginIndex()) {
                recordSingleBarNullPartition(causalSource, sourceBegin, partitionIndex, partitionLastBar, start,
                        blockLength, selectedMember, observer, sink);
                continue;
            }
            final BarSeries truncated = subSeriesThrough(causalSource, causalSource.getBeginIndex(), partitionLastBar);
            final int partition = partitionIndex;
            if (selectedMember < 0) {
                BlockBootstrapNulls.forEachMember(truncated, blockLength, configuration.nullEnsembleSize(),
                        configuration.seed(), (memberIndex, member) -> recordNullMember(member, memberIndex, partition,
                                blockLength, start, sourceBegin, observer, sink));
            } else {
                recordNullMember(
                        BlockBootstrapNulls.member(truncated, blockLength, configuration.seed(), selectedMember),
                        selectedMember, partition, blockLength, start, sourceBegin, observer, sink);
            }
        }
    }

    private void recordNullMember(final BarSeries member, final int memberIndex, final int partition,
            final int blockLength, final int start, final int sourceBegin, final StudyObserver observer,
            final NullOutcomeSink sink) {
        if (observer != null) {
            observer.nullTape(blockLength, memberIndex, configuration.partitions().entries().get(partition).name(),
                    sourceBegin, member);
        }
        final Partitions partitions = configuration.partitions();
        final ConfirmationTracker.CausalReplay replay = observeReplay(member);
        // 成员是新建的系列结构，重新基于索引
        // 0；所请求的窗口保持在源坐标中，并且在记录之前必须进行平移。每个成员的临时存储器和语法规则确保了标签稳定性在系列成员之间不会丢失。
        for (final TopologyGrammar grammar : NULL_GRAMMARS) {
            final List<MetricAccumulator> memberAccumulators = newAccumulators(List.of(), partitions);
            final List<List<MetricAccumulator>> modeAccumulators = new ArrayList<>(ablationModes.size());
            final List<TopologyRecording> recordings = new ArrayList<>(1 + ablationModes.size());
            recordings.add(new TopologyRecording(List.of(), memberAccumulators,
                    nullScope(grammar.name(), grammar.name(), List.of(), blockLength, memberIndex)));
            if (grammar == TopologyGrammar.CYCLE_5_3) {
                for (final RuleAblation.Mode mode : ablationModes) {
                    final List<MetricAccumulator> modeMetrics = newAccumulators(mode.rules(), partitions);
                    modeAccumulators.add(modeMetrics);
                    recordings.add(new TopologyRecording(mode.rules(), modeMetrics, nullScope(mode.name(),
                            grammar.name(), activeRuleIds(mode.rules()), blockLength, memberIndex)));
                }
            }
            recordTopologyWithRecordings(member, Math.max(member.getBeginIndex(), start - sourceBegin),
                    member.getEndIndex(), partitions, replay, grammar, recordings, sourceBegin, observer, partition);
            final List<MetricAccumulator> modeMetrics = new ArrayList<>(modeAccumulators.size());
            for (final List<MetricAccumulator> accumulators : modeAccumulators) {
                modeMetrics.add(accumulators.get(partition));
            }
            sink.accept(partition, memberIndex, grammar, memberAccumulators.get(partition), modeMetrics);
        }
    }

    /**
     * 输出一个分区的配置空集合结果，该分区的因果前缀恰好包含一根 K 线。
     *
     * <p>
     * 冻结的静态引导过程至少需要两根 K 线，因此这样的前缀无法生成任何成员序列。真实模式仍然会观察到单根 K 线（通常记录为
     * {@code INSUFFICIENT_HISTORY}），因此每个配置的集成成员都会发出相应的简并结果；直接跳过分区会导致针对非空真实样本的报告为零。
     * </p>
     */
    private void recordSingleBarNullPartition(final BarSeries causalSource, final int sourceBegin,
            final int partitionIndex, final int partitionLastBar, final int requestedStart, final int blockLength,
            final int selectedMember, final StudyObserver observer, final NullOutcomeSink sink) {
        // 成员们被重新定位到零位，并且记录的索引偏移量也进行了调整
        // 恢复源坐标；单个前缀“bar”位于因果磁带的零点位置。
        final int recordedIndex = sourceBegin + partitionLastBar - causalSource.getBeginIndex();
        if (recordedIndex < requestedStart) {
            // 在请求的窗口之外，真实模式不会记录任何内容，因此空侧也保持对称地沉默。
            return;
        }
        final Partitions partitions = configuration.partitions();
        partitions.assertCalibrationDateAllowed(barDate(causalSource, partitionLastBar));
        final int firstMember = selectedMember < 0 ? 0 : selectedMember;
        final int lastMember = selectedMember < 0 ? configuration.nullEnsembleSize() - 1 : selectedMember;
        for (int memberIndex = firstMember; memberIndex <= lastMember; memberIndex++) {
            for (final TopologyGrammar grammar : NULL_GRAMMARS) {
                final MetricAccumulator memberMetrics = new MetricAccumulator(List.of());
                memberMetrics.recordInsufficientHistory(recordedIndex);
                final List<MetricAccumulator> modeMetrics = new ArrayList<>(ablationModes.size());
                if (observer != null) {
                    observeSingleBar(observer, causalSource, partitionIndex, partitionLastBar, recordedIndex,
                            nullScope(grammar.name(), grammar.name(), List.of(), blockLength, memberIndex));
                }
                if (grammar == TopologyGrammar.CYCLE_5_3) {
                    for (final RuleAblation.Mode mode : ablationModes) {
                        final MetricAccumulator metrics = new MetricAccumulator(mode.rules());
                        metrics.recordInsufficientHistory(recordedIndex);
                        modeMetrics.add(metrics);
                        if (observer != null) {
                            observeSingleBar(observer, causalSource, partitionIndex, partitionLastBar, recordedIndex,
                                    nullScope(mode.name(), grammar.name(), activeRuleIds(mode.rules()), blockLength,
                                            memberIndex));
                        }
                    }
                }
                sink.accept(partitionIndex, memberIndex, grammar, memberMetrics, modeMetrics);
            }
        }
    }

    private void observeSingleBar(final StudyObserver observer, final BarSeries causalSource, final int partitionIndex,
            final int partitionLastBar, final int recordedIndex, final StudyObserver.Scope scope) {
        observer.nullBar(scope, configuration.partitions().entries().get(partitionIndex).name(), recordedIndex,
                causalSource.getBar(partitionLastBar));
        observer.topology(scope, configuration.partitions().entries().get(partitionIndex).name(), recordedIndex,
                causalSource.getBar(partitionLastBar).getEndTime(), List.of(),
                TopologyAnalysis.insufficientHistory("single-bar causal prefix cannot seed a bootstrap member"),
                List.of());
    }

    private StudyObserver.Scope nullScope(final String mode, final String grammar, final List<String> activeRules,
            final int blockLength, final int memberIndex) {
        return new StudyObserver.Scope("null", mode, grammar, activeRules, configuration.primaryDetector(), blockLength,
                memberIndex);
    }

    private static BarSeries subSeriesThrough(final BarSeries series, final int start, final int inclusiveEnd) {
        if (inclusiveEnd == series.getEndIndex()) {
            return series;
        }
        return series.getSubSeries(start, Math.addExact(inclusiveEnd, 1));
    }

    /**
     * 返回属于给定分区中的最后一个 {@code series} 的 K 线，如果分区在序列中没有 K 线，则返回-1。
     */
    private static int lastBarInPartition(final BarSeries series, final Partitions partitions,
            final int partitionIndex) {
        int last = -1;
        final int begin = series.getBeginIndex();
        final int end = series.getEndIndex();
        if (begin <= end) {
            for (int index = begin;; index++) {
                if (partitionIndex(series, index, partitions) == partitionIndex) {
                    last = index;
                }
                if (index == end) {
                    break;
                }
            }
        }
        return last;
    }

    private ConfirmationTracker.CausalReplay observeReplay(final BarSeries series) {
        return observeReplay(series, detectorFactory, series.getEndIndex());
    }

    private StudyReport.ModeReport evaluateMode(final BarSeries series, final int start, final int end,
            final Partitions partitions, final Supplier<SwingDetector> factory, final TopologyGrammar grammar,
            final String mode, final List<RelationshipRule> activeRules,
            final List<StudyReport.AmbiguousCandidateEvidence> ambiguousCandidateEvidence, final StudyObserver observer,
            final StudyObserver.Scope scope, final DetectorReplays replays) {
        final List<MetricAccumulator> accumulators = newAccumulators(activeRules, ambiguousCandidateEvidence);
        final ConfirmationTracker.CausalReplay replay = replays.replay(series, factory, end);
        recordTopologyWithRecordings(series, start, end, partitions, replay, grammar,
                List.of(new TopologyRecording(activeRules, accumulators, scope)), 0, observer, ALL_PARTITIONS);
        return new StudyReport.ModeReport(mode, grammar.name(), activeRuleIds(activeRules),
                metrics(accumulators, partitions));
    }

    static StudyReport.ModeReport evaluateTopologyMode(final BarSeries series, final int start, final int end,
            final Partitions partitions, final Supplier<SwingDetector> factory, final TopologyGrammar grammar,
            final String mode, final StudyObserver observer, final StudyObserver.Scope scope,
            final DetectorReplays replays) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(partitions, "partitions");
        Objects.requireNonNull(factory, "factory");
        final List<MetricAccumulator> accumulators = newAccumulators(List.of(), partitions);
        final ConfirmationTracker.CausalReplay replay = replays.replay(series, factory, end);
        recordTopologyWithRecordings(series, start, end, partitions, replay, grammar,
                List.of(new TopologyRecording(List.of(), accumulators, scope)), 0, observer, ALL_PARTITIONS);
        return new StudyReport.ModeReport(mode, grammar.name(), List.of(), metrics(accumulators, partitions));
    }

    private record TopologyRecording(List<RelationshipRule> activeRules, List<MetricAccumulator> accumulators,
            StudyObserver.Scope scope) {
    }

    /** 观察到的分区选择器意味着每个分区都会被导出。 */
    private static final int ALL_PARTITIONS = -1;

    /**
     * 重放一个磁带。累加器总是能够看到每个分区的 K 线，但观察者只能看到 {@code observedPartition}（或所有分区的
     * {@link #ALL_PARTITIONS}）：一个空成员前缀的磁带包含了属于该分区自身磁带的早期 K 线，将这些 K
     * 线导出到这里会导致将不同磁带混在同一个分区标签下。
     */
    private static void recordTopologyWithRecordings(final BarSeries series, final int start, final int end,
            final Partitions partitions, final ConfirmationTracker.CausalReplay replay, final TopologyGrammar grammar,
            final List<TopologyRecording> recordings, final int recordedIndexOffset, final StudyObserver observer,
            final int observedPartition) {
        if (start > end) {
            return;
        }
        for (int index = start;; index++) {
            final int partitionIndex = partitionIndex(series, index, partitions);
            if (partitionIndex >= 0) {
                final LocalDate date = barDate(series, index);
                partitions.assertCalibrationDateAllowed(date);
                final List<ConfirmedPivot> visible = replay.at(index);
                final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(grammar, visible, index);
                // 空集合成员是重新基准化的子序列；偏移量会恢复源坐标，因此空值和真实度量边界是可以比较的。
                final int recordedIndex = index + recordedIndexOffset;
                final boolean observed = observer != null
                        && (observedPartition == ALL_PARTITIONS || observedPartition == partitionIndex);
                // 观察者看到的是一个坐标系统：枢轴点和位置会随着索引的更新而移动，源位置和重新基准化的位置不会混合在一起。
                final List<ConfirmedPivot> observedVisible = observed ? translate(visible, recordedIndexOffset) : null;
                final TopologyAnalysis observedAnalysis = observed ? translate(analysis, recordedIndexOffset) : null;
                for (final TopologyRecording recording : recordings) {
                    final List<List<RuleEvidence>> evidence = observed
                            ? candidateEvidence(analysis, recording.activeRules(), series)
                            : null;
                    if (observed) {
                        if (recording.scope().nullMemberIndex() >= 0) {
                            observer.nullBar(recording.scope(), partitions.entries().get(partitionIndex).name(),
                                    recordedIndex, series.getBar(index));
                        }
                        observer.topology(recording.scope(), partitions.entries().get(partitionIndex).name(),
                                recordedIndex, series.getBar(index).getEndTime(), observedVisible, observedAnalysis,
                                evidence);
                    }
                    recording.accumulators()
                            .get(partitionIndex)
                            .record(analysis, recordedIndex, recording.activeRules(), series, evidence);
                }
            }
            if (index == end) {
                break;
            }
        }
    }

    private static List<ConfirmedPivot> translate(final List<ConfirmedPivot> pivots, final int offset) {
        if (offset == 0) {
            return pivots;
        }
        final List<ConfirmedPivot> translated = new ArrayList<>(pivots.size());
        for (final ConfirmedPivot pivot : pivots) {
            translated.add(new ConfirmedPivot(pivot.pivotIndex() + offset, pivot.confirmationIndex() + offset,
                    pivot.price(), pivot.type()));
        }
        return translated;
    }

    private static TopologyAnalysis translate(final TopologyAnalysis analysis, final int offset) {
        if (offset == 0) {
            return analysis;
        }
        final List<TopologyCandidate> candidates = new ArrayList<>(analysis.candidates().size());
        for (final TopologyCandidate candidate : analysis.candidates()) {
            candidates.add(new TopologyCandidate(candidate.grammar(), candidate.direction(),
                    translate(candidate.pivots(), offset)));
        }
        final boolean forming = analysis.status() == TopologyStatus.FORMING;
        return new TopologyAnalysis(analysis.status(), analysis.direction(), candidates, analysis.explanation(),
                forming ? analysis.formingStartBarIndex() + offset : -1,
                forming ? analysis.formingEndBarIndex() + offset : -1);
    }

    private static List<List<RuleEvidence>> candidateEvidence(final TopologyAnalysis analysis,
            final List<RelationshipRule> activeRules, final BarSeries series) {
        if (analysis.candidates().isEmpty()) {
            return List.of();
        }
        final List<List<RuleEvidence>> evidence = new ArrayList<>(analysis.candidates().size());
        for (final TopologyCandidate candidate : analysis.candidates()) {
            evidence.add(
                    activeRules.isEmpty() ? List.of() : MetricAccumulator.ruleEvidence(candidate, activeRules, series));
        }
        return Collections.unmodifiableList(evidence);
    }

    private static StudyReport.ModeReport evaluateAlternativeGrammar(final BarSeries series, final int start,
            final int end, final Partitions partitions, final Supplier<SwingDetector> factory, final String name,
            final StudyObserver observer, final StudyObserver.Scope scope, final DetectorReplays replays) {
        final AlternativeGrammar grammar = AlternativeGrammar.of(name);
        final List<MetricAccumulator> accumulators = newAccumulators(List.of(), partitions);
        final ConfirmationTracker.CausalReplay replay = replays.replay(series, factory, end);
        if (start <= end) {
            for (int index = start;; index++) {
                final int partitionIndex = partitionIndex(series, index, partitions);
                if (partitionIndex >= 0) {
                    final LocalDate date = barDate(series, index);
                    partitions.assertCalibrationDateAllowed(date);
                    final List<ConfirmedPivot> visible = replay.at(index);
                    final List<String> matches = grammar.matches(visible);
                    final MetricAccumulator accumulator = accumulators.get(partitionIndex);
                    final String outcome;
                    final Set<String> labels;
                    if (visible.size() < 2) {
                        outcome = "insufficient-history";
                        labels = Set.of("insufficient-history");
                    } else if (matches.size() == 1) {
                        outcome = "complete";
                        labels = Set.of(matches.get(0));
                    } else if (matches.size() > 1) {
                        // 歧义稳定性必须比较实际的放置身份，而不是一个固定的标记，否则 Jaccard 指标在变化的匹配集中会显示为 1。
                        outcome = "ambiguous";
                        labels = Set.copyOf(matches);
                    } else {
                        final Set<String> partialMatches = grammar.partialMatches(visible);
                        if (partialMatches.size() > 1) {
                            outcome = "ambiguous";
                            labels = partialMatches;
                        } else if (!partialMatches.isEmpty()) {
                            outcome = "forming";
                            labels = partialMatches;
                        } else {
                            outcome = "no-match";
                            labels = Set.of("no-match");
                        }
                    }
                    if (observer != null) {
                        observer.alternative(scope, partitions.entries().get(partitionIndex).name(), index,
                                series.getBar(index).getEndTime(), visible, outcome, labels);
                    }
                    final boolean complete = "complete".equals(outcome);
                    accumulator.recordAlternative(index, complete, "ambiguous".equals(outcome),
                            "forming".equals(outcome), complete ? matches.get(0) : outcome, labels);
                }
                if (index == end) {
                    break;
                }
            }
        }
        return new StudyReport.ModeReport("competing-" + name, name, List.of(), metrics(accumulators, partitions));
    }

    private static StudyReport.ModeReport evaluateChangePointBaseline(final BarSeries series, final int start,
            final int end, final Partitions partitions, final StudyObserver observer, final StudyObserver.Scope scope) {
        final List<MetricAccumulator> accumulators = newAccumulators(List.of(), partitions);
        if (start <= end) {
            for (int index = start;; index++) {
                final int partitionIndex = partitionIndex(series, index, partitions);
                if (partitionIndex >= 0) {
                    final LocalDate date = barDate(series, index);
                    partitions.assertCalibrationDateAllowed(date);
                    final MetricAccumulator accumulator = accumulators.get(partitionIndex);
                    final String outcome;
                    final String label;
                    final boolean change;
                    if (index - 2 < series.getBeginIndex()) {
                        outcome = "insufficient-history";
                        label = outcome;
                        change = false;
                    } else {
                        final Num previousPreviousClose = series.getBar(index - 2).getClosePrice();
                        final Num previousClose = series.getBar(index - 1).getClosePrice();
                        final Num currentClose = series.getBar(index).getClosePrice();
                        final Num first = previousClose.minus(previousPreviousClose);
                        final Num second = currentClose.minus(previousClose);
                        requireFiniteChangePointInputs(index, previousPreviousClose, previousClose, currentClose, first,
                                second);
                        change = !first.isZero() && !second.isZero() && first.isPositive() != second.isPositive();
                        label = change ? "change@" + index : "stable";
                        outcome = change ? "complete" : "no-match";
                    }
                    if (observer != null) {
                        observer.alternative(scope, partitions.entries().get(partitionIndex).name(), index,
                                series.getBar(index).getEndTime(), List.of(), outcome, Set.of(label));
                    }
                    accumulator.recordAlternative(index, change, false, false, label, Set.of(label));
                }
                if (index == end) {
                    break;
                }
            }
        }
        return new StudyReport.ModeReport("competing-change-point-baseline", "change-point-baseline", List.of(),
                metrics(accumulators, partitions));
    }

    /**
     * 变点基线的硬有限输入保护机制。 分类器仅会减去和比较符号，因此一个 NaN
     * 或无限接近的符号将会表现为一个虚拟符号翻转（{@code 1, +Infinity, 1}
     * 类认为这是一次变化），或者消失在零增量的中，并默默地破坏分割度量。 拒绝整个分类窗口实际上反映了引导法的有限关闭拒绝机制，而不是记录一个不诚实的样本。
     */
    private static void requireFiniteChangePointInputs(final int index, final Num previousPreviousClose,
            final Num previousClose, final Num currentClose, final Num firstDelta, final Num secondDelta) {
        if (!Num.isFinite(previousPreviousClose) || !Num.isFinite(previousClose) || !Num.isFinite(currentClose)
                || !Num.isFinite(firstDelta) || !Num.isFinite(secondDelta)) {
            throw new IllegalArgumentException("change-point-baseline requires finite close prices; bar " + index
                    + " holds closes [" + previousPreviousClose + ", " + previousClose + ", " + currentClose + "]");
        }
    }

    private static ConfirmationTracker.CausalReplay observeReplay(final BarSeries series,
            final Supplier<SwingDetector> factory, final int endIndex) {
        return DetectorReplays.uncached().replay(series, factory, endIndex);
    }

    private List<MetricAccumulator> newAccumulators(final List<RelationshipRule> activeRules,
            final List<StudyReport.AmbiguousCandidateEvidence> ambiguousCandidateEvidence) {
        return newAccumulators(activeRules, configuration.partitions(), ambiguousCandidateEvidence);
    }

    private static List<MetricAccumulator> newAccumulators(final List<RelationshipRule> activeRules,
            final Partitions partitions) {
        return newAccumulators(activeRules, partitions, null);
    }

    private static List<MetricAccumulator> newAccumulators(final List<RelationshipRule> activeRules,
            final Partitions partitions,
            final List<StudyReport.AmbiguousCandidateEvidence> ambiguousCandidateEvidence) {
        final List<MetricAccumulator> accumulators = new ArrayList<>(partitions.entries().size());
        for (int index = 0; index < partitions.entries().size(); index++) {
            accumulators.add(new MetricAccumulator(activeRules, ambiguousCandidateEvidence));
        }
        return accumulators;
    }

    private static List<StudyReport.PartitionMetrics> metrics(final List<MetricAccumulator> accumulators,
            final Partitions partitions) {
        final List<StudyReport.PartitionMetrics> metrics = new ArrayList<>(accumulators.size());
        for (int index = 0; index < accumulators.size(); index++) {
            metrics.add(accumulators.get(index).toMetrics(partitions.entries().get(index).name()));
        }
        return List.copyOf(metrics);
    }

    private static List<StudyReport.NullMemberMetrics> memberMetrics(
            final List<List<MetricAccumulator>> memberAccumulators, final Partitions partitions) {
        return memberMetrics(memberAccumulators, partitions, 0);
    }

    private static List<StudyReport.NullMemberMetrics> memberMetrics(
            final List<List<MetricAccumulator>> memberAccumulators, final Partitions partitions,
            final int memberIndexOffset) {
        final int partitionCount = partitions.entries().size();
        final List<StudyReport.NullMemberMetrics> metrics = new ArrayList<>(memberAccumulators.size() * partitionCount);
        for (int memberIndex = 0; memberIndex < memberAccumulators.size(); memberIndex++) {
            for (int partitionIndex = 0; partitionIndex < partitionCount; partitionIndex++) {
                final String partitionName = partitions.entries().get(partitionIndex).name();
                metrics.add(new StudyReport.NullMemberMetrics(memberIndex + memberIndexOffset, partitionName,
                        List.of(memberAccumulators.get(memberIndex).get(partitionIndex).toMetrics(partitionName))));
            }
        }
        return List.copyOf(metrics);
    }

    /**
     * 一个空语法或H2 消融模式的指标，用于单个重新生成的集成成员。
     *
     * @param grammar       空语法名称
     * @param mode          H2 消融模式名称，或用于语法级拓扑度量的 {@code null}
     * @param activeRuleIds 模式下的活跃关系规则 ID
     * @param partitions    每个分区成员指标
     * @since 0.25.1
     */
    record NullMemberReplay(String grammar, String mode, List<String> activeRuleIds,
            List<StudyReport.NullMemberMetrics> partitions) {

        NullMemberReplay {
            Objects.requireNonNull(grammar, "grammar");
            activeRuleIds = List.copyOf(activeRuleIds);
            partitions = List.copyOf(partitions);
        }
    }

    private static List<StudyReport.NullModeReport> nullModeReports(final List<RuleAblation.Mode> modes,
            final List<List<MetricAccumulator>> totals, final List<List<List<MetricAccumulator>>> memberTotals,
            final Partitions partitions) {
        final List<StudyReport.NullModeReport> reports = new ArrayList<>(modes.size());
        for (int modeIndex = 0; modeIndex < modes.size(); modeIndex++) {
            final RuleAblation.Mode mode = modes.get(modeIndex);
            reports.add(new StudyReport.NullModeReport(mode.name(), activeRuleIds(mode.rules()),
                    metrics(totals.get(modeIndex), partitions),
                    memberMetrics(memberTotals.get(modeIndex), partitions)));
        }
        return List.copyOf(reports);
    }

    static int partitionIndex(final BarSeries series, final int index, final Partitions partitions) {
        final LocalDate date = barDate(series, index);
        for (int partitionIndex = 0; partitionIndex < partitions.entries().size(); partitionIndex++) {
            if (partitions.entries().get(partitionIndex).contains(date)) {
                return partitionIndex;
            }
        }
        return -1;
    }

    static LocalDate barDate(final BarSeries series, final int index) {
        return series.getBar(index).getBeginTime().atZone(ZoneOffset.UTC).toLocalDate();
    }

    private static List<String> activeRuleIds(final List<RelationshipRule> activeRules) {
        return activeRules.stream().map(RelationshipRule::id).toList();
    }

    private static TopologyGrammar parseKernelGrammar(final String name) {
        try {
            return TopologyGrammar.valueOf(name);
        } catch (final IllegalArgumentException exception) {
            return null;
        }
    }

    private static List<TopologyGrammar> validateGrammars(final List<TopologyGrammar> supplied) {
        Objects.requireNonNull(supplied, "grammars");
        if (supplied.isEmpty()) {
            throw new IllegalArgumentException("grammars must not be empty");
        }
        // H1 在 MOTIVE_5 上被声明；如果省略该配置，将会产生一个H1 部分，其标签和测量值相互矛盾。应拒绝此配置，而不是默默扩大评估范围。
        if (!supplied.contains(TopologyGrammar.MOTIVE_5)) {
            throw new IllegalArgumentException("grammars must include MOTIVE_5 for the preregistered H1 claim");
        }
        // H2 在 CYCLE_5_3 处被声明；如果省略该配置，将会产生一个H2
        // 删除阶梯，其标签与测量的语法规则相矛盾。应拒绝该配置，而不是默默地输出未声明的结果。
        if (!supplied.contains(TopologyGrammar.CYCLE_5_3)) {
            throw new IllegalArgumentException("grammars must include CYCLE_5_3 for the preregistered H2 claim");
        }
        // 重复的条目会导致同一实验中出现无法区分的H1/模式行，从而引发重复计数，这与下面提到的重复规则-id 拒绝情况类似。
        if (supplied.size() != Set.copyOf(supplied).size()) {
            throw new IllegalArgumentException("grammars must not contain duplicates");
        }
        return List.copyOf(supplied);
    }

    private static List<RelationshipRule> validateRules(final List<RelationshipRule> supplied) {
        Objects.requireNonNull(supplied, "rules");
        final List<RelationshipRule> copy = List.copyOf(supplied);
        final Set<String> identifiers = new HashSet<>();
        for (final RelationshipRule rule : copy) {
            Objects.requireNonNull(rule, "rules contains null");
            final String identifier = rule.id();
            if (identifier == null || identifier.isBlank()) {
                throw new IllegalArgumentException("rule id must not be blank");
            }
            if (!identifiers.add(identifier)) {
                throw new IllegalArgumentException("duplicate relationship rule id: " + identifier);
            }
        }
        return copy;
    }

    private static void validateRange(final BarSeries series, final int fromIndex, final int toIndex) {
        if (fromIndex > toIndex) {
            throw new IllegalArgumentException("fromIndex must not exceed toIndex");
        }
        if (series.getBarCount() == 0) {
            throw new IllegalArgumentException("series must contain at least one bar");
        }
    }

    /**
     * 拓扑稳定性指标和证据痕迹所累积的精确标签。
     */
    static Set<String> topologyStabilityLabels(final TopologyAnalysis analysis) {
        return switch (analysis.status()) {
        case COMPLETE -> {
            final TopologyCandidate candidate = analysis.candidates().get(0);
            yield Set.of(candidate.direction() + ":" + candidate.startBarIndex() + "-" + candidate.endBarIndex());
        }
        case AMBIGUOUS -> {
            final Set<String> labels = new HashSet<>();
            for (final TopologyCandidate candidate : analysis.candidates()) {
                labels.add(candidate.direction() + ":" + candidate.startBarIndex() + "-" + candidate.endBarIndex());
            }
            yield labels;
        }
        case FORMING -> Set.of("forming:" + analysis.direction() + ":" + analysis.formingStartBarIndex() + "-"
                + analysis.formingEndBarIndex());
        case INVALIDATED -> Set.of("invalidated:" + analysis.explanation());
        case INSUFFICIENT_HISTORY -> Set.of("insufficient-history");
        case NO_MATCH -> Set.of();
        };
    }

    private static final class MetricAccumulator {
        private final List<RuleCounter> ruleCounters;
        private final List<StudyReport.AmbiguousCandidateEvidence> ambiguousCandidateEvidence;
        private long evaluationCount;
        private long completeCount;
        private long formingCount;
        private long ambiguousCount;
        private long noMatchCount;
        private long invalidatedCount;
        private long insufficientHistoryCount;
        private long evidenceEvaluationCount;
        private long evidencePassCount;
        private long evidenceFailCount;
        private long evidencePendingCount;
        private long evidenceUnavailableCount;
        private long evidenceNotApplicableCount;
        private long jointEvaluationCount;
        private long jointPassCount;
        private double confirmationLagSum;
        private long confirmationLagCount;
        private double stabilitySum;
        private long stabilityCount;
        private Set<String> previousLabels;
        private boolean hasPreviousLabels;
        private int firstIndex = Integer.MAX_VALUE;
        private int lastIndex = Integer.MIN_VALUE;

        private MetricAccumulator(final List<RelationshipRule> activeRules) {
            this(activeRules, null);
        }

        private MetricAccumulator(final List<RelationshipRule> activeRules,
                final List<StudyReport.AmbiguousCandidateEvidence> ambiguousCandidateEvidence) {
            this.ruleCounters = activeRules.stream().map(rule -> new RuleCounter(rule.id())).toList();
            this.ambiguousCandidateEvidence = ambiguousCandidateEvidence;
        }

        private void record(final TopologyAnalysis analysis, final int index, final List<RelationshipRule> activeRules,
                final BarSeries series, final List<List<RuleEvidence>> candidateEvidence) {
            evaluationCount++;
            firstIndex = Math.min(firstIndex, index);
            lastIndex = Math.max(lastIndex, index);
            updateStability(topologyStabilityLabels(analysis));
            switch (analysis.status()) {
            case COMPLETE -> {
                completeCount++;
                final TopologyCandidate candidate = analysis.candidates().get(0);
                double lag = 0.0d;
                for (final ConfirmedPivot pivot : candidate.pivots()) {
                    lag += Math.max(0, pivot.confirmationIndex() - pivot.pivotIndex());
                }
                confirmationLagSum += lag / candidate.pivots().size();
                confirmationLagCount++;
                recordRules(candidateEvidence == null ? ruleEvidence(candidate, activeRules, series)
                        : candidateEvidence.get(0));
            }
            case FORMING -> {
                formingCount++;
            }
            case AMBIGUOUS -> {
                ambiguousCount++;
                if (ambiguousCandidateEvidence != null) {
                    for (int candidateIndex = 0; candidateIndex < analysis.candidates().size(); candidateIndex++) {
                        final TopologyCandidate candidate = analysis.candidates().get(candidateIndex);
                        ambiguousCandidateEvidence.add(new StudyReport.AmbiguousCandidateEvidence(index, candidate,
                                candidateEvidence == null ? ruleEvidence(candidate, activeRules, series)
                                        : candidateEvidence.get(candidateIndex)));
                    }
                }
            }
            case NO_MATCH -> {
                noMatchCount++;
            }
            case INVALIDATED -> {
                invalidatedCount++;
            }
            case INSUFFICIENT_HISTORY -> {
                insufficientHistoryCount++;
            }
            default -> throw new IllegalStateException("unhandled topology status " + analysis.status());
            }
        }

        private void recordAlternative(final int index, final boolean complete, final boolean ambiguous,
                final boolean forming, final String label, final Set<String> stabilityLabels) {
            evaluationCount++;
            firstIndex = Math.min(firstIndex, index);
            lastIndex = Math.max(lastIndex, index);
            if (complete) {
                completeCount++;
            } else if (ambiguous) {
                ambiguousCount++;
            } else if (forming) {
                formingCount++;
            } else if ("insufficient-history".equals(label)) {
                insufficientHistoryCount++;
            } else {
                noMatchCount++;
            }
            updateStability(stabilityLabels);
        }

        /**
         * 记录了一种退化评估结果，其历史数据无法支持拓扑分析，反映了 {@link #record} 的 {@code INSUFFICIENT_HISTORY}
         * 分支。
         */
        private void recordInsufficientHistory(final int index) {
            evaluationCount++;
            firstIndex = Math.min(firstIndex, index);
            lastIndex = Math.max(lastIndex, index);
            insufficientHistoryCount++;
            updateStability(Set.of("insufficient-history"));
        }

        private static List<RuleEvidence> ruleEvidence(final TopologyCandidate candidate,
                final List<RelationshipRule> activeRules, final BarSeries series) {
            final List<RuleEvidence> evidence = new ArrayList<>(activeRules.size());
            for (final RelationshipRule rule : activeRules) {
                final RuleEvidence result = rule.evaluate(candidate, series);
                if (!rule.id().equals(result.ruleId())) {
                    throw new IllegalArgumentException("rule evidence id mismatch: rule " + rule.id()
                            + " returned evidence for " + result.ruleId());
                }
                evidence.add(result);
            }
            return List.copyOf(evidence);
        }

        private void recordRules(final List<RuleEvidence> ruleEvidence) {
            if (ruleEvidence.isEmpty()) {
                return;
            }
            boolean allRulesPass = true;
            for (int index = 0; index < ruleEvidence.size(); index++) {
                final RuleEvidence evidence = ruleEvidence.get(index);
                evidenceEvaluationCount++;
                if (evidence.state() != EvidenceState.PASS) {
                    allRulesPass = false;
                }
                final RuleCounter counter = ruleCounters.get(index);
                switch (evidence.state()) {
                case PASS -> {
                    evidencePassCount++;
                    counter.passCount++;
                    if (evidence.score().isPresent()) {
                        final double score = evidence.score().orElseThrow();
                        counter.scoredCount++;
                        counter.scoreSum += score;
                        counter.scoreMin = Math.min(counter.scoreMin, score);
                        counter.scoreMax = Math.max(counter.scoreMax, score);
                    }
                }
                case FAIL -> {
                    evidenceFailCount++;
                    counter.failCount++;
                }
                case PENDING -> {
                    evidencePendingCount++;
                    counter.pendingCount++;
                }
                case UNAVAILABLE -> {
                    evidenceUnavailableCount++;
                    counter.unavailableCount++;
                }
                case NOT_APPLICABLE -> {
                    evidenceNotApplicableCount++;
                    counter.notApplicableCount++;
                }
                default -> throw new IllegalStateException("unhandled evidence state " + evidence.state());
                }
                counter.evaluationCount++;
            }
            jointEvaluationCount++;
            if (allRulesPass) {
                jointPassCount++;
            }
        }

        private void updateStability(final Set<String> labels) {
            final Set<String> current = Set.copyOf(labels);
            if (hasPreviousLabels) {
                final Set<String> union = new HashSet<>(previousLabels);
                union.addAll(current);
                final Set<String> intersection = new HashSet<>(previousLabels);
                intersection.retainAll(current);
                stabilitySum += union.isEmpty() ? 1.0d : (double) intersection.size() / union.size();
                stabilityCount++;
            }
            previousLabels = current;
            hasPreviousLabels = true;
        }

        private void mergeFrom(final MetricAccumulator other) {
            evaluationCount += other.evaluationCount;
            firstIndex = Math.min(firstIndex, other.firstIndex);
            lastIndex = Math.max(lastIndex, other.lastIndex);
            completeCount += other.completeCount;
            ambiguousCount += other.ambiguousCount;
            formingCount += other.formingCount;
            noMatchCount += other.noMatchCount;
            invalidatedCount += other.invalidatedCount;
            insufficientHistoryCount += other.insufficientHistoryCount;
            confirmationLagSum += other.confirmationLagSum;
            confirmationLagCount += other.confirmationLagCount;
            stabilitySum += other.stabilitySum;
            stabilityCount += other.stabilityCount;
            evidenceEvaluationCount += other.evidenceEvaluationCount;
            evidencePassCount += other.evidencePassCount;
            evidenceFailCount += other.evidenceFailCount;
            evidencePendingCount += other.evidencePendingCount;
            evidenceUnavailableCount += other.evidenceUnavailableCount;
            evidenceNotApplicableCount += other.evidenceNotApplicableCount;
            jointEvaluationCount += other.jointEvaluationCount;
            jointPassCount += other.jointPassCount;
            for (int index = 0; index < ruleCounters.size() && index < other.ruleCounters.size(); index++) {
                ruleCounters.get(index).mergeFrom(other.ruleCounters.get(index));
            }
        }

        private StudyReport.PartitionMetrics toMetrics(final String partition) {
            final long denominator = evaluationCount;
            final List<StudyReport.RuleMetrics> rules = ruleCounters.stream().map(RuleCounter::toMetrics).toList();
            return new StudyReport.PartitionMetrics(partition, firstIndex == Integer.MAX_VALUE ? -1 : firstIndex,
                    lastIndex == Integer.MIN_VALUE ? -1 : lastIndex, evaluationCount, completeCount, formingCount,
                    ambiguousCount, noMatchCount, invalidatedCount, insufficientHistoryCount,
                    ratio(completeCount, denominator), ratio(ambiguousCount, denominator),
                    ratio(noMatchCount, denominator), ratio(confirmationLagSum, confirmationLagCount),
                    ratio(stabilitySum, stabilityCount), evidenceEvaluationCount, evidencePassCount, evidenceFailCount,
                    evidencePendingCount, evidenceUnavailableCount, evidenceNotApplicableCount,
                    ratio(evidencePassCount, evidenceEvaluationCount), jointEvaluationCount, jointPassCount,
                    ratio(jointPassCount, jointEvaluationCount), rules);
        }

        private static double ratio(final long numerator, final long denominator) {
            return denominator == 0 ? Double.NaN : (double) numerator / denominator;
        }

        private static double ratio(final double numerator, final long denominator) {
            return denominator == 0 ? Double.NaN : numerator / denominator;
        }

    }

    private static final class RuleCounter {
        private final String id;
        private long evaluationCount;
        private long passCount;
        private long failCount;
        private long pendingCount;
        private long unavailableCount;
        private long notApplicableCount;
        private long scoredCount;
        private double scoreSum;
        private double scoreMin = Double.POSITIVE_INFINITY;
        private double scoreMax = Double.NEGATIVE_INFINITY;

        private RuleCounter(final String id) {
            this.id = id;
        }

        private StudyReport.RuleMetrics toMetrics() {
            return new StudyReport.RuleMetrics(id, evaluationCount, passCount, failCount, pendingCount,
                    unavailableCount, notApplicableCount,
                    evaluationCount == 0 ? Double.NaN : (double) passCount / evaluationCount, scoredCount, scoreMean(),
                    scoredCount == 0 ? Double.NaN : scoreMin, scoredCount == 0 ? Double.NaN : scoreMax);
        }

        private double scoreMean() {
            // 重复的相同分数之和不能超过其范围。
            return scoredCount == 0 ? Double.NaN : Math.max(scoreMin, Math.min(scoreMax, scoreSum / scoredCount));
        }

        private void mergeFrom(final RuleCounter other) {
            evaluationCount += other.evaluationCount;
            passCount += other.passCount;
            failCount += other.failCount;
            pendingCount += other.pendingCount;
            unavailableCount += other.unavailableCount;
            notApplicableCount += other.notApplicableCount;
            scoredCount += other.scoredCount;
            scoreSum += other.scoreSum;
            scoreMin = Math.min(scoreMin, other.scoreMin);
            scoreMax = Math.max(scoreMax, other.scoreMax);
        }
    }

    record AlternativeGrammar(String name, int[] segmentLegs) {
        static AlternativeGrammar of(final String name) {
            return switch (name) {
            case "3+3" -> new AlternativeGrammar(name, new int[] { 3, 3 });
            case "5+5" -> new AlternativeGrammar(name, new int[] { 5, 5 });
            default -> throw new IllegalArgumentException("unknown alternative grammar: " + name);
            };
        }

        List<String> matches(final List<ConfirmedPivot> pivots) {
            final int legCount = segmentLegs[0] + segmentLegs[1];
            final int required = legCount + 1;
            if (pivots.size() < required) {
                return List.of();
            }
            final List<String> matches = new ArrayList<>();
            // 当一个位置在最新枢轴点后一个模式长度范围内时，该位置仍然被视为有效。较旧的交易记录会被移除，因此历史数据不会将每个后续的 K 线都固定下来。
            // 歧义性。
            final int horizonPosition = Math.max(0, pivots.size() - required);
            for (int start = 0; start + required <= pivots.size(); start++) {
                final List<ConfirmedPivot> window = pivots.subList(start, start + required);
                if (matchesWindow(window) && start + required - 1 >= horizonPosition) {
                    matches.add(window.get(0).pivotIndex() + "-" + window.get(window.size() - 1).pivotIndex());
                }
            }
            return matches;
        }

        Set<String> partialMatches(final List<ConfirmedPivot> pivots) {
            final int maxSuffix = Math.min(pivots.size(), segmentLegs[0] + segmentLegs[1]);
            // 一个有效的索赔要求在整个领先段在后缀窗口中可见。
            final int minSuffix = segmentLegs[0] + 1;
            if (maxSuffix < minSuffix) {
                // 主要部分目前还无法观察到：虽然短尾部分看起来很合适，但无法提出任何明确的形成声明。
                return Set.of();
            }
            final Set<String> matches = new HashSet<>();
            for (int suffix = maxSuffix; suffix >= minSuffix; suffix--) {
                final List<ConfirmedPivot> window = pivots.subList(pivots.size() - suffix, pivots.size());
                for (final WaveDirection direction : WaveDirection.values()) {
                    if (matchesLegSequence(window, direction, false)) {
                        matches.add(direction + ":" + window.get(0).pivotIndex() + "-"
                                + window.get(window.size() - 1).pivotIndex());
                    }
                }
            }
            return Set.copyOf(matches);
        }

        private boolean matchesWindow(final List<ConfirmedPivot> window) {
            for (final WaveDirection direction : WaveDirection.values()) {
                if (matchesLegSequence(window, direction, true)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * 数字域的验证。完整的窗口要求每个分支都朝其指定的方向明确移动；部分窗口则允许未确定的后续分支，因此不会拒绝在中间阶段出现的模式。
         */
        private boolean matchesLegSequence(final List<ConfirmedPivot> window, final WaveDirection direction,
                final boolean complete) {
            final SwingPivotType expectedOrigin = direction == WaveDirection.BULLISH ? SwingPivotType.LOW
                    : SwingPivotType.HIGH;
            if (window.isEmpty() || window.get(0).type() != expectedOrigin) {
                return false;
            }
            for (int leg = 0; leg < window.size() - 1; leg++) {
                if (window.get(leg).type() == window.get(leg + 1).type()) {
                    return false;
                }
                final Num delta = window.get(leg + 1).price().minus(window.get(leg).price());
                final Num signed = direction == WaveDirection.BULLISH ? delta : delta.negate();
                final boolean positive = leg < segmentLegs[0] ? leg % 2 == 0 : (leg - segmentLegs[0]) % 2 != 0;
                if (signed.isZero()) {
                    // 平腿只有在无承诺的情况下才被接受
                    // 部分窗户的框架；早期的平面结构已经与所需的决定性方向相矛盾。
                    if (complete || leg < window.size() - 2) {
                        return false;
                    }
                } else if (positive ? !signed.isPositive() : !signed.isNegative()) {
                    return false;
                }
            }
            return window.size() <= segmentLegs[0] || matchesSegmentJunction(window);
        }

        private boolean matchesSegmentJunction(final List<ConfirmedPivot> window) {
            final int junction = segmentLegs[0];
            final SwingPivotType junctionType = window.get(junction).type();
            final Num junctionPrice = window.get(junction).price();
            for (int pivot = 0; pivot < junction; pivot++) {
                final ConfirmedPivot previous = window.get(pivot);
                if (previous.type() != junctionType) {
                    continue;
                }
                final boolean junctionIsMoreExtreme = junctionType == SwingPivotType.HIGH
                        ? junctionPrice.isGreaterThan(previous.price())
                        : junctionPrice.isLessThan(previous.price());
                if (!junctionIsMoreExtreme) {
                    return false;
                }
            }
            return true;
        }

    }

    /**
     * 一个为锁定命名评估窗口的包含性日期分区。
     *
     * @since 0.25.1
     */
    record Partition(String name, LocalDate start, LocalDate end) {
        Partition {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("partition name must not be blank");
            }
            Objects.requireNonNull(start, "partition.start");
            Objects.requireNonNull(end, "partition.end");
            if (start.isAfter(end)) {
                throw new IllegalArgumentException("partition start must not exceed end");
            }
        }

        boolean contains(final LocalDate date) {
            return !date.isBefore(start) && !date.isAfter(end);
        }
    }

    /**
     * 具有禁止校准边界的不可变锁定分区。
     *
     * @since 0.25.1
     */
    record Partitions(List<Partition> entries, LocalDate forbiddenCalibrationStart) {
        Partitions {
            entries = entries == null ? List.of() : List.copyOf(entries);
            Objects.requireNonNull(forbiddenCalibrationStart, "forbiddenCalibrationStart");
            if (entries.isEmpty()) {
                throw new IllegalArgumentException("at least one locked partition is required");
            }
            final Set<String> names = new HashSet<>();
            for (int index = 0; index < entries.size(); index++) {
                final Partition entry = Objects.requireNonNull(entries.get(index), "partition entry");
                if (!names.add(entry.name())) {
                    throw new IllegalArgumentException("duplicate partition name: " + entry.name());
                }
                if (index > 0 && !entries.get(index - 1).end().isBefore(entry.start())) {
                    throw new IllegalArgumentException("partitions must be ordered and non-overlapping");
                }
            }
        }

        static Partitions lockedDefault() {
            return new Partitions(
                    List.of(new Partition("calibration", LocalDate.of(2010, 1, 1), LocalDate.of(2019, 12, 31)),
                            new Partition("validation", LocalDate.of(2020, 1, 1), LocalDate.of(2023, 6, 15)),
                            new Partition("holdout", LocalDate.of(2023, 6, 16), LocalDate.of(2026, 3, 6))),
                    LocalDate.of(2024, 1, 1));
        }

        Partition calibration() {
            return byName("calibration");
        }

        Partition validation() {
            return byName("validation");
        }

        Partition holdout() {
            return byName("holdout");
        }

        void assertCalibrationConfiguration() {
            final Partition calibration = calibration();
            if (!calibration.end().isBefore(forbiddenCalibrationStart)) {
                throw new IllegalStateException(
                        "calibration partition reaches forbidden date " + forbiddenCalibrationStart);
            }
        }

        /**
         * 2024 年后的严格校准保护。在禁售日期或之后进行的校准观测是一种错误，绝不会是被悄悄忽略的样本。
         */
        void assertCalibrationDateAllowed(final LocalDate date) {
            if ("calibration".equals(partitionName(date)) && !date.isBefore(forbiddenCalibrationStart)) {
                throw new IllegalStateException(
                        "calibration touched forbidden date " + date + " (start " + forbiddenCalibrationStart + ")");
            }
        }

        private String partitionName(final LocalDate date) {
            for (final Partition entry : entries) {
                if (entry.contains(date)) {
                    return entry.name();
                }
            }
            return "";
        }

        private Partition byName(final String name) {
            return entries.stream()
                    .filter(entry -> name.equals(entry.name()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("missing locked partition " + name));
        }
    }

    /**
     * 完整的协议独立锁定研究配置。
     *
     * @param partitions          锁定评估窗口
     * @param protocolFingerprint 本次执行的验证协议哈希值
     * @param seed                空集合种子
     * @param nullBlockLengths    固定自助法块长度
     * @param nullEnsembleSize    根据语法和块长度生成的成员
     * @param robustnessDetectors 检测器矩阵规格
     * @param primaryDetector     主要检测器的稳定名称；鲁棒性行具有自己的名称
     * @param competingModes      预注册的竞争模式名称由研究执行；{@code null} 运行每个内核语法的基础价差以及结构选项
     * @since 0.25.1
     */
    record Configuration(Partitions partitions, String protocolFingerprint, long seed, List<Integer> nullBlockLengths,
            int nullEnsembleSize, List<DetectorRobustnessMatrix.DetectorSpec> robustnessDetectors,
            String primaryDetector, List<String> competingModes) {
        private static final String DEFAULT_PRIMARY_DETECTOR = "in-kernel-default";

        Configuration {
            Objects.requireNonNull(partitions, "partitions");
            if (protocolFingerprint == null || protocolFingerprint.isBlank()) {
                throw new IllegalArgumentException("protocolFingerprint must not be blank");
            }
            if (primaryDetector == null || primaryDetector.isBlank()) {
                throw new IllegalArgumentException("primaryDetector must not be blank");
            }
            nullBlockLengths = nullBlockLengths == null ? List.of() : List.copyOf(nullBlockLengths);
            if (nullBlockLengths.isEmpty()
                    || nullBlockLengths.stream().anyMatch(length -> length == null || length <= 0)) {
                throw new IllegalArgumentException("nullBlockLengths must contain positive values");
            }
            // 重复的数据块长度会导致相同的数据集被重复计算两次，从而在每个汇总结果中造成重复计数。
            if (nullBlockLengths.stream().distinct().count() != nullBlockLengths.size()) {
                throw new IllegalArgumentException("nullBlockLengths must not contain duplicates");
            }
            if (nullEnsembleSize <= 0) {
                throw new IllegalArgumentException("nullEnsembleSize must be positive");
            }
            robustnessDetectors = robustnessDetectors == null ? List.of() : List.copyOf(robustnessDetectors);
            final Set<String> detectorNames = new HashSet<>();
            for (final DetectorRobustnessMatrix.DetectorSpec detector : robustnessDetectors) {
                if (!detectorNames.add(detector.name())) {
                    throw new IllegalArgumentException(
                            "robustness detector names must not contain duplicates: " + detector.name());
                }
            }
            // 一个冻结的协议绝不得 silently 扩大其声明的竞争集合：未知名称在此处会失败，而不是运行未声明的实验。
            if (competingModes != null) {
                final Set<String> declaredModes = new HashSet<>();
                for (final String mode : competingModes) {
                    if (mode == null || mode.isBlank()) {
                        throw new IllegalArgumentException("competingModes must not contain blank entries");
                    }
                    if (!declaredModes.add(mode)) {
                        throw new IllegalArgumentException("competingModes must not contain duplicates: " + mode);
                    }
                    if (STRUCTURAL_COMPETING_MODES.contains(mode)) {
                        continue;
                    }
                    boolean knownGrammar = false;
                    for (final TopologyGrammar grammar : TopologyGrammar.values()) {
                        if (grammar.name().equals(mode)) {
                            knownGrammar = true;
                            break;
                        }
                    }
                    if (!knownGrammar) {
                        throw new IllegalArgumentException("competingModes contains unsupported mode: " + mode);
                    }
                }
                competingModes = List.copyOf(competingModes);
            }
        }

        /** @return 防御性副本；配置在模块之间共享。 */
        @Override
        public List<Integer> nullBlockLengths() {
            return List.copyOf(nullBlockLengths);
        }

        /** @return 防御性副本；配置在模块之间共享。 */
        @Override
        public List<DetectorRobustnessMatrix.DetectorSpec> robustnessDetectors() {
            return List.copyOf(robustnessDetectors);
        }

        /** @return 配置时启用防御性副本；设置为 null 则保持引擎的默认状态。 */
        @Override
        public List<String> competingModes() {
            return competingModes == null ? null : List.copyOf(competingModes);
        }

        /**
         * 内核研究中的默认配置
         *
         * @return 锁定引擎默认配置
         * @since 0.25.1
         */
        static Configuration lockedDefault() {
            return new Configuration(Partitions.lockedDefault(), DEFAULT_FINGERPRINT, 5_252_026L, List.of(20, 60), 200,
                    DetectorRobustnessMatrix.defaults(), DEFAULT_PRIMARY_DETECTOR, null);
        }

        /**
         * 保持内核默认检测器的标识，实现紧凑型过载。
         * 
         * @since 0.25.1
         */
        static Configuration of(final Partitions partitions, final String protocolFingerprint, final long seed,
                final List<Integer> nullBlockLengths, final int nullEnsembleSize) {
            return new Configuration(partitions, protocolFingerprint, seed, nullBlockLengths, nullEnsembleSize,
                    List.of(), DEFAULT_PRIMARY_DETECTOR, null);
        }
    }
}
