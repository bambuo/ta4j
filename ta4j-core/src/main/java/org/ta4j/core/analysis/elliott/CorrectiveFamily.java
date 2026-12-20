/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.ta4j.core.indicators.elliott.ScenarioType;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 实验性纠正措施与家族档案的评判依据是通过明确的父子关系划分来确定的。
 *
 * <p>
 * 该图表描述了一个严格的研究假设（之字形 5-3-5，常规或扩展的平面 3-3-5，收缩三角形 3-3-3-3-3），而不是一般的艾略特法则。 A
 * {@link Verdict}
 * 结合了两种独立的证据，用于一个父级候选者：<em>信封和</em>基于父级的标准化价格进行预测，而<em>细分和</em>证据则来自子级因果关系的
 * {@link ScaleRelation.Edge relations}。 如果一个父形符合信封的外形要求，但其子形未被证实，则仅属于
 * {@link Status#SHAPE_COMPATIBLE}；如果一个形状被某个轮廓所排除，则属于
 * {@link Status#OUTSIDE_PROFILE}，这仅是对该轮廓的描述，而非其他。
 * 评估是一个其输入参数的纯函数：它从不搜索、跳过转折点、替代其他家族，也不读取超出所提供的父转折点和边缘之外的任何内容。
 *
 * <p>
 * 这是包级私有研究工具；它重用已释放的 {@link ScenarioType} 身份，而不改变其含义。
 *
 * @since 0.27.1
 */
final class CorrectiveFamily {

    /** 配置文件定义的版本；当谓词发生变化时会有波动。 */
    static final int PROFILE_REVISION = 1;

    /** 默认情况下，大多数子组合列表只有一个判决。 */
    static final int DEFAULT_MAX_COMPOSITIONS = 8;

    private static final String REGULAR_FLAT_MIN_RETRACEMENT = "0.9";
    private static final String REGULAR_FLAT_MAX_OVERSHOOT = "0.1";

    private CorrectiveFamily() {
    }

    /**
     * 一个具有约束性、可独立选择的修正族配置。
     *
     * @since 0.27.1
     */
    enum Profile {
        /** A/B/C 类型，有 5-3-5 个子节点；B 部分会回抽A，C 会超过A 的终点。 */
        ZIGZAG("zigzag", ScenarioType.CORRECTIVE_ZIGZAG, TopologyGrammar.CORRECTIVE_3,
                List.of(TopologyGrammar.MOTIVE_5, TopologyGrammar.CORRECTIVE_3, TopologyGrammar.MOTIVE_5)),
        /** A/B/C 结构中有 3-3-5 个子结构；B 位于A 的起始点附近，C 则略低于A。 */
        REGULAR_FLAT("regular-flat", ScenarioType.CORRECTIVE_FLAT, TopologyGrammar.CORRECTIVE_3,
                List.of(TopologyGrammar.CORRECTIVE_3, TopologyGrammar.CORRECTIVE_3, TopologyGrammar.MOTIVE_5)),
        /** A/B/C 与 3-3-5 个孩子；B 经过A 的起始点，C 经过A 的终点。 */
        EXPANDED_FLAT("expanded-flat", ScenarioType.CORRECTIVE_FLAT, TopologyGrammar.CORRECTIVE_3,
                List.of(TopologyGrammar.CORRECTIVE_3, TopologyGrammar.CORRECTIVE_3, TopologyGrammar.MOTIVE_5)),
        /**
         * A/B/C/D/E 与 3-3-3-3-3 个子女一起处于一个严格收缩的封套内；这五条腿由一个六点枢轴容器支撑。
         */
        CONTRACTING_TRIANGLE("contracting-triangle", ScenarioType.CORRECTIVE_TRIANGLE, TopologyGrammar.MOTIVE_5,
                List.of(TopologyGrammar.CORRECTIVE_3, TopologyGrammar.CORRECTIVE_3, TopologyGrammar.CORRECTIVE_3,
                        TopologyGrammar.CORRECTIVE_3, TopologyGrammar.CORRECTIVE_3));

        private final String id;
        private final ScenarioType scenarioType;
        private final TopologyGrammar parentGrammar;
        private final List<TopologyGrammar> childGrammars;

        Profile(final String id, final ScenarioType scenarioType, final TopologyGrammar parentGrammar,
                final List<TopologyGrammar> childGrammars) {
            this.id = id;
            this.scenarioType = scenarioType;
            this.parentGrammar = parentGrammar;
            this.childGrammars = childGrammars;
        }

        /** @return 在配方和产物中使用的稳定配置文件标识符 */
        String id() {
            return id;
        }

        /** @return 发布的分类标识，此配置文件范围有限 */
        ScenarioType scenarioType() {
            return scenarioType;
        }

        /**
         * @return 语法，其候选者充当父元素；三角形使用了一个六分位容器，因为其形状是由信封谓词来检查的，而不是由容器语法来检查的。
         */
        TopologyGrammar parentGrammar() {
            return parentGrammar;
        }

        /** @return 每个父级必须细分为子级 */
        List<TopologyGrammar> childGrammars() {
            return childGrammars;
        }

        /** @return 将儿童语法作为一个简洁的标签，例如 {@code 5-3-5} */
        String subdivision() {
            final List<String> counts = new ArrayList<>();
            for (final TopologyGrammar grammar : childGrammars) {
                counts.add(Integer.toString(grammar.legCount()));
            }
            return String.join("-", counts);
        }

        /** @return 该配置文件是否包含声明了容差区间的参数 */
        boolean hasTolerances() {
            return this == REGULAR_FLAT;
        }

        static Profile fromId(final String id) {
            for (final Profile profile : values()) {
                if (profile.id.equals(id)) {
                    return profile;
                }
            }
            throw new IllegalArgumentException("unknown corrective-family profile '" + id + "'; expected one of "
                    + Arrays.stream(values()).map(Profile::id).toList());
        }
    }

    /**
     * 一个选定的个人资料，其中标明了其实验性范围。
     *
     * <p>
     * 只有常规平盘具有带状结构：{@code minRetracement} 是A 波幅中最小的回调幅度，而 {@code maxOvershoot} 则是A
     * 波幅中最大的超调幅度，两者都是以A 波幅为基准的比例。这些默认值被标记为实验性设置，而非经过拟合得到的优化值。
     *
     * @param profile        选定的配置文件
     * @param minRetracement 仅常规平铺，在 {@code (0, 1]} 中；否则在 {@code null} 中
     * @param maxOvershoot   仅常规平开，正值；否则为 {@code null}
     * @since 0.27.1
     */
    record Spec(Profile profile, BigDecimal minRetracement, BigDecimal maxOvershoot) {

        Spec {
            Objects.requireNonNull(profile, "profile");
            if (profile.hasTolerances()) {
                Objects.requireNonNull(minRetracement, "minRetracement");
                Objects.requireNonNull(maxOvershoot, "maxOvershoot");
                if (minRetracement.signum() <= 0 || minRetracement.compareTo(BigDecimal.ONE) > 0) {
                    throw new IllegalArgumentException(
                            "minRetracement must lie in (0, 1] but was " + minRetracement.toPlainString());
                }
                if (maxOvershoot.signum() <= 0) {
                    throw new IllegalArgumentException(
                            "maxOvershoot must be positive but was " + maxOvershoot.toPlainString());
                }
                minRetracement = minRetracement.stripTrailingZeros();
                maxOvershoot = maxOvershoot.stripTrailingZeros();
            } else if (minRetracement != null || maxOvershoot != null) {
                throw new IllegalArgumentException(
                        "profile " + profile.id() + " has no tolerance bands; remove minRetracement/maxOvershoot");
            }
        }

        /**
         * @param profile 选定的配置文件
         * @return 使用已声明默认区间的配置
         */
        static Spec defaults(final Profile profile) {
            return profile.hasTolerances()
                    ? new Spec(profile, new BigDecimal(REGULAR_FLAT_MIN_RETRACEMENT),
                            new BigDecimal(REGULAR_FLAT_MAX_OVERSHOOT))
                    : new Spec(profile, null, null);
        }

        /**
         * @return 相同的基础定义及其有效带，例如：
         *         {@code regular-flat/1{minRetracement=0.9,maxOvershoot=0.1}}
         */
        String version() {
            final StringBuilder text = new StringBuilder(profile.id()).append('/').append(PROFILE_REVISION);
            if (profile.hasTolerances()) {
                text.append("{minRetracement=")
                        .append(minRetracement.toPlainString())
                        .append(",maxOvershoot=")
                        .append(maxOvershoot.toPlainString())
                        .append('}');
            }
            return text.toString();
        }
    }

    /** 针对一个父候选项的一个配置的整体结果。 */
    enum Status {
        /** 通道突破，每个父级别都有已验证的子级别划分。 */
        VERIFIED,
        /** 信封线通过；子细分部分处于待定状态或没有相关证据。 */
        SHAPE_COMPATIBLE,
        /** 信封或子分区与配置相矛盾。 */
        OUTSIDE_PROFILE,
        /** 缺乏证据或限制因素使得无法进行检查。 */
        UNAVAILABLE;

        String label() {
            return name().toLowerCase(Locale.ROOT).replace('_', '-');
        }
    }

    /** 一个父分支的细分状态 */
    enum LegState {
        SUPPORTED, CONFLICTING, PENDING, NO_EVIDENCE;

        String label() {
            return name().toLowerCase(Locale.ROOT).replace('_', '-');
        }
    }

    /**
     * 为某个父级查询的儿童关系。
     *
     * @param key               边缘键
     * @param version           边缘版本
     * @param state             关系状态
     * @param childCandidateKey 儿童候选身份，或 {@code null}
     * @param childPivots       子 pivots 依赖于边缘，与关系边缘完全匹配（最多
     *                          {@link ScaleRelation#MAX_STORED_CHILD_PIVOTS}）
     * @param childPivotCount   边缘所依赖的子枢数量；当存储的序列被截断时，超过 {@code childPivots.size()}。
     * @param availableAt       边缘证据的确认指数
     * @param predicates        已测试的边界条件。
     */
    record ChildEdge(String key, String version, ScaleRelation.State state, String childCandidateKey,
            List<ConfirmedPivot> childPivots, int childPivotCount, int availableAt,
            List<ScaleRelation.Predicate> predicates) {
        ChildEdge {
            childPivots = List.copyOf(childPivots);
            predicates = List.copyOf(predicates);
        }
    }

    /**
     * 一个父代分支的细分证据。
     *
     * @param leg      零基父线段
     * @param expected 配置文件所需的子语法。
     * @param state    状态
     * @param edges    已查询的子关系，按关键排序
     */
    record Leg(int leg, TopologyGrammar expected, LegState state, List<ChildEdge> edges) {
        Leg {
            edges = List.copyOf(edges);
        }
    }

    /**
     * 一种方法是通过从子分解中组合已验证的父级元素。
     *
     * @param key      组合恒等式
     * @param edgeKeys 每一条腿支持的边缘键，按腿顺序排列
     */
    record Composition(String key, List<String> edgeKeys) {
        Composition {
            edgeKeys = List.copyOf(edgeKeys);
        }
    }

    /**
     * 对一个父候选对象的不变判断。
     *
     * @param key                   档案、父级规模和候补者身份一致；与证据无关
     * @param version               完整判断的 {@code key@digest}
     * @param spec                  轮廓和有效区间
     * @param parentScale           父级比例名称
     * @param parentCandidateKey    父候选标识
     * @param parentVersion         父候选版本
     * @param parentDirection       父候选方向
     * @param parentPivots          父级 pivots 信封是从计算得出的
     * @param status                结果
     * @param reason                短视的、机器难以理解的、状态的原因
     * @param envelope              具有实际值的信封谓词
     * @param legs                  每级细分证据。
     * @param compositions          最多 {@code maxCompositions} 个组合
     * @param compositionCount      精确的组成数量（饱和）
     * @param compositionsTruncated 无论是 {@code compositions} 省略了某些内容
     * @param evidenceComplete      确认儿童关系搜索是否完成。
     * @param availableAt           所有使用的证据的最大确认指数
     */
    record Verdict(String key, String version, Spec spec, String parentScale, String parentCandidateKey,
            String parentVersion, WaveDirection parentDirection, List<ConfirmedPivot> parentPivots, Status status,
            String reason, List<ScaleRelation.Predicate> envelope, List<Leg> legs, List<Composition> compositions,
            long compositionCount, boolean compositionsTruncated, boolean evidenceComplete, int availableAt) {
        Verdict {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(spec, "spec");
            Objects.requireNonNull(status, "status");
            parentPivots = List.copyOf(parentPivots);
            envelope = List.copyOf(envelope);
            legs = List.copyOf(legs);
            compositions = List.copyOf(compositions);
        }
    }

    /**
     * 针对一个父级候选项与一个配置文件进行比较。
     *
     * @param spec             选定的轮廓和带状区域
     * @param parentScale      父级比例名称
     * @param parent           具有同一身份的父母候选项
     * @param edges            此父元素的属性（任何子元素、任何状态）
     * @param evidenceComplete 本次观察中的儿童关系搜索是否涵盖了所有被要求检查的内容
     * @param maxCompositions  列出的大部分组合
     * @return 判决
     */
    static Verdict evaluate(final Spec spec, final String parentScale, final ScaleRelationExtractor.Parent parent,
            final List<ScaleRelation.Edge> edges, final boolean evidenceComplete, final int maxCompositions) {
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(parentScale, "parentScale");
        Objects.requireNonNull(parent, "parent");
        if (maxCompositions < 1) {
            throw new IllegalArgumentException("maxCompositions must be positive");
        }
        final Profile profile = spec.profile();
        final TopologyCandidate candidate = parent.candidate();
        if (candidate.grammar() != profile.parentGrammar()) {
            throw new IllegalArgumentException("profile " + profile.id() + " judges " + profile.parentGrammar()
                    + " parents, not " + candidate.grammar());
        }
        final List<ConfirmedPivot> pivots = candidate.pivots();
        final List<ScaleRelation.Predicate> envelope = profile == Profile.CONTRACTING_TRIANGLE
                ? triangleEnvelope(pivots)
                : abcEnvelope(spec, pivots);
        final List<Leg> legs = legs(profile, parentScale, parent, edges);
        int availableAt = 0;
        for (final ConfirmedPivot pivot : pivots) {
            availableAt = Math.max(availableAt, pivot.confirmationIndex());
        }
        for (final Leg leg : legs) {
            for (final ChildEdge edge : leg.edges()) {
                availableAt = Math.max(availableAt, edge.availableAt());
            }
        }
        final boolean envelopeUnavailable = envelope.stream()
                .anyMatch(predicate -> predicate.state() == EvidenceState.UNAVAILABLE);
        final boolean envelopeFailed = envelope.stream().anyMatch(predicate -> predicate.state() == EvidenceState.FAIL);
        final boolean allSupported = legs.stream().allMatch(leg -> leg.state() == LegState.SUPPORTED);
        final boolean anyConflict = legs.stream().anyMatch(leg -> leg.state() == LegState.CONFLICTING);
        final Status status;
        final String reason;
        if (envelopeUnavailable) {
            status = Status.UNAVAILABLE;
            reason = "envelope-unavailable";
        } else if (envelopeFailed) {
            status = Status.OUTSIDE_PROFILE;
            reason = "envelope";
        } else if (allSupported) {
            status = Status.VERIFIED;
            reason = "subdivision-verified";
        } else if (!evidenceComplete) {
            status = Status.UNAVAILABLE;
            reason = "search-bound-hit";
        } else if (anyConflict) {
            status = Status.OUTSIDE_PROFILE;
            reason = "child-subdivision";
        } else {
            status = Status.SHAPE_COMPATIBLE;
            reason = "child-subdivision-unproven";
        }
        final String key = ScaleRelation.digest("family|" + spec.version() + "|" + parentScale + "|" + parent.key());
        final List<Composition> compositions = new ArrayList<>();
        long total = 0;
        boolean truncated = false;
        if (status == Status.VERIFIED) {
            final List<List<ChildEdge>> supported = new ArrayList<>();
            for (final Leg leg : legs) {
                supported.add(leg.edges().stream().filter(CorrectiveFamily::isSupported).toList());
            }
            total = 1;
            for (final List<ChildEdge> perLeg : supported) {
                total = saturatingMultiply(total, perLeg.size());
            }
            final int[] cursor = new int[supported.size()];
            final long listed = Math.min(total, maxCompositions);
            for (long n = 0; n < listed; n++) {
                final List<String> edgeKeys = new ArrayList<>(cursor.length);
                for (int leg = 0; leg < cursor.length; leg++) {
                    edgeKeys.add(supported.get(leg).get(cursor[leg]).key());
                }
                compositions
                        .add(new Composition(ScaleRelation.digest(key + "|" + String.join(",", edgeKeys)), edgeKeys));
                for (int leg = cursor.length - 1; leg >= 0; leg--) {
                    if (++cursor[leg] < supported.get(leg).size()) {
                        break;
                    }
                    cursor[leg] = 0;
                }
            }
            truncated = total > listed;
        }
        final StringBuilder identity = new StringBuilder(spec.version()).append('|')
                .append(parent.version())
                .append('|')
                .append(status.label())
                .append('|')
                .append(reason)
                .append('|')
                .append(evidenceComplete)
                .append('|')
                .append(availableAt);
        envelope.forEach(predicate -> identity.append('|')
                .append(predicate.id())
                .append(':')
                .append(predicate.state())
                .append(':')
                .append(predicate.detail()));
        for (final Leg leg : legs) {
            identity.append("|leg").append(leg.leg()).append(':').append(leg.state());
            leg.edges().forEach(edge -> identity.append(',').append(edge.version()));
        }
        compositions.forEach(composition -> identity.append('|').append(composition.key()));
        identity.append('|').append(total).append(truncated);
        return new Verdict(key, key + "@" + ScaleRelation.digest(identity.toString()), spec, parentScale, parent.key(),
                parent.version(), candidate.direction(), pivots, status, reason, envelope, legs, compositions, total,
                truncated, evidenceComplete, availableAt);
    }

    private static boolean isSupported(final ChildEdge edge) {
        return edge.state() == ScaleRelation.State.SUBDIVISION_SUPPORTED;
    }

    private static long saturatingMultiply(final long left, final long right) {
        final long high = Math.multiplyHigh(left, right);
        final long low = left * right;
        return high != 0 || low < 0 ? Long.MAX_VALUE : low;
    }

    private static List<Leg> legs(final Profile profile, final String parentScale,
            final ScaleRelationExtractor.Parent parent, final List<ScaleRelation.Edge> edges) {
        final List<Leg> legs = new ArrayList<>();
        final List<TopologyGrammar> expected = profile.childGrammars();
        for (int leg = 0; leg < expected.size(); leg++) {
            final int index = leg;
            final List<ChildEdge> forLeg = edges.stream()
                    .filter(edge -> edge.parentLeg() == index && edge.parentScale().equals(parentScale)
                            && edge.parentCandidateKey().equals(parent.key())
                            && edge.childGrammar() == expected.get(index))
                    .sorted(Comparator.comparing(ScaleRelation.Edge::key))
                    .map(edge -> new ChildEdge(edge.key(), edge.version(), edge.state(), edge.childCandidateKey(),
                            edge.childPivots(), edge.childPivotCount(), edge.availableAt(), edge.predicates()))
                    .toList();
            final LegState state;
            if (forLeg.stream().anyMatch(edge -> edge.state() == ScaleRelation.State.SUBDIVISION_SUPPORTED)) {
                state = LegState.SUPPORTED;
            } else if (forLeg.stream().anyMatch(edge -> edge.state() == ScaleRelation.State.CONFLICTING_EVIDENCE)) {
                state = LegState.CONFLICTING;
            } else if (forLeg.stream().anyMatch(edge -> edge.state() == ScaleRelation.State.PENDING_CONFIRMATION)) {
                state = LegState.PENDING;
            } else {
                state = LegState.NO_EVIDENCE;
            }
            legs.add(new Leg(leg, expected.get(leg), state, forLeg));
        }
        return legs;
    }

    // ------------------------------------------------------------- envelope

    private static List<ScaleRelation.Predicate> abcEnvelope(final Spec spec, final List<ConfirmedPivot> pivots) {
        final Num origin = pivots.get(0).price();
        final NumFactory factory = origin.getNumFactory();
        final Num first = pivots.get(1).price().minus(origin);
        final List<ScaleRelation.Predicate> predicates = new ArrayList<>();
        if (first.isZero()) {
            predicates.add(new ScaleRelation.Predicate("amplitude", EvidenceState.UNAVAILABLE,
                    "A amplitude is zero; normalized ratios are undefined"));
            return predicates;
        }
        final Num sign = first.isPositive() ? factory.one() : factory.one().negate();
        final Num u1 = sign.multipliedBy(first);
        final Num u2 = sign.multipliedBy(pivots.get(2).price().minus(origin));
        final Num u3 = sign.multipliedBy(pivots.get(3).price().minus(origin));
        predicates.add(new ScaleRelation.Predicate("amplitude", EvidenceState.PASS, "a=" + u1));
        predicates.add(state("b-below-a-end", u2.isLessThan(u1), "u2=" + u2 + " u1=" + u1));
        predicates.add(state("c-above-b-end", u3.isGreaterThan(u2), "u3=" + u3 + " u2=" + u2));
        final Num retracement = u1.minus(u2);
        final Num overshoot = u3.minus(u1);
        final String ratios = "rB=" + retracement.dividedBy(u1) + " oC=" + overshoot.dividedBy(u1);
        switch (spec.profile()) {
        case ZIGZAG -> {
            predicates.add(
                    state("b-retracement", retracement.isPositive() && u2.isPositive(), ratios + " required 0<rB<1"));
            predicates.add(state("c-overshoot", overshoot.isPositive(), ratios + " required oC>0"));
        }
        case REGULAR_FLAT -> {
            final Num min = factory.numOf(spec.minRetracement().toPlainString());
            final Num max = factory.numOf(spec.maxOvershoot().toPlainString());
            predicates.add(
                    state("b-retracement", retracement.isGreaterThanOrEqual(min.multipliedBy(u1)) && !u2.isNegative(),
                            ratios + " required " + spec.minRetracement().toPlainString() + "<=rB<=1"));
            predicates.add(
                    state("c-overshoot", overshoot.isPositive() && overshoot.isLessThanOrEqual(max.multipliedBy(u1)),
                            ratios + " required 0<oC<=" + spec.maxOvershoot().toPlainString()));
        }
        case EXPANDED_FLAT -> {
            predicates.add(state("b-retracement", u2.isNegative(), ratios + " required rB>1"));
            predicates.add(state("c-overshoot", overshoot.isPositive(), ratios + " required oC>0"));
        }
        default -> throw new IllegalStateException("not an A/B/C profile: " + spec.profile());
        }
        return predicates;
    }

    private static List<ScaleRelation.Predicate> triangleEnvelope(final List<ConfirmedPivot> pivots) {
        final Num origin = pivots.get(0).price();
        final NumFactory factory = origin.getNumFactory();
        final Num first = pivots.get(1).price().minus(origin);
        final List<ScaleRelation.Predicate> predicates = new ArrayList<>();
        if (first.isZero()) {
            predicates.add(new ScaleRelation.Predicate("amplitude", EvidenceState.UNAVAILABLE,
                    "A amplitude is zero; the envelope is undefined"));
            return predicates;
        }
        final Num sign = first.isPositive() ? factory.one() : factory.one().negate();
        final Num[] u = new Num[6];
        for (int i = 0; i < u.length; i++) {
            u[i] = sign.multipliedBy(pivots.get(i).price().minus(origin));
        }
        final int i1 = pivots.get(1).pivotIndex();
        final int i2 = pivots.get(2).pivotIndex();
        final int i3 = pivots.get(3).pivotIndex();
        final int i4 = pivots.get(4).pivotIndex();
        final int i5 = pivots.get(5).pivotIndex();
        predicates.add(new ScaleRelation.Predicate("amplitude", EvidenceState.PASS, "a=" + u[1]));
        predicates.add(state("upper-extrema-inward", u[1].isGreaterThan(u[3]) && u[3].isGreaterThan(u[5]),
                "A=" + u[1] + " C=" + u[3] + " E=" + u[5] + " required A>C>E"));
        predicates.add(
                state("lower-extrema-inward", u[2].isLessThan(u[4]), "B=" + u[2] + " D=" + u[4] + " required B<D"));
        predicates.add(state("b-inside-start-envelope", u[2].isPositive() && u[2].isLessThan(u[1]),
                "B=" + u[2] + " required 0<B<A=" + u[1]));
        final Num upperAtStart = u[1];
        final Num upperAtEnd = line(factory, i1, u[1], i3, u[3], i5);
        final Num lowerAtStart = line(factory, i2, u[2], i4, u[4], i1);
        final Num lowerAtEnd = line(factory, i2, u[2], i4, u[4], i5);
        final Num widthStart = upperAtStart.minus(lowerAtStart);
        final Num widthEnd = upperAtEnd.minus(lowerAtEnd);
        predicates.add(state("boundaries-not-crossed", widthStart.isPositive() && widthEnd.isPositive(),
                "width@" + i1 + "=" + widthStart + " width@" + i5 + "=" + widthEnd + " required both >0"));
        predicates.add(state("envelope-contracting", widthStart.isGreaterThan(widthEnd),
                "width@" + i1 + "=" + widthStart + " width@" + i5 + "=" + widthEnd + " required start>end"));
        predicates.add(
                state("e-inside-envelope", u[5].isLessThanOrEqual(upperAtEnd) && u[5].isGreaterThanOrEqual(lowerAtEnd),
                        "E=" + u[5] + " upper@" + i5 + "=" + upperAtEnd + " lower@" + i5 + "=" + lowerAtEnd
                                + " required lower<=E<=upper (no throw-over)"));
        return predicates;
    }

    /** 通过两个（索引，值）点的线在 {@code at} 处的数值。 */
    private static Num line(final NumFactory factory, final int indexA, final Num valueA, final int indexB,
            final Num valueB, final int at) {
        final Num run = factory.numOf(indexB - indexA);
        return valueA.plus(valueB.minus(valueA).multipliedBy(factory.numOf(at - indexA)).dividedBy(run));
    }

    private static ScaleRelation.Predicate state(final String id, final boolean pass, final String detail) {
        return new ScaleRelation.Predicate(id, pass ? EvidenceState.PASS : EvidenceState.FAIL, detail);
    }
}
