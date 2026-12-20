/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.RunningTotalIndicator;
import org.ta4j.core.num.Num;

/**
 * 简单移动平均线（SMA）指标。
 *
 * @see <a href=
 *      "https://www.investopedia.com/terms/s/sma.asp">https://www.investopedia.com/terms/s/sma.asp</a>
 */
public class SMAIndicator extends CachedIndicator<Num> {

    private final int barCount;
    private final Indicator<Num> indicator;
    private final transient RunningTotalIndicator previousSum;

    /**
     * 构造方法。
     *
     * @param indicator 输入指标 {@link Indicator}
     * @param barCount  计算周期
     */
    public SMAIndicator(Indicator<Num> indicator, int barCount) {
        this(indicator, barCount, new RunningTotalIndicator(indicator, barCount));
    }

    private SMAIndicator(Indicator<Num> indicator, int barCount, RunningTotalIndicator previousSum) {
        super(previousSum);
        this.previousSum = previousSum;
        this.indicator = indicator;
        this.barCount = barCount;
    }

    @Override
    protected Num calculate(int index) {
        // 分母必须完全匹配 RunningTotalIndicator 的窗口：
        // 在 beginIndex 系列限制下，读数持续到第一个剩余的 K 线，在 beginIndex 窗口处，窗口被固定在 beginIndex 位置。
        final int beginIndex = getBarSeries().getBeginIndex();
        final int firstInWindow = index < beginIndex ? Math.max(0, index - barCount + 1)
                : Math.max(Math.max(0, beginIndex), index - barCount + 1);
        final int realBarCount = index - firstInWindow + 1;
        final var sum = partialSum(index);
        return sum.dividedBy(getBarSeries().numFactory().numOf(realBarCount));
    }

    private Num partialSum(int index) {
        return this.previousSum.getValue(index);
    }

    /** @return {@link #barCount} */
    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + barCount - 1;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

}
