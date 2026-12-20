/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.HighestValueIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.helpers.LowestValueIndicator;
import org.ta4j.core.indicators.helpers.TRIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.indicators.statistics.SimpleLinearRegressionIndicator;
import org.ta4j.core.indicators.statistics.StandardDeviationIndicator;
import org.ta4j.core.num.Num;

/**
 * Mobius/TTM Squeeze Pro 动量指标（LazyBear/TradingView 平行）。
 *
 * <p>
 * “专业”模式提供了三个压缩级别，通过布林带在逐渐变宽的凯尔特纳通道内的紧密程度来衡量：
 * <ul>
 * <li>高：布林带完全位于 K 线内部，使用 {@code kcHigh} 表示</li>
 * <li>MID: Bollinger Bands 完全位于 KC 内部，使用 {@code kcMid}</li>
 * <li>LOW：布林带完全位于 K 线内部，使用 {@code kcLow} 指标</li>
 * <li>NONE：无挤压</li>
 * </ul>
 * 该指标值源自原始 LazyBear
 * 版本中的挤压动量直方图：即经过去趋势处理后的价格序列（{@code close - avg(avg(highest(high), lowest(low)), sma(close))}）在
 * {@code barCount} 期间的线性回归结果。压缩状态可通过 {@link #getSqueezeLevel(int)} 或便捷的
 * {@link #isInSqueeze(int)} 进行查询。
 *
 * <p>
 * 为了反映 TradingView 的默认设置，该实现采用了基于 SMA 的布林带，以及 True Range 的简单移动平均线作为 Keltner
 * 通道的宽度（不是 Wilder 的 ATR 平滑处理）。
 */
public class SqueezeProIndicator extends CachedIndicator<Num> {

    public enum SqueezeLevel {
        NONE, LOW, MID, HIGH
    }

    private final transient Indicator<Num> closePrice;
    private final transient Indicator<Num> priceSma;
    private final transient Indicator<Num> priceStdDev;
    private final transient Indicator<Num> trueRangeSma;
    private final transient Indicator<Num> detrendedPrice;
    private final transient Indicator<Num> momentum;

    private final Num bollingerBandK;
    private final Num keltnerShiftFactorHigh;
    private final Num keltnerShiftFactorMid;
    private final Num keltnerShiftFactorLow;

    private final int barCount;

    /**
     * 使用默认参数的构造方法。
     *
     * @param series   K 线序列
     * @param barCount 计算周期
     */
    public SqueezeProIndicator(BarSeries series, int barCount) {
        this(series, barCount, 2, 1, 1.5, 2);
    }

    /**
     * 自定义参数的构造方法。
     *
     * @param series                 K 线序列
     * @param barCount               计算周期
     * @param bollingerBandK         布林格带乘数
     * @param keltnerShiftFactorHigh 凯尔特纳通道高带乘数
     * @param keltnerShiftFactorMid  凯尔特纳通道中间带乘数
     * @param keltnerShiftFactorLow  Keltner 通道低 band 乘数
     */
    public SqueezeProIndicator(BarSeries series, int barCount, double bollingerBandK, double keltnerShiftFactorHigh,
            double keltnerShiftFactorMid, double keltnerShiftFactorLow) {
        super(series);

        this.bollingerBandK = series.numFactory().numOf(bollingerBandK);
        this.keltnerShiftFactorHigh = series.numFactory().numOf(keltnerShiftFactorHigh);
        this.keltnerShiftFactorMid = series.numFactory().numOf(keltnerShiftFactorMid);
        this.keltnerShiftFactorLow = series.numFactory().numOf(keltnerShiftFactorLow);
        this.closePrice = new ClosePriceIndicator(series);
        this.priceSma = new SMAIndicator(closePrice, barCount);
        this.priceStdDev = new StandardDeviationIndicator(closePrice, barCount);
        this.trueRangeSma = new SMAIndicator(new TRIndicator(series), barCount);

        Indicator<Num> highestHigh = new HighestValueIndicator(new HighPriceIndicator(series), barCount);
        Indicator<Num> lowestLow = new LowestValueIndicator(new LowPriceIndicator(series), barCount);
        Indicator<Num> averageHighLow = NumericIndicator.of(highestHigh).plus(lowestLow).dividedBy(2);
        Indicator<Num> averageHighLowAndSma = NumericIndicator.of(averageHighLow).plus(priceSma).dividedBy(2);
        this.detrendedPrice = NumericIndicator.of(closePrice).minus(averageHighLowAndSma);

        this.momentum = new SimpleLinearRegressionIndicator(detrendedPrice, barCount);
        this.barCount = barCount;
    }

    /**
     * 计算特定指数的 Squeeze Pro 直方图值。
     *
     * @param index 索引
     * @return 压缩动量直方图值，或在不稳定期间将 NaN 值保留
     */
    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }

        Num value = momentum.getValue(index);
        Num bbLower = bollingerBandLowerLine(index);
        Num bbUpper = bollingerBandUpperLine(index);
        if (isNaN(value) || isNaN(bbLower) || isNaN(bbUpper)) {
            return NaN;
        }

        return value;
    }

    /**
     * 返回给定索引的挤压水平。
     *
     * @param index 需要检查的索引
     * @return 压缩级别，或者如果未检测到压缩，则表示为 {@link SqueezeLevel#NONE}
     */
    public SqueezeLevel getSqueezeLevel(int index) {
        if (index < getCountOfUnstableBars()) {
            return SqueezeLevel.NONE;
        }
        Num bbLower = bollingerBandLowerLine(index);
        Num bbUpper = bollingerBandUpperLine(index);
        if (isNaN(bbLower) || isNaN(bbUpper)) {
            return SqueezeLevel.NONE;
        }

        if (isSqueezeCondition(bbLower, bbUpper, keltnerShiftFactorHigh, index)) {
            return SqueezeLevel.HIGH;
        }
        if (isSqueezeCondition(bbLower, bbUpper, keltnerShiftFactorMid, index)) {
            return SqueezeLevel.MID;
        }
        if (isSqueezeCondition(bbLower, bbUpper, keltnerShiftFactorLow, index)) {
            return SqueezeLevel.LOW;
        }
        return SqueezeLevel.NONE;
    }

    /**
     * 返回布尔值，表示布林带是否位于给定索引对应的 Keltner 通道内。
     *
     * @param index 需要检查的索引
     * @return 当任何挤压级别活跃时，结果为“true”
     */
    public boolean isInSqueeze(int index) {
        return getSqueezeLevel(index) != SqueezeLevel.NONE;
    }

    private Num bollingerBandUpperLine(int index) {
        Num basis = priceSma.getValue(index);
        Num stdDev = priceStdDev.getValue(index);
        if (isNaN(basis) || isNaN(stdDev)) {
            return NaN;
        }
        return basis.plus(stdDev.multipliedBy(bollingerBandK));
    }

    private Num bollingerBandLowerLine(int index) {
        Num basis = priceSma.getValue(index);
        Num stdDev = priceStdDev.getValue(index);
        if (isNaN(basis) || isNaN(stdDev)) {
            return NaN;
        }
        return basis.minus(stdDev.multipliedBy(bollingerBandK));
    }

    private boolean isSqueezeCondition(Num bbLower, Num bbUpper, Num keltnerShiftFactor, int index) {
        Num basis = priceSma.getValue(index);
        Num atrWidth = trueRangeSma.getValue(index);
        if (isNaN(basis) || isNaN(atrWidth)) {
            return false;
        }
        Num upperKeltner = basis.plus(atrWidth.multipliedBy(keltnerShiftFactor));
        Num lowerKeltner = basis.minus(atrWidth.multipliedBy(keltnerShiftFactor));

        return bbLower.isGreaterThan(lowerKeltner) && bbUpper.isLessThan(upperKeltner);
    }

    private boolean isNaN(Num value) {
        return value.isNaN() || Double.isNaN(value.doubleValue());
    }

    @Override
    public int getCountOfUnstableBars() {
        int unstableBars = Math.max(priceSma.getCountOfUnstableBars(), priceStdDev.getCountOfUnstableBars());
        unstableBars = Math.max(unstableBars, trueRangeSma.getCountOfUnstableBars());
        return Math.max(unstableBars, momentum.getCountOfUnstableBars());
    }
}
