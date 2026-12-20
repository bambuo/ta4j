/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.adx.ADXIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.DifferenceIndicator;
import org.ta4j.core.indicators.helpers.PercentRankIndicator;
import org.ta4j.core.indicators.helpers.SumIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.num.Num;

/**
 * 估计强趋势是否已经足够减弱，以便均值回归或重置逻辑能够恢复的综合得分。
 *
 * <p>
 * 该指标使用四个单边子信号：
 * </p>
 *
 * <ul>
 * <li>下降的 ADX</li>
 * <li>MACD 直方图回归至零</li>
 * <li>价格重新趋向于中等 EMA</li>
 * <li>续期的压缩</li>
 * </ul>
 *
 * <p>
 * 最终数值以 {@code 0-100} 刻度表示，数值越高表示先前趋势可能已经结束或趋于缓和。
 * </p>
 *
 * @since 0.22.7
 */
public class TrendConclusionIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> adxFadeIndicator;
    private final Indicator<Num> histogramMeanReversionIndicator;
    private final Indicator<Num> priceRecenterIndicator;
    private final Indicator<Num> compressionComponent;
    private final transient Indicator<Num> adxFadeComponent;
    private final transient Indicator<Num> compositeIndicator;
    private final int normalizationBarCount;

    /**
     * 根据价格和波动率默认值，创建趋势结论评分。
     *
     * @param series                K 线序列
     * @param mediumEmaBarCount     用于重新居中的中等 EMA
     * @param macdFastBarCount      快速 MACD 周期
     * @param macdSlowBarCount      慢速 MACD 周期
     * @param macdSignalBarCount    信号 MACD EMA 周期
     * @param adxBarCount           ADX 周期
     * @param compressionBarCount   压缩指标周期
     * @param normalizationBarCount 用于百分比归一化的回顾时间
     * @since 0.22.7
     */
    public TrendConclusionIndicator(BarSeries series, int mediumEmaBarCount, int macdFastBarCount, int macdSlowBarCount,
            int macdSignalBarCount, int adxBarCount, int compressionBarCount, int normalizationBarCount) {
        this(validatedConfig(series, mediumEmaBarCount, macdFastBarCount, macdSlowBarCount, macdSignalBarCount,
                adxBarCount, compressionBarCount, normalizationBarCount));
    }

    /**
     * 根据明确的成分指标，创建趋势结论评分。
     *
     * @param adxFadeIndicator                当 ADX 减弱时，该信号会增强。
     * @param histogramMeanReversionIndicator 随着 MACD 直方图向零靠近而增加的信号
     * @param priceRecenterIndicator          随着价格重新趋向于中等趋势参考区间，信号会增强。
     * @param compressionIndicator            压缩得分
     * @param normalizationBarCount           用于百分比归一化的回顾时间
     * @since 0.22.7
     */
    public TrendConclusionIndicator(Indicator<Num> adxFadeIndicator, Indicator<Num> histogramMeanReversionIndicator,
            Indicator<Num> priceRecenterIndicator, Indicator<Num> compressionIndicator, int normalizationBarCount) {
        this(validatedConfig(adxFadeIndicator, histogramMeanReversionIndicator, priceRecenterIndicator,
                compressionIndicator, normalizationBarCount));
    }

    private TrendConclusionIndicator(Config config) {
        super(config.compositeIndicator());
        this.normalizationBarCount = config.normalizationBarCount();
        this.adxFadeIndicator = config.adxFadeIndicator();
        this.histogramMeanReversionIndicator = config.histogramMeanReversionIndicator();
        this.priceRecenterIndicator = config.priceRecenterIndicator();
        this.adxFadeComponent = config.adxFadeComponent();
        this.compressionComponent = config.compressionComponent();
        this.compositeIndicator = config.compositeIndicator();
    }

    private static Config validatedConfig(BarSeries series, int mediumEmaBarCount, int macdFastBarCount,
            int macdSlowBarCount, int macdSignalBarCount, int adxBarCount, int compressionBarCount,
            int normalizationBarCount) {
        return validatedConfig(buildAdxFade(series, adxBarCount),
                buildHistogramReversion(series, macdFastBarCount, macdSlowBarCount, macdSignalBarCount,
                        normalizationBarCount),
                buildPriceRecenter(series, mediumEmaBarCount, normalizationBarCount),
                new CompressionIndicator(series, compressionBarCount, normalizationBarCount), normalizationBarCount);
    }

    private static Config validatedConfig(Indicator<Num> adxFadeIndicator,
            Indicator<Num> histogramMeanReversionIndicator, Indicator<Num> priceRecenterIndicator,
            Indicator<Num> compressionIndicator, int normalizationBarCount) {
        BarSeries series = IndicatorUtils.requireSameSeries(adxFadeIndicator, histogramMeanReversionIndicator,
                priceRecenterIndicator, compressionIndicator);
        if (normalizationBarCount < 1) {
            throw new IllegalArgumentException("normalizationBarCount must be greater than zero");
        }
        Indicator<Num> adxFadeComponent = oneSidedPercentRank(adxFadeIndicator, normalizationBarCount);
        Indicator<Num> compositeIndicator = NumericIndicator.of(new SumIndicator(adxFadeComponent,
                histogramMeanReversionIndicator, priceRecenterIndicator, compressionIndicator)).dividedBy(4);
        return new Config(series, adxFadeIndicator, histogramMeanReversionIndicator, priceRecenterIndicator,
                adxFadeComponent, compressionIndicator, compositeIndicator, normalizationBarCount);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.7
     */
    @Override
    protected Num calculate(int index) {
        return compositeIndicator.getValue(index);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.7
     */
    @Override
    public int getCountOfUnstableBars() {
        return compositeIndicator.getCountOfUnstableBars();
    }

    /**
     * @return ADX-淡化贡献
     * @since 0.22.7
     */
    public Indicator<Num> getAdxFadeComponent() {
        return adxFadeComponent;
    }

    /**
     * @return MACD 直方图中的逆转贡献
     * @since 0.22.7
     */
    public Indicator<Num> getHistogramMeanReversionComponent() {
        return histogramMeanReversionIndicator;
    }

    /**
     * @return 价格重新定位的贡献。
     * @since 0.22.7
     */
    public Indicator<Num> getPriceRecenterComponent() {
        return priceRecenterIndicator;
    }

    /**
     * @return 压缩贡献
     * @since 0.22.7
     */
    public Indicator<Num> getCompressionComponent() {
        return compressionComponent;
    }

    /**
     * @return 百分比归一化回看时间
     * @since 0.22.7
     */
    public int getNormalizationBarCount() {
        return normalizationBarCount;
    }

    private static Indicator<Num> buildAdxFade(BarSeries series, int adxBarCount) {
        ADXIndicator adx = new ADXIndicator(series, adxBarCount);
        return NumericIndicator.of(new DifferenceIndicator(adx)).multipliedBy(-1);
    }

    private static Indicator<Num> buildHistogramReversion(BarSeries series, int fastBarCount, int slowBarCount,
            int signalBarCount, int normalizationBarCount) {
        Indicator<Num> closePrice = new ClosePriceIndicator(series);
        MACDIndicator macdLine = new MACDIndicator(closePrice, fastBarCount, slowBarCount);
        Indicator<Num> signalLine = NumericIndicator.of(macdLine).ema(signalBarCount);
        Indicator<Num> histogram = NumericIndicator.of(macdLine).minus(signalLine).abs();
        return invertedPercentRank(histogram, normalizationBarCount);
    }

    private static Indicator<Num> buildPriceRecenter(BarSeries series, int mediumEmaBarCount,
            int normalizationBarCount) {
        NumericIndicator close = NumericIndicator.closePrice(series);
        Indicator<Num> mediumEma = close.ema(mediumEmaBarCount);
        Indicator<Num> stretch = NumericIndicator.of(new StretchZScoreIndicator(close, mediumEma, mediumEmaBarCount))
                .abs();
        return invertedPercentRank(stretch, normalizationBarCount);
    }

    private static Indicator<Num> oneSidedPercentRank(Indicator<Num> indicator, int normalizationBarCount) {
        return NumericIndicator.of(new PercentRankIndicator(indicator, normalizationBarCount));
    }

    private static Indicator<Num> invertedPercentRank(Indicator<Num> indicator, int normalizationBarCount) {
        return NumericIndicator.of(new PercentRankIndicator(indicator, normalizationBarCount))
                .multipliedBy(-1)
                .plus(100);
    }

    private record Config(BarSeries series, Indicator<Num> adxFadeIndicator,
            Indicator<Num> histogramMeanReversionIndicator, Indicator<Num> priceRecenterIndicator,
            Indicator<Num> adxFadeComponent, Indicator<Num> compressionComponent, Indicator<Num> compositeIndicator,
            int normalizationBarCount) {
    }
}
