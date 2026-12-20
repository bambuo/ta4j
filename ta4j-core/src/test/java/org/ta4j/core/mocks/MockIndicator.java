/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.mocks;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

import java.util.List;

public class MockIndicator implements Indicator<Num> {

    private final int unstableBarsCount;
    private final BarSeries series;
    private final List<Num> values;

    /**
     * 构建具有指定 K 线序列和值的 MockIndicator。默认情况下，不稳定的 K 线数量被设置为零。
     *
     * @param series 与该指标相关的 K 线序列
     * @param values 该指标的数值列表
     */
    public MockIndicator(BarSeries series, List<Num> values) {
        this(series, 0, values);
    }

    /**
     * 构建一个具有指定 K 线序列、不稳定 K 线计数以及数值的 MockIndicator。
     *
     * @param series            与该指标相关的 K 线序列
     * @param unstableBarsCount 该指标中不稳定 K 线的数量
     * @param values            该指标的数值
     */
    public MockIndicator(BarSeries series, int unstableBarsCount, Num... values) {
        this(series, unstableBarsCount, List.of(values));
    }

    /**
     * 构建一个具有指定 K 线序列、不稳定 K 线计数以及数值的 MockIndicator。
     *
     * @param series            与该指标相关的 K 线序列
     * @param unstableBarsCount 该指标中不稳定 K 线的数量
     * @param values            该指标的数值列表
     */
    public MockIndicator(BarSeries series, int unstableBarsCount, List<Num> values) {
        this.unstableBarsCount = unstableBarsCount;
        this.series = series;
        this.values = values;
    }

    /**
     * 返回指标值列表中指定索引处的数值。
     *
     * @param index 要检索的值的位置
     * @return 给定索引处的数值
     */
    @Override
    public Num getValue(int index) {
        return values.get(index);
    }

    /**
     * 返回该指标中不稳定 K 线的数量。通常，不稳定 K 线会被排除在某些计算或分析之外，以确保结果的可靠性和稳定性。
     *
     * @return 不稳定 K 线的计数
     */
    @Override
    public int getCountOfUnstableBars() {
        return unstableBarsCount;
    }

    /**
     * 返回与这个指标相关的 K 线序列。
     *
     * @return K 线序列实例
     */
    @Override
    public BarSeries getBarSeries() {
        return series;
    }
}
