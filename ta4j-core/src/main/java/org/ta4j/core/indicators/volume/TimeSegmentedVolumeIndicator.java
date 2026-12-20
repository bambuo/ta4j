/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.volume;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.DifferenceIndicator;
import org.ta4j.core.indicators.helpers.RunningTotalIndicator;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.Num;

/**
 * 时间分段成交量指标。
 *
 * 这个类计算时间分段成交量（TSV）。TSV 是一个基于成交量的指标，它根据给定时间周期内每个时期（或“分段”）的价格变化和成交量来衡量证券的供需情况。
 *
 * 该计算涉及将每个时段的成交量与收盘价与开盘价之间的差值相乘，然后汇总给定时间段内的这些乘积。
 *
 * @see <a href="https://www.investopedia.com/terms/t/tsv.asp">Time Segmented
 *      成交量（TSV）</a>
 */
public class TimeSegmentedVolumeIndicator extends CachedIndicator<Num> {
    private final DifferenceIndicator closePriceDifference;
    private final transient RunningTotalIndicator total;
    private final int barCount;

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 计算周期
     */
    public TimeSegmentedVolumeIndicator(BarSeries series, int barCount) {
        super(series);

        this.closePriceDifference = new DifferenceIndicator(new ClosePriceIndicator(series));
        this.barCount = barCount;
        this.total = new RunningTotalIndicator(new CachedIndicator<Num>(series) {
            @Override
            protected Num calculate(int index) {
                return closePriceDifference.getValue(index).multipliedBy(getBarSeries().getBar(index).getVolume());
            }

            @Override
            public int getCountOfUnstableBars() {
                return closePriceDifference.getCountOfUnstableBars();
            }
        }, barCount);
    }

    @Override
    protected Num calculate(int index) {
        // 如果索引小于所需的不稳定 K 线数，则返回 NaN
        if (index < this.getCountOfUnstableBars()) {
            return NaN;
        }

        Num tsv = getBarSeries().numFactory().zero();

        // 计算给定时期的 TSV 数据
        int startIndex = Math.max(0, index - barCount + 1);
        if (barCount > 1 && startIndex >= getBarSeries().getBeginIndex()
                && (!(getBarSeries().numFactory().zero() instanceof DecimalNum decimal)
                        || decimal.getMathContext().getPrecision() >= 16)) {
            return total.getValue(index);
        }
        for (int i = startIndex; i <= index; i++) {
            Num closePriceDifferenceValue = closePriceDifference.getValue(i);
            Num currentVolume = getBarSeries().getBar(i).getVolume();

            tsv = tsv.plus(closePriceDifferenceValue.multipliedBy(currentVolume));
        }

        return tsv;
    }

    @Override
    public int getCountOfUnstableBars() {
        return closePriceDifference.getCountOfUnstableBars() + barCount - 1;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }
}
