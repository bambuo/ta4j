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
public class BollingerBandsMiddleIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;

    /**
     * 构造方法。
     *
     * @param indicator 提供中间带数值的指标
     */
    public BollingerBandsMiddleIndicator(Indicator<Num> indicator) {
        super(indicator);
        this.indicator = indicator;
    }

    @Override
    protected Num calculate(int index) {
        return indicator.getValue(index);
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars();
    }

    public Indicator<Num> getIndicator() {
        return indicator;
    }

    BollingerBandsMiddleIndicator copy() {
        return new BollingerBandsMiddleIndicator(indicator);
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " deviation: " + indicator;
    }
}
