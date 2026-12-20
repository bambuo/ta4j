/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 位移移动平均线（DMA）指标。
 *
 * 位移移动平均线（DMA）是传统移动平均线的一种变体，其中平均值在时间上向前或向后移动。这种位移使得交易者能够预测未来的价格走势或更有效地分析历史趋势。DMA
 * 并不是一种独立的移动平均线，而是通过一定周期来调整现有的移动平均线（如 SMA 或 EMA）。
 *
 */
public class DMAIndicator extends SMAIndicator {

    private final int barCount;
    private final int displacement;
    private final int unstableBars;

    /**
     * 构造方法。
     *
     * @param indicator    指标
     * @param barCount     简单移动平均线的时间周期
     * @param displacement 简单移动平均线的位移，正或负
     */
    public DMAIndicator(Indicator<Num> indicator, int barCount, int displacement) {
        super(indicator, barCount);
        this.barCount = barCount;
        this.displacement = displacement;
        this.unstableBars = Math.max(0, super.getCountOfUnstableBars() + displacement);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }

        int displacedIndex = index - displacement;
        if (displacedIndex < 0) {
            return super.calculate(0);
        }
        if (displacedIndex >= getBarSeries().getEndIndex()) {
            return super.calculate(getBarSeries().getEndIndex() - 1);
        }

        return super.calculate(displacedIndex);
    }

    @Override
    public int getCountOfUnstableBars() {
        return unstableBars;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }
}
