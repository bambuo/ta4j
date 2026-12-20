/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.indicators.ReturnIndicator;
import org.ta4j.core.indicators.forecast.state.ReturnForecastState;
import org.ta4j.core.indicators.forecast.state.ReturnForecastStateIndicator;
import org.ta4j.core.indicators.statistics.EwmaVarianceIndicator;
import org.ta4j.core.num.Num;

/**
 * 构建可从 EWMA 均值和方差指标中得到的可重复使用的对数收益率预测状态。
 *
 * <p>
 * 公布的均值和方差是通过 {@link EwmaVarianceIndicator} 所拥有的一个共享的 EWMA
 * 均值估计器来计算的：当基础序列删除了其保留的部分后，实时实例将继续从其缓存的前一个实例中继承其矩和观测次数。
 * 新的或无效的链种子仅来自保留的历史数据，并排除合成头部回弹后的数据。 如果回波时间超过保留窗口的时间，则预测结果不稳定，且不会出现合成头部观察值。
 * 读取括号中的移除次数和 K 线历史数据，并重复这一过程，直到两者都稳定下来，因此状态永远不会混合来自不同 K 线修订时的数据。
 * 在没有任何历史数据修正的系列中，每次读取之前都会验证所有保留的 K 线数据，当重叠的数据发生变化时，会重新构建本地递归估计器以及缓存的返回依赖关系。
 * 在接收附加范围之前，会清除缓存的返回依赖项，同时保留未更改前缀中的时刻和计数。 这种替代方案每次读取的成本为O(保留的 K
 * 线)；具有修订意识的正常延续与保留能力无关。
 *
 * @since 0.22.9
 */
public final class EwmaReturnForecastStateIndicator extends CachedIndicator<ReturnForecastState>
        implements ReturnForecastStateIndicator<ReturnForecastState> {
    private final ReturnIndicator returnIndicator;
    private volatile transient EwmaVarianceIndicator varianceIndicator;
    private transient ValidObservationCountIndicator observationCountIndicator;
    private final int initializationBarCount;
    private final double decayFactor;
    private transient RetainedValues observedRetainedValues;
    private final DriftMode driftMode;

    /**
     * 构造方法使用默认的 EWMA 设置和零漂置。
     *
     * @param returnIndicator 对数收益率数据源
     * @since 0.22.9
     */
    public EwmaReturnForecastStateIndicator(ReturnIndicator returnIndicator) {
        this(returnIndicator, 30, 0.94d);
    }

    /**
     * 构造方法采用 EWMA 均值和方差方法，并带有零漂移特性。
     *
     * @param returnIndicator        对数收益率数据源
     * @param initializationBarCount 在状态稳定之前需要观察
     * @param decayFactor            {@code (0, 1)} 中的 EWMA 衰减因子
     * @since 0.22.9
     */
    public EwmaReturnForecastStateIndicator(ReturnIndicator returnIndicator, int initializationBarCount,
            double decayFactor) {
        this(returnIndicator, initializationBarCount, decayFactor, DriftMode.ZERO);
    }

    /**
     * 构造方法使用 EWMA 均值和方差。
     *
     * @param returnIndicator        对数收益率数据源
     * @param initializationBarCount 在状态稳定之前需要观察
     * @param decayFactor            {@code (0, 1)} 中的 EWMA 衰减因子
     * @param driftMode              趋势假设
     * @since 0.22.9
     */
    public EwmaReturnForecastStateIndicator(ReturnIndicator returnIndicator, int initializationBarCount,
            double decayFactor, DriftMode driftMode) {
        super(validateLogReturnIndicator(returnIndicator));
        if (initializationBarCount < 1) {
            throw new IllegalArgumentException("initializationBarCount must be >= 1");
        }
        if (Double.isNaN(decayFactor) || decayFactor <= 0d || decayFactor >= 1d) {
            throw new IllegalArgumentException("decayFactor must be in (0, 1)");
        }
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(returnIndicator, initializationBarCount,
                decayFactor);
        this.returnIndicator = returnIndicator;
        this.initializationBarCount = initializationBarCount;
        this.decayFactor = decayFactor;
        this.varianceIndicator = variance;
        this.observationCountIndicator = new ValidObservationCountIndicator(returnIndicator);
        this.driftMode = Objects.requireNonNull(driftMode, "driftMode must not be null");
    }

    @Override
    public synchronized ReturnForecastState getValue(int index) {
        BarSeries series = getBarSeries();
        for (int attempt = 0;; attempt++) {
            if (seriesChangeRetriesExhausted(attempt)) {
                return ReturnForecastState.unstable(index, 0, ReturnRepresentation.LOG);
            }
            int removedBarsCount = series.getRemovedBarsCount();
            long barHistoryRevision = series.getBarHistoryRevision();
            RetainedValues retainedValues = barHistoryRevision < 0L
                    ? series.withReadLock(() -> RetainedValues.capture(series))
                    : null;
            if (retainedValues != null
                    && (observedRetainedValues == null || !observedRetainedValues.matchesPrefixOf(retainedValues))) {
                resetForChangedValues();
            } else if (retainedValues != null && retainedValues.endIndex() > observedRetainedValues.endIndex()) {
                // 在所有者观察到这些 K 线之前，共享返回的读取器可能已经缓存了相关的 K 线。在接受扩展之前，请清除这些缓存，保留未更改的前缀中的时刻和计数。
                invalidateCacheIncludingDependencies();
            }
            ReturnForecastState value = super.getValue(index);
            if (series.getRemovedBarsCount() == removedBarsCount
                    && series.getBarHistoryRevision() == barHistoryRevision) {
                if (retainedValues == null) {
                    observedRetainedValues = null;
                    return value;
                }
                RetainedValues afterRead = series.withReadLock(() -> RetainedValues.capture(series));
                if (retainedValues.matchesPrefixOf(afterRead)) {
                    // 在此阅读过程中，追加的变量尚未通过源数据验证。
                    // 重置边界尚未确定；将其保持在接受的基础线之外。
                    observedRetainedValues = retainedValues;
                    return value;
                }
            }
            if (retainedValues != null) {
                // 源图表可能缓存了突变的一侧。
                // 在重建所有者本地均值、方差、计数和封装状态之前，清除系列读取范围之外的内容。
                resetForChangedValues();
                observedRetainedValues = null;
            }
            // 重试直到该元组属于一个稳定的头部和修订。
            // 修订日志会使已更改的后缀失效；纯驱逐操作会保留已消耗的时刻和观察次数。
        }
    }

    private void resetForChangedValues() {
        invalidateCacheIncludingDependencies();
        varianceIndicator = new EwmaVarianceIndicator(returnIndicator, initializationBarCount, decayFactor);
        observationCountIndicator = new ValidObservationCountIndicator(returnIndicator);
    }

    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.9
     */
    @Override
    public ReturnIndicator getReturnIndicator() {
        return returnIndicator;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.9
     */
    @Override
    public ReturnRepresentation getReturnRepresentation() {
        return ReturnRepresentation.LOG;
    }

    private static ReturnIndicator validateLogReturnIndicator(ReturnIndicator returnIndicator) {
        ReturnIndicator validated = Objects.requireNonNull(returnIndicator, "returnIndicator must not be null");
        if (validated.getReturnRepresentation() != ReturnRepresentation.LOG) {
            throw new IllegalArgumentException("returnIndicator must use ReturnRepresentation.LOG");
        }
        return validated;
    }

    @Override
    protected synchronized ReturnForecastState calculate(int index) {
        int observationCount = observationCountIndicator.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return ReturnForecastState.unstable(index, observationCount, ReturnRepresentation.LOG);
        }
        Num mean = varianceIndicator.getMeanIndicator().getValue(index);
        Num variance = varianceIndicator.getValue(index);
        if (observationCount <= 0 || !Num.isFinite(mean) || !Num.isFinite(variance)) {
            return ReturnForecastState.unstable(index, observationCount, ReturnRepresentation.LOG);
        }
        Num drift = driftMode == DriftMode.ZERO ? getBarSeries().numFactory().zero() : mean;
        return ReturnForecastState.stable(index, observationCount, ReturnRepresentation.LOG, mean, drift, variance);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.9
     */
    @Override
    public int getCountOfUnstableBars() {
        return Math.max(varianceIndicator.getMeanIndicator().getCountOfUnstableBars(),
                varianceIndicator.getCountOfUnstableBars());
    }

    /**
     * 在将收益率状态转换为预测路径时，使用漂移假设。
     *
     * @since 0.22.9
     */
    public enum DriftMode {

        /**
         * 使用零漂法。
         *
         * @since 0.22.9
         */
        ZERO,

        /**
         * 使用滚动均值作为漂移因子。
         *
         * @since 0.22.9
         */
        ROLLING_MEAN
    }

    // ReturnIndicator 可以读取任何 K 线字段。仅在有效期内捕获 K 线数据
    // 源读取范围；在评估其图时，会反转缓存/系列锁定顺序。追加操作会保留所有者本地的时间和计数，但在接受之前未观察到的扩展之前，必须清除源缓存。
    private record RetainedValues(int beginIndex, int endIndex, BarValues[] bars) {

        private static RetainedValues capture(BarSeries series) {
            int beginIndex = series.getBeginIndex();
            int endIndex = series.getEndIndex();
            BarValues[] bars = new BarValues[series.isEmpty() ? 0 : endIndex - beginIndex + 1];
            for (int offset = 0; offset < bars.length; offset++) {
                Bar bar = series.getBar(beginIndex + offset);
                bars[offset] = new BarValues(bar.getOpenPrice(), bar.getHighPrice(), bar.getLowPrice(),
                        bar.getClosePrice(), bar.getVolume(), bar.getAmount(), bar.getTrades(), bar.getTimePeriod(),
                        bar.getBeginTime(), bar.getEndTime());
            }
            return new RetainedValues(beginIndex, endIndex, bars);
        }

        private boolean matchesPrefixOf(RetainedValues current) {
            if (endIndex > current.endIndex || current.beginIndex < beginIndex) {
                return false;
            }
            int overlapBegin = Math.max(beginIndex, current.beginIndex);
            for (int index = overlapBegin; index <= endIndex; index++) {
                if (!bars[index - beginIndex].equals(current.bars[index - current.beginIndex])) {
                    return false;
                }
            }
            return true;
        }
    }

    private record BarValues(Num openPrice, Num highPrice, Num lowPrice, Num closePrice, Num volume, Num amount,
            long trades, Duration timePeriod, Instant beginTime, Instant endTime) {
    }

    private static final class ValidObservationCountIndicator extends RecursiveCachedIndicator<Integer> {

        private final Indicator<Num> indicator;
        private transient int chainStartIndex;

        private ValidObservationCountIndicator(Indicator<Num> indicator) {
            super(indicator);
            this.indicator = indicator;
        }

        @Override
        protected Integer calculate(int index) {
            int beginIndex = getBarSeries().getBeginIndex();
            if (beginIndex < 0) {
                return 0;
            }
            if (index < beginIndex) {
                return getValue(beginIndex);
            }
            Integer previousCount = index == beginIndex ? getCachedValueOrNull(index - 1) : getValue(index - 1);
            if (previousCount == null) {
                chainStartIndex = index;
                previousCount = 0;
            }
            long firstValidIndex = (long) chainStartIndex + indicator.getCountOfUnstableBars();
            if (index < firstValidIndex || !Num.isFinite(indicator.getValue(index))) {
                return 0;
            }
            return previousCount + 1;
        }

        @Override
        public int getCountOfUnstableBars() {
            return indicator.getCountOfUnstableBars();
        }

    }

}
