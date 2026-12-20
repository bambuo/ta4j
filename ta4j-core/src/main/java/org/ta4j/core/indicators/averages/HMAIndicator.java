/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * Hull 移动平均线指标
 *
 * @see <a href="http://alanhull.com/hull-moving-average">
 *      http://alanhull.com/hull-moving-average</a>
 */
public class HMAIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int barCount;
    private final transient WMAIndicator sqrtWma;

    /**
     * 构造方法。
     *
     * @param indicator 输入指标 {@link Indicator}
     * @param barCount  计算周期
     */
    public HMAIndicator(Indicator<Num> indicator, int barCount) {
        super(indicator);
        this.indicator = indicator;
        this.barCount = barCount;

        final var halfWma = new WMAIndicator(indicator, barCount / 2);
        final var origWma = new WMAIndicator(indicator, barCount);

        final var indicatorForSqrtWma = BinaryOperationIndicator
                .difference(BinaryOperationIndicator.product(halfWma, 2), origWma);
        this.sqrtWma = new WMAIndicator(indicatorForSqrtWma,
                getBarSeries().numFactory().numOf(barCount).sqrt().intValue());
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }
        return sqrtWma.getValue(index);
    }

    @Override
    public int getCountOfUnstableBars() {
        return sqrtWma.getCountOfUnstableBars();
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

}
