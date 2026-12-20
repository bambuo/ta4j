/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics.event;

import java.util.ConcurrentModificationException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.BarSeries.BarSeriesChangeSnapshot;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 用于两个稀疏布尔事件流的 Rolling F1 评分器，跨越相同的 {@link BarSeries}。
 *
 * <p>
 * 这两个源指标都是普通的 {@code Indicator<Boolean>} 实例（只有 {@link Boolean#TRUE} 算作一个事件）；
 * {@code null} 和 {@code false} 是非事件) 在同一根 K 线序列上定义。 在 K 线索引 {@code i}
 * 处，指标评估了<em>关闭的跟踪窗口</em>{@code [i - barCount + 1, i]}：{@link #getValue(int)}
 * 是该窗口内一对一匹配关系的F1 分数，而 {@link #getResult(int)}
 * 则返回了完整的诊断结果（计数、精确度、召回率、具有符号偏移量的匹配对、未匹配的事件索引以及滞后摘要）。
 *
 * <p>
 * 预测事件与参考事件通过以下词典级目标进行匹配：
 * </p>
 * <ol>
 * <li>最大化匹配对的数量，</li>
 * <li>在最大基数分配中，最小化总绝对偏差；</li>
 * <li>那么将最糟糕的绝对偏差降至最低</li>
 * <li>那么优先选择字典顺序上最早的 {@code (predictedIndex, referenceIndex)} 对序列</li>
 * </ol>
 *
 * <p>
 * 当 {@code -maxLagBars <= offset <= maxLeadBars} 时，该配对符合条件，其中
 * {@code offset = referenceIndex - predictedIndex}（正值表示预测结果优于参考值）。
 *
 * <h2>窗口与可用性语义</h2>
 * <p>
 * 只有位于封闭窗口内的事件才会被考虑：位于窗口边界附近的事件会被故意屏蔽，因此，即使 {@code maxLeadBars}
 * 允许，窗口结束附近的预测结果也永远无法与窗口结束之后发生的参考数据相匹配。这是滚动指标的正确因果行为，并且能够保持训练/验证的独立性。
 *
 * <p>
 * 该值始终为 {@code NaN}（而 {@link #getResult(int)}
 * 报告的指标定义不明确，且无事件记录），直到整个窗口数据可用：索引必须位于或高于
 * {@link #getCountOfUnstableBars()}，并且整个窗口数据必须位于该系列当前
 * {@code [getBeginIndex(), getEndIndex()]} 范围内。
 * 因此，如果窗口低于滚动序列的起始索引，或者超过序列的结束位置，则该窗口是未定义的，而不是被静默截断。
 * {@link Result#windowAvailable()} 报告窗口是否已被评估；如果窗口的流中没有任何事件，则保持零计数，并报告
 * {@code NaN} 指标（参见 {@link Result}）。 其中一个传统的特殊情况遵循“未定义的统计意义等于
 * {@code NaN}”的设计语言：当两个流在窗口内都没有事件时，精确度、召回率和F1 值均为
 * {@code NaN}；当恰好有一个流为空时，空流部分的度量值为 {@code NaN}，而F1 值为 {@code 0}。
 *
 * <h2>性能</h2>
 * <p>
 * 事件索引按来源进行缓存，并在添加 K 线时逐步扩展，因此每个来源在每一根 K
 * 线时都会被扫描一次，无论评估多少个窗口；每个窗口评估都会通过二分搜索方式提取其事件，并在 {@code O(|P| * |R|)}
 * 的时间和内存限制内运行基线匹配器，以处理窗口内 {@code |P|} 预测的事件和 {@code |R|} 参考事件。 因此，评估一个
 * {@code N}-K 线序列的每个索引需要 {@code O(N)} 的扫描费用以及每个窗口的匹配费用，对于稀疏的数据流来说，这些费用相对较小。重复的
 * {@code getResult(index)} 调用会导致相同的索引重新计算匹配过程（使用 {@link #getValue(int)}
 * 来处理缓存的标量）。
 *
 * <p>
 * 匹配器受到一个硬性限制：一个窗口的对齐问题需要超过
 * {@value EventSynchronizationSupport#MAX_MATCHING_CELLS}
 * 个单元格——也就是说，{@code (predicted events + 1) * (reference events + 1) > 8 million}——就会将
 * {@link IllegalArgumentException} 从 {@link #getResult(int)}
 * 中分离出来，同样地，一个源代码的缓存事件历史如果超过这个限制，也会发生同样的情况。 {@link #getValue(int)} 返回
 * {@code NaN}。 稀疏的事件流远低于这个界限；而密集的事件流，在较大时间窗口内发生在大多数 K 线上，则可能超过这个界限。
 *
 * <p>
 * 当保留的历史记录被替换、清除或移除时，两个事件缓存都会从系列的 {@link BarSeriesChangeSnapshot}
 * 中失效。同时，这两个缓存源需要重新进行扫描，以确保同一系列中的事件不会合并来自不同修订版本的事件。
 *
 * @since 0.24.2
 */
public final class EventSynchronizationIndicator extends CachedIndicator<Num> {

    private final Indicator<Boolean> predicted;
    private final Indicator<Boolean> reference;
    // 由持久性指标字段的运行时衍生视图，通过重建得到
    // 在反序列化后构造方法为空；从未成为序列化形式的组成部分。
    private transient final EventSignal predictedSignal;
    private transient final EventSignal referenceSignal;
    private final int barCount;
    private final int maxLeadBars;
    private final int maxLagBars;
    // 适用于白盒缓存限制的回归测试，属于包级私有功能。
    final transient EventIndexCache predictedEvents;
    final transient EventIndexCache referenceEvents;
    private transient final Object cacheLock = new Object();
    // 运行时缓存协调状态，在重新构建后
    // 反序列化；从不成为序列化描述符的一部分。
    private transient long observedRevision = -1L;
    private transient int observedRemovedThroughIndex = -1;

    /**
     * 创建一个具有对称容忍度窗口的同步指标。
     *
     * @param predicted     预测事件指标
     * @param reference     参考事件指标
     * @param barCount      每个后延窗口中的 K 线数量，{@code >= 1}
     * @param toleranceBars 匹配对的最大绝对偏移量，{@code >= 0}
     * @throws NullPointerException     如果指标为 null
     * @throws IllegalArgumentException 如果指标使用不同的序列，即 {@code barCount < 1} 或
     *                                  {@code toleranceBars < 0}
     * @since 0.24.2
     */
    public EventSynchronizationIndicator(Indicator<Boolean> predicted, Indicator<Boolean> reference, int barCount,
            int toleranceBars) {
        this(predicted, reference, barCount, toleranceBars, toleranceBars);
    }

    /**
     * 创建一个具有不对称容忍窗口的同步指标。
     *
     * @param predicted   预测事件指标
     * @param reference   参考事件指标
     * @param barCount    每个后延窗口中的 K 线数量，{@code >= 1}
     * @param maxLeadBars 最大 K 线预测可能与其参考值一致，{@code >= 0}
     * @param maxLagBars  最大 K 线与预测值可能存在差异，{@code >= 0}
     * @throws NullPointerException     如果指标为 null
     * @throws IllegalArgumentException 如果指标使用不同的序列，{@code barCount < 1}，或者容忍度为负
     * @since 0.24.2
     */
    public EventSynchronizationIndicator(Indicator<Boolean> predicted, Indicator<Boolean> reference, int barCount,
            int maxLeadBars, int maxLagBars) {
        super(requireSameSeries(predicted, reference));
        this.predicted = Objects.requireNonNull(predicted, "predicted");
        this.reference = Objects.requireNonNull(reference, "reference");
        if (barCount < 1) {
            throw new IllegalArgumentException("barCount must be >= 1");
        }
        if (maxLeadBars < 0) {
            throw new IllegalArgumentException("maxLeadBars must be >= 0");
        }
        if (maxLagBars < 0) {
            throw new IllegalArgumentException("maxLagBars must be >= 0");
        }
        this.barCount = barCount;
        this.maxLeadBars = maxLeadBars;
        this.maxLagBars = maxLagBars;
        this.predictedSignal = EventSignals.fromIndicator(this.predicted);
        this.referenceSignal = EventSignals.fromIndicator(this.reference);
        this.predictedEvents = new EventIndexCache(barCount);
        this.referenceEvents = new EventIndexCache(barCount);
    }

    private static BarSeries requireSameSeries(Indicator<Boolean> predicted, Indicator<Boolean> reference) {
        Objects.requireNonNull(predicted, "predicted");
        Objects.requireNonNull(reference, "reference");
        return EventSynchronizationSupport.requireSameSeries(predicted.getBarSeries(), reference.getBarSeries());
    }

    /**
     * @return {@code max(predicted, reference unstable bars) + barCount - 1}，在
     *         {@link Integer#MAX_VALUE} 处达到饱和
     * @since 0.24.2
     */
    @Override
    public int getCountOfUnstableBars() {
        int maxUnstable = Math.max(predicted.getCountOfUnstableBars(), reference.getCountOfUnstableBars());
        return (int) Math.min(Integer.MAX_VALUE, (long) maxUnstable + barCount - 1);
    }

    /**
     * @return 第一个绝对索引，在此索引处两个来源都保持稳定。来源的不稳定性会导致系列中保留部分的条数减少（这是滚动统计中共同使用的基准规则），因此边界位于
     *         {@code beginIndex + unstableBars}；由于不稳定性的条数在
     *         {@link Integer#MAX_VALUE} 附近达到饱和，因此该值是通过长期计算得出的。
     */
    private long firstStableIndex() {
        return (long) getBarSeries().getBeginIndex()
                + Math.max(predicted.getCountOfUnstableBars(), reference.getCountOfUnstableBars());
    }

    /**
     * @param index K 线索引
     * @return 在窗口不可用的情况下，关闭的后验窗口 {@code [index - barCount + 1, index]}、{@code NaN}
     *         的F1 分数
     */
    @Override
    protected Num calculate(int index) {
        try {
            return getResult(index).f1Score();
        } catch (EventSynchronizationSupport.MatcherCapacityException matcherCapacityExceeded) {
            return NaN.NaN;
        } catch (EventSynchronizationSupport.MatcherInvariantException brokenInvariant) {
            throw brokenInvariant;
        } catch (RuntimeException retriesExhaustedOrSourceFailed) {
            markResultTransient();
            return NaN.NaN;
        }
    }

    /**
     * @param index K 线索引
     * @return 当索引位于序列当前 {@code [getBeginIndex(), getEndIndex()]}
     *         域之外，或者窗口低于源数据所设定的稳定性边界时，关闭的尾部窗口的缓存F1 评分
     *         {@code [index - barCount + 1, index]}、{@code NaN}。或者，当源数据在每次重试时发生变化，或者某个源数据发生异常时，也会产生
     *         {@code NaN} 类型的缓存结果，而该缓存结果不会保留。
     * @since 0.24.2
     */
    @Override
    public Num getValue(int index) {
        BarSeries series = getBarSeries();
        // 一个空的系列报告开始 == 结束 == -1；将那个哨兵视为
        // 一个索引会扫描不存在的 K 线，而不是报告未定义的状况。
        if (series.getEndIndex() < 0 || index < series.getBeginIndex() || index > series.getEndIndex()) {
            // 继承的 CachedIndicator 合约映射了低于索引的修剪索引
            // 保留到第一个被保留的条目的起始索引；该指标的窗口语义将其定义为未定义（NaN），与 getResult 的可用性门控相匹配。
            return NaN.NaN;
        }
        long windowStartIndex = (long) index - barCount + 1L;
        if (windowStartIndex < firstStableIndex()) {
            // 缓存的F1 值可能会超过其计算出的窗口时间范围：当滚动序列向前推进时，源头的稳定性边界会高于窗口起始点，尽管索引本身仍然在域内。getResult
            // 已经将此类窗口标记为不可用，因此缓存的标量值不得与这一结果冲突。
            return NaN.NaN;
        }
        Num value = super.getValue(index);
        // 重新验证以确认状态更新：在上述检查与继承的缓存读取之间，滚动的 ConcurrentBarSeries 可能会修剪索引，这将请求转换为第一个保留的 K
        // 线缓存窗口。标量不得再次报告其他窗口的F1，因此失败的竞争将降级为文档中描述的 NaN。
        if (series.getEndIndex() < 0 || index < series.getBeginIndex() || windowStartIndex < firstStableIndex()) {
            return NaN.NaN;
        }
        return value;
    }

    /**
     * 评估已关闭的尾端窗口 {@code [index - barCount + 1, index]}，并返回其完整的诊断信息。
     *
     * <p>
     * 该方法在每次调用时都会重新计算匹配结果；使用 {@link #getValue(int)} 作为缓存的F1 标量。当窗口不可用时（在
     * {@link #getCountOfUnstableBars()}
     * 之前或超出序列当前范围时），返回的结果将显示请求的窗口，但指标为未定义（{@code NaN}），没有事件，且
     * {@link Result#windowAvailable()} 和 {@code == false} 的值也为未定义。
     *
     * @param index K 线索引
     * @return 不可更改的窗口评估结果
     * @throws IllegalArgumentException        当密集窗口的对齐问题超过基线匹配器的容量时（参见类文档），
     * @throws ConcurrentModificationException 在评估过程中，如果序列变化如此频繁，以至于协调的重试预算用尽；则该条件不会被缓存，因此下一次调用会重新评估窗口。
     * @since 0.24.2
     */
    public Result getResult(int index) {
        BarSeries series = getBarSeries();
        long windowStartIndex = (long) index - barCount + 1L;
        // 可用性取决于窗口在源端固定的不稳定边界之外的第一根 K 线位置。所有超出域范围的请求（例如整数
        // MIN_VALUE）在网关拒绝之前，必须确保窗口起始位置不会落在错误的范围内，同时比较本身也不会出现错误。
        if (series.getEndIndex() < 0 || index < series.getBeginIndex() || index > series.getEndIndex()
                || windowStartIndex < firstStableIndex()) {
            // 领先条款拒绝了一个空序列，该序列中的-1 哨兵否则会通过域比较并扫描 bar -1。
            return undefinedResult((int) Math.max(windowStartIndex, Integer.MIN_VALUE), index);
        }
        int windowStart = (int) windowStartIndex;
        int[] predictedWindowEvents;
        int[] referenceWindowEvents;
        synchronized (cacheLock) {
            int revisionChangeRetries = 0;
            predictedEvents.retainWindowStart(windowStart);
            referenceEvents.retainWindowStart(windowStart);
            while (true) {
                BarSeriesChangeSnapshot snapshot = series.getBarSeriesChangeSnapshot(observedRevision);
                if (snapshot.revision() != observedRevision
                        || snapshot.removedThroughIndex() != observedRemovedThroughIndex) {
                    reconcileEventCaches(snapshot);
                }
                // 可用性和扫描范围来自与缓存协调相同的连贯快照：一个滚动序列，其头部位于外部可用性检查和此快照之间，不得扫描（或报告为可用）一个现在低于保留的开始索引或低于源方保留的头部预热边界的窗口。最大值与……
                // 系列虚拟开始索引涵盖那些发布领域与其保留的 K 线快照不同的系列。
                int beginIndex = Math.max(snapshot.removedThroughIndex() + 1, series.getBeginIndex());
                long snapshotStableBoundary = (long) beginIndex
                        + Math.max(predicted.getCountOfUnstableBars(), reference.getCountOfUnstableBars());
                if (index > Math.max(snapshot.endIndex(), series.getEndIndex()) || windowStart < beginIndex
                        || windowStart < snapshotStableBoundary) {
                    // 已清除或截断的序列可能会改变结束索引的值
                    // 在外部域检查后低于要求的 K 线；
                    // 随后会读取域外的索引
                    return undefinedResult(windowStart, index);
                }
                try {
                    predictedEvents.ensureScannedThrough(index, predictedSignal, beginIndex);
                    referenceEvents.ensureScannedThrough(index, referenceSignal, beginIndex);
                } catch (RuntimeException scanFailure) {
                    // 一个具有 K 线背面的信号源可以观察到系列中的中间突变（例如同时发生的清除操作），并在扫描后快照比较之前进行抛出。请重试。
                    // 在系列真正移动时执行整个迭代过程；否则则重新抛出，因为未更改的修订版本中的失败属于真正的缺陷，而不是一次失败的尝试。
                    BarSeriesChangeSnapshot afterFailure = series.getBarSeriesChangeSnapshot(observedRevision);
                    if (afterFailure.revision() == snapshot.revision()
                            && afterFailure.removedThroughIndex() == snapshot.removedThroughIndex()) {
                        throw scanFailure;
                    }
                    if (++revisionChangeRetries > 1) {
                        // 一个在每次读取时都会改变序列的源，可能会引发此循环中的死锁（以及与之相关的缓存锁问题）。通过抛出异常，可以将瞬态条件排除在标量缓存之外：一个缓存的 NaN
                        // 可以在不触及该窗口的修订中仍然存活，从而永久掩盖了一个其下一次评估可能会成功的窗口。
                        throw new ConcurrentModificationException(
                                "event synchronization retry budget exhausted at index " + index
                                        + " after repeated series revisions");
                    }
                    // 已解释了该突变；现在重新尝试迭代，以便单个临时突变仍能得到完整的重试机会，而不是浪费预算。
                    continue;
                }
                BarSeriesChangeSnapshot after = series.getBarSeriesChangeSnapshot(observedRevision);
                if (after.revision() == snapshot.revision()
                        && after.removedThroughIndex() == snapshot.removedThroughIndex()) {
                    break;
                }
                if (++revisionChangeRetries > 1) {
                    throw new ConcurrentModificationException("event synchronization retry budget exhausted at index "
                            + index + " after repeated series revisions");
                }
            }
            // 在离开协调的临界区域之前，捕获两个事件窗口：否则，对另一个索引的并发评估可能会重置或驱逐两个片段之间的缓存，从而导致从不同的缓存状态中获取到的预测窗口和参考窗口。
            // 在缓存副本分配之前拒绝过大的窗口：
            // 计数相当于两次二进制搜索，而各个切片会生成一个完整的事件数组，否则细胞预算检查只会在事件发生后才会拒绝。
            EventSynchronizationSupport.validateMatcherCapacity(predictedEvents.countBetween(windowStart, index),
                    referenceEvents.countBetween(windowStart, index));
            predictedWindowEvents = predictedEvents.slice(windowStart, index);
            referenceWindowEvents = referenceEvents.slice(windowStart, index);
        }
        return EventSynchronizationSupport.synchronize(predictedWindowEvents, referenceWindowEvents, windowStart, index,
                windowStart, index, maxLeadBars, maxLagBars, series.numFactory());
    }

    /**
     * 在系列最早发生变化的索引之后，删除所有缓存的事件，并降低扫描边界，以便下一次读取能够重新扫描已修改的区域。前缀移除的情况（即被删除的 K 线）由
     * {@link #discardThrough(int)} 单独处理。
     *
     * @param snapshot 自上次观测修订以来的系列变化快照
     */
    private void reconcileEventCaches(BarSeriesChangeSnapshot snapshot) {
        predictedEvents.discardThrough(snapshot.removedThroughIndex());
        referenceEvents.discardThrough(snapshot.removedThroughIndex());
        predictedEvents.discardFrom(snapshot.earliestChangedIndex());
        referenceEvents.discardFrom(snapshot.earliestChangedIndex());
        observedRevision = snapshot.revision();
        observedRemovedThroughIndex = snapshot.removedThroughIndex();
    }

    private static Result undefinedResult(int windowStartIndex, int windowEndIndex) {
        return new EventSynchronizationResult(windowStartIndex, windowEndIndex, windowStartIndex, windowEndIndex, 0, 0,
                0, 0, 0, NaN.NaN, NaN.NaN, NaN.NaN, List.of(), List.of(), List.of(), 0, NaN.NaN, NaN.NaN, NaN.NaN,
                NaN.NaN, NaN.NaN, false);
    }

    /**
     * 单个窗口评估的只读结果。
     *
     * <p>
     * 实例由 {@link EventSynchronizationIndicator#getResult(int)}
     * 生成，无法由调用者制造。所有列表都是不可修改且有序的： {@link #matches()}
     * 按照时间顺序进行匹配（预测和参考索引均为升序排列），未匹配的列表也按升序排列。 数值输出由评估序列的
     * {@link org.ta4j.core.num.NumFactory} 产生。
     *
     * <p>
     * {@link #windowAvailable()} 用于区分不可用的窗口（false）和存在但流中无事件的可用窗口（true，计数为零，以及
     * {@code NaN} 指标）。
     *
     * @since 0.24.2
     */
    public interface Result {

        /**
         * @return 评估窗口中的第一个包含性 K 线
         * @since 0.24.2
         */
        int windowStartIndex();

        /**
         * @return 评估窗口的最后一个包含性 K 线
         * @since 0.24.2
         */
        int windowEndIndex();

        /**
         * @return 窗口内预测的事件数量
         * @since 0.24.2
         */
        int predictedCount();

        /**
         * @return 窗口内参考事件的数量
         * @since 0.24.2
         */
        int referenceCount();

        /**
         * @return 匹配对的数量（真阳性）
         * @since 0.24.2
         */
        int matchedCount();

        /**
         * @return {@code predictedCount - matchedCount}
         * @since 0.24.2
         */
        int falsePositives();

        /**
         * @return {@code referenceCount - matchedCount}
         * @since 0.24.2
         */
        int falseNegatives();

        /**
         * @return {@code NaN} 当没有预测到的事件发生或窗口不可用时
         * @since 0.24.2
         */
        Num precision();

        /**
         * @return {@code NaN} 当没有参考事件或窗口不可用时
         * @since 0.24.2
         */
        Num recall();

        /**
         * @return F1 得分：当任一侧为空或没有匹配项时，得分为 {@code 0}；当两侧均为空或窗口不可用时，得分为 {@code NaN}。
         * @since 0.24.2
         */
        Num f1Score();

        /**
         * @return 按时间顺序排列的匹配对
         * @since 0.24.2
         */
        List<Match> matches();

        /**
         * @return 按升序排列的未匹配预测事件索引
         * @since 0.24.2
         */
        List<Integer> unmatchedPredictedIndexes();

        /**
         * @return 按升序排列的未匹配参考事件索引
         * @since 0.24.2
         */
        List<Integer> unmatchedReferenceIndexes();

        /**
         * @return 与 {@code offsetBars == 0} 匹配的条数
         * @since 0.24.2
         */
        int exactMatchCount();

        /**
         * @return 平均符号偏移量，{@code NaN} 表示无匹配项时的情况
         * @since 0.24.2
         */
        Num meanSignedOffset();

        /**
         * @return 平均绝对偏移量，{@code NaN} 表示无匹配项时的值
         * @since 0.24.2
         */
        Num meanAbsoluteOffset();

        /**
         * @return 中位符号偏移，{@code NaN}，当没有任何匹配项时
         * @since 0.24.2
         */
        Num medianSignedOffset();

        /**
         * @return 最小有符号偏移量，当没有匹配项时，为 {@code NaN}
         * @since 0.24.2
         */
        Num minSignedOffset();

        /**
         * @return 最大有符号偏移量，当没有匹配项时为 {@code NaN}
         * @since 0.24.2
         */
        Num maxSignedOffset();

        /**
         * @return {@code true} 在窗口被评估时；{@code false} 在窗口不可用时（在
         *         {@link EventSynchronizationIndicator#getCountOfUnstableBars()}
         *         之前或超出系列当前范围时），且指标未定义
         * @since 0.24.2
         */
        boolean windowAvailable();

        /**
         * 一个匹配的对。
         *
         * @param predictedIndex 预测事件索引
         * @param referenceIndex 参考事件索引
         * @since 0.24.2
         */
        record Match(int predictedIndex, int referenceIndex) {

            /**
             * 验证两个索引。
             * 
             * @since 0.24.2
             */
            public Match {
                if (predictedIndex < 0) {
                    throw new IllegalArgumentException("predictedIndex must be >= 0, but was " + predictedIndex);
                }
                if (referenceIndex < 0) {
                    throw new IllegalArgumentException("referenceIndex must be >= 0, but was " + referenceIndex);
                }
            }

            /**
             * @return 有符号的滞后
             *         {@code referenceIndex - predictedIndex}；正值表示预测领先于参考值，零表示完全一致，负值表示预测落后于参考值
             * @since 0.24.2
             */
            public int offsetBars() {
                return referenceIndex - predictedIndex;
            }
        }
    }

    /**
     * 在系列保留的历史数据中，按时间顺序升序排列一个信号的事件索引。
     *
     * <p>
     * 随着序列的持续增长，缓存扫描会向前推进，并在序列中的 K
     * 线下降时压缩头部数据。扫描不会读取低于信号不稳定边界的数据，而窗口搜索总是从序列开始索引的位置开始，或者从该位置之后开始，这一点由可用性门保证，因此已下降的头部数据永远无法被观察到。
     *
     * <p>
     * 该封闭指标会无效化系列中 {@link BarSeriesChangeSnapshot}: {@link #discardFrom(int)}
     * 下降事件，这些事件发生在或发生在最早变化的索引之后；而 {@link #discardThrough(int)}
     * 则会将低于第一个保留索引的事件标记为下降事件。这两个功能都在下一次扫描之前运行，因此被替换、清除或删减的历史记录永远不会用于处理过期的事件。
     */
    static final class EventIndexCache {

        private final int windowSize;
        int[] events = new int[16];
        int size;
        int scannedThrough = -1;
        /**
         * 缓存事件可能被清除的绝对索引值；当没有任何事件被清除时，{@code -1}。
         */
        private int evictionFrontier = -1;

        EventIndexCache(int windowSize) {
            this.windowSize = windowSize;
        }

        /**
         * 通过 {@code endIndex} 扩展缓存，仅扫描尚未扫描的 K 线，并且从不读取低于 {@code beginIndex}
         * 或信号不稳定边界的数据。
         *
         * <p>
         * 当评估后的指数达到最后一个被扫描的 K 线时，该 K 线会被重新读取，而不是依赖于之前的扫描结果：一个正在形成的 K 线会被修正（替换原有的 K
         * 线或添加新的价格/交易记录），而不是简单地追加到原有的 K 线中。此外，经过修正后，缓存的事件状态可能会保持不稳定。 通过
         * {@link #discardFrom(int)}，发布变更快照的系列已经使此案例无效；重新阅读的内容还涵盖了那些在发布修订版之前就发生变化的系列实现。
         *
         * <p>
         * 扫描是事务性的：当信号触发时，缓存会回退到扫描前的状态，因此重试操作不会重复记录相同的事件。
         *
         * @throws IllegalArgumentException 当信号出现的频率超过基线匹配器的处理能力时，也会生成 Renko 砖块。
         */
        synchronized void ensureScannedThrough(int endIndex, EventSignal signal, int beginIndex) {
            int[] savedBacking = events;
            int[] savedEventPrefix = null;
            int savedSize = size;
            int savedScannedThrough = scannedThrough;
            int savedEvictionFrontier = evictionFrontier;
            try {
                if (size > 0 && events[0] < beginIndex) {
                    savedEventPrefix = snapshotEventPrefix();
                    int firstRetained = EventSynchronizationSupport.lowerBound(events, 0, size, beginIndex);
                    int newSize = size - firstRetained;
                    System.arraycopy(events, firstRetained, events, 0, newSize);
                    size = newSize;
                }
                if (endIndex <= scannedThrough) {
                    if (endIndex == scannedThrough) {
                        // 所评估的 K 线是最新被扫描的 K 线，它可能已经发生了变化。
                        // 进行了修订；重新阅读，以确保替换后的 K 线不会一直显示过期的事件。其下方的 K 线是历史数据，会保持缓存状态。
                        if (size > 0 && events[size - 1] == endIndex) {
                            size--;
                        }
                        scannedThrough = endIndex - 1;
                        appendEvent(endIndex, signal);
                        scannedThrough = endIndex;
                    }
                    return;
                }
                // 不稳定性会占用序列中保留的 K 线空间，因此源代码的预热边界位于
                // beginIndex+不稳定（在长周期中达到饱和）：扫描其下方会显示源代码的不可用回看范围或缓存其确定的预热值。
                int scanFrom = (int) Math.max(Math.max(scannedThrough + 1L, beginIndex),
                        Math.min((long) beginIndex + signal.getCountOfUnstableBars(), Integer.MAX_VALUE));
                int frontier = endIndex - windowSize + 1;
                long evictionThreshold = Math.min(Math.max((long) windowSize * 2, 16L),
                        EventSynchronizationSupport.MAX_MATCHING_CELLS / 2);
                for (int i = scanFrom;; i++) {
                    appendEvent(i, signal);
                    if (i == endIndex) {
                        break;
                    }
                    // 在追赶某个遥远索引时，在请求的窗口的第一根 K
                    // 线以下进行驱逐操作：如果这种信号在长时间间隔内持续触发，那么将累积所有历史数据，从而超出匹配器的容量限制。阈值被限制在匹配器容量的一半，因此窗口宽度应大于此数值。
                    // 在事件数组的增长上限之前仍然会驱逐。
                    if (size > 0 && events[0] < frontier && size >= evictionThreshold) {
                        // 追加扫描可以从保存的大小进行回滚。仅复制在就地驱逐之前使用的前缀，以避免其移动。
                        if (savedEventPrefix == null) {
                            savedEventPrefix = snapshotEventPrefix();
                        }
                        evictBelowPrefix(frontier);
                    }
                }
                scannedThrough = endIndex;
                // 这次的最终淘汰过程不会产生投掷效果，因此采用仅追加数据的扫描方式可以避免在常规滚动路径上生成快照。
                evictBelow(frontier);
            } catch (RuntimeException e) {
                events = savedBacking;
                if (savedEventPrefix != null) {
                    System.arraycopy(savedEventPrefix, 0, events, 0, savedSize);
                }
                size = savedSize;
                scannedThrough = savedScannedThrough;
                evictionFrontier = savedEvictionFrontier;
                throw e;
            }
        }

        private int[] snapshotEventPrefix() {
            return Arrays.copyOf(events, size);
        }

        /**
         * 确保缓存仍然服务于从 {@code windowStart}
         * 开始的窗口。当缓存清除的事件在或高于该起始点时（在向前评估之后进行反向评估），则重置缓存，以便下一次在
         * {@link #ensureScannedThrough(int, EventSignal, int)} 时重新扫描。
         *
         * @param windowStart 请求窗口中的第一个包含性 K 线
         */
        synchronized void retainWindowStart(int windowStart) {
            if (windowStart < evictionFrontier) {
                size = 0;
                scannedThrough = -1;
                evictionFrontier = -1;
            }
        }

        /**
         * 当缓存中的事件低于 {@code frontier} 时，会删除该事件——即窗口中刚刚被扫描的第一根 K 线——并记录下该事件的移除情况。 在
         * Windows
         * 系统中，移动操作是在滚动评估的基础上进行的，因此，在最后一个扫描窗口之外的事件永远无法参与后续的扫描。通过将缓存与窗口相隔离，可以防止一个频繁出现的源（例如，每个具有一个窗口的事件）累积整个历史记录，从而避免超出匹配器的容量限制。
         *
         * @param frontier 必须保留缓存的包含最小索引
         */
        private void evictBelow(int frontier) {
            if (frontier > evictionFrontier) {
                evictionFrontier = frontier;
                evictBelowPrefix(frontier);
            }
        }

        /**
         * 当缓存中的事件数量低于 {@code frontier} 时，无论记录的驱逐边界如何，都会触发此操作。与 {@link #evictBelow(int)}
         * 不同，对于相同的边界，此操作可能会反复执行，因为在第一次触发后，长周期扫描会继续追加更多低于边界的事件。
         *
         * @param frontier 必须保留缓存的包含最小索引
         */
        private void evictBelowPrefix(int frontier) {
            if (size > 0 && events[0] < frontier) {
                int firstRetained = EventSynchronizationSupport.lowerBound(events, 0, size, frontier);
                int newSize = size - firstRetained;
                System.arraycopy(events, firstRetained, events, 0, newSize);
                size = newSize;
                // 一次远距离的清理操作可以将后备数组扩展到匹配器的容量上限，然后几乎会清除所有内容（例如，一个 4,194,304
                // 个元素的数组在一段无事件窗口中被清空），否则在剩余的评估过程中，每个源数据将保留数十兆字节。这种清除操作……
                // 当数组容量增加后，缓存会清空并重置为初始容量（已经最小的数组会被重用，因此那种仅出现少量分配的情况不会重新分配），而保留下来的小部分数据的数组则会被缩减到保留的大小。
                if (newSize == 0) {
                    if (events.length > 16) {
                        events = new int[16];
                    }
                } else if (events.length > 1_048_576 && newSize * 8 < events.length) {
                    events = Arrays.copyOf(events, Math.max(newSize, 16));
                }
            }
        }

        /**
         * 在 {@code earliestChangedIndex} 或之后，删除每个缓存事件，并将扫描边界降低到之前的索引，这样下一个
         * {@link #ensureScannedThrough(int, EventSignal, int)} 就会重新扫描该修订区域。{@code -1}
         * 表示“无变化”，即不执行任何操作。
         *
         * @param earliestChangedIndex 包含最早的指数，其 K 线内容发生变更，即 {@code -1}
         */
        synchronized void discardFrom(int earliestChangedIndex) {
            if (earliestChangedIndex >= 0) {
                if (size > 0) {
                    int dropFrom = EventSynchronizationSupport.lowerBound(events, 0, size, earliestChangedIndex);
                    if (dropFrom < size) {
                        size = dropFrom;
                    }
                }
                if (earliestChangedIndex - 1 < scannedThrough) {
                    scannedThrough = earliestChangedIndex - 1;
                }
            }
        }

        /**
         * 在 {@code removedThroughIndex} 或以下时删除所有缓存事件，最后一根 K 线从序列头部移除。{@code -1}
         * 表示“不删除任何内容”，即无操作。
         *
         * @param removedThroughIndex 最后一个被移除的 K 线的包容性索引，或 {@code -1}
         */
        synchronized void discardThrough(int removedThroughIndex) {
            if (removedThroughIndex >= 0 && size > 0) {
                int keepFrom = EventSynchronizationSupport.upperBound(events, 0, size, removedThroughIndex);
                if (keepFrom > 0) {
                    int newSize = size - keepFrom;
                    System.arraycopy(events, keepFrom, events, 0, newSize);
                    size = newSize;
                }
            }
        }

        private void appendEvent(int index, EventSignal signal) {
            if (readNonTransient(signal::isEvent, index)) {
                // 在每次追加时都执行保留单元格的预算限制，而不仅仅是调整大小时：在最终限制增长之后，数组仍然可以容纳一个额外的元素，否则该元素将超过限制，减少一个合约。单侧对齐需要计数+1
                // 个单元格，因此单个流必须保持在限制减去一个事件的水平或以下。
                if ((long) size + 2 > EventSynchronizationSupport.MAX_MATCHING_CELLS) {
                    throw new EventSynchronizationSupport.MatcherCapacityException(
                            "event count exceeds the baseline matcher capacity of "
                                    + (EventSynchronizationSupport.MAX_MATCHING_CELLS / 1_000_000L)
                                    + " million cells (~128 MB of alignment arrays)");
                }
                if (size == events.length) {
                    events = Arrays.copyOf(events,
                            (int) Math.min((long) events.length * 2, EventSynchronizationSupport.MAX_MATCHING_CELLS));
                }
                events[size++] = index;
            }
        }

        /**
         * @param from 包含性绝对索引
         * @param to   包含性绝对索引
         * @return {@code [from, to]} 中缓存的事件索引，按升序排列。
         */
        synchronized int[] slice(int from, int to) {
            int first = EventSynchronizationSupport.lowerBound(events, 0, size, from);
            int end = EventSynchronizationSupport.upperBound(events, 0, size, to);
            return Arrays.copyOfRange(events, first, end);
        }

        /**
         * @param from 包含性绝对索引
         * @param to   包含性绝对索引
         * @return {@code [from, to]} 内部缓存的事件索引数量
         */
        synchronized int countBetween(int from, int to) {
            int first = EventSynchronizationSupport.lowerBound(events, 0, size, from);
            int end = EventSynchronizationSupport.upperBound(events, 0, size, to);
            return end - first;
        }
    }
}
