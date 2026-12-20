/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott.swing;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.elliott.ElliottDegree;
import org.ta4j.core.indicators.elliott.ElliottSwingIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.zigzag.ZigZagStateIndicator;
import org.ta4j.core.num.Num;

/**
 * 根据波动率调整 ZigZag 反转阈值的摆动检测器。
 *
 * <p>
 * 当固定反转阈值对波动率的变化过于严格时，使用此检测器。 它从 ATR 中推导出反转阈值，并可选地进行平滑处理，然后将结果输入到基于 ZigZag
 * 的波段检测器中。 在相同的序列和程度上重复检测时，会重用一个有限的指标管道，因此实时更新会推进递归的 ZigZag 状态，而不是重新扫描全部历史数据。
 * 用于回溯的历史查询会重建管道结构，以保留因果枢轴确认。
 *
 * <p>
 * 没有 K
 * 线历史数据的系列在评估前后通过保留的高值、低值和收盘价重新验证。更改历史数据会重新构建检测器的相关指标；支持的修订保留了固定大小的历史数据检查。指标评估在检测器系列读取范围之外进行。
 *
 * <p>
 * 在查询重试过程中，直到前后历史观测结果一致为止，最多可重试八次；如果针对一个不断变化的序列进行查询，则会抛出
 * {@link java.util.ConcurrentModificationException} 错误。
 *
 * @since 0.22.2
 */
public final class AdaptiveZigZagSwingDetector implements SwingDetector {

    private final AdaptiveZigZagConfig config;
    private final ReentrantLock detectionLock = new ReentrantLock();
    private WeakReference<BarSeries> cachedSeries = new WeakReference<>(null);
    private ElliottDegree cachedDegree;
    private ElliottSwingIndicator cachedIndicator;
    private int cachedIndex = -1;
    private SwingHistorySnapshot observedHistory;

    /**
     * 使用提供的配置创建一个检测器。
     *
     * @param config 自适应 ZigZag 配置
     * @since 0.22.2
     */
    public AdaptiveZigZagSwingDetector(final AdaptiveZigZagConfig config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    @Override
    public SwingDetectorResult detect(final BarSeries series, final int index, final ElliottDegree degree) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(degree, "degree");
        // 永远不要等待可能本身也在等待读取此系列内容的所有者。
        // 呼叫者已经可以持有该系列锁；争用会使用一个新的图表。
        if (!detectionLock.tryLock()) {
            return new AdaptiveZigZagSwingDetector(config).detect(series, index, degree);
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
                if (cachedIndicator == null || cachedSeries.get() != series || cachedDegree != degree || changed
                        || clampedIndex < cachedIndex) {
                    final Indicator<Num> highPrice = new HighPriceIndicator(series);
                    final Indicator<Num> lowPrice = new LowPriceIndicator(series);
                    final Indicator<Num> atr = new ATRIndicator(series, config.atrPeriod());
                    final Indicator<Num> smoothedAtr = config.smoothingPeriod() > 1
                            ? new SMAIndicator(atr, config.smoothingPeriod())
                            : atr;
                    final Indicator<Num> threshold = new AdaptiveZigZagThresholdIndicator(smoothedAtr, config);
                    final ZigZagStateIndicator state = new ZigZagStateIndicator(highPrice, lowPrice, threshold);
                    cachedSeries = new WeakReference<>(series);
                    cachedDegree = degree;
                    cachedIndicator = ElliottSwingIndicator.zigZag(state, highPrice, lowPrice, degree);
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
                    cachedIndex = clampedIndex;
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
     * @return 自适应配置
     * @since 0.22.2
     */
    public AdaptiveZigZagConfig getConfig() {
        return config;
    }

    private static final class AdaptiveZigZagThresholdIndicator extends CachedIndicator<Num> {

        private final Indicator<Num> baseIndicator;
        private final AdaptiveZigZagConfig config;
        private final Num minThreshold;
        private final Num maxThreshold;
        private final Num multiplier;

        private AdaptiveZigZagThresholdIndicator(final Indicator<Num> baseIndicator,
                final AdaptiveZigZagConfig config) {
            super(baseIndicator.getBarSeries());
            this.baseIndicator = Objects.requireNonNull(baseIndicator, "baseIndicator");
            this.config = Objects.requireNonNull(config, "config");
            this.multiplier = getBarSeries().numFactory().numOf(config.atrMultiplier());
            this.minThreshold = getBarSeries().numFactory().numOf(config.minThreshold());
            this.maxThreshold = getBarSeries().numFactory().numOf(config.maxThreshold());
        }

        @Override
        protected Num calculate(final int index) {
            Num base = baseIndicator.getValue(index);
            if (Num.isNaNOrNull(base)) {
                return base;
            }
            Num value = base.multipliedBy(multiplier);
            if (config.hasMinClamp() && value.isLessThan(minThreshold)) {
                value = minThreshold;
            }
            if (config.hasMaxClamp() && value.isGreaterThan(maxThreshold)) {
                value = maxThreshold;
            }
            return value;
        }

        @Override
        public int getCountOfUnstableBars() {
            return baseIndicator.getCountOfUnstableBars();
        }
    }
}
