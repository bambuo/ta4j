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
public class BollingerBandsUpperIndicator extends CachedIndicator<Num> {

    private final BollingerBandsMiddleIndicator bbm;
    private final Indicator<Num> deviation;
    private final Num k;

    /**
     * 构造方法，{@code k} = 2
     *
     * @param bbm       中间带指标。通常使用 {@code SMAIndicator} 表示。
     * @param deviation 中间上下偏差，乘以k。 通常使用 {@code StandardDeviationIndicator} 表示
     */
    public BollingerBandsUpperIndicator(BollingerBandsMiddleIndicator bbm, Indicator<Num> deviation) {
        this(bbm, deviation, bbm.getBarSeries().numFactory().two());
    }

    /**
     * 构造方法。
     *
     * @param bbm       中间带指标。通常使用 {@code SMAIndicator} 表示。
     * @param deviation 中间上下偏差，乘以k。 通常使用 {@code StandardDeviationIndicator} 表示
     * @param k         用于乘以偏差的缩放因子。通常为 2。
     */
    public BollingerBandsUpperIndicator(BollingerBandsMiddleIndicator bbm, Indicator<Num> deviation, Num k) {
        super(deviation);
        this.bbm = bbm.copy();
        this.deviation = deviation;
        this.k = k;
    }

    @Override
    protected Num calculate(int index) {
        return bbm.getValue(index).plus(deviation.getValue(index).multipliedBy(k));
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(bbm.getCountOfUnstableBars(), deviation.getCountOfUnstableBars());
    }

    /** @return K 乘数 */
    public Num getK() {
        return k;
    }

    BollingerBandsUpperIndicator copy() {
        return new BollingerBandsUpperIndicator(bbm, deviation, k);
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "k: " + k + "deviation: " + deviation + "series" + bbm;
    }
}
