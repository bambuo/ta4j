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
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 用于趋势和状态评估的定向复合评分。
 *
 * <p>
 * 该评分结合了四个标准化成分：
 * </p>
 *
 * <ul>
 * <li>EMA 对齐</li>
 * <li>MACD 直方图状态</li>
 * <li>ADX 趋势强度，由当前的方向性偏差表示</li>
 * <li>ADX 变化，也由当前的方向偏好表示</li>
 * </ul>
 *
 * <p>
 * 最终数值在大约 {@code -100} 到 {@code +100}
 * 的尺度上表示，其中正值表示看涨趋势压力，负值表示看跌趋势压力，接近零的值表示混合或弱化的市场状况。
 * </p>
 *
 * @since 0.22.7
 */
public class TrendScoreIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> emaAlignmentIndicator;
    private final Indicator<Num> macdHistogramIndicator;
    private final Indicator<Num> adxIndicator;
    private final transient Indicator<Num> emaAlignmentComponent;
    private final transient Indicator<Num> macdHistogramComponent;
    private final transient Indicator<Num> adxStrengthComponent;
    private final transient Indicator<Num> adxChangeComponent;
    private final transient Indicator<Num> compositeIndicator;
    private final int normalizationBarCount;

    /**
     * 使用标准 MACD 风格的默认设置来创建趋势评分。
     *
     * @param series                K 线序列
     * @param fastEmaBarCount       快速 EMA 周期
     * @param slowEmaBarCount       慢速 EMA 周期
     * @param signalBarCount        MACD 信号 EMA 周期
     * @param adxBarCount           ADX 周期
     * @param normalizationBarCount 用于百分比归一化的回顾时间
     * @since 0.22.7
     */
    public TrendScoreIndicator(BarSeries series, int fastEmaBarCount, int slowEmaBarCount, int signalBarCount,
            int adxBarCount, int normalizationBarCount) {
        this(validatedConfig(series, fastEmaBarCount, slowEmaBarCount, signalBarCount, adxBarCount,
                normalizationBarCount));
    }

    /**
     * 根据明确的趋势方向和 ADX 输入，计算趋势得分。
     *
     * @param emaAlignmentIndicator  方向性 EMA 对齐指标。
     * @param macdHistogramIndicator 方向性 MACD 直方图指标
     * @param adxIndicator           ADX 强度指标
     * @param normalizationBarCount  用于百分比归一化的回顾时间
     * @since 0.22.7
     */
    public TrendScoreIndicator(Indicator<Num> emaAlignmentIndicator, Indicator<Num> macdHistogramIndicator,
            Indicator<Num> adxIndicator, int normalizationBarCount) {
        this(validatedConfig(emaAlignmentIndicator, macdHistogramIndicator, adxIndicator, normalizationBarCount));
    }

    private TrendScoreIndicator(Config config) {
        super(config.compositeIndicator());
        this.normalizationBarCount = config.normalizationBarCount();
        this.emaAlignmentIndicator = config.emaAlignmentIndicator();
        this.macdHistogramIndicator = config.macdHistogramIndicator();
        this.adxIndicator = config.adxIndicator();
        this.emaAlignmentComponent = config.emaAlignmentComponent();
        this.macdHistogramComponent = config.macdHistogramComponent();
        this.adxStrengthComponent = config.adxStrengthComponent();
        this.adxChangeComponent = config.adxChangeComponent();
        this.compositeIndicator = config.compositeIndicator();
    }

    private static Config validatedConfig(BarSeries series, int fastEmaBarCount, int slowEmaBarCount,
            int signalBarCount, int adxBarCount, int normalizationBarCount) {
        return validatedConfig(buildEmaAlignment(series, fastEmaBarCount, slowEmaBarCount),
                buildMacdHistogram(series, fastEmaBarCount, slowEmaBarCount, signalBarCount),
                new ADXIndicator(series, adxBarCount), normalizationBarCount);
    }

    private static Config validatedConfig(Indicator<Num> emaAlignmentIndicator, Indicator<Num> macdHistogramIndicator,
            Indicator<Num> adxIndicator, int normalizationBarCount) {
        BarSeries series = IndicatorUtils.requireSameSeries(emaAlignmentIndicator, macdHistogramIndicator,
                adxIndicator);
        if (normalizationBarCount < 1) {
            throw new IllegalArgumentException("normalizationBarCount must be greater than zero");
        }
        Indicator<Num> emaAlignmentComponent = centeredPercentRank(emaAlignmentIndicator, normalizationBarCount);
        Indicator<Num> macdHistogramComponent = centeredPercentRank(macdHistogramIndicator, normalizationBarCount);
        Indicator<Num> directionBias = NumericIndicator.of(emaAlignmentComponent)
                .plus(macdHistogramComponent)
                .dividedBy(2);
        Indicator<Num> adxStrengthComponent = signedMagnitude(centeredPercentRank(adxIndicator, normalizationBarCount),
                directionBias);
        Indicator<Num> adxChangeComponent = signedMagnitude(
                centeredPercentRank(new DifferenceIndicator(adxIndicator), normalizationBarCount), directionBias);
        Indicator<Num> compositeIndicator = NumericIndicator.of(new SumIndicator(emaAlignmentComponent,
                macdHistogramComponent, adxStrengthComponent, adxChangeComponent)).dividedBy(4).multipliedBy(100);
        return new Config(series, emaAlignmentIndicator, macdHistogramIndicator, adxIndicator, emaAlignmentComponent,
                macdHistogramComponent, adxStrengthComponent, adxChangeComponent, compositeIndicator,
                normalizationBarCount);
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
     * @return 采用标准化 EMA 对齐方式。
     * @since 0.22.7
     */
    public Indicator<Num> getEmaAlignmentComponent() {
        return emaAlignmentComponent;
    }

    /**
     * @return 标准化 MACD 直方图贡献
     * @since 0.22.7
     */
    public Indicator<Num> getMacdHistogramComponent() {
        return macdHistogramComponent;
    }

    /**
     * @return 采用方向性 ADX-强度指标。
     * @since 0.22.7
     */
    public Indicator<Num> getAdxStrengthComponent() {
        return adxStrengthComponent;
    }

    /**
     * @return 定向 ADX-变化贡献
     * @since 0.22.7
     */
    public Indicator<Num> getAdxChangeComponent() {
        return adxChangeComponent;
    }

    /**
     * @return 百分比归一化回看时间
     * @since 0.22.7
     */
    public int getNormalizationBarCount() {
        return normalizationBarCount;
    }

    private static Indicator<Num> buildEmaAlignment(BarSeries series, int fastEmaBarCount, int slowEmaBarCount) {
        NumericIndicator close = NumericIndicator.closePrice(series);
        return close.ema(fastEmaBarCount).minus(close.ema(slowEmaBarCount)).dividedBy(close).multipliedBy(100);
    }

    private static Indicator<Num> buildMacdHistogram(BarSeries series, int fastEmaBarCount, int slowEmaBarCount,
            int signalBarCount) {
        Indicator<Num> closePrice = new ClosePriceIndicator(series);
        MACDIndicator macdLine = new MACDIndicator(closePrice, fastEmaBarCount, slowEmaBarCount);
        Indicator<Num> signalLine = NumericIndicator.of(macdLine).ema(signalBarCount);
        return NumericIndicator.of(macdLine).minus(signalLine);
    }

    private static Indicator<Num> centeredPercentRank(Indicator<Num> indicator, int normalizationBarCount) {
        return NumericIndicator.of(new PercentRankIndicator(indicator, normalizationBarCount)).minus(50).dividedBy(50);
    }

    private static Indicator<Num> signedMagnitude(Indicator<Num> magnitudeIndicator,
            Indicator<Num> directionIndicator) {
        return new CachedIndicator<>(IndicatorUtils.requireSameSeries(magnitudeIndicator, directionIndicator)) {
            @Override
            protected Num calculate(int index) {
                Num magnitude = magnitudeIndicator.getValue(index);
                Num direction = directionIndicator.getValue(index);
                if (Num.isNaNOrNull(magnitude) || Num.isNaNOrNull(direction) || direction.isZero()) {
                    return NaN.NaN;
                }
                return direction.isNegative() ? magnitude.abs().multipliedBy(magnitude.getNumFactory().minusOne())
                        : magnitude.abs();
            }

            @Override
            public int getCountOfUnstableBars() {
                return Math.max(magnitudeIndicator.getCountOfUnstableBars(),
                        directionIndicator.getCountOfUnstableBars());
            }
        };
    }

    private record Config(BarSeries series, Indicator<Num> emaAlignmentIndicator, Indicator<Num> macdHistogramIndicator,
            Indicator<Num> adxIndicator, Indicator<Num> emaAlignmentComponent, Indicator<Num> macdHistogramComponent,
            Indicator<Num> adxStrengthComponent, Indicator<Num> adxChangeComponent, Indicator<Num> compositeIndicator,
            int normalizationBarCount) {
    }
}
