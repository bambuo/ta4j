/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.volume;

import java.util.concurrent.locks.ReentrantLock;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 依赖于成交量加权平均价格（VWAP）窗口的指标的基础类目。
 * <p>
 * 实现部分定义了窗口起始索引（例如滚动窗口或在重要事件后重置的锚点），并且该类执行了具有适当 NaN 传播的共享加权聚合。
 *
 * @since 0.19
 */
public abstract class AbstractVWAPIndicator extends CachedIndicator<Num> {

    protected final Indicator<Num> priceIndicator;
    protected final Indicator<Num> volumeIndicator;
    private final transient ReentrantLock rollingLock = new ReentrantLock();
    private transient volatile int rollingIndex = -1;
    private transient volatile int rollingStart = -1;
    private transient volatile long rollingRevision = -1;
    private transient Num rollingWeighted;
    private transient Num rollingSquared;
    private transient Num rollingVolume;
    private transient int rollingUpdates;

    /**
     * 创建一个新的 AbstractVWAPIndicator 实例。
     */
    protected AbstractVWAPIndicator(Indicator<Num> priceIndicator, Indicator<Num> volumeIndicator) {
        super(priceIndicator, volumeIndicator);
        this.priceIndicator = priceIndicator;
        this.volumeIndicator = volumeIndicator;
    }

    abstract AbstractVWAPIndicator copy();

    /**
     * 在请求的索引处计算指标值。
     */
    @Override
    protected final Num calculate(int index) {
        if (index < getBarSeries().getBeginIndex() + getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        int startIndex = getWindowStartIndex(index);
        // 从临时读取中得到的窗口开始时间是暂定的。
        if (startIndex > index || isResultTransient()) {
            return NaN.NaN;
        }
        VWAPValues values = collectValues(startIndex, index);
        if (!values.isValid()) {
            return values.asNaN();
        }
        return map(values);
    }

    /**
     * 将聚合的 VWAP 数值映射到指标输出中。
     *
     * @param values 聚合的 VWAP 值
     * @return 聚合的指标值
     *
     * @since 0.19
     */
    protected Num map(VWAPValues values) {
        return values.mean();
    }

    /**
     * 返回给定索引的包含窗口起始索引。
     *
     * @param index 当前 K 线索引
     * @return VWAP 窗口的包含起始索引
     *
     * @since 0.19
     */
    public final int getWindowStartIndex(int index) {
        int beginIndex = getBarSeries().getBeginIndex();
        int resolved = resolveWindowStartIndex(index);
        if (resolved < beginIndex) {
            return beginIndex;
        }
        return resolved;
    }

    /**
     * 实现必须确定所提供的 K 线索引对应的包含性窗口起始索引。返回的索引可能位于 K
     * 线序列起始索引之前；{@link #getWindowStartIndex(int)} 辅助工具将根据需要对其进行限制。
     *
     * @param index 当前 K 线索引
     * @return 限制前，VWAP 窗口的包含起始索引
     *
     * @since 0.19
     */
    protected abstract int resolveWindowStartIndex(int index);

    /**
     * 收集所请求范围内的加权聚合数据。
     *
     * @param startIndex 包含窗口开始
     * @param endIndex   包含窗口结束时间
     * @return 聚合数据
     *
     * @since 0.19
     */
    @SuppressFBWarnings(value = "AT_STALE_THREAD_WRITE_OF_PRIMITIVE", justification = "Rolling aggregate state is read and written only while holding rollingLock.")
    protected final VWAPValues collectValues(int startIndex, int endIndex) {
        NumFactory factory = getBarSeries().numFactory();
        boolean supported = IndicatorUtils.isSameSeries(priceIndicator.getBarSeries(), volumeIndicator.getBarSeries())
                && (!(factory.zero() instanceof DecimalNum decimal) || decimal.getMathContext().getPrecision() >= 16);
        var snapshot = supported ? synchronizeCacheWithSeries(getBarSeries()) : null;
        boolean terminal = snapshot != null && endIndex == snapshot.endIndex();
        if (terminal && endIndex > startIndex) {
            getValue(endIndex - 1);
        }
        int checkpoint = rollingIndex;
        int previousStart = rollingStart;
        long revision = rollingRevision;
        if (snapshot != null && checkpoint == endIndex - 1 && previousStart >= getBarSeries().getBeginIndex()
                && startIndex >= previousStart && startIndex <= previousStart + 1 && isCached(checkpoint)) {
            var changes = getBarSeries().getBarSeriesChangeSnapshot(revision);
            Num price = priceIndicator.getValue(endIndex);
            Num volume = volumeIndicator.getValue(endIndex);
            Num oldPrice = startIndex == previousStart ? null : priceIndicator.getValue(previousStart);
            Num oldVolume = startIndex == previousStart ? null : volumeIndicator.getValue(previousStart);
            VWAPValues result = advance(checkpoint, previousStart, revision, changes, startIndex, endIndex, price,
                    volume, oldPrice, oldVolume, terminal, factory);
            if (result != null) {
                return result;
            }
        }
        Num weightedPriceSum = factory.zero();
        Num weightedSquareSum = factory.zero();
        Num volumeSum = factory.zero();
        boolean hasContribution = false;

        for (int i = startIndex; i <= endIndex; i++) {
            Num price = priceIndicator.getValue(i);
            Num volume = volumeIndicator.getValue(i);
            if (!Num.isFinite(price) || !Num.isFinite(volume) || volume.isNegative()) {
                return VWAPValues.invalid(factory);
            }
            if (volume.isZero()) {
                continue;
            }
            hasContribution = true;
            Num weightedPrice = price.multipliedBy(volume);
            weightedPriceSum = weightedPriceSum.plus(weightedPrice);
            weightedSquareSum = weightedSquareSum.plus(price.multipliedBy(price).multipliedBy(volume));
            volumeSum = volumeSum.plus(volume);
        }

        if (!hasContribution || volumeSum.isZero()) {
            return VWAPValues.empty(factory);
        }
        if (snapshot != null && !terminal && snapshot.revision() >= 0 && Num.isFinite(weightedPriceSum)
                && Num.isFinite(weightedSquareSum) && Num.isFinite(volumeSum) && rollingLock.tryLock()) {
            try {
                rollingWeighted = weightedPriceSum;
                rollingSquared = weightedSquareSum;
                rollingVolume = volumeSum;
                rollingUpdates = 0;
                rollingStart = startIndex;
                rollingIndex = endIndex;
                rollingRevision = snapshot.revision();
            } finally {
                rollingLock.unlock();
            }
        }

        return VWAPValues.valid(weightedPriceSum, weightedSquareSum, volumeSum, factory);
    }

    private VWAPValues advance(int expected, int previousStart, long expectedRevision,
            BarSeries.BarSeriesChangeSnapshot changes, int start, int end, Num price, Num volume, Num oldPrice,
            Num oldVolume, boolean terminal, NumFactory factory) {
        if (expectedRevision < 0 || changes.revision() < 0 || !Num.isFinite(price) || !Num.isFinite(volume)
                || volume.isNegative()
                || (oldPrice != null && (!Num.isFinite(oldPrice) || !Num.isFinite(oldVolume) || oldVolume.isNegative()))
                || !rollingLock.tryLock()) {
            return null;
        }
        try {
            if (rollingIndex != expected || rollingStart != previousStart || rollingRevision != expectedRevision
                    || end != expected + 1 || rollingUpdates >= end - start + 1
                    || (changes.earliestChangedIndex() >= 0 && changes.earliestChangedIndex() <= expected)
                    || changes.removedThroughIndex() >= previousStart) {
                return null;
            }
            Num weighted = rollingWeighted;
            Num squared = rollingSquared;
            Num totalVolume = rollingVolume;
            if (oldPrice != null && !oldVolume.isZero()) {
                weighted = weighted.minus(oldPrice.multipliedBy(oldVolume));
                squared = squared.minus(oldPrice.multipliedBy(oldPrice).multipliedBy(oldVolume));
                totalVolume = totalVolume.minus(oldVolume);
            }
            if (!volume.isZero()) {
                weighted = weighted.plus(price.multipliedBy(volume));
                squared = squared.plus(price.multipliedBy(price).multipliedBy(volume));
                totalVolume = totalVolume.plus(volume);
            }
            Num threshold = factory.numOf(100000000);
            if (!Num.isFinite(weighted) || !Num.isFinite(squared) || !Num.isFinite(totalVolume)
                    || totalVolume.isNegative() || squared.isNegative()
                    || (oldPrice != null && ((!rollingWeighted.isZero()
                            && weighted.abs().isLessThan(rollingWeighted.abs().dividedBy(threshold)))
                            || (!rollingVolume.isZero()
                                    && totalVolume.abs().isLessThan(rollingVolume.abs().dividedBy(threshold)))
                            || (!rollingSquared.isZero()
                                    && squared.abs().isLessThan(rollingSquared.abs().dividedBy(threshold)))))) {
                return null;
            }
            if (!totalVolume.isZero()) {
                Num mean = weighted.dividedBy(totalVolume);
                Num squareMean = squared.dividedBy(totalVolume);
                Num variance = squareMean.minus(mean.multipliedBy(mean));
                if (!Num.isFinite(variance)
                        || variance.abs().isLessThanOrEqual(squareMean.abs().dividedBy(threshold))) {
                    return null;
                }
            }
            if (!terminal) {
                rollingWeighted = weighted;
                rollingSquared = squared;
                rollingVolume = totalVolume;
                rollingStart = start;
                rollingUpdates++;
                rollingIndex = end;
            }
            rollingRevision = changes.revision();
            return totalVolume.isZero() ? VWAPValues.empty(factory)
                    : VWAPValues.valid(weighted, squared, totalVolume, factory);
        } catch (ArithmeticException e) {
            return null;
        } finally {
            rollingLock.unlock();
        }
    }

    /**
     * 派生指标所使用的聚合 VWAP 值。
     */
    protected static final class VWAPValues {

        private final Num weightedPriceSum;
        private final Num weightedSquareSum;
        private final Num volumeSum;
        private final NumFactory factory;
        private final boolean valid;

        /**
         * 实现无效
         */
        private static VWAPValues invalid(NumFactory factory) {
            return new VWAPValues(NaN.NaN, NaN.NaN, NaN.NaN, factory, false);
        }

        /**
         * 实现为空。
         */
        private static VWAPValues empty(NumFactory factory) {
            return new VWAPValues(NaN.NaN, NaN.NaN, NaN.NaN, factory, false);
        }

        private static VWAPValues valid(Num weightedPriceSum, Num weightedSquareSum, Num volumeSum,
                NumFactory factory) {
            return new VWAPValues(weightedPriceSum, weightedSquareSum, volumeSum, factory, true);
        }

        private VWAPValues(Num weightedPriceSum, Num weightedSquareSum, Num volumeSum, NumFactory factory,
                boolean valid) {
            this.weightedPriceSum = weightedPriceSum;
            this.weightedSquareSum = weightedSquareSum;
            this.volumeSum = volumeSum;
            this.factory = factory;
            this.valid = valid;
        }

        /**
         * 返回是否有效
         */
        public boolean isValid() {
            return valid;
        }

        /**
         * 实现为 na n。
         */
        public Num asNaN() {
            return NaN.NaN;
        }

        /**
         * 实现均值
         */
        public Num mean() {
            return weightedPriceSum.dividedBy(volumeSum);
        }

        /**
         * 采用加权平方均值算法。
         */
        public Num weightedSquareMean() {
            return weightedSquareSum.dividedBy(volumeSum);
        }

        /**
         * 返回成交量总和。
         */
        public Num getVolumeSum() {
            return volumeSum;
        }

        /**
         * 返回工厂数据。
         */
        public NumFactory getFactory() {
            return factory;
        }
    }

}
