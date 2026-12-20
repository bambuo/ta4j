/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.BarSeries.BarSeriesChangeSnapshot;
import org.ta4j.core.Indicator;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * 递归缓存的 {@link Indicator indicator}
 *
 * <p>
 * 递归指标应扩展这一类别。
 *
 * <p>
 * 这个类可以防止在递归指标的第一次 getValue(int)调用时可能抛出的
 * StackOverflowError。当请求一个索引值，而最后一个缓存的值过旧或过远时，就会使用
 * {@link CachedBuffer#prefillUntil} 方法，迭代地计算从最后一个缓存的值到请求的值之间的所有值。
 *
 * <h2>线程安全</h2>
 * <p>
 * 这个类是线程安全的。与之前的版本不同，{@link #getValue(int)} 方法不再使用
 * {@code synchronized}。线程安全是通过底层 {@link CachedBuffer}
 * 的锁定机制实现的。那些依赖使用指标实例进行外部同步的代码必须进行更新。
 */
public abstract class RecursiveCachedIndicator<T> extends CachedIndicator<T> {

    /**
     * 用于执行迭代计算的递归阈值。
     * <p>
     * 这个阈值决定了何时从递归填充方式切换到迭代填充方式，以避免堆栈溢出。
     */
    private static final int RECURSION_THRESHOLD = 100;

    /**
     * 防止对同一指标重复递归填充预填充值。
     */
    private static final ThreadLocal<Map<RecursiveCachedIndicator<?>, Integer>> PREFILL_DEPTH = ThreadLocal
            .withInitial(IdentityHashMap::new);

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    protected RecursiveCachedIndicator(BarSeries series) {
        super(series);
    }

    /**
     * 构造方法。
     *
     * @param indicator 该指标（及其 K 线序列）；由于完全无效性，该指标被保留，并影响到该指标。
     */
    protected RecursiveCachedIndicator(Indicator<?> indicator) {
        super(indicator);
    }

    /**
     * 用于读取多个相关指标的递归指标构建器。
     *
     * @param firstSource       一个相关的指标（带有 K 线序列）；保留这样的指标可以使得全尾无效条件能够应用到该指标中
     * @param additionalSources 其他相关的指标也保留用于相同的传播
     * @since 0.24.2
     */
    protected RecursiveCachedIndicator(Indicator<?> firstSource, Indicator<?>... additionalSources) {
        super(firstSource, additionalSources);
    }

    /**
     * 递归指标构造方法，绑定到一个明确的 K
     * 线序列上，同时还会读取相关的指标，可能由另一个序列支持。源变化索引直接应用于消费者的索引空间；相同索引的读取需要在不同序列之间建立相应的绝对索引，如
     * {@link CachedIndicator#CachedIndicator(BarSeries, Indicator...)} 所描述。
     *
     * @param series       支持 K 线序列
     * @param dependencies 相关的指标被保留，因此完全无效的无效操作会传播到该指标
     * @since 0.24.3
     */
    protected RecursiveCachedIndicator(BarSeries series, Indicator<?>... dependencies) {
        super(series, dependencies);
    }

    /**
     * 递归指标默认会保留预计算的缓存值。
     * 子类从其前驱值计算每个值，因此它们的值编码了任何有限且不稳定的范围之前的历史信息，并且无法针对有界序列的保留窗口重新计算。
     * 若子类仅依赖固定长度的回溯窗口（例如成交量或相关性指标），必须重写此方法并返回 {@code false}，以便在窗口起点前移后重新计算失效区间内的值。
     *
     * @return {@code true}
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    @Override
    public T getValue(int index) {
        BarSeries series = getBarSeries();
        BarSeriesChangeSnapshot snapshot = null;
        if (series != null) {
            snapshot = synchronizeCacheWithSeries(series);
            T cached = cachedValueOrMiss(index, snapshot);
            if (!isCacheMiss(cached)) {
                return cached;
            }
        }
        TransientScope scope = enterTransientScope();
        try {
            if (snapshot != null) {
                prefillIfFarBehind(index, snapshot);
            }
            return super.getValue(index);
        } finally {
            exitTransientScope(scope);
        }
    }

    private void prefillIfFarBehind(int index, BarSeriesChangeSnapshot snapshot) {
        if (index <= snapshot.endIndex()) {
            int firstRetainedIndex = snapshot.removedThroughIndex() + 1;
            int startIndex = getCache().recursivePrefillStart(firstRetainedIndex, index);
            if (index - startIndex > RECURSION_THRESHOLD) {
                prefillMissingValues(startIndex, index);
            }
        }
    }

    /**
     * 迭代填充缺失值以避免堆栈溢出。
     *
     * <p>
     * 使用 {@link CachedBuffer#prefillUntil} 方法在单个写锁下迭代计算数值，避免了因重新进入锁和逐个索引查找指标所带来的开销。
     *
     * @param startIndex  开始填充的索引
     * @param targetIndex 目标索引（不含）
     */
    private void prefillMissingValues(int startIndex, int targetIndex) {
        Map<RecursiveCachedIndicator<?>, Integer> depthByIndicator = PREFILL_DEPTH.get();
        Integer depth = depthByIndicator.get(this);
        if (depth != null && depth > 0) {
            // 此主题上该指标的预填充数据已存在；跳过此步骤以避免无限递归。
            return;
        }

        // 首先增加深度，然后将所有后续操作放在 try-finally 中，以确保即使 prefillUntil 抛出异常也能进行清理工作。
        int newDepth = (depth == null ? 0 : depth) + 1;
        depthByIndicator.put(this, newDepth);
        try {
            // 使用缓存的 prefillUntil 在单个写锁下迭代计算数值
            int from = startIndex;
            while (from < targetIndex) {
                try {
                    getCache().prefillUntil(from, targetIndex, this::calculateTracked);
                    break;
                } catch (TransientResult transientResult) {
                    from = transientResult.index + 1;
                }
            }

            // 确保当另一个线程进一步推进 highestResultIndex 的缓存时，该缓存不会后退（例如，最后一帧的缓存）。
            updateHighestResultIndex(getCache().getHighestResultIndex());
        } finally {
            // 清理步骤：减少深度，如果深度为零则删除。
            cleanupPrefillDepth(depthByIndicator);
        }
    }

    /**
     * 清理当前线程中该指标的预填充深度跟踪。当没有指标有活跃的预填充时，完全移除 ThreadLocal 值。
     */
    private void cleanupPrefillDepth(Map<RecursiveCachedIndicator<?>, Integer> depthByIndicator) {
        Integer currentDepth = depthByIndicator.get(this);
        if (currentDepth == null || currentDepth <= 1) {
            depthByIndicator.remove(this);
        } else {
            depthByIndicator.put(this, currentDepth - 1);
        }

        // 当没有指标有活跃的预填充时，完全清理 ThreadLocal，以防止在长寿命线程中出现内存泄漏
        if (depthByIndicator.isEmpty()) {
            PREFILL_DEPTH.remove();
        }
    }
}
