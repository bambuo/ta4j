/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.supportresistance;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.num.Num;

/**
 * 通过将处于可配置容差范围内的 K 线的关闭时间进行聚类，来估算阻力水平。
 *
 * @since 0.22.3
 */
public class PriceClusterResistanceIndicator extends AbstractPriceClusterIndicator {

    @SuppressWarnings("unused")
    private final Num bandwidth;

    /**
     * 构造方法使用 {@link ClosePriceIndicator}，无限历史记录且零容忍。
     *
     * @param series 支持 K 线序列
     * @since 0.22.3
     */
    public PriceClusterResistanceIndicator(BarSeries series) {
        this(new ClosePriceIndicator(series), new VolumeIndicator(series, 1), 0, series.numFactory().zero(),
                series.numFactory().zero());
    }

    /**
     * 使用 {@link ClosePriceIndicator} 以及提供的参数。
     *
     * @param series        支持 K 线序列
     * @param lookbackCount 需要评估的 K 线数量（对于整个历史记录，该数值为非正数）
     * @param tolerance     桶成员资格的绝对容忍度
     * @since 0.22.3
     */
    public PriceClusterResistanceIndicator(BarSeries series, int lookbackCount, Num tolerance) {
        this(new ClosePriceIndicator(series), new VolumeIndicator(series, 1), lookbackCount, tolerance, tolerance);
    }

    /**
     * Constructor 使用自定义价格指标，历史记录无限，且具有零容忍特性。
     *
     * @param priceIndicator 要聚类的价格指标
     * @since 0.22.3
     */
    public PriceClusterResistanceIndicator(Indicator<Num> priceIndicator) {
        this(priceIndicator, defaultVolumeIndicator(priceIndicator), 0, zeroTolerance(priceIndicator),
                zeroTolerance(priceIndicator));
    }

    /**
     * 构造方法。
     *
     * @param priceIndicator 要聚类的价格指标
     * @param lookbackCount  需要评估的 K 线数量（对于整个历史记录，该数值为非正数）
     * @param tolerance      桶成员资格的绝对容忍度
     * @since 0.22.3
     */
    public PriceClusterResistanceIndicator(Indicator<Num> priceIndicator, int lookbackCount, Num tolerance) {
        this(priceIndicator, defaultVolumeIndicator(priceIndicator), lookbackCount, tolerance, tolerance);
    }

    /**
     * 构造方法使用自定义权重指标。
     *
     * @param priceIndicator  要聚类的价格指标
     * @param weightIndicator 提供聚类权重的权重指标
     * @param lookbackCount   需要评估的 K 线数量（对于整个历史记录，该数值为非正数）
     * @param tolerance       桶成员资格的绝对容忍度
     * @since 0.22.3
     */
    public PriceClusterResistanceIndicator(Indicator<Num> priceIndicator, Indicator<Num> weightIndicator,
            int lookbackCount, Num tolerance) {
        super(priceIndicator, weightIndicator, lookbackCount, tolerance);
        this.bandwidth = null;
    }

    /**
     * Constructor 使用自定义的价格和成交量指标，以及独立的 KDE 带宽。
     *
     * @param priceIndicator  要聚类的价格指标
     * @param volumeIndicator 提供权重的成交量指标。
     * @param lookbackCount   需要评估的 K 线数量（对于整个历史记录，该数值为非正数）
     * @param tolerance       桶成员资格的绝对容忍度
     * @param bandwidth       传递给成交量剖面 KDE 的带宽
     * @since 0.22.3
     */
    public PriceClusterResistanceIndicator(Indicator<Num> priceIndicator, Indicator<Num> volumeIndicator,
            int lookbackCount, Num tolerance, Num bandwidth) {
        super(priceIndicator, new VolumeProfileKDEIndicator(priceIndicator, volumeIndicator, lookbackCount, bandwidth),
                volumeIndicator, lookbackCount, tolerance);
        this.bandwidth = bandwidth;
    }

    /**
     * 构建默认的成交量指标。
     */
    private static VolumeIndicator defaultVolumeIndicator(Indicator<Num> priceIndicator) {
        return new VolumeIndicator(requireSeries(priceIndicator), 1);
    }

    /**
     * 验证并返回序列。
     */
    private static BarSeries requireSeries(Indicator<Num> indicator) {
        return Objects.requireNonNull(indicator.getBarSeries(), "indicator must reference a bar series");
    }

    /**
     * 实施零容忍政策
     */
    private static Num zeroTolerance(Indicator<Num> indicator) {
        return requireSeries(indicator).numFactory().zero();
    }

    /**
     * 实现者更倾向于在平局时选择较低的价格。
     */
    @Override
    protected boolean preferLowerPriceOnTie() {
        return false;
    }

    /**
     * 返回在数值变得可靠之前所需的不稳定 K 线的数量。
     */
    @Override
    public int getCountOfUnstableBars() {
        return super.getCountOfUnstableBars();
    }
}
