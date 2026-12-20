/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import java.util.function.Function;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 数字指标。
 *
 * <p>
 * 返回一根 K 线的 {@link Num}。
 *
 * <p>
 * <b>提示：建议使用</b>，而使用 {@code NumIndicator} 和 {@link #action}
 * 则主要用于复杂函数，不适用于简单的获取函数。对于简单的获取函数，使用相应的指标可能更为合适，因为这样更易于阅读且能更好地处理复杂性（例如，要获取收盘价，直接使用
 * {@code ClosePriceIndicator} 而不是 {@code NumIndicator}）。
 */
public class NumIndicator extends CachedIndicator<Num> {

    /** 在 K 线上计算或确定数值的操作。 */
    private final Function<Bar, Num> action;

    /**
     * 构造方法。
     *
     * @param barSeries K 线序列
     * @param action    计算或确定 K 线上的数值的操作
     */
    public NumIndicator(BarSeries barSeries, Function<Bar, Num> action) {
        super(barSeries);
        this.action = action;
    }

    @Override
    protected Num calculate(int index) {
        Bar bar = getBarSeries().getBar(index);
        return this.action.apply(bar);
    }

    /** @return {@code 0} */
    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }
}
