/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import org.ta4j.core.num.Num;

public interface ExternalIndicatorTest {

    /**
     * 获取外部指标计算器使用的 BarSeries。
     *
     * @return 从外部指标计算器中获取 BarSeries
     * @throws Exception 如果外部计算器抛出异常
     */
    BarSeries getSeries() throws Exception;

    /**
     * 将指标参数发送到外部指标计算器，并返回外部计算出的指标结果。
     *
     * @param params 指标参数
     * @return 从外部指标计算器中获取指标<Num>
     * @throws Exception 如果外部计算器抛出异常
     */
    Indicator<Num> getIndicator(Object... params) throws Exception;

}
