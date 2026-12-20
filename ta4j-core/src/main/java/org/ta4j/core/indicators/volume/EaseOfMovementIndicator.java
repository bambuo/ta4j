/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.volume;

import static org.ta4j.core.num.NaN.NaN;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.helpers.RunningTotalIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.Num;

/**
 * 移动性易感性（EMV）指标
 *
 * <p>
 * 该实现计算了一周期内的 EMV，并用简单的移动平均线对其进行平滑处理：
 *
 * <pre>
 * distanceMoved(i) = ((high(i) + low(i)) / 2) - ((high(i-1) + low(i-1)) / 2)
 * boxRatio(i)      = (volume(i) / volumeDivisor) / (high(i) - low(i))
 * emv1(i)          = distanceMoved(i) / boxRatio(i)
 * EMV(i)           = SMA(emv1, N)
 * </pre>
 *
 * <p>
 * 较高的正值表示向上的移动较为容易，而较低的负值则表示向下的移动较为容易。
 *
 * @see <a href=
 *      "https://chartschool.stockcharts.com/table-of-contents/technical-indicators-and-overlays/technical-indicators/ease-of-movement-emv">StockCharts:
 *      移动性易用性</a>
 * @see <a href=
 *      "https://www.investopedia.com/terms/e/easeofmovement.asp">Investopedia:
 *      移动性易用性</a>
 * @since 0.22.4
 */
public class EaseOfMovementIndicator extends CachedIndicator<Num> {

    /** 默认平滑周期 */
    public static final int DEFAULT_BAR_COUNT = 14;

    /** 常用图表软件使用的默认成交量除数 */
    public static final long DEFAULT_VOLUME_DIVISOR = 100_000_000L;

    private final int barCount;
    private final Num volumeDivisor;

    @SuppressWarnings("unused")
    private final Indicator<Num> highPriceIndicator;

    @SuppressWarnings("unused")
    private final Indicator<Num> lowPriceIndicator;

    @SuppressWarnings("unused")
    private final Indicator<Num> volumeIndicator;

    private final transient RawEaseOfMovementIndicator rawEaseOfMovementIndicator;
    private final transient RunningTotalIndicator total;

    /**
     * 使用规范设置进行构造方法操作（14 期简单移动平均线，成交量除数 100,000,000）。
     *
     * @param series K 线序列
     * @since 0.22.4
     */
    public EaseOfMovementIndicator(final BarSeries series) {
        this(validatedConfig(series, DEFAULT_BAR_COUNT, DEFAULT_VOLUME_DIVISOR));
    }

    /**
     * 构造方法使用默认的成交量除数（100,000,000）。
     *
     * @param series   K 线序列
     * @param barCount 平滑期（必须大于 0）
     * @since 0.22.4
     */
    public EaseOfMovementIndicator(final BarSeries series, final int barCount) {
        this(validatedConfig(series, barCount, DEFAULT_VOLUME_DIVISOR));
    }

    /**
     * 构造方法。
     *
     * @param series        K 线序列
     * @param barCount      平滑期（必须大于 0）
     * @param volumeDivisor 在 box-ratio 项中使用的缩放比例因子（必须是有限的且大于 0）。
     * @since 0.22.4
     */
    public EaseOfMovementIndicator(final BarSeries series, final int barCount, final Number volumeDivisor) {
        this(validatedConfig(series, barCount, volumeDivisor));
    }

    /**
     * 使用规范设置进行构造方法操作（14 期简单移动平均线，成交量除数 100,000,000）。
     *
     * @param highPriceIndicator 高价指标
     * @param lowPriceIndicator  低价格指标
     * @param volumeIndicator    成交量指标
     * @since 0.22.4
     */
    public EaseOfMovementIndicator(final Indicator<Num> highPriceIndicator, final Indicator<Num> lowPriceIndicator,
            final Indicator<Num> volumeIndicator) {
        this(validatedConfig(highPriceIndicator, lowPriceIndicator, volumeIndicator, DEFAULT_BAR_COUNT,
                DEFAULT_VOLUME_DIVISOR));
    }

    /**
     * 构造方法使用默认的成交量除数（100,000,000）。
     *
     * @param highPriceIndicator 高价指标
     * @param lowPriceIndicator  低价格指标
     * @param volumeIndicator    成交量指标
     * @param barCount           平滑期（必须大于 0）
     * @since 0.22.4
     */
    public EaseOfMovementIndicator(final Indicator<Num> highPriceIndicator, final Indicator<Num> lowPriceIndicator,
            final Indicator<Num> volumeIndicator, final int barCount) {
        this(validatedConfig(highPriceIndicator, lowPriceIndicator, volumeIndicator, barCount, DEFAULT_VOLUME_DIVISOR));
    }

    /**
     * 构造方法。
     *
     * @param highPriceIndicator 高价指标
     * @param lowPriceIndicator  低价格指标
     * @param volumeIndicator    成交量指标
     * @param barCount           平滑期（必须大于 0）
     * @param volumeDivisor      在 box-ratio 项中使用的缩放比例因子（必须是有限的且大于 0）。
     * @since 0.22.4
     */
    public EaseOfMovementIndicator(final Indicator<Num> highPriceIndicator, final Indicator<Num> lowPriceIndicator,
            final Indicator<Num> volumeIndicator, final int barCount, final Number volumeDivisor) {
        this(validatedConfig(highPriceIndicator, lowPriceIndicator, volumeIndicator, barCount, volumeDivisor));
    }

    private EaseOfMovementIndicator(Config config) {
        super(config.rawEaseOfMovementIndicator());
        this.barCount = config.barCount();
        this.volumeDivisor = config.volumeDivisor();
        this.highPriceIndicator = config.highPriceIndicator();
        this.lowPriceIndicator = config.lowPriceIndicator();
        this.volumeIndicator = config.volumeIndicator();
        this.rawEaseOfMovementIndicator = config.rawEaseOfMovementIndicator();
        this.total = new RunningTotalIndicator(rawEaseOfMovementIndicator, barCount);
    }

    private static Config validatedConfig(final BarSeries series, final int barCount, final Number volumeDivisor) {
        return validatedConfig(new HighPriceIndicator(series), new LowPriceIndicator(series),
                new VolumeIndicator(series), barCount, volumeDivisor);
    }

    private static Config validatedConfig(final Indicator<Num> highPriceIndicator,
            final Indicator<Num> lowPriceIndicator, final Indicator<Num> volumeIndicator, final int barCount,
            final Number volumeDivisor) {
        BarSeries series = IndicatorUtils.requireSameSeries(highPriceIndicator, lowPriceIndicator, volumeIndicator);
        validateBarCount(barCount);

        Number validatedDivisor = Objects.requireNonNull(volumeDivisor, "volumeDivisor must not be null");
        if (!Double.isFinite(validatedDivisor.doubleValue())) {
            throw new IllegalArgumentException("Ease of Movement volumeDivisor must be finite and greater than 0");
        }
        Num resolvedVolumeDivisor = series.numFactory().numOf(validatedDivisor);
        if (resolvedVolumeDivisor.isLessThanOrEqual(series.numFactory().zero())) {
            throw new IllegalArgumentException("Ease of Movement volumeDivisor must be finite and greater than 0");
        }
        RawEaseOfMovementIndicator rawEaseOfMovementIndicator = new RawEaseOfMovementIndicator(highPriceIndicator,
                lowPriceIndicator, volumeIndicator, resolvedVolumeDivisor);
        return new Config(series, highPriceIndicator, lowPriceIndicator, volumeIndicator, barCount,
                resolvedVolumeDivisor, rawEaseOfMovementIndicator);
    }

    @Override
    protected Num calculate(final int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }

        final int windowStartIndex = index - barCount + 1;
        if (barCount > 1 && windowStartIndex >= getBarSeries().getBeginIndex()
                && (!(getBarSeries().numFactory().zero() instanceof DecimalNum decimal)
                        || decimal.getMathContext().getPrecision() >= 16)) {
            return total.getValue(index).dividedBy(getBarSeries().numFactory().numOf(barCount));
        }
        Num sum = getBarSeries().numFactory().zero();
        for (int i = windowStartIndex; i <= index; i++) {
            final Num rawValue = rawEaseOfMovementIndicator.getValue(i);
            if (isInvalid(rawValue)) {
                return NaN;
            }
            sum = sum.plus(rawValue);
        }

        return sum.dividedBy(getBarSeries().numFactory().numOf(barCount));
    }

    /**
     * 返回平滑 EMV 值的第一个稳定索引。
     *
     * @return 不稳定期的 K 线数量
     */
    @Override
    public int getCountOfUnstableBars() {
        return rawEaseOfMovementIndicator.getCountOfUnstableBars() + barCount - 1;
    }

    /**
     * 返回包含已配置平滑设置指标的标签。
     *
     * @return 字符串表示
     */
    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount + " volumeDivisor: " + volumeDivisor;
    }

    private static void validateBarCount(final int barCount) {
        if (barCount <= 0) {
            throw new IllegalArgumentException("Ease of Movement barCount must be greater than 0");
        }
    }

    private static boolean isInvalid(final Num value) {
        return Num.isNaNOrNull(value);
    }

    private record Config(BarSeries series, Indicator<Num> highPriceIndicator, Indicator<Num> lowPriceIndicator,
            Indicator<Num> volumeIndicator, int barCount, Num volumeDivisor,
            RawEaseOfMovementIndicator rawEaseOfMovementIndicator) {
    }

    private static final class RawEaseOfMovementIndicator extends CachedIndicator<Num> {

        private final Indicator<Num> highPriceIndicator;
        private final Indicator<Num> lowPriceIndicator;
        private final Indicator<Num> volumeIndicator;
        private final Num volumeDivisor;
        private final Num two;
        private final int unstableBars;

        private RawEaseOfMovementIndicator(final Indicator<Num> highPriceIndicator,
                final Indicator<Num> lowPriceIndicator, final Indicator<Num> volumeIndicator, final Num volumeDivisor) {
            super(highPriceIndicator, lowPriceIndicator, volumeIndicator);
            this.highPriceIndicator = highPriceIndicator;
            this.lowPriceIndicator = lowPriceIndicator;
            this.volumeIndicator = volumeIndicator;
            this.volumeDivisor = volumeDivisor;
            this.two = getBarSeries().numFactory().two();
            this.unstableBars = Math.max(
                    Math.max(highPriceIndicator.getCountOfUnstableBars(), lowPriceIndicator.getCountOfUnstableBars()),
                    volumeIndicator.getCountOfUnstableBars()) + 1;
        }

        @Override
        protected Num calculate(final int index) {
            final int beginIndex = getBarSeries().getBeginIndex();
            if (beginIndex < 0 || index <= beginIndex) {
                // 保持种子的确定性，以便窗口平滑处理能够在不受到第一根 K 线数据 NaN 污染的情况下进行预热。
                return getBarSeries().numFactory().zero();
            }

            final Num high = highPriceIndicator.getValue(index);
            final Num low = lowPriceIndicator.getValue(index);
            final Num previousHigh = highPriceIndicator.getValue(index - 1);
            final Num previousLow = lowPriceIndicator.getValue(index - 1);
            final Num volume = volumeIndicator.getValue(index);
            if (isInvalid(high) || isInvalid(low) || isInvalid(previousHigh) || isInvalid(previousLow)
                    || isInvalid(volume)) {
                return NaN;
            }
            if (volume.isZero()) {
                return NaN;
            }

            final Num range = high.minus(low);
            if (isInvalid(range) || range.isZero()) {
                return NaN;
            }

            final Num midpoint = high.plus(low).dividedBy(two);
            final Num previousMidpoint = previousHigh.plus(previousLow).dividedBy(two);
            final Num distanceMoved = midpoint.minus(previousMidpoint);

            final Num boxRatio = volume.dividedBy(volumeDivisor).dividedBy(range);
            if (isInvalid(boxRatio) || boxRatio.isZero()) {
                return NaN;
            }

            return distanceMoved.dividedBy(boxRatio);
        }

        /**
         * 返回一周期 EMV 值的第一稳定指数。
         *
         * @return 不稳定期的 K 线数量
         */
        @Override
        public int getCountOfUnstableBars() {
            return unstableBars;
        }
    }
}
