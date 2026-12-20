/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.aroon;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.helpers.LowestValueIndicator;
import org.ta4j.core.num.Num;

/**
 * Aroon 下降指标
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:aroon">chart_school:technical_indicators:aroon</a>
 */
public class AroonDownIndicator extends CachedIndicator<Num> {

    private final int barCount;
    private final Indicator<Num> lowPriceIndicator;
    private final transient LowestValueIndicator lowestLowPriceIndicator;
    private final transient AroonExtremeIndexIndicator extremeIndexIndicator;
    private final transient Num barCountNum;

    /**
     * 构造方法。
     *
     * @param lowPriceIndicator 低价格指标（默认 {@link LowPriceIndicator}）
     * @param barCount          计算周期
     */
    public AroonDownIndicator(Indicator<Num> lowPriceIndicator, int barCount) {
        super(lowPriceIndicator);
        this.barCount = barCount;
        this.lowPriceIndicator = lowPriceIndicator;
        this.barCountNum = getBarSeries().numFactory().numOf(barCount);
        // 循环中的最后一次迭代需要+1。
        this.lowestLowPriceIndicator = new LowestValueIndicator(lowPriceIndicator, barCount + 1);
        this.extremeIndexIndicator = barCount > 0 && barCount < Integer.MAX_VALUE
                ? new AroonExtremeIndexIndicator(lowPriceIndicator, barCount, false)
                : null;
    }

    /**
     * 默认构造方法，{@code lowPriceIndicator} = {@link LowPriceIndicator}。
     *
     * @param series   K 线序列
     * @param barCount 计算周期
     */
    public AroonDownIndicator(BarSeries series, int barCount) {
        this(new LowPriceIndicator(series), barCount);
    }

    @Override
    protected Num calculate(int index) {
        if (getBarSeries().getBar(index).getLowPrice().isNaN())
            return NaN;

        int nbBars;
        if (extremeIndexIndicator != null) {
            int extremeIndex = extremeIndexIndicator.getValue(index);
            nbBars = extremeIndex < 0 ? Math.min(index, barCount) : Math.min(index - extremeIndex, barCount);
        } else {
            int endIndex = Math.max(0, index - barCount);
            nbBars = 0;
            for (int i = index; i > endIndex; i--) {
                if (lowPriceIndicator.getValue(i).isEqual(lowestLowPriceIndicator.getValue(index))) {
                    break;
                }
                nbBars++;
            }
        }

        final var numFactory = getBarSeries().numFactory();
        return numFactory.numOf(barCount - nbBars).dividedBy(barCountNum).multipliedBy(numFactory.hundred());
    }

    @Override
    public int getCountOfUnstableBars() {
        return lowestLowPriceIndicator.getCountOfUnstableBars();
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }
}
