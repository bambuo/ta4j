/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.ta4j.core.num.Num;

/**
 * {@link Bar} 的基础实现。
 */
public class BaseBar implements Bar {
    private static final long serialVersionUID = 8038383777467488147L;

    private static final ThreadLocal<MutationState> MUTATION_STATE = new ThreadLocal<>();
    private static final ConcurrentBarSeries[] NO_WRITE_LEASES = new ConcurrentBarSeries[0];
    private static final Comparator<ConcurrentBarSeries> LEASE_ORDER = Comparator
            .comparingLong(ConcurrentBarSeries::retainedMutationLockOrder);

    /**
     * 通过弱引用登记持有本根 K 线的序列。通常只有一个序列持有它，此时只需一条弱引用记录。只有多个序列共享同一根 K 线时，才创建映射表和引用队列。
     */
    private transient RetainingSeriesRegistration retainingSeriesOwner;
    private transient Map<RetainingSeriesRegistration, RetainingSeriesRegistration> retainingSeries;
    private transient ReferenceQueue<BaseBarSeries> retainingSeriesQueue;

    private record RetainedSeriesMutation(BaseBarSeries series, int index) {
    }

    static final class RetainedBarMutationPublication {

        private final BaseBar bar;
        private final List<RetainedSeriesMutation> mutations;
        private final int publicationCount;
        private final Throwable failure;
        private final List<RetainedBarMutationPublication> nestedPublications;

        private RetainedBarMutationPublication(final BaseBar bar, final List<RetainedSeriesMutation> mutations,
                final int publicationCount, final Throwable failure) {
            this(bar, mutations, publicationCount, failure, List.of());
        }

        private RetainedBarMutationPublication(final BaseBar bar, final List<RetainedSeriesMutation> mutations,
                final int publicationCount, final Throwable failure,
                final List<RetainedBarMutationPublication> nestedPublications) {
            this.bar = bar;
            this.mutations = mutations;
            this.publicationCount = publicationCount;
            this.failure = failure;
            this.nestedPublications = List.copyOf(nestedPublications);
        }

        private static RetainedBarMutationPublication combine(final RetainedBarMutationPublication primary,
                final List<RetainedBarMutationPublication> nestedPublications) {
            if (nestedPublications.isEmpty()) {
                return primary;
            }
            if (primary == null) {
                return new RetainedBarMutationPublication(null, List.of(), 0, null, nestedPublications);
            }
            return new RetainedBarMutationPublication(primary.bar, primary.mutations, primary.publicationCount,
                    primary.failure, nestedPublications);
        }

        void publish() {
            Throwable publicationFailure = mergeFailures(this.failure, publishCallbacks());
            for (RetainedBarMutationPublication nestedPublication : nestedPublications) {
                try {
                    nestedPublication.publish();
                } catch (RuntimeException | Error cause) {
                    publicationFailure = mergeFailures(publicationFailure, cause);
                }
            }
            if (publicationFailure instanceof RuntimeException exception) {
                throw exception;
            }
            if (publicationFailure instanceof Error error) {
                throw error;
            }
        }

        private Throwable publishCallbacks() {
            Throwable publicationFailure = null;
            for (int publication = 0; publication < publicationCount; publication++) {
                for (RetainedSeriesMutation mutation : mutations) {
                    try {
                        mutation.series().retainedBarMutated(bar, mutation.index());
                    } catch (RuntimeException | Error cause) {
                        publicationFailure = mergeFailures(publicationFailure, cause);
                    }
                }
            }
            return publicationFailure;
        }

        private static Throwable mergeFailures(final Throwable first, final Throwable second) {
            if (first == null) {
                return second;
            }
            if (second == null) {
                return first;
            }
            if (first != second) {
                first.addSuppressed(second);
            }
            return first;
        }
    }

    /**
     * K 线变异的线程局部作用域。这种作用域会延迟嵌套的发布操作，收集被该变异改变的每根 K
     * 线的发布操作，这些操作仅在变异的线程释放了它持有的写租约之后才会执行。
     */
    static final class MutationState {

        private final BaseBar bar;
        private final MutationState nestedPublicationSink;
        private final ConcurrentBarSeries[] leases;
        private List<RetainedBarMutationPublication> nestedPublications;
        private int suppressionDepth;
        private int publicationCount;

        private MutationState(final BaseBar bar, final boolean defersNestedPublication) {
            this.bar = bar;
            this.nestedPublicationSink = defersNestedPublication ? this : null;
            this.leases = NO_WRITE_LEASES;
        }

        private MutationState(final BaseBar bar, final ConcurrentBarSeries[] leases) {
            this.bar = bar;
            this.nestedPublicationSink = this;
            this.leases = leases;
        }

        private MutationState(final BaseBar bar, final MutationState enclosingState) {
            this.bar = bar;
            this.nestedPublicationSink = enclosingState == null ? null : enclosingState.nestedPublicationSink;
            this.leases = NO_WRITE_LEASES;
        }

        private boolean defersNestedPublication() {
            return nestedPublicationSink != null;
        }

        /**
         * @return 那些在变异收集嵌套出版物时持有写锁的系列；它们在运行期间可能会发布。
         */
        private ConcurrentBarSeries[] nestedPublicationLeases() {
            return nestedPublicationSink.leases;
        }

        private void deferNestedPublication(final RetainedBarMutationPublication publication) {
            if (nestedPublicationSink != this) {
                nestedPublicationSink.deferNestedPublication(publication);
                return;
            }
            if (nestedPublications == null) {
                nestedPublications = new ArrayList<>();
            }
            nestedPublications.add(publication);
        }

        private List<RetainedBarMutationPublication> nestedPublications() {
            return nestedPublications == null ? List.of() : nestedPublications;
        }
    }

    /**
     * 一个弱的身份注册可以存储一个序列及其所有保留的索引。共享的 K 线将注册作为弱映射键和值，避免了单独分配身份键。
     */
    private static final class RetainingSeriesRegistration extends WeakReference<BaseBarSeries> {

        private final int identityHash;
        private int firstIndex;
        private NavigableMap<Integer, Boolean> additionalIndexes;

        private RetainingSeriesRegistration(final BaseBarSeries series, final int index) {
            this(series, index, null);
        }

        private RetainingSeriesRegistration(final BaseBarSeries series, final int index,
                final ReferenceQueue<BaseBarSeries> queue) {
            super(series, queue);
            this.identityHash = System.identityHashCode(series);
            this.firstIndex = index;
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        public boolean equals(final Object other) {
            if (other == this) {
                return true;
            }
            if (!(other instanceof RetainingSeriesRegistration registration)) {
                return false;
            }
            final BaseBarSeries series = get();
            return series != null && series == registration.get();
        }

        private void attach(final int index) {
            if (index < firstIndex) {
                indexes().put(firstIndex, Boolean.TRUE);
                firstIndex = index;
            } else if (index > firstIndex) {
                indexes().put(index, Boolean.TRUE);
            }
        }

        private boolean detach(final int index) {
            if (index != firstIndex) {
                if (additionalIndexes != null) {
                    additionalIndexes.remove(index);
                }
                return true;
            }
            if (additionalIndexes == null || additionalIndexes.isEmpty()) {
                return false;
            }
            firstIndex = additionalIndexes.firstKey();
            additionalIndexes.pollFirstEntry();
            return true;
        }

        private int firstIndex() {
            return firstIndex;
        }

        private NavigableMap<Integer, Boolean> indexes() {
            if (additionalIndexes == null) {
                additionalIndexes = new TreeMap<>();
            }
            return additionalIndexes;
        }
    }

    /** K 线周期，例如 1 天或 15 分钟。 */
    private final Duration timePeriod;

    /** K 线周期的起始时间（UTC）。 */
    private final Instant beginTime;

    /** K 线周期的结束时间（UTC）。 */
    private final Instant endTime;

    /** 该周期的开盘价。 */
    private Num openPrice;

    /** 该周期的最高价。 */
    private Num highPrice;

    /** 该周期的最低价。 */
    private Num lowPrice;

    /** 该周期的收盘价。 */
    private Num closePrice;

    /** 该周期的总成交量。 */
    private Num volume;

    /** 该周期的总成交额。 */
    private Num amount;

    /** 该周期的成交笔数。 */
    private long trades;

    /**
     * 构造方法。
     *
     * <ul>
     * <li>如果未提供 {@link #timePeriod}，则将其计算为 {@link #endTime} - {@link #beginTime}。
     * <li>如果未提供 {@link #beginTime}，则将其计算为 {@link #endTime} - {@link #timePeriod}。
     * <li>如果未提供 {@link #endTime}，则将其计算为 {@link #beginTime} + {@link #timePeriod}。
     * </ul>
     *
     * @param timePeriod 时间区间（如果给定了 beginTime 和 endTime 则可选）
     * @param beginTime  K 线周期的开始时间（以 UTC 表示）（如果指定了 endTime，则此为可选字段）
     * @param endTime    K 线周期结束时间（以 UTC 表示）（如果指定了 beginTime，则此项为可选）
     * @param openPrice  该周期的开盘价
     * @param highPrice  该 K 线周期的最高价
     * @param lowPrice   该 K 线周期的最低价
     * @param closePrice 该周期的收盘价
     * @param volume     该周期的总成交量
     * @param amount     该 K 线期间的总交易金额。
     * @param trades     该周期的成交笔数
     * @throws NullPointerException     如果给定或计算出的
     *                                  {@link #timePeriod}、{@link #beginTime} 或
     *                                  {@link #endTime} 值为 {@code null}
     * @throws IllegalArgumentException 如果计算出的 timePeriod 与提供的 beginTime 和 endTime
     *                                  之间的差值不等于提供的
     *                                  timePeriod，如果最高价低于最低价、开盘价或收盘价，如果最低价高于开盘价或收盘价，如果成交量或数量为负数，或者如果交易数量为负数，
     */
    public BaseBar(Duration timePeriod, Instant beginTime, Instant endTime, Num openPrice, Num highPrice, Num lowPrice,
            Num closePrice, Num volume, Num amount, long trades) {
        this(BarValues.of(timePeriod, beginTime, endTime, openPrice, highPrice, lowPrice, closePrice, volume, amount,
                trades));
    }

    private BaseBar(BarValues values) {
        this.timePeriod = values.timePeriod();
        this.beginTime = values.beginTime();
        this.endTime = values.endTime();
        this.openPrice = values.openPrice();
        this.highPrice = values.highPrice();
        this.lowPrice = values.lowPrice();
        this.closePrice = values.closePrice();
        this.volume = values.volume();
        this.amount = values.amount();
        this.trades = values.trades();
    }

    /**
     * 验证 OHLC 不变性：对于每一对非空价格数据，最高价必须大于或等于开盘价和收盘价，最低价必须小于或等于开盘价和收盘价。
     *
     * @param openPrice  开盘价，可能为 {@code null}
     * @param highPrice  最高价，可能为 {@code null}
     * @param lowPrice   低价格，可能为 {@code null}
     * @param closePrice 收盘价，可能为 {@code null}
     * @throws IllegalArgumentException 如果 OHLC 不变性被违反
     */
    private static void validatePrices(Num openPrice, Num highPrice, Num lowPrice, Num closePrice) {
        if (highPrice != null && lowPrice != null && highPrice.isLessThan(lowPrice)) {
            throw new IllegalArgumentException(
                    "High price must be greater than or equal to low price, but was " + highPrice + " < " + lowPrice);
        }
        if (highPrice != null && openPrice != null && highPrice.isLessThan(openPrice)) {
            throw new IllegalArgumentException(
                    "High price must be greater than or equal to open price, but was " + highPrice + " < " + openPrice);
        }
        if (highPrice != null && closePrice != null && highPrice.isLessThan(closePrice)) {
            throw new IllegalArgumentException("High price must be greater than or equal to close price, but was "
                    + highPrice + " < " + closePrice);
        }
        if (lowPrice != null && openPrice != null && lowPrice.isGreaterThan(openPrice)) {
            throw new IllegalArgumentException(
                    "Low price must be less than or equal to open price, but was " + lowPrice + " > " + openPrice);
        }
        if (lowPrice != null && closePrice != null && lowPrice.isGreaterThan(closePrice)) {
            throw new IllegalArgumentException(
                    "Low price must be less than or equal to close price, but was " + lowPrice + " > " + closePrice);
        }
    }

    /**
     * 已验证的构造方法输入。{@link #of} 定义了时间跨度，而规范构造方法则强制要求价格、成交量、数量和交易数量等属性保持不变，因此无效的 K
     * 线会被拒绝。而在 {@code this(...)} 的参数被评估之前，{@code BaseBar} 的实例尚未出现。
     * 因此，失败的构建永远不会留下一个部分初始化的 K 线，供子类（或其终结器）观察。
     */
    private record BarValues(Duration timePeriod, Instant beginTime, Instant endTime, Num openPrice, Num highPrice,
            Num lowPrice, Num closePrice, Num volume, Num amount, long trades) {

        BarValues {
            validatePrices(openPrice, highPrice, lowPrice, closePrice);
            if (volume != null && volume.isNegative()) {
                throw new IllegalArgumentException("Volume cannot be negative, but was " + volume);
            }
            if (amount != null && amount.isNegative()) {
                throw new IllegalArgumentException("Amount cannot be negative, but was " + amount);
            }
            if (trades < 0) {
                throw new IllegalArgumentException("Number of trades cannot be negative, but was " + trades);
            }
        }

        static BarValues of(Duration timePeriod, Instant beginTime, Instant endTime, Num openPrice, Num highPrice,
                Num lowPrice, Num closePrice, Num volume, Num amount, long trades) {
            final Duration resolvedTimePeriod;
            if (timePeriod != null) {
                if (beginTime != null && endTime != null
                        && timePeriod.compareTo(Duration.between(beginTime, endTime)) != 0) {
                    throw new IllegalArgumentException(
                            "The calculated timePeriod between beginTime and endTime does not match the given timePeriod.");
                }
                resolvedTimePeriod = timePeriod;
            } else if (beginTime != null && endTime != null) {
                resolvedTimePeriod = Duration.between(beginTime, endTime);
            } else {
                throw new NullPointerException("Time period cannot be null");
            }

            final Instant resolvedBeginTime;
            if (beginTime == null && endTime != null) {
                resolvedBeginTime = endTime.minus(resolvedTimePeriod);
            } else if (beginTime != null) {
                resolvedBeginTime = beginTime;
            } else {
                throw new NullPointerException("Begin time cannot be null");
            }

            final Instant resolvedEndTime;
            if (beginTime != null && endTime == null) {
                resolvedEndTime = beginTime.plus(resolvedTimePeriod);
            } else if (endTime != null) {
                resolvedEndTime = endTime;
            } else {
                throw new NullPointerException("End time cannot be null");
            }

            return new BarValues(resolvedTimePeriod, resolvedBeginTime, resolvedEndTime, openPrice, highPrice, lowPrice,
                    closePrice, volume, amount, trades);
        }
    }

    void attachToBarSeries(final BaseBarSeries series, final int index) {
        synchronized (this) {
            purgeClearedRetainingSeries();
            if (retainingSeries != null) {
                final RetainingSeriesRegistration registration = findRetainingSeries(series);
                if (registration != null) {
                    registration.attach(index);
                } else {
                    final RetainingSeriesRegistration newRegistration = new RetainingSeriesRegistration(series, index,
                            retainingSeriesQueue);
                    retainingSeries.put(newRegistration, newRegistration);
                }
                return;
            }
            final RetainingSeriesRegistration ownerRegistration = retainingSeriesOwner;
            final BaseBarSeries owner = ownerRegistration == null ? null : ownerRegistration.get();
            if (owner == null) {
                retainingSeriesOwner = new RetainingSeriesRegistration(series, index);
            } else if (owner == series) {
                ownerRegistration.attach(index);
            } else {
                promoteRetainingSeries(owner, ownerRegistration, series, index);
            }
        }
    }

    void detachFromBarSeries(final BaseBarSeries series, final int index) {
        synchronized (this) {
            purgeClearedRetainingSeries();
            if (retainingSeries != null) {
                final RetainingSeriesRegistration registration = findRetainingSeries(series);
                if (registration != null && !registration.detach(index)) {
                    retainingSeries.remove(registration);
                }
                compactRetainingSeries();
            } else if (retainingSeriesOwner != null && retainingSeriesOwner.get() == series
                    && !retainingSeriesOwner.detach(index)) {
                retainingSeriesOwner = null;
            }
        }
    }

    private void promoteRetainingSeries(final BaseBarSeries owner, final RetainingSeriesRegistration ownerRegistration,
            final BaseBarSeries series, final int index) {
        final ReferenceQueue<BaseBarSeries> queue = new ReferenceQueue<>();
        final Map<RetainingSeriesRegistration, RetainingSeriesRegistration> registrations = new HashMap<>(4);
        final RetainingSeriesRegistration existing = new RetainingSeriesRegistration(owner,
                ownerRegistration.firstIndex(), queue);
        existing.additionalIndexes = ownerRegistration.additionalIndexes;
        registrations.put(existing, existing);
        final RetainingSeriesRegistration added = new RetainingSeriesRegistration(series, index, queue);
        registrations.put(added, added);
        retainingSeriesOwner = null;
        retainingSeriesQueue = queue;
        retainingSeries = registrations;
    }

    private RetainingSeriesRegistration findRetainingSeries(final BaseBarSeries series) {
        for (final RetainingSeriesRegistration registration : retainingSeries.keySet()) {
            if (registration.get() == series) {
                return registration;
            }
        }
        return null;
    }

    private void purgeClearedRetainingSeries() {
        if (retainingSeries == null) {
            return;
        }
        RetainingSeriesRegistration cleared;
        while ((cleared = (RetainingSeriesRegistration) retainingSeriesQueue.poll()) != null) {
            retainingSeries.remove(cleared);
        }
        compactRetainingSeries();
    }

    private void compactRetainingSeries() {
        if (retainingSeries == null) {
            return;
        }
        if (retainingSeries.isEmpty()) {
            retainingSeriesOwner = null;
            retainingSeries = null;
            retainingSeriesQueue = null;
        } else if (retainingSeries.size() == 1) {
            retainingSeriesOwner = retainingSeries.values().iterator().next();
            retainingSeries = null;
            retainingSeriesQueue = null;
        }
    }

    @Override
    public Duration getTimePeriod() {
        return timePeriod;
    }

    @Override
    public Instant getBeginTime() {
        return beginTime;
    }

    @Override
    public Instant getEndTime() {
        return endTime;
    }

    @Override
    public Num getOpenPrice() {
        return openPrice;
    }

    @Override
    public Num getHighPrice() {
        return highPrice;
    }

    @Override
    public Num getLowPrice() {
        return lowPrice;
    }

    @Override
    public Num getClosePrice() {
        return closePrice;
    }

    @Override
    public Num getVolume() {
        return volume;
    }

    @Override
    public Num getAmount() {
        return amount;
    }

    @Override
    public long getTrades() {
        return trades;
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * 直接调用由 {@link ConcurrentBarSeries} 实例保留的 K 线，这会在任何字段发生变化之前获取它们的写锁；请参阅
     * {@link #addPrice(Num)}。
     */
    @Override
    public void addTrade(Num tradeVolume, Num tradePrice) {
        final MutationState scope = beginDirectMutation();
        Throwable failure = null;
        try {
            applyTrade(tradeVolume, tradePrice);
            publishRetainedBarMutation();
        } catch (RuntimeException | Error cause) {
            failure = cause;
            throw cause;
        } finally {
            endDirectMutation(scope, failure);
        }
    }

    final synchronized RetainedBarMutationPublication deferAddTrade(final BaseBarSeries origin, final Num tradeVolume,
            final Num tradePrice) {
        final MutationState previousState = MUTATION_STATE.get();
        final MutationState deferredState = new MutationState(this, true);
        Throwable failure = null;
        MUTATION_STATE.set(deferredState);
        try {
            addTrade(tradeVolume, tradePrice);
        } catch (RuntimeException | Error cause) {
            failure = cause;
        } finally {
            if (previousState == null) {
                MUTATION_STATE.remove();
            } else {
                MUTATION_STATE.set(previousState);
            }
        }
        return completeDeferredMutation(previousState, deferredState, origin, failure);
    }

    final synchronized RetainedBarMutationPublication deferAddPrice(final BaseBarSeries origin, final Num price) {
        final MutationState previousState = MUTATION_STATE.get();
        final MutationState deferredState = new MutationState(this, true);
        Throwable failure = null;
        MUTATION_STATE.set(deferredState);
        try {
            addPrice(price);
        } catch (RuntimeException | Error cause) {
            failure = cause;
        } finally {
            if (previousState == null) {
                MUTATION_STATE.remove();
            } else {
                MUTATION_STATE.set(previousState);
            }
        }
        return completeDeferredMutation(previousState, deferredState, origin, failure);
    }

    private RetainedBarMutationPublication completeDeferredMutation(final MutationState previousState,
            final MutationState deferredState, final BaseBarSeries origin, final Throwable failure) {
        final boolean nestedMutation = previousState != null && previousState.defersNestedPublication();
        // 子类覆盖和部分失败可能在不发布的情况下发生变化。
        // 为每个保留的系列匹配原始系列的备用方案。
        final int publicationCount = Math.max(1, deferredState.publicationCount);
        final RetainedBarMutationPublication primaryPublication = captureRetainedBarMutation(publicationCount, origin,
                deferredState.leases, failure);
        final RetainedBarMutationPublication publication = RetainedBarMutationPublication.combine(primaryPublication,
                deferredState.nestedPublications());
        if (nestedMutation) {
            if (publication != null) {
                previousState.deferNestedPublication(publication);
            }
            if (failure != null) {
                rethrow(failure);
            }
            return null;
        }
        return publication;
    }

    private static void rethrow(final Throwable failure) {
        if (failure instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        throw (Error) failure;
    }

    private MutationState currentMutationState() {
        final MutationState state = MUTATION_STATE.get();
        return state != null && state.bar == this ? state : null;
    }

    /**
     * 对交易应用常见的 OHLCV 更新，而不发布其保留的 K 线变化。添加交易字段的子类在发布完整更新之前会调用此操作。
     */
    @SuppressFBWarnings(value = "AT_NONATOMIC_OPERATIONS_ON_SHARED_VARIABLE", justification = "BaseBar mutators are intentionally mutable; concurrent callers must synchronize at the series boundary.")
    final void applyTrade(Num tradeVolume, Num tradePrice) {
        final MutationState previousState = MUTATION_STATE.get();
        MutationState state = currentMutationState();
        final boolean temporaryState = state == null;
        if (temporaryState) {
            state = new MutationState(this, previousState);
            MUTATION_STATE.set(state);
        }
        try {
            state.suppressionDepth++;
            try {
                addPrice(tradePrice);
            } finally {
                state.suppressionDepth--;
                if (temporaryState) {
                    if (previousState == null) {
                        MUTATION_STATE.remove();
                    } else {
                        MUTATION_STATE.set(previousState);
                    }
                }
            }
            volume = volume.plus(tradeVolume);
            amount = amount.plus(tradeVolume.multipliedBy(tradePrice));
            trades++;
        } catch (RuntimeException | Error failure) {
            // 在抛出之前，价格钩子可以更改 OHLC。首先恢复包围的作用域，以便直接和嵌套的调用通过其接收器进行发布。
            publishRetainedBarMutationAfterFailure(failure);
            throw failure;
        }
    }

    final void publishRetainedBarMutationAfterFailure(final Throwable failure) {
        try {
            publishRetainedBarMutation();
        } catch (RuntimeException | Error notificationFailure) {
            if (notificationFailure != failure) {
                failure.addSuppressed(notificationFailure);
            }
        }
    }

    /**
     * 将价格添加到 K 线中，将现有的开盘价和收盘价合并到新初始化的极值中，以确保 OHLC 属性在每次突变路径中保持不变。
     *
     * <p>
     * 直接调用了由 {@link ConcurrentBarSeries} 实例保留的 K
     * 线，在修改任何字段之前，会先获取每个序列的写锁，并在释放锁之前将变更信息发布给这些序列。
     * 持有系列读取锁的读者因此永远无法看到在之前的歷史修订版本下的新值，而调用操作则等待这些读者完成操作。
     * 锁的获取按照序列创建的顺序进行，调用一个锁时不会等待另一个锁，因此多个序列共享的 K 线在并发状态下进行突变时，不会互相造成死锁。 在
     * {@link ConcurrentBarSeries#withWriteLock(Runnable)} 内或另一根 K
     * 线突变中进行的调用不会进一步锁定：包含的操作已经对其系列进行了序列化，并在最外层的租约释放后发布其他系列。 仅由
     * {@link BaseBarSeries} 实例保留的 K 线，或者没有系列保留的 K 线，不会占用锁资源。
     *
     * <p>
     * 该保证涵盖在锁定状态下仍保留该 K 线的系列。 一个系列在之后开始保留它，而一个伴随的 K
     * 线序列，以及一个子类也发生变化，这些在锁被释放后才会被公布：在此期间，等待它们的锁可能会与一个持有它们的突变导致死锁。 因此，读者可以在更新过程中看到该
     * K 线。 另一根 K 线没有锁定，也没有被原子化地更改。
     */
    @Override
    public void addPrice(Num price) {
        final MutationState scope = beginDirectMutation();
        Throwable failure = null;
        try {
            applyTradePrice(price);
            final MutationState state = currentMutationState();
            if (state == null || state.suppressionDepth == 0) {
                publishRetainedBarMutation();
            }
        } catch (RuntimeException | Error cause) {
            failure = cause;
            publishRetainedBarMutationAfterFailure(cause);
            throw cause;
        } finally {
            endDirectMutation(scope, failure);
        }
    }

    private void applyTradePrice(Num price) {
        if (openPrice == null) {
            openPrice = price;
        }
        final Num priorClose = closePrice;
        closePrice = price;
        if (highPrice == null) {
            highPrice = price;
            if (openPrice.isGreaterThan(highPrice)) {
                highPrice = openPrice;
            }
            if (priorClose != null && priorClose.isGreaterThan(highPrice)) {
                highPrice = priorClose;
            }
        } else if (highPrice.isLessThan(price)) {
            highPrice = price;
        }
        if (lowPrice == null) {
            lowPrice = price;
            if (openPrice.isLessThan(lowPrice)) {
                lowPrice = openPrice;
            }
            if (priorClose != null && priorClose.isLessThan(lowPrice)) {
                lowPrice = priorClose;
            }
        } else if (lowPrice.isGreaterThan(price)) {
            lowPrice = price;
        }
    }

    /**
     * 验证反序列化状态，确保由外部或旧版本调用者编写的序列化 K 线、指标和索引在反序列化过程中符合领域不变量（时间属性、OHLC
     * 不变量、非负成交量/金额/交易数量）。
     *
     * @param stream 对象流
     * @throws IOException            如果反序列化失败
     * @throws ClassNotFoundException 如果序列化类不可用
     * @throws InvalidObjectException 如果任何序列化字段违反了领域不变量，或者 OHLC 数值实现无法进行比较
     */
    private void readObject(ObjectInputStream stream) throws IOException, ClassNotFoundException {
        stream.defaultReadObject();
        retainingSeriesOwner = null;
        retainingSeries = null;
        retainingSeriesQueue = null;
        if (timePeriod == null || beginTime == null || endTime == null) {
            throw new InvalidObjectException("Time period, begin time, and end time must not be null");
        }
        if (timePeriod.compareTo(Duration.between(beginTime, endTime)) != 0) {
            throw new InvalidObjectException(
                    "The calculated timePeriod between beginTime and endTime does not match the given timePeriod.");
        }
        try {
            validatePrices(openPrice, highPrice, lowPrice, closePrice);
        } catch (IllegalArgumentException | ClassCastException e) {
            final InvalidObjectException invalid = new InvalidObjectException(
                    "Serialized bar violates the OHLC invariant: " + e.getMessage());
            invalid.initCause(e);
            throw invalid;
        }
        if (volume != null && volume.isNegative()) {
            throw new InvalidObjectException("Volume cannot be negative, but was " + volume);
        }
        if (amount != null && amount.isNegative()) {
            throw new InvalidObjectException("Amount cannot be negative, but was " + amount);
        }
        if (trades < 0) {
            throw new InvalidObjectException("Number of trades cannot be negative, but was " + trades);
        }
    }

    /**
     * 通过锁定所有 {@link ConcurrentBarSeries} 的写锁来直接修改当前条目的内容，这样修改过程及其历史版本就会对阅读这些序列的人可见。
     * 当进行一系列操作时，如果某个封闭 {@link ConcurrentBarSeries#withWriteLock(Runnable)}
     * 租赁或此线程上的其他 K 线突变已经涵盖了该突变，则不会采取任何行动；而对于仅由 {@link BaseBarSeries} 实例或没有系列操作的 K
     * 线，则不会采取任何行动。
     *
     * <p>
     * 在锁定时开始保留该 K 线的系列，也会被锁定。而在之后开始保留的系列，则只有在锁定时释放后才会被发布，就像其他 K 线的系列一样，其状态会发生变化。
     *
     * @return 传递给 {@link #endDirectMutation} 的范围，如果未采取锁定措施，则传递给 {@code null}
     */
    final MutationState beginDirectMutation() {
        if (MUTATION_STATE.get() != null || ConcurrentBarSeries.isDeferringRetainedMutationCallbacks()) {
            return null;
        }
        ConcurrentBarSeries[] leases = concurrentRetainingSeries();
        while (leases.length > 0) {
            acquireWriteLeases(leases);
            if (!isRetainedByUnleasedConcurrentSeries(leases)) {
                final MutationState scope = new MutationState(this, leases);
                MUTATION_STATE.set(scope);
                return scope;
            }
            releaseWriteLeases(leases, leases.length);
            leases = concurrentRetainingSeries();
        }
        return null;
    }

    /**
     * 终止直接突变。将突变所持有的锁发布到该系列中，并在释放之前发布到其他所有系列中；在等待另一个系列的锁时，持有这些锁可能会导致与持有该锁的突变发生死锁。
     *
     * @param scope   {@link #beginDirectMutation()} 返回的范围
     * @param failure 该突变的失败以 {@code null} 结束；在发布后会被丢弃，发布失败的情况会被合并到其中
     */
    final void endDirectMutation(final MutationState scope, final Throwable failure) {
        if (scope == null) {
            return;
        }
        MUTATION_STATE.remove();
        final RetainedBarMutationPublication publication;
        try {
            publication = completeDeferredMutation(null, scope, null, failure);
        } finally {
            releaseWriteLeases(scope.leases, scope.leases.length);
        }
        publication.publish();
    }

    /**
     * 在持有另一个锁的情况下，会立即获取当前锁；因此，多个序列共享的 K
     * 线在并发时发生的突变无法在循环中等待对方。在争用状态下，所有锁都会被释放，然后等待正在争用的锁，获取过程重新开始。按照创建顺序的第一个锁开始，使得竞争中的突变在同一锁上排队，这样总能有一个突变能够继续下去。
     */
    private static void acquireWriteLeases(final ConcurrentBarSeries[] series) {
        while (true) {
            series[0].lockForRetainedMutation();
            int acquired = 1;
            while (acquired < series.length && series[acquired].tryLockForRetainedMutation()) {
                acquired++;
            }
            if (acquired == series.length) {
                return;
            }
            releaseWriteLeases(series, acquired);
            final ConcurrentBarSeries contended = series[acquired];
            contended.lockForRetainedMutation();
            contended.unlockAfterRetainedMutation();
        }
    }

    private static void releaseWriteLeases(final ConcurrentBarSeries[] series, final int count) {
        for (int index = count - 1; index >= 0; index--) {
            series[index].unlockAfterRetainedMutation();
        }
    }

    private static boolean isLeased(final BaseBarSeries series, final ConcurrentBarSeries[] leases) {
        for (final ConcurrentBarSeries lease : leases) {
            if (lease == series) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return 无论是不在 {@code leases} 中的同时进行的交易序列，是否保留此 K 线；
     */
    private boolean isRetainedByUnleasedConcurrentSeries(final ConcurrentBarSeries[] leases) {
        synchronized (this) {
            if (retainingSeries == null) {
                return retainingSeriesOwner != null && retainingSeriesOwner.get() instanceof ConcurrentBarSeries owner
                        && !isLeased(owner, leases);
            }
            for (final RetainingSeriesRegistration registration : retainingSeries.keySet()) {
                if (registration.get() instanceof ConcurrentBarSeries concurrent && !isLeased(concurrent, leases)) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * 快照保留了当前并发的系列，并以锁定顺序保存此根 K 线。根 K
     * 线监控仅用于快照操作：系列操作在访问此监控之前会获取写锁，因此在保持锁定状态下锁定一个系列会破坏这种顺序。
     */
    private ConcurrentBarSeries[] concurrentRetainingSeries() {
        synchronized (this) {
            purgeClearedRetainingSeries();
            if (retainingSeries == null) {
                final BaseBarSeries owner = retainingSeriesOwner == null ? null : retainingSeriesOwner.get();
                return owner instanceof ConcurrentBarSeries concurrentOwner
                        ? new ConcurrentBarSeries[] { concurrentOwner }
                        : NO_WRITE_LEASES;
            }
            final ConcurrentBarSeries[] concurrentSeries = new ConcurrentBarSeries[retainingSeries.size()];
            int count = 0;
            for (final RetainingSeriesRegistration registration : retainingSeries.keySet()) {
                if (registration.get() instanceof ConcurrentBarSeries concurrent) {
                    concurrentSeries[count++] = concurrent;
                }
            }
            if (count == 0) {
                return NO_WRITE_LEASES;
            }
            if (count > 1) {
                Arrays.sort(concurrentSeries, 0, count, LEASE_ORDER);
            }
            return count == concurrentSeries.length ? concurrentSeries : Arrays.copyOf(concurrentSeries, count);
        }
    }

    final void publishRetainedBarMutation() {
        final MutationState state = currentMutationState();
        if (state != null) {
            state.publicationCount++;
            return;
        }
        final MutationState deferredState = MUTATION_STATE.get();
        if (deferredState != null && deferredState.defersNestedPublication()) {
            deferredState.deferNestedPublication(
                    captureRetainedBarMutation(1, null, deferredState.nestedPublicationLeases(), null));
            return;
        }
        captureRetainedBarMutation(1, null, NO_WRITE_LEASES, null).publish();
    }

    private RetainedBarMutationPublication captureRetainedBarMutation(final int publicationCount,
            final BaseBarSeries origin, final ConcurrentBarSeries[] leases, final Throwable failure) {
        final List<RetainedSeriesMutation> mutations;
        synchronized (this) {
            purgeClearedRetainingSeries();
            if (retainingSeriesOwner == null && retainingSeries == null) {
                mutations = List.of();
            } else {
                final int registrationCount = retainingSeries == null ? 1 : retainingSeries.size();
                mutations = new ArrayList<>(registrationCount);
                if (retainingSeries == null) {
                    final BaseBarSeries series = retainingSeriesOwner.get();
                    if (series != null) {
                        mutations.add(new RetainedSeriesMutation(series, retainingSeriesOwner.firstIndex()));
                    }
                } else {
                    retainingSeries.forEach((registration, ignored) -> {
                        final BaseBarSeries series = registration.get();
                        if (series != null) {
                            mutations.add(new RetainedSeriesMutation(series, registration.firstIndex()));
                        }
                    });
                }
            }
        }
        // 原始系列和租赁系列在完整变更期间会保持写锁状态：在解锁之前会发布它们的修订版本。等待其他系列在此处的锁可能会与持有该锁的变更操作产生死锁，因此这些回调会在释放后留在发布函数中，供调用者调用。
        Throwable publicationFailure = failure;
        if (origin != null || leases.length > 0) {
            final Iterator<RetainedSeriesMutation> iterator = mutations.iterator();
            while (iterator.hasNext()) {
                final RetainedSeriesMutation mutation = iterator.next();
                final BaseBarSeries series = mutation.series();
                if (series != origin && !isLeased(series, leases)) {
                    continue;
                }
                iterator.remove();
                for (int publication = 0; publication < publicationCount; publication++) {
                    try {
                        series.retainedBarMutated(this, mutation.index());
                    } catch (RuntimeException | Error cause) {
                        publicationFailure = RetainedBarMutationPublication.mergeFailures(publicationFailure, cause);
                    }
                }
            }
        }
        return new RetainedBarMutationPublication(this, mutations, publicationCount, publicationFailure);
    }

    /**
     * @return {end time, close price, open price, low price, high price, volume}
     */
    @Override
    public String toString() {
        return String.format(
                "{end time: %1s, close price: %2s, open price: %3s, low price: %4s high price: %5s, volume: %6s}",
                endTime, closePrice, openPrice, lowPrice, highPrice, volume);
    }

    @Override
    public int hashCode() {
        return Objects.hash(beginTime, endTime, timePeriod, openPrice, highPrice, lowPrice, closePrice, volume, amount,
                trades);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj)
            return true;
        if (obj == null || getClass() != obj.getClass())
            return false;
        final BaseBar other = (BaseBar) obj;
        return Objects.equals(beginTime, other.beginTime) && Objects.equals(endTime, other.endTime)
                && Objects.equals(timePeriod, other.timePeriod) && Objects.equals(openPrice, other.openPrice)
                && Objects.equals(highPrice, other.highPrice) && Objects.equals(lowPrice, other.lowPrice)
                && Objects.equals(closePrice, other.closePrice) && Objects.equals(volume, other.volume)
                && Objects.equals(amount, other.amount) && trades == other.trades;
    }
}
