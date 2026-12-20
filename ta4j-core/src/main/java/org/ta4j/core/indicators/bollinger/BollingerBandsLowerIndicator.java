/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.bollinger;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 买入 - 当价格线从下方穿过下布林带时触发。
 *
 * <p>
 * 卖出 - 当价格线从上向下穿过上布林带时触发。
 */
public class BollingerBandsLowerIndicator extends CachedIndicator<Num> {

    private final BollingerBandsMiddleIndicator bbm;
    private final Indicator<Num> indicator;
    private final Num k;

    /**
     * 构造方法，{@code k} = 2
     *
     * @param bbm       中间带指标。通常使用 {@code SMAIndicator} 表示。
     * @param indicator 中间上下偏差，乘以k。 通常使用 {@code StandardDeviationIndicator} 表示
     */
    public BollingerBandsLowerIndicator(BollingerBandsMiddleIndicator bbm, Indicator<Num> indicator) {
        this(bbm, indicator, bbm.getBarSeries().numFactory().numOf(2));
    }

    /**
     * 构造方法。
     *
     * @param bbm       中间带指标。通常使用 {@code SMAIndicator} 表示。
     * @param indicator 中间上下偏差，乘以k。 通常使用 {@code StandardDeviationIndicator} 表示
     * @param k         用于乘以偏差的缩放因子。通常为 2。
     */
    public BollingerBandsLowerIndicator(BollingerBandsMiddleIndicator bbm, Indicator<Num> indicator, Num k) {
        super(indicator);
        this.bbm = bbm.copy();
        this.indicator = indicator;
        this.k = k;
    }

    @Override
    protected Num calculate(int index) {
        return bbm.getValue(index).minus(indicator.getValue(index).multipliedBy(k));
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(bbm.getCountOfUnstableBars(), indicator.getCountOfUnstableBars());
    }

    /** @return K 乘数 */
    public Num getK() {
        return k;
    }

    BollingerBandsLowerIndicator copy() {
        return new BollingerBandsLowerIndicator(bbm, indicator, k);
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "k: " + k + "deviation: " + indicator + "series: " + bbm;
    }
}
