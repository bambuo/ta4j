/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott.swing;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.RecentProminenceSwingHighIndicator;
import org.ta4j.core.indicators.RecentProminenceSwingLowIndicator;
import org.ta4j.core.indicators.elliott.ElliottDegree;
import org.ta4j.core.indicators.elliott.ElliottSwingIndicator;

/**
 * 由有限的价格高点和低点支撑的摆动检测器。
 *
 * <p>
 * Prominence 在固定相邻分形和反转距离 ZigZag 之间提供了一个独特的中间地带：候选对象必须是局部极值，并且必须明显高于或低于其周围的基线。
 *
 * <p>
 * 没有 K 线历史数据的系列在评估前后通过保留的高值、低值和收盘价来重新验证有效性。
 * 当历史记录发生更改时，会重新生成检测器的相关指标；支持的对历史记录进行修正操作则能保持恒定大小的历史记录检查。 指标评估在探测器系列读取范围之外进行。
 * 在查询重试过程中，直到“before/after”观察结果一致为止，最多可重试八次；如果针对一个不断变化的序列进行查询，则会抛出
 * {@link java.util.ConcurrentModificationException} 错误。
 *
 * @since 0.23.1
 */
public final class ProminenceSwingDetector implements SwingDetector {

    private final ProminenceSwingConfig config;
    private final ReentrantLock detectionLock = new ReentrantLock();
    private transient WeakReference<BarSeries> cachedSeries = new WeakReference<>(null);
    private transient ElliottDegree cachedDegree;
    private transient ElliottSwingIndicator cachedIndicator;
    private SwingHistorySnapshot observedHistory;

    /**
     * 创建具有 {@link ProminenceSwingConfig#defaults()} 的检测器
     *
     * @since 0.23.1
     */
    public ProminenceSwingDetector() {
        this(ProminenceSwingConfig.defaults());
    }

    /**
     * 使用提供的配置创建了一个检测器。
     *
     * @param config 突出度配置
     * @since 0.23.1
     */
    public ProminenceSwingDetector(final ProminenceSwingConfig config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    @Override
    public SwingDetectorResult detect(final BarSeries series, final int index, final ElliottDegree degree) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(degree, "degree");
        // 永远不要等待可能本身也在等待读取此系列内容的所有者。
        // 呼叫者已经可以持有该系列锁；争用会使用一个新的图表。
        if (!detectionLock.tryLock()) {
            return new ProminenceSwingDetector(config).detect(series, index, degree);
        }
        try {
            for (int attempt = 1;; attempt++) {
                final boolean changed = series.withReadLock(() -> {
                    final boolean historyChanged = cachedIndicator != null && cachedSeries.get() == series
                            && observedHistory.hasChangedIn(series, false);
                    observedHistory = SwingHistorySnapshot.capture(series);
                    return historyChanged;
                });
                if (observedHistory.endIndex() < observedHistory.beginIndex()) {
                    cachedIndicator = null;
                    return new SwingDetectorResult(List.of(), List.of());
                }
                final int clampedIndex = Math.max(observedHistory.beginIndex(),
                        Math.min(index, observedHistory.endIndex()));
                if (cachedIndicator == null || cachedSeries.get() != series || cachedDegree != degree || changed) {
                    cachedSeries = new WeakReference<>(series);
                    cachedDegree = degree;
                    cachedIndicator = new ElliottSwingIndicator(new RecentProminenceSwingHighIndicator(series, config),
                            new RecentProminenceSwingLowIndicator(series, config), degree);
                }
                SwingDetectorResult result = null;
                IndexOutOfBoundsException evaluationFailure = null;
                try {
                    // 指标缓存在读取 K 线之前会获取自己的锁。
                    // 图表必须在我们的短期阅读范围之外运行。
                    result = SwingDetectorResult.fromSwings(cachedIndicator.getValue(clampedIndex));
                } catch (IndexOutOfBoundsException exception) {
                    evaluationFailure = exception;
                }
                final boolean changedDuringEvaluation = series
                        .withReadLock(() -> observedHistory.hasChangedIn(series, true));
                if (!changedDuringEvaluation && evaluationFailure == null) {
                    return result;
                }
                // 丢弃整个依赖图，包括 ATR 和递归状态，这样重试操作就无法从其他历史记录中继承值。
                cachedIndicator = null;
                observedHistory = null;
                if (!changedDuringEvaluation) {
                    throw evaluationFailure;
                }
                SwingHistorySnapshot.requireAnotherAttempt(attempt, evaluationFailure);
            }
        } finally {
            detectionLock.unlock();
        }
    }

    /**
     * @return 突出度配置
     * @since 0.23.1
     */
    public ProminenceSwingConfig getConfig() {
        return config;
    }

}
