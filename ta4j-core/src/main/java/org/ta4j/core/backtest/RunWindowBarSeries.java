/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import java.io.Serial;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import org.ta4j.core.Bar;
import org.ta4j.core.BarBuilder;
import org.ta4j.core.BarSeries;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 仅能读取以该运行序列的最后一个索引为结束的运行的只读视图。
 *
 * <p>
 * 执行模型、仓位大小以及开仓估计都遵循这一规则：在一段行情运行结束后，无法再对这段行情的 K 线进行成交、规模调整或查看。此外，也不允许在已存在的后续 K
 * 线上进行开仓操作，或者在行情运行期间添加新 K 线。 在运行期的最后一根 K 线上发出的信号，需要后续的一根 K
 * 线来填补，但实际上并没有填补，导致持仓在窗口末端仍然保持未平仓状态。
 * </p>
 */
final class RunWindowBarSeries implements BarSeries {

    @Serial
    private static final long serialVersionUID = 1L;

    private final BarSeries delegate;
    private final int windowEndIndex;
    private boolean processedBar;

    void markBarProcessed() {
        processedBar = true;
    }

    boolean hasProcessedBar() {
        return processedBar;
    }

    RunWindowBarSeries(BarSeries delegate, int windowEndIndex) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.windowEndIndex = windowEndIndex;
    }

    @Override
    public NumFactory numFactory() {
        return delegate.numFactory();
    }

    @Override
    public BarBuilder barBuilder() {
        throw new UnsupportedOperationException("Run window series are read-only");
    }

    @Override
    public String getName() {
        return delegate.getName();
    }

    @Override
    public Bar getBar(int i) {
        return delegate.withReadLock(() -> {
            int beginIndex = Math.max(delegate.getBeginIndex(), delegate.getRemovedBarsCount());
            int endIndex = Math.min(delegate.getEndIndex(), windowEndIndex);
            if (i < beginIndex || i > endIndex) {
                throw new IndexOutOfBoundsException(
                        "Index " + i + " is outside the run window [" + beginIndex + ", " + endIndex + "]");
            }
            return delegate.getBar(i);
        });
    }

    @Override
    public int getBarCount() {
        return delegate.withReadLock(() -> {
            long beginIndex = Math.max(delegate.getBeginIndex(), delegate.getRemovedBarsCount());
            long endIndex = Math.min(delegate.getEndIndex(), windowEndIndex);
            long visibleCount = Math.max(0L, endIndex - beginIndex + 1L);
            return (int) Math.min(delegate.getBarCount(), visibleCount);
        });
    }

    /**
     * 返回运行窗口中 K 线的快照，复制一个连续的委托范围，因此后续追加的记录不会出现在此视图中。
     */
    @Override
    public List<Bar> getBarData() {
        return delegate.withReadLock(() -> {
            List<Bar> bars = delegate.getBarData();
            int removedBarsCount = delegate.getRemovedBarsCount();
            long beginIndex = Math.max(delegate.getBeginIndex(), removedBarsCount);
            long endIndex = Math.min(delegate.getEndIndex(), windowEndIndex);
            int start = (int) Math.max(0L, Math.min(bars.size(), beginIndex - removedBarsCount));
            int end = (int) Math.max(start, Math.min(bars.size(), endIndex - removedBarsCount + 1L));
            return List.copyOf(bars.subList(start, end));
        });
    }

    @Override
    public long getBarHistoryRevision() {
        return delegate.getBarHistoryRevision();
    }

    /**
     * 该过程依赖于源的快照，该快照描述了一个连贯的状态，并且其结束时间被限制在运行窗口内。
     */
    @Override
    public BarSeriesChangeSnapshot getBarSeriesChangeSnapshot(long sinceRevision) {
        return delegate.withReadLock(() -> {
            BarSeriesChangeSnapshot snapshot = delegate.getBarSeriesChangeSnapshot(sinceRevision);
            int visibleBeginIndex = Math.max(delegate.getBeginIndex(), delegate.getRemovedBarsCount());
            return new BarSeriesChangeSnapshot(snapshot.revision(), snapshot.earliestChangedIndex(),
                    Math.max(snapshot.removedThroughIndex(), visibleBeginIndex - 1), snapshot.maximumBarCount(),
                    Math.min(delegate.getEndIndex(), windowEndIndex));
        });
    }

    @Override
    public void withReadLock(Runnable action) {
        delegate.withReadLock(action);
    }

    @Override
    public <T> T withReadLock(Supplier<T> action) {
        return delegate.withReadLock(action);
    }

    @Override
    public int getBeginIndex() {
        return delegate.withReadLock(() -> Math.max(delegate.getBeginIndex(), delegate.getRemovedBarsCount()));
    }

    @Override
    public int getEndIndex() {
        return delegate.withReadLock(() -> Math.min(delegate.getEndIndex(), windowEndIndex));
    }

    @Override
    public int getMaximumBarCount() {
        return delegate.getMaximumBarCount();
    }

    @Override
    public void setMaximumBarCount(int maximumBarCount) {
        throw new UnsupportedOperationException("Run window series are read-only");
    }

    @Override
    public int getRemovedBarsCount() {
        return delegate.withReadLock(() -> Math.max(delegate.getBeginIndex(), delegate.getRemovedBarsCount()));
    }

    @Override
    public void addBar(Bar bar, boolean replace) {
        throw new UnsupportedOperationException("Run window series are read-only");
    }

    @Override
    public void addTrade(Num tradeVolume, Num tradePrice) {
        throw new UnsupportedOperationException("Run window series are read-only");
    }

    @Override
    public void addPrice(Num price) {
        throw new UnsupportedOperationException("Run window series are read-only");
    }

    @Override
    public BarSeries getSubSeries(int startIndex, int endIndex) {
        return delegate.withReadLock(() -> {
            int beginIndex = Math.max(delegate.getBeginIndex(), delegate.getRemovedBarsCount());
            int windowEnd = Math.min(delegate.getEndIndex(), windowEndIndex);
            long start = Math.max(startIndex, beginIndex);
            long end = Math.min((long) endIndex, (long) windowEnd + 1L);
            if (end < start) {
                end = start;
            }
            return delegate.getSubSeries((int) start, (int) end);
        });
    }
}
