/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott.swing;

import java.util.ConcurrentModificationException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BarSeries.BarSeriesChangeSnapshot;
import org.ta4j.core.BaseBar;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.BaseRealtimeBar;
import org.ta4j.core.indicators.RecentFractalSwingHighIndicator;
import org.ta4j.core.indicators.RecentFractalSwingLowIndicator;
import org.ta4j.core.indicators.RecentSwingIndicator;
import org.ta4j.core.indicators.elliott.ElliottDegree;
import org.ta4j.core.indicators.elliott.ElliottSwing;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.num.Num;

/**
 * 基于分形波动高/低指标开发的摆动检测器。
 *
 * <p>
 * 当您希望使用经典的 Bill Williams 风格的分形确认机制，并可以配置回看/展望窗口时，请使用此检测器。这是 Elliott
 * 波分析中用于确定性趋势检测的默认选择。
 *
 * @since 0.22.2
 */
public final class FractalSwingDetector implements SwingDetector {

    private final int lookbackLength;
    private final int lookforwardLength;
    private final int allowedEqualBars;

    /**
     * 同时保留的序列的上限；回放会评估一个或多个序列。
     */
    private static final int MAX_CACHED_SERIES = 4;

    /**
     * 共享的增量因果重放状态，按（系列，程度）划分：在每次评估时重新构建波段检测，使得每次重放过程中，完整的累积转折点前缀在每个索引处都能合并。
     * 每个状态都保留着在查询之间合并的交替枢轴序列，并且只吸收新确认的高/低枢轴作为上升的重复过程，在检测到序列历史变化或下降的查询时重新设定。
     */
    private final Map<SeriesKey, Map<ElliottDegree, CausalReplayState>> replayStates = Collections
            .synchronizedMap(new LinkedHashMap<SeriesKey, Map<ElliottDegree, CausalReplayState>>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        final Map.Entry<SeriesKey, Map<ElliottDegree, CausalReplayState>> eldest) {
                    return size() > MAX_CACHED_SERIES;
                }
            });

    /**
     * 创建一个具有对称回顾/回溯窗口的检测器。
     *
     * @param window 在枢轴点前后需要检查的 K 线数量
     * @since 0.22.2
     */
    public FractalSwingDetector(final int window) {
        this(window, window, Math.min(window, window));
    }

    /**
     * 创建一个具有明确回溯/前瞻窗口的检测器。
     *
     * @param lookbackLength    在候选点之前检查了 K 线
     * @param lookforwardLength 在候选枢轴点之后检查的 K 线
     * @param allowedEqualBars  在平台中新增的等值 K 线数量
     * @since 0.22.2
     */
    public FractalSwingDetector(final int lookbackLength, final int lookforwardLength, final int allowedEqualBars) {
        if (lookbackLength < 1 || lookforwardLength < 1) {
            throw new IllegalArgumentException("Window lengths must be positive");
        }
        if (allowedEqualBars < 0) {
            throw new IllegalArgumentException("allowedEqualBars must be non-negative");
        }
        this.lookbackLength = lookbackLength;
        this.lookforwardLength = lookforwardLength;
        this.allowedEqualBars = allowedEqualBars;
    }

    @Override
    public SwingDetectorResult detect(final BarSeries series, final int index, final ElliottDegree degree) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(degree, "degree");
        if (series.isEmpty()) {
            return new SwingDetectorResult(List.of(), List.of());
        }
        final int clampedIndex = Math.max(series.getBeginIndex(), Math.min(index, series.getEndIndex()));
        return replayState(series, degree).resultAt(clampedIndex);
    }

    @Override
    public List<SwingPivot> detectPivots(final BarSeries series, final int index) {
        Objects.requireNonNull(series, "series");
        if (series.isEmpty()) {
            return List.of();
        }
        final int clampedIndex = Math.max(series.getBeginIndex(), Math.min(index, series.getEndIndex()));
        return replayState(series, ElliottDegree.MINUETTE).pivotsAt(clampedIndex);
    }

    private CausalReplayState replayState(final BarSeries series, final ElliottDegree degree) {
        final Map<ElliottDegree, CausalReplayState> seriesStates = replayStates.computeIfAbsent(new SeriesKey(series),
                ignored -> new ConcurrentHashMap<>());
        final CausalReplayState existing = seriesStates.get(degree);
        if (existing != null) {
            return existing;
        }
        // 在 computeIfAbsent
        // 外部构建：建造过程会读取序列号，而已经持有该序列锁的呼叫者绝不应在地图队列中等待，因为该队列的持有者本身也在等待那个锁。
        final CausalReplayState created = new CausalReplayState(series, lookbackLength, lookforwardLength,
                allowedEqualBars, degree);
        final CausalReplayState raced = seriesStates.putIfAbsent(degree, created);
        return raced == null ? created : raced;
    }

    /**
     * @return 回看窗口长度
     * @since 0.22.2
     */
    public int getLookbackLength() {
        return lookbackLength;
    }

    /**
     * @return LookForward 窗口长度
     * @since 0.22.2
     */
    public int getLookforwardLength() {
        return lookforwardLength;
    }

    /**
     * @return 允许在平顶/平底情况下出现相等的 K 线
     * @since 0.22.2
     */
    public int getAllowedEqualBars() {
        return allowedEqualBars;
    }

    /**
     * 每（系列，度数）增量因果重放。分形高低波动指标会扫描每个新观察到的 K
     * 线一次，并揭示在索引处可见的确认波段拐点；这种状态保持了查询之间合并后的交替枢轴序列，因此上升重放仅吸收新确认的枢轴点，而不是在每次索引处重建累积前缀。
     * 在已合并的持仓或检测到的系列历史发生变化时，查询将回退到一次完整的重新合并，这完全是一种从零开始的检测方式。
     *
     * <p>
     * 波段指标在系列读取范围内永远不会被评估：它们的缓存会在锁定时发生缺页错误，然后读取 K
     * 线数据。因此，围绕这些指标持有系列锁会破坏这一顺序，并导致与排队写入者发生死锁。 每个查询都只在一个简短的 K
     * 线阅读范围内观察序列历史，进行无序列锁定的重放操作，并在之后重新验证观察结果。如果历史数据在过程中发生变化，系统会重试重放操作，因此不会从其他历史数据的
     * K 线中获取结果。
     *
     * <p>
     * 重放在读取 K 线时持有 {@link #replayLock}
     * 锁，因此没有任何查询会等待这个锁：如果调用者已经持有系列锁，那么他们将会等待一个本身也在等待系列锁的重放。因此，寻找状态繁忙的查询反而会在一个已分离的状态上等待。
     */
    private static final class CausalReplayState {

        /**
         * 在查询尝试重新加载之前，如果历史数据在评估过程中不断变化，则重新加载操作将失败。
         */
        private static final int MAX_REPLAY_ATTEMPTS = 8;

        private final ReentrantLock replayLock = new ReentrantLock();
        private final BarSeries series;
        private RecentSwingIndicator swingHigh;
        private RecentSwingIndicator swingLow;
        private final ElliottDegree degree;

        /** 合并后的交替枢轴点可见至 {@link #lastScannedIndex}。 */
        private final List<Pivot> pivots = new ArrayList<>();

        /** 最新的高/低波动指数被因果回放光标所占用。 */
        private int lastHighIndex = Integer.MIN_VALUE;
        private int lastLowIndex = Integer.MIN_VALUE;
        private int lastScannedIndex = Integer.MIN_VALUE;

        /**
         * 在 {@link #pivots} 上缓存不可变检测结果；只有当合并突变改变了被跟踪的序列时才会进行重建，因此未更改的重复记录条目的 K
         * 线使用的是同一个实例，而不是针对每个上升查询中的每个枢轴点重新生成一个 {@link ElliottSwing}。
         */
        private SwingDetectorResult cachedResult;
        private List<SwingPivot> cachedPivots = List.of();
        private boolean pivotViewDirty = true;

        /** 自 {@link #cachedResult} 构建以来，{@link #pivots} 是否发生了变化。 */
        private boolean resultDirty = true;

        // 反映波段指标自身重置规则的历史观察。
        // 具有修订意识的 BaseBar 次更改操作的时间复杂度为O(1)；稀疏值快照能够覆盖那些无法发布连续修订的 K 线中的直接修改。
        private long observedRevision;
        private int observedBeginIndex;
        private int observedEndIndex;
        private BarState observedLastBar;

        /**
         * 根据保留的 K 线，按 OHLC 快照格式为旧系列生成数据，索引从 {@link #observedBarBaseIndex}
         * 开始。对于需要修订的系列，仅保留那些无法发布保留 K 线变化的 K 线的快照。
         */
        private final List<BarState> observedBars = new ArrayList<>();
        private int observedBarBaseIndex;

        /**
         * 针对自定义 {@link Bar} 实现的稀疏快照。BaseBar 实例会将它们保留的 K 线突变发布到 BaseBarSeries 版本中，而任意的
         * Bar 实现则可以在不触发任何系列信号的情况下进行突变。
         */
        private final Map<Integer, BarState> observedUntrackableBars = new LinkedHashMap<>();

        private final int lookbackLength;
        private final int lookforwardLength;
        private final int allowedEqualBars;

        private CausalReplayState(final BarSeries series, final int lookbackLength, final int lookforwardLength,
                final int allowedEqualBars, final ElliottDegree degree) {
            this.series = series;
            this.lookbackLength = lookbackLength;
            this.lookforwardLength = lookforwardLength;
            this.degree = degree;
            this.allowedEqualBars = allowedEqualBars;
            this.swingHigh = new RecentFractalSwingHighIndicator(new HighPriceIndicator(series), lookbackLength,
                    lookforwardLength, allowedEqualBars);
            this.swingLow = new RecentFractalSwingLowIndicator(new LowPriceIndicator(series), lookbackLength,
                    lookforwardLength, allowedEqualBars);
            series.withReadLock(
                    () -> observeSeries(true, series.getBarSeriesChangeSnapshot(-1L), series.getBeginIndex()));
        }

        /**
         * 返回 {@code index}
         * 的检测结果，当查询推进现有持仓时，逐步扩展合并后的枢轴状态。发现共享状态繁忙的调用者会从分离状态开始重新执行，而不是等待，因为等待可能会与持有系列锁的调用者发生锁顺序反转；因此，竞争性的查询会导致每次重新执行的成本增加。
         */
        private List<SwingPivot> pivotsAt(final int index) {
            if (!replayLock.tryLock()) {
                return detached().pivotsAt(index);
            }
            try {
                replayCoherentlyTo(index);
                if (pivotViewDirty) {
                    cachedPivots = snapshotPivots();
                    pivotViewDirty = false;
                }
                return cachedPivots;
            } finally {
                replayLock.unlock();
            }
        }

        private SwingDetectorResult resultAt(final int index) {
            if (!replayLock.tryLock()) {
                return detached().resultAt(index);
            }
            try {
                replayCoherentlyTo(index);
                if (resultDirty) {
                    cachedResult = snapshot();
                    resultDirty = false;
                }
                return cachedResult;
            } finally {
                replayLock.unlock();
            }
        }

        /** 返回一个未共享的状态，其完整的重放与共享状态相同。 */
        private CausalReplayState detached() {
            return new CausalReplayState(series, lookbackLength, lookforwardLength, allowedEqualBars, degree);
        }

        /**
         * 针对一个已观察到的历史数据，最多可重放 {@code index}
         * 次。该历史数据在解锁重放之前被观察，并在之后得到验证；在此期间发生的任何变化都会导致重放被丢弃，并重新针对新的历史数据进行重放。仅进行追加操作时，重放仍会被保留，这与查询之间的操作情况相同。
         *
         * @throws ConcurrentModificationException 如果在每次尝试过程中历史记录发生了变化
         */
        private void replayCoherentlyTo(final int index) {
            boolean historyChanged = seriesHistoryChanged();
            for (int attempt = 1;; attempt++) {
                if (historyChanged || index < lastScannedIndex) {
                    reset(true);
                }
                IndexOutOfBoundsException evaluationFailure = null;
                try {
                    advanceTo(index);
                } catch (IndexOutOfBoundsException exception) {
                    // 同时进行的头部清除可以移除重放中的 K 线。
                    // 仍在阅读中；下面的验证将决定这是一次竞赛还是一次真正的失败。
                    evaluationFailure = exception;
                }
                historyChanged = seriesHistoryChanged();
                if (!historyChanged && evaluationFailure == null) {
                    return;
                }
                if (!historyChanged || attempt >= MAX_REPLAY_ATTEMPTS) {
                    // 不要将部分或过期的回放保留在观察结果之后，因为下一个查询可能会将其视为当前有效的数据。
                    reset(true);
                    if (!historyChanged) {
                        throw evaluationFailure;
                    }
                    throw new ConcurrentModificationException("Series history changed during each of "
                            + MAX_REPLAY_ATTEMPTS + " swing detection attempts; retry once the series is stable",
                            evaluationFailure);
                }
            }
        }

        private void advanceTo(final int index) {
            if (series.isEmpty()) {
                return;
            }
            final int beginIndex = series.getBeginIndex();
            final long scanStart = lastScannedIndex == Integer.MIN_VALUE ? beginIndex : (long) lastScannedIndex + 1L;
            long asOfIndex = scanStart;
            while (asOfIndex <= index) {
                final int observationIndex = (int) asOfIndex;
                final int highIndex = swingHigh.getLatestSwingIndex(observationIndex);
                final int lowIndex = swingLow.getLatestSwingIndex(observationIndex);
                final int mergedTailIndex = pivots.isEmpty() ? Integer.MIN_VALUE
                        : pivots.get(pivots.size() - 1).index();
                final boolean changedSidePrecedesMergedTail = !pivots.isEmpty()
                        && ((highIndex != lastHighIndex && highIndex < mergedTailIndex)
                                || (lowIndex != lastLowIndex && lowIndex < mergedTailIndex));
                if (highIndex < lastHighIndex || lowIndex < lastLowIndex || changedSidePrecedesMergedTail) {
                    // 当后续扫描发现一个较旧的点位时，AbstractRecentSwingIndicator 可以撤销或清除已确认的新点位。
                    // 重新构建合并后的因果前缀和指标，使得重放的观察结果不会重复使用那些被后续扫描破坏的已确认波段状态。
                    resetMergedPivots();
                    rebuildIndicators();
                    for (long replayIndex = beginIndex; replayIndex <= observationIndex; replayIndex++) {
                        final int replayObservationIndex = (int) replayIndex;
                        processObservation(beginIndex, swingHigh.getLatestSwingIndex(replayObservationIndex),
                                swingLow.getLatestSwingIndex(replayObservationIndex));
                    }
                } else {
                    processObservation(beginIndex, highIndex, lowIndex);
                }
                lastScannedIndex = observationIndex;
                asOfIndex++;
            }
        }

        /**
         * 在 {@code type} 的合并枢轴点被清除到 {@code -1}
         * 之后，移除该枢轴点，然后重新吸收剩余的相反类型的枢轴点，使得连续的存活枢轴点按照与常规合并相同的极端保留规则进行合并，而不是留下未合并的枢轴点或断裂的替代点。
         */
        private void withdrawPivotsOfType(final PivotType type) {
            final List<Pivot> retained = new ArrayList<>(pivots.size());
            for (final Pivot pivot : pivots) {
                if (pivot.type() != type) {
                    retained.add(pivot);
                }
            }
            if (retained.size() == pivots.size()) {
                return;
            }
            pivots.clear();
            for (final Pivot pivot : retained) {
                absorb(pivot);
            }
            resultDirty = true;
            pivotViewDirty = true;
        }

        private void processObservation(final int beginIndex, final int highIndex, final int lowIndex) {
            // 当某一侧在确认出现波段后，在后续扫描中未检测到任何波段时（purgeOnNegativeDetection），该指标将被清除，显示为-1。如果之前有效的光标降至-1，则意味着该侧的合并
            // pivots 将被撤销，并且必须离开合并序列，而不是在低于 beginIndex 的情况下被忽略。
            if (highIndex < 0 && lastHighIndex >= 0) {
                withdrawPivotsOfType(PivotType.HIGH);
            }
            if (lowIndex < 0 && lastLowIndex >= 0) {
                withdrawPivotsOfType(PivotType.LOW);
            }
            final boolean newHigh = highIndex != lastHighIndex;
            final boolean newLow = lowIndex != lastLowIndex;

            if (newHigh && newLow && highIndex == lowIndex) {
                if (highIndex >= beginIndex) {
                    final Num highPrice = swingHigh.getPriceIndicator().getValue(highIndex);
                    final Num lowPrice = swingLow.getPriceIndicator().getValue(lowIndex);
                    final PivotType chosen;
                    if (pivots.isEmpty()) {
                        if (Num.isNaNOrNull(highPrice)) {
                            chosen = PivotType.LOW;
                        } else if (Num.isNaNOrNull(lowPrice)) {
                            chosen = PivotType.HIGH;
                        } else {
                            chosen = !highPrice.isLessThan(lowPrice) ? PivotType.HIGH : PivotType.LOW;
                        }
                    } else {
                        chosen = pivots.get(pivots.size() - 1).type().opposite();
                    }
                    absorb(chosen == PivotType.HIGH ? new Pivot(highIndex, highPrice, PivotType.HIGH)
                            : new Pivot(lowIndex, lowPrice, PivotType.LOW));
                }
            } else if (newHigh && newLow) {
                if (highIndex < lowIndex) {
                    if (highIndex >= beginIndex) {
                        absorb(new Pivot(highIndex, swingHigh.getPriceIndicator().getValue(highIndex), PivotType.HIGH));
                    }
                    if (lowIndex >= beginIndex) {
                        absorb(new Pivot(lowIndex, swingLow.getPriceIndicator().getValue(lowIndex), PivotType.LOW));
                    }
                } else {
                    if (lowIndex >= beginIndex) {
                        absorb(new Pivot(lowIndex, swingLow.getPriceIndicator().getValue(lowIndex), PivotType.LOW));
                    }
                    if (highIndex >= beginIndex) {
                        absorb(new Pivot(highIndex, swingHigh.getPriceIndicator().getValue(highIndex), PivotType.HIGH));
                    }
                }
            } else {
                if (newHigh && highIndex >= beginIndex) {
                    absorb(new Pivot(highIndex, swingHigh.getPriceIndicator().getValue(highIndex), PivotType.HIGH));
                }
                if (newLow && lowIndex >= beginIndex) {
                    absorb(new Pivot(lowIndex, swingLow.getPriceIndicator().getValue(lowIndex), PivotType.LOW));
                }
            }

            lastHighIndex = highIndex;
            lastLowIndex = lowIndex;
        }

        private void resetMergedPivots() {
            pivots.clear();
            lastHighIndex = Integer.MIN_VALUE;
            lastLowIndex = Integer.MIN_VALUE;
            resultDirty = true;
            pivotViewDirty = true;
        }

        private void absorb(final Pivot pivot) {
            if (Num.isNaNOrNull(pivot.price())) {
                return;
            }
            if (pivots.isEmpty()) {
                pivots.add(pivot);
                resultDirty = true;
                pivotViewDirty = true;
                return;
            }
            final Pivot last = pivots.get(pivots.size() - 1);
            if (last.type() == pivot.type()) {
                if (pivot.type() == PivotType.HIGH && !pivot.price().isLessThan(last.price())
                        || pivot.type() == PivotType.LOW && !pivot.price().isGreaterThan(last.price())) {
                    pivots.set(pivots.size() - 1, pivot);
                    resultDirty = true;
                    pivotViewDirty = true;
                }
                return;
            }
            if (last.index() == pivot.index()) {
                // 不同长度的上涨和下跌平台可以在同一索引上形成相反类型的趋势，但不同时间线上会出现。如果叠加这些平台，就会形成一个零长度的波段，因此需要与同时更新路径中的平局规则相协调。
                final Pivot winner = reconcileSharedIndex(last, pivot);
                if (winner != last) {
                    pivots.set(pivots.size() - 1, winner);
                    resultDirty = true;
                    pivotViewDirty = true;
                }
                return;
            }
            if (pivot.index() < last.index()) {
                // 错开的高原可以确认一侧在已经合并的对面侧枢轴之后，包括在因果前缀的回退重建过程中。撤回后方的较新枢轴，吸收后来到达的枢轴，然后重新合并那些被撤回的枢轴，以便每个重放的观察结果都能保持合并后的序列在时间顺序上的有序性。
                final List<Pivot> displaced = new ArrayList<>();
                while (!pivots.isEmpty() && pivots.get(pivots.size() - 1).index() > pivot.index()) {
                    displaced.add(pivots.remove(pivots.size() - 1));
                }
                absorb(pivot);
                for (int i = displaced.size() - 1; i >= 0; i--) {
                    absorb(displaced.get(i));
                }
                return;
            }
            pivots.add(pivot);
            resultDirty = true;
            pivotViewDirty = true;
        }

        /**
         * 根据同时更新的分支规则，将同一索引上报告的两个相反类型的 pivots
         * 进行合并：如果有被跟踪的前身，则与该前身交替的方获胜；否则，高侧获胜，除非其价格低于低侧。
         */
        private Pivot reconcileSharedIndex(final Pivot first, final Pivot second) {
            final boolean preferHigh;
            if (pivots.size() >= 2) {
                preferHigh = pivots.get(pivots.size() - 2).type() == PivotType.LOW;
            } else {
                final Num highPrice = first.type() == PivotType.HIGH ? first.price() : second.price();
                final Num lowPrice = first.type() == PivotType.HIGH ? second.price() : first.price();
                preferHigh = !highPrice.isLessThan(lowPrice);
            }
            if (preferHigh) {
                return first.type() == PivotType.HIGH ? first : second;
            }
            return first.type() == PivotType.LOW ? first : second;
        }

        private List<SwingPivot> snapshotPivots() {
            if (pivots.isEmpty()) {
                return List.of();
            }
            final List<SwingPivot> snapshot = new ArrayList<>(pivots.size());
            for (final Pivot pivot : pivots) {
                snapshot.add(new SwingPivot(pivot.index(), pivot.price(),
                        pivot.type() == PivotType.HIGH ? SwingPivotType.HIGH : SwingPivotType.LOW));
            }
            return List.copyOf(snapshot);
        }

        /** 在合并的转折点构建不可改变的波段链 */
        private SwingDetectorResult snapshot() {
            if (pivots.size() < 2) {
                return SwingDetectorResult.fromPivots(snapshotPivots(), degree);
            }
            final List<ElliottSwing> swings = new ArrayList<>(pivots.size() - 1);
            for (int i = 1; i < pivots.size(); i++) {
                final Pivot previous = pivots.get(i - 1);
                final Pivot current = pivots.get(i);
                swings.add(
                        new ElliottSwing(previous.index(), current.index(), previous.price(), current.price(), degree));
            }
            return SwingDetectorResult.fromSwings(swings);
        }

        private void reset(final boolean rebuildIndicators) {
            pivots.clear();
            lastHighIndex = Integer.MIN_VALUE;
            lastLowIndex = Integer.MIN_VALUE;
            lastScannedIndex = Integer.MIN_VALUE;
            cachedResult = null;
            cachedPivots = List.of();
            resultDirty = true;
            pivotViewDirty = true;
            if (rebuildIndicators) {
                rebuildIndicators();
            }
        }

        /** 替换两个波段指标，以便重新构建其确认的波段状态。 */
        private void rebuildIndicators() {
            swingHigh = new RecentFractalSwingHighIndicator(new HighPriceIndicator(series), lookbackLength,
                    lookforwardLength, allowedEqualBars);
            swingLow = new RecentFractalSwingLowIndicator(new LowPriceIndicator(series), lookbackLength,
                    lookforwardLength, allowedEqualBars);
        }

        /**
         * 检测具有相同纪律的系列历史变化，这些变化是波段指标在内部应用的逻辑，因此过时的合并状态在突变后不会持续存在，因为这些突变会被波段指标本身丢弃。能够识别修订的系列变化仍然保持O(1)的时间复杂度。对于无法直接观察到
         * {@link Bar} 突变的遗留系列，当修订不可用时，会验证保留的 OHLC 快照。 每个查询都会重新扫描无法追踪的 K 线。已追踪的 K
         * 线会保留增量重放，通过数值验证窗口关闭的部分。
         *
         * <p>
         * 该检查仅读取 K 线，因此它运行在序列的短读范围内。 Legacy 系列在没有修改的情况下，总是会重新验证其保留的快照，包括刚刚读取这些 K
         * 线的重放，因为没有其他方式可以发布一个保留 K 线的就地突变。
         */
        private boolean seriesHistoryChanged() {
            return series.withReadLock(this::seriesHistoryChangedUnderReadLock);
        }

        private boolean seriesHistoryChangedUnderReadLock() {
            // 读取修订版本和系列边界，直到一个连贯的变更快照，然后验证在相同的修订版本下，开始索引是否仍然被读取。如果将这些操作视为单独的调用，那么两次读取之间的内部
            // replaceBar 看起来没有变化，而 observeSeries 则可以在不重新构建的情况下发布新的修订版本。
            // 默默地执行从被替换的 K 线计算出的 pivots。
            long sinceRevision = observedRevision;
            while (true) {
                BarSeriesChangeSnapshot snapshot;
                int currentBeginIndex;
                while (true) {
                    snapshot = series.getBarSeriesChangeSnapshot(sinceRevision);
                    currentBeginIndex = series.getBeginIndex();
                    final BarSeriesChangeSnapshot verify = series.getBarSeriesChangeSnapshot(snapshot.revision());
                    if (verify.revision() == snapshot.revision() && verify.endIndex() == snapshot.endIndex()
                            && verify.removedThroughIndex() == snapshot.removedThroughIndex()
                            && verify.maximumBarCount() == snapshot.maximumBarCount()) {
                        break;
                    }
                    sinceRevision = verify.revision();
                }
                final long currentRevision = snapshot.revision();
                final int currentEndIndex = snapshot.endIndex();
                final boolean revisionUnavailable = currentRevision < 0L || observedRevision < 0L;
                boolean changed = currentBeginIndex != observedBeginIndex
                        || (!revisionUnavailable && currentRevision != observedRevision)
                        || currentEndIndex < observedEndIndex;
                // 如果没有进行修订，就不会发布对保留的 K 线进行的就地修改，因此每个查询都会重新验证它已经读取过的快照。
                final boolean validateLegacySnapshots = revisionUnavailable;
                final boolean validateUntrackableSnapshots = !observedUntrackableBars.isEmpty();
                if (!changed && (validateLegacySnapshots || validateUntrackableSnapshots)) {
                    if (validateLegacySnapshots) {
                        changed = retainedBarsChanged(currentBeginIndex, Math.min(observedEndIndex, currentEndIndex));
                    }
                    if (!changed && validateUntrackableSnapshots) {
                        changed = untrackableBarsChanged(currentBeginIndex, currentEndIndex);
                    }
                }
                if (!changed && !series.isEmpty() && currentEndIndex == observedEndIndex) {
                    // 最后一根 K 线是实时形成的 K 线：需要仔细比较其最高价/最低价/收盘价的全貌。
                    try {
                        changed = !BarState.of(series.getLastBar()).sameAs(observedLastBar);
                    } catch (IndexOutOfBoundsException exception) {
                        final BarSeriesChangeSnapshot after = series.getBarSeriesChangeSnapshot(snapshot.revision());
                        if (after.revision() != snapshot.revision() || after.endIndex() != snapshot.endIndex()
                                || after.removedThroughIndex() != snapshot.removedThroughIndex()
                                || after.maximumBarCount() != snapshot.maximumBarCount()) {
                            sinceRevision = after.revision();
                            continue;
                        }
                        throw exception;
                    }
                }
                observeSeries(changed, snapshot, currentBeginIndex);
                return changed;
            }
        }

        /**
         * 将自定义 K 线与当前保留的窗口中的稀疏快照进行比较。 即使在序列的修改量为非负值时，这些 K 线也会被特意检查，因为任意的 Bar
         * 实现无法将它们的就地修改发布到 BaseBarSeries 中。
         */
        private boolean untrackableBarsChanged(final int fromIndex, final int toIndex) {
            for (final Map.Entry<Integer, BarState> entry : observedUntrackableBars.entrySet()) {
                final int index = entry.getKey();
                if (index < fromIndex || index > toIndex) {
                    continue;
                }
                final Bar bar = series.getBar(index);
                if (!isUntrackableBar(bar) || !entry.getValue().sameAs(BarState.of(bar))) {
                    return true;
                }
            }
            return false;
        }

        private boolean isUntrackableBar(final Bar bar) {
            return !(series instanceof BaseBarSeries)
                    || (bar.getClass() != BaseBar.class && bar.getClass() != BaseRealtimeBar.class);
        }

        /**
         * 将之前已观察到的保留 K 线的数据点与其当前保留窗口中的 OHLC
         * 快照进行比较。边界被限制为捕获窗口与当前保留窗口的重叠部分，因此头部的移除或截断永远不会使索引超出快照范围。
         */
        private boolean retainedBarsChanged(final int fromIndex, final int toIndex) {
            if (observedBars.isEmpty()) {
                return !series.isEmpty();
            }
            final long snapshotLast = (long) observedBarBaseIndex + observedBars.size() - 1L;
            final int begin = Math.max(fromIndex, observedBarBaseIndex);
            final int end = (int) Math.min((long) toIndex, snapshotLast);
            for (long index = begin; index <= (long) end; index++) {
                final int barIndex = (int) index;
                if (!observedBars.get(barIndex - observedBarBaseIndex).sameAs(BarState.of(series.getBar(barIndex)))) {
                    return true;
                }
            }
            return false;
        }

        /**
         * 重新捕获或扩展已验证的变更快照中的修订、保留窗口和值快照，因此发布的观察结果永远不能比其存储的边界更新。
         */
        private void observeSeries(final boolean refreshBarSnapshot, final BarSeriesChangeSnapshot snapshot,
                final int currentBeginIndex) {
            final int currentEndIndex = snapshot.endIndex();
            final long currentRevision = snapshot.revision();
            final int previousObservedEndIndex = observedEndIndex;
            final boolean enteringLegacySnapshots = currentRevision < 0L && observedRevision >= 0L;
            final boolean snapshotBarValues = currentRevision < 0L || observedRevision < 0L;
            observedRevision = currentRevision;
            observedBeginIndex = currentBeginIndex;
            observedEndIndex = currentEndIndex;
            observedLastBar = series.isEmpty() ? null : BarState.of(series.getLastBar());
            if (series.isEmpty()) {
                observedBarBaseIndex = currentBeginIndex;
                observedBars.clear();
                observedUntrackableBars.clear();
                return;
            }
            if (!snapshotBarValues) {
                observedBars.clear();
                if (refreshBarSnapshot) {
                    observedUntrackableBars.clear();
                    captureUntrackableBars(currentBeginIndex, currentEndIndex);
                } else {
                    observedUntrackableBars.entrySet()
                            .removeIf(entry -> entry.getKey() < currentBeginIndex || entry.getKey() > currentEndIndex);
                    captureUntrackableBars(Math.max((long) previousObservedEndIndex + 1L, currentBeginIndex),
                            currentEndIndex);
                }
            } else if (refreshBarSnapshot || enteringLegacySnapshots || series.isEmpty()) {
                observedBarBaseIndex = currentBeginIndex;
                observedBars.clear();
                observedUntrackableBars.clear();
                for (long index = currentBeginIndex; index <= (long) currentEndIndex; index++) {
                    observedBars.add(BarState.of(series.getBar((int) index)));
                }
            } else {
                for (long index = Math.max((long) previousObservedEndIndex + 1L,
                        currentBeginIndex); index <= (long) currentEndIndex; index++) {
                    observedBars.add(BarState.of(series.getBar((int) index)));
                }
            }
        }

        private void captureUntrackableBars(final long fromIndex, final int toIndex) {
            for (long index = fromIndex; index <= (long) toIndex; index++) {
                final Bar bar = series.getBar((int) index);
                if (isUntrackableBar(bar)) {
                    observedUntrackableBars.put((int) index, BarState.of(bar));
                }
            }
        }
    }

    private record SeriesKey(BarSeries series) {

        @Override
        public boolean equals(final Object other) {
            return this == other || other instanceof SeriesKey key && series == key.series;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(series);
        }
    }

    private enum PivotType {
        HIGH, LOW;

        private PivotType opposite() {
            return this == HIGH ? LOW : HIGH;
        }
    }

    private record Pivot(int index, Num price, PivotType type) {
    }

    /**
     * 保留的 K 线的最高价/最低价/收盘价快照。自定义 K 线实现可以在不发布系列修订的情况下进行更改，因此重新播放回退验证会精确比较它们的值。
     */
    private record BarState(Num high, Num low, Num close) {

        private static BarState of(final Bar bar) {
            return new BarState(bar.getHighPrice(), bar.getLowPrice(), bar.getClosePrice());
        }

        private boolean sameAs(final BarState other) {
            return other != null && sameValue(high, other.high) && sameValue(low, other.low)
                    && sameValue(close, other.close);
        }

        private static boolean sameValue(final Num left, final Num right) {
            if (left == right) {
                return true;
            }
            if (left == null || right == null) {
                return false;
            }
            if (Num.isNaNOrNull(left) && Num.isNaNOrNull(right)) {
                return true;
            }
            return left.equals(right);
        }
    }
}
