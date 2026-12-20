/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.analysis.elliott.swing.SwingPivotType;
import org.ta4j.core.num.Num;

/**
 * 在连续确认的拐点处，具有约束性的确定性波语法匹配器。
 *
 * <p>
 * 该分析器会枚举连续的枢轴窗口，不会跳过枢轴点，并针对语法/方向对进行拓扑验证，最后报告一个明确的 {@link TopologyStatus}
 * 值。在实质上相等的候选者之间，结果仍然不确定；没有任何因素能够强制进行计数。
 *
 * <p>
 * 结构无效政策：当后续确认的转折点突破其起始极端时，最新的完整候选对象将被无效化。
 * 起源方遵循语法规则中的第一部分，在声明过的方向下运作——不仅仅是单纯的方向——因此，如果任何后续的支撑位价格低于该起源低点，那么基于低位的看涨推动浪就会失效。同样地，如果任何后续的支撑位价格高于该起源高点，那么基于高位的看涨修正块也会失效。而看跌的候选因素则同时适用于这两种情况。
 * 在突破方向上的交叉，以枢轴标记的方向为准。
 *
 * <p>
 * 限制：仅考虑最后出现的 {@code maxHistoryPivots} 确认的枢轴点，最多保留
 * {@value #MAX_RETAINED_CANDIDATES} 个并列的候选者（按起始顺序升序排列，选取最近的几个）。因此，滚动评估不会无限进行下去。
 *
 * <p>
 * 所有起点和终点之间的比较都保留在系列自身的 {@link Num} 域中，因此 {@code DecimalNum} 的精度在每次决策中都能得到保留。
 */
final class TopologyAnalyzer {

    private static final int DEFAULT_MAX_HISTORY_PIVOTS = 200;

    private static final int MAX_RETAINED_CANDIDATES = 64;

    private final int maxHistoryPivots;

    TopologyAnalyzer() {
        this(DEFAULT_MAX_HISTORY_PIVOTS);
    }

    TopologyAnalyzer(final int maxHistoryPivots) {
        if (maxHistoryPivots < 2) {
            throw new IllegalArgumentException("maxHistoryPivots must allow at least two pivots");
        }
        this.maxHistoryPivots = maxHistoryPivots;
    }

    /**
     * 根据因果枢轴视图，在索引状态下评估一个语法。
     *
     * @param grammar   需要评估的语法
     * @param history   已确认的汇价历史
     * @param asOfIndex 观察 K 线索引
     * @return 明确的拓扑结果
     */
    TopologyAnalysis analyze(final TopologyGrammar grammar, final PivotHistory history, final int asOfIndex) {
        Objects.requireNonNull(grammar, "grammar");
        Objects.requireNonNull(history, "history");
        return analyze(grammar, history.asOf(asOfIndex), asOfIndex);
    }

    /**
     * 针对一个明确的、有序的、已确认的枢轴点列表来评估一种语法。
     *
     * @param grammar   需要评估的语法
     * @param confirmed 已确认的顺序枢轴点
     * @return 明确的拓扑结果
     */
    TopologyAnalysis analyze(final TopologyGrammar grammar, final List<ConfirmedPivot> confirmed) {
        return analyze(grammar, confirmed, null);
    }

    TopologyAnalysis analyze(final TopologyGrammar grammar, final List<ConfirmedPivot> confirmed,
            final Integer observationIndex) {
        Objects.requireNonNull(grammar, "grammar");
        Objects.requireNonNull(confirmed, "confirmed");
        final int windowStart = Math.max(0, confirmed.size() - maxHistoryPivots);
        final List<ConfirmedPivot> window = List.copyOf(confirmed.subList(windowStart, confirmed.size()));
        if (window.size() < 2) {
            return TopologyAnalysis.insufficientHistory("need at least two confirmed pivots, got " + window.size());
        }

        final List<TopologyCandidate> live = new ArrayList<>();
        final List<TopologyCandidate> breached = new ArrayList<>();
        for (final WaveDirection direction : WaveDirection.values()) {
            for (int start = 0; start + grammar.requiredPivots() <= window.size(); start++) {
                final TopologyCandidate candidate = buildCandidate(grammar, direction, window, start);
                if (candidate == null || !matchesShape(grammar, direction, candidate.pivots())) {
                    continue;
                }
                if (isBreachedByAnyLaterPivot(candidate, window)) {
                    breached.add(candidate);
                } else {
                    live.add(candidate);
                }
            }
        }
        // 按时间顺序进行排列，可以使所有后续的选择和截断操作具有确定性，并维持“最新”这一语义。
        live.sort(TopologyAnalyzer::chronological);
        breached.sort(TopologyAnalyzer::chronological);
        // 显式的枢轴列表没有观察光标，因此会保留其历史上的最新枢轴行为。因果观察则仅在枢轴首次被确认出现无效时才会发出无效信号。
        TopologyCandidate breachedByObservation = null;
        for (final TopologyCandidate candidate : breached) {
            final boolean breachedNow;
            if (observationIndex == null) {
                final ConfirmedPivot newestPivot = window.get(window.size() - 1);
                breachedNow = candidate.endBarIndex() < newestPivot.pivotIndex()
                        && isOriginBreach(candidate, newestPivot);
            } else {
                breachedNow = window.stream()
                        .filter(pivot -> pivot.confirmationIndex() == observationIndex)
                        .anyMatch(pivot -> pivot.pivotIndex() > candidate.endBarIndex()
                                && isOriginBreach(candidate, pivot));
            }
            if (breachedNow && (breachedByObservation == null
                    || candidate.endBarIndex() > breachedByObservation.endBarIndex())) {
                breachedByObservation = candidate;
            }
        }
        if (breachedByObservation != null && !hasNewerLiveCandidate(live, breachedByObservation)) {
            final String breachSubject = observationIndex == null ? "newest confirmed pivot"
                    : "newly confirmed pivot at bar " + observationIndex;
            return TopologyAnalysis.invalidated(breachSubject + " breached the origin of the most recent "
                    + breachedByObservation.direction() + " " + grammar + " candidate spanning bars "
                    + breachedByObservation.startBarIndex() + "-" + breachedByObservation.endBarIndex());
        }
        if (live.size() == 1) {
            // 一个单独的历史完成部分不应掩盖后来出现的、正在形成下一个结构的独立后缀：正在形成的前缀描述了现在，而旧有的完成部分则是历史。
            return loneCompletion(grammar, window, live, live.get(0), "single " + grammar + " candidate spans bars "
                    + live.get(0).startBarIndex() + "-" + live.get(0).endBarIndex());
        }
        if (live.size() > 1) {
            // 只有那些窗口与最新活跃候选者重叠的候选者才能竞争当前的解释权。已完成的较旧候选者仍作为历史证据，而非当前的歧义来源。
            final TopologyCandidate newestLive = live.get(live.size() - 1);
            final List<TopologyCandidate> current = live.stream()
                    .filter(candidate -> candidate.endBarIndex() > newestLive.startBarIndex())
                    .toList();
            if (current.size() == 1) {
                return loneCompletion(grammar, window, current, current.get(0),
                        "newest " + grammar + " candidate spans bars " + current.get(0).startBarIndex() + "-"
                                + current.get(0).endBarIndex());
            }
            if (current.size() > 1) {
                final TopologyAnalysis forming = disjointFormingSuffix(grammar, window, current);
                if (forming != null) {
                    return forming;
                }
                final List<TopologyCandidate> bounded = boundedMostRecent(current);
                return new TopologyAnalysis(TopologyStatus.AMBIGUOUS, null, bounded,
                        bounded.size() + " of " + current.size() + " tied " + grammar + " candidates remain", -1, -1);
            }
        }
        // 没有存活的完整候选者；最新的部分模式可能仍在最新的枢轴点中形成。
        final TopologyAnalysis forming = detectForming(grammar, window);
        if (forming != null) {
            return forming;
        }
        if (window.size() < grammar.requiredPivots()) {
            return TopologyAnalysis
                    .noMatch("no " + grammar + " prefix or complete candidate in " + window.size() + " pivots");
        }
        return TopologyAnalysis.noMatch("no " + grammar + " candidate in " + window.size() + " confirmed pivots");
    }

    private boolean isBreachedByAnyLaterPivot(final TopologyCandidate candidate, final List<ConfirmedPivot> window) {
        for (final ConfirmedPivot pivot : window) {
            if (pivot.pivotIndex() > candidate.endBarIndex() && isOriginBreach(candidate, pivot)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 解决一个存活下来的完成体与后来出现的分离后缀之间的冲突：保留的历史完成体不应掩盖正在形成的下一个结构，该结构的前缀在完成体结束之后才开始——正在形成的前缀描述了当前状态，而旧有的完成体则是历史。
     */
    private TopologyAnalysis loneCompletion(final TopologyGrammar grammar, final List<ConfirmedPivot> window,
            final List<TopologyCandidate> candidates, final TopologyCandidate completion, final String explanation) {
        final TopologyAnalysis forming = disjointFormingSuffix(grammar, window, candidates);
        if (forming != null) {
            return forming;
        }
        return new TopologyAnalysis(TopologyStatus.COMPLETE, completion.direction(), candidates, explanation, -1, -1);
    }

    private TopologyAnalysis disjointFormingSuffix(final TopologyGrammar grammar, final List<ConfirmedPivot> window,
            final List<TopologyCandidate> candidates) {
        final int latestCompletionEnd = candidates.get(candidates.size() - 1).endBarIndex();
        return detectForming(grammar, window, latestCompletionEnd);
    }

    private boolean isOriginBreach(final TopologyCandidate candidate, final ConfirmedPivot pivot) {
        final Num originPrice = candidate.legStartPrice(0);
        // 起源侧遵循语法中的第一条规则，而不是仅依据声明方向：看涨的推动浪在较低价位开始，并在价格跌至该价位以下时结束；而看涨的修正则在高价位开始，并仅在价格回升至该起源高点时才结束。在突破方向上出现的交叉情况，其计数方式取决于具体情况。
        // 枢轴标记的标注方式：在起源点的破裂侧印有“高”，这证明价格已经超过了结构的根部。
        final boolean firstLegPositive = expectedLegPositive(candidate.grammar(), 0);
        final boolean breachBelow = (candidate.direction() == WaveDirection.BULLISH) == firstLegPositive;
        return breachBelow ? pivot.price().isLessThan(originPrice) : pivot.price().isGreaterThan(originPrice);
    }

    private static int chronological(final TopologyCandidate first, final TopologyCandidate second) {
        int order = Integer.compare(first.endBarIndex(), second.endBarIndex());
        order = order != 0 ? order : Integer.compare(first.startBarIndex(), second.startBarIndex());
        return order != 0 ? order : first.direction().compareTo(second.direction());
    }

    private boolean hasNewerLiveCandidate(final List<TopologyCandidate> live,
            final TopologyCandidate invalidatedCandidate) {
        return live.stream().anyMatch(candidate -> chronological(candidate, invalidatedCandidate) > 0);
    }

    private TopologyAnalysis detectForming(final TopologyGrammar grammar, final List<ConfirmedPivot> window) {
        return detectForming(grammar, window, Integer.MIN_VALUE);
    }

    /**
     * 从最长到最短顺序扫描尾随后缀，忽略与最新保留的完成部分重叠的前缀。
     *
     * @param grammar             要匹配的语法
     * @param window              已确认的顺序枢轴点
     * @param latestCompletionEnd 最新完成的最后一根 K 线，或者在没有边界限制时的
     *                            {@link Integer#MIN_VALUE}
     * @return 最强的未解锁形成后缀，或 {@code null}
     */
    TopologyAnalysis detectForming(final TopologyGrammar grammar, final List<ConfirmedPivot> window,
            final int latestCompletionEnd) {
        final int maxSuffixPivots = Math.min(window.size(), grammar.requiredPivots() - 1);
        // 单个分支适用于每个内核语法的某些方向，因此从两个枢轴后缀生成时，几乎可以将所有真正的非匹配情况转化为匹配情况，并将空非匹配率降至零。在生成之前，需要固定两个前导分支——三个枢轴。
        // 声称存在部分模式；以三个枢轴为基础的语法没有有意义的部分状态，仅产生表面上的完整或不匹配的结果。
        final int minSuffixPivots = Math.min(3, grammar.requiredPivots());
        if (minSuffixPivots > maxSuffixPivots) {
            return null;
        }
        // 在方向之前确定后缀长度：更长的尾随前缀比任何较短的前缀都具有更强的说服力，因此，形成的方向绝不能依赖于枚举的迭代顺序。
        // 在给定长度下，相反的朝向会相互抵消——一个具有争议的形状并不代表任何特定的方向——因此扫描会继续到下一个较短的后缀。
        for (int suffix = maxSuffixPivots; suffix >= minSuffixPivots; suffix--) {
            final List<ConfirmedPivot> suffixPivots = window.subList(window.size() - suffix, window.size());
            if (suffixPivots.get(0).pivotIndex() <= latestCompletionEnd) {
                continue;
            }
            final List<WaveDirection> matching = new ArrayList<>();
            for (final WaveDirection direction : WaveDirection.values()) {
                if (matchesPartialShape(grammar, direction, suffixPivots)) {
                    matching.add(direction);
                }
            }
            if (matching.size() == 1) {
                final WaveDirection direction = matching.get(0);
                return TopologyAnalysis.forming(direction, suffixPivots.get(0).pivotIndex(),
                        suffixPivots.get(suffixPivots.size() - 1).pivotIndex(),
                        "partial " + grammar + " prefix present in " + direction + " orientation over the " + suffix
                                + " newest pivots");
            }
        }
        return null;
    }

    private List<TopologyCandidate> boundedMostRecent(final List<TopologyCandidate> complete) {
        if (complete.size() <= MAX_RETAINED_CANDIDATES) {
            return complete;
        }
        return List.copyOf(complete.subList(complete.size() - MAX_RETAINED_CANDIDATES, complete.size()));
    }

    private TopologyCandidate buildCandidate(final TopologyGrammar grammar, final WaveDirection direction,
            final List<ConfirmedPivot> window, final int start) {
        final List<ConfirmedPivot> pivots = window.subList(start, start + grammar.requiredPivots());
        if (!startsInExpectedDirection(grammar, direction, pivots)) {
            return null;
        }
        try {
            return new TopologyCandidate(grammar, direction, pivots);
        } catch (final IllegalArgumentException nonAlternatingWindow) {
            return null;
        }
    }

    /**
     * 在一种语法和方向上，构建的候选有序枢轴列表能够形成完整的结构，无需进行搜索或调整。
     *
     * @param grammar   满足的语法规则
     * @param direction 声明中的趋势方向
     * @param pivots    精确为 {@link TopologyGrammar#requiredPivots()} 的枢轴点
     * @return 当列表不交替时，候选项，或 {@code null}，从语法的原点枢轴类型开始，或遵循其腿部标志
     */
    TopologyCandidate shapedCandidate(final TopologyGrammar grammar, final WaveDirection direction,
            final List<ConfirmedPivot> pivots) {
        if (pivots.size() != grammar.requiredPivots()) {
            return null;
        }
        final TopologyCandidate candidate = buildCandidate(grammar, direction, pivots, 0);
        return candidate != null && matchesShape(grammar, direction, candidate.pivots()) ? candidate : null;
    }

    static boolean startsInExpectedDirection(final TopologyGrammar grammar, final WaveDirection direction,
            final List<ConfirmedPivot> pivots) {
        final boolean firstLegPositive = expectedLegPositive(grammar, 0);
        final SwingPivotType expectedOrigin;
        if (direction == WaveDirection.BULLISH) {
            expectedOrigin = firstLegPositive ? SwingPivotType.LOW : SwingPivotType.HIGH;
        } else {
            expectedOrigin = firstLegPositive ? SwingPivotType.HIGH : SwingPivotType.LOW;
        }
        return pivots.get(0).type() == expectedOrigin;
    }

    static boolean matchesShape(final TopologyGrammar grammar, final WaveDirection direction,
            final List<ConfirmedPivot> pivots) {
        for (int leg = 0; leg < pivots.size() - 1; leg++) {
            final Num start = pivots.get(leg).price();
            final Num end = pivots.get(leg + 1).price();
            final int signed = direction == WaveDirection.BULLISH ? end.compareTo(start) : start.compareTo(end);
            if (expectedLegPositive(grammar, leg) ? signed <= 0 : signed >= 0) {
                return false;
            }
        }
        return true;
    }

    boolean matchesPartialShape(final TopologyGrammar grammar, final WaveDirection direction,
            final List<ConfirmedPivot> segment) {
        final int legs = segment.size() - 1;
        if (legs < 1 || legs >= grammar.legCount() || !startsInExpectedDirection(grammar, direction, segment)) {
            return false;
        }
        for (int leg = 0; leg < legs; leg++) {
            if (segment.get(leg).type() == segment.get(leg + 1).type()) {
                return false;
            }
        }
        return matchesShape(grammar, direction, segment);
    }

    private static boolean expectedLegPositive(final TopologyGrammar grammar, final int leg) {
        return switch (grammar) {
        case MOTIVE_5 -> leg % 2 == 0;
        // 一个修正块与已明确的趋势相反：其中间线在趋势方向空间中是唯一正值的部分。
        case CORRECTIVE_3 -> leg == 1;
        case CYCLE_5_3 -> leg % 2 == 0;
        };
    }
}
