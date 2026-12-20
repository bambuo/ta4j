/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Bar;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.IntFunction;
import java.util.function.Predicate;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 这是一种波段拐点指标的基类，能够同时显示波段值和已确认的波段索引。
 * <p>
 * 子类通过 {@link #detectLatestSwingIndex(int)}
 * 实现波段检测逻辑。这个基类负责缓存波段指数，清除不再属于系列窗口的索引，并通过 {@link Indicator} API 提供对波段拐点值的访问。
 * 无修订的系列在缓存查询前后以及扫描过程中，不会锁定系列数据，从而能够验证已消耗并保留的 K 线值。
 * 当数据不匹配时，会清除跟踪器及其缓存的源图表，然后进行重新加载；具有修订意识的历史记录检查则保持恒定。
 * 查询会不断重试，直到历史数据结果一致；持续的突变可能会阻止完成。 每个无修订的历史数据对比在保留的 K 线上呈线性分布。
 * 基于检测器的首次扫描或重放扫描可以对每个被扫描的索引进行一次此类比较，这除了增加了检测器算法的成本外，还提供了二次方级的验证工作。
 *
 * @since 0.20
 */
public abstract class AbstractRecentSwingIndicator extends CachedIndicator<Num> implements RecentSwingIndicator {

    private static final Indicator<?>[] NO_ADDITIONAL_SOURCES = new Indicator<?>[0];

    private final Indicator<Num> priceIndicator;
    private final transient SwingPointTracker swingPoints;
    private final transient int unstableBars;

    /**
     * 创建了一个仅使用其价格数据源的波段指标。
     *
     * @param priceIndicator 用于获取波段值的价格指标。
     * @param unstableBars   不稳定 K 线的数量
     */
    protected AbstractRecentSwingIndicator(Indicator<Num> priceIndicator, int unstableBars) {
        this(priceIndicator, unstableBars, NO_ADDITIONAL_SOURCES);
    }

    /**
     * 构造方法。
     *
     * @param priceIndicator   用于获取波段值的价格指标。
     * @param unstableBars     不稳定 K 线的数量
     * @param sourceIndicators 用于识别波动的额外直接来源
     */
    protected AbstractRecentSwingIndicator(Indicator<Num> priceIndicator, int unstableBars,
            Indicator<?>... sourceIndicators) {
        super(priceIndicator, sourceIndicators);
        this.priceIndicator = Objects.requireNonNull(priceIndicator, "priceIndicator cannot be null");
        this.unstableBars = Math.max(0, unstableBars);
        final BarSeries series = Objects.requireNonNull(priceIndicator.getBarSeries(),
                "priceIndicator.getBarSeries() cannot be null");
        this.swingPoints = new SwingPointTracker(this::detectLatestSwingIndex, series);
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * 即使在外部缓存命中的情况下，也能验证跟踪器，并在获取波段值后再次验证已使用的历史数据。
     *
     * @since 0.25.1
     */
    @Override
    public Num getValue(int index) {
        final BarSeries series = getBarSeries();
        final TransientScope scope = enterTransientScope();
        final boolean outerTainted = scope.tainted;
        scope.tainted = false;
        try {
            for (int attempt = 0;; attempt++) {
                if (seriesChangeRetriesExhausted(attempt)) {
                    return NaN;
                }
                final HistorySnapshot before = series
                        .withReadLock(() -> HistorySnapshot.capture(series, series.getEndIndex()));
                swingPoints.getLatestSwingIndex(index);
                final Num value = super.getValue(index);
                if (scope.tainted) {
                    return NaN;
                }
                if (series.withReadLock(() -> before.matches(series))) {
                    return value;
                }
            }
        } finally {
            scope.tainted = outerTainted || scope.tainted;
            exitTransientScope(scope);
        }
    }

    @Override
    public final int getLatestSwingIndex(int index) {
        return swingPoints.getLatestSwingIndex(index);
    }

    @Override
    public final int getLatestSwingConfirmationIndex(int index) {
        return swingPoints.getLatestSwingConfirmationIndex(index);
    }

    @Override
    public final List<Integer> getSwingPointIndexesUpTo(int index) {
        return swingPoints.getSwingPointIndexes(Integer.MIN_VALUE, index);
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * 仅复制请求的波动：边界通过二分搜索法确定，因此成本取决于返回的波动数量，而不是历史数据的长度。
     *
     * @since 0.31.2
     */
    @Override
    public final List<Integer> getSwingPointIndexesBetween(int fromIndex, int index) {
        return swingPoints.getSwingPointIndexes(fromIndex, index);
    }

    @Override
    public final List<Integer> getSwingPointIndexes() {
        final BarSeries series = getBarSeries();
        return swingPoints.getSwingPointIndexes(Integer.MIN_VALUE, series.getEndIndex());
    }

    /**
     * 当前线程是否持有 Swing-point 跟踪器。
     *
     * <p>
     * 用于锁序回归验证的包级私有数据。
     *
     * @return {@code true} 当跟踪器监控由当前线程持有时
     */
    final boolean holdsSwingPointTrackerMonitor() {
        return Thread.holdsLock(swingPoints);
    }

    @Override
    public Indicator<Num> getPriceIndicator() {
        return priceIndicator;
    }

    @Override
    public int getCountOfUnstableBars() {
        return unstableBars;
    }

    @Override
    protected Num calculate(int index) {
        final BarSeries series = getBarSeries();
        final int beginIndex = series.getBeginIndex();
        final int endIndex = series.getEndIndex();
        if (index < beginIndex || index > endIndex) {
            return NaN;
        }
        final int swingIndex = getLatestSwingIndex(index);
        if (isResultTransient()) {
            return NaN;
        }
        if (swingIndex < beginIndex) {
            return NaN;
        }
        final Num swingValue = priceIndicator.getValue(swingIndex);
        return Num.isNaNOrNull(swingValue) ? NaN : swingValue;
    }

    /**
     * 返回可以使用截至给定索引的数据进行评估的最新确认的波段拐点索引。
     *
     * @param index 当前评估指数
     * @return 最新的确认波段指数（单调递增，从不超过当前 {@code index}），或者如果尚未确认波段，则使用
     *         {@code -1}。一旦在给定窗口内确认了波段，实现不应向后移动；当子类需要使旧的波段无效时，使用
     *         {@link #purgeOnNegativeDetection()}。
     */
    protected abstract int detectLatestSwingIndex(int index);

    /**
     * 是否应该清除之前已确认的波动，以进行负向波动检测（{@code -1}）。那些使旧有的波动无效的小类（例如，当平台超过允许范围时）可以覆盖默认设置，返回
     * {@code true}。默认值为 {@code false}，因此负向检测会直接跳过添加波动的步骤。
     *
     * @return 如果检测到负数，则应将已记录的波动清除，{@code true} 表示应清除这些波动。
     */
    protected boolean purgeOnNegativeDetection() {
        return false;
    }

    private final class SwingPointTracker {
        private final IntFunction<Integer> swingIndexDetector;
        private final BarSeries series;
        private final List<ConfirmedSwing> confirmedSwings = new ArrayList<>();
        private int lastScannedIndex = Integer.MIN_VALUE;
        private long observedRevision;
        private int observedEndIndex;
        private int observedBeginIndex;
        private Bar observedLastBar;
        private HistorySnapshot observedHistory;
        private boolean sourceInvalidationPending;
        private boolean resetAfterTransientRead;

        private SwingPointTracker(IntFunction<Integer> swingIndexDetector, BarSeries series) {
            this.swingIndexDetector = Objects.requireNonNull(swingIndexDetector, "swingIndexDetector cannot be null");
            this.series = Objects.requireNonNull(series, "series cannot be null");
            this.observedRevision = series.getBarHistoryRevision();
            this.observedEndIndex = series.getEndIndex();
            this.observedBeginIndex = series.getBeginIndex();
            this.observedLastBar = observedRevision < 0L && !series.isEmpty() ? series.getLastBar() : null;
        }

        private int getLatestSwingIndex(int index) {
            for (int attempt = 0; retryScan(attempt); attempt++) {
                synchronized (this) {
                    if (!ensureScanned(index)) {
                        final ConfirmedSwing latest = latestSwingAvailableAt(index);
                        return latest == null ? -1 : latest.swingIndex();
                    }
                }
                invalidateCacheAfterHistoryReset(true);
            }
            return -1;
        }

        private int getLatestSwingConfirmationIndex(int index) {
            for (int attempt = 0; retryScan(attempt); attempt++) {
                synchronized (this) {
                    if (!ensureScanned(index)) {
                        final ConfirmedSwing latest = latestSwingAvailableAt(index);
                        return latest == null ? -1 : latest.confirmationIndex();
                    }
                }
                invalidateCacheAfterHistoryReset(true);
            }
            return -1;
        }

        private List<Integer> getSwingPointIndexes(int fromIndex, int index) {
            for (int attempt = 0; retryScan(attempt); attempt++) {
                synchronized (this) {
                    if (!ensureScanned(index)) {
                        return swingIndexesBetween(fromIndex, index);
                    }
                }
                invalidateCacheAfterHistoryReset(true);
            }
            return List.of();
        }

        /**
         * 摆动指标按扫描顺序逐个添加，并且仅从两端移除，因此它们的摆动索引和确认索引都会上升。
         */
        private List<Integer> swingIndexesBetween(int fromIndex, int index) {
            final int end = firstSwingWhere(swing -> swing.confirmationIndex() > index);
            final int start = firstSwingWhere(swing -> swing.swingIndex() >= fromIndex);
            if (start >= end) {
                return List.of();
            }
            final List<Integer> swingIndexes = new ArrayList<>(end - start);
            for (int i = start; i < end; i++) {
                swingIndexes.add(confirmedSwings.get(i).swingIndex());
            }
            return Collections.unmodifiableList(swingIndexes);
        }

        /**
         * 满足某一条件的第一个波段的位置；一旦该条件成立，该条件将在所有后续波段中持续成立；如果没有波段满足该条件，则为其大小。
         */
        private int firstSwingWhere(Predicate<ConfirmedSwing> condition) {
            int low = 0;
            int high = confirmedSwings.size();
            while (low < high) {
                final int middle = (low + high) >>> 1;
                if (condition.test(confirmedSwings.get(middle))) {
                    high = middle;
                } else {
                    low = middle + 1;
                }
            }
            return low;
        }

        /**
         * 在历史数据发生变化之前读取的临时值不会被重新尝试：一个放弃改变历史的检测器只会再次放弃。
         */
        private boolean retryScan(int attempt) {
            final boolean transientReset;
            synchronized (this) {
                transientReset = resetAfterTransientRead;
                resetAfterTransientRead = false;
            }
            if (transientReset) {
                markResultTransient();
                return false;
            }
            return !seriesChangeRetriesExhausted(attempt);
        }

        /**
         * 仅在释放此跟踪器监视器后，才会使外部缓存无效。在查询此跟踪器之前，缓存计算会获取外部缓存锁。
         *
         * @param historyReset 是否因历史变更而重置跟踪器
         */
        private void invalidateCacheAfterHistoryReset(boolean historyReset) {
            if (historyReset) {
                if (series.getBarHistoryRevision() < 0L) {
                    AbstractRecentSwingIndicator.this.invalidateCacheIncludingDependencies();
                } else {
                    AbstractRecentSwingIndicator.this.invalidateCache();
                }
                synchronized (this) {
                    sourceInvalidationPending = false;
                }
            }
        }

        private ConfirmedSwing latestSwingAvailableAt(int index) {
            for (int i = confirmedSwings.size() - 1; i >= 0; i--) {
                final ConfirmedSwing candidate = confirmedSwings.get(i);
                if (candidate.confirmationIndex() <= index) {
                    return candidate;
                }
            }
            return null;
        }

        private boolean ensureScanned(int index) {
            if (sourceInvalidationPending || resetIfHistoryChanged()) {
                sourceInvalidationPending = true;
                return true;
            }
            final int beginIndex = series.getBeginIndex();
            final int endIndex = series.getEndIndex();
            purgeOutOfRange(beginIndex);
            if (index < beginIndex || beginIndex > endIndex) {
                return false;
            }
            final int targetIndex = Math.min(index, endIndex);
            if (lastScannedIndex < beginIndex - 1) {
                lastScannedIndex = beginIndex - 1;
            }
            if (targetIndex <= lastScannedIndex) {
                return false;
            }
            if (series.getBarHistoryRevision() < 0L && observedHistory != null
                    && targetIndex > observedHistory.endIndex()) {
                // 公共价格源阅读器可能在追踪器观察到这些新 K 线之前就已经缓存了它们。在消耗扩展功能之前，请清除这些源，同时保留来自未更改前缀的确认过期的 K
                // 线。请先固定值，这样在无效化过程中的任何更改都将在下一次迭代时引起正常的完全重置。
                observedHistory = series.withReadLock(() -> HistorySnapshot.capture(series, series.getEndIndex()));
                sourceInvalidationPending = true;
                return true;
            }
            final HistorySnapshot before = series.withReadLock(() -> HistorySnapshot.capture(series, endIndex));
            final long firstIndex = Math.max((long) beginIndex, (long) lastScannedIndex + 1L);
            int scannedThrough = targetIndex;
            boolean transientRead = false;
            for (long currentIndex = firstIndex; currentIndex <= targetIndex; currentIndex++) {
                final int currentBarIndex = (int) currentIndex;
                final int swingIndex;
                try {
                    swingIndex = readNonTransient(swingIndexDetector, currentBarIndex);
                } catch (TransientValueException unavailable) {
                    scannedThrough = currentBarIndex - 1;
                    transientRead = true;
                    break;
                }
                if (swingIndex < 0) {
                    if (purgeOnNegativeDetection()) {
                        confirmedSwings.clear();
                    }
                    continue;
                }
                final boolean validSwing = swingIndex >= beginIndex && swingIndex <= currentBarIndex;
                if (!validSwing) {
                    continue;
                }
                while (!confirmedSwings.isEmpty()
                        && confirmedSwings.get(confirmedSwings.size() - 1).swingIndex() > swingIndex) {
                    confirmedSwings.remove(confirmedSwings.size() - 1);
                }
                if (confirmedSwings.isEmpty()
                        || swingIndex > confirmedSwings.get(confirmedSwings.size() - 1).swingIndex()) {
                    confirmedSwings.add(new ConfirmedSwing(swingIndex, currentBarIndex));
                }
            }
            if (!series.withReadLock(() -> before.matches(series))) {
                confirmedSwings.clear();
                lastScannedIndex = Integer.MIN_VALUE;
                observedHistory = null;
                sourceInvalidationPending = true;
                resetAfterTransientRead = transientRead;
                return true;
            }
            lastScannedIndex = scannedThrough;
            observedEndIndex = before.endIndex();
            observedBeginIndex = before.beginIndex();
            observedRevision = before.revision();
            observedLastBar = before.lastBar();
            observedHistory = before;
            return false;
        }

        private boolean resetIfHistoryChanged() {
            return series.withReadLock(this::resetIfHistoryChangedUnderReadLock);
        }

        private boolean resetIfHistoryChangedUnderReadLock() {
            final long currentRevision = series.getBarHistoryRevision();
            final int currentBeginIndex = series.getBeginIndex();
            final int currentEndIndex = series.getEndIndex();
            final Bar currentLastBar = currentRevision < 0L && !series.isEmpty() ? series.getLastBar() : null;
            final boolean trackedRevisionChanged = currentRevision >= 0L && observedRevision >= 0L
                    && currentRevision != observedRevision;
            final boolean fallbackHistoryChanged = currentRevision < 0L && (currentEndIndex < observedEndIndex
                    || currentEndIndex == observedEndIndex && currentLastBar != observedLastBar
                    || observedHistory != null && !observedHistory.retainedValuesMatch(series));
            final boolean retainedRangeChanged = currentBeginIndex != observedBeginIndex;
            final boolean revisionSupportChanged = (currentRevision < 0L) != (observedRevision < 0L);
            if (!trackedRevisionChanged && !fallbackHistoryChanged && !retainedRangeChanged
                    && !revisionSupportChanged) {
                observedRevision = currentRevision;
                observedBeginIndex = currentBeginIndex;
                observedEndIndex = currentEndIndex;
                observedLastBar = currentLastBar;
                return false;
            }
            confirmedSwings.clear();
            lastScannedIndex = Integer.MIN_VALUE;
            observedHistory = null;
            observedRevision = currentRevision;
            observedBeginIndex = currentBeginIndex;
            observedEndIndex = currentEndIndex;
            observedLastBar = currentLastBar;
            return true;
        }

        private void purgeOutOfRange(int beginIndex) {
            if (confirmedSwings.isEmpty()) {
                return;
            }
            int firstRetained = 0;
            while (firstRetained < confirmedSwings.size()
                    && confirmedSwings.get(firstRetained).swingIndex() < beginIndex) {
                firstRetained++;
            }
            if (firstRetained > 0) {
                confirmedSwings.subList(0, firstRetained).clear();
            }
        }
    }

    /**
     * 仅包含 K 线的观察结果；具有修订意识的序列从不分配价值快照。
     */
    private record HistorySnapshot(long revision, int beginIndex, int endIndex, Bar lastBar, List<BarState> bars) {
        private static HistorySnapshot capture(BarSeries series, int targetIndex) {
            final long revision = series.getBarHistoryRevision();
            final int begin = series.getBeginIndex();
            final int end = series.getEndIndex();
            final List<BarState> bars = revision < 0L ? new ArrayList<>() : List.of();
            if (revision < 0L && !series.isEmpty()) {
                for (long i = begin; i <= Math.min(targetIndex, end); i++) {
                    bars.add(BarState.capture(series.getBar((int) i)));
                }
            }
            return new HistorySnapshot(revision, begin, end,
                    revision < 0L && !series.isEmpty() ? series.getLastBar() : null, bars);
        }

        private boolean matches(BarSeries series) {
            return revision == series.getBarHistoryRevision() && beginIndex == series.getBeginIndex()
                    && endIndex == series.getEndIndex() && retainedValuesMatch(series);
        }

        private boolean retainedValuesMatch(BarSeries series) {
            if (revision >= 0L) {
                return true;
            }
            final long last = Math.min((long) beginIndex + bars.size() - 1L, series.getEndIndex());
            for (long i = Math.max(beginIndex, series.getBeginIndex()); i <= last; i++) {
                if (!bars.get((int) (i - beginIndex)).equals(BarState.capture(series.getBar((int) i)))) {
                    return false;
                }
            }
            return true;
        }
    }

    private record BarState(Num open, Num high, Num low, Num close, Num volume, Num amount, long trades,
            Duration period, Instant begin, Instant end) {
        private static BarState capture(Bar bar) {
            return new BarState(bar.getOpenPrice(), bar.getHighPrice(), bar.getLowPrice(), bar.getClosePrice(),
                    bar.getVolume(), bar.getAmount(), bar.getTrades(), bar.getTimePeriod(), bar.getBeginTime(),
                    bar.getEndTime());
        }
    }

    private record ConfirmedSwing(int swingIndex, int confirmationIndex) {
    }
}
