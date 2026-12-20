/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.volume;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.num.Num;

/**
 * 克林格成交量振荡器（KVO）。
 *
 * <p>
 * 此实现遵循常用的克林格公式：
 *
 * <pre>
 * trend(i) = sign((high(i) + low(i) + close(i)) - (high(i-1) + low(i-1) + close(i-1)))
 * dm(i)    = high(i) - low(i)
 * cm(i)    = cm(i-1) + dm(i),               if trend(i) == trend(i-1)
 *            dm(i-1) + dm(i),               otherwise
 * vf(i)    = volume(i) * trend(i) * |2 * ((dm(i) / cm(i)) - 1)| * 100
 * KVO(i)   = EMA(vf, shortPeriod) - EMA(vf, longPeriod)
 * </pre>
 *
 * <p>
 * 在每次追加后阅读时，完整的趋势、累积测量值和 EMA 链在有限序列头部持续上升。至少有两根 K 线必须保持可用，以处理当前和之前的价格/测量输入；
 * 即使在公开预热期间，链条也保持初始化状态。因此，之前计算出的保留值仍然具有完整的历史记录。一个新的实例或缺口，如果失去了其前一个实例，则将从保留的历史记录开始，并相对于该新实例完成预热过程。在修剪后重新锚定的自定义输入指标会重置相关链条及其预热过程。
 *
 * @see <a href=
 *      "https://www.tradingview.com/support/solutions/43000589157-klinger-oscillator/">TradingView:
 *      克林格振荡器</a>
 * @see <a href=
 *      "https://www.fmlabs.com/reference/default.htm?url=KlingerOscillator.htm">FMLabs:
 *      克林格振荡器</a>
 * @since 0.22.4
 */
public class KlingerVolumeOscillatorIndicator extends CachedIndicator<Num> {

    /** 默认短期 EMA 周期 */
    public static final int DEFAULT_SHORT_PERIOD = 34;

    /** 默认的长期 EMA 周期。 */
    public static final int DEFAULT_LONG_PERIOD = 55;

    /** 克林格成交量公式中使用的默认比例乘数。 */
    public static final int DEFAULT_SCALE_MULTIPLIER = 100;

    private final int shortPeriod;
    private final int longPeriod;
    private final Num scaleMultiplier;

    @SuppressWarnings("unused")
    private final Indicator<Num> highPriceIndicator;

    @SuppressWarnings("unused")
    private final Indicator<Num> lowPriceIndicator;

    @SuppressWarnings("unused")
    private final Indicator<Num> closePriceIndicator;

    @SuppressWarnings("unused")
    private final Indicator<Num> volumeIndicator;

    private final transient DailyMeasurementIndicator dailyMeasurementIndicator;
    private final transient TrendDirectionIndicator trendDirectionIndicator;
    private final transient CumulativeMeasurementIndicator cumulativeMeasurementIndicator;
    private final transient VolumeForceIndicator volumeForceIndicator;
    private final transient EMAIndicator shortEmaIndicator;
    private final transient EMAIndicator longEmaIndicator;
    private final transient ChainStartIndicator chainStartIndicator;

    /**
     * 使用规范周期进行构造方法（34, 55）。
     *
     * @param series K 线序列
     * @since 0.22.4
     */
    public KlingerVolumeOscillatorIndicator(final BarSeries series) {
        this(validatedConfig(series, DEFAULT_SHORT_PERIOD, DEFAULT_LONG_PERIOD, DEFAULT_SCALE_MULTIPLIER));
    }

    /**
     * 构造方法。
     *
     * @param series      K 线序列
     * @param shortPeriod 短 EMA 周期（必须大于 0）
     * @param longPeriod  长期 EMA 周期（必须大于 shortPeriod）。
     * @since 0.22.4
     */
    public KlingerVolumeOscillatorIndicator(final BarSeries series, final int shortPeriod, final int longPeriod) {
        this(validatedConfig(series, shortPeriod, longPeriod, DEFAULT_SCALE_MULTIPLIER));
    }

    /**
     * 使用规范周期（34, 55）并采用自定义比例乘数。
     *
     * @param series          K 线序列
     * @param scaleMultiplier 在成交量-力量项中使用的比例乘数（必须是有限的且大于 0）
     * @since 0.22.4
     */
    public KlingerVolumeOscillatorIndicator(final BarSeries series, final Number scaleMultiplier) {
        this(validatedConfig(series, DEFAULT_SHORT_PERIOD, DEFAULT_LONG_PERIOD, scaleMultiplier));
    }

    /**
     * 构造方法。
     *
     * @param series          K 线序列
     * @param shortPeriod     短 EMA 周期（必须大于 0）
     * @param longPeriod      长期 EMA 周期（必须大于 shortPeriod）。
     * @param scaleMultiplier 在成交量-力量项中使用的比例乘数（必须是有限的且大于 0）
     * @since 0.22.4
     */
    public KlingerVolumeOscillatorIndicator(final BarSeries series, final int shortPeriod, final int longPeriod,
            final Number scaleMultiplier) {
        this(validatedConfig(series, shortPeriod, longPeriod, scaleMultiplier));
    }

    /**
     * 使用规范周期进行构造方法（34, 55）。
     *
     * @param highPriceIndicator  高价指标
     * @param lowPriceIndicator   低价格指标
     * @param closePriceIndicator 关闭价格指标
     * @param volumeIndicator     成交量指标
     * @since 0.22.4
     */
    public KlingerVolumeOscillatorIndicator(final Indicator<Num> highPriceIndicator,
            final Indicator<Num> lowPriceIndicator, final Indicator<Num> closePriceIndicator,
            final Indicator<Num> volumeIndicator) {
        this(validatedConfig(highPriceIndicator, lowPriceIndicator, closePriceIndicator, volumeIndicator,
                DEFAULT_SHORT_PERIOD, DEFAULT_LONG_PERIOD, DEFAULT_SCALE_MULTIPLIER));
    }

    /**
     * 构造方法。
     *
     * @param highPriceIndicator  高价指标
     * @param lowPriceIndicator   低价格指标
     * @param closePriceIndicator 关闭价格指标
     * @param volumeIndicator     成交量指标
     * @param shortPeriod         短 EMA 周期（必须大于 0）
     * @param longPeriod          长期 EMA 周期（必须大于 shortPeriod）。
     * @since 0.22.4
     */
    public KlingerVolumeOscillatorIndicator(final Indicator<Num> highPriceIndicator,
            final Indicator<Num> lowPriceIndicator, final Indicator<Num> closePriceIndicator,
            final Indicator<Num> volumeIndicator, final int shortPeriod, final int longPeriod) {
        this(validatedConfig(highPriceIndicator, lowPriceIndicator, closePriceIndicator, volumeIndicator, shortPeriod,
                longPeriod, DEFAULT_SCALE_MULTIPLIER));
    }

    /**
     * 构造方法。
     *
     * @param highPriceIndicator  高价指标
     * @param lowPriceIndicator   低价格指标
     * @param closePriceIndicator 关闭价格指标
     * @param volumeIndicator     成交量指标
     * @param shortPeriod         短 EMA 周期（必须大于 0）
     * @param longPeriod          长期 EMA 周期（必须大于 shortPeriod）。
     * @param scaleMultiplier     在成交量-力量项中使用的比例乘数（必须是有限的且大于 0）
     * @since 0.22.4
     */
    public KlingerVolumeOscillatorIndicator(final Indicator<Num> highPriceIndicator,
            final Indicator<Num> lowPriceIndicator, final Indicator<Num> closePriceIndicator,
            final Indicator<Num> volumeIndicator, final int shortPeriod, final int longPeriod,
            final Number scaleMultiplier) {
        this(validatedConfig(highPriceIndicator, lowPriceIndicator, closePriceIndicator, volumeIndicator, shortPeriod,
                longPeriod, scaleMultiplier));
    }

    private KlingerVolumeOscillatorIndicator(Config config) {
        super(config.shortEmaIndicator(), config.longEmaIndicator());
        this.shortPeriod = config.shortPeriod();
        this.longPeriod = config.longPeriod();
        this.scaleMultiplier = config.scaleMultiplier();
        this.highPriceIndicator = config.highPriceIndicator();
        this.lowPriceIndicator = config.lowPriceIndicator();
        this.closePriceIndicator = config.closePriceIndicator();
        this.volumeIndicator = config.volumeIndicator();
        this.dailyMeasurementIndicator = config.dailyMeasurementIndicator();
        this.trendDirectionIndicator = config.trendDirectionIndicator();
        this.cumulativeMeasurementIndicator = config.cumulativeMeasurementIndicator();
        this.volumeForceIndicator = config.volumeForceIndicator();
        this.shortEmaIndicator = config.shortEmaIndicator();
        this.longEmaIndicator = config.longEmaIndicator();
        this.chainStartIndicator = new ChainStartIndicator(shortEmaIndicator, longEmaIndicator);
    }

    private static Config validatedConfig(final BarSeries series, final int shortPeriod, final int longPeriod,
            final Number scaleMultiplier) {
        return validatedConfig(new HighPriceIndicator(series), new LowPriceIndicator(series),
                new ClosePriceIndicator(series), new VolumeIndicator(series), shortPeriod, longPeriod, scaleMultiplier);
    }

    private static Config validatedConfig(final Indicator<Num> highPriceIndicator,
            final Indicator<Num> lowPriceIndicator, final Indicator<Num> closePriceIndicator,
            final Indicator<Num> volumeIndicator, final int shortPeriod, final int longPeriod,
            final Number scaleMultiplier) {
        BarSeries series = IndicatorUtils.requireSameSeries(highPriceIndicator, lowPriceIndicator, closePriceIndicator,
                volumeIndicator);

        validatePeriods(shortPeriod, longPeriod);
        Number validatedScaleMultiplier = validateScaleMultiplier(scaleMultiplier);
        Num resolvedScaleMultiplier = series.numFactory().numOf(validatedScaleMultiplier);
        DailyMeasurementIndicator dailyMeasurementIndicator = new DailyMeasurementIndicator(highPriceIndicator,
                lowPriceIndicator);
        TrendDirectionIndicator trendDirectionIndicator = new TrendDirectionIndicator(highPriceIndicator,
                lowPriceIndicator, closePriceIndicator);
        CumulativeMeasurementIndicator cumulativeMeasurementIndicator = new CumulativeMeasurementIndicator(
                dailyMeasurementIndicator, trendDirectionIndicator);
        VolumeForceIndicator volumeForceIndicator = new VolumeForceIndicator(volumeIndicator, dailyMeasurementIndicator,
                trendDirectionIndicator, cumulativeMeasurementIndicator, resolvedScaleMultiplier);

        EMAIndicator shortEmaIndicator = new EMAIndicator(volumeForceIndicator, shortPeriod);
        EMAIndicator longEmaIndicator = new EMAIndicator(volumeForceIndicator, longPeriod);
        return new Config(series, highPriceIndicator, lowPriceIndicator, closePriceIndicator, volumeIndicator,
                shortPeriod, longPeriod, resolvedScaleMultiplier, dailyMeasurementIndicator, trendDirectionIndicator,
                cumulativeMeasurementIndicator, volumeForceIndicator, shortEmaIndicator, longEmaIndicator);
    }

    @Override
    protected Num calculate(final int index) {
        while (true) {
            int beginIndex = getBarSeries().getBeginIndex();
            if (beginIndex < 0) {
                return NaN;
            }
            if (index < beginIndex) {
                return getValue(beginIndex);
            }

            // 在振荡器和 EMC 的公共预热期间，包括在短窗口时间内，必须消耗完每个输入。
            volumeForceIndicator.getValue(index);
            Num shortValue = shortEmaIndicator.getValue(index);
            Num longValue = longEmaIndicator.getValue(index);
            int chainStartIndex = chainStartIndicator.getValue(index);
            if (getBarSeries().getBeginIndex() != beginIndex) {
                continue;
            }
            if (index < (long) chainStartIndex + getCountOfUnstableBars() || isInvalid(shortValue)
                    || isInvalid(longValue)) {
                return NaN;
            }
            return shortValue.minus(longValue);
        }
    }

    /**
     * 保留从持续趋势和 EMA 链中得出的振荡器值。
     *
     * @return {@code true}
     * @since 0.27.1
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    /**
     * 返回当前链条的起始点之后不稳定的 K 线数量。
     *
     * @return 不稳定期的 K 线数量
     */
    @Override
    public int getCountOfUnstableBars() {
        final int emaUnstableBars = Math.max(shortEmaIndicator.getCountOfUnstableBars(),
                longEmaIndicator.getCountOfUnstableBars());
        return volumeForceIndicator.getCountOfUnstableBars() + emaUnstableBars;
    }

    /**
     * 返回包含已配置 EMA 周期在内的指标标签。
     *
     * @return 字符串表示
     */
    @Override
    public String toString() {
        return getClass().getSimpleName() + " shortPeriod: " + shortPeriod + " longPeriod: " + longPeriod
                + " scaleMultiplier: " + scaleMultiplier;
    }

    private static void validatePeriods(final int shortPeriod, final int longPeriod) {
        if (shortPeriod <= 0) {
            throw new IllegalArgumentException("Klinger shortPeriod must be greater than 0");
        }
        if (longPeriod <= shortPeriod) {
            throw new IllegalArgumentException("Klinger longPeriod must be greater than shortPeriod");
        }
    }

    private static Number validateScaleMultiplier(final Number scaleMultiplier) {
        if (scaleMultiplier == null) {
            throw new IllegalArgumentException("Klinger scaleMultiplier must be finite and greater than 0");
        }
        final Number validatedScaleMultiplier = scaleMultiplier;
        final double scaleMultiplierValue = validatedScaleMultiplier.doubleValue();
        if (!Double.isFinite(scaleMultiplierValue) || scaleMultiplierValue <= 0) {
            throw new IllegalArgumentException("Klinger scaleMultiplier must be finite and greater than 0");
        }
        return validatedScaleMultiplier;
    }

    private static boolean isInvalid(final Num value) {
        return Num.isNaNOrNull(value);
    }

    private record Config(BarSeries series, Indicator<Num> highPriceIndicator, Indicator<Num> lowPriceIndicator,
            Indicator<Num> closePriceIndicator, Indicator<Num> volumeIndicator, int shortPeriod, int longPeriod,
            Num scaleMultiplier, DailyMeasurementIndicator dailyMeasurementIndicator,
            TrendDirectionIndicator trendDirectionIndicator,
            CumulativeMeasurementIndicator cumulativeMeasurementIndicator, VolumeForceIndicator volumeForceIndicator,
            EMAIndicator shortEmaIndicator, EMAIndicator longEmaIndicator) {
    }

    /**
     * 将保留链的起点与其 EMA 的缓存生命周期保持一致，而不会使任何平滑组件中的可变预热状态暴露出来。
     */
    private static final class ChainStartIndicator extends RecursiveCachedIndicator<Integer> {

        private ChainStartIndicator(Indicator<Num> shortEma, Indicator<Num> longEma) {
            super(shortEma, longEma);
        }

        @Override
        protected Integer calculate(int index) {
            while (true) {
                int beginIndex = getBarSeries().getBeginIndex();
                Integer start = index <= beginIndex ? Integer.valueOf(beginIndex) : getValue(index - 1);
                if (getBarSeries().getBeginIndex() == beginIndex) {
                    return start;
                }
            }
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    private static final class CumulativeMeasurementIndicator extends RecursiveCachedIndicator<Num> {

        private final Indicator<Num> measurementIndicator;
        private final Indicator<Num> trendIndicator;
        private final int unstableBars;

        private CumulativeMeasurementIndicator(final Indicator<Num> measurementIndicator,
                final Indicator<Num> trendIndicator) {
            super(measurementIndicator, trendIndicator);
            this.measurementIndicator = measurementIndicator;
            this.trendIndicator = trendIndicator;
            this.unstableBars = Math.max(measurementIndicator.getCountOfUnstableBars(),
                    trendIndicator.getCountOfUnstableBars());
        }

        @Override
        protected Num calculate(final int index) {
            while (true) {
                int beginIndex = getBarSeries().getBeginIndex();
                if (beginIndex < 0) {
                    return NaN;
                }
                if (index < beginIndex) {
                    return getValue(beginIndex);
                }

                Num measurement = measurementIndicator.getValue(index);
                Num value;
                if (isInvalid(measurement)) {
                    value = NaN;
                } else if (index == beginIndex) {
                    value = measurement;
                } else {
                    Num previousMeasurement = measurementIndicator.getValue(index - 1);
                    Num trend = trendIndicator.getValue(index);
                    Num previousTrend = trendIndicator.getValue(index - 1);
                    if (isInvalid(previousMeasurement) || isInvalid(trend) || isInvalid(previousTrend)) {
                        value = NaN;
                    } else if (trend.equals(previousTrend)) {
                        Num previousCumulative = getValue(index - 1);
                        value = isInvalid(previousCumulative) ? NaN : previousCumulative.plus(measurement);
                    } else {
                        value = previousMeasurement.plus(measurement);
                    }
                }
                if (getBarSeries().getBeginIndex() == beginIndex) {
                    return value;
                }
            }
        }

        @Override
        public int getCountOfUnstableBars() {
            return unstableBars;
        }

    }

    private static final class VolumeForceIndicator extends CachedIndicator<Num> {

        private final Indicator<Num> volumeIndicator;
        private final Indicator<Num> measurementIndicator;
        private final Indicator<Num> trendIndicator;
        private final Indicator<Num> cumulativeMeasurementIndicator;
        private final Num scaleMultiplier;
        private final Num one;
        private final Num two;
        private final int unstableBars;

        private VolumeForceIndicator(final Indicator<Num> volumeIndicator, final Indicator<Num> measurementIndicator,
                final Indicator<Num> trendIndicator, final Indicator<Num> cumulativeMeasurementIndicator,
                final Num scaleMultiplier) {
            super(volumeIndicator, measurementIndicator, trendIndicator, cumulativeMeasurementIndicator);

            this.volumeIndicator = volumeIndicator;
            this.measurementIndicator = measurementIndicator;
            this.trendIndicator = trendIndicator;
            this.cumulativeMeasurementIndicator = cumulativeMeasurementIndicator;
            this.scaleMultiplier = scaleMultiplier;

            this.one = getBarSeries().numFactory().one();
            this.two = getBarSeries().numFactory().two();
            this.unstableBars = Math.max(1,
                    Math.max(volumeIndicator.getCountOfUnstableBars(),
                            Math.max(measurementIndicator.getCountOfUnstableBars(),
                                    Math.max(trendIndicator.getCountOfUnstableBars(),
                                            cumulativeMeasurementIndicator.getCountOfUnstableBars()))));
        }

        @Override
        protected Num calculate(final int index) {
            while (true) {
                int beginIndex = getBarSeries().getBeginIndex();
                if (beginIndex < 0) {
                    return NaN;
                }
                if (index < beginIndex) {
                    return getValue(beginIndex);
                }

                Num volume = volumeIndicator.getValue(index);
                Num measurement = measurementIndicator.getValue(index);
                Num trend = trendIndicator.getValue(index);
                Num cumulativeMeasurement = cumulativeMeasurementIndicator.getValue(index);
                Num value = NaN;
                if (index > beginIndex && !isInvalid(volume) && !isInvalid(measurement) && !isInvalid(trend)
                        && !isInvalid(cumulativeMeasurement) && !volume.isZero() && !cumulativeMeasurement.isZero()) {
                    Num magnitude = two.multipliedBy(measurement.dividedBy(cumulativeMeasurement).minus(one)).abs();
                    if (!isInvalid(magnitude)) {
                        value = volume.multipliedBy(trend).multipliedBy(magnitude).multipliedBy(scaleMultiplier);
                    }
                }
                if (getBarSeries().getBeginIndex() == beginIndex) {
                    return value;
                }
            }
        }

        @Override
        protected boolean hasRecursiveDependencies() {
            return true;
        }

        @Override
        public int getCountOfUnstableBars() {
            return unstableBars;
        }

        @Override
        public String toString() {
            return getClass().getSimpleName() + " scaleMultiplier: " + scaleMultiplier;
        }
    }

    private static final class DailyMeasurementIndicator extends CachedIndicator<Num> {
        private final Indicator<Num> highPriceIndicator;

        private final Indicator<Num> lowPriceIndicator;

        private final int unstableBars;

        private DailyMeasurementIndicator(final Indicator<Num> highPriceIndicator,
                final Indicator<Num> lowPriceIndicator) {
            // 两个来源都已注册：如果重新定位低值（例如，随机值），则必须在一系列窗口起点前移后使整个缓存失效，而不仅仅是高值来源的不稳定区域。
            super(highPriceIndicator, lowPriceIndicator);
            this.highPriceIndicator = highPriceIndicator;
            this.lowPriceIndicator = lowPriceIndicator;
            this.unstableBars = Math.max(highPriceIndicator.getCountOfUnstableBars(),
                    lowPriceIndicator.getCountOfUnstableBars());
        }

        @Override
        protected Num calculate(final int index) {
            if (index < getCountOfUnstableBars()) {
                return NaN;
            }

            final Num high = highPriceIndicator.getValue(index);
            final Num low = lowPriceIndicator.getValue(index);
            if (isInvalid(high) || isInvalid(low)) {
                return NaN;
            }
            return high.minus(low);
        }

        @Override
        public int getCountOfUnstableBars() {
            return unstableBars;
        }
    }

    private static final class TrendDirectionIndicator extends RecursiveCachedIndicator<Num> {
        private final Indicator<Num> basisIndicator;

        private final Num one;
        private final Num minusOne;
        private final int unstableBars;

        private TrendDirectionIndicator(final Indicator<Num> highPriceIndicator, final Indicator<Num> lowPriceIndicator,
                final Indicator<Num> closePriceIndicator) {
            this(buildTrendBasis(highPriceIndicator, lowPriceIndicator, closePriceIndicator));
        }

        private TrendDirectionIndicator(final Indicator<Num> basisIndicator) {
            super(basisIndicator);
            this.basisIndicator = basisIndicator;
            this.one = getBarSeries().numFactory().one();
            this.minusOne = getBarSeries().numFactory().minusOne();
            this.unstableBars = basisIndicator.getCountOfUnstableBars() + 1;
        }

        @Override
        protected Num calculate(final int index) {
            while (true) {
                int beginIndex = getBarSeries().getBeginIndex();
                if (beginIndex < 0) {
                    return one;
                }
                if (index < beginIndex) {
                    return getValue(beginIndex);
                }

                Num value = one;
                if (index > beginIndex) {
                    Num currentBasis = basisIndicator.getValue(index);
                    Num previousBasis = basisIndicator.getValue(index - 1);
                    if (isInvalid(currentBasis) || isInvalid(previousBasis)) {
                        value = NaN;
                    } else if (currentBasis.isGreaterThan(previousBasis)) {
                        value = one;
                    } else if (currentBasis.isLessThan(previousBasis)) {
                        value = minusOne;
                    } else {
                        Num previousTrend = getValue(index - 1);
                        value = isInvalid(previousTrend) ? NaN : previousTrend;
                    }
                }
                if (getBarSeries().getBeginIndex() == beginIndex) {
                    return value;
                }
            }
        }

        @Override
        public int getCountOfUnstableBars() {
            return unstableBars;
        }

        private static Indicator<Num> buildTrendBasis(final Indicator<Num> highPriceIndicator,
                final Indicator<Num> lowPriceIndicator, final Indicator<Num> closePriceIndicator) {
            return BinaryOperationIndicator.sum(BinaryOperationIndicator.sum(highPriceIndicator, lowPriceIndicator),
                    closePriceIndicator);
        }

    }

}
