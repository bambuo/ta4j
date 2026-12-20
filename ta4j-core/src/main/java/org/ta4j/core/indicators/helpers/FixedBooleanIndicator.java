/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.BarSeries;

/**
 * 一个固定的布尔指标。
 *
 * <p>
 * 为一根 K 线返回固定的 {@link Boolean} 值。
 */
public class FixedBooleanIndicator extends FixedIndicator<Boolean> {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     * @param values 此指标返回的数值
     */
    public FixedBooleanIndicator(BarSeries series, Boolean... values) {
        super(series, values);
    }
}
