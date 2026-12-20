/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics.event;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.RandomAccess;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * {@link EventSynchronizationIndicator} 背后使用的是包级匹配的评分引擎；不属于公共 API 的一部分。
 *
 * <p>
 * 在包含性的 {@code [startIndex, endIndex]} 评估范围内，预测和参考事件一次性提取出来，并与
 * {@link EventSynchronizationIndicator} 上记录的字典式目标一一匹配。
 * 有效范围是指请求范围与系列历史数据之间的交集，以及两个信号的不稳定边界。如果某个交集为空，则有效范围将重复请求的范围；如果所有交集都没有事件或度量值未定义，则将
 * {@code windowAvailable} 设置为 {@code false}。
 * 空值永远不会被编码为反转的（{@code start == end + 1}）索引对，因为这种编码会导致索引溢出，特别是当索引值为
 * {@link Integer#MAX_VALUE} 时。
 *
 * <p>
 * 匹配成本取决于事件的数量，而不是 K 线的数量： 基线匹配器在 {@code O(|P| * |R|)} 时间和内存内运行，用于 {@code |P|}
 * 预测事件和 {@code |R|} 参考事件。
 */
final class EventSynchronizationSupport {

    /**
     * 限制序列对齐矩阵的单元格数以控制基准匹配器的内存占用。800 万个单元格各占 16 字节，数组共约 128 MB（每条流约 2,800
     * 个事件）。因此文档所述的 {@link IllegalArgumentException} 总会在可能引发
     * {@link OutOfMemoryError} 的分配之前触发。
     */
    static final long MAX_MATCHING_CELLS = 8_000_000L;

    /** 在“无匹配对 yet”的最差偏移追踪中使用的 Sentinel。 */
    private static final int NO_WORST_OFFSET = -1;

    private static final int[] EMPTY_EVENTS = new int[0];

    private EventSynchronizationSupport() {
    }

    /**
     * 在包含性的 K 线索引范围内同步两个事件信号。
     *
     * @param predicted   预测的事件信号
     * @param reference   参考事件信号
     * @param startIndex  请求的包含起始索引
     * @param endIndex    请求的包含性结束索引
     * @param maxLeadBars 预测可能导致的最大 K 线数量
     * @param maxLagBars  最大 K 线预测可能滞后于参考值
     * @return 不可修改的评估结果
     * @throws NullPointerException     如果任何参数为空
     * @throws IllegalArgumentException 如果信号使用不同的序列，则所需范围会被反转，容忍度为负，或者事件计数超过基线匹配器的容量
     */
    static EventSynchronizationResult synchronize(EventSignal predicted, EventSignal reference, int startIndex,
            int endIndex, int maxLeadBars, int maxLagBars) {
        Objects.requireNonNull(predicted, "predicted");
        Objects.requireNonNull(reference, "reference");
        if (startIndex > endIndex) {
            throw new IllegalArgumentException(
                    "startIndex (" + startIndex + ") must not exceed endIndex (" + endIndex + ")");
        }
        validateTolerances(maxLeadBars, maxLagBars);

        BarSeries series = predicted.getBarSeries();
        BarSeries otherSeries = reference.getBarSeries();
        requireSameSeries(series, otherSeries);

        int availableStart = series.getBeginIndex();
        int availableEnd = series.getEndIndex();
        if (availableEnd < 0) {
            // Empty series: ta4j reports begin == end == -1 when no bar exists;
            // 没有 K 线可以读取，窗口已解决，无法使用。
            return new EventSynchronizationResult(startIndex, endIndex, startIndex, endIndex, 0, 0, 0, 0, 0, NaN.NaN,
                    NaN.NaN, NaN.NaN, List.of(), List.of(), List.of(), 0, NaN.NaN, NaN.NaN, NaN.NaN, NaN.NaN, NaN.NaN,
                    false);
        }
        // 源不稳定性的计算基于保留的头部，而非绝对零点：在滚动序列中，第一个可信的 K 线位于 beginIndex + unstableBars 根 K
        // 线之后，并且长期的算术值保护着末端在 int 限制之前的加法运算。
        long anchoredStart = (long) availableStart
                + Math.max(predicted.getCountOfUnstableBars(), reference.getCountOfUnstableBars());
        // 候选起始位置应保持在远端添加的结束位置之外：将其尽早纳入整数域，可以将超出范围的边界（例如极端升温情况）重新转换为可识别的索引。
        long candidateStart = Math.max(Math.max(startIndex, availableStart), anchoredStart);
        int effectiveEnd = Math.min(endIndex, availableEnd);
        if (candidateStart > effectiveEnd) {
            // 规范空范围：未读取任何信号条。将空范围编码为“结束+1”，会导致整数 MAX_VALUE
            // 的结束部分被填满，并将其转换为完整域扫描，因此无法使用的窗口会直接显示出来。
            return new EventSynchronizationResult(startIndex, endIndex, startIndex, endIndex, 0, 0, 0, 0, 0, NaN.NaN,
                    NaN.NaN, NaN.NaN, List.of(), List.of(), List.of(), 0, NaN.NaN, NaN.NaN, NaN.NaN, NaN.NaN, NaN.NaN,
                    false);
        }
        int effectiveStart = (int) candidateStart;

        int[] predictedEvents = extractEvents(predicted, effectiveStart, effectiveEnd);
        int[] referenceEvents = extractEvents(reference, effectiveStart, effectiveEnd);
        return synchronize(predictedEvents, referenceEvents, startIndex, endIndex, effectiveStart, effectiveEnd,
                maxLeadBars, maxLagBars, series.numFactory());
    }

    /**
     * 将预提取的事件数组在包含性的 K 线索引范围内进行排序。
     *
     * @param predictedEvents 上升的预测事件索引
     * @param referenceEvents 上升参考事件索引
     * @param requestedStart  请求的包含起始索引
     * @param requestedEnd    请求的包含性结束索引
     * @param effectiveStart  已解析的包含性起始索引实际被评估
     * @param effectiveEnd    实际评估的已解析的包含结束索引
     * @param maxLeadBars     预测可能导致的最大 K 线数量
     * @param maxLagBars      最大 K 线预测可能滞后于参考值
     * @param numFactory      用于度量输出的数值工厂
     * @return 不可修改的评估结果
     * @throws NullPointerException     如果参数为空
     * @throws IllegalArgumentException 如果容差为负，或者事件数量超过基线匹配器的处理能力
     */
    static EventSynchronizationResult synchronize(int[] predictedEvents, int[] referenceEvents, int requestedStart,
            int requestedEnd, int effectiveStart, int effectiveEnd, int maxLeadBars, int maxLagBars,
            NumFactory numFactory) {
        Objects.requireNonNull(predictedEvents, "predictedEvents");
        Objects.requireNonNull(referenceEvents, "referenceEvents");
        Objects.requireNonNull(numFactory, "numFactory");
        validateTolerances(maxLeadBars, maxLagBars);
        // 在防御性复制之前拒绝过大的窗口：一个受限的堆在克隆数百万事件时，必须以 IllegalArgumentException 的形式失败，而不是
        // OutOfMemoryError。
        validateMatcherCapacity(predictedEvents.length, referenceEvents.length);
        // 调用者拥有这些数组：在前面进行复制， sehingga
        // 每个下游视图（包括那些没有匹配索引的零拷贝视图）都能使用只有当前调用才能修改的缓冲区，从而保持不可变的结果契约。
        predictedEvents = predictedEvents.clone();
        referenceEvents = referenceEvents.clone();

        List<EventSynchronizationIndicator.Result.Match> matches = matchEvents(predictedEvents, referenceEvents,
                maxLeadBars, maxLagBars);

        int predictedCount = predictedEvents.length;
        int referenceCount = referenceEvents.length;
        int matchedCount = matches.size();
        int falsePositives = predictedCount - matchedCount;
        int falseNegatives = referenceCount - matchedCount;

        Num precision;
        Num recall;
        Num f1;
        if (predictedCount == 0 && referenceCount == 0) {
            // 两个流都为空：得分无法确定，对于这样一个配置了永远不会触发信号的优化器来说，这永远不是完美的得分。
            precision = NaN.NaN;
            recall = NaN.NaN;
            f1 = NaN.NaN;
        } else if (predictedCount == 0) {
            precision = NaN.NaN;
            recall = numFactory.zero();
            f1 = numFactory.zero();
        } else if (referenceCount == 0) {
            precision = numFactory.zero();
            recall = NaN.NaN;
            f1 = numFactory.zero();
        } else {
            precision = numFactory.numOf(matchedCount).dividedBy(numFactory.numOf(predictedCount));
            recall = numFactory.numOf(matchedCount).dividedBy(numFactory.numOf(referenceCount));
            if (precision.isZero() && recall.isZero()) {
                f1 = numFactory.zero();
            } else {
                f1 = numFactory.two().multipliedBy(precision).multipliedBy(recall).dividedBy(precision.plus(recall));
            }
        }

        int exactMatchCount = 0;
        long offsetSum = 0L;
        long absoluteOffsetSum = 0L;
        int minOffset = Integer.MAX_VALUE;
        int maxOffset = Integer.MIN_VALUE;
        long[] offsets = new long[matchedCount];
        for (int i = 0; i < matchedCount; i++) {
            EventSynchronizationIndicator.Result.Match match = matches.get(i);
            int offset = match.offsetBars();
            offsets[i] = offset;
            if (offset == 0) {
                exactMatchCount++;
            }
            offsetSum += offset;
            absoluteOffsetSum += offset < 0 ? -(long) offset : offset;
            if (offset < minOffset) {
                minOffset = offset;
            }
            if (offset > maxOffset) {
                maxOffset = offset;
            }
        }

        Num meanSignedOffset;
        Num meanAbsoluteOffset;
        Num medianSignedOffset;
        Num minSignedOffset;
        Num maxSignedOffset;
        if (matchedCount == 0) {
            meanSignedOffset = NaN.NaN;
            meanAbsoluteOffset = NaN.NaN;
            medianSignedOffset = NaN.NaN;
            minSignedOffset = NaN.NaN;
            maxSignedOffset = NaN.NaN;
        } else {
            Arrays.sort(offsets);
            meanSignedOffset = numFactory.numOf(offsetSum).dividedBy(numFactory.numOf(matchedCount));
            meanAbsoluteOffset = numFactory.numOf(absoluteOffsetSum).dividedBy(numFactory.numOf(matchedCount));
            int mid = matchedCount / 2;
            if ((matchedCount & 1) == 1) {
                medianSignedOffset = numFactory.numOf(offsets[mid]);
            } else {
                medianSignedOffset = numFactory.numOf(offsets[mid - 1])
                        .plus(numFactory.numOf(offsets[mid]))
                        .dividedBy(numFactory.two());
            }
            minSignedOffset = numFactory.numOf(minOffset);
            maxSignedOffset = numFactory.numOf(maxOffset);
        }

        return new EventSynchronizationResult(requestedStart, requestedEnd, effectiveStart, effectiveEnd,
                predictedCount, referenceCount, matchedCount, falsePositives, falseNegatives, precision, recall, f1,
                matches, unmatchedIndexes(predictedEvents, matches, true),
                unmatchedIndexes(referenceEvents, matches, false), exactMatchCount, meanSignedOffset,
                meanAbsoluteOffset, medianSignedOffset, minSignedOffset, maxSignedOffset,
                effectiveStart <= effectiveEnd);
    }

    private static void validateTolerances(int maxLeadBars, int maxLagBars) {
        if (maxLeadBars < 0) {
            throw new IllegalArgumentException("maxLeadBars must be >= 0");
        }
        if (maxLagBars < 0) {
            throw new IllegalArgumentException("maxLagBars must be >= 0");
        }
    }

    /**
     * 验证两个序列是否具有相同的底层 K 线序列。
     *
     * <p>
     * ta4j 指标提供了对基础序列的只读视图；身份检查会展开双方，因此相同但不同的自定义序列实现不会被误认为是同一个序列。
     *
     * @param series      第一个序列
     * @param otherSeries 第二个系列
     * @return {@code series}
     * @throws IllegalArgumentException 当系列存在差异时
     */
    static BarSeries requireSameSeries(BarSeries series, BarSeries otherSeries) {
        if (!IndicatorUtils.isSameSeries(series, otherSeries)) {
            throw new IllegalArgumentException("predicted and reference must be defined over the same BarSeries");
        }
        return series;
    }

    /**
     * 在包含性的索引范围内提取信号中的事件索引。
     *
     * @param signal     事件信号
     * @param startIndex 包含起始索引
     * @param endIndex   包含性结束索引
     * @return 上升的事件索引；当 {@code endIndex < startIndex} 时为空
     * @throws IllegalArgumentException 当信号出现的频率超过基线匹配器的处理能力时，也会生成 Renko 砖块。
     */
    static int[] extractEvents(EventSignal signal, int startIndex, int endIndex) {
        if (endIndex < startIndex) {
            return EMPTY_EVENTS;
        }
        // 长算术运算：一个滚动序列可以合法地达到整数 MAX_VALUE，并且包含范围的长度可以超过 int 类型的数据长度。
        int initialCapacity = (int) Math.min(16, (long) endIndex - startIndex + 1);
        int[] events = new int[initialCapacity];
        int size = 0;
        for (int i = startIndex;; i++) {
            if (signal.isEvent(i)) {

                // 在每次追加时执行保留单元格的预算限制，而不仅仅是调整大小时：在最终限制增长之后，数组仍然可以容纳一个额外的元素，否则就会超出限制。单侧对齐需要额外的 1
                // 个单元格，因此单个流必须保持在或低于该预算。
                // 减去一个事件后的上限。
                if ((long) size + 2 > MAX_MATCHING_CELLS) {
                    throw new MatcherCapacityException("event count exceeds the baseline matcher capacity of "
                            + (MAX_MATCHING_CELLS / 1_000_000L) + " million cells (~128 MB of alignment arrays)");
                }
                if (size == events.length) {
                    events = Arrays.copyOf(events, (int) Math.min((long) events.length * 2, MAX_MATCHING_CELLS));
                }
                events[size++] = i;
            }
            if (i == endIndex) {
                break;
            }
        }
        return size == events.length ? events : Arrays.copyOf(events, size);
    }

    static final class MatcherCapacityException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        MatcherCapacityException(String message) {
            super(message);
        }
    }

    static final class MatcherInvariantException extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        MatcherInvariantException(String message) {
            super(message);
        }
    }

    /**
     * 执行基线匹配器在 {@code predictedCount} 到 {@code referenceCount} 事件窗口内的保留单元格预算。
     *
     * @param predictedCount 窗口中预测的事件数量
     * @param referenceCount 窗口中参考事件的数量
     * @throws IllegalArgumentException 如果对齐矩阵超过匹配器的容量
     */
    static void validateMatcherCapacity(int predictedCount, int referenceCount) {
        long cells = (long) (predictedCount + 1) * (referenceCount + 1);
        if (cells > MAX_MATCHING_CELLS) {
            throw new MatcherCapacityException("event counts " + predictedCount + " x " + referenceCount
                    + " exceed the baseline matcher " + "capacity of " + (MAX_MATCHING_CELLS / 1_000_000L)
                    + " million cells (~128 MB of alignment " + "arrays)");
        }
    }

    private static List<EventSynchronizationIndicator.Result.Match> matchEvents(int[] predicted, int[] reference,
            int maxLeadBars, int maxLagBars) {
        int n = predicted.length;
        int m = reference.length;
        // 在采取任何快速路径之前，必须先验证已记录的单元格预算。即使是一个单边窗口也需要（计数加 1）*1
        // 个单元格，因此过大的数据流必须在此处失败，而不是通过空侧的快捷方式流动。
        validateMatcherCapacity(n, m);
        long cells = (long) (n + 1) * (m + 1);
        if (n == 0 || m == 0) {
            return List.of();
        }
        int stride = m + 1;
        int[] bestPairs = new int[(int) cells];
        long[] bestTotalAbs = new long[(int) cells];
        int[] bestWorstAbs = new int[(int) cells];
        for (int i = n; i >= 0; i--) {
            bestWorstAbs[i * stride + m] = NO_WORST_OFFSET;
        }
        for (int j = m; j >= 0; j--) {
            bestWorstAbs[n * stride + j] = NO_WORST_OFFSET;
        }

        for (int i = n - 1; i >= 0; i--) {
            long predictedIndex = predicted[i];
            int row = i * stride;
            for (int j = m - 1; j >= 0; j--) {
                int cell = row + j;
                int bestPairsHere = bestPairs[cell + stride];
                long bestTotalHere = bestTotalAbs[cell + stride];
                int bestWorstHere = bestWorstAbs[cell + stride];
                if (isBetter(bestPairs[cell + 1], bestTotalAbs[cell + 1], bestWorstAbs[cell + 1], bestPairsHere,
                        bestTotalHere, bestWorstHere)) {
                    bestPairsHere = bestPairs[cell + 1];
                    bestTotalHere = bestTotalAbs[cell + 1];
                    bestWorstHere = bestWorstAbs[cell + 1];
                }
                long offset = (long) reference[j] - predictedIndex;
                if (offset >= -maxLagBars && offset <= maxLeadBars) {
                    int matchedCell = cell + stride + 1;
                    long absoluteOffset = offset < 0 ? -offset : offset;
                    int candidatePairs = bestPairs[matchedCell] + 1;
                    long candidateTotal = bestTotalAbs[matchedCell] + absoluteOffset;
                    int candidateWorst = Math.max(bestWorstAbs[matchedCell], (int) absoluteOffset);
                    if (isBetter(candidatePairs, candidateTotal, candidateWorst, bestPairsHere, bestTotalHere,
                            bestWorstHere)) {
                        bestPairsHere = candidatePairs;
                        bestTotalHere = candidateTotal;
                        bestWorstHere = candidateWorst;
                    }
                }
                bestPairs[cell] = bestPairsHere;
                bestTotalAbs[cell] = bestTotalHere;
                bestWorstAbs[cell] = bestWorstHere;
            }
        }

        List<EventSynchronizationIndicator.Result.Match> matches = new ArrayList<>();
        int i = 0;
        int j = 0;
        // 字典序决胜负是针对完整序列进行的，因此后续步骤只需保持*全局*最差最优解：当一个候选对能够继续完成全局最优解时，该候选对是可行的，而不仅仅是在它再现了目标子问题的最小最差解时。较早选定的候选对已经可以达到全局最差解，在这种情况下……
        // 在词典顺序上更早的延续，其自身的后缀最差但不是后缀最小的，仍然是规范选择。
        int worstBudget = bestWorstAbs[0];
        while (i < n && j < m) {
            int targetCell = i * stride + j;
            int targetPairs = bestPairs[targetCell];
            if (targetPairs == 0) {
                break;
            }
            boolean found = false;
            for (int k = i; k < n && !found; k++) {
                long predictedIndex = predicted[k];
                int firstEligible = lowerBound(reference, j, m, predictedIndex - maxLagBars);
                int firstIneligible = upperBound(reference, j, m, predictedIndex + maxLeadBars);
                for (int l = firstEligible; l < firstIneligible; l++) {
                    int childCell = (k + 1) * stride + (l + 1);
                    long offset = (long) reference[l] - predictedIndex;
                    long absoluteOffset = offset < 0 ? -offset : offset;
                    if (bestPairs[childCell] + 1 == targetPairs
                            && bestTotalAbs[childCell] + absoluteOffset == bestTotalAbs[targetCell]
                            && Math.max(bestWorstAbs[childCell], (int) absoluteOffset) <= worstBudget) {
                        matches.add(new EventSynchronizationIndicator.Result.Match(predicted[k], reference[l]));
                        i = k + 1;
                        j = l + 1;
                        found = true;
                        break;
                    }
                }
            }
            if (!found) {
                // DP 不变量保证了第一对最优可行的解
                // 每当目标至少有一个匹配项时；如果违反此规则，就会悄悄降低匹配计数，从而导致失败。
                throw new MatcherInvariantException("matcher invariant violated: no optimal-feasible pair at (" + i
                        + ", " + j + ") with " + targetPairs + " pairs remaining");
            }
        }
        return matches;
    }

    /**
     * {@code (pairs, -totalAbs, -worstAbs)} 的词典学目标比较： {@code true} 当候选项明显优于现任者时。
     */
    private static boolean isBetter(int candidatePairs, long candidateTotal, int candidateWorst, int incumbentPairs,
            long incumbentTotal, int incumbentWorst) {
        return candidatePairs > incumbentPairs || (candidatePairs == incumbentPairs && (candidateTotal < incumbentTotal
                || (candidateTotal == incumbentTotal && candidateWorst < incumbentWorst)));
    }

    static int lowerBound(int[] values, int from, int to, long target) {
        int low = from;
        int high = to;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (values[mid] < target) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }

    static int upperBound(int[] values, int from, int to, long target) {
        int low = from;
        int high = to;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (values[mid] <= target) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }

    /**
     * Immutable {@link RandomAccess}
     * 对一个事件索引数组的视图。适用于大型单边窗口，无需急切地复制每个索引：元素仅在调用者实际读取时才显现，结果记录通过引用方式保留视图，而非复制它。
     */
    private static final class UnmatchedIndexesView extends AbstractList<Integer> implements RandomAccess {

        private final int[] indexes;

        UnmatchedIndexesView(int[] indexes) {
            // 索引是在同一同步调用中生成的（提取的事件或新过滤后的剩余部分），并且永远不会被别名化为调用者状态，因此通过引用进行包装后，仅保留该调用自己的缓冲区。
            this.indexes = indexes;
        }

        @Override
        public Integer get(int i) {
            return indexes[i];
        }

        @Override
        public int size() {
            return indexes.length;
        }
    }

    /**
     * @return 当该列表已经是不可修改的基于原生的视图时，则保持不变；否则将创建一个不可修改的防御性副本。
     */
    static List<Integer> immutableUnmatched(List<Integer> unmatched) {
        return unmatched instanceof UnmatchedIndexesView ? unmatched : List.copyOf(unmatched);
    }

    private static List<Integer> unmatchedIndexes(int[] events,
            List<EventSynchronizationIndicator.Result.Match> matches, boolean predictedSide) {
        int[] matched = new int[matches.size()];
        for (int i = 0; i < matched.length; i++) {
            matched[i] = predictedSide ? matches.get(i).predictedIndex() : matches.get(i).referenceIndex();
        }
        if (matched.length == 0) {
            // 没有匹配项会消耗一侧的所有事件，因此此流中的每个事件都没有匹配项：将整个递增数组以零拷贝视图形式呈现，而不是将第二个缓冲区具体化。
            return new UnmatchedIndexesView(events);
        }
        Arrays.sort(matched);
        // 即使存在匹配项，也可以以原始视图的形式呈现未匹配的剩余数据：几乎一边倒的窗口仍可能包含数百万个未匹配的事件，而将这些事件封装到 ArrayList
        // 中（由记录构造方法再次复制），将会增加匹配器自身对齐单元上的堆压力。
        int[] unmatched = new int[events.length - matched.length];
        int cursor = 0;
        int matchIndex = 0;
        for (int event : events) {
            while (matchIndex < matched.length && matched[matchIndex] < event) {
                matchIndex++;
            }
            if (matchIndex < matched.length && matched[matchIndex] == event) {
                // 确保匹配操作只执行一次，这样重复的相等事件索引会保留在未匹配的剩余部分中。
                matchIndex++;
            } else {
                unmatched[cursor++] = event;
            }
        }
        return new UnmatchedIndexesView(unmatched);
    }
}
