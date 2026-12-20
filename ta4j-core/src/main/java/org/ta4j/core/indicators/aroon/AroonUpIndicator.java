/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.aroon;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.HighestValueIndicator;
import org.ta4j.core.num.Num;

/**
 * Aroon 上升指标。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:aroon">chart_school:technical_indicators:aroon</a>
 */
public class AroonUpIndicator extends CachedIndicator<Num> {

    private final int barCount;
    private final Indicator<Num> highPriceIndicator;
    private final transient HighestValueIndicator highestHighPriceIndicator;
    private final transient AroonExtremeIndexIndicator extremeIndexIndicator;
    private final transient Num barCountNum;

    /**
     * 构造方法。
     *
     * @param highPriceIndicator 高价的指标（默认 {@link HighPriceIndicator}）
     * @param barCount           计算周期
     */
    public AroonUpIndicator(Indicator<Num> highPriceIndicator, int barCount) {
        super(highPriceIndicator);
        this.barCount = barCount;
        this.highPriceIndicator = highPriceIndicator;
        this.barCountNum = getBarSeries().numFactory().numOf(barCount);
        // 循环中的最后一次迭代需要+1。
        this.highestHighPriceIndicator = new HighestValueIndicator(highPriceIndicator, barCount + 1);
        this.extremeIndexIndicator = barCount > 0 && barCount < Integer.MAX_VALUE
                ? new AroonExtremeIndexIndicator(highPriceIndicator, barCount, true)
                : null;
    }

    /**
     * 默认构造方法，{@code highPriceIndicator} = {@link HighPriceIndicator}。
     *
     * @param series   K 线序列
     * @param barCount 计算周期
     */
    public AroonUpIndicator(BarSeries series, int barCount) {
        this(new HighPriceIndicator(series), barCount);
    }

    @Override
    protected Num calculate(int index) {
        if (getBarSeries().getBar(index).getHighPrice().isNaN())
            return NaN;

        int nbBars;
        if (extremeIndexIndicator != null) {
            int extremeIndex = extremeIndexIndicator.getValue(index);
            nbBars = extremeIndex < 0 ? Math.min(index, barCount) : Math.min(index - extremeIndex, barCount);
        } else {
            int endIndex = Math.max(0, index - barCount);
            nbBars = 0;
            for (int i = index; i > endIndex; i--) {
                if (highPriceIndicator.getValue(i).isEqual(highestHighPriceIndicator.getValue(index))) {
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
        return highestHighPriceIndicator.getCountOfUnstableBars();
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

}
