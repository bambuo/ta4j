/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.wyckoff;

import static org.ta4j.core.num.NaN.NaN;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.RecentFractalSwingHighIndicator;
import org.ta4j.core.indicators.RecentFractalSwingLowIndicator;
import org.ta4j.core.indicators.RecentSwingIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.num.Num;

/**
 * 通过最近的波段高点与低点来追踪交易区间结构。
 *
 * <p>
 * 这是由 {@link WyckoffPhaseIndicator} 以及更高级别的进入点 {@link WyckoffCycleFacade} 和
 * {@link WyckoffCycleAnalysisRunner} 所使用的较低级别的构建模块。
 *
 * @since 0.22.3
 */
public final class WyckoffStructureTracker {

    private final BarSeries series;
    private final RecentSwingIndicator swingHighIndicator;
    private final RecentSwingIndicator swingLowIndicator;
    private final HighPriceIndicator highPriceIndicator;
    private final LowPriceIndicator lowPriceIndicator;
    private final ClosePriceIndicator closePriceIndicator;
    private final Num breakoutTolerance;
    private final transient Map<Integer, StructureSnapshot> snapshotCache;
    private final transient RevisionBoundCache revisionBoundCache;

    /**
     * 创建一个追踪器，该追踪器从波段拐点中提取交易范围信息。
     *
     * @param series             需要分析的 K 线序列
     * @param precedingSwingBars 在趋势反转之前所需的较低 K 线
     * @param followingSwingBars 在波动之后需要更低的 K 线
     * @param allowedEqualBars   在确认波段时允许的相等 K 线数量。
     * @param breakoutTolerance  在分类突破时，根据区间范围应用相应的容忍度。
     * @since 0.22.3
     */
    public WyckoffStructureTracker(BarSeries series, int precedingSwingBars, int followingSwingBars,
            int allowedEqualBars, Num breakoutTolerance) {
        this.series = Objects.requireNonNull(series, "series");
        this.highPriceIndicator = new HighPriceIndicator(series);
        this.lowPriceIndicator = new LowPriceIndicator(series);
        this.swingHighIndicator = new RecentFractalSwingHighIndicator(highPriceIndicator, precedingSwingBars,
                followingSwingBars, allowedEqualBars);
        this.swingLowIndicator = new RecentFractalSwingLowIndicator(lowPriceIndicator, precedingSwingBars,
                followingSwingBars, allowedEqualBars);
        this.closePriceIndicator = new ClosePriceIndicator(series);
        this.breakoutTolerance = Objects.requireNonNull(breakoutTolerance, "breakoutTolerance");
        if (!Num.isFinite(this.breakoutTolerance)) {
            throw new IllegalArgumentException("breakoutTolerance must be a valid number");
        }
        this.snapshotCache = new ConcurrentHashMap<>();
        this.revisionBoundCache = new RevisionBoundCache(series);
    }

    /**
     * 返回当前的结构快照。
     *
     * <p>
     * 被跟踪的范围呈单调非收缩性：一旦观察到极端情况，后续的快照可能会扩大范围，但不会缩小。
     *
     * @param index 需要检查的 K 线索引
     * @return 不可变结构快照
     * @since 0.22.3
     */
    public StructureSnapshot snapshot(int index) {
        if (index < series.getBeginIndex() || index > series.getEndIndex()) {
            return StructureSnapshot.empty();
        }
        revisionBoundCache.reconcile(snapshotCache);
        final StructureSnapshot cached = snapshotCache.get(index);
        if (cached != null) {
            return cached;
        }
        final int beginIndex = series.getBeginIndex();
        int computeFrom = index;
        while (computeFrom > beginIndex && !snapshotCache.containsKey(computeFrom - 1)) {
            computeFrom--;
        }
        StructureSnapshot previous = computeFrom > beginIndex ? snapshotCache.get(computeFrom - 1)
                : StructureSnapshot.empty();
        for (int i = Math.max(beginIndex, computeFrom); i <= index; i++) {
            previous = computeSnapshot(i, previous);
            snapshotCache.put(i, previous);
        }
        return snapshotCache.get(index);
    }

    /**
     * 计算快照。
     */
    private StructureSnapshot computeSnapshot(int index, StructureSnapshot previous) {
        final Num close = closePriceIndicator.getValue(index);
        if (!Num.isFinite(close)) {
            return StructureSnapshot.empty();
        }
        final int latestHighIndex = swingHighIndicator.getLatestSwingIndex(index);
        final int latestLowIndex = swingLowIndicator.getLatestSwingIndex(index);
        Num rangeHigh = latestHighIndex >= 0 ? highPriceIndicator.getValue(latestHighIndex) : NaN;
        Num rangeLow = latestLowIndex >= 0 ? lowPriceIndicator.getValue(latestLowIndex) : NaN;
        int rangeHighIndex = latestHighIndex;
        int rangeLowIndex = latestLowIndex;

        if (previous != null && Num.isFinite(previous.rangeHigh())) {
            if (!Num.isFinite(rangeHigh) || previous.rangeHigh().isGreaterThan(rangeHigh)) {
                rangeHigh = previous.rangeHigh();
                rangeHighIndex = previous.rangeHighIndex();
            }
        }
        if (previous != null && Num.isFinite(previous.rangeLow())) {
            if (!Num.isFinite(rangeLow) || previous.rangeLow().isLessThan(rangeLow)) {
                rangeLow = previous.rangeLow();
                rangeLowIndex = previous.rangeLowIndex();
            }
        }

        final boolean hasRange = Num.isFinite(rangeHigh) && Num.isFinite(rangeLow);
        final boolean inRange = hasRange && !close.isGreaterThan(rangeHigh) && !close.isLessThan(rangeLow);
        final Num tolerance = hasRange ? rangeHigh.minus(rangeLow).multipliedBy(breakoutTolerance) : NaN;
        final Num breakoutAboveThreshold = hasRange ? rangeHigh.plus(tolerance) : NaN;
        final Num breakoutBelowThreshold = hasRange ? rangeLow.minus(tolerance) : NaN;
        final boolean brokeAbove = hasRange && Num.isFinite(breakoutAboveThreshold)
                && close.isGreaterThan(breakoutAboveThreshold);
        final boolean brokeBelow = hasRange && Num.isFinite(breakoutBelowThreshold)
                && close.isLessThan(breakoutBelowThreshold);
        return new StructureSnapshot(rangeLow, rangeHigh, rangeLowIndex, rangeHighIndex, close, inRange, brokeAbove,
                brokeBelow);
    }

    /**
     * 指定 K 线处交易结构的不可变视图。
     *
     * @param rangeLow        当前交易区间下限（如果无法获取，则使用 NaN 表示）
     * @param rangeHigh       当前交易区间最高价（如果不可用，则使用 NaN）
     * @param rangeLowIndex   定义区间的波段低点索引
     * @param rangeHighIndex  定义区间的波段高点索引
     * @param closePrice      {@code index} 时的收盘价
     * @param inRange         收盘价是否处于交易范围内
     * @param brokeAboveRange 如果收盘价突破了历史最高价，则设置为 {@code true}。
     * @param brokeBelowRange {@code true} 如果收盘价跌至区间低点以下
     * @since 0.22.3
     */
    public record StructureSnapshot(Num rangeLow, Num rangeHigh, int rangeLowIndex, int rangeHighIndex, Num closePrice,
            boolean inRange, boolean brokeAboveRange, boolean brokeBelowRange) {

        /**
         * 实现为空。
         */
        private static StructureSnapshot empty() {
            return new StructureSnapshot(NaN, NaN, -1, -1, NaN, false, false, false);
        }
    }

}
