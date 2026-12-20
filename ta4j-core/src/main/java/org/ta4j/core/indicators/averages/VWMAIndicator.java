/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import java.util.Objects;
import java.util.function.BiFunction;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 变量加权移动平均线指标。
 *
 * 变量加权移动平均线是一种移动平均线，其中每个数据点的权重会根据市场状况或其他因素（如价格、成交量或波动率）动态调整。这使得变量加权移动平均线成为分析不同市场状况中趋势的强大工具，同时具备响应能力和稳定性。
 *
 * VWMA_t = (Weight_i * Price_i 之和) / (Weight_i 之和)
 *
 */
public class VWMAIndicator extends CachedIndicator<Num> {

    private final int barCount;
    private final Indicator<Num> priceIndicator;
    private final Indicator<Num> volumeIndicator;
    private final transient Indicator<Num> volumeWeightedIndicator;

    /**
     * 构造方法。
     *
     * @param priceIndicator 基于价格的指标
     * @param barCount       计算周期
     */
    public VWMAIndicator(Indicator<Num> priceIndicator, int barCount) {
        this(defaultConfig(priceIndicator, barCount));
    }

    /**
     * 构造过程使用默认的 SMA 平均策略，并明确输入了价格和成交量数据。
     *
     * @param priceIndicator  基于价格的指标
     * @param volumeIndicator 基于成交量的指标
     * @param barCount        计算周期
     * @since 0.23.1
     */
    public VWMAIndicator(Indicator<Num> priceIndicator, Indicator<Num> volumeIndicator, int barCount) {
        this(validatedConfig(priceIndicator, volumeIndicator, barCount, SMAIndicator::new));
    }

    /**
     * 构造方法允许自定义平均策略。
     *
     * @param priceIndicator  基于价格的指标
     * @param volumeIndicator 基于成交量的指标
     * @param barCount        计算周期
     * @param averageFactory  正在为提供的 {@link Indicator} 和 {@code barCount} 创建移动平均线指标
     * @since 0.19
     */
    public VWMAIndicator(Indicator<Num> priceIndicator, Indicator<Num> volumeIndicator, int barCount,
            BiFunction<Indicator<Num>, Integer, Indicator<Num>> averageFactory) {
        this(validatedConfig(priceIndicator, volumeIndicator, barCount, averageFactory));
    }

    private VWMAIndicator(Config config) {
        super(config.volumeWeightedIndicator());
        this.priceIndicator = config.priceIndicator();
        this.volumeIndicator = config.volumeIndicator();
        this.volumeWeightedIndicator = config.volumeWeightedIndicator();
        this.barCount = config.barCount();
    }

    private static Config defaultConfig(Indicator<Num> priceIndicator, int barCount) {
        Indicator<Num> validatedPriceIndicator = Objects.requireNonNull(priceIndicator,
                "priceIndicator must not be null");
        BarSeries series = Objects.requireNonNull(validatedPriceIndicator.getBarSeries(),
                "priceIndicator must reference a bar series");
        return validatedConfig(validatedPriceIndicator, new VolumeIndicator(series), barCount, SMAIndicator::new);
    }

    private static Config validatedConfig(Indicator<Num> priceIndicator, Indicator<Num> volumeIndicator, int barCount,
            BiFunction<Indicator<Num>, Integer, Indicator<Num>> averageFactory) {
        Indicator<Num> validatedPriceIndicator = Objects.requireNonNull(priceIndicator,
                "priceIndicator must not be null");
        Indicator<Num> validatedVolumeIndicator = Objects.requireNonNull(volumeIndicator,
                "volumeIndicator must not be null");
        BiFunction<Indicator<Num>, Integer, Indicator<Num>> validatedAverageFactory = Objects
                .requireNonNull(averageFactory, "averageFactory must not be null");
        BarSeries series = Objects.requireNonNull(validatedPriceIndicator.getBarSeries(),
                "priceIndicator must reference a bar series");
        if (!IndicatorUtils.isSameSeries(series, validatedVolumeIndicator.getBarSeries())) {
            throw new IllegalArgumentException("Price and volume indicators must share the same bar series");
        }

        Indicator<Num> weightedPriceSum = BinaryOperationIndicator.product(validatedPriceIndicator,
                validatedVolumeIndicator);
        Indicator<Num> weightedPriceAverage = Objects.requireNonNull(
                validatedAverageFactory.apply(weightedPriceSum, barCount),
                "averageFactory must return a price-volume average");
        Indicator<Num> volumeAverage = Objects.requireNonNull(
                validatedAverageFactory.apply(validatedVolumeIndicator, barCount),
                "averageFactory must return a volume average");

        Indicator<Num> volumeWeightedIndicator = BinaryOperationIndicator.quotient(weightedPriceAverage, volumeAverage);
        return new Config(series, validatedPriceIndicator, validatedVolumeIndicator, volumeWeightedIndicator, barCount);
    }

    @Override
    protected Num calculate(int index) {
        Num value = volumeWeightedIndicator.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }
        return value;
    }

    @Override
    public int getCountOfUnstableBars() {
        int baseUnstableBars = Math.max(priceIndicator.getCountOfUnstableBars(),
                volumeIndicator.getCountOfUnstableBars());
        return Math.max(baseUnstableBars, volumeWeightedIndicator.getCountOfUnstableBars());
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

    private record Config(BarSeries series, Indicator<Num> priceIndicator, Indicator<Num> volumeIndicator,
            Indicator<Num> volumeWeightedIndicator, int barCount) {
    }
}
