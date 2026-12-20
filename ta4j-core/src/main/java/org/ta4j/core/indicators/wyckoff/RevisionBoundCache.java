/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.wyckoff;

import java.util.Map;
import java.util.Objects;

import org.ta4j.core.BarSeries;

/**
 * 将索引键定的指标缓存绑定到 {@link BarSeries} 修订日志中。
 *
 * <p>
 * 通过绝对 K 线索引缓存的指标值，在任何改变或移动 K 线的操作（如历史替换、移除或滚动窗口到期）后都会变得过时。在每次
 * {@link #reconcile(Map[])}
 * 调用中，都会将当前的变化快照与最后观察到的快照进行比较；过期的条目将从提供的缓存中清除，以便调用者在需要时重新计算它们。
 *
 * @since 0.24.2
 */
final class RevisionBoundCache {

    private final BarSeries series;
    private BarSeries.BarSeriesChangeSnapshot observed;

    /**
     * 为提供的序列创建了一个协调器。
     *
     * @param series 基础 K 线序列，不能为空
     */
    RevisionBoundCache(BarSeries series) {
        this.series = Objects.requireNonNull(series, "series");
    }

    /**
     * 在序列的修订、保留的窗口或容量自上次观测后发生变化时，从提供的缓存中清除过期的条目。
     *
     * @param caches 需要协调的索引键缓存
     * @return 当至少有一个条目被移除时，{@code true}
     */
    @SafeVarargs
    final synchronized boolean reconcile(Map<Integer, ?>... caches) {
        return reconcileLocked(null, caches);
    }

    /**
     * 将 {@code windowCaches} 与 {@link #reconcile(Map[])} 进行合并，而
     * {@code retainedCache} 则类似于递归指标的主缓存：在窗口起点前移期间，它保留在保留索引处的条目，并仅删除那些低于新头部的条目，
     * thus 辅助状态与在上涨过程中仍然有效的指标值保持一致。
     *
     * @param retainedCache 与保留的指标值一致的索引缓存
     * @param windowCaches  与保留窗口绑定的索引缓存
     * @return 当至少有一个条目被移除时，{@code true}
     */
    @SafeVarargs
    final synchronized boolean reconcileRetaining(Map<Integer, ?> retainedCache, Map<Integer, ?>... windowCaches) {
        return reconcileLocked(retainedCache, windowCaches);
    }

    private boolean reconcileLocked(Map<Integer, ?> retainedCache, Map<Integer, ?>[] windowCaches) {
        final BarSeries.BarSeriesChangeSnapshot snapshot = series
                .getBarSeriesChangeSnapshot(observed == null ? -1L : observed.revision());
        if (observed != null && sameSeriesState(snapshot, observed)) {
            return false;
        }
        boolean evicted = false;
        final int invalidateFrom = snapshot.earliestChangedIndex();
        if (observed != null && snapshot.removedThroughIndex() != observed.removedThroughIndex()) {
            // 被移除的 K 线会使每个与窗口相关的条目失效。
            for (Map<Integer, ?> cache : windowCaches) {
                evicted |= !cache.isEmpty();
                cache.clear();
            }
            if (retainedCache != null) {
                final int firstRetainedIndex = snapshot.removedThroughIndex() + 1;
                final int staleFrom = invalidateFrom >= 0 ? invalidateFrom : Integer.MAX_VALUE;
                evicted |= retainedCache.keySet().removeIf(key -> key < firstRetainedIndex || key >= staleFrom);
            }
        } else if (invalidateFrom >= 0) {
            for (Map<Integer, ?> cache : windowCaches) {
                evicted |= cache.keySet().removeIf(key -> key >= invalidateFrom);
            }
            if (retainedCache != null) {
                evicted |= retainedCache.keySet().removeIf(key -> key >= invalidateFrom);
            }
        }
        observed = snapshot;
        return evicted;
    }

    private static boolean sameSeriesState(BarSeries.BarSeriesChangeSnapshot left,
            BarSeries.BarSeriesChangeSnapshot right) {
        return left.revision() == right.revision() && left.removedThroughIndex() == right.removedThroughIndex()
                && left.maximumBarCount() == right.maximumBarCount() && left.endIndex() == right.endIndex();
    }
}
