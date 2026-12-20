/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.aggregator;

import java.util.List;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;

/**
 * 将 {@link BaseBarSeries} 与另一个 {@link BarAggregator} 进行合并。
 */
public class BaseBarSeriesAggregator implements BarSeriesAggregator {

    private final BarAggregator barAggregator;

    /**
     * 构造方法。
     *
     * @param barAggregator {@link BarAggregator}
     */
    public BaseBarSeriesAggregator(BarAggregator barAggregator) {
        this.barAggregator = barAggregator;
    }

    @Override
    public BarSeries aggregate(BarSeries series, String aggregatedSeriesName) {
        final List<Bar> aggregatedBars = barAggregator.aggregate(series.getBarData());
        return new BaseBarSeriesBuilder().withName(aggregatedSeriesName).withBars(aggregatedBars).build();
    }
}
