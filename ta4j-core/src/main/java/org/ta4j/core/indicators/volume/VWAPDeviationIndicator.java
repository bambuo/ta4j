/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.volume;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 衡量绝对价格溢价/折扣与 VWAP 之间的关系。
 * <p>
 * 使用与提供的 VWAP 指标相同的 VWAP 窗口/锚点定义。
 *
 * @since 0.19
 */
public class VWAPDeviationIndicator extends CachedIndicator<Num> {

    @SuppressWarnings("unused")
    private final Indicator<Num> priceIndicator;
    private final AbstractVWAPIndicator vwapIndicator;
    private final transient Indicator<Num> difference;

    /**
     * 构造方法。
     *
     * @param priceIndicator 价格指标（例如收盘价）
     * @param vwapIndicator  用于比较的 VWAP 指标
     *
     * @since 0.19
     */
    public VWAPDeviationIndicator(Indicator<Num> priceIndicator, AbstractVWAPIndicator vwapIndicator) {
        this(validatedConfig(priceIndicator, vwapIndicator));
    }

    private VWAPDeviationIndicator(Config config) {
        super(config.difference());
        this.priceIndicator = config.priceIndicator();
        this.difference = config.difference();
        this.vwapIndicator = config.vwapIndicator();
    }

    private static Config validatedConfig(Indicator<Num> priceIndicator, AbstractVWAPIndicator vwapIndicator) {
        BarSeries series = IndicatorUtils.requireSameSeries(priceIndicator, vwapIndicator);
        AbstractVWAPIndicator ownedVwapIndicator = vwapIndicator.copy();
        IndicatorUtils.requireSameSeries(priceIndicator, ownedVwapIndicator);
        Indicator<Num> difference = BinaryOperationIndicator.difference(priceIndicator, ownedVwapIndicator);
        return new Config(series, priceIndicator, ownedVwapIndicator, difference);
    }

    /**
     * 在请求的索引处计算指标值。
     */
    @Override
    protected Num calculate(int index) {
        int beginIndex = getBarSeries().getBeginIndex();
        if (index < beginIndex || index < beginIndex + getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        Num value = difference.getValue(index);
        return Num.isNaNOrNull(value) ? NaN.NaN : value;
    }

    /**
     * 返回在数值变得可靠之前所需的不稳定 K 线的数量。
     */
    @Override
    public int getCountOfUnstableBars() {
        return Math.max(priceIndicator.getCountOfUnstableBars(), vwapIndicator.getCountOfUnstableBars());
    }

    private record Config(BarSeries series, Indicator<Num> priceIndicator, AbstractVWAPIndicator vwapIndicator,
            Indicator<Num> difference) {
    }
}
