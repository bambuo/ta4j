/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.keltner;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.helpers.TypicalPriceIndicator;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * Keltner 通道（中间线）指标。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:keltner_channels">
 *      http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:keltner_channels</a>
 */
public class KeltnerChannelMiddleIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final transient EMAIndicator emaIndicator;
    private final int barCount;

    /**
     * 构造方法。
     *
     * @param series      K 线序列
     * @param barCountEMA {@link EMAIndicator} 的 K 线计数
     */
    public KeltnerChannelMiddleIndicator(BarSeries series, int barCountEMA) {
        this(new TypicalPriceIndicator(series), barCountEMA);
    }

    /**
     * 构造方法。
     *
     * @param indicator   输入指标 {@link Indicator}
     * @param barCountEMA {@link EMAIndicator} 的 K 线计数
     */
    public KeltnerChannelMiddleIndicator(Indicator<Num> indicator, int barCountEMA) {
        this(indicator, barCountEMA, new EMAIndicator(indicator, barCountEMA));
    }

    private KeltnerChannelMiddleIndicator(Indicator<Num> indicator, int barCountEMA, EMAIndicator emaIndicator) {
        super(emaIndicator);
        this.indicator = indicator;
        this.barCount = barCountEMA;
        this.emaIndicator = emaIndicator;
    }

    @Override
    protected Num calculate(int index) {
        Num average = emaIndicator.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }
        return average;
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + getBarCount();
    }

    /**
     * @return {@code true}，因为 EMA 保留了完整的历史状态。
     * @since 0.27.1
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    /** @return {@link #emaIndicator} 的 K 线数量 */
    public int getBarCount() {
        return barCount;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + getBarCount();
    }
}
