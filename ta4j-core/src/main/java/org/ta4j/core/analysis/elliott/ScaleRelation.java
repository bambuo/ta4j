/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.HexFormat;

/**
 * 实验性因果父子关系研究表面的词汇表。
 *
 * <p>
 * 该关系描述了两个<em>明确声明的</em>尺度与候选对象在更粗的尺度上的某个分支之间的关系，仅使用在光标所在位置已确认的证据。
 * 包含、细分支持、冲突以及非嵌套是三个不同的发现：一个兼容的方向、一个程度标签或一个共享区间从来都不是细分的证据。 记录是不可改变的；改变的关系意味着新的
 * {@link Edge#version() version} 和新的 {@link Event}，而不是重新编写。
 *
 * <p>
 * 这里的全部内容都是包级私有的研究工具；它们不属于已发布的 {@code org.ta4j.core.indicators.elliott}
 * 级别界面，也不会与之接触。
 */
final class ScaleRelation {

    /** 一项研究可能涉及的最大规模 */
    static final int MAX_SCALES = 3;

    /** 每个观测值中默认的保留边缘上限。 */
    static final int DEFAULT_EDGE_CAP = 256;

    /** 默认分解按照父语法和子语法规则进行保留。 */
    static final int DEFAULT_MAX_DECOMPOSITIONS_PER_LEG = 8;

    /** 默认搜索节点的预算与父级和子级语法相关。 */
    static final int DEFAULT_NODE_BUDGET_PER_LEG = 20_000;

    /** 大多数儿童枢轴点的一侧存储了原始文本；完整的数量被保留下来。 */
    static final int MAX_STORED_CHILD_PIVOTS = 64;

    private ScaleRelation() {
    }

    /** 如何将一个父级级别与当前光标所在位置的子级比例相关联。 */
    enum State {
        /** 子枢轴位于该线段内，但未测试任何明确的细分。 */
        CONTAINED_ONLY("contained-only"),
        /** 锚点和前缀是一致的，但最后一个子确认需要完成。 */
        PENDING_CONFIRMATION("pending-confirmation"),
        /** 存在一种精确且连续的、符合规则的子分解。 */
        SUBDIVISION_SUPPORTED("subdivision-supported"),
        /**
         * 子结构存在于分支内部，与声明的语法规则相矛盾。
         */
        CONFLICTING_EVIDENCE("conflicting-evidence"),
        /** 该子带没有匹配的精确锚点，也没有内部结构。 */
        NOT_NESTED("not-nested");

        private final String label;

        State(final String label) {
            this.label = label;
        }

        String label() {
            return label;
        }

        static State fromLabel(final String label) {
            for (final State state : values()) {
                if (state.label.equals(label)) {
                    return state;
                }
            }
            throw new IllegalArgumentException("unknown relation state: " + label);
        }
    }

    /**
     * 是否子内部锚点必须完全位于锚点之间的枢轴点。
     */
    enum Interior {
        /** 锚点之间的儿童磁带与语法内部完全一致。 */
        CONTIGUOUS,
        /** 在锚点之间的额外子结构可以跳过（更精细的子波）。 */
        ALLOW_SKIPPED
    }

    /** 边缘版本是否成为或不再是活动视图。 */
    enum Lifecycle {
        ACTIVE, ENDED
    }

    /** 为什么某个边缘版本出现或停止活跃。 */
    enum Reason {
        /** 边缘的首次观察 */
        OBSERVED,
        /** 相同的边缘身份，新的状态或证据。 */
        REVISED,
        /** 被替换为同一父级结构和子级证据的新状态。 */
        SUPERSEDED,
        /** 在相同的来源处，原始候选者被修订后的候选者所取代。 */
        PARENT_REVISED,
        /** 父拓扑结构被明确无效。 */
        PARENT_INVALIDATED,
        /** 如果没有被取消，则不再报告父级候选者。 */
        PARENT_RETIRED,
        /** 位于边缘的枢轴所依赖的支撑或修订了。 */
        CHILD_WITHDRAWN,
        /** 边缘被保留边缘盖帽所移除，而非因证据而移除。 */
        CAP_RETIRED
    }

    /** 对关系进行类似规则的测试，并明确说明证据状态。 */
    record Predicate(String id, EvidenceState state, String detail) {
        Predicate {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(detail, "detail");
        }
    }

    /** 声明了一个比例；{@code rank} 是其在声明顺序中的持仓。 */
    record Scale(String name, int rank) {
        Scale {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("scale name must not be blank");
            }
            if (rank < 0) {
                throw new IllegalArgumentException("scale rank must not be negative");
            }
        }
    }

    /** 在两个比例之间声明一个父子链接。 */
    record Link(String parent, String child) {
        Link {
            Objects.requireNonNull(parent, "parent");
            Objects.requireNonNull(child, "child");
        }
    }

    /** 为某一父语法和分支提供的子语法分解方案。 */
    @FunctionalInterface
    interface ChildGrammars {
        List<TopologyGrammar> forLeg(TopologyGrammar parent, int leg);
    }

    /**
     * 提取策略
     *
     * @param parentGrammar           语法，其候选者充当父代角色。
     * @param interior                内部锚定策略
     * @param edgeCap                 每次观察中保留的边缘
     * @param maxDecompositionsPerLeg 按照子句和子语法规则保留的分解结果
     * @param nodeBudgetPerLeg        每条路径上的搜索节点以及子语法
     * @param childGrammars           按父路径声明子语法
     */
    record Policy(TopologyGrammar parentGrammar, Interior interior, int edgeCap, int maxDecompositionsPerLeg,
            int nodeBudgetPerLeg, ChildGrammars childGrammars) {
        Policy {
            Objects.requireNonNull(parentGrammar, "parentGrammar");
            Objects.requireNonNull(interior, "interior");
            Objects.requireNonNull(childGrammars, "childGrammars");
            if (edgeCap < 1) {
                throw new IllegalArgumentException("edgeCap must be positive");
            }
            if (maxDecompositionsPerLeg < 1) {
                throw new IllegalArgumentException("maxDecompositionsPerLeg must be positive");
            }
            if (nodeBudgetPerLeg < 1) {
                throw new IllegalArgumentException("nodeBudgetPerLeg must be positive");
            }
        }

        /**
         * 默认声明： impulse 波（1、3、5）被视为五波结构，而反冲波（2、4）则被视为三波修正。
         *
         * @return 默认策略
         */
        static Policy defaults() {
            return new Policy(TopologyGrammar.MOTIVE_5, Interior.CONTIGUOUS, DEFAULT_EDGE_CAP,
                    DEFAULT_MAX_DECOMPOSITIONS_PER_LEG, DEFAULT_NODE_BUDGET_PER_LEG,
                    ScaleRelation::defaultChildGrammars);
        }

        Policy withInterior(final Interior newInterior) {
            return new Policy(parentGrammar, newInterior, edgeCap, maxDecompositionsPerLeg, nodeBudgetPerLeg,
                    childGrammars);
        }

        Policy withEdgeCap(final int newCap) {
            return new Policy(parentGrammar, interior, newCap, maxDecompositionsPerLeg, nodeBudgetPerLeg,
                    childGrammars);
        }

        Policy withChildGrammars(final ChildGrammars newChildGrammars) {
            return new Policy(parentGrammar, interior, edgeCap, maxDecompositionsPerLeg, nodeBudgetPerLeg,
                    newChildGrammars);
        }

        Policy withDecompositionBounds(final int maxDecompositions, final int nodeBudget) {
            return new Policy(parentGrammar, interior, edgeCap, maxDecompositions, nodeBudget, childGrammars);
        }
    }

    static List<TopologyGrammar> defaultChildGrammars(final TopologyGrammar parent, final int leg) {
        if (parent != TopologyGrammar.MOTIVE_5) {
            return List.of();
        }
        return switch (leg) {
        case 0, 2, 4 -> List.of(TopologyGrammar.MOTIVE_5);
        case 1, 3 -> List.of(TopologyGrammar.CORRECTIVE_3);
        default -> List.of();
        };
    }

    /**
     * 当前光标所在位置，父候选级别与子级别之间的关系。
     *
     * @param key                父级环节、子级比例以及所使用的子级证据的身份保持一致；与状态无关。
     * @param version            {@code key@digest} 的状态、谓词、父版本和可用性
     * @param parentScale        父级比例名称
     * @param childScale         子图名称
     * @param parentCandidateKey 父候选标识
     * @param parentVersion      父候选版本
     * @param parentGrammar      父语法
     * @param parentDirection    父方向
     * @param parentLeg          零基父线段
     * @param parentStart        精确父级线段起始锚点
     * @param parentEnd          精确的父线段终点锚点
     * @param state              关系状态
     * @param childGrammar       测试子语法，或 {@code null}
     * @param childCandidateKey  当存在完整的子分解时，使用子候选身份；否则使用 {@code null}。
     * @param childVersion       候选子版本，或 {@code null}
     * @param childPivots        子枢轴点的边缘依赖（包含时精确指定）；最多为
     *                           {@link ScaleRelation#MAX_STORED_CHILD_PIVOTS}
     * @param childPivotCount    边缘所依赖的子枢轴点数量
     * @param predicates         按声明顺序测试的谓词
     * @param availableAt        所有参与方的主证和子证的最大确认指数
     */
    record Edge(String key, String version, String parentScale, String childScale, String parentCandidateKey,
            String parentVersion, TopologyGrammar parentGrammar, WaveDirection parentDirection, int parentLeg,
            ConfirmedPivot parentStart, ConfirmedPivot parentEnd, State state, TopologyGrammar childGrammar,
            String childCandidateKey, String childVersion, List<ConfirmedPivot> childPivots, int childPivotCount,
            List<Predicate> predicates, int availableAt) {
        Edge {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(parentScale, "parentScale");
            Objects.requireNonNull(childScale, "childScale");
            Objects.requireNonNull(parentCandidateKey, "parentCandidateKey");
            Objects.requireNonNull(parentVersion, "parentVersion");
            Objects.requireNonNull(parentGrammar, "parentGrammar");
            Objects.requireNonNull(parentDirection, "parentDirection");
            Objects.requireNonNull(parentStart, "parentStart");
            Objects.requireNonNull(parentEnd, "parentEnd");
            Objects.requireNonNull(state, "state");
            childPivots = List.copyOf(childPivots);
            predicates = List.copyOf(predicates);
        }
    }

    /**
     * 对某一观测结果的精确记录。
     *
     * @param parentCandidates           已考虑的父级候选者。
     * @param legsChecked                已检查的父级条款
     * @param edgesGenerated             在帽盖之前产生的边缘
     * @param edgesRetained              保持的边缘
     * @param edgesOmitted               边缘因上限而下降
     * @param edgeCap                    配置上限
     * @param decompositionLegsTruncated 那些在分解搜索过程中触及每支腿限制或节点预算的支腿
     */
    record Coverage(int parentCandidates, int legsChecked, int edgesGenerated, int edgesRetained, int edgesOmitted,
            int edgeCap, int decompositionLegsTruncated) {
        Coverage {
            if (edgesRetained + edgesOmitted != edgesGenerated) {
                throw new IllegalArgumentException("retained + omitted must equal generated");
            }
        }

        boolean truncated() {
            return edgesOmitted > 0;
        }

        /** @return 是否有任何约束阻止了搜索检查所有内容 */
        boolean incomplete() {
            return edgesOmitted > 0 || decompositionLegsTruncated > 0;
        }
    }

    /** 活跃关系集中有一个不可更改的变化。 */
    record Event(int asOfIndex, Lifecycle lifecycle, Reason reason, Edge edge) {
        Event {
            Objects.requireNonNull(lifecycle, "lifecycle");
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(edge, "edge");
        }
    }

    /**
     * 在任何研究运行之前，验证已声明的比例链。
     *
     * @param scales 有序的刻度，父级优先
     * @return 相同的列表
     * @throws IllegalArgumentException 对于少于两个或多于三个的等级，或者名称为空/重复的，则不予考虑。
     */
    static List<Scale> validateScales(final List<Scale> scales) {
        Objects.requireNonNull(scales, "scales");
        if (scales.size() < 2 || scales.size() > MAX_SCALES) {
            throw new IllegalArgumentException(
                    "hierarchy needs 2 to " + MAX_SCALES + " scales but got " + scales.size());
        }
        final Set<String> names = new HashSet<>();
        for (int i = 0; i < scales.size(); i++) {
            final Scale scale = scales.get(i);
            if (scale.rank() != i) {
                throw new IllegalArgumentException("scale " + scale.name() + " rank " + scale.rank()
                        + " does not match its declared position " + i);
            }
            if (!names.add(scale.name())) {
                throw new IllegalArgumentException("duplicate scale: " + scale.name());
            }
        }
        return List.copyOf(scales);
    }

    /**
     * 验证与声明的比例链之间的明确关联。
     *
     * <p>
     * 检查以固定的顺序进行，因此相同的输入总是以相同的方式失败：自我链接、未知的比例、循环、反向链接，然后是非相邻的链接。
     *
     * @param scales 已验证的规模链
     * @param links  链接检查
     * @throws IllegalArgumentException 描述首次违规
     */
    static void validateLinks(final List<Scale> scales, final List<Link> links) {
        final Map<String, Scale> byName = new HashMap<>();
        scales.forEach(scale -> byName.put(scale.name(), scale));
        for (final Link link : links) {
            if (link.parent().equals(link.child())) {
                throw new IllegalArgumentException("self link rejected: " + link.parent());
            }
            if (!byName.containsKey(link.parent()) || !byName.containsKey(link.child())) {
                throw new IllegalArgumentException(
                        "link references an undeclared scale: " + link.parent() + " -> " + link.child());
            }
        }
        final Map<String, List<String>> children = new HashMap<>();
        for (final Link link : links) {
            children.computeIfAbsent(link.parent(), key -> new ArrayList<>()).add(link.child());
        }
        final Set<String> done = new HashSet<>();
        for (final Scale scale : scales) {
            detectCycle(scale.name(), children, new HashSet<>(), done);
        }
        for (final Link link : links) {
            final int parentRank = byName.get(link.parent()).rank();
            final int childRank = byName.get(link.child()).rank();
            if (childRank < parentRank) {
                throw new IllegalArgumentException("reversed link rejected: " + link.parent() + " -> " + link.child()
                        + " runs from a finer to a coarser declared scale");
            }
            if (childRank != parentRank + 1) {
                throw new IllegalArgumentException("non-adjacent link rejected: " + link.parent() + " -> "
                        + link.child() + " (only adjacent declared scales are related)");
            }
        }
    }

    private static void detectCycle(final String node, final Map<String, List<String>> children, final Set<String> path,
            final Set<String> done) {
        if (done.contains(node)) {
            return;
        }
        if (!path.add(node)) {
            throw new IllegalArgumentException("cyclic link rejected at scale " + node);
        }
        for (final String child : children.getOrDefault(node, List.of())) {
            detectCycle(child, children, path, done);
        }
        path.remove(node);
        done.add(node);
    }

    /** @return 由声明链所暗示的相邻链接 */
    static List<Link> adjacentLinks(final List<Scale> scales) {
        final List<Link> links = new ArrayList<>();
        for (int i = 0; i + 1 < scales.size(); i++) {
            links.add(new Link(scales.get(i).name(), scales.get(i + 1).name()));
        }
        return links;
    }

    /** 文本 SHA-256 哈希的前 128 位，以小写十六进制形式表示 */
    static String digest(final String text) {
        try {
            final byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 16);
        } catch (final NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
