/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import java.io.Serial;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicIntegerFieldUpdater;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BarSeries.BarSeriesChangeSnapshot;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

/**
 * 带缓存的 {@link Indicator 指标}。
 *
 * <p>
 * 缓存指标的计算结果，避免重复计算同一索引处的值，显著加快读取速度。对于依赖其他指标值的指标，尤其建议使用缓存。嵌套指标可多次调用
 * {@link #getValue(int)}，无需反复执行 {@link #calculate(int)}。
 *
 * <p>
 * 设置 {@code maximumBarCount} 后，本实现使用环形缓冲区，以 O(1)
 * 的时间复杂度移除旧数据。针对读取优化的锁机制可提升缓存命中时的并发性能。
 *
 * <p>
 * 如果序列当前容量小于
 * {@link #getCountOfUnstableBars()}，下次读取指标值时会记录提示性警告。每个实例对每种容量只警告一次，构造后设置的容量也适用。两者相等时不警告。警告不会中断递推、更改预热结果或重建已丢弃的原始输入。要保留从初值开始的计算历史，必须在所需输入仍可用时持续读取递归指标。
 *
 * <h2>线程安全</h2>
 * <p>
 * 本类是线程安全的。并发读取已缓存值时，优先使用类似顺序锁校验的无锁读取路径。缓存未命中或修改数据时才获取相应的锁。实现支持重入，因此递归指标可以在
 * {@link #calculate(int)} 内调用 {@link #getValue(int)}，不会因此发生死锁。
 *
 * <p>
 * <strong>注意：</strong> 与先前版本不同，此类不再通过 {@code synchronized}
 * 方法提供外部锁定。过去依赖对指标实例加锁来保证原子性的代码必须改用显式外部同步。
 */
public abstract class CachedIndicator<T> extends AbstractIndicator<T> {

    /**
     * 在尝试进行乐观的重新计算之前，会先尝试对一系列不断变化的头部或历史数据进行重新计算。
     *
     * @since 0.30.2
     */
    protected static final int MAX_SERIES_CHANGE_RETRIES = 1_000;

    /**
     * 在独立计算之前，等待并发的最后一根 K 线计算完成所需的最长时间（以毫秒为单位）。这可以防止当拥有该线程的进程死亡或遇到意外问题时出现无限期的挂起。
     */
    private static final long LAST_BAR_WAIT_TIMEOUT_MS = 5000;

    /** 环形缓冲器支持的缓存。 */
    private final CachedBuffer<T> cache;
    private final long lastBarWaitTimeoutMs;
    private final AtomicReference<BarSeriesChangeSnapshot> observedSeriesSnapshot;
    /**
     * 用于直接从 {@link BarSeries} 构建的指标的公共空源数组。
     */
    private static final Indicator<?>[] NO_SOURCES = new Indicator<?>[0];

    private static final DependencyObservation[] NO_OBSERVATIONS = new DependencyObservation[0];

    /**
     * 每个线程的源遍历上下文。它保留了虚拟缓存层覆盖的修改，而嵌套的基础缓存指标则共享其访问集。
     */
    private static final ThreadLocal<Set<Indicator<?>>> HEAD_ADVANCE_VISITED = new ThreadLocal<>();

    /**
     * 在窗口起点前移需要协调的线程系列中，或者当 {@code null}
     * 未知时。一个明确的完全无效钩子会声明被钩住的指标自身系列中的不连续性，因此只有在该系列是推进的系列时，这个无效钩子才会被遵守。
     */
    private static final ThreadLocal<BarSeries> HEAD_ADVANCED_SERIES = new ThreadLocal<>();

    /**
     * 在窗口起点前移时，那些源指标的全部无效性会传播到此指标上（参见
     * {@link #minimumCacheableIndexAfterHeadAdvance(int)}）。如果直接由 {@link BarSeries}
     * 构建，则该指标为空。
     */
    private final Indicator<?>[] sourceIndicators;

    /**
     * 源查找边界，遍历递归源和未缓存的委托对象到它们的输入，并在非递归的缓存策略所有者处停止。
     */
    private final Indicator<?>[] sourceLookbackIndicators;

    /**
     * 按支持系列对交叉系列依赖进行分组，因此，如果依赖系列发生变化——而不仅仅是该指标自身的系列发生变化——则会使之前根据依赖状态计算出的缓存值失效（参见
     * {@link #synchronizeCacheWithSeries(BarSeries)}）。当每个依赖都由该指标自身的系列支持时，该字段为空。
     */
    private final ObservedSeries[] observedDependencySeries;

    private final IntFunction<T> calculator = this::calculateTracked;
    private final IntConsumer computedIndexRecorder = this::updateHighestResultIndex;

    private static final AtomicIntegerFieldUpdater<CachedIndicator> HIGHEST_RESULT_INDEX_UPDATER = AtomicIntegerFieldUpdater
            .newUpdater(CachedIndicator.class, "highestResultIndex");

    /**
     * 应该始终为缓存中最后一个（计算得到的）结果的索引。 因子类访问而暴露（例如，RecursiveCachedIndicator）。
     */
    protected volatile int highestResultIndex = -1;

    /** 锁定保护最后一根 K 线缓存检查+计算序列。 */
    private final Object lastBarLock = new Object();

    // 最后一条缓存状态
    private boolean lastBarComputationInProgress;
    private int lastBarComputationIndex = -1;
    private long lastBarCacheInvalidationCount;
    private volatile LastBarState lastBarState;
    private volatile T lastBarCachedResult;
    private volatile int lastBarCachedIndex = -1;

    // 第一可用 K 线缓存状态（适用于索引小于 removedBarsCount 的情况）
    private final Object firstBarLock = new Object();
    private volatile int firstBarCachedRemovedBarsCount = -1;
    private volatile boolean firstBarHasCachedResult;
    private volatile T firstBarCachedResult;

    /** 诊断状态，与指标的序列化配置无关。 */
    private transient Set<Integer> warnedMaximumBarCounts;
    private transient volatile int lastWarnedMaximumBarCount;

    private static boolean equalsNum(Num left, Num right) {
        return left == right || (left != null && left.equals(right));
    }

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    protected CachedIndicator(BarSeries series) {
        this(validatedConfig(series, LAST_BAR_WAIT_TIMEOUT_MS), NO_SOURCES);
    }

    CachedIndicator(BarSeries series, long lastBarWaitTimeoutMs) {
        this(validatedConfig(series, lastBarWaitTimeoutMs), NO_SOURCES);
    }

    private CachedIndicator(Config config, Indicator<?>[] sourceIndicators) {
        super(config.series());
        final BarSeriesChangeSnapshot snapshot = config.snapshot();
        this.cache = CachedBuffer.of(snapshot.maximumBarCount());
        this.lastBarWaitTimeoutMs = config.lastBarWaitTimeoutMs();
        this.observedSeriesSnapshot = new AtomicReference<>(snapshot);
        this.sourceIndicators = sourceIndicators;
        this.sourceLookbackIndicators = collectSourceLookbackIndicators(sourceIndicators);
        this.observedDependencySeries = collectObservedDependencySeries(config.series(), sourceIndicators);
    }

    private static Indicator<?>[] collectSourceLookbackIndicators(Indicator<?>[] sources) {
        if (sources.length == 0) {
            return NO_SOURCES;
        }
        List<Indicator<?>> frontier = new ArrayList<>();
        Set<Indicator<?>> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Indicator<?>> pending = new ArrayDeque<>();
        Collections.addAll(pending, sources);
        while (!pending.isEmpty()) {
            Indicator<?> source = pending.removeLast();
            if (!visited.add(source)) {
                continue;
            }
            if (source instanceof CachedIndicator<?> cached && !cached.hasRecursiveDependencies()) {
                frontier.add(source);
                continue;
            }
            List<Indicator<?>> dependencies = source.getDependencies();
            // 非缓存的委托没有自己的保留窗口。它们继承的预热计数不得覆盖实时递归输入。
            if (source instanceof CachedIndicator<?> || dependencies.isEmpty()) {
                frontier.add(source);
            }
            for (Indicator<?> dependency : dependencies) {
                pending.addLast(dependency);
            }
        }
        return frontier.toArray(NO_SOURCES);
    }

    private static Config validatedConfig(BarSeries series, long lastBarWaitTimeoutMs) {
        if (lastBarWaitTimeoutMs <= 0) {
            throw new IllegalArgumentException("Last-bar wait timeout must be positive");
        }
        final BarSeriesChangeSnapshot snapshot = series.getBarSeriesChangeSnapshot(-1L);
        if (snapshot.maximumBarCount() <= 0) {
            throw new IllegalArgumentException("Maximum bar count must be strictly positive");
        }
        return new Config(series, snapshot, lastBarWaitTimeoutMs);
    }

    /**
     * 将每个源图节点按其支持的系列进行分组，移除由 {@code backingSeries} 本身支持的节点（这些节点通过主系列快照路径进行合并）。 该路径在
     * {@link Indicator#getDependencies()} 处反复遍历，因此隐藏在中间包装层后面的跨系列源仍然会产生一个观测结果。
     * 在身份分组之前，系列对象会被解包，因此源代码的只读视图仍然保留在主要的快照路径上。 需要比较相等的不同系列，其观测值不得合并。
     */
    private static ObservedSeries[] collectObservedDependencySeries(BarSeries backingSeries,
            Indicator<?>[] sourceIndicators) {
        BarSeries unwrappedBackingSeries = AbstractIndicator.unwrapBarSeries(backingSeries);
        List<ObservedSeries> observed = new ArrayList<>(sourceIndicators.length);
        Set<Indicator<?>> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Indicator<?>> pendingSources = new ArrayDeque<>();
        for (Indicator<?> source : sourceIndicators) {
            pendingSources.addLast(source);
        }
        while (!pendingSources.isEmpty()) {
            Indicator<?> source = pendingSources.removeLast();
            if (!visited.add(source)) {
                continue;
            }
            BarSeries sourceSeries = AbstractIndicator.unwrapBarSeries(source.getBarSeries());
            if (sourceSeries != unwrappedBackingSeries) {
                ObservedSeries group = findBySeriesIdentity(observed, sourceSeries);
                if (group == null) {
                    group = new ObservedSeries(sourceSeries);
                    observed.add(group);
                }
            }
            for (Indicator<?> dependency : source.getDependencies()) {
                pendingSources.addLast(dependency);
            }
        }
        return observed.toArray(new ObservedSeries[0]);
    }

    private static ObservedSeries findBySeriesIdentity(List<ObservedSeries> observed, BarSeries series) {
        for (ObservedSeries group : observed) {
            if (group.series == series) {
                return group;
            }
        }
        return null;
    }

    /**
     * 一个跨系列依赖关系观察：依赖系列以及最后应用的结构化和最后一根 K 线的状态，被保存在一个可更新的 CAS 引用中。
     */
    private static final class ObservedSeries {
        @Serial
        private static final long serialVersionUID = 1L;
        private final BarSeries series;
        private final AtomicReference<ObservedSeriesState> observedState;

        ObservedSeries(BarSeries series) {
            this.series = series;
            this.observedState = new AtomicReference<>(ObservedSeriesState.capture(series, -1L));
        }
    }

    private record ObservedSeriesState(BarSeriesChangeSnapshot snapshot, LastBarState lastBar) {

        private static ObservedSeriesState capture(BarSeries series, long sinceRevision) {
            BarSeriesChangeSnapshot snapshot = series.getBarSeriesChangeSnapshot(sinceRevision);
            return new ObservedSeriesState(snapshot, LastBarState.capture(series, snapshot.endIndex()));
        }
    }

    /**
     * 识别依赖关系的可变性最后一根 K 线。K 线的变化不会发布
     * {@link BarSeriesChangeSnapshot}，因此跨序列的观测结果会保留这一特征，同时也会保留结构快照。
     */
    private record LastBarState(Bar bar, long tradeCount, Num openPrice, Num highPrice, Num lowPrice, Num closePrice,
            Num volume, Num amount) {

        private static LastBarState capture(BarSeries series, int endIndex) {
            if (endIndex < 0) {
                return new LastBarState(null, 0L, null, null, null, null, null, null);
            }
            Bar bar = series.getLastBar();
            try {
                return new LastBarState(bar, bar.getTrades(), bar.getOpenPrice(), bar.getHighPrice(), bar.getLowPrice(),
                        bar.getClosePrice(), bar.getVolume(), bar.getAmount());
            } catch (RuntimeException uncapturable) {
                // 如果某个条目的访问器抛出异常（例如，一个非有限模拟对象中的空字段），则无法对其进行指纹识别。返回 null
                // 可以告诉调用者该状态未知：绝不要提供最后一次条目的缓存命中结果，并认为依赖项已发生变化。
                return null;
            }
        }

        private boolean isSameAs(LastBarState other) {
            return other != null && bar == other.bar && tradeCount == other.tradeCount
                    && equalsNum(openPrice, other.openPrice) && equalsNum(highPrice, other.highPrice)
                    && equalsNum(lowPrice, other.lowPrice) && equalsNum(closePrice, other.closePrice)
                    && equalsNum(volume, other.volume) && equalsNum(amount, other.amount);
        }

        /**
         * 保留的 K 线是否仍然携带了被捕获的“指纹”。如果 K 线偏离了终端位置，并且未能通过此检查，那么在捕获后该 K
         * 线会发生变异，因此从其变异前的状态计算出的数值将不再准确。
         */
        private boolean isIntact() {
            return bar == null || (bar.getTrades() == tradeCount && equalsNum(openPrice, bar.getOpenPrice())
                    && equalsNum(highPrice, bar.getHighPrice()) && equalsNum(lowPrice, bar.getLowPrice())
                    && equalsNum(closePrice, bar.getClosePrice()) && equalsNum(volume, bar.getVolume())
                    && equalsNum(amount, bar.getAmount()));
        }
    }

    /**
     * 构造方法。
     *
     * @param indicator 一个相关的指标（带有 K 线序列）；保留这样的指标可以使得全尾无效条件能够应用到该指标中
     */
    protected CachedIndicator(Indicator<?> indicator) {
        this(validatedConfig(indicator, LAST_BAR_WAIT_TIMEOUT_MS), new Indicator<?>[] { indicator });
    }

    /**
     * 用于从相关指标的数组中提取数据的指标构造方法。
     *
     * @param sourceIndicators 相关的指标被保留，因此完全无效的无效操作会传播到该指标
     * @since 0.24.2
     */
    protected CachedIndicator(Indicator<?>[] sourceIndicators) {
        this(validatedConfig(sourceIndicators, LAST_BAR_WAIT_TIMEOUT_MS), sourceIndicators);
    }

    /**
     * 用于与特定 K 线序列相关联的指标构造方法，该构造方法还用于读取相关的指标。
     *
     * <p>
     * 该序列成为该指标的背景序列，因此计算时会直接读取其 K 线数据，而依赖项则可能由其他序列作为背景。
     * 依赖关系被保留，因此完全无效化操作会传播到此指标在窗口起点前移时的表现。
     *
     * <p>
     * 源变化直接使用其绝对索引来使消费者缓存无效；不存在隐式的时间或偏移映射。
     * 在读取同一索引下的不同系列数据时，调用者必须确保每个源数据中的索引都是有效的，并且能够表示相应的观测值。
     * {@link org.ta4j.core.BaseBarSeries} 版本会返回第一个被移除的 K 线，其索引为非负值；这可能会引入未来数据。
     * 不同的保留头、容量或最终索引本身并不意味着不兼容的坐标，而相同的范围也不能证明对应关系。
     *
     * @param series       支持 K 线序列
     * @param dependencies 相关的指标被保留，因此完全无效的无效操作会传播到该指标
     * @since 0.24.2
     */
    protected CachedIndicator(BarSeries series, Indicator<?>... dependencies) {
        this(validatedConfig(Objects.requireNonNull(series, "series"), LAST_BAR_WAIT_TIMEOUT_MS),
                validatedDependencies(dependencies));
    }

    private static Indicator<?>[] validatedDependencies(Indicator<?>... dependencies) {
        Indicator<?>[] validated = Objects.requireNonNull(dependencies, "dependencies");
        for (Indicator<?> dependency : validated) {
            Objects.requireNonNull(dependency, "dependency");
        }
        return validated;
    }

    /**
     * 用于从多个相关指标中读取数据的指标构造方法。
     *
     * @param firstSource       一个相关的指标（带有 K 线序列）；保留这样的指标可以使得全尾无效条件能够应用到该指标中
     * @param additionalSources 其他相关的指标也保留用于相同的传播
     * @since 0.24.2
     */
    protected CachedIndicator(Indicator<?> firstSource, Indicator<?>... additionalSources) {
        this(validatedConfig(firstSource, additionalSources, LAST_BAR_WAIT_TIMEOUT_MS),
                flattened(firstSource, additionalSources));
    }

    private static Indicator<?>[] flattened(Indicator<?> firstSource, Indicator<?>[] additionalSources) {
        Indicator<?>[] sources = new Indicator<?>[additionalSources.length + 1];
        sources[0] = firstSource;
        System.arraycopy(additionalSources, 0, sources, 1, additionalSources.length);
        return sources;
    }

    /**
     * 返回该指标所读取的源指标，按注册顺序排列。 全尾无效性在系列窗口起点前移时通过这些来源传播，因此报告它们能够确保依赖关系的正确传递。
     *
     * @return 已注册的来源指标；当直接从 {@link BarSeries} 构建时为空
     * @since 0.24.2
     */
    @Override
    public List<Indicator<?>> getDependencies() {
        return List.<Indicator<?>>of(sourceIndicators);
    }

    private record Config(BarSeries series, BarSeriesChangeSnapshot snapshot, long lastBarWaitTimeoutMs) {
    }

    private static Config validatedConfig(Indicator<?> indicator, long lastBarWaitTimeoutMs) {
        return validatedConfig(Objects.requireNonNull(indicator, "indicator").getBarSeries(), lastBarWaitTimeoutMs);
    }

    private static Config validatedConfig(Indicator<?>[] sourceIndicators, long lastBarWaitTimeoutMs) {
        Indicator<?>[] nonNullSourceIndicators = Objects.requireNonNull(sourceIndicators, "sourceIndicators");
        return validatedConfig(nonNullSourceIndicators[0], nonNullSourceIndicators, lastBarWaitTimeoutMs);
    }

    private static Config validatedConfig(Indicator<?> firstSource, Indicator<?>[] additionalSources,
            long lastBarWaitTimeoutMs) {
        // 现有的验证器需要第二个源。重复使用第一个源可以验证所有已注册的源，而无需复制变元。
        return validatedConfig(IndicatorUtils.requireSameSeries(firstSource, firstSource, additionalSources),
                lastBarWaitTimeoutMs);
    }

    /**
     * @param index K 线索引
     * @return 指标值
     */
    protected abstract T calculate(int index);

    @Override
    public T getValue(int index) {
        BarSeries series = getBarSeries();
        BarSeriesChangeSnapshot snapshot = synchronizeCacheWithSeries(series);
        T cached = cachedValueOrMiss(index, snapshot);
        if (!isCacheMiss(cached)) {
            return cached;
        }
        TransientScope scope = enterTransientScope();
        try {
            return getValueTracked(index, series, snapshot);
        } catch (TransientResult transientResult) {
            @SuppressWarnings("unchecked")
            T value = (T) transientResult.value;
            return value;
        } finally {
            exitTransientScope(scope);
        }
    }

    /**
     * 当 {@link #cachedValueOrMiss(int, BarSeriesChangeSnapshot)} 返回的标记值不从主缓存中提供时。
     */
    private static final Object CACHE_MISS = new Object();
    private static final Supplier<Object> CACHE_MISS_SUPPLIER = () -> CACHE_MISS;

    /**
     * 在无需进入每个线程的临时作用域的情况下，实现缓存命中。
     *
     * <p>
     * 一次命中只会读取一个存储的值： transient 值永远不会被存储，而且只有在计算某个值时才需要访问该范围（在读取 transient
     * 值时可能会污染该值）。通过跳过命中的范围，可以节省在最热门路径上的 {@code ThreadLocal} 查找操作。被修剪的索引和最后一根 K
     * 线会保留其专用的路径，因此在这里总是会返回“未命中”的结果。
     *
     * <p>
     * 每个 {@code getValue} 都会首先调用这个功能，因此它也会发出短窗口警告；{@code getValueTracked} 则依赖于此功能。
     *
     * @param index    要求的索引
     * @param snapshot {@link #synchronizeCacheWithSeries(BarSeries)} 返回的系列数据
     * @return 缓存的值（可能为 {@code null}），或错误标记
     */
    final T cachedValueOrMiss(int index, BarSeriesChangeSnapshot snapshot) {
        warnIfWindowIsShorterThanUnstablePeriod(snapshot.maximumBarCount());
        if (index <= snapshot.removedThroughIndex() || index == snapshot.endIndex()) {
            return cacheMiss();
        }
        @SuppressWarnings("unchecked")
        Supplier<T> miss = (Supplier<T>) CACHE_MISS_SUPPLIER;
        // 此处不记录日志：每次点击时都会进行级别检查，这会在回测中体现可测量的 CPU 消耗。计算所得的值仍会在计算路径中被记录。
        return cache.getOrElse(index, miss);
    }

    /**
     * @param value {@link #cachedValueOrMiss(int, BarSeriesChangeSnapshot)} 返回的值
     * @return 是否是错误标记
     */
    static boolean isCacheMiss(Object value) {
        return value == CACHE_MISS;
    }

    @SuppressWarnings("unchecked")
    private static <V> V cacheMiss() {
        return (V) CACHE_MISS;
    }

    private T getValueTracked(int index, BarSeries series, BarSeriesChangeSnapshot snapshot) {
        final int removedBarsCount = snapshot.removedThroughIndex() + 1;
        final int endIndex = snapshot.endIndex();

        T result;
        if (index < removedBarsCount) {
            // 结果已从缓存中移除
            if (log.isTraceEnabled()) {
                log.trace("{}: result from bar {} already removed from cache, use {}-th instead",
                        getClass().getSimpleName(), index, removedBarsCount);
            }
            // 将所有被剪除的索引映射为零，以避免对已移除的历史记录进行递归回溯。对于递归指标，计算(0)是基本情况，不会进一步深入到负数或已移除的索引。
            result = getFirstBarValue(series, removedBarsCount);
        } else if (index == endIndex) {
            // 最后一根 K 线：使用变异感知的缓存机制
            result = getLastBarValue(index, series);
        } else {
            // 正常情况：使用缓存
            result = getOrComputeAndCache(index);
        }

        if (log.isTraceEnabled()) {
            log.trace("{}({}): {}", this, index, result);
        }
        return result;
    }

    private void warnIfWindowIsShorterThanUnstablePeriod(int maximumBarCount) {
        if (maximumBarCount == Integer.MAX_VALUE || maximumBarCount == lastWarnedMaximumBarCount
                || !log.isWarnEnabled()) {
            return;
        }
        int unstableBars = getCountOfUnstableBars();
        if (maximumBarCount >= unstableBars) {
            return;
        }
        synchronized (firstBarLock) {
            if (warnedMaximumBarCounts == null) {
                warnedMaximumBarCounts = new HashSet<>();
            }
            lastWarnedMaximumBarCount = maximumBarCount;
            if (!warnedMaximumBarCounts.add(maximumBarCount)) {
                return;
            }
        }
        log.warn("{}: maximumBarCount {} is smaller than unstable bars {}; continued values are not blocked",
                getClass().getName(), maximumBarCount, unstableBars);
    }

    /**
     * 定义了一个乐观重试循环，该循环在计算过程中序列头或历史数据发生变化时重新计算数值。如果不进行持续的并发修剪，那么这种操作会一直占用处理器资源，导致程序运行缓慢。
     *
     * <p>
     * 在耗尽时，调用者会返回其不可用值（对于 {@code Num}，为 {@code NaN}）。当在缓存的计算中调用时，该计算会被标记为临时（见
     * {@link #markResultTransient()}），因此不可用值不会被缓存，后续的稳定读取会重新计算。
     *
     * @param attempt 即将开始尝试的基于零的编号
     * @return {@code true} 曾经有过 {@link #MAX_SERIES_CHANGE_RETRIES} 次的尝试
     * @since 0.30.2
     */
    protected static boolean seriesChangeRetriesExhausted(int attempt) {
        TransientScope scope = TRANSIENT_SCOPE.get();
        if (scope.depth == 0 && attempt == 0) {
            scope.retriesExhausted = false;
        }
        if (attempt < MAX_SERIES_CHANGE_RETRIES && !scope.retriesExhausted) {
            return false;
        }
        // 包围的重试循环也无效；否则，嵌套的预算会无限增加。
        scope.retriesExhausted = true;
        // 在任何评估过程中，没有缓存存储可以用来抑制错误。
        if (scope.depth > 0) {
            scope.tainted = true;
        }
        return true;
    }

    /**
     * 在读取或递归预填充之前，将缓存状态与最新的系列修订、保留的窗口以及容量进行合并。
     *
     * @param series 指标 K 线序列
     * @return 同步的系列快照
     * @since 0.24.1
     */
    protected final BarSeriesChangeSnapshot synchronizeCacheWithSeries(BarSeries series) {
        boolean reconciliationRequired = false;
        while (true) {
            BarSeriesChangeSnapshot sinceSnapshot = observedSeriesSnapshot.get();
            BarSeriesChangeSnapshot snapshot = series.getBarSeriesChangeSnapshot(sinceSnapshot.revision());

            // 跨系列依赖会在同一过程中得到协调，因此依赖系列的变化会使可能已使用过之前依赖状态的缓存区域失效，即使该指标本身的系列没有发生变化。每个观测结果在完成后都会进行
            // CAS 提交操作。
            // 缓存已同步；一个竞争依赖关系的变化重新进入循环，并再次应用幂等无效的取消操作。观察必须在以下早期返回之前进行，否则带有未更改的支撑系列的变化将完全被忽略。
            DependencyObservation[] dependencyObservations = observeDependencySeries();
            boolean dependenciesChanged = false;
            int invalidateFrom = snapshot.earliestChangedIndex();
            if (snapshot.endIndex() > sinceSnapshot.endIndex()) {
                // 在之前的结束索引以上缓存的值（例如，从空序列中读取的 NaN）在 K 线之前被计算出来。
                // 存在；需要重新计算附加的 K 线。
                long previousEnd = sinceSnapshot.endIndex();
                invalidateFrom = unionInvalidateFrom(invalidateFrom,
                        previousEnd >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) previousEnd + 1);
            }
            int firstRetainedIndex = snapshot.removedThroughIndex() + 1;
            // 窗口起点前移后，部分缓存值依赖的历史 K 线已被移除，无法再取得完整的回溯窗口。
            // 淘汰这些条目，以便下次读取时按保留窗口重新计算。淘汰下界由 minimumCacheableIndexAfterHeadAdvance(int) 决定。
            boolean headAdvanced = snapshot.removedThroughIndex() != sinceSnapshot.removedThroughIndex();
            int minimumCacheableIndex = !headAdvanced ? firstRetainedIndex
                    : minimumCacheableIndexAfterHeadAdvanceOf(series, firstRetainedIndex);
            // Integer.MAX_VALUE 是清空整个缓存的哨兵值，不能把它当作保留区间的下界。
            // 否则，当保留窗口恰好到达 Integer.MAX_VALUE 时，该索引的条目会在环形缓冲区和末根 K 线缓存中残留。
            boolean discardWholeCache = headAdvanced && minimumCacheableIndex == Integer.MAX_VALUE;
            for (DependencyObservation dependencyObservation : dependencyObservations) {
                if (!dependencyObservation.changed()) {
                    continue;
                }
                dependenciesChanged = true;
                invalidateFrom = unionInvalidateFrom(invalidateFrom, dependencyObservation.invalidateFrom());
                int dependencyFloor = dependencyObservation.cacheFloor();
                boolean recursiveHeadAdvance = dependencyObservation.headAdvanced() && hasRecursiveDependencies();
                if (dependencyFloor == Integer.MAX_VALUE && recursiveHeadAdvance) {
                    // 一个无限制的历史链会保持其保留的值跨越时间
                    // 依赖系列的头部进展完全与其自身一致；已更改的依赖索引仍然在 invalidateFrom 范围内无效。该底限仍位于该指标的自身索引空间中。
                    BarSeries dependencySeries = dependencyObservation.observed.series;
                    dependencyFloor = minimumCacheableIndexAfterHeadAdvanceOf(dependencySeries, firstRetainedIndex);
                }
                if (dependencyFloor == Integer.MAX_VALUE) {
                    discardWholeCache = true;
                }
                minimumCacheableIndex = Math.max(minimumCacheableIndex, dependencyFloor);
            }

            if (!reconciliationRequired && sameSeriesState(snapshot, sinceSnapshot) && !dependenciesChanged) {
                return snapshot;
            }

            if (cache.isWriteLockedByCurrentThread()) {
                // 在环形结构的写锁被持有时，从 calculate()/prefill
                // 方法中递归调用，此时应用破坏性范围的修剪操作会破坏缓存，而流式迭代式填充无法填补这一空缺（prefill
                // 深度保护机制会跳过嵌套的填充操作），迫使递归回退机制按索引顺序遍历间隙索引，直到栈满。
                // 溢出。将裁剪和观察进展推迟到下一个顶层读取中处理，这与完整的变更日志相吻合。
                return snapshot;
            }

            boolean sourceCanRecomputeInvalidatedInput = invalidateFrom < 0
                    || (headAdvanced && !hasRecursiveDependencies())
                    || sourceLookbackIsRetained(Math.max(firstRetainedIndex, invalidateFrom), false);
            if (invalidateFrom > firstRetainedIndex && invalidateFrom <= sinceSnapshot.endIndex()
                    && hasRecursiveDependencies() && !sourceLookbackIsRetained(invalidateFrom, true)) {
                // 在源楼层以下重新播放输入内容，会将截断的源窗口与完整的全历史重现前缀混合在一起。
                // 只有那些报告截断信息的来源才会如此：原始数据序列或原始递归数据源会直接读取保留的 K 线，并持续呈现。
                invalidateFrom = firstRetainedIndex;
            }

            if (headAdvanced && !discardWholeCache && minimumCacheableIndex == firstRetainedIndex
                    && hasRecursiveDependencies() && snapshot.endIndex() >= sinceSnapshot.endIndex()
                    && (long) firstRetainedIndex <= (long) sinceSnapshot.endIndex() + 1
                    && sourceLookbackIsRetained(
                            snapshot.endIndex() > sinceSnapshot.endIndex() ? sinceSnapshot.endIndex() + 1
                                    : snapshot.endIndex(),
                            false)
                    && sourceCanRecomputeInvalidatedInput) {
                // 在每次后续输入仍然可以重构的情况下，即使在缩小或错过读取的情况下，也要保留已消耗的前一个输入。如果已经丢失了第一个输入的间隙，则必须重新开始递归过程。
                minimumCacheableIndex = Math.max(0, firstRetainedIndex - 1);
            }

            if (!headAdvanced && !discardWholeCache && minimumCacheableIndex == firstRetainedIndex
                    && sourceCanRecomputeInvalidatedInput) {
                // 如果修改后的输入可以在不移除源数据的情况下重新计算，则仅保留已消耗的前驱数据。
                int firstCachedIndex = cache.getFirstCachedIndex();
                if (firstCachedIndex >= 0) {
                    minimumCacheableIndex = Math.min(minimumCacheableIndex, firstCachedIndex);
                }
            }

            LastBarSync<T> lastBarSync = synchronizeLastBarCache(snapshot, invalidateFrom, minimumCacheableIndex);

            // 第一根 K 线缓存保存的是第一个可用条目的指标值，即系列索引
            // firstRetainedIndex。任何低于该索引的发布变更都会改变缓存中计算的数据，因此每当出现此类变更时，就必须清除缓存——不仅仅是在索引 0
            // 发生变化时（即被替换的第一个可用条目的索引发生变化时）。
            // removedBarsCount > 0 否则会继续使用失效的值。
            // 依赖项的变化也会清除它：其值可能是根据依赖项的先前状态计算得出的。
            if (snapshot.removedThroughIndex() != sinceSnapshot.removedThroughIndex()
                    || (invalidateFrom >= 0 && invalidateFrom <= firstRetainedIndex) || dependenciesChanged) {
                clearFirstBarCache();
            }

            if (discardWholeCache) {
                cache.clear();
            }
            int cacheHighest = cache.synchronize(minimumCacheableIndex, snapshot.maximumBarCount(), invalidateFrom);
            if (lastBarSync.promotedIndex() >= 0 && !discardWholeCache) {
                cacheHighest = promoteFormerTerminalValue(lastBarSync, cacheHighest);
            }
            highestResultIndex = Math.max(cacheHighest, lastBarSync.lastBarIndex());

            if (!observedSeriesSnapshot.compareAndSet(sinceSnapshot, snapshot)) {
                reconciliationRequired = true;
                continue;
            }
            // 主系列快照已提交；之前失败的 CAS 不再需要重新协调。只有以下依赖项观察提交失败的情况会再次进入循环。
            reconciliationRequired = false;
            for (DependencyObservation dependencyObservation : dependencyObservations) {
                if (!dependencyObservation.commitObservation()) {
                    reconciliationRequired = true;
                }
            }
            if (reconciliationRequired) {
                continue;
            }
            return snapshot;
        }
    }

    /**
     * 对每个已注册的跨系列依赖关系，与其最近一次应用的快照进行对比，每个依赖关系返回一个对比结果。
     */
    private DependencyObservation[] observeDependencySeries() {
        if (observedDependencySeries.length == 0) {
            return NO_OBSERVATIONS;
        }
        DependencyObservation[] observations = new DependencyObservation[observedDependencySeries.length];
        for (int i = 0; i < observedDependencySeries.length; i++) {
            observations[i] = DependencyObservation.of(observedDependencySeries[i]);
        }
        return observations;
    }

    /**
     * 扩大了无效窗口，以包括依赖项更改的范围。 {@code -1} 表示双方都没有需要失效的情况。
     */
    private static int unionInvalidateFrom(int backingInvalidateFrom, int dependencyInvalidateFrom) {
        if (dependencyInvalidateFrom < 0) {
            return backingInvalidateFrom;
        }
        if (backingInvalidateFrom < 0) {
            return dependencyInvalidateFrom;
        }
        return Math.min(backingInvalidateFrom, dependencyInvalidateFrom);
    }

    /**
     * 单一依赖项系列观测：当前快照与上次应用快照进行比较，无效范围与缓存下限之间的差异需要修正。
     */
    private static final class DependencyObservation {
        private final ObservedSeries observed;
        private final ObservedSeriesState state;
        private final ObservedSeriesState sinceState;
        private final boolean snapshotChanged;
        private final boolean lastBarChanged;

        static DependencyObservation of(ObservedSeries observed) {
            ObservedSeriesState since = observed.observedState.get();
            ObservedSeriesState current = ObservedSeriesState.capture(observed.series, since.snapshot().revision());
            return new DependencyObservation(observed, current, since);
        }

        private DependencyObservation(ObservedSeries observed, ObservedSeriesState state,
                ObservedSeriesState sinceState) {
            this.observed = observed;
            this.state = state;
            this.sinceState = sinceState;
            snapshotChanged = !sameSeriesState(state.snapshot(), sinceState.snapshot());
            lastBarChanged = state.lastBar() == null || sinceState.lastBar() == null
                    || !state.lastBar().isSameAs(sinceState.lastBar());
        }

        boolean changed() {
            return snapshotChanged || lastBarChanged;
        }

        /**
         * @return 依赖序列中需要使下游缓存失效的最小索引。若变更未导致任何索引范围失效，则返回 {@code -1}
         */
        int invalidateFrom() {
            if (!changed()) {
                return -1;
            }
            if (!snapshotChanged) {
                return state.snapshot().endIndex();
            }
            int invalidateFrom = state.snapshot().earliestChangedIndex();
            // 无日志变更索引的纯追加操作：缓存在前一个结束索引之上的数值，将基于依赖关系的最后一根 K 线进行计算，由于存在这些索引，这些数值可能会发生变化。
            if (state.snapshot().endIndex() > sinceState.snapshot().endIndex()) {
                long previousEnd = sinceState.snapshot().endIndex();
                invalidateFrom = unionInvalidateFrom(invalidateFrom,
                        previousEnd >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) previousEnd + 1);
            }
            // 一个终端栏直接发生了突变（绕过了系列日志），然后被一个附加的日志所取代，索引也没有变化：保留的指纹不再与原始栏匹配，因此应将其从索引中移除，而不仅仅是移除附加的后缀。
            if (formerTerminalBarMutated()) {
                invalidateFrom = unionInvalidateFrom(invalidateFrom, sinceState.snapshot().endIndex());
            }
            return invalidateFrom;
        }

        private boolean formerTerminalBarMutated() {
            LastBarState sinceLastBar = sinceState.lastBar();
            return sinceLastBar != null && state.lastBar() != null && sinceLastBar.bar() != null
                    && sinceLastBar.bar() != state.lastBar().bar() && !sinceLastBar.isIntact();
        }

        /**
         * @return 在依赖关系变更后仍然存活的最低消费者缓存索引，或者当没有任何东西存活时，即 {@link Integer#MAX_VALUE}
         */
        boolean headAdvanced() {
            return state.snapshot().removedThroughIndex() != sinceState.snapshot().removedThroughIndex();
        }

        int cacheFloor() {
            if (!changed()) {
                return -1;
            }
            if (headAdvanced()) {
                // 依赖序列的窗口起点前移可以重新生成每个消费结果，因此之前缓存的消费结果无法再次使用。
                return Integer.MAX_VALUE;
            }
            return state.snapshot().removedThroughIndex() + 1;
        }

        boolean commitObservation() {
            return observed.observedState.compareAndSet(sinceState, state);
        }
    }

    /**
     * 返回在序列头移动到 {@code firstRetainedIndex}
     * 之后，缓存值仍然可信的最小索引：{@link #getCountOfUnstableBars()} 所定义的不稳定区间是根据已不再存在的 K
     * 线计算得出的，必须重新根据保留的窗口进行计算。
     *
     * @param firstRetainedIndex 可供使用的第一个序列索引
     * @return 保留范围的缓存底限
     */
    private int unstableRangeFloor(int firstRetainedIndex) {
        final long unstableBars = getCountOfUnstableBars();
        if (unstableBars <= 0L) {
            return firstRetainedIndex;
        }
        final long floor = (long) firstRetainedIndex + unstableBars;
        return floor >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) floor;
    }

    /**
     * 报告该指标的值是否直接或间接通过递归方式依赖于任何有限且被声明为不稳定的区间之前的历史数据。 只有那些具有真正无界历史依赖关系的指标（例如
     * {@code AbstractEMAIndicator} 或卡尔曼式状态滤波器）才会返回
     * {@code true}；它们的缓存值无法根据有界序列的保留窗口重新计算，因此采用头向前协调方式处理这些指标，而不是应用不稳定范围的下限。 默认值为
     * {@code false}：这是一个简单的指标，其不稳定区间表明其所有的时间范围都无效，就像任何带时间窗的指标一样。
     * {@link RecursiveCachedIndicator} 覆盖了这一设置，变为
     * {@code true}，因为子类通过扩展该设置来精确计算每个值，这些值是基于其前置值计算得出的。 在固定的后验窗口上递归子类的实现（例如
     * {@link org.ta4j.core.indicators.helpers.VolumeIndicator} 或
     * {@link org.ta4j.core.indicators.statistics.PearsonCorrelationIndicator}）必须将其功能回退到
     * {@code false}，以便重新计算其过时的带状图。 那些直接扩展 {@code CachedIndicator} 并基于之前的
     * {@code getValue} 结果计算每个值的类，也符合递归的定义。它们必须重写这个方法到 {@code true}
     * 级别，否则不稳定底部以下的区间将重新从保留的头部计算，而不是从原始历史数据中获取。
     *
     * @return {@code true} 当数值依赖于早于声明的不稳定范围之前的数值时
     */
    protected boolean hasRecursiveDependencies() {
        return false;
    }

    /**
     * 报告在序列头位移动后，是否必须丢弃所有缓存的值。
     *
     * <p>
     * 当所有值都可以从保留的窗口中重新计算时，子类会使用此策略，但保留任何缓存的值可以结合预先进和预进后输入。
     *
     * @return {@code true} 在窗口起点前移后没有缓存值保留时
     */
    protected boolean requiresFullCacheInvalidationAfterHeadAdvance() {
        return false;
    }

    /**
     * 选择系列窗口起点前移后应用的缓存楼层，即一旦 {@code removedThroughIndex} 增长后仍然有效的最低缓存索引。
     * 低于底部的条目将被移除，并在下一次读取时根据保留的窗口重新计算；位于该窗口之上的条目则被保留。低于头部且属于子类的先决条件在相同的头部修订中仍然有效，除非变化的索引范围使其失效。
     *
     * <p>
     * 具有无界历史依赖关系的指标（{@link #hasRecursiveDependencies()} 返回
     * {@code true}）会保留所有已缓存的值，因为它们的结果无法仅从缓存窗口中重新计算，而保留的重复值仍然是完整的历史数据；下一个添加的 K
     * 线将继续使用该重复值。 在仅限容量缩减或单次追加后，Reconciliation
     * 还会保留有界环中已消耗的前代资源，前提是已注册的源能够确保下一次输入的数据满足其有效的缓存下限。
     * 这些检查会遍历未缓存的包装层，并使用每个源代码的自身保留范围；推进一个不相关的消费者序列并不会移除源代码的回溯范围。
     * 原始序列的构造者并不建立这样的契约，一个原始递归的源点，其序列中已删除了 K
     * 线，同样也不具备这样的契约；一个位于未修剪序列上的原始递归源点，仍然会读取其全部历史记录。
     * 当源无法再重建输入时，编辑保留的输入会丢弃之前的记录，即使源声明没有不稳定的 K 线。
     * 只有当注册源报告显示回放截断时，才会重新播放整个保留窗口；原始序列或原始递归源会直接读取保留的 K
     * 线，因此通过完整的全历史前缀重新播放已编辑的输入内容，能够保持一致性。 只有当他们的源图包含一个
     * {@link CachedIndicator}，且明确要求完全无效化时，他们才会丢弃整个缓存（即链中断，无法继续延伸）。
     * 数值来源下限不会使链已消耗的无变化值失效。
     * </p>
     *
     * <p>
     * 所有其他指标在传播源无效后，会解决以下两种策略之一：当源图通过 {@link Indicator#getDependencies()}
     * 遍历时，非缓存的包装层不会成为障碍 - 如果某个 {@link CachedIndicator}
     * 在其默认不稳定范围内应用了较低的阈值（例如，{@link StochasticIndicator}
     * 在重新基准化时丢弃了整个缓存），那么这个指标也会丢弃其整个缓存，因为其缓存的值源自已不再存在的源值。
     * 一个其底部仅覆盖自身声明的不稳定区间的源头不会触发传播，因为该底部是区间的默认淘汰条件，而相关因素已经对其产生了影响。
     * 否则，这些指标会标出不稳定的区间（{@code firstRetainedIndex} 加
     * {@link #getCountOfUnstableBars()}），以便重新评估后的数值与保留窗口中的计算结果相匹配。
     * 一个子类，其数值可以从保留的窗口中重新计算，包括任何仅有条件递归出现的部分（例如 {@link StochasticIndicator}），会覆盖
     * {@link #requiresFullCacheInvalidationAfterHeadAdvance()}，因此整个缓存会被丢弃：只有递归派生的部分才会被保留，这样可以避免因删除
     * K 线而丢失旧的结果。
     * </p>
     *
     * @param firstRetainedIndex 可供使用的第一个序列索引
     * @return 在窗口起点前移后仍然保持有效的最低缓存索引； {@link Integer#MAX_VALUE} 丢弃所有缓存的条目
     */
    protected int minimumCacheableIndexAfterHeadAdvance(int firstRetainedIndex) {
        return minimumCacheableIndexAfterHeadAdvance(firstRetainedIndex, NO_SOURCES);
    }

    /**
     * 选择保留范围的缓存底价，并将额外的派生源视为该指标源图的一部分，即使它们不是构造方法注册的依赖项。具有此类源的子类会覆盖
     * {@link #minimumCacheableIndexAfterHeadAdvance(int)}，并在初始化后将这些源传递到这里。
     *
     * @param firstRetainedIndex 可供使用的第一个序列索引
     * @param derivedSources     该指标源图中其他来源
     * @return 在窗口起点前移后仍然保持有效的最低缓存索引； {@link Integer#MAX_VALUE} 丢弃所有缓存的条目
     */
    protected final int minimumCacheableIndexAfterHeadAdvance(int firstRetainedIndex, Indicator<?>... derivedSources) {
        Set<Indicator<?>> visited = HEAD_ADVANCE_VISITED.get();
        if (visited != null) {
            return minimumCacheableIndexAfterHeadAdvance(firstRetainedIndex, derivedSources, visited);
        }
        Set<Indicator<?>> rootVisited = Collections.newSetFromMap(new IdentityHashMap<>());
        HEAD_ADVANCE_VISITED.set(rootVisited);
        try {
            return minimumCacheableIndexAfterHeadAdvance(firstRetainedIndex, derivedSources, rootVisited);
        } finally {
            HEAD_ADVANCE_VISITED.remove();
        }
    }

    /**
     * 报告每个已注册来源是否能够将输入数据从自身保留的区间内重建为 {@code endIndex}。
     *
     * @param endIndex             必须能够重建的输入索引
     * @param undeclaredIsRetained 如何判断一个没有回溯期的图表（即原始序列构造方法或原始递归源）：{@code false}
     *                             需要正面证据，因此除非原始递归源的序列没有删除任何 K
     *                             线，否则已删除的前驱不会被连接；{@code true}
     *                             将缺失的合约视为保留，因此只有那些报告截断的源才会失败。
     * @return 输入内容是否可重构
     */
    private boolean sourceLookbackIsRetained(int endIndex, boolean undeclaredIsRetained) {
        if (sourceLookbackIndicators.length == 0) {
            // A raw-series 构造方法声明不采用回看合约。它无法确保已移除的前驱的下一个输入是可重建的，但也不会报告任何截断情况。
            return undeclaredIsRetained;
        }
        for (Indicator<?> source : sourceLookbackIndicators) {
            long sourceFloor;
            int sourceBeginIndex = source.getBarSeries().getRemovedBarsCount();
            if (source instanceof CachedIndicator<?> cached) {
                if (cached.hasRecursiveDependencies()) {
                    // 其下一个输入也必须保持可重构性。预计算的边界包括递归源的输入。一个原始的递归源不会注册任何内容，因此只有那些从未丢失过 K
                    // 线的序列才能证明其历史是完整的。
                    if (cached.sourceLookbackIndicators.length == 0 && !undeclaredIsRetained && sourceBeginIndex > 0) {
                        return false;
                    }
                    continue;
                }
                // 楼层描述的是此源保留的范围，而非消费者的范围。
                // 未修剪的跨系列数据源没有之前的 K 线输入。
                sourceFloor = sourceBeginIndex == 0 ? source.getCountOfUnstableBars()
                        : cached.minimumCacheableIndexAfterHeadAdvanceOf(source.getBarSeries(), sourceBeginIndex);
            } else {
                sourceFloor = (long) sourceBeginIndex + source.getCountOfUnstableBars();
            }
            if (sourceFloor == Integer.MAX_VALUE || sourceFloor > endIndex) {
                return false;
            }
        }
        return true;
    }

    private int minimumCacheableIndexAfterHeadAdvance(int firstRetainedIndex, Indicator<?>[] derivedSources,
            Set<Indicator<?>> visited) {
        if (requiresFullCacheInvalidationAfterHeadAdvance() && headAdvancedOn(getBarSeries())) {
            return Integer.MAX_VALUE;
        }
        if (hasRecursiveDependencies()) {
            // 一条不限制历史长度的计算链在输入数据仍然保留的情况下会消耗每个源数据。因此，仅会移除自身最低价位的源数据（例如，一个真实波幅失去之前的收盘价）并不会使链数据过时。只有明确的源数据中断才会使其失效。
            for (Indicator<?> sourceIndicator : sourceIndicators) {
                if (sourceGraphRequiresFullCacheInvalidation(sourceIndicator, visited)) {
                    return Integer.MAX_VALUE;
                }
            }
            for (Indicator<?> derivedSource : derivedSources) {
                if (sourceGraphRequiresFullCacheInvalidation(derivedSource, visited)) {
                    return Integer.MAX_VALUE;
                }
            }
            return firstRetainedIndex;
        }
        for (Indicator<?> sourceIndicator : sourceIndicators) {
            if (sourceGraphRebaselinesBeyondDefaultBand(sourceIndicator, firstRetainedIndex, visited)) {
                return Integer.MAX_VALUE;
            }
        }
        for (Indicator<?> derivedSource : derivedSources) {
            if (sourceGraphRebaselinesBeyondDefaultBand(derivedSource, firstRetainedIndex, visited)) {
                return Integer.MAX_VALUE;
            }
        }
        return unstableRangeFloor(firstRetainedIndex);
    }

    /**
     * 在 {@code source}
     * 根节点的源图中，是否存在任何需要完全无效的缓存指标，即在窗口起点前移后需要声明不连续性（例如，累积源重新基准定价），使得无界历史链无法继续存在。数值取整操作被忽略：
     * 他们只重新评估了链条已经消耗过的源值。只有那些由系列支持的指标才能被钩住，这些指标的数量在递增：另一个系列中的源值并未重置。
     *
     * @param source  要检查的源指标
     * @param visited 与包围的遍历共享身份
     * @return {@code true} 当明确的完全无效数据源位于图表中时
     */
    private static boolean sourceGraphRequiresFullCacheInvalidation(Indicator<?> source, Set<Indicator<?>> visited) {
        Deque<Indicator<?>> pendingSources = new ArrayDeque<>();
        pendingSources.addLast(source);
        while (!pendingSources.isEmpty()) {
            Indicator<?> currentSource = pendingSources.removeLast();
            if (!visited.add(currentSource)) {
                continue;
            }
            if (currentSource instanceof CachedIndicator<?> cachedSource
                    && cachedSource.requiresFullCacheInvalidationAfterHeadAdvance()
                    && headAdvancedOn(cachedSource.getBarSeries())) {
                return true;
            }
            for (Indicator<?> dependency : currentSource.getDependencies()) {
                pendingSources.addLast(dependency);
            }
        }
        return false;
    }

    /**
     * 报告源图表是否仍能够从保留的 K 线中重建 {@code index}
     * 处的输入数据。如果源图表的回溯底价高于索引值，则无法使用其完整历史数据构建的状态，因此必须采用相同的重放策略来替代截断的数据。那些在缓存之外保留自己状态的子类，也会使用相同的重放策略。
     *
     * @param index 必须能够重建的输入索引
     * @return {@code false} 仅当源报告在索引处截断时
     * @since 0.30.2
     */
    protected final boolean sourceCanReconstructInputAt(int index) {
        return sourceLookbackIsRetained(index, true);
    }

    /**
     * 报告是否对 {@code advancedSeries}
     * 磁盘上的该指标的所有缓存值进行头向前推进，例如因为其源图在该系列上包含一个指标，该指标重新锚定到保留的窗口中。另一个系列上的重新锚定源不计入其中。那些在缓存之外保留自己状态的子类会使用此规则来应用相同的政策。
     *
     * @param advancedSeries 窗口起点已前移的序列
     * @return 若窗口起点前移后须完全重置，则返回 {@code true}
     * @since 0.30.2
     */
    protected final boolean requiresFullResetAfterHeadAdvanceOf(BarSeries advancedSeries) {
        Objects.requireNonNull(advancedSeries, "advancedSeries must not be null");
        return minimumCacheableIndexAfterHeadAdvanceOf(advancedSeries,
                advancedSeries.getRemovedBarsCount()) == Integer.MAX_VALUE;
    }

    /**
     * 在 {@code advancedSeries} 是正在进行协调窗口起点前移的系列时，选择窗口起点前移缓存底层的记录。
     */
    private int minimumCacheableIndexAfterHeadAdvanceOf(BarSeries advancedSeries, int firstRetainedIndex) {
        BarSeries enclosing = HEAD_ADVANCED_SERIES.get();
        HEAD_ADVANCED_SERIES.set(AbstractIndicator.unwrapBarSeries(advancedSeries));
        try {
            return minimumCacheableIndexAfterHeadAdvance(firstRetainedIndex);
        } finally {
            if (enclosing == null) {
                HEAD_ADVANCED_SERIES.remove();
            } else {
                HEAD_ADVANCED_SERIES.set(enclosing);
            }
        }
    }

    /**
     * 是否 {@code series} 是那个窗口起点前移正在协调的系列，或者推进系列未知。
     */
    private static boolean headAdvancedOn(BarSeries series) {
        BarSeries advancedSeries = HEAD_ADVANCED_SERIES.get();
        return advancedSeries == null || series != null && AbstractIndicator.unwrapBarSeries(series) == advancedSeries;
    }

    /**
     * 在序列窗口起点前移到 {@code firstRetainedIndex} 之后，源图中以 {@code source}
     * 为根的任何指标是否在其自身默认不稳定区间带上方应用缓存下限。 在比较饱和的数值下限之前，会检查明确的完全缓存策略，因此
     * {@link Integer#MAX_VALUE} 默认范围无法隐藏需要完全无效的来源。 每个源都通过
     * {@link Indicator#getDependencies()} 进行遍历，因此隐藏在非缓存包装层后面的重新定位源（例如
     * {@code BinaryOperationIndicator} 中的随机指标）仍然会使整个缓存失效。
     * <p>
     * 这种遍历是迭代的，通过身份来跟踪已访问的节点，因此深层组合链不会消耗调用栈的深度，共享子图只需检查一次，并且依赖循环会被终止。
     *
     * @param source             要检查的源指标
     * @param firstRetainedIndex 可供使用的第一个序列索引
     * @return {@code true} 当重新定位的源位于图表中时
     */
    private static boolean sourceGraphRebaselinesBeyondDefaultBand(Indicator<?> source, int firstRetainedIndex,
            Set<Indicator<?>> visited) {
        Deque<Indicator<?>> pendingSources = new ArrayDeque<>();
        List<CachedIndicator<?>> cachedSources = new ArrayList<>();
        pendingSources.addLast(source);
        while (!pendingSources.isEmpty()) {
            Indicator<?> currentSource = pendingSources.removeLast();
            if (!visited.add(currentSource)) {
                continue;
            }
            if (currentSource instanceof CachedIndicator<?> cachedSource) {
                if (cachedSource.requiresFullCacheInvalidationAfterHeadAdvance()) {
                    return true;
                }
                cachedSources.add(cachedSource);
            }
            for (Indicator<?> dependency : currentSource.getDependencies()) {
                pendingSources.addLast(dependency);
            }
        }
        for (CachedIndicator<?> cachedSource : cachedSources) {
            int defaultBandFloor = cachedSource.unstableRangeFloor(firstRetainedIndex);
            if (cachedSource.minimumCacheableIndexAfterHeadAdvance(firstRetainedIndex) > defaultBandFloor) {
                return true;
            }
        }
        return false;
    }

    /**
     * 当前线程是否持有缓存的写锁。
     *
     * <p>
     * 保留头指标利用这一点来延迟破坏性缓存的重置，而递归 {@link #calculate(int)}
     * 仍在执行过程中：在锁定计算内部重置并发布移除计数，可以让该计算用混合头的结果重新填充缓存，然后重试循环会观察到已经发布的计数并重新使用它。
     * 延迟操作会使观察到的计数保持不变，因此当写锁释放时，顶层读取会执行重置操作。
     *
     * @return {@code true} 如果当前线程持有缓存写锁
     * @since 0.24.2
     */
    protected final boolean isCacheWriteLockedByCurrentThread() {
        return cache.isWriteLockedByCurrentThread();
    }

    private static boolean sameSeriesState(BarSeriesChangeSnapshot left, BarSeriesChangeSnapshot right) {
        return left.revision() == right.revision() && left.removedThroughIndex() == right.removedThroughIndex()
                && left.maximumBarCount() == right.maximumBarCount() && left.endIndex() == right.endIndex();
    }

    private LastBarSync<T> synchronizeLastBarCache(BarSeriesChangeSnapshot snapshot, int invalidateFrom,
            int firstRetainedIndex) {
        synchronized (lastBarLock) {
            // 整数。MAX_VALUE 表示“丢弃所有内容”，并非表示包含性保留的最低限度。
            boolean discardAll = firstRetainedIndex == Integer.MAX_VALUE;
            boolean cachedIndexChangedRole = lastBarCachedIndex >= 0 && lastBarCachedIndex != snapshot.endIndex();
            boolean cachedIndexInvalid = lastBarCachedIndex >= 0
                    && (discardAll || lastBarCachedIndex < firstRetainedIndex
                            || invalidateFrom >= 0 && lastBarCachedIndex >= invalidateFrom);
            boolean computationInvalid = lastBarComputationInProgress && (discardAll
                    || lastBarComputationIndex != snapshot.endIndex() || lastBarComputationIndex < firstRetainedIndex
                    || invalidateFrom >= 0 && lastBarComputationIndex >= invalidateFrom);
            // 递归链会在下一次追加时读取其前序数据。当缓存中的终端值仍然适用于其（现在已非终端的）K 线时，应将其保留在主缓存中，而不是丢弃，这样链就无需重新计算该 K
            // 线，尤其是在其前序数据已离开保留窗口之后。
            boolean intactTerminalValue = lastBarState != null && lastBarState.isIntact();
            boolean promote = cachedIndexChangedRole && !cachedIndexInvalid && intactTerminalValue;
            promote = promote && hasRecursiveDependencies();
            int promotedIndex = promote ? lastBarCachedIndex : -1;
            T promotedValue = promote ? lastBarCachedResult : null;
            LastBarState promotedState = promote ? lastBarState : null;
            if (cachedIndexChangedRole || cachedIndexInvalid || computationInvalid) {
                clearLastBarCacheLocked();
            }
            return new LastBarSync<>(lastBarCachedIndex, promotedIndex, promotedValue, promotedState);
        }
    }

    /**
     * 将之前的终端值发布到主缓存中，然后再次检查其 K 线。如果一根 K
     * 线没有将自己的变化发布到系列中，那么它可以在完整的检查和发布之间发生变化；一旦它不再具有终端属性，就不会有任何数据记录它，因此该值以及从中计算出的任何数据都会被删除。
     *
     * @return 仍在缓存中的最大索引
     */
    private int promoteFormerTerminalValue(LastBarSync<T> lastBarSync, int cacheHighest) {
        int promotedIndex = lastBarSync.promotedIndex();
        cache.put(promotedIndex, lastBarSync.promotedValue());
        if (lastBarSync.promotedState().isIntact()) {
            return Math.max(cacheHighest, promotedIndex);
        }
        cache.invalidateFrom(promotedIndex);
        synchronized (lastBarLock) {
            clearLastBarCacheLocked();
        }
        return Math.min(cacheHighest, promotedIndex - 1);
    }

    /**
     * 重新调整最后一帧缓存的结果：它仍然持有的索引（或 {@code -1}）以及可选的先前终端值，与从当前状态计算出的最后一帧状态相结合，以保留在主要缓存中。
     */
    private record LastBarSync<V>(int lastBarIndex, int promotedIndex, V promotedValue, LastBarState promotedState) {
    }

    /**
     * 获取缓存的值或计算并缓存它。
     *
     * @param index 序列索引
     * @return 指标值
     */
    private T getOrComputeAndCache(int index) {
        return cache.getOrCompute(index, calculator, computedIndexRecorder);
    }

    /**
     * 从主缓存中读取已计算的值，而无需评估缺失的值或将已修剪的索引映射到保留的头部。
     *
     * <p>
     * 在 {@link #synchronizeCacheWithSeries(BarSeries)}
     * 之后调用，因此已应用了系列修订和子类的保留政策。如果递归计算超过了头进度的要求，且对账工作仍被推迟，则返回
     * {@code null}。未包含可变的最后一条缓存。
     *
     * @param index 精确的缓存索引
     * @return 缓存的值，或者当 {@code null} 不存在时，缓存值为 null，或者正在等待头部数据同步。
     * @since 0.27.1
     */
    protected final T getCachedValueOrNull(int index) {
        BarSeries series = getBarSeries();
        if (series != null && observedSeriesSnapshot.get().removedThroughIndex() != series.getRemovedBarsCount() - 1) {
            // 递归调合操作在计算过程中会延迟修剪操作，同时会保持环形锁的锁定状态。在该阶段产生的条目并非来自已调合序列状态的消耗性前驱。
            return null;
        }
        return cache.get(index);
    }

    /**
     * 将 {@link #highestResultIndex} 更新至至少 {@code index}，且在争议期间不出现回归现象。
     */
    protected final void updateHighestResultIndex(int index) {
        int current;
        do {
            current = highestResultIndex;
            if (index <= current) {
                return;
            }
        } while (!HIGHEST_RESULT_INDEX_UPDATER.compareAndSet(this, current, index));
    }

    /**
     * 获取已移除 K 线对应的指标值
     *
     * <p>
     * 索引为&lt;和 {@code removedBarsCount} 的 K 线已不再在该系列中出现。该系列将此类访问映射至第一个剩余的 K
     * 线。缓存此值时必须考虑到 {@code removedBarsCount} 的变化；否则，当系列窗口向前推进时，索引为 0 的缓存值可能会变得过时。
     *
     * <h3>并发问题记录（TOCTOU）</h3>
     * <p>
     * 这种方法在锁外计算值，以避免与主缓存锁产生死锁。如果在计算过程中系列窗口发生变化（即 {@code removedBarsCount}
     * 发生变化），则计算出的值会被返回给调用者，但<em>不会缓存</em>。这意味着调用者可能会得到基于已不再为“第一个可用”数据计算出的数值。
     *
     * <p>
     * 实际上，这是可以接受的，因为：
     * <ul>
     * <li>返回的值仍然适用于请求开始时存在的那根 K 线。</li>
     * <li>后续调用将基于新的第一根 K 线进行计算。</li>
     * <li>缓存过时数据比返回略微过时但正确的数值更糟糕。</li>
     * </ul>
     *
     * @param series           K 线序列
     * @param removedBarsCount 请求时已移除的 K 线数量
     * @return 第一根可用 K 线对应的指标值
     */
    private T getFirstBarValue(BarSeries series, int removedBarsCount) {
        if (hasRecursiveDependencies()) {
            // 在单条窗口中，保留的头部仍然是终端状态，其消耗的值尚未被提升至主缓存中。无需计算即可进行预览：缺失的值仍需要使用递归基础情况，而不是重新进入终端计算阶段。
            synchronized (lastBarLock) {
                if (lastBarCachedIndex == removedBarsCount) {
                    LastBarState state1 = LastBarState.capture(series, removedBarsCount);
                    LastBarState state2 = LastBarState.capture(series, removedBarsCount);
                    if (state1 != null && state1.isSameAs(state2) && state1.isSameAs(lastBarState)) {
                        return lastBarCachedResult;
                    }
                }
            }
            // 一个无边界的历史链在第一次就能保持其完整的历史价值
            // 可用的 K 线；与其从 calculate(0) 中重新生成，不如直接使用。每次对该 K 线的请求都是一致的。Peeking 不计算任何内容，因此那些以
            // calculate(0) 作为递归基础情况的指标不会受到影响。Peek 是一个原子读取操作，因此由并发窗口起点前移导致的条目释放会回到基础情况。
            return cache.getOrElse(removedBarsCount, () -> getFirstBarBaseCaseValue(series, removedBarsCount));
        }
        return getFirstBarBaseCaseValue(series, removedBarsCount);
    }

    /**
     * 计算或提供第一个可用的 K 线中缓存的 {@code calculate(0)} 值。
     */
    private T getFirstBarBaseCaseValue(BarSeries series, int removedBarsCount) {
        if (firstBarHasCachedResult && firstBarCachedRemovedBarsCount == removedBarsCount) {
            return firstBarCachedResult;
        }

        // 在锁外部进行计算，以避免与缓存锁相关的锁顺序死锁问题。
        T computed = calculateTracked(0);

        // 如果在计算过程中系列窗口发生了移动，请不要缓存此值。
        if (series.getRemovedBarsCount() != removedBarsCount) {
            return computed;
        }

        synchronized (firstBarLock) {
            if (firstBarHasCachedResult && firstBarCachedRemovedBarsCount == removedBarsCount) {
                return firstBarCachedResult;
            }
            firstBarCachedRemovedBarsCount = removedBarsCount;
            firstBarCachedResult = computed;
            firstBarHasCachedResult = true;
            return computed;
        }
    }

    /**
     * 获取具有突变感知缓存功能的最后一根 K 线的值。
     *
     * <p>
     * 最后一根 K 线（endIndex）是特殊的，因为它可能会发生变异（例如，通过 {@link Bar#addTrade(Num, Num)} 或
     * {@link Bar#addPrice(Num)}），或者通过 {@link BarSeries#addBar(Bar, boolean)} 以
     * {@code replace=true} 进行替换。 该方法会缓存结果，但如果自上次计算以来该 K
     * 线发生了修改（通过交易计数和收盘价来追踪），则会使结果失效。 该计算在锁外进行，以避免与主缓存出现锁顺序死锁。
     *
     * @param index  系列索引（应为 endIndex）
     * @param series K 线序列
     * @return 指标值
     */
    private T getLastBarValue(int index, BarSeries series) {
        LastBarState snapshotState;
        long snapshotInvalidationCount;

        boolean ownsComputation = false;
        boolean timedOut = false;
        while (true) {
            synchronized (lastBarLock) {
                LastBarState state1 = LastBarState.capture(series, index);
                LastBarState state2 = LastBarState.capture(series, index);

                boolean stableRead = state1 != null && state1.isSameAs(state2);
                LastBarState currentState = stableRead ? state1 : null;

                if (stableRead && index == lastBarCachedIndex && currentState.isSameAs(lastBarState)) {
                    return lastBarCachedResult;
                }

                // 在保持缓存写锁的情况下，先对 lastBarComputationInProgress 进行写锁检查，以处理从
                // calculate()函数中的递归调用。在这种情况下，我们必须绕过缓存机制，以避免在主缓存中尚未存储该值时推进 highestResultIndex。
                if (cache.isWriteLockedByCurrentThread()) {
                    snapshotState = currentState;
                    snapshotInvalidationCount = -1;
                    break;
                }

                if (!lastBarComputationInProgress) {
                    lastBarComputationInProgress = true;
                    lastBarComputationIndex = index;
                    ownsComputation = true;
                    snapshotState = currentState;
                    snapshotInvalidationCount = lastBarCacheInvalidationCount;
                    break;
                }

                // 如果我们已经因等待另一项计算而超时了，请独立进行计算，以避免无限期阻塞。
                if (timedOut) {
                    snapshotState = currentState;
                    snapshotInvalidationCount = -1;
                    break;
                }

                try {
                    // 在超时情况下等待，以防止所属线程死亡或遇到意外问题时出现无限期的挂起。超时后，我们会独立进行计算，而不是永久阻塞。
                    lastBarLock.wait(lastBarWaitTimeoutMs);
                    // 如果计算仍在进行中，请仅将标记标记为“超时”。
                    // 如果 notifyAll()因为计算完成而唤醒了我们，我们应该返回并重新检查是否有缓存命中（或者成为新的所有者）。
                    if (lastBarComputationInProgress) {
                        timedOut = true;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    snapshotState = currentState;
                    snapshotInvalidationCount = -1;
                    break;
                }
            }
        }

        final T computed;
        try {
            computed = calculateTracked(index);
        } catch (RuntimeException | Error error) {
            if (ownsComputation) {
                synchronized (lastBarLock) {
                    lastBarComputationInProgress = false;
                    lastBarComputationIndex = -1;
                    lastBarLock.notifyAll();
                }
            }
            throw error;
        }

        if (!ownsComputation) {
            // snapshotInvalidationCount == -1 表示应跳过缓存操作
            // （例如，在保持缓存写锁的情况下进行递归调用，或者线程被中断）。在这种情况下，不要更新
            // highestResultIndex，以避免创建出“索引跟踪器领先于实际缓存值”的陈旧状态。
            if (snapshotInvalidationCount != -1) {
                updateHighestResultIndex(index);
            }
            return computed;
        }

        synchronized (lastBarLock) {
            try {
                if (snapshotInvalidationCount == lastBarCacheInvalidationCount) {
                    LastBarState state1 = LastBarState.capture(series, index);
                    LastBarState state2 = LastBarState.capture(series, index);

                    boolean stableRead = state1 != null && state1.isSameAs(state2);

                    if (stableRead && state1.isSameAs(snapshotState)) {
                        lastBarState = snapshotState;
                        lastBarCachedResult = computed;
                        lastBarCachedIndex = index;
                        updateHighestResultIndex(index);
                    }
                } else {
                    // 在此计算进行期间，缓存被失效了。
                    // 将计算得到的返回值返回给调用者，但不要更新任何缓存状态（包括 highestResultIndex），以避免复活已被无效的状态。
                }
                return computed;
            } finally {
                lastBarComputationInProgress = false;
                lastBarComputationIndex = -1;
                lastBarLock.notifyAll();
            }
        }
    }

    /**
     * 清除该指标的所有缓存值
     * <p>
     * 适用于那些输出结果可能会追溯变化的指标（例如，滚动窗口重新计算）。常规指标通常不需要调用此功能，因为假设缓存的值是不变的。
     */
    protected void invalidateCache() {
        clearLastBarCache();
        clearFirstBarCache();
        cache.clear();
        highestResultIndex = -1;
    }

    /**
     * 在所有者检测到保留价值发生变化后，清除此缓存和已注册的缓存源图，因为该系列无法继续发布。仅清除包围的缓存则允许其重放使用过期的源值。共享节点和循环仅被访问一次，而不评估其来源。
     *
     * <p>
     * 在系列阅读范围之外调用，并且任何由缓存计算获得的所有者监控器。调用者拥有重置其额外的递归状态，并验证历史记录在后续的重放过程中保持稳定。
     *
     * @since 0.25.1
     */
    protected final void invalidateCacheIncludingDependencies() {
        Set<Indicator<?>> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Indicator<?>> pending = new ArrayDeque<>();
        pending.add(this);
        while (!pending.isEmpty()) {
            Indicator<?> indicator = pending.removeLast();
            if (!visited.add(indicator)) {
                continue;
            }
            if (indicator instanceof CachedIndicator<?> cached) {
                cached.invalidateCache();
            }
            pending.addAll(indicator.getDependencies());
        }
    }

    /**
     * 清除从指定索引（包括该索引）到缓存末尾的缓存值。索引之前的缓存值仍保持有效。
     *
     * <p>
     * 如果正在执行受影响的最后一条计算，其结果将不会被缓存。
     *
     * @param index 第一个使缓存失效的索引；如果为负数，则整个缓存将被清除
     */
    protected void invalidateFrom(int index) {
        int lastBarIndex;
        synchronized (lastBarLock) {
            lastBarIndex = lastBarCachedIndex;
            if (lastBarIndex >= index || (lastBarComputationInProgress && lastBarComputationIndex >= index)) {
                clearLastBarCacheLocked();
                lastBarIndex = -1;
            }
        }

        if (index <= 0) {
            clearFirstBarCache();
        }

        cache.invalidateFrom(index);
        int cacheHighest = cache.getHighestResultIndex();

        // 在最后一次缓存的信息仍然有效时，应保留该信息。这样可以避免在主缓存中不包含最后一次缓存的结果时，导致 highestResultIndex 的值下降。
        highestResultIndex = Math.max(cacheHighest, lastBarIndex);
    }

    /**
     * 清除最后一根 K 线的缓存状态。
     */
    private void clearLastBarCache() {
        synchronized (lastBarLock) {
            clearLastBarCacheLocked();
        }
    }

    private void clearLastBarCacheLocked() {
        lastBarCacheInvalidationCount++;
        lastBarState = null;
        lastBarCachedResult = null;
        lastBarCachedIndex = -1;
    }

    private void clearFirstBarCache() {
        synchronized (firstBarLock) {
            firstBarCachedRemovedBarsCount = -1;
            firstBarHasCachedResult = false;
            firstBarCachedResult = null;
        }
    }

    /**
     * 标记在此线程上计算的值为临时值：它会被返回给调用者，但无论是此指标还是任何从它计算出的缓存指标都不会存储该值，因此后续读取时会重新计算。
     *
     * <p>
     * 当结果仅因为某种条件而未被定义时，从 {@link #calculate(int)}
     * 调用，例如历史数据在计算过程中不断变化，或者某个源曾经失败过。不应标记确定性未定义的结果：它们是最终答案，应保存在缓存中。
     *
     * @since 0.29.1
     */
    protected static void markResultTransient() {
        TransientScope scope = TRANSIENT_SCOPE.get();
        // 在评估之外，标记会延续到下一个评估中。
        if (scope.depth > 0) {
            scope.tainted = true;
        }
    }

    /**
     * 该线程上进行的计算是否读取了临时值（参见 {@link #markResultTransient()}）。
     *
     * <p>
     * 那些在缓存之外保持状态的指标，例如运行总和或扫描边界，在返回 {@code true} 时不得进行更改：它们所更改的值并非最终答案。一个虚假的
     * {@code true} 只会导致重新计算。
     *
     * @return {@code true} 在此计算过程中读取到临时值
     * @since 0.29.1
     */
    protected static boolean isResultTransient() {
        return TRANSIENT_SCOPE.get().tainted;
    }

    /**
     * 执行 {@code read} 操作并返回其结果，或者在读取到的值为 {@link #markResultTransient()} 标记时抛出异常。
     *
     * <p>
     * 在结果被提交到与当前缓存不同的状态时，例如增量扫描边界或分析快照时，使用此选项，以避免在此处记录临时值，而是由调用者重新尝试。
     *
     * @param read  要执行的读取操作，通常是一个源指标查找
     * @param index K 线索引已传递至 {@code read}
     * @param <V>   数值类型
     * @return 读取的值
     * @throws TransientValueException 当读取的值为临时值时
     * @since 0.29.1 (public since 0.30.2)
     */
    public static <V> V readNonTransient(IntFunction<V> read, int index) {
        TransientScope scope = enterTransientScope();
        boolean outerTainted = scope.tainted;
        scope.tainted = false;
        V value;
        boolean tainted;
        try {
            value = read.apply(index);
        } finally {
            tainted = scope.tainted;
            scope.tainted = outerTainted || tainted;
            exitTransientScope(scope);
        }
        if (tainted) {
            throw new TransientValueException(index);
        }
        return value;
    }

    /**
     * 在 {@link #readNonTransient(IntFunction, int)}
     * 触发时，如果读取的值属于短暂性，则会被丢弃。之后在同一索引处再次读取可能仍然有效。
     *
     * @since 0.29.1
     */
    public static final class TransientValueException extends RuntimeException {
        @Serial
        private static final long serialVersionUID = 1L;

        TransientValueException(int index) {
            super("transient value at index " + index);
        }
    }

    private static final ThreadLocal<TransientScope> TRANSIENT_SCOPE = ThreadLocal.withInitial(TransientScope::new);

    /**
     * 针对一个顶级评估的线程状态。临时值被保存在 {@code values} 中，直到评估结束，因此递归指标会读取其临时前驱值，而不是重新计算整个链。
     */
    static final class TransientScope {
        private int depth;
        boolean tainted;
        private boolean retriesExhausted;
        private Map<CachedIndicator<?>, Map<Integer, Object>> values;
        // 按创建顺序进行条目排列；列表中的深度不会减少，因为较深的条目在读取时会被丢弃。通过深度而非深度零进行丢弃，可以避免在 StackOverflowError
        // 线程中因固定陈旧值而导致帧丢失的问题。
        private final ArrayList<TransientEntry> entries = new ArrayList<>();

        private Map<Integer, Object> valuesOf(CachedIndicator<?> indicator) {
            return values == null ? null : values.get(indicator);
        }

        private void put(CachedIndicator<?> indicator, int index, Object value) {
            if (values == null) {
                values = new IdentityHashMap<>();
            }
            values.computeIfAbsent(indicator, ignored -> new HashMap<>()).put(index, value);
            entries.add(new TransientEntry(indicator, index, depth));
        }

        private void dropDeeperThan(int keptDepth) {
            for (int i = entries.size() - 1; i >= 0 && entries.get(i).depth() > keptDepth; i--) {
                TransientEntry entry = entries.remove(i);
                Map<Integer, Object> indicatorValues = values.get(entry.indicator());
                indicatorValues.remove(entry.index());
                if (indicatorValues.isEmpty()) {
                    values.remove(entry.indicator());
                }
            }
        }
    }

    private record TransientEntry(CachedIndicator<?> indicator, int index, int depth) {
    }

    /**
     * 在计算该指标的缓存存储中，会保留一个临时值。切勿让该指标的 {@link #getValue(int)} 逸出缓存存储。
     */
    static final class TransientResult extends RuntimeException {
        @Serial
        private static final long serialVersionUID = 1L;

        final transient Object value;
        final int index;

        TransientResult(Object value, int index) {
            super(null, null, false, false);
            this.value = value;
            this.index = index;
        }
    }

    static TransientScope enterTransientScope() {
        TransientScope scope = TRANSIENT_SCOPE.get();
        if (scope.depth == 0) {
            scope.retriesExhausted = false;
        }
        scope.depth++;
        return scope;
    }

    static void exitTransientScope(TransientScope scope) {
        int depth = --scope.depth;
        if (!scope.entries.isEmpty()) {
            scope.dropDeeperThan(depth);
        }
        if (depth <= 0) {
            scope.depth = 0;
            scope.tainted = false;
        }
    }

    final T calculateTracked(int index) {
        TransientScope scope = TRANSIENT_SCOPE.get();
        Map<Integer, Object> transientValues = scope.valuesOf(this);
        if (transientValues != null && transientValues.containsKey(index)) {
            scope.tainted = true;
            throw new TransientResult(transientValues.get(index), index);
        }
        boolean outerTainted = scope.tainted;
        scope.tainted = false;
        T value;
        boolean tainted;
        try {
            value = calculate(index);
        } finally {
            tainted = scope.tainted;
            scope.tainted = outerTainted || tainted;
        }
        if (!tainted) {
            return value;
        }
        scope.put(this, index, value);
        throw new TransientResult(value, index);
    }

    /**
     * 返回底层缓存缓冲区。
     * <p>
     * 仅供子类内部使用（例如，RecursiveCachedIndicator）
     *
     * @return 缓存缓冲区
     */
    CachedBuffer<T> getCache() {
        return cache;
    }

    /**
     * 检查指定的索引是否已经被计算并缓存。
     *
     * @param index K 线索引
     * @return 如果索引已缓存，则返回 true，否则返回 false
     */
    protected boolean isCached(int index) {
        return cache.isCached(index);
    }
}
