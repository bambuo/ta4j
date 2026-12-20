/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.mocks;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.DoubleStream;

import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.num.NumFactory;

/**
 * 如果测试人员没有设置，则生成具有模拟时间或持续时间的 BaseBar 实现。
 */
public class MockBarSeriesBuilder extends BaseBarSeriesBuilder {

    private static final Instant testStartTime = Instant.EPOCH;
    private List<Double> data;
    private boolean defaultData;

    public MockBarSeriesBuilder withNumFactory(final NumFactory numFactory) {
        super.withNumFactory(numFactory);
        return this;
    }

    /**
     * 根据给定的收盘价生成 K 线图
     *
     * @param data 收盘价
     * @return 这个
     */
    public MockBarSeriesBuilder withData(final List<Double> data) {
        this.data = data;
        return this;
    }

    /**
     * 根据给定的收盘价生成 K 线图
     *
     * @param data 收盘价
     * @return 这个
     */
    public MockBarSeriesBuilder withData(final double... data) {
        withData(DoubleStream.of(data).boxed().collect(Collectors.toList()));
        return this;
    }

    private static void doublesToBars(final BarSeries series, final List<Double> data) {
        final var maxBars = data.size() + 1;
        for (int i = 0; i < data.size(); i++) {
            series.barBuilder()
                    .endTime(testStartTime.minus(Duration.ofMinutes(maxBars - i)))
                    .closePrice(data.get(i))
                    .openPrice(0)
                    .volume(0)
                    .amount(0)
                    .trades(0)
                    .add();
        }
    }

    public MockBarSeriesBuilder withDefaultData() {
        this.defaultData = true;
        return this;
    }

    private static void arbitraryBars(final BarSeries series) {
        for (double i = 0d; i < 5000; i++) {
            series.barBuilder()
                    .endTime(testStartTime.minus(Duration.ofMinutes((long) (5001 - i))))
                    .openPrice(i)
                    .closePrice(i + 1)
                    .highPrice(i + 3)
                    .lowPrice(i)
                    .volume(i + 4)
                    .amount(i + 5)
                    .trades((int) (i + 6))
                    .add();
        }
    }

    @Override
    public BaseBarSeries build() {
        withBarBuilderFactory(new MockBarBuilderFactory());

        final var series = super.build();
        if (this.data != null) {
            doublesToBars(series, this.data);
        }
        if (this.defaultData) {
            arbitraryBars(series);
        }
        return series;
    }
}
