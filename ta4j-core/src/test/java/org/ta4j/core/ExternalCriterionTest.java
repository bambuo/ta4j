/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import org.ta4j.core.num.Num;

public interface ExternalCriterionTest {

    /**
     * 获取由外部分析指标计算器使用的 BarSeries。
     *
     * @return 来自外部分析指标计算器的 BarSeries
     * @throws Exception 如果外部计算器抛出异常
     */
    BarSeries getSeries() throws Exception;

    /**
     * 将分析指标参数发送到外部分析指标计算器中，并返回外部计算出的分析指标的最终值。
     *
     * @param params 分析指标参数
     * @return 最终指标值
     * @throws Exception 如果外部计算器抛出异常
     */
    Num getFinalCriterionValue(Object... params) throws Exception;

    /**
     * 获取由外部分析指标计算器使用的交易记录。
     *
     * @return 来自外部分析指标计算器的 TradingRecord
     * @throws Exception 如果外部计算器抛出异常
     */
    TradingRecord getTradingRecord() throws Exception;

}
