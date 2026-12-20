/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.supportresistance;

import static org.ta4j.core.indicators.IndicatorUtils.isSameSeries;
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
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.num.Num;

/**
 * 价格簇支撑和阻力指标的基础类。
 *
 * <p>
 * 具体实现为同样受欢迎的集群提供了解绑行为。
 *
 * @since 0.22.3
 */
public abstract class AbstractPriceClusterIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> priceIndicator;
    private final Indicator<Num> weightIndicatorSource;
    private final int lookbackCount;
    private final Num tolerance;
    private transient Indicator<Num> weightIndicator;
    private transient Map<Integer, Integer> clusterIndexCache;
    private transient int lastPrunedCacheBeginIndex;

    /**
     * 构造方法。
     *
     * @param priceIndicator 价格来源聚类
     * @param lookbackCount  需要评估的 K 线数量（对于整个历史记录，该数值为非正数）
     * @param tolerance      桶成员资格的绝对容忍度
     * @since 0.22.3
     */
    protected AbstractPriceClusterIndicator(Indicator<Num> priceIndicator, int lookbackCount, Num tolerance) {
        this(validatedConfig(priceIndicator, null, null, lookbackCount, tolerance));
    }

    /**
     * 支持自定义权重指标的构造方法。
     *
     * @param priceIndicator  价格来源聚类
     * @param weightIndicator 可选权重指标（在 {@code null} 情况下默认为单位权重）
     * @param lookbackCount   需要评估的 K 线数量（对于整个历史记录，该数值为非正数）
     * @param tolerance       桶成员资格的绝对容忍度
     * @since 0.22.3
     */
    protected AbstractPriceClusterIndicator(Indicator<Num> priceIndicator, Indicator<Num> weightIndicator,
            int lookbackCount, Num tolerance) {
        this(validatedConfig(priceIndicator, weightIndicator, weightIndicator, lookbackCount, tolerance));
    }

    /**
     * 支持使用独立的来源指标和衍生权重指标。
     *
     * @param priceIndicator        价格来源聚类
     * @param weightIndicator       用于权重计算的指标
     * @param weightIndicatorSource 用于序列化的逻辑权重指标
     * @param lookbackCount         需要评估的 K 线数量（对于整个历史记录，该数值为非正数）
     * @param tolerance             桶成员资格的绝对容忍度
     * @since 0.22.3
     */
    protected AbstractPriceClusterIndicator(Indicator<Num> priceIndicator, Indicator<Num> weightIndicator,
            Indicator<Num> weightIndicatorSource, int lookbackCount, Num tolerance) {
        this(validatedConfig(priceIndicator, weightIndicator, weightIndicatorSource, lookbackCount, tolerance));
    }

    private AbstractPriceClusterIndicator(Config config) {
        super(config.priceIndicator(), config.weightIndicator(), config.weightIndicatorSource());
        this.priceIndicator = config.priceIndicator();
        this.lookbackCount = config.lookbackCount();
        this.tolerance = config.tolerance();
        this.weightIndicator = config.weightIndicator();
        this.weightIndicatorSource = config.weightIndicatorSource();
        this.clusterIndexCache = new ConcurrentHashMap<>();
        this.lastPrunedCacheBeginIndex = config.series().getBeginIndex() - 1;
    }

    private static Config validatedConfig(Indicator<Num> priceIndicator, Indicator<Num> weightIndicator,
            Indicator<Num> weightIndicatorSource, int lookbackCount, Num tolerance) {
        Indicator<Num> validatedPriceIndicator = Objects.requireNonNull(priceIndicator,
                "priceIndicator must not be null");
        Num validatedTolerance = Objects.requireNonNull(tolerance, "tolerance must not be null");
        BarSeries series = Objects.requireNonNull(validatedPriceIndicator.getBarSeries(),
                "indicator must reference a bar series");
        if (!Num.isFinite(validatedTolerance) || validatedTolerance.isLessThan(series.numFactory().zero())) {
            throw new IllegalArgumentException("tolerance must be greater than or equal to zero");
        }
        Indicator<Num> resolvedWeight = weightIndicator;
        if (resolvedWeight == null) {
            resolvedWeight = new ConstantIndicator<>(series, series.numFactory().one());
        }
        Indicator<Num> resolvedSource = weightIndicatorSource != null ? weightIndicatorSource : resolvedWeight;
        if (!isSameSeries(series, resolvedWeight.getBarSeries())) {
            throw new IllegalArgumentException("weightIndicator must share the same bar series as priceIndicator");
        }
        if (!isSameSeries(series, resolvedSource.getBarSeries())) {
            throw new IllegalArgumentException(
                    "weightIndicatorSource must share the same bar series as priceIndicator");
        }
        return new Config(validatedPriceIndicator, resolvedWeight, resolvedSource, lookbackCount, validatedTolerance,
                series);
    }

    private static Config validatedSeriesConfig(BarSeries series, int lookbackCount, Num tolerance) {
        BarSeries validatedSeries = Objects.requireNonNull(series, "series must not be null");
        return validatedConfig(new ClosePriceIndicator(validatedSeries), null, null, lookbackCount, tolerance);
    }

    /**
     * 构造方法。
     *
     * @param series        支持该指标的 K 线序列
     * @param lookbackCount 需要评估的 K 线数量（对于整个历史记录，该数值为非正数）
     * @param tolerance     桶成员资格的绝对容忍度
     * @since 0.22.3
     */
    protected AbstractPriceClusterIndicator(BarSeries series, int lookbackCount, Num tolerance) {
        this(validatedSeriesConfig(series, lookbackCount, tolerance));
    }

    /**
     * 在请求的索引处计算指标值。
     */
    @Override
    protected Num calculate(int index) {
        BarSeries series = getBarSeries();
        if (series == null || index < series.getBeginIndex()) {
            clusterIndexCache().put(index, -1);
            return NaN;
        }
        pruneClusterIndexCache(series);
        if (index < series.getBeginIndex() + getCountOfUnstableBars()) {
            clusterIndexCache().put(index, -1);
            return NaN;
        }

        int startIndex = computeStartIndex(index, series);
        List<PriceCluster> clusters = buildClusters(startIndex, index);
        PriceCluster bestCluster = selectBestCluster(clusters);

        if (bestCluster == null) {
            clusterIndexCache().put(index, -1);
            return NaN;
        }

        clusterIndexCache().put(index, bestCluster.getLastIndex());
        return bestCluster.getRepresentativePrice();
    }

    /**
     * 返回包含源指标预热时间以及配置好的回溯窗口的不稳定预热时间。
     *
     * @return 不稳定 K 线的数量
     * @since 0.22.3
     */
    @Override
    public int getCountOfUnstableBars() {
        int componentUnstableBars = Math.max(priceIndicator.getCountOfUnstableBars(),
                weightIndicator().getCountOfUnstableBars());
        return componentUnstableBars + Math.max(0, lookbackCount - 1);
    }

    /**
     * 返回在请求的 K 线中属于主导集群的最新价格的索引。
     *
     * @param index K 线索引
     * @return 当没有集群可用时，使用最新的集群成员索引或 {@code -1}
     * @since 0.22.3
     */
    public int getClusterIndex(int index) {
        getValue(index);
        return clusterIndexCache().getOrDefault(index, -1);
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
     * 构建集群
     */
    private List<PriceCluster> buildClusters(int startIndex, int endIndex) {
        List<PriceCluster> clusters = new ArrayList<>();
        for (int i = startIndex; i <= endIndex; i++) {
            Num value = priceIndicator.getValue(i);
            if (!Num.isFinite(value)) {
                continue;
            }
            Num weight = weightIndicator().getValue(i);
            if (!Num.isFinite(weight) || !weight.isPositive()) {
                continue;
            }
            boolean assigned = false;
            for (PriceCluster cluster : clusters) {
                if (cluster.tryInclude(value, weight, i, tolerance)) {
                    assigned = true;
                    break;
                }
            }
            if (!assigned) {
                clusters.add(new PriceCluster(value, weight, i));
            }
        }
        return clusters;
    }

    /**
     * 选择最佳集群。
     */
    private PriceCluster selectBestCluster(List<PriceCluster> clusters) {
        PriceCluster best = null;
        for (PriceCluster cluster : clusters) {
            if (best == null || cluster.getTotalWeight().isGreaterThan(best.getTotalWeight())) {
                best = cluster;
                continue;
            }
            if (cluster.getTotalWeight().isEqual(best.getTotalWeight())) {
                if (cluster.getCount() > best.getCount()) {
                    best = cluster;
                    continue;
                }
                if (cluster.getCount() == best.getCount()) {
                    Num clusterPrice = cluster.getRepresentativePrice();
                    Num bestPrice = best.getRepresentativePrice();
                    if (preferLowerPriceOnTie()) {
                        if (clusterPrice.isLessThan(bestPrice)) {
                            best = cluster;
                            continue;
                        }
                    } else {
                        if (clusterPrice.isGreaterThan(bestPrice)) {
                            best = cluster;
                            continue;
                        }
                    }
                    if (clusterPrice.isEqual(bestPrice) && cluster.getLastIndex() > best.getLastIndex()) {
                        best = cluster;
                    }
                }
            }
        }
        return best;
    }

    /**
     * 表明是否应将价格较低的集群优先考虑。
     *
     * @return {@code true} 偏好较低的价格，{@code false} 偏好较高的价格
     * @since 0.22.3
     */
    protected abstract boolean preferLowerPriceOnTie();

    private static final class PriceCluster {
        private Num weightedSum;
        private Num totalWeight;
        private int count;
        private Num representativePrice;
        private int lastIndex;

        /**
         * 实现价格聚类功能。
         */
        private PriceCluster(Num value, Num weight, int index) {
            this.weightedSum = value.multipliedBy(weight);
            this.totalWeight = weight;
            this.count = 1;
            this.representativePrice = value;
            this.lastIndex = index;
        }

        /**
         * 实现尝试包括。
         */
        private boolean tryInclude(Num value, Num weight, int index, Num tolerance) {
            if (value.minus(representativePrice).abs().isLessThanOrEqual(tolerance)) {
                weightedSum = weightedSum.plus(value.multipliedBy(weight));
                totalWeight = totalWeight.plus(weight);
                count++;
                representativePrice = weightedSum.dividedBy(totalWeight);
                lastIndex = index;
                return true;
            }
            return false;
        }

        /**
         * 返回总权重。
         */
        private Num getTotalWeight() {
            return totalWeight;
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
     * 实施权重指标。
     */
    private Indicator<Num> weightIndicator() {
        if (weightIndicator == null) {
            weightIndicator = weightIndicatorSource;
        }
        return weightIndicator;
    }

    /**
     * 实现聚类索引缓存。
     */
    private Map<Integer, Integer> clusterIndexCache() {
        if (clusterIndexCache == null) {
            clusterIndexCache = new ConcurrentHashMap<>();
        }
        return clusterIndexCache;
    }

    /**
     * 修剪集群索引缓存。
     */
    private void pruneClusterIndexCache(BarSeries series) {
        int beginIndex = series.getBeginIndex();
        if (beginIndex <= lastPrunedCacheBeginIndex) {
            return;
        }
        clusterIndexCache().keySet().removeIf(cacheIndex -> cacheIndex < beginIndex);
        lastPrunedCacheBeginIndex = beginIndex;
    }

    private record Config(Indicator<Num> priceIndicator, Indicator<Num> weightIndicator,
            Indicator<Num> weightIndicatorSource, int lookbackCount, Num tolerance, BarSeries series) {
    }
}
