/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 零延迟指数移动平均线指标。
 *
 * @see <a href=
 *      "http://www.fmlabs.com/reference/default.htm?url=ZeroLagExpMA.htm">
 *      http://www.fmlabs.com/reference/default.htm?url=ZeroLagExpMA.htm</a>
 */
public class ZLEMAIndicator extends RecursiveCachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int barCount;
    private final Num two;
    private final Num k;
    private final int lag;

    /**
     * 构造方法。
     *
     * @param indicator 输入指标 {@link Indicator}
     * @param barCount  计算周期
     */
    public ZLEMAIndicator(Indicator<Num> indicator, int barCount) {
        super(indicator);
        this.indicator = indicator;
        this.barCount = barCount;
        this.two = getBarSeries().numFactory().numOf(2);
        this.k = two.dividedBy(getBarSeries().numFactory().numOf(barCount + 1));
        this.lag = (barCount - 1) / 2;
    }

    @Override
    protected Num calculate(int index) {
        if (index <= getBarSeries().getBeginIndex()) {
            // 有界序列可以丢弃之前的递归值。
            return indicator.getValue(index);
        }
        if (index + 1 < barCount) {
            // ZLEMA 的起始点
            return new SMAIndicator(indicator, barCount).getValue(index);
        }
        Num zlemaPrev = getValue(index - 1);
        return k.multipliedBy(two.multipliedBy(indicator.getValue(index)).minus(indicator.getValue(index - lag)))
                .plus(getBarSeries().numFactory().one().minus(k).multipliedBy(zlemaPrev));
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + barCount;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

}
