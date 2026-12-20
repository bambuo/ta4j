/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.adx;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.averages.MMAIndicator;
import org.ta4j.core.num.Num;

/**
 * -DI 指标。
 *
 * <p>
 * 方向性移动系统的一部分
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:average_directional_index_adx">
 *      http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:average_directional_index_adx</a>
 * @see <a href=
 *      "https://www.investopedia.com/terms/a/adx.asp">https://www.investopedia.com/terms/a/adx.asp</a>
 */
public class MinusDIIndicator extends CachedIndicator<Num> {

    private final int barCount;
    private final transient ATRIndicator atrIndicator;
    private final transient MinusDMIndicator minusDMIndicator;
    private final transient MMAIndicator avgMinusDMIndicator;

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount {@link #atrIndicator} 和 {@link #avgMinusDMIndicator} 的 K 线计数
     */
    public MinusDIIndicator(BarSeries series, int barCount) {
        this(barCount, new MinusDMIndicator(series), new ATRIndicator(series, barCount));
    }

    private MinusDIIndicator(int barCount, MinusDMIndicator minusDMIndicator, ATRIndicator atrIndicator) {
        this(barCount, minusDMIndicator, atrIndicator, new MMAIndicator(minusDMIndicator, barCount));
    }

    private MinusDIIndicator(int barCount, MinusDMIndicator minusDMIndicator, ATRIndicator atrIndicator,
            MMAIndicator avgMinusDMIndicator) {
        super(atrIndicator, avgMinusDMIndicator);
        this.barCount = barCount;
        this.atrIndicator = atrIndicator;
        this.minusDMIndicator = minusDMIndicator;
        this.avgMinusDMIndicator = avgMinusDMIndicator;
    }

    @Override
    protected Num calculate(int index) {
        Num atrIndicatorValue = atrIndicator.getValue(index);
        Num averageDirectionalMovement = avgMinusDMIndicator.getValue(index);
        if (atrIndicatorValue.equals(getBarSeries().numFactory().zero())) {
            return getBarSeries().numFactory().zero();
        }

        return averageDirectionalMovement.dividedBy(atrIndicatorValue)
                .multipliedBy(getBarSeries().numFactory().hundred());
    }

    @Override
    public int getCountOfUnstableBars() {
        int dmUnstableBars = minusDMIndicator.getCountOfUnstableBars() + avgMinusDMIndicator.getCountOfUnstableBars();
        return Math.max(atrIndicator.getCountOfUnstableBars(), dmUnstableBars);
    }

    /**
     * @return {@code true}，因为 Wilder 平均法保留了完整历史状态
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
