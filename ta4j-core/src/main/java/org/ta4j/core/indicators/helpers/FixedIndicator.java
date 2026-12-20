/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.AbstractIndicator;

/**
 * 固定的指标。
 *
 * <p>
 * 为某根 K 线返回恒定值。
 *
 * @param <T> 返回常量值的类型（双精度浮点数、布尔值等）
 */
public class FixedIndicator<T> extends AbstractIndicator<T> {

    private final List<T> values = new ArrayList<>();

    /**
     * 构造方法。
     *
     * @param series K 线序列
     * @param values 此指标返回的数值
     */
    @SafeVarargs
    public FixedIndicator(BarSeries series, T... values) {
        super(series);
        this.values.addAll(Arrays.asList(values));
    }

    /**
     * 将 {@code value} 添加到 {@link #values} 中。
     *
     * @param value 要添加的值。
     */
    public void addValue(T value) {
        this.values.add(value);
    }

    @Override
    public T getValue(int index) {
        return values.get(index);
    }

    /** @return {@code 0} */
    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }

}
