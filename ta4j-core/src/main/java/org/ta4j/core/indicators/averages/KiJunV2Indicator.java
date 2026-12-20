/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.HighestValueIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.helpers.LowestValueIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

import static org.ta4j.core.num.NaN.NaN;

/**
 * Kihon 移动平均线指标（KiJunV2）
 *
 * Kihon 移动平均线（KiJunV2）是一种源自 Ichimoku Kinko Hyo
 * 的技术指标，这是一种流行的日本交易策略。它计算特定时期内的最高价和最低价的平均值。作为一种基于中点的移动平均线，它能够直观地了解市场均衡，在识别趋势和潜在反转时特别有用。
 *
 */
public class KiJunV2Indicator extends CachedIndicator<Num> {

    private final int barCount; // 回溯周期
    private final Indicator<Num> highPrice;
    private final Indicator<Num> lowPrice;
    private final transient NumFactory numFactory;
    private final transient HighestValueIndicator highestValue;
    private final transient LowestValueIndicator lowestValue;

    /**
     * 构造方法。
     *
     * @param highPrice 最高价指标
     * @param lowPrice  低价指标
     * @param barCount  简单移动平均线的时间周期
     */
    public KiJunV2Indicator(Indicator<Num> highPrice, Indicator<Num> lowPrice, int barCount) {
        super(highPrice, lowPrice);

        this.barCount = barCount;
        this.highPrice = highPrice;
        this.lowPrice = lowPrice;
        this.numFactory = highPrice.getBarSeries().numFactory();
        this.highestValue = new HighestValueIndicator(highPrice, barCount);
        this.lowestValue = new LowestValueIndicator(lowPrice, barCount);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }

        // 获取 barCount 期间的最高价和最低价
        Num highestHigh = highestValue.calculate(index);
        Num lowestLow = lowestValue.calculate(index);

        // 计算中点
        return highestHigh.plus(lowestLow).dividedBy(numFactory.two());
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(highestValue.getCountOfUnstableBars(), lowestValue.getCountOfUnstableBars());
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

}
