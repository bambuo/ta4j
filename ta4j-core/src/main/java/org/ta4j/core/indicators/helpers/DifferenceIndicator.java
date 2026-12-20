/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 计算当前指标值与之前指标值之间的差值。
 *
 * <pre>
 * Difference = currentValue - previousValue
 * </pre>
 *
 * @since 0.20
 */
public class DifferenceIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;

    /**
     * 构造方法。
     *
     * @param indicator 用于计算差异的指标
     * @since 0.20
     */
    public DifferenceIndicator(Indicator<Num> indicator) {
        super(indicator);
        this.indicator = indicator;
    }

    /**
     * 计算当前值与指标之前的值之间的差值。
     *
     * @param index 当前 K 线索引
     * @return 当前值与之前的值之间的差值，如果索引处于不稳定区间，则使用 NaN
     */
    @Override
    protected Num calculate(int index) {
        if (index - getBarSeries().getBeginIndex() < getCountOfUnstableBars()) {
            return NaN;
        }
        // 获取前一根 K 线的数值
        Num previousValue = indicator.getValue(index - 1);

        // 获取当前 K 线的数值
        Num currentValue = indicator.getValue(index);

        // 计算数值之间的差值
        return currentValue.minus(previousValue);
    }

    /** @return {@code 1} */
    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + 1;
    }
}
