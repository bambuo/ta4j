/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.bars.TimeBarBuilderFactory;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.NumFactory;

/**
 * 一个用于建造新的 {@link BaseBarSeries} 的建造者。
 */
public class BaseBarSeriesBuilder implements BarSeriesBuilder {

    /** 未命名的 K 线序列的 {@link #name}。 */
    private static final String UNNAMED_SERIES_NAME = "unnamed_series";

    private List<Bar> bars;
    private String name;
    private boolean constrained;
    private int maxBarCount;
    private int beginIndex;
    private boolean isNumFactoryAssigned = false;
    private NumFactory numFactory = DecimalNumFactory.getInstance();
    private BarBuilderFactory barBuilderFactory = new TimeBarBuilderFactory();

    /** 构造方法用于构建 {@code BaseBarSeries}。 */
    public BaseBarSeriesBuilder() {
        initValues();
    }

    private void initValues() {
        this.bars = new ArrayList<>();
        this.name = "unnamed_series";
        this.constrained = false;
        this.maxBarCount = Integer.MAX_VALUE;
        this.beginIndex = 0;
    }

    /**
     * {@inheritDoc}
     *
     * @throws ArithmeticException 如果配置的开始索引和 K 线超过 {@link Integer#MAX_VALUE}
     */
    @Override
    public BaseBarSeries build() {
        int beginIndex = -1;
        int endIndex = -1;
        if (!bars.isEmpty()) {
            beginIndex = this.beginIndex;
            endIndex = Math.addExact(beginIndex, bars.size() - 1);

            if (!isNumFactoryAssigned) {
                // 使用从 K 线派生的 numFactory，而不是默认的 numFactory
                numFactory = bars.getFirst().numFactory();
            }

            // 检查每根 K 线是否具有与系列 numFactory 相同的 numFactory 值。
            for (var bar : bars) {
                if (bar.getClosePrice() != null) {
                    if (!numFactory.produces(bar.getClosePrice())) {
                        throw new IllegalArgumentException(
                                String.format("Cannot add Bar with data type: %s to series with datatype: %s",
                                        bar.getClosePrice().getClass(), this.numFactory.one().getClass()));
                    }
                }
            }

        }

        var series = new BaseBarSeries(name == null ? UNNAMED_SERIES_NAME : name, bars, beginIndex, endIndex,
                beginIndex < 0 ? 0 : beginIndex, constrained, numFactory, barBuilderFactory);
        series.setMaximumBarCount(maxBarCount);
        initValues(); // 重新初始化下一系列的值。
        return series;
    }

    /**
     * @param constrained 设置
     * @return {@code this}
     *
     * @deprecated 受限模式是从最大 K 线数配置中派生出来的，而不是直接设置的。建议通过 {@link #withMaxBarCount(int)}
     *             配置限制参数（或省略该参数以实现默认的受限行为）。
     */
    @Deprecated(since = "0.22.2")
    public BaseBarSeriesBuilder setConstrained(boolean constrained) {
        this.constrained = constrained;
        return this;
    }

    /**
     * @param numFactory 设置 {@link BaseBarSeries#numFactory()}（默认情况下，使用从
     *                   {@link #bars} 派生出的 {@link DecimalNumFactory} 或
     *                   {@code numFactory}）
     * @return {@code this}
     */
    public BaseBarSeriesBuilder withNumFactory(NumFactory numFactory) {
        if (numFactory != null) {
            // 用户已明确分配了一个 numFactory
            isNumFactoryAssigned = true;
        }
        this.numFactory = numFactory;
        return this;
    }

    /**
     * @param name 设置 {@link BaseBarSeries#getName()}
     * @return {@code this}
     */
    public BaseBarSeriesBuilder withName(String name) {
        this.name = name;
        return this;
    }

    /**
     * @param bars 要设置 {@link BaseBarSeries#getBarData()}；如果 {@link #numFactory} 没有由
     *             {@link #withNumFactory(NumFactory)} 赋值，那么 {@link #numFactory}
     *             将默认为 {@code bars} 的 {@code numFactory}。
     * @return {@code this}
     */
    public BaseBarSeriesBuilder withBars(List<Bar> bars) {
        this.bars = new ArrayList<>(Objects.requireNonNull(bars, "bars must not be null"));
        return this;
    }

    /**
     * 设置传入的第一根 K 线所对应的绝对索引。
     *
     * @param beginIndex 非负第一根 K 线索引
     * @return {@code this}
     * @since 0.22.9
     */
    public BaseBarSeriesBuilder withBeginIndex(int beginIndex) {
        if (beginIndex < 0) {
            throw new IllegalArgumentException("beginIndex must be non-negative");
        }
        this.beginIndex = beginIndex;
        return this;
    }

    /**
     * @param maxBarCount 设置 {@link BaseBarSeries#getMaximumBarCount()}
     * @return {@code this}
     */
    public BaseBarSeriesBuilder withMaxBarCount(int maxBarCount) {
        this.maxBarCount = maxBarCount;
        return this;
    }

    /**
     * @param barBuilderFactory 用于构建与系列具有相同数据类型的 K 线（默认情况下，使用
     *                          {@link TimeBarBuilderFactory}）。
     *
     * @return {@code this}
     */
    public BaseBarSeriesBuilder withBarBuilderFactory(final BarBuilderFactory barBuilderFactory) {
        this.barBuilderFactory = barBuilderFactory;
        return this;
    }

}
