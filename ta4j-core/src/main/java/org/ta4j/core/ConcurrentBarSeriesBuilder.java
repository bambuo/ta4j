/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.util.ArrayList;
import java.util.List;

import org.ta4j.core.bars.TimeBarBuilderFactory;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.NumFactory;

/**
 * {@link ConcurrentBarSeries} 实例的构建器。
 *
 * @since 0.22.2
 */
public class ConcurrentBarSeriesBuilder implements BarSeriesBuilder {

    private static final String UNNAMED_SERIES_NAME = "unnamed_series";

    private List<Bar> bars;
    private String name;
    private boolean maxBarCountConfigured;
    private int maxBarCount;
    private int beginIndex;
    private NumFactory numFactory = DecimalNumFactory.getInstance();
    private BarBuilderFactory barBuilderFactory = new TimeBarBuilderFactory(true);

    /**
     * 为 {@link ConcurrentBarSeries} 创建构建器。
     *
     * @since 0.22.2
     */
    public ConcurrentBarSeriesBuilder() {
        initValues();
    }

    private void initValues() {
        this.bars = new ArrayList<>();
        this.name = UNNAMED_SERIES_NAME;
        this.maxBarCountConfigured = false;
        this.maxBarCount = Integer.MAX_VALUE;
        this.beginIndex = 0;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.2
     * @throws ArithmeticException 如果配置的开始索引和 K 线超过 {@link Integer#MAX_VALUE}
     */
    @Override
    public ConcurrentBarSeries build() {
        int beginIndex = -1;
        int endIndex = -1;
        if (!bars.isEmpty()) {
            beginIndex = this.beginIndex;
            endIndex = Math.addExact(beginIndex, bars.size() - 1);
        }
        // 如果配置了 maxBarCount，则系列必须不受限制，以便进行删除操作。
        boolean effectiveConstrained = !maxBarCountConfigured;
        var series = new ConcurrentBarSeries(name == null ? UNNAMED_SERIES_NAME : name, bars, beginIndex, endIndex,
                beginIndex < 0 ? 0 : beginIndex, effectiveConstrained, numFactory, barBuilderFactory);
        if (maxBarCountConfigured) {
            series.setMaximumBarCount(maxBarCount);
        }
        initValues();
        return series;
    }

    /**
     * @param numFactory {@link NumFactory} 用于支持该系列
     * @return {@code this}
     *
     * @since 0.22.2
     */
    public ConcurrentBarSeriesBuilder withNumFactory(NumFactory numFactory) {
        this.numFactory = numFactory;
        return this;
    }

    /**
     * @param name 系列名称
     * @return {@code this}
     *
     * @since 0.22.2
     */
    public ConcurrentBarSeriesBuilder withName(String name) {
        this.name = name;
        return this;
    }

    /**
     * @param bars 该系列的初始 K 线
     * @return {@code this}
     *
     * @since 0.22.2
     */
    public ConcurrentBarSeriesBuilder withBars(List<Bar> bars) {
        this.bars = new ArrayList<>(bars);
        return this;
    }

    /**
     * 设置传入的第一根 K 线所对应的绝对索引。
     *
     * @param beginIndex 非负第一根 K 线索引
     * @return {@code this}
     * @since 0.22.9
     */
    public ConcurrentBarSeriesBuilder withBeginIndex(int beginIndex) {
        if (beginIndex < 0) {
            throw new IllegalArgumentException("beginIndex must be non-negative");
        }
        this.beginIndex = beginIndex;
        return this;
    }

    /**
     * @param maxBarCount 最大保留 K 线（也可将系列选项设置为修剪/无限制模式）
     * @return {@code this}
     *
     * @since 0.22.2
     */
    public ConcurrentBarSeriesBuilder withMaxBarCount(int maxBarCount) {
        this.maxBarCount = maxBarCount;
        this.maxBarCountConfigured = true;
        return this;
    }

    /**
     * @param barBuilderFactory K 线的构建器工厂。
     * @return {@code this}
     *
     * @since 0.22.2
     */
    public ConcurrentBarSeriesBuilder withBarBuilderFactory(BarBuilderFactory barBuilderFactory) {
        this.barBuilderFactory = barBuilderFactory;
        return this;
    }
}
