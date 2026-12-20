/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 平滑移动平均线指标。
 *
 * 平滑移动平均线是一种移动平均线，它在较长的时间范围内应用指数平滑法。它的设计目的是通过减少短期波动的影响来强调整体趋势。与指数移动平均线不同，后者更重视最近的价格信息，而平滑移动平均线则均匀分配了旧数据的影响，同时仍应用了一定的平滑处理。
 *
 */
public class SMMAIndicator extends RecursiveCachedIndicator<Num> {

    private final int barCount;
    private final Indicator<Num> indicator;

    /**
     * 构造方法。
     *
     * @param indicator 指标
     * @param barCount  简单移动平均线的时间周期
     */
    public SMMAIndicator(Indicator<Num> indicator, int barCount) {
        super(indicator);

        this.barCount = barCount;
        this.indicator = indicator;
    }

    @Override
    protected Num calculate(int index) {
        while (true) {
            final int beginIndex = getBarSeries().getBeginIndex();
            if (beginIndex < 0) {
                // 空序列：没有可供种子或递归的 K 线。
                return NaN.NaN;
            }
            if (index < beginIndex) {
                // 此处映射的索引编号为 CachedIndicator：使用第一个可用的 K 线值（即保留的递归值或种子值）。
                // calculate(beginIndex) 没有前驱元素，因此无法递归调用。
                return getValue(beginIndex);
            }
            // 在第一个被保留的 K
            // 线上作为种子值：对于完整的序列，这是第一个数据点。在有界序列中，被保留的值会持续存在，因此只有当没有缓存的前一个数值时（例如，当指标更新时），才会达到这个种子值。
            Num value = index == beginIndex ? indicator.getValue(index) : continueChain(index);
            if (getBarSeries().getBeginIndex() == beginIndex) {
                return value;
            }
            // 在计算此值时，头部已经向前移动，因此其前一个或原始数据可能来自现在已被移除的数据。请重新尝试，使用新的头部数据。
        }
    }

    private Num continueChain(int index) {
        // 之前的 SMMA 值
        Num previousSMMA = getValue(index - 1);

        // 当前价格
        Num currentPrice = indicator.getValue(index);

        var numFactory = indicator.getBarSeries().numFactory();

        // SMMA 公式
        return previousSMMA.multipliedBy(numFactory.numOf(barCount - 1))
                .plus(currentPrice)
                .dividedBy(numFactory.numOf(barCount));
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + barCount;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

}
