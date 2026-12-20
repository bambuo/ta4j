/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.keltner;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * Keltner 通道（下线）指标。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:keltner_channels">
 *      http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:keltner_channels</a>
 */
public class KeltnerChannelLowerIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> keltnerMiddleIndicator;
    private transient Indicator<Num> averageTrueRangeIndicator;
    private final int atrBarCount;
    private final transient int barCount;
    private final Num ratio;

    /**
     * 构造方法。
     *
     * @param middle      {@link #keltnerMiddleIndicator}
     * @param ratio       {@link #ratio}
     * @param barCountATR {@link ATRIndicator} 的 K 线计数
     */
    public KeltnerChannelLowerIndicator(KeltnerChannelMiddleIndicator middle, double ratio, int barCountATR) {
        this(middle, new ATRIndicator(middle.getBarSeries(), barCountATR), ratio);
    }

    /**
     * 构造方法。
     *
     * @param middle {@link #keltnerMiddleIndicator}
     * @param atr    {@link ATRIndicator}
     * @param ratio  {@link #ratio}
     */
    public KeltnerChannelLowerIndicator(KeltnerChannelMiddleIndicator middle, ATRIndicator atr, double ratio) {
        super(middle, atr);

        this.keltnerMiddleIndicator = middle;
        this.averageTrueRangeIndicator = atr;
        this.atrBarCount = atr.getBarCount();
        this.barCount = middle.getBarCount();
        this.ratio = getBarSeries().numFactory().numOf(ratio);
    }

    @Override
    protected Num calculate(int index) {
        Num middle = keltnerMiddleIndicator.getValue(index);
        Num averageTrueRange = getAverageTrueRangeIndicator().getValue(index);
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }
        return middle.minus(ratio.multipliedBy(averageTrueRange));
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(keltnerMiddleIndicator.getCountOfUnstableBars(),
                getAverageTrueRangeIndicator().getCountOfUnstableBars());
    }

    /**
     * @return {@code true}，因为中间值和 ATR 保留了完整的历史状态
     * @since 0.27.1
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    /** @return {@link #keltnerMiddleIndicator} 的 K 线数量 */
    public int getBarCount() {
        return barCount;
    }

    private Indicator<Num> getAverageTrueRangeIndicator() {
        if (averageTrueRangeIndicator == null) {
            averageTrueRangeIndicator = new ATRIndicator(getBarSeries(), atrBarCount);
        }
        return averageTrueRangeIndicator;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + getBarCount();
    }
}
