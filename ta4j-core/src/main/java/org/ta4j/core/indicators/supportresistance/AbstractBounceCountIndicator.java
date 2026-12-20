/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.supportresistance;

import static org.ta4j.core.num.NaN.NaN;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 这是一种用于识别转折点处反弹的支持与阻力指标的基础类。
 *
 * <p>
 * 每当价格方向发生反转时（从上涨转为下跌，或從下跌轉為上漲），就會記錄一次波動。該類別將這些轉折點價格分為可配置的幾個區間，並返回最常見的區間的代表價格。
 *
 * @since 0.22.3
 */
public abstract class AbstractBounceCountIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> priceIndicator;
    private final int lookbackCount;
    private final Num bucketSize;
    private transient Map<Integer, Integer> bounceIndexCache;
    private transient int lastPrunedCacheBeginIndex;

    /**
     * Constructor 使用 {@link ClosePriceIndicator}。
     *
     * @param series     支持 K 线序列
     * @param bucketSize 用于分组反弹价格的绝对桶大小
     * @since 0.22.3
     */
    protected AbstractBounceCountIndicator(BarSeries series, Num bucketSize) {
        this(validatedSeriesConfig(series, bucketSize));
    }

    /**
     * 构造方法使用自定义价格指标
     *
     * @param priceIndicator 要分析的价格指标
     * @param bucketSize     用于分组反弹价格的绝对桶大小
     * @since 0.22.3
     */
    protected AbstractBounceCountIndicator(Indicator<Num> priceIndicator, Num bucketSize) {
        this(validatedConfig(priceIndicator, 0, bucketSize));
    }

    /**
     * 采用全配置构造方法
     *
     * @param priceIndicator 要分析的价格指标
     * @param lookbackCount  需要评估的 K 线数量（对于整个历史记录，该数值为非正数）
     * @param bucketSize     用于分组反弹价格的绝对桶大小
     * @since 0.22.3
     */
    protected AbstractBounceCountIndicator(Indicator<Num> priceIndicator, int lookbackCount, Num bucketSize) {
        this(validatedConfig(priceIndicator, lookbackCount, bucketSize));
    }

    private AbstractBounceCountIndicator(Config config) {
        super(config.priceIndicator());
        this.priceIndicator = config.priceIndicator();
        this.lookbackCount = config.lookbackCount();
        this.bucketSize = config.bucketSize();
        this.bounceIndexCache = new ConcurrentHashMap<>();
        this.lastPrunedCacheBeginIndex = config.series().getBeginIndex() - 1;
    }

    private static Config validatedConfig(Indicator<Num> priceIndicator, int lookbackCount, Num bucketSize) {
        Indicator<Num> validatedPriceIndicator = Objects.requireNonNull(priceIndicator,
                "priceIndicator must not be null");
        Num validatedBucketSize = Objects.requireNonNull(bucketSize, "bucketSize must not be null");
        BarSeries series = Objects.requireNonNull(validatedPriceIndicator.getBarSeries(),
                "indicator must reference a bar series");
        if (!Num.isFinite(validatedBucketSize) || validatedBucketSize.isLessThan(series.numFactory().zero())) {
            throw new IllegalArgumentException("bucketSize must be greater than or equal to zero");
        }
        return new Config(validatedPriceIndicator, lookbackCount, validatedBucketSize, series);
    }

    private static Config validatedSeriesConfig(BarSeries series, Num bucketSize) {
        BarSeries validatedSeries = Objects.requireNonNull(series, "series must not be null");
        return validatedConfig(new ClosePriceIndicator(validatedSeries), 0, bucketSize);
    }

    /**
     * 在请求的索引处计算指标值。
     */
    @Override
    protected Num calculate(int index) {
        BarSeries series = getBarSeries();
        if (series == null || index < series.getBeginIndex()) {
            bounceIndexCache().put(index, -1);
            return NaN;
        }
        pruneBounceIndexCache(series);
        if (index < series.getBeginIndex() + getCountOfUnstableBars()) {
            bounceIndexCache().put(index, -1);
            return NaN;
        }

        int startIndex = computeStartIndex(index, series);
        List<PriceBucket> buckets = tallyBounces(startIndex, index);
        PriceBucket bestBucket = selectBestBucket(buckets);

        if (bestBucket == null) {
            bounceIndexCache().put(index, -1);
            return NaN;
        }

        bounceIndexCache().put(index, bestBucket.getLastIndex());
        return bestBucket.getRepresentativePrice();
    }

    /**
     * 返回包含源指标预热时间以及配置好的回溯窗口的不稳定预热时间。
     *
     * @return 不稳定 K 线的数量
     * @since 0.22.3
     */
    @Override
    public int getCountOfUnstableBars() {
        int componentUnstableBars = priceIndicator.getCountOfUnstableBars();
        return componentUnstableBars + Math.max(0, lookbackCount - 1);
    }

    /**
     * 返回在请求的 K 线中，属于主导桶的最近一次反弹的索引。
     *
     * @param index K 线索引
     * @return 当没有反弹数据可用时，最新的反弹指数或 {@code -1}
     * @since 0.22.3
     */
    public int getBounceIndex(int index) {
        getValue(index);
        return bounceIndexCache().getOrDefault(index, -1);
    }

    /**
     * 计算起始索引
     */
    private int computeStartIndex(int index, BarSeries series) {
        if (lookbackCount <= 0) {
            return series.getBeginIndex();
        }
        int desiredStart = index - lookbackCount + 1;
        return Math.max(series.getBeginIndex(), desiredStart);
    }

    /**
     * 实现计数反弹功能。
     */
    private List<PriceBucket> tallyBounces(int startIndex, int endIndex) {
        List<PriceBucket> buckets = new ArrayList<>();
        Num zero = getBarSeries().numFactory().zero();

        int seededIndex = seedPreviousIndex(startIndex);
        Num previousValue = seededIndex >= 0 ? priceIndicator.getValue(seededIndex) : null;
        int previousIndex = seededIndex;
        Integer previousDirection = null;

        for (int i = startIndex; i <= endIndex; i++) {
            Num value = priceIndicator.getValue(i);
            if (!Num.isFinite(value)) {
                continue;
            }

            if (!Num.isFinite(previousValue)) {
                previousValue = value;
                previousIndex = i;
                continue;
            }

            Num delta = value.minus(previousValue);
            if (delta.isZero()) {
                previousValue = value;
                previousIndex = i;
                continue;
            }

            int direction = delta.isGreaterThan(zero) ? 1 : -1;
            if (previousDirection == null) {
                previousDirection = direction;
                previousValue = value;
                previousIndex = i;
                continue;
            }

            if (direction != previousDirection && previousIndex >= startIndex
                    && shouldRecordBounce(previousDirection, direction)) {
                registerBounce(buckets, previousValue, previousIndex);
            }

            previousDirection = direction;
            previousValue = value;
            previousIndex = i;
        }

        return buckets;
    }

    /**
     * 之前的索引种子。
     */
    private int seedPreviousIndex(int startIndex) {
        for (int i = startIndex - 1; i >= getBarSeries().getBeginIndex(); i--) {
            Num value = priceIndicator.getValue(i);
            if (Num.isFinite(value)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 记录反弹。
     */
    private void registerBounce(List<PriceBucket> buckets, Num bouncePrice, int bounceIndex) {
        for (PriceBucket bucket : buckets) {
            if (bucket.tryInclude(bouncePrice, bounceIndex, bucketSize)) {
                return;
            }
        }
        buckets.add(new PriceBucket(bouncePrice, bounceIndex, getBarSeries().numFactory()));
    }

    /**
     * 选择最佳桶位。
     */
    private PriceBucket selectBestBucket(List<PriceBucket> buckets) {
        PriceBucket best = null;
        for (PriceBucket bucket : buckets) {
            if (best == null || bucket.getCount() > best.getCount()) {
                best = bucket;
                continue;
            }
            if (bucket.getCount() == best.getCount()) {
                Num bucketPrice = bucket.getRepresentativePrice();
                Num bestPrice = best.getRepresentativePrice();
                if (preferLowerPriceOnTie()) {
                    if (bucketPrice.isLessThan(bestPrice)) {
                        best = bucket;
                        continue;
                    }
                } else {
                    if (bucketPrice.isGreaterThan(bestPrice)) {
                        best = bucket;
                        continue;
                    }
                }
                if (bucketPrice.isEqual(bestPrice) && bucket.getLastIndex() > best.getLastIndex()) {
                    best = bucket;
                }
            }
        }
        return best;
    }

    /**
     * 指示是否将捆绑桶给予较低的价格。
     *
     * @return {@code true} 偏好较低的价格，{@code false} 偏好较高的价格
     * @since 0.22.3
     */
    protected abstract boolean preferLowerPriceOnTie();

    /**
     * 该目标用于指示是否应将方向变化视为该指标的反弹。
     *
     * @param previousDirection 翻转前的方向（{@code 1} 表示上涨，{@code -1} 表示下跌）
     * @param newDirection      翻转后的方向（{@code 1} 表示上涨，{@code -1} 表示下跌）
     * @return {@code true} 当翻转为一次机会时，{@code false} 否则
     * @since 0.22.3
     */
    protected abstract boolean shouldRecordBounce(int previousDirection, int newDirection);

    private static final class PriceBucket {
        private final Num anchorPrice;
        private Num representativePrice;
        private int count;
        private int lastIndex;
        private final NumFactory numFactory;

        /**
         * 实施价格区间策略。
         */
        private PriceBucket(Num initialPrice, int initialIndex, NumFactory numFactory) {
            this.anchorPrice = initialPrice;
            this.representativePrice = initialPrice;
            this.count = 1;
            this.lastIndex = initialIndex;
            this.numFactory = numFactory;
        }

        /**
         * 实现尝试包括。
         */
        private boolean tryInclude(Num value, int index, Num bucketSize) {
            if (value.minus(anchorPrice).abs().isLessThanOrEqual(bucketSize)) {
                Num scaledCurrent = representativePrice.multipliedBy(numFactory.numOf(count));
                representativePrice = scaledCurrent.plus(value).dividedBy(numFactory.numOf(count + 1));
                count++;
                lastIndex = index;
                return true;
            }
            return false;
        }

        /**
         * 返回计数。
         */
        private int getCount() {
            return count;
        }

        /**
         * 返回代表价格。
         */
        private Num getRepresentativePrice() {
            return representativePrice;
        }

        /**
         * 返回最后一个索引。
         */
        private int getLastIndex() {
            return lastIndex;
        }
    }

    /**
     * 实现反弹指数缓存。
     */
    private Map<Integer, Integer> bounceIndexCache() {
        if (bounceIndexCache == null) {
            bounceIndexCache = new ConcurrentHashMap<>();
        }
        return bounceIndexCache;
    }

    /**
     * 修剪反弹指数缓存。
     */
    private void pruneBounceIndexCache(BarSeries series) {
        int beginIndex = series.getBeginIndex();
        if (beginIndex <= lastPrunedCacheBeginIndex) {
            return;
        }
        bounceIndexCache().keySet().removeIf(cacheIndex -> cacheIndex < beginIndex);
        lastPrunedCacheBeginIndex = beginIndex;
    }

    private record Config(Indicator<Num> priceIndicator, int lookbackCount, Num bucketSize, BarSeries series) {
    }
}
