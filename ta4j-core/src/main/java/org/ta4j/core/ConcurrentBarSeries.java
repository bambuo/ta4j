/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import org.ta4j.core.bars.TimeBarBuilderFactory;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.NumFactory;
import org.ta4j.core.num.Num;

import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.IOException;
import java.io.Serial;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.Lock;
import java.util.function.Supplier;
import java.util.Collection;
import java.util.Comparator;
import java.util.ArrayList;
import java.util.Objects;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.IdentityHashMap;
import java.util.Iterator;

/**
 * 适用于并发读写场景的线程安全 {@link BarSeries} 实现。
 *
 * <p>
 * 仅在 ingestion 和 evaluation
 * 可以在不同的线程上重叠时选择此类型。对于单线程回测和确定性重放管道，{@link BaseBarSeries} 通常更为简单。
 * </p>
 *
 * <p>
 * 对于实时数据源，建议使用 {@link #ingestTrade(Instant, Num, Num)} 和
 * {@link #ingestTrade(Instant, Number, Number)}，以便配置的 {@link BarBuilder} 能够处理 K
 * 线的滚动效果。直接的 K 线变化仍然可用于数据对账和数据修正工作。
 * </p>
 *
 * <p>
 * 对保留的 {@link BaseBar}（例如 {@code bar.addPrice(...)}）进行直接修改时，会锁定所有仍在保留该根 K
 * 线的并发序列，并在修改开始之前，先发布这些序列的历史版本，之后才会释放它们的锁定。
 * 持有其中一项的读者永远不会看到修订后的新值，因此突变会等待这些读者完成操作之后才发生。
 * 锁的获取按照创建顺序进行，而修改操作不会在持有另一个锁的同时等待一个锁的释放：在争用期间，它会释放所有锁，然后等待被争用的锁，再重新开始。 保证有局限性：
 * </p>
 * <ul>
 * <li>在突变持续期间开始保留该根 K 线的序列并未被锁定；在锁定释放后，该序列将被无效化。</li>
 * <li>一根 K 线子类，其 {@code addPrice} 或 {@code addTrade} 也改变了对应的 K 线，但这样做不会锁定对应 K
 * 线的系列。它们的回调在锁定被释放后运行，因此对应 K 线的系列中的读者可以在 K 线更新过程中看到对应的 K 线。</li>
 * <li>仅当该系列处于锁定状态时，才会持有 Inside
 * {@link #withWriteLock(Runnable)}。在该位置的直接突变不会进一步锁定，即使其他系列保留了该 K
 * 线，它们的回调在最外层锁定被释放后运行，因此它们的读取器可以在更新过程中看到该 K 线。</li>
 * </ul>
 *
 * <p>
 * 不是 {@link BaseBar} 实例的 K 线不报告突变；通过 {@link #addPrice(Num)} 或
 * {@link #addTrade(Num, Num)} 更新最后一根 K 线，并用 {@link #replaceBar(int, Bar)}
 * 修正任何有突变的 K 线。
 *
 * <p>
 * Java 序列化保留了 K 线数据、{@link NumFactory} 和 {@link BarBuilderFactory}
 * 配置。在反序列化时，瞬态锁会被重新初始化，而交易 K 线的构建会在下一次数据摄取时延迟重建。
 *
 * @since 0.22.2
 */
public class ConcurrentBarSeries extends BaseBarSeries {

    private static final long serialVersionUID = -1868546230609071876L;
    private static final ThreadLocal<DeferredRetainedMutationCallbacks> DEFERRED_RETAINED_MUTATION_CALLBACKS = new ThreadLocal<>();
    private static final AtomicLong RETAINED_MUTATION_LOCK_ORDERS = new AtomicLong();
    private transient Lock readLock;
    private transient Lock writeLock;
    private transient long retainedMutationLockOrder;

    private transient BarBuilder tradeBarBuilder;

    /**
     * 表示如何将流式 K 线数据应用于该序列。
     *
     * @since 0.22.2
     */
    public enum StreamingBarIngestAction {
        APPENDED, REPLACED_LAST, REPLACED_HISTORICAL
    }

    /**
     * 描述了接收流式 K 线后的结果。
     *
     * @param action 指示 K 线的应用方式
     * @param index  受影响的序列索引
     *
     * @since 0.22.2
     */
    public record StreamingBarIngestResult(StreamingBarIngestAction action, int index) {
        public StreamingBarIngestResult {
            Objects.requireNonNull(action, "action cannot be null");
            if (index < 0) {
                throw new IllegalArgumentException("index cannot be negative");
            }
        }
    }

    ConcurrentBarSeries(final String name, final List<Bar> bars) {
        this(name, bars, 0, bars.size() - 1, false, DecimalNumFactory.getInstance(), new TimeBarBuilderFactory(true),
                new ReentrantReadWriteLock());
    }

    ConcurrentBarSeries(final String name, final List<Bar> bars, final int seriesBeginIndex, final int seriesEndIndex,
            final boolean constrained, final NumFactory numFactory, final BarBuilderFactory barBuilderFactory) {
        this(name, bars, seriesBeginIndex, seriesEndIndex, constrained, numFactory, barBuilderFactory,
                new ReentrantReadWriteLock());
    }

    ConcurrentBarSeries(final String name, final List<Bar> bars, final int seriesBeginIndex, final int seriesEndIndex,
            final int removedBarsCount, final boolean constrained, final NumFactory numFactory,
            final BarBuilderFactory barBuilderFactory) {
        super(name, bars, seriesBeginIndex, seriesEndIndex, removedBarsCount, constrained, numFactory,
                barBuilderFactory);
        initLocks(new ReentrantReadWriteLock());
        attachRetainedBarMutationTracking();
        this.tradeBarBuilder = Objects.requireNonNull(super.barBuilder(), "barBuilder cannot be null");
    }

    ConcurrentBarSeries(final String name, final List<Bar> bars, final int seriesBeginIndex, final int seriesEndIndex,
            final boolean constrained, final NumFactory numFactory, final BarBuilderFactory barBuilderFactory,
            final ReadWriteLock readWriteLock) {
        super(name, bars, seriesBeginIndex, seriesEndIndex, constrained, numFactory, barBuilderFactory);
        initLocks(readWriteLock);
        attachRetainedBarMutationTracking();
        this.tradeBarBuilder = Objects.requireNonNull(super.barBuilder(), "barBuilder cannot be null");
    }

    private void initLocks(final ReadWriteLock readWriteLock) {
        ReadWriteLock rwLock = Objects.requireNonNull(readWriteLock, "readWriteLock cannot be null");
        this.readLock = rwLock.readLock();
        this.writeLock = rwLock.writeLock();
        this.retainedMutationLockOrder = RETAINED_MUTATION_LOCK_ORDERS.getAndIncrement();
    }

    @Serial
    private void readObject(final ObjectInputStream in) throws IOException, ClassNotFoundException {
        in.defaultReadObject();
        initLocks(new ReentrantReadWriteLock());
        attachRetainedBarMutationTracking();
        tradeBarBuilder = null;
    }

    @Serial
    private void readObjectNoData() throws InvalidObjectException {
        throw new InvalidObjectException("ConcurrentBarSeries class data is required");
    }

    private static List<Bar> cut(final List<Bar> bars, final int startIndex, final int endIndex) {
        return new ArrayList<>(bars.subList(startIndex, endIndex));
    }

    @Override
    public ConcurrentBarSeries getSubSeries(final int startIndex, final int endIndex) {
        this.readLock.lock();
        try {
            if (startIndex < 0) {
                throw new IllegalArgumentException(String.format("startIndex: %s cannot be negative", startIndex));
            }
            if (startIndex >= endIndex) {
                throw new IllegalArgumentException(
                        String.format("endIndex: %s must be greater than startIndex: %s", endIndex, startIndex));
            }
            final List<Bar> bars = super.getBarData();
            if (!bars.isEmpty()) {
                final int retainedStartIndex = Math.max(startIndex, super.getBeginIndex());
                final int start = retainedStartIndex - super.getRemovedBarsCount();
                final int end = BaseBarSeries.retainedEndOffset(start, endIndex, super.getRemovedBarsCount(),
                        super.getEndIndex(), bars.size());
                final var builder = new ConcurrentBarSeriesBuilder().withName(getName())
                        .withBars(cut(bars, Math.min(start, end), end))
                        .withBeginIndex(super.getRemovedBarsCount() > 0 ? retainedStartIndex : 0)
                        .withNumFactory(super.numFactory())
                        .withBarBuilderFactory(super.barBuilderFactory());
                if (!isConstrained()) {
                    builder.withMaxBarCount(super.getMaximumBarCount());
                }
                return builder.build();
            }
            final var builder = new ConcurrentBarSeriesBuilder().withNumFactory(super.numFactory())
                    .withBarBuilderFactory(super.barBuilderFactory())
                    .withName(getName());
            if (!isConstrained()) {
                builder.withMaxBarCount(super.getMaximumBarCount());
            }
            return builder.build();
        } finally {
            this.readLock.unlock();
        }
    }

    @Override
    public BarBuilder barBuilder() {
        this.readLock.lock();
        try {
            return super.barBuilder();
        } finally {
            this.readLock.unlock();
        }
    }

    @Override
    public String getName() {
        this.readLock.lock();
        try {
            return super.getName();
        } finally {
            this.readLock.unlock();
        }
    }

    @Override
    public NumFactory numFactory() {
        this.readLock.lock();
        try {
            return super.numFactory();
        } finally {
            this.readLock.unlock();
        }
    }

    @Override
    public Bar getBar(final int i) {
        this.readLock.lock();
        try {
            return super.getBar(i);
        } finally {
            this.readLock.unlock();
        }
    }

    @Override
    public Bar getFirstBar() {
        this.readLock.lock();
        try {
            return super.getBar(super.getBeginIndex());
        } finally {
            this.readLock.unlock();
        }
    }

    @Override
    public Bar getLastBar() {
        this.readLock.lock();
        try {
            return super.getBar(super.getEndIndex());
        } finally {
            this.readLock.unlock();
        }
    }

    @Override
    public int getBarCount() {
        this.readLock.lock();
        try {
            return super.getBarCount();
        } finally {
            this.readLock.unlock();
        }
    }

    @Override
    public List<Bar> getBarData() {
        this.readLock.lock();
        try {
            return List.copyOf(super.getBarData());
        } finally {
            this.readLock.unlock();
        }
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    public long getBarHistoryRevision() {
        this.readLock.lock();
        try {
            return super.getBarHistoryRevision();
        } finally {
            this.readLock.unlock();
        }
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.24.1
     */
    @Override
    public BarSeriesChangeSnapshot getBarSeriesChangeSnapshot(final long sinceRevision) {
        this.readLock.lock();
        try {
            return super.getBarSeriesChangeSnapshot(sinceRevision);
        } finally {
            this.readLock.unlock();
        }
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.9
     */
    @Override
    public void clear() {
        this.writeLock.lock();
        try {
            super.clear();
            this.tradeBarBuilder = null;
        } finally {
            this.writeLock.unlock();
        }
    }

    @Override
    public int getBeginIndex() {
        this.readLock.lock();
        try {
            return super.getBeginIndex();
        } finally {
            this.readLock.unlock();
        }
    }

    @Override
    public int getEndIndex() {
        this.readLock.lock();
        try {
            return super.getEndIndex();
        } finally {
            this.readLock.unlock();
        }
    }

    @Override
    public int getMaximumBarCount() {
        this.readLock.lock();
        try {
            return super.getMaximumBarCount();
        } finally {
            this.readLock.unlock();
        }
    }

    @Override
    public void setMaximumBarCount(final int maximumBarCount) {
        this.writeLock.lock();
        try {
            super.setMaximumBarCount(maximumBarCount);
        } finally {
            this.writeLock.unlock();
        }
    }

    @Override
    public int getRemovedBarsCount() {
        this.readLock.lock();
        try {
            return super.getRemovedBarsCount();
        } finally {
            this.readLock.unlock();
        }
    }

    /**
     * 返回用于流式交易处理的构建器。在调用 {@link #ingestTrade(Instant, Num, Num)}
     * 之前，请对其进行配置（例如，设置时间周期）。
     *
     * @return 交易 K 线构建器
     *
     * @since 0.22.2
     */
    public BarBuilder tradeBarBuilder() {
        return new LockedTradeBarBuilder();
    }

    private BarBuilder tradeBarBuilderUnsafe() {
        if (tradeBarBuilder == null) {
            tradeBarBuilder = Objects.requireNonNull(super.barBuilder(), "barBuilder cannot be null");
        }
        return tradeBarBuilder;
    }

    /**
     * 在持有读取锁的同时执行提供的操作。写入者需要等待其返回；有关在内部可以安全执行的操作，请参见
     * {@link BarSeries#withReadLock(Runnable)}。
     *
     * @param action 要执行的只读操作
     *
     * @since 0.22.2
     */
    @Override
    public void withReadLock(final Runnable action) {
        Objects.requireNonNull(action, "action cannot be null");
        this.readLock.lock();
        try {
            action.run();
        } finally {
            this.readLock.unlock();
        }
    }

    /**
     * 在持有读取锁的同时执行提供的操作。写入者需要等待其返回；有关在内部可以安全执行的操作，请参见
     * {@link BarSeries#withReadLock(Runnable)}。
     *
     * @param action 要执行的只读操作
     * @param <T>    返回类型
     * @return 操作结果
     *
     * @since 0.22.2
     */
    @Override
    public <T> T withReadLock(final Supplier<T> action) {
        Objects.requireNonNull(action, "action cannot be null");
        this.readLock.lock();
        try {
            return action.get();
        } finally {
            this.readLock.unlock();
        }
    }

    /**
     * 在保持写锁的情况下执行提供的操作。在解锁之前，由该操作在系列上触发的保留栏回调会被触发；对于同级系列的回调，则在最外层的写租约释放后才会触发。
     *
     * @param action 要执行的转换操作
     *
     * @since 0.22.2
     */
    public void withWriteLock(final Runnable action) {
        Objects.requireNonNull(action, "action cannot be null");
        withWriteLock(() -> {
            action.run();
            return null;
        });
    }

    /**
     * 在持有写锁的情况下执行提供的操作。
     *
     * @param action 要执行的转换操作
     * @param <T>    返回类型
     * @return 操作结果
     *
     * @since 0.22.2
     */
    public <T> T withWriteLock(final Supplier<T> action) {
        Objects.requireNonNull(action, "action cannot be null");
        this.writeLock.lock();
        final DeferredRetainedMutationCallbacks callbacks = beginDeferredRetainedMutationCallbacks(this);
        final boolean outermost = callbacks.isOutermost(this);
        Throwable failure = null;
        Throwable localCallbackFailure = null;
        try {
            return action.get();
        } catch (RuntimeException | Error cause) {
            failure = cause;
            throw cause;
        } finally {
            if (outermost) {
                localCallbackFailure = flushLocalRetainedMutationCallbacks(callbacks);
            }
            this.writeLock.unlock();
            completeDeferredRetainedMutationCallbacks(callbacks, this, failure, localCallbackFailure);
        }
    }

    /**
     * 通过结构化变异序列化直接保留的 K 线回调。 在调用此方法之前，{@link BaseBar}
     * 会释放其保留系列监控器，因此在此获取写锁不会反转附件锁的顺序。
     */
    @Override
    void retainedBarMutated(final BaseBar bar, final int index) {
        final DeferredRetainedMutationCallbacks callbacks = DEFERRED_RETAINED_MUTATION_CALLBACKS.get();
        if (callbacks != null) {
            callbacks.defer(this, bar, index);
            return;
        }
        this.writeLock.lock();
        try {
            super.retainedBarMutated(bar, index);
        } finally {
            this.writeLock.unlock();
        }
    }

    /**
     * 调用线程是否运行在 {@link #withWriteLock(Supplier)} 内部，其中，保留的 K 线回调会延迟到最外层的租约释放后才会执行。
     */
    static boolean isDeferringRetainedMutationCallbacks() {
        return DEFERRED_RETAINED_MUTATION_CALLBACKS.get() != null;
    }

    /**
     * 该系列在订单直接保留的 K 线突变中，其写锁的持有持仓。系列按照创建顺序进行排序，因此，对共享 K 线的并发突变总是会争夺同一个锁。
     */
    long retainedMutationLockOrder() {
        return retainedMutationLockOrder;
    }

    /** 获取该系列的数据锁，以进行直接保留 K 线突变操作。 */
    void lockForRetainedMutation() {
        this.writeLock.lock();
    }

    /**
     * 如果此系列的资源空闲或已被调用线程持有，则获取该资源的写锁。
     */
    boolean tryLockForRetainedMutation() {
        return this.writeLock.tryLock();
    }

    /** 释放用于直接保留 K 线突变的锁定。 */
    void unlockAfterRetainedMutation() {
        this.writeLock.unlock();
    }

    private static DeferredRetainedMutationCallbacks beginDeferredRetainedMutationCallbacks(
            final ConcurrentBarSeries series) {
        DeferredRetainedMutationCallbacks callbacks = DEFERRED_RETAINED_MUTATION_CALLBACKS.get();
        if (callbacks == null) {
            callbacks = new DeferredRetainedMutationCallbacks();
            DEFERRED_RETAINED_MUTATION_CALLBACKS.set(callbacks);
        }
        callbacks.enter(series);
        return callbacks;
    }

    private Throwable flushLocalRetainedMutationCallbacks(final DeferredRetainedMutationCallbacks callbacks) {
        Throwable callbackFailure = null;
        final Iterator<RetainedMutationCallback> iterator = callbacks.callbacks().iterator();
        while (iterator.hasNext()) {
            final RetainedMutationCallback callback = iterator.next();
            if (callback.series() != this) {
                continue;
            }
            iterator.remove();
            try {
                super.retainedBarMutated(callback.bar(), callback.index());
            } catch (RuntimeException | Error cause) {
                if (callbackFailure == null) {
                    callbackFailure = cause;
                } else {
                    callbackFailure.addSuppressed(cause);
                }
            }
        }
        return callbackFailure;
    }

    private static void completeDeferredRetainedMutationCallbacks(final DeferredRetainedMutationCallbacks callbacks,
            final ConcurrentBarSeries series, final Throwable actionFailure, final Throwable localCallbackFailure) {
        final boolean outermost = callbacks.leave(series);
        if (!outermost) {
            propagateCallbackFailure(localCallbackFailure, actionFailure);
            return;
        }
        DEFERRED_RETAINED_MUTATION_CALLBACKS.remove();
        Throwable callbackFailure = localCallbackFailure;
        for (RetainedMutationCallback callback : callbacks.callbacks()) {
            try {
                callback.series().retainedBarMutated(callback.bar(), callback.index());
            } catch (RuntimeException | Error cause) {
                if (callbackFailure == null) {
                    callbackFailure = cause;
                } else {
                    callbackFailure.addSuppressed(cause);
                }
            }
        }
        propagateCallbackFailure(callbackFailure, actionFailure);
    }

    private static void propagateCallbackFailure(final Throwable callbackFailure, final Throwable actionFailure) {
        if (callbackFailure == null) {
            return;
        }
        if (actionFailure != null) {
            actionFailure.addSuppressed(callbackFailure);
        } else if (callbackFailure instanceof RuntimeException runtimeException) {
            throw runtimeException;
        } else {
            throw (Error) callbackFailure;
        }
    }

    /**
     * {@inheritDoc}
     * <p>
     * 获取写锁，以便实时 K 线的重述不会与同时进行的系列访问发生冲突。
     *
     * @since 0.22.9
     */
    @Override
    public void replaceBar(final int index, final Bar bar) {
        this.writeLock.lock();
        try {
            super.replaceBar(index, bar);
        } finally {
            this.writeLock.unlock();
        }
    }

    @Override
    public void addBar(final Bar bar, final boolean replace) {
        this.writeLock.lock();
        try {
            super.addBar(bar, replace);
        } finally {
            this.writeLock.unlock();
        }
    }

    @Override
    public void addTrade(final Number tradeVolume, final Number tradePrice) {
        addTrade(numFactory().numOf(tradeVolume), numFactory().numOf(tradePrice));
    }

    @Override
    public void addTrade(final Num tradeVolume, final Num tradePrice) {
        BaseBar.RetainedBarMutationPublication publication = null;
        this.writeLock.lock();
        try {
            publication = super.mutateLastBarTrade(tradeVolume, tradePrice);
        } finally {
            this.writeLock.unlock();
        }
        if (publication != null) {
            publication.publish();
        }
    }

    @Override
    public void addPrice(final Num price) {
        BaseBar.RetainedBarMutationPublication publication = null;
        this.writeLock.lock();
        try {
            publication = super.mutateLastBarPrice(price);
        } finally {
            this.writeLock.unlock();
        }
        if (publication != null) {
            publication.publish();
        }
    }

    /**
     * 使用配置的 K 线构建器将交易事件插入到序列中。
     *
     * @param tradeTime   交易时间戳（UTC）
     * @param tradeVolume 成交量
     * @param tradePrice  交易价格
     *
     * @since 0.22.2
     */
    public void ingestTrade(final Instant tradeTime, final Number tradeVolume, final Number tradePrice) {
        ingestTrade(tradeTime, tradeVolume, tradePrice, null, null);
    }

    /**
     * 使用配置的 K 线构建器将交易事件插入到序列中。
     *
     * @param tradeTime   交易时间戳（UTC）
     * @param tradeVolume 成交量
     * @param tradePrice  交易价格
     *
     * @since 0.22.2
     */
    public void ingestTrade(final Instant tradeTime, final Num tradeVolume, final Num tradePrice) {
        ingestTrade(tradeTime, tradeVolume, tradePrice, null, null);
    }

    /**
     * 使用配置的 K 线构建器将交易事件插入到序列中。
     *
     * @param tradeTime   交易时间戳（UTC）
     * @param tradeVolume 成交量
     * @param tradePrice  交易价格
     * @param side        攻击方侧（可选）
     * @param liquidity   流动性分类（可选）
     *
     * @since 0.22.2
     */
    public void ingestTrade(final Instant tradeTime, final Number tradeVolume, final Number tradePrice,
            final RealtimeBar.Side side, final RealtimeBar.Liquidity liquidity) {
        Objects.requireNonNull(tradeTime, "tradeTime cannot be null");
        Objects.requireNonNull(tradeVolume, "tradeVolume cannot be null");
        Objects.requireNonNull(tradePrice, "tradePrice cannot be null");
        final NumFactory factory = super.numFactory();
        ingestTrade(tradeTime, factory.numOf(tradeVolume), factory.numOf(tradePrice), side, liquidity);
    }

    /**
     * 使用配置的 K 线构建器将交易事件插入到序列中。
     *
     * @param tradeTime   交易时间戳（UTC）
     * @param tradeVolume 成交量
     * @param tradePrice  交易价格
     * @param side        攻击方侧（可选）
     * @param liquidity   流动性分类（可选）
     *
     * @since 0.22.2
     */
    public void ingestTrade(final Instant tradeTime, final Num tradeVolume, final Num tradePrice,
            final RealtimeBar.Side side, final RealtimeBar.Liquidity liquidity) {
        Objects.requireNonNull(tradeTime, "tradeTime cannot be null");
        Objects.requireNonNull(tradeVolume, "tradeVolume cannot be null");
        Objects.requireNonNull(tradePrice, "tradePrice cannot be null");
        if (!super.numFactory().produces(tradeVolume) || !super.numFactory().produces(tradePrice)) {
            throw new IllegalArgumentException(
                    String.format("Cannot ingest trade with data types: %s/%s into series with datatype: %s",
                            tradeVolume.getClass(), tradePrice.getClass(), super.numFactory().one().getClass()));
        }
        this.writeLock.lock();
        try {
            tradeBarBuilderUnsafe().addTrade(tradeTime, tradeVolume, tradePrice, side, liquidity);
        } finally {
            this.writeLock.unlock();
        }
    }

    private final class LockedTradeBarBuilder implements BarBuilder {

        @Override
        public BarBuilder timePeriod(final Duration timePeriod) {
            withWriteLock(() -> tradeBarBuilderUnsafe().timePeriod(timePeriod));
            return this;
        }

        @Override
        public BarBuilder beginTime(final Instant beginTime) {
            withWriteLock(() -> tradeBarBuilderUnsafe().beginTime(beginTime));
            return this;
        }

        @Override
        public BarBuilder endTime(final Instant endTime) {
            withWriteLock(() -> tradeBarBuilderUnsafe().endTime(endTime));
            return this;
        }

        @Override
        public BarBuilder openPrice(final Num openPrice) {
            withWriteLock(() -> tradeBarBuilderUnsafe().openPrice(openPrice));
            return this;
        }

        @Override
        public BarBuilder openPrice(final Number openPrice) {
            withWriteLock(() -> tradeBarBuilderUnsafe().openPrice(openPrice));
            return this;
        }

        @Override
        public BarBuilder openPrice(final String openPrice) {
            withWriteLock(() -> tradeBarBuilderUnsafe().openPrice(openPrice));
            return this;
        }

        @Override
        public BarBuilder highPrice(final Number highPrice) {
            withWriteLock(() -> tradeBarBuilderUnsafe().highPrice(highPrice));
            return this;
        }

        @Override
        public BarBuilder highPrice(final String highPrice) {
            withWriteLock(() -> tradeBarBuilderUnsafe().highPrice(highPrice));
            return this;
        }

        @Override
        public BarBuilder highPrice(final Num highPrice) {
            withWriteLock(() -> tradeBarBuilderUnsafe().highPrice(highPrice));
            return this;
        }

        @Override
        public BarBuilder lowPrice(final Num lowPrice) {
            withWriteLock(() -> tradeBarBuilderUnsafe().lowPrice(lowPrice));
            return this;
        }

        @Override
        public BarBuilder lowPrice(final Number lowPrice) {
            withWriteLock(() -> tradeBarBuilderUnsafe().lowPrice(lowPrice));
            return this;
        }

        @Override
        public BarBuilder lowPrice(final String lowPrice) {
            withWriteLock(() -> tradeBarBuilderUnsafe().lowPrice(lowPrice));
            return this;
        }

        @Override
        public BarBuilder closePrice(final Num closePrice) {
            withWriteLock(() -> tradeBarBuilderUnsafe().closePrice(closePrice));
            return this;
        }

        @Override
        public BarBuilder closePrice(final Number closePrice) {
            withWriteLock(() -> tradeBarBuilderUnsafe().closePrice(closePrice));
            return this;
        }

        @Override
        public BarBuilder closePrice(final String closePrice) {
            withWriteLock(() -> tradeBarBuilderUnsafe().closePrice(closePrice));
            return this;
        }

        @Override
        public BarBuilder volume(final Num volume) {
            withWriteLock(() -> tradeBarBuilderUnsafe().volume(volume));
            return this;
        }

        @Override
        public BarBuilder volume(final Number volume) {
            withWriteLock(() -> tradeBarBuilderUnsafe().volume(volume));
            return this;
        }

        @Override
        public BarBuilder volume(final String volume) {
            withWriteLock(() -> tradeBarBuilderUnsafe().volume(volume));
            return this;
        }

        @Override
        public BarBuilder amount(final Num amount) {
            withWriteLock(() -> tradeBarBuilderUnsafe().amount(amount));
            return this;
        }

        @Override
        public BarBuilder amount(final Number amount) {
            withWriteLock(() -> tradeBarBuilderUnsafe().amount(amount));
            return this;
        }

        @Override
        public BarBuilder amount(final String amount) {
            withWriteLock(() -> tradeBarBuilderUnsafe().amount(amount));
            return this;
        }

        @Override
        public BarBuilder trades(final long trades) {
            withWriteLock(() -> tradeBarBuilderUnsafe().trades(trades));
            return this;
        }

        @Override
        public BarBuilder trades(final String trades) {
            withWriteLock(() -> tradeBarBuilderUnsafe().trades(trades));
            return this;
        }

        @Override
        public void addTrade(final Instant time, final Num tradeVolume, final Num tradePrice) {
            withWriteLock(() -> tradeBarBuilderUnsafe().addTrade(time, tradeVolume, tradePrice));
        }

        @Override
        public void addTrade(final Instant time, final Num tradeVolume, final Num tradePrice,
                final RealtimeBar.Side side, final RealtimeBar.Liquidity liquidity) {
            withWriteLock(() -> tradeBarBuilderUnsafe().addTrade(time, tradeVolume, tradePrice, side, liquidity));
        }

        @Override
        public BarBuilder bindTo(final BarSeries barSeries) {
            withWriteLock(() -> tradeBarBuilderUnsafe().bindTo(barSeries));
            return this;
        }

        @Override
        public Bar build() {
            return withWriteLock(() -> tradeBarBuilderUnsafe().build());
        }

        @Override
        public void add() {
            withWriteLock(() -> tradeBarBuilderUnsafe().add());
        }
    }

    /**
     * 摄取了一个单一的交易记录（例如，来自交易所 WebSocketK 线图中的一个记录），并添加或替换了相应的间隔。
     *
     * <p>
     * 与 {@link #addBar(Bar, boolean)} 不同，这种方法可以在交易所重放包含先前间隔的快照时，替代历史 K 线。
     *
     * @param bar 流式 K 线负载
     * @return 所采取的行动及受影响的序列索引
     *
     * @since 0.22.2
     */
    public StreamingBarIngestResult ingestStreamingBar(final Bar bar) {
        Objects.requireNonNull(bar, "bar cannot be null");
        this.writeLock.lock();
        try {
            return addStreamingBarUnsafe(bar);
        } finally {
            this.writeLock.unlock();
        }
    }

    /**
     * 批量获取流式数据。传入的数据包按照结束时间进行排序，以便先处理最近发布的 K 线图快照。
     *
     * @param bars 需要处理的 K 线数据。
     * @return 按升序结束时间顺序应用操作
     *
     * @since 0.22.2
     */
    public List<StreamingBarIngestResult> ingestStreamingBars(final Collection<Bar> bars) {
        if (bars == null || bars.isEmpty()) {
            return List.of();
        }
        final List<Bar> ordered = new ArrayList<>(bars);
        ordered.removeIf(Objects::isNull);
        if (ordered.isEmpty()) {
            return List.of();
        }
        ordered.sort(Comparator.comparing(Bar::getEndTime));
        this.writeLock.lock();
        try {
            final List<StreamingBarIngestResult> results = new ArrayList<>(ordered.size());
            for (Bar bar : ordered) {
                results.add(addStreamingBarUnsafe(bar));
            }
            return List.copyOf(results);
        } finally {
            this.writeLock.unlock();
        }
    }

    private StreamingBarIngestResult addStreamingBarUnsafe(final Bar newBar) {
        validateBarMatchesSeries(newBar);
        final List<Bar> internal = super.getBarData();
        if (internal.isEmpty()) {
            super.addBar(newBar, false);
            return new StreamingBarIngestResult(StreamingBarIngestAction.APPENDED, super.getEndIndex());
        }
        final Instant newEndTime = Objects.requireNonNull(newBar.getEndTime(), "Bar endTime cannot be null");
        final Bar lastBar = internal.get(internal.size() - 1);
        final Instant lastEndTime = Objects.requireNonNull(lastBar.getEndTime(), "Last bar endTime cannot be null");
        int endTimeComparison = newEndTime.compareTo(lastEndTime);
        if (endTimeComparison == 0) {
            super.addBar(newBar, true);
            return new StreamingBarIngestResult(StreamingBarIngestAction.REPLACED_LAST, super.getEndIndex());
        }
        if (endTimeComparison > 0) {
            super.addBar(newBar, false);
            return new StreamingBarIngestResult(StreamingBarIngestAction.APPENDED, super.getEndIndex());
        }
        final int internalIndex = findBarIndexByEndTime(internal, newEndTime);
        if (internalIndex >= 0) {
            final int seriesIndex = internalIndex + super.getRemovedBarsCount();
            // 替换历史 K 线并不会改变条数的计数或索引，因此我们可以跳过 addBar()。
            super.replaceBar(seriesIndex, newBar);
            return new StreamingBarIngestResult(StreamingBarIngestAction.REPLACED_HISTORICAL, seriesIndex);
        }
        throw new IllegalArgumentException(
                String.format("Cannot insert streaming bar ending at %s because series end time is %s",
                        newBar.getEndTime(), lastBar.getEndTime()));
    }

    private void validateBarMatchesSeries(final Bar bar) {
        if (!super.numFactory().produces(bar.getClosePrice())) {
            throw new IllegalArgumentException(
                    String.format("Cannot add Bar with data type: %s to series with datatype: %s",
                            bar.getClosePrice().getClass(), super.numFactory().one().getClass()));
        }
    }

    private static int findBarIndexByEndTime(final List<Bar> bars, final Instant endTime) {
        int low = 0;
        int high = bars.size() - 1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            final Instant midTime = bars.get(mid).getEndTime();
            int comparison = midTime.compareTo(endTime);
            if (comparison < 0) {
                low = mid + 1;
            } else if (comparison > 0) {
                high = mid - 1;
            } else {
                return mid;
            }
        }
        return -1;
    }

    @Override
    public String getSeriesPeriodDescription() {
        this.readLock.lock();
        try {
            return super.getSeriesPeriodDescription();
        } finally {
            this.readLock.unlock();
        }
    }

    @Override
    public String getSeriesPeriodDescriptionInSystemTimeZone() {
        this.readLock.lock();
        try {
            return super.getSeriesPeriodDescriptionInSystemTimeZone();
        } finally {
            this.readLock.unlock();
        }
    }

    private record RetainedMutationCallback(ConcurrentBarSeries series, BaseBar bar, int index) {
    }

    private static final class DeferredRetainedMutationCallbacks {

        private final List<RetainedMutationCallback> callbacks = new ArrayList<>();
        private final IdentityHashMap<ConcurrentBarSeries, Integer> leaseNesting = new IdentityHashMap<>();
        private int nesting;

        private void enter(final ConcurrentBarSeries series) {
            nesting++;
            final Integer current = leaseNesting.get(series);
            leaseNesting.put(series, current == null ? 1 : current + 1);
        }

        private boolean isOutermost(final ConcurrentBarSeries series) {
            return leaseNesting.get(series) == 1;
        }

        private boolean leave(final ConcurrentBarSeries series) {
            final int current = leaseNesting.get(series);
            if (current == 1) {
                leaseNesting.remove(series);
            } else {
                leaseNesting.put(series, current - 1);
            }
            return --nesting == 0;
        }

        private void defer(final ConcurrentBarSeries series, final BaseBar bar, final int index) {
            callbacks.add(new RetainedMutationCallback(series, bar, index));
        }

        private List<RetainedMutationCallback> callbacks() {
            return callbacks;
        }
    }
}
