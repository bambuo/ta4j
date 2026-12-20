/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import org.ta4j.core.BarSeries;

/**
 * 在光标当前位置，对父级候选对象的各个层级与下一个更细定义的等级中已确认的枢轴线之间的关系进行分类。
 *
 * <p>
 * 该图表必须已经是因果关系的：这是儿童比例法确定的转折点，如光标所示，因此关系从不使用尚未确认的证据。锚点仅通过精确的转折点索引、类型和价格进行匹配；没有任何东西会被自动匹配到最近的转折点。每个有效的子分解都作为自己的边界保留；没有任何一个被分数所优先选择。
 *
 * <p>
 * 决策表用于描述从锚点 {@code a} 到锚点 {@code b} 的父级分支，其中 {@code inside} 作为子分支，严格位于这两个锚点之间：
 * <ul>
 * <li>在 {@code a} 或 {@code b} 的索引处出现的子枢轴，其类型或价格有所不同：{@code not-nested}；</li>
 * <li>未为该条款声明儿童语法：{@code contained-only} 当子枢轴位于内部时；</li>
 * <li>两个锚点均满足：每个符合语法规则的有序分解都对应一个边（{@code subdivision-supported}，或者当规则失效、处于待定状态或不可用时，为
 * {@code conflicting-evidence}/{@code pending-confirmation}/{@code contained-only}）；如果没有有效的分解，则边为
 * {@code not-nested}，因为内部没有任何元素；否则为 {@code conflicting-evidence}。</li>
 * <li>当起始锚点精确无误，子磁带尚未超过 {@code b}: {@code pending-confirmation} 时，前缀仍然一致，否则为
 * {@code conflicting-evidence}；</li>
 * <li>起始锚点位置准确，但带状区域在 {@code b} 之后继续延伸，没有明确的结束锚点：{@code not-nested}；</li>
 * <li>起始锚点缺失，且内部存在子枢轴点： {@code contained-only}.</li>
 * </ul>
 */
final class ScaleRelationExtractor {

    private static final int EVIDENCE_CACHE_LIMIT = 4_096;

    private final ScaleRelation.Policy policy;
    private final List<RelationshipRule> childRules;
    private final Identity identity;
    private final TopologyAnalyzer analyzer = new TopologyAnalyzer();
    private final Map<String, List<RuleEvidence>> evidenceCache = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(final Map.Entry<String, List<RuleEvidence>> eldest) {
            return size() > EVIDENCE_CACHE_LIMIT;
        }
    };

    /** 候选项的稳定身份，与观察轨迹共享。 */
    interface Identity {
        String key(TopologyCandidate candidate);

        String version(TopologyCandidate candidate, List<RuleEvidence> evidence);
    }

    /** 具有唯一标识的父级候选者。 */
    record Parent(TopologyCandidate candidate, String key, String version) {
        Parent {
            Objects.requireNonNull(candidate, "candidate");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(version, "version");
        }
    }

    /**
     * 为某个父/子比例对找到的边缘。
     *
     * @param edges                      按确定性顺序排列的边界。
     * @param legsChecked                已检查的父级条款
     * @param decompositionLegsTruncated 搜索结果中的持仓数量
     */
    record Result(List<ScaleRelation.Edge> edges, int legsChecked, int decompositionLegsTruncated) {
        Result {
            edges = List.copyOf(edges);
        }
    }

    ScaleRelationExtractor(final ScaleRelation.Policy policy, final List<RelationshipRule> childRules,
            final Identity identity) {
        this.policy = Objects.requireNonNull(policy, "policy");
        this.childRules = List.copyOf(Objects.requireNonNull(childRules, "childRules"));
        this.identity = Objects.requireNonNull(identity, "identity");
    }

    /**
     * 提取一对相邻刻度之间的关系。
     *
     * @param parentScale 父级（更粗略的）比例
     * @param childScale  子（更细）级别
     * @param parents     光标处可用的父候选者
     * @param childTape   在光标处确认了子账户的 pivots，已排序
     * @param series      系列规则说明
     * @return 确定性的边缘和记账
     * @throws IllegalArgumentException 当比例相同或相反时
     */
    Result extract(final ScaleRelation.Scale parentScale, final ScaleRelation.Scale childScale,
            final List<Parent> parents, final List<ConfirmedPivot> childTape, final BarSeries series) {
        Objects.requireNonNull(parentScale, "parentScale");
        Objects.requireNonNull(childScale, "childScale");
        if (parentScale.name().equals(childScale.name())) {
            throw new IllegalArgumentException("same-scale link rejected: " + parentScale.name());
        }
        if (childScale.rank() <= parentScale.rank()) {
            throw new IllegalArgumentException("reversed link rejected: " + parentScale.name() + " -> "
                    + childScale.name() + " must run from a coarser to a finer declared scale");
        }
        final List<ScaleRelation.Edge> edges = new ArrayList<>();
        int legs = 0;
        int truncatedLegs = 0;
        final List<Parent> ordered = parents.stream()
                .sorted(Comparator.comparingInt((Parent parent) -> parent.candidate().startBarIndex())
                        .thenComparing(Parent::key))
                .toList();
        for (final Parent parent : ordered) {
            if (parent.candidate().grammar() != policy.parentGrammar()) {
                continue;
            }
            for (int leg = 0; leg < parent.candidate().grammar().legCount(); leg++) {
                legs++;
                if (relateLeg(parentScale, childScale, parent, leg, childTape, series, edges)) {
                    truncatedLegs++;
                }
            }
        }
        return new Result(edges, legs, truncatedLegs);
    }

    /** @return 该分支的分解搜索是否被截断 */
    private boolean relateLeg(final ScaleRelation.Scale parentScale, final ScaleRelation.Scale childScale,
            final Parent parent, final int leg, final List<ConfirmedPivot> tape, final BarSeries series,
            final List<ScaleRelation.Edge> out) {
        final TopologyCandidate candidate = parent.candidate();
        final ConfirmedPivot a = candidate.pivots().get(leg);
        final ConfirmedPivot b = candidate.pivots().get(leg + 1);
        final LegContext context = new LegContext(parentScale, childScale, parent, leg, a, b,
                anchorWitnesses(tape, a, b));

        final int aPosition = positionOf(tape, a.pivotIndex());
        final int bPosition = positionOf(tape, b.pivotIndex());
        final ConfirmedPivot atA = aPosition >= 0 ? tape.get(aPosition) : null;
        final ConfirmedPivot atB = bPosition >= 0 ? tape.get(bPosition) : null;
        final boolean startExact = atA != null && sameAnchor(atA, a);
        final boolean endExact = atB != null && sameAnchor(atB, b);
        final List<ConfirmedPivot> inside = interior(tape, a.pivotIndex(), b.pivotIndex());

        final List<ScaleRelation.Predicate> anchorPredicates = new ArrayList<>();
        anchorPredicates.add(anchorPredicate("start-anchor", a, atA, startExact));
        final boolean tapeReachedEnd = !tape.isEmpty() && tape.get(tape.size() - 1).pivotIndex() >= b.pivotIndex();
        if (endExact || atB != null || tapeReachedEnd) {
            anchorPredicates.add(anchorPredicate("end-anchor", b, atB, endExact));
        } else {
            anchorPredicates.add(new ScaleRelation.Predicate("end-anchor", EvidenceState.PENDING,
                    "child tape ends at bar " + (tape.isEmpty() ? "none" : tape.get(tape.size() - 1).pivotIndex())
                            + " before parent end anchor " + describe(b)));
        }

        if ((atA != null && !startExact) || (atB != null && !endExact)) {
            out.add(context.edge(ScaleRelation.State.NOT_NESTED, null, inside, anchorPredicates, null, null,
                    List.of()));
            return false;
        }
        final List<TopologyGrammar> grammars = policy.childGrammars().forLeg(candidate.grammar(), leg);
        if (grammars.isEmpty()) {
            if (!inside.isEmpty()) {
                final List<ScaleRelation.Predicate> predicates = new ArrayList<>(anchorPredicates);
                predicates.add(new ScaleRelation.Predicate("child-grammar", EvidenceState.NOT_APPLICABLE,
                        "no child grammar is declared for parent leg " + (leg + 1)));
                out.add(context.edge(ScaleRelation.State.CONTAINED_ONLY, null, inside, predicates, null, null,
                        List.of()));
            }
            return false;
        }
        if (!startExact) {
            if (!inside.isEmpty()) {
                out.add(context.edge(ScaleRelation.State.CONTAINED_ONLY, grammars.get(0), inside, anchorPredicates,
                        null, null, List.of()));
            }
            return false;
        }
        if (!endExact) {
            if (tapeReachedEnd) {
                // 儿童胶带在没有任何支点的情况下从母端移动过去：精细的尺度并不与那个支点相连。切勿折断。
                out.add(context.edge(ScaleRelation.State.NOT_NESTED, grammars.get(0), inside, anchorPredicates, null,
                        null, List.of()));
                return false;
            }
            for (final TopologyGrammar grammar : grammars) {
                out.add(pending(context, grammar, a, inside, anchorPredicates));
            }
            return false;
        }
        boolean truncated = false;
        for (final TopologyGrammar grammar : grammars) {
            final Decompositions found = decompositions(grammar, atA, inside, atB);
            truncated |= found.truncated();
            if (found.candidates().isEmpty() && found.truncated()) {
                // 有限制的搜索在未能检查完所有序列之前就停止了，因此“没有有效的序列”这一结论尚未确定。
                final List<ScaleRelation.Predicate> predicates = new ArrayList<>(anchorPredicates);
                predicates.add(new ScaleRelation.Predicate("interior-shape", EvidenceState.UNAVAILABLE,
                        "bounded " + grammar + " search over " + inside.size()
                                + " interior pivots stopped at its budget before finding a sequence"));
                out.add(context.edge(ScaleRelation.State.CONTAINED_ONLY, grammar, inside, predicates, null, null,
                        List.of()));
                continue;
            }
            if (found.candidates().isEmpty()) {
                final List<ScaleRelation.Predicate> predicates = new ArrayList<>(anchorPredicates);
                predicates.add(new ScaleRelation.Predicate("interior-shape", EvidenceState.FAIL,
                        "no " + policy.interior() + " ordered " + grammar + " sequence from " + describe(a) + " to "
                                + describe(b) + " among " + inside.size() + " interior pivots"));
                final ScaleRelation.State state = inside.isEmpty() ? ScaleRelation.State.NOT_NESTED
                        : ScaleRelation.State.CONFLICTING_EVIDENCE;
                out.add(context.edge(state, grammar, inside, predicates, null, null, List.of()));
                continue;
            }
            for (final TopologyCandidate child : found.candidates()) {
                out.add(decomposed(context, grammar, child, anchorPredicates, series));
            }
        }
        return truncated;
    }

    /**
     * 该工具将锚点进行旋转，缺失条件的解读如下：任何位于任一父锚点上的数值，加上第一个经过父端点的旋转后的数值，即构成缺失端点的锚点。
     */
    private static List<ConfirmedPivot> anchorWitnesses(final List<ConfirmedPivot> tape, final ConfirmedPivot a,
            final ConfirmedPivot b) {
        final List<ConfirmedPivot> witnesses = new ArrayList<>(3);
        final int aPosition = positionOf(tape, a.pivotIndex());
        if (aPosition >= 0) {
            witnesses.add(tape.get(aPosition));
        }
        final int bPosition = positionOf(tape, b.pivotIndex());
        if (bPosition >= 0) {
            witnesses.add(tape.get(bPosition));
        } else {
            for (final ConfirmedPivot pivot : tape) {
                if (pivot.pivotIndex() > b.pivotIndex()) {
                    witnesses.add(pivot);
                    break;
                }
            }
        }
        return witnesses;
    }

    private ScaleRelation.Edge pending(final LegContext context, final TopologyGrammar grammar, final ConfirmedPivot a,
            final List<ConfirmedPivot> inside, final List<ScaleRelation.Predicate> anchorPredicates) {
        final List<ScaleRelation.Predicate> predicates = new ArrayList<>(anchorPredicates);
        final boolean contiguousPrefixBroken;
        if (policy.interior() == ScaleRelation.Interior.CONTIGUOUS && !inside.isEmpty()) {
            final List<ConfirmedPivot> prefix = new ArrayList<>(inside.size() + 1);
            prefix.add(a);
            prefix.addAll(inside);
            contiguousPrefixBroken = !anyDirectionMatchesPrefix(grammar, prefix);
        } else {
            contiguousPrefixBroken = false;
        }
        if (contiguousPrefixBroken) {
            predicates.add(new ScaleRelation.Predicate("interior-shape", EvidenceState.FAIL,
                    "interior pivots already contradict an ordered " + grammar + " prefix"));
            return context.edge(ScaleRelation.State.CONFLICTING_EVIDENCE, grammar, inside, predicates, null, null,
                    List.of());
        }
        predicates.add(new ScaleRelation.Predicate("interior-shape", EvidenceState.PENDING,
                inside.size() + " interior pivots confirmed; " + grammar + " is not yet decidable"));
        return context.edge(ScaleRelation.State.PENDING_CONFIRMATION, grammar, inside, predicates, null, null,
                List.of());
    }

    private ScaleRelation.Edge decomposed(final LegContext context, final TopologyGrammar grammar,
            final TopologyCandidate child, final List<ScaleRelation.Predicate> anchorPredicates,
            final BarSeries series) {
        final List<ScaleRelation.Predicate> predicates = new ArrayList<>(anchorPredicates);
        predicates.add(new ScaleRelation.Predicate("interior-shape", EvidenceState.PASS,
                grammar + " " + child.direction() + " over child bars " + child.startBarIndex() + "-"
                        + child.endBarIndex() + " with " + (child.pivots().size() - 2) + " interior pivots ("
                        + policy.interior() + ")"));
        final String childKey = identity.key(child);
        final List<RuleEvidence> evidence = evidenceCache.get(childKey);
        final List<RuleEvidence> evaluated = evidence != null ? evidence : evaluateRules(child, series);
        if (evidence == null) {
            evidenceCache.put(childKey, evaluated);
        }
        boolean fail = false;
        boolean pending = false;
        boolean unavailable = false;
        for (final RuleEvidence result : evaluated) {
            predicates
                    .add(new ScaleRelation.Predicate("rule:" + result.ruleId(), result.state(), result.explanation()));
            fail |= result.state() == EvidenceState.FAIL;
            pending |= result.state() == EvidenceState.PENDING;
            unavailable |= result.state() == EvidenceState.UNAVAILABLE;
        }
        final ScaleRelation.State state;
        if (fail) {
            state = ScaleRelation.State.CONFLICTING_EVIDENCE;
        } else if (pending) {
            state = ScaleRelation.State.PENDING_CONFIRMATION;
        } else if (unavailable) {
            state = ScaleRelation.State.CONTAINED_ONLY;
        } else {
            state = ScaleRelation.State.SUBDIVISION_SUPPORTED;
        }
        return context.edge(state, grammar, child.pivots().subList(1, child.pivots().size() - 1), predicates, childKey,
                identity.version(child, evaluated), child.pivots());
    }

    private List<RuleEvidence> evaluateRules(final TopologyCandidate child, final BarSeries series) {
        final List<RuleEvidence> evidence = new ArrayList<>(childRules.size());
        for (final RelationshipRule rule : childRules) {
            final RuleEvidence result = rule.evaluate(child, series);
            if (!rule.id().equals(result.ruleId())) {
                throw new IllegalArgumentException(
                        "rule evidence id mismatch: rule " + rule.id() + " returned evidence for " + result.ruleId());
            }
            evidence.add(result);
        }
        return List.copyOf(evidence);
    }

    private record Decompositions(List<TopologyCandidate> candidates, boolean truncated) {
    }

    private Decompositions decompositions(final TopologyGrammar grammar, final ConfirmedPivot a,
            final List<ConfirmedPivot> inside, final ConfirmedPivot b) {
        final int interiorCount = grammar.requiredPivots() - 2;
        final List<TopologyCandidate> found = new ArrayList<>();
        if (policy.interior() == ScaleRelation.Interior.CONTIGUOUS) {
            if (inside.size() == interiorCount) {
                final List<ConfirmedPivot> sequence = new ArrayList<>(grammar.requiredPivots());
                sequence.add(a);
                sequence.addAll(inside);
                sequence.add(b);
                final TopologyCandidate candidate = shaped(grammar, sequence);
                if (candidate != null) {
                    found.add(candidate);
                }
            }
            return new Decompositions(found, false);
        }
        if (inside.size() < interiorCount) {
            return new Decompositions(found, false);
        }
        final Search search = new Search(grammar, a, b, inside, interiorCount);
        search.run(0, new ArrayList<>());
        return new Decompositions(search.found, search.truncated);
    }

    /** 在内部枢轴点上进行有界有序序列搜索。 */
    private final class Search {
        private final TopologyGrammar grammar;
        private final ConfirmedPivot a;
        private final ConfirmedPivot b;
        private final List<ConfirmedPivot> inside;
        private final int interiorCount;
        private final List<TopologyCandidate> found = new ArrayList<>();
        private int nodes;
        private boolean truncated;

        Search(final TopologyGrammar grammar, final ConfirmedPivot a, final ConfirmedPivot b,
                final List<ConfirmedPivot> inside, final int interiorCount) {
            this.grammar = grammar;
            this.a = a;
            this.b = b;
            this.inside = inside;
            this.interiorCount = interiorCount;
        }

        void run(final int from, final List<ConfirmedPivot> chosen) {
            if (truncated) {
                return;
            }
            if (++nodes > policy.nodeBudgetPerLeg()) {
                truncated = true;
                return;
            }
            if (chosen.size() == interiorCount) {
                if (chosen.get(chosen.size() - 1).type() == b.type()) {
                    return;
                }
                final List<ConfirmedPivot> sequence = new ArrayList<>(grammar.requiredPivots());
                sequence.add(a);
                sequence.addAll(chosen);
                sequence.add(b);
                final TopologyCandidate candidate = shaped(grammar, sequence);
                if (candidate != null) {
                    if (found.size() == policy.maxDecompositionsPerLeg()) {
                        truncated = true;
                        return;
                    }
                    found.add(candidate);
                }
                return;
            }
            final ConfirmedPivot previous = chosen.isEmpty() ? a : chosen.get(chosen.size() - 1);
            final int remaining = interiorCount - chosen.size();
            for (int i = from; i + remaining <= inside.size(); i++) {
                final ConfirmedPivot next = inside.get(i);
                if (next.type() == previous.type()) {
                    continue;
                }
                chosen.add(next);
                run(i + 1, chosen);
                chosen.remove(chosen.size() - 1);
                if (truncated) {
                    return;
                }
            }
        }
    }

    private TopologyCandidate shaped(final TopologyGrammar grammar, final List<ConfirmedPivot> sequence) {
        for (final WaveDirection direction : WaveDirection.values()) {
            final TopologyCandidate candidate = analyzer.shapedCandidate(grammar, direction, sequence);
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    /** 检查枢轴前缀是否与语法前缀一致。 */
    private boolean anyDirectionMatchesPrefix(final TopologyGrammar grammar, final List<ConfirmedPivot> prefix) {
        for (final WaveDirection direction : WaveDirection.values()) {
            if (analyzer.matchesPartialShape(grammar, direction, prefix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean sameAnchor(final ConfirmedPivot child, final ConfirmedPivot parent) {
        return child.pivotIndex() == parent.pivotIndex() && child.type() == parent.type()
                && child.price().compareTo(parent.price()) == 0;
    }

    private static ScaleRelation.Predicate anchorPredicate(final String id, final ConfirmedPivot parentAnchor,
            final ConfirmedPivot childPivot, final boolean exact) {
        if (exact) {
            return new ScaleRelation.Predicate(id, EvidenceState.PASS,
                    "child pivot matches parent anchor " + describe(parentAnchor));
        }
        if (childPivot == null) {
            return new ScaleRelation.Predicate(id, EvidenceState.FAIL,
                    "child tape has no pivot at parent anchor " + describe(parentAnchor));
        }
        return new ScaleRelation.Predicate(id, EvidenceState.FAIL,
                "child pivot " + describe(childPivot) + " differs from parent anchor " + describe(parentAnchor));
    }

    private static String describe(final ConfirmedPivot pivot) {
        return pivot.pivotIndex() + ":" + pivot.type() + ":" + pivot.price();
    }

    /** 在某一确切的 K 线索引处，即纸带枢轴的位置，或者为-1。 */
    private static int positionOf(final List<ConfirmedPivot> tape, final int pivotIndex) {
        int low = 0;
        int high = tape.size() - 1;
        while (low <= high) {
            final int mid = (low + high) >>> 1;
            final int value = tape.get(mid).pivotIndex();
            if (value == pivotIndex) {
                return mid;
            }
            if (value < pivotIndex) {
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return -1;
    }

    /** 枢轴点严格位于两根 K 线索引之间，通过区间查找确定。 */
    private static List<ConfirmedPivot> interior(final List<ConfirmedPivot> tape, final int fromIndex,
            final int toIndex) {
        int low = 0;
        int high = tape.size();
        while (low < high) {
            final int mid = (low + high) >>> 1;
            if (tape.get(mid).pivotIndex() <= fromIndex) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        int end = low;
        while (end < tape.size() && tape.get(end).pivotIndex() < toIndex) {
            end++;
        }
        return tape.subList(low, end);
    }

    private static final class LegContext {
        private final ScaleRelation.Scale parentScale;
        private final ScaleRelation.Scale childScale;
        private final Parent parent;
        private final int leg;
        private final ConfirmedPivot start;
        private final ConfirmedPivot end;
        private final List<ConfirmedPivot> witnesses;

        LegContext(final ScaleRelation.Scale parentScale, final ScaleRelation.Scale childScale, final Parent parent,
                final int leg, final ConfirmedPivot start, final ConfirmedPivot end,
                final List<ConfirmedPivot> witnesses) {
            this.parentScale = parentScale;
            this.childScale = childScale;
            this.parent = parent;
            this.leg = leg;
            this.start = start;
            this.end = end;
            this.witnesses = witnesses;
        }

        /**
         * 构建边界。
         *
         * @param state        关系状态
         * @param grammar      测试子语法，或 {@code null}
         * @param used         子枢轴点依赖于除锚点见证之外的其他因素。
         * @param predicates   测试谓词
         * @param childKey     子候选键，或 {@code null}
         * @param childVersion 候选子版本，或 {@code null}
         * @param fullSequence 当存在完整子序列时，否则为空
         */
        ScaleRelation.Edge edge(final ScaleRelation.State state, final TopologyGrammar grammar,
                final List<ConfirmedPivot> used, final List<ScaleRelation.Predicate> predicates, final String childKey,
                final String childVersion, final List<ConfirmedPivot> fullSequence) {
            final List<ConfirmedPivot> evidence;
            if (fullSequence.isEmpty()) {
                final TreeMap<Integer, ConfirmedPivot> byIndex = new TreeMap<>();
                for (final ConfirmedPivot pivot : used) {
                    byIndex.put(pivot.pivotIndex(), pivot);
                }
                for (final ConfirmedPivot pivot : witnesses) {
                    byIndex.putIfAbsent(pivot.pivotIndex(), pivot);
                }
                evidence = List.copyOf(byIndex.values());
            } else {
                evidence = fullSequence;
            }
            final int count = evidence.size();
            final List<ConfirmedPivot> stored = count > ScaleRelation.MAX_STORED_CHILD_PIVOTS
                    ? evidence.subList(0, ScaleRelation.MAX_STORED_CHILD_PIVOTS)
                    : evidence;
            int availableAt = 0;
            for (final ConfirmedPivot pivot : parent.candidate().pivots()) {
                availableAt = Math.max(availableAt, pivot.confirmationIndex());
            }
            for (final ConfirmedPivot pivot : evidence) {
                availableAt = Math.max(availableAt, pivot.confirmationIndex());
            }
            final StringBuilder identityText = new StringBuilder();
            identityText.append(parent.key())
                    .append('|')
                    .append(leg)
                    .append('|')
                    .append(parentScale.name())
                    .append('>')
                    .append(childScale.name())
                    .append('|')
                    .append(grammar == null ? "-" : grammar.name());
            for (final ConfirmedPivot pivot : fullSequence) {
                identityText.append('|').append(describe(pivot));
            }
            final String key = ScaleRelation.digest(identityText.toString());
            final StringBuilder versionText = new StringBuilder();
            versionText.append(state.label()).append('|').append(parent.version()).append('|').append(availableAt);
            for (final ScaleRelation.Predicate predicate : predicates) {
                versionText.append('|')
                        .append(predicate.id())
                        .append(':')
                        .append(predicate.state())
                        .append(':')
                        .append(predicate.detail());
            }
            final String version = key + "@" + ScaleRelation.digest(versionText.toString());
            return new ScaleRelation.Edge(key, version, parentScale.name(), childScale.name(), parent.key(),
                    parent.version(), parent.candidate().grammar(), parent.candidate().direction(), leg, start, end,
                    state, grammar, childKey, childVersion, stored, count, predicates, availableAt);
        }
    }
}
