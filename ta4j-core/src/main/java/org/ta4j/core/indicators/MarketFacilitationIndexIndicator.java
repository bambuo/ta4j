/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.num.Num;

/**
 * 比尔·威廉姆斯市场促进指数（BW MFI）。
 * <p>
 * 比尔·威廉姆斯市场催化指数衡量的是每单位成交量的价格变动：
 *
 * <pre>
 * BW MFI = (high - low) / volume
 * </pre>
 *
 * 这与资金流量指数（“MFI”）振荡器不同。
 * <p>
 * 未定义的输入（NaN）和零成交量会产生 {@code NaN}。
 * <p>
 * 互动提示：比尔·威廉姆斯在分析鳄鱼/分形形态时，通常会将 BW MFI 与 K
 * 线成交量变化类别（“绿色”、“褪色”、“虚假”、“蹲姿”）结合起来进行解读。
 *
 * @see org.ta4j.core.indicators.volume.MoneyFlowIndexIndicator
 * @see <a href=
 *      "https://www.investopedia.com/terms/m/marketfacilitationindex.asp">Investopedia:
 *      市场便利指数</a>
 * @since 0.22.3
 */
public class MarketFacilitationIndexIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> highPrice;
    private final Indicator<Num> lowPrice;
    private final Indicator<Num> volume;

    /**
     * 构造方法。
     *
     * @param highPrice 高价指标
     * @param lowPrice  低价格指标
     * @param volume    成交量指标
     * @throws IllegalArgumentException 当任何指标为 null 时，或者当指标不属于同一系列时
     * @since 0.22.3
     */
    public MarketFacilitationIndexIndicator(Indicator<Num> highPrice, Indicator<Num> lowPrice, Indicator<Num> volume) {
        super(IndicatorUtils.requireIndicator(highPrice, "highPrice indicator"),
                IndicatorUtils.requireIndicator(lowPrice, "lowPrice indicator"),
                IndicatorUtils.requireIndicator(volume, "volume indicator"));
        this.highPrice = highPrice;
        this.lowPrice = lowPrice;
        this.volume = volume;
    }

    /**
     * 构造方法使用 K 线的高位/低位/成交量值。
     *
     * @param series 序列
     * @since 0.22.3
     */
    public MarketFacilitationIndexIndicator(BarSeries series) {
        this(new HighPriceIndicator(series), new LowPriceIndicator(series), new VolumeIndicator(series));
    }

    @Override
    protected Num calculate(int index) {
        final Num high = highPrice.getValue(index);
        final Num low = lowPrice.getValue(index);
        final Num currentVolume = volume.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }
        if (!Num.isFinite(high) || !Num.isFinite(low) || !Num.isFinite(currentVolume) || currentVolume.isZero()) {
            return NaN;
        }
        return high.minus(low).dividedBy(currentVolume);
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(Math.max(highPrice.getCountOfUnstableBars(), lowPrice.getCountOfUnstableBars()),
                volume.getCountOfUnstableBars());
    }

}
