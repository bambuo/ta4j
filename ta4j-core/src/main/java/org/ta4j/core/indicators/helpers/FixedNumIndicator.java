/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import java.math.BigDecimal;

import org.ta4j.core.BarSeries;
import org.ta4j.core.num.Num;

/**
 * 一个固定的 {@code Num} 指标。
 *
 * <p>
 * 为一根 K 线返回固定的 {@link Num} 值。
 */
public class FixedNumIndicator extends FixedIndicator<Num> {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     * @param values 此指标返回的数值
     */
    public FixedNumIndicator(BarSeries series, double... values) {
        super(series);
        for (double value : values) {
            addValue(getBarSeries().numFactory().numOf(value));
        }
    }

    /**
     * 构造方法。
     *
     * @param series K 线序列
     * @param values 此指标返回的数值
     */
    public FixedNumIndicator(BarSeries series, String... values) {
        super(series);
        for (String value : values) {
            addValue(getBarSeries().numFactory().numOf(new BigDecimal(value)));
        }
    }
}
