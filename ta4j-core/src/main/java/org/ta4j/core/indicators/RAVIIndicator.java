/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.num.Num;

/**
 * Chande 的区间动作验证指数（RAVI）指标。
 *
 * <p>
 * 为了保持趋势方向，默认计算时不使用绝对值。
 */
public class RAVIIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> price;
    private final int shortSmaBarCount;
    private final int longSmaBarCount;
    private final transient SMAIndicator shortSma;
    private final transient SMAIndicator longSma;

    /**
     * 构造方法。
     *
     * @param price            价格
     * @param shortSmaBarCount 短期 SMA 的时间周期（通常为 7）
     * @param longSmaBarCount  长期 SMA 的时间周期（通常为 65）
     */
    public RAVIIndicator(Indicator<Num> price, int shortSmaBarCount, int longSmaBarCount) {
        super(price);
        this.price = price;
        this.shortSmaBarCount = shortSmaBarCount;
        this.longSmaBarCount = longSmaBarCount;
        this.shortSma = new SMAIndicator(price, shortSmaBarCount);
        this.longSma = new SMAIndicator(price, longSmaBarCount);
    }

    @Override
    protected Num calculate(int index) {
        Num shortMA = shortSma.getValue(index);
        Num longMA = longSma.getValue(index);
        return shortMA.minus(longMA).dividedBy(longMA).multipliedBy(getBarSeries().numFactory().hundred());
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(shortSma.getCountOfUnstableBars(), longSma.getCountOfUnstableBars());
    }
}
