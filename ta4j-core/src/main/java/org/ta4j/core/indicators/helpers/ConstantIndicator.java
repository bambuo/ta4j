/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.AbstractIndicator;

/**
 * 恒定指标。
 *
 * <p>
 * 为一根 K 线返回一个常量值。
 */
public class ConstantIndicator<T> extends AbstractIndicator<T> {

    private final T value;

    /**
     * 构造方法。
     *
     * @param series K 线序列
     * @param t      常量值
     */
    public ConstantIndicator(BarSeries series, T t) {
        super(series);
        this.value = t;
    }

    @Override
    public T getValue(int index) {
        return value;
    }

    /** @return {@code 0} */
    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " Value: " + value;
    }
}
