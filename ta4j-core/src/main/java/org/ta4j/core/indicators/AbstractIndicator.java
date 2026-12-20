/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import java.io.Serial;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.ta4j.core.Bar;
import org.ta4j.core.BarBuilder;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 摘要 {@link Indicator indicator}。
 */
public abstract class AbstractIndicator<T> implements Indicator<T> {

    /** 日志记录器。 */
    protected final Logger log = LoggerFactory.getLogger(getClass());

    private final BarSeries series;
    private transient volatile BarSeries readOnlySeries;
    private final Object readOnlySeriesLock = new Object();

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    protected AbstractIndicator(BarSeries series) {
        this.series = unwrapBarSeries(series);
        this.readOnlySeries = new ReadOnlyBarSeriesView(this.series);
    }

    @Override
    public BarSeries getBarSeries() {
        // 在瞬态 volatile 视图中进行双重检查锁定：字段在反序列化后会被延迟重新创建，返回本地数据时，会将 SpotBugs'EI_EXPOSE_REP
        // 扫描结果保存在记忆中的只读包装层中。
        BarSeries currentView = readOnlySeries;
        if (currentView == null) {
            synchronized (readOnlySeriesLock) {
                currentView = readOnlySeries;
                if (currentView == null) {
                    currentView = new ReadOnlyBarSeriesView(series);
                    readOnlySeries = currentView;
                }
            }
        }
        return currentView;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName();
    }

    static BarSeries unwrapBarSeries(BarSeries barSeries) {
        BarSeries currentSeries = Objects.requireNonNull(barSeries, "barSeries");
        while (currentSeries instanceof ReadOnlyBarSeriesView view) {
            currentSeries = view.delegate;
        }
        return currentSeries;
    }

    private static final class ReadOnlyBarSeriesView implements BarSeries {

        @Serial
        private static final long serialVersionUID = 8231541227186054452L;

        private final BarSeries delegate;

        private ReadOnlyBarSeriesView(BarSeries delegate) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
        }

        @Override
        public NumFactory numFactory() {
            return delegate.numFactory();
        }

        @Override
        public BarBuilder barBuilder() {
            throw new UnsupportedOperationException("Indicator bar series views are read-only");
        }

        @Override
        public String getName() {
            return delegate.getName();
        }

        @Override
        public Bar getBar(int i) {
            return delegate.getBar(i);
        }

        @Override
        public int getBarCount() {
            return delegate.getBarCount();
        }

        @Override
        public List<Bar> getBarData() {
            return List.copyOf(delegate.getBarData());
        }

        @Override
        public long getBarHistoryRevision() {
            return delegate.getBarHistoryRevision();
        }

        @Override
        public BarSeriesChangeSnapshot getBarSeriesChangeSnapshot(long sinceRevision) {
            return delegate.getBarSeriesChangeSnapshot(sinceRevision);
        }

        @Override
        public void withReadLock(Runnable action) {
            delegate.withReadLock(action);
        }

        @Override
        public <R> R withReadLock(Supplier<R> action) {
            return delegate.withReadLock(action);
        }

        @Override
        public void clear() {
            throw new UnsupportedOperationException("Indicator bar series views are read-only");
        }

        @Override
        public int getBeginIndex() {
            return delegate.getBeginIndex();
        }

        @Override
        public int getEndIndex() {
            return delegate.getEndIndex();
        }

        @Override
        public int getMaximumBarCount() {
            return delegate.getMaximumBarCount();
        }

        @Override
        public void setMaximumBarCount(int maximumBarCount) {
            throw new UnsupportedOperationException("Indicator bar series views are read-only");
        }

        @Override
        public int getRemovedBarsCount() {
            return delegate.getRemovedBarsCount();
        }

        @Override
        public void addBar(Bar bar, boolean replace) {
            throw new UnsupportedOperationException("Indicator bar series views are read-only");
        }

        @Override
        public void addTrade(Num tradeVolume, Num tradePrice) {
            throw new UnsupportedOperationException("Indicator bar series views are read-only");
        }

        @Override
        public void addPrice(Num price) {
            throw new UnsupportedOperationException("Indicator bar series views are read-only");
        }

        @Override
        public BarSeries getSubSeries(int startIndex, int endIndex) {
            return delegate.getSubSeries(startIndex, endIndex);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof BarSeries otherSeries && unwrapBarSeries(delegate) == unwrapBarSeries(otherSeries);
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(unwrapBarSeries(delegate));
        }

        @Override
        public String toString() {
            return delegate.toString();
        }
    }
}
