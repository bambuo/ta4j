/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import java.util.Arrays;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.helpers.TRIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * RandomWalkIndexHighIndicator.
 *
 * @see <a href=
 *      "http://https://rtmath.net/helpFinAnalysis/html/934563a8-9171-42d2-8444-486691234b1d.html">公式来源</a>
 */
public class RWIHighIndicator extends CachedIndicator<Num> {

    /**
     * 最大的可接受 {@code barCount}。该指标会为每个回顾长度缓存一个 ATR 值，因此其内存和每 K 线的工作量与
     * {@code barCount} 呈线性增长；上限值可以防止描述符提供的值分配出数百万个辅助指标。
     */
    static final int MAX_BAR_COUNT = 1_000;

    private final int barCount;
    private final transient ATRIndicator[] atrIndicators;
    private final transient Num[] sqrtValues;

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 时间周期，最多为 1,000
     * @throws IllegalArgumentException 如果 {@code barCount} 超过 1,000
     */
    public RWIHighIndicator(BarSeries series, int barCount) {
        int helperCount = helperCount(barCount);
        ATRIndicator[] averages = new ATRIndicator[helperCount];
        TRIndicator trueRange = barCount >= 2 ? new TRIndicator(series) : null;
        for (int n = 2; n <= barCount; n++) {
            averages[n] = new ATRIndicator(trueRange, n);
        }
        super(series, Arrays.copyOfRange(averages, Math.min(2, helperCount), helperCount));
        this.barCount = barCount;
        this.atrIndicators = averages;
        this.sqrtValues = new Num[helperCount];
        for (int n = 2; n <= barCount; n++) {
            sqrtValues[n] = series.numFactory().numOf(n).sqrt();
        }
    }

    private static int helperCount(int barCount) {
        if (barCount > MAX_BAR_COUNT) {
            throw new IllegalArgumentException("barCount must be at most " + MAX_BAR_COUNT);
        }
        return Math.max(0, barCount + 1);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars() || index - barCount + 1 < getBarSeries().getBeginIndex()) {
            return NaN.NaN;
        }

        Num maxRWIH = getBarSeries().numFactory().zero();
        boolean hasDefinedValue = false;
        for (int n = 2; n <= barCount; n++) {
            Num rwiHigh = calcRWIHFor(index, n);
            if (Num.isFinite(rwiHigh)) {
                maxRWIH = hasDefinedValue ? maxRWIH.max(rwiHigh) : rwiHigh;
                hasDefinedValue = true;
            }
        }

        return hasDefinedValue ? maxRWIH : NaN.NaN;
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(0, barCount);
    }

    private Num calcRWIHFor(final int index, final int n) {
        BarSeries series = getBarSeries();
        Num high = series.getBar(index).getHighPrice();
        Num lowN = series.getBar(index + 1 - n).getLowPrice();
        Num atrN = atrIndicators[n].getValue(index);
        Num sqrtN = sqrtValues[n];

        return high.minus(lowN).dividedBy(atrN.multipliedBy(sqrtN));
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

}
