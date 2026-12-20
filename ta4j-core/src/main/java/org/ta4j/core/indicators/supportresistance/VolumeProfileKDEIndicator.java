/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.supportresistance;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 使用核密度估计（KDE）计算一根 K 线序列的平滑价格-成交量曲线。
 *
 * <p>
 * 该指标会评估当前 K 线价格下的 KDE
 * 值，以揭示该水平附近的流动性。如需详细分析，用户可以查询任意价格下的密度，或请求回溯窗口内最流动的报价。详见<a href=
 * "https://www.investopedia.com/terms/v/volume-profile.asp">Investopedia：
 * Volume Profile</a>，用于概述交易概念。
 *
 * @since 0.22.3
 */
public class VolumeProfileKDEIndicator extends CachedIndicator<Num> {

    private static final String PI = "3.1415926535897932384626433832795028841971";

    private final Indicator<Num> priceIndicator;
    private final Indicator<Num> volumeIndicator;
    private final int lookbackLength;
    private final Num bandwidth;
    private transient Num gaussianBandwidth;
    private transient Num gaussianCoefficient;
    private transient Num gaussianNegativeHalf;

    /**
     * Constructor 使用 {@link ClosePriceIndicator}、{@link VolumeIndicator} 以及
     * {@code barCount = 1}，具有无限的历史记录能力和由容忍度推导出的带宽。
     *
     * @param series    支持 K 线序列
     * @param bandwidth 核带宽（非负）
     * @since 0.22.3
     */
    public VolumeProfileKDEIndicator(BarSeries series, Num bandwidth) {
        this(validatedSeriesConfig(series, bandwidth));
    }

    /**
     * 构造方法使用自定义的价格和成交量指标。
     *
     * @param priceIndicator  用于 KDE 的价格样本。
     * @param volumeIndicator 与每个价格相关的成交量权重。
     * @param lookbackLength  需要考虑的 K 线数量（对于整个历史数据来说，这一数值不为正值）
     * @param bandwidth       内核带宽（非负）
     * @since 0.22.3
     */
    public VolumeProfileKDEIndicator(Indicator<Num> priceIndicator, Indicator<Num> volumeIndicator, int lookbackLength,
            Num bandwidth) {
        this(validatedConfig(priceIndicator, volumeIndicator, lookbackLength, bandwidth));
    }

    private VolumeProfileKDEIndicator(Config config) {
        super(config.priceIndicator());
        this.priceIndicator = config.priceIndicator();
        this.volumeIndicator = config.volumeIndicator();
        this.lookbackLength = config.lookbackLength();
        this.bandwidth = config.bandwidth();
        this.gaussianBandwidth = NaN;
        this.gaussianCoefficient = NaN;
        this.gaussianNegativeHalf = NaN;
        ensureGaussianConstants();
    }

    private static Config validatedConfig(Indicator<Num> priceIndicator, Indicator<Num> volumeIndicator,
            int lookbackLength, Num bandwidth) {
        Indicator<Num> validatedPriceIndicator = Objects.requireNonNull(priceIndicator,
                "priceIndicator must not be null");
        Indicator<Num> validatedVolumeIndicator = Objects.requireNonNull(volumeIndicator,
                "volumeIndicator must not be null");
        BarSeries series = Objects.requireNonNull(validatedPriceIndicator.getBarSeries(),
                "priceIndicator must reference a bar series");
        if (!Objects.equals(validatedVolumeIndicator.getBarSeries(), series)) {
            throw new IllegalArgumentException("volumeIndicator must share the same bar series as priceIndicator");
        }
        Num validatedBandwidth = Objects.requireNonNull(bandwidth, "bandwidth must not be null");
        if (!Num.isFinite(validatedBandwidth) || validatedBandwidth.isLessThan(series.numFactory().zero())) {
            throw new IllegalArgumentException("bandwidth must be greater than or equal to zero");
        }
        return new Config(validatedPriceIndicator, validatedVolumeIndicator, lookbackLength, validatedBandwidth);
    }

    private static Config validatedSeriesConfig(BarSeries series, Num bandwidth) {
        BarSeries validatedSeries = Objects.requireNonNull(series, "series must not be null");
        return validatedConfig(new ClosePriceIndicator(validatedSeries), new VolumeIndicator(validatedSeries, 1), 0,
                bandwidth);
    }

    /**
     * 在请求的索引处计算指标值。
     */
    @Override
    protected Num calculate(int index) {
        if (index < getBarSeries().getBeginIndex() + getCountOfUnstableBars()) {
            return NaN;
        }
        Num price = priceIndicator.getValue(index);
        if (!Num.isFinite(price)) {
            return NaN;
        }
        List<Sample> samples = collectSamples(index);
        if (samples.isEmpty()) {
            return NaN;
        }
        return evaluateDensity(samples, price);
    }

    /**
     * 返回在给定价格下计算的 KDE 密度。
     *
     * @param index K 线索引
     * @param price 需要评估的价格
     * @return 当估计密度 {@code NaN} 不可用时
     * @since 0.22.3
     */
    public Num getDensityAtPrice(int index, Num price) {
        if (index < getBarSeries().getBeginIndex() + getCountOfUnstableBars()) {
            return NaN;
        }
        if (!Num.isFinite(price)) {
            return NaN;
        }
        List<Sample> samples = collectSamples(index);
        if (samples.isEmpty()) {
            return NaN;
        }
        return evaluateDensity(samples, price);
    }

    /**
     * 返回回溯窗口中估计流动性最高的价格级别。
     *
     * <p>
     * 投资者更倾向于选择较低的价格，因为交易者通常会在高成交量节点的最低点进行锚定，以此来确定潜在的支撑区域。
     *
     * @param index K 线索引
     * @return 在没有样本可用时的模式价格或 {@code NaN}
     * @since 0.22.3
     */
    public Num getModePrice(int index) {
        if (index < getBarSeries().getBeginIndex() + getCountOfUnstableBars()) {
            return NaN;
        }
        List<Sample> samples = collectSamples(index);
        if (samples.isEmpty()) {
            return NaN;
        }
        Num bestPrice = null;
        Num bestDensity = null;
        for (Sample sample : samples) {
            Num density = evaluateDensity(samples, sample.price);
            if (bestDensity == null || density.isGreaterThan(bestDensity)) {
                bestDensity = density;
                bestPrice = sample.price;
            } else if (density.isEqual(bestDensity) && bestPrice != null && sample.price.isLessThan(bestPrice)) {
                bestPrice = sample.price;
            }
        }
        return bestPrice == null ? NaN : bestPrice;
    }

    /**
     * 实现收集样本。
     */
    private List<Sample> collectSamples(int index) {
        BarSeries series = getBarSeries();
        if (series == null || index < series.getBeginIndex()) {
            return List.of();
        }
        int startIndex = computeStartIndex(index, series);
        List<Sample> samples = new ArrayList<>();
        for (int i = startIndex; i <= index; i++) {
            Num price = priceIndicator.getValue(i);
            Num volume = volumeIndicator.getValue(i);
            if (!Num.isFinite(price) || !Num.isFinite(volume)) {
                continue;
            }
            Num weight = volume.abs();
            if (weight.isZero()) {
                continue;
            }
            samples.add(new Sample(price, weight));
        }
        return samples;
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
                volumeIndicator.getCountOfUnstableBars());
        return componentUnstableBars + Math.max(0, lookbackLength - 1);
    }

    /**
     * 计算起始索引
     */
    private int computeStartIndex(int index, BarSeries series) {
        if (lookbackLength <= 0) {
            return series.getBeginIndex();
        }
        int desiredStart = index - lookbackLength + 1;
        return Math.max(series.getBeginIndex(), desiredStart);
    }

    /**
     * 实施密度评估。
     */
    private Num evaluateDensity(List<Sample> samples, Num price) {
        NumFactory factory = getBarSeries().numFactory();
        if (usesGaussianKernel()) {
            ensureGaussianConstants();
            Num density = factory.zero();
            for (Sample sample : samples) {
                Num diff = price.minus(sample.price);
                Num exponent = diff.dividedBy(gaussianBandwidth).pow(2).multipliedBy(gaussianNegativeHalf);
                Num kernel = gaussianCoefficient.multipliedBy(exponent.exp());
                density = density.plus(sample.weight.multipliedBy(kernel));
            }
            return density;
        }
        Num density = factory.zero();
        for (Sample sample : samples) {
            if (price.minus(sample.price).isZero()) {
                density = density.plus(sample.weight);
            }
        }
        return density;
    }

    private static final class Sample {
        private final Num price;
        private final Num weight;

        /**
         * 实现示例。
         */
        private Sample(Num price, Num weight) {
            this.price = price;
            this.weight = weight;
        }
    }

    /**
     * 采用高斯核函数。
     */
    private boolean usesGaussianKernel() {
        return !bandwidth.isZero();
    }

    /**
     * 确保高斯常数不变。
     */
    private void ensureGaussianConstants() {
        if (!usesGaussianKernel()) {
            return;
        }
        if (Num.isFinite(gaussianBandwidth) && Num.isFinite(gaussianCoefficient)
                && Num.isFinite(gaussianNegativeHalf)) {
            return;
        }
        NumFactory factory = getBarSeries().numFactory();
        Num twoPi = factory.two().multipliedBy(factory.numOf(PI));
        gaussianBandwidth = bandwidth;
        gaussianCoefficient = factory.one().dividedBy(gaussianBandwidth.multipliedBy(twoPi.sqrt()));
        gaussianNegativeHalf = factory.numOf("-0.5");
    }

    private record Config(Indicator<Num> priceIndicator, Indicator<Num> volumeIndicator, int lookbackLength,
            Num bandwidth) {
    }
}
