/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

@FunctionalInterface
public interface IndicatorFactory<D, I> {

    /**
     * 将参数和数据应用于 IndicatorFactory，并返回指标结果。
     *
     * @param data   构建指标所需的源数据。
     * @param params 指标参数
     * @return 应用了相关指标的<I>指标
     */
    Indicator<I> getIndicator(D data, Object... params);

}
