/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.aggregator;

import org.ta4j.core.BarSeries;

/**
 * 将 {@link BarSeries} 中的内容汇总到另一个条目中。
 */
public interface BarSeriesAggregator {

    /**
     * 将 {@code series} 中的内容汇总到另一个条目中。
     *
     * @param series 要聚合的序列
     * @return 汇总序列
     */
    default BarSeries aggregate(BarSeries series) {
        return aggregate(series, series.getName());
    }

    /**
     * 将 {@code series} 中的内容汇总到另一个条目中。
     *
     * @param series               要聚合的序列
     * @param aggregatedSeriesName 聚合序列的名称
     * @return 具有指定名称的汇总序列
     */
    BarSeries aggregate(BarSeries series, String aggregatedSeriesName);
}
