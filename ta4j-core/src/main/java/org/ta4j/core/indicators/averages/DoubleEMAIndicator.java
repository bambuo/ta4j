/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 双指数移动平均线指标
 *
 * @see <a href=
 *      "https://en.wikipedia.org/wiki/Double_exponential_moving_average">
 *      https://en.wikipedia.org/wiki/Double_exponential_moving_average</a>
 */
public class DoubleEMAIndicator extends CachedIndicator<Num> {

    private final Num two;
    private final int barCount;
    private final Indicator<Num> indicator;
    private final transient EMAIndicator ema;
    private final transient EMAIndicator emaEma;
    private final int unstableBars;

    /**
     * 构造方法。
     *
     * @param indicator 指标
     * @param barCount  计算周期
     */
    public DoubleEMAIndicator(Indicator<Num> indicator, int barCount) {
        this(indicator, barCount, new EMAIndicator(indicator, barCount));
    }

    private DoubleEMAIndicator(Indicator<Num> indicator, int barCount, EMAIndicator ema) {
        this(indicator, barCount, ema, new EMAIndicator(ema, barCount));
    }

    private DoubleEMAIndicator(Indicator<Num> indicator, int barCount, EMAIndicator ema, EMAIndicator emaEma) {
        super(emaEma);
        this.two = getBarSeries().numFactory().two();
        this.barCount = barCount;
        this.indicator = indicator;
        this.ema = ema;
        this.emaEma = emaEma;
        this.unstableBars = indicator.getCountOfUnstableBars() + (barCount * 2);
    }

    @Override
    protected Num calculate(int index) {
        Num firstAverage = ema.getValue(index);
        Num secondAverage = emaEma.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }
        return firstAverage.multipliedBy(two).minus(secondAverage);
    }

    @Override
    public int getCountOfUnstableBars() {
        return unstableBars;
    }

    /**
     * @return {@code true}，因为两个 EMA 阶段都保留了完整的历史状态
     * @since 0.27.1
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }
}
