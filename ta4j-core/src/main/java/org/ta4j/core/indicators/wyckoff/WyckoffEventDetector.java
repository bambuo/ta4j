/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.wyckoff;

import static org.ta4j.core.num.NaN.NaN;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.num.Num;

/**
 * 利用结构和成交量信息来检测 Wyckoff 结构事件。
 *
 * <p>
 * 这是由 {@link WyckoffPhaseIndicator} 以及更高级别的进入点 {@link WyckoffCycleFacade} 和
 * {@link WyckoffCycleAnalysisRunner} 所使用的较低级别的构建模块。
 *
 * @since 0.22.3
 */
public final class WyckoffEventDetector {

    private final BarSeries series;
    private final ClosePriceIndicator closePriceIndicator;
    private final HighPriceIndicator highPriceIndicator;
    private final LowPriceIndicator lowPriceIndicator;
    private final Num retestTolerance;
    private final transient Map<Integer, Num> lowestLowCache;
    private final transient Map<Integer, Num> highestHighCache;
    private final transient RevisionBoundCache revisionBoundCache;

    /**
     * 为提供的序列创建一个检测器。
     *
     * @param series          正在分析的序列
     * @param retestTolerance 在检查重新测试时应用的容忍度，相对于交易区间的界限
     * @since 0.22.3
     */
    public WyckoffEventDetector(BarSeries series, Num retestTolerance) {
        this.series = Objects.requireNonNull(series, "series");
        this.closePriceIndicator = new ClosePriceIndicator(series);
        this.highPriceIndicator = new HighPriceIndicator(series);
        this.lowPriceIndicator = new LowPriceIndicator(series);
        this.retestTolerance = Objects.requireNonNull(retestTolerance, "retestTolerance");
        if (!Num.isFinite(this.retestTolerance)) {
            throw new IllegalArgumentException("retestTolerance must be a valid number");
        }
        this.lowestLowCache = new ConcurrentHashMap<>();
        this.highestHighCache = new ConcurrentHashMap<>();
        this.revisionBoundCache = new RevisionBoundCache(series);
    }

    /**
     * 使用提供的上下文来检测 {@code index} 的 Wyckoff 事件。
     *
     * @param index         评估指标
     * @param structure     指数的结构快照
     * @param volume        指数的成交量快照。
     * @param previousPhase 之前推断出的阶段（或 {@code null}）
     * @return 在索引处观察到的事件集合。
     * @since 0.22.3
     */
    public EnumSet<WyckoffEvent> detect(int index, WyckoffStructureTracker.StructureSnapshot structure,
            WyckoffVolumeProfile.VolumeSnapshot volume, WyckoffPhase previousPhase) {
        final EnumSet<WyckoffEvent> events = EnumSet.noneOf(WyckoffEvent.class);
        revisionBoundCache.reconcile(lowestLowCache, highestHighCache);
        if (structure == null || volume == null) {
            return events;
        }
        final Num closePrice = closePriceIndicator.getValue(index);
        if (!Num.isFinite(closePrice)) {
            return events;
        }
        final boolean hasRange = Num.isFinite(structure.rangeHigh()) && Num.isFinite(structure.rangeLow());
        final WyckoffCycleType priorCycle = previousPhase != null ? previousPhase.cycleType()
                : WyckoffCycleType.UNKNOWN;
        if (!hasRange && volume.climax()) {
            if (isNewExtremeLow(index)) {
                events.add(WyckoffEvent.SELLING_CLIMAX);
            }
            if (isNewExtremeHigh(index)) {
                events.add(WyckoffEvent.BUYING_CLIMAX);
            }
        }
        if (!hasRange) {
            return events;
        }
        if (volume.climax() && isNear(structure.rangeLow(), closePrice)
                && priorCycle != WyckoffCycleType.DISTRIBUTION) {
            events.add(WyckoffEvent.SELLING_CLIMAX);
        }
        if (volume.climax() && isNear(structure.rangeHigh(), closePrice)
                && priorCycle != WyckoffCycleType.ACCUMULATION) {
            events.add(WyckoffEvent.BUYING_CLIMAX);
        }
        if (structure.inRange() && volume.climax()) {
            if (closePrice.isLessThan(structure.rangeLow()
                    .plus(structure.rangeHigh().minus(structure.rangeLow()).multipliedBy(retestTolerance)))) {
                events.add(WyckoffEvent.PRELIMINARY_SUPPORT);
            }
            if (closePrice.isGreaterThan(structure.rangeHigh()
                    .minus(structure.rangeHigh().minus(structure.rangeLow()).multipliedBy(retestTolerance)))) {
                events.add(WyckoffEvent.PRELIMINARY_SUPPLY);
            }
        }
        if (structure.brokeAboveRange()) {
            events.add(WyckoffEvent.RANGE_BREAKOUT);
            if (volume.climax()) {
                if (priorCycle == WyckoffCycleType.ACCUMULATION) {
                    events.add(WyckoffEvent.SIGN_OF_STRENGTH);
                } else {
                    events.add(WyckoffEvent.BUYING_CLIMAX);
                }
            }
        }
        if (structure.brokeBelowRange()) {
            events.add(WyckoffEvent.RANGE_BREAKDOWN);
            if (volume.climax()) {
                if (priorCycle == WyckoffCycleType.ACCUMULATION || priorCycle == WyckoffCycleType.UNKNOWN) {
                    events.add(WyckoffEvent.SPRING);
                }
            }
        }
        if (isNear(structure.rangeLow(), closePrice) && volume.dryUp()) {
            events.add(WyckoffEvent.LAST_POINT_OF_SUPPORT);
        }
        if (isNear(structure.rangeHigh(), closePrice) && volume.dryUp()) {
            events.add(WyckoffEvent.LAST_POINT_OF_SUPPLY);
        }
        if (structure.inRange() && !volume.climax() && !volume.dryUp()) {
            events.add(WyckoffEvent.SECONDARY_TEST);
        }
        if (structure.brokeAboveRange() && !volume.climax()) {
            events.add(WyckoffEvent.UPTHRUST);
        }
        if (structure.brokeAboveRange() && volume.dryUp()) {
            events.add(WyckoffEvent.UPTHRUST_AFTER_DISTRIBUTION);
        }
        return events;
    }

    /**
     * 返回是否接近
     */
    private boolean isNear(Num anchor, Num value) {
        if (!Num.isFinite(anchor) || !Num.isFinite(value)) {
            return false;
        }
        final Num distance = anchor.minus(value).abs();
        final Num allowance = anchor.multipliedBy(retestTolerance);
        return distance.isLessThan(allowance);
    }

    /**
     * 显示是否出现新的极端低点。
     */
    private boolean isNewExtremeLow(int index) {
        final Num currentLow = lowPriceIndicator.getValue(index);
        if (!Num.isFinite(currentLow)) {
            return false;
        }
        if (index <= series.getBeginIndex()) {
            lowestLowCache.put(index, currentLow);
            return true;
        }
        final Num priorLowest = lowestLowUpTo(index - 1);
        final boolean isNewLow = !Num.isFinite(priorLowest) || currentLow.isLessThan(priorLowest);
        lowestLowCache.put(index, isNewLow ? currentLow : priorLowest);
        return isNewLow;
    }

    /**
     * 判断是否存在新的极端高点
     */
    private boolean isNewExtremeHigh(int index) {
        final Num currentHigh = highPriceIndicator.getValue(index);
        if (!Num.isFinite(currentHigh)) {
            return false;
        }
        if (index <= series.getBeginIndex()) {
            highestHighCache.put(index, currentHigh);
            return true;
        }
        final Num priorHighest = highestHighUpTo(index - 1);
        final boolean isNewHigh = !Num.isFinite(priorHighest) || currentHigh.isGreaterThan(priorHighest);
        highestHighCache.put(index, isNewHigh ? currentHigh : priorHighest);
        return isNewHigh;
    }

    /**
     * 实施最低低点。
     */
    private Num lowestLowUpTo(int index) {
        if (index < series.getBeginIndex()) {
            return NaN;
        }
        final Num cached = lowestLowCache.get(index);
        if (cached != null) {
            return cached;
        }
        int begin = series.getBeginIndex();
        int anchor = index - 1;
        while (anchor >= begin && !lowestLowCache.containsKey(anchor)) {
            anchor--;
        }
        Num running = anchor >= begin ? lowestLowCache.get(anchor) : NaN;
        int start = Math.max(begin, anchor + 1);
        for (int i = start; i <= index; i++) {
            Num candidate = lowPriceIndicator.getValue(i);
            if (!Num.isFinite(running)) {
                running = !Num.isFinite(candidate) ? NaN : candidate;
            } else if (Num.isFinite(candidate) && candidate.isLessThan(running)) {
                running = candidate;
            }
            lowestLowCache.put(i, running);
        }
        return lowestLowCache.get(index);
    }

    /**
     * 实现最高高点。
     */
    private Num highestHighUpTo(int index) {
        if (index < series.getBeginIndex()) {
            return NaN;
        }
        final Num cached = highestHighCache.get(index);
        if (cached != null) {
            return cached;
        }
        int begin = series.getBeginIndex();
        int anchor = index - 1;
        while (anchor >= begin && !highestHighCache.containsKey(anchor)) {
            anchor--;
        }
        Num running = anchor >= begin ? highestHighCache.get(anchor) : NaN;
        int start = Math.max(begin, anchor + 1);
        for (int i = start; i <= index; i++) {
            Num candidate = highPriceIndicator.getValue(i);
            if (!Num.isFinite(running)) {
                running = !Num.isFinite(candidate) ? NaN : candidate;
            } else if (Num.isFinite(candidate) && candidate.isGreaterThan(running)) {
                running = candidate;
            }
            highestHighCache.put(i, running);
        }
        return highestHighCache.get(index);
    }

}
