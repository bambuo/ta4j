/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 标准误差指标。
 */
public class StandardErrorIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int barCount;
    private final SampleType sampleType;
    private final transient StandardDeviationIndicator sdev;

    /**
     * 构造方法使用 {@link SampleType#POPULATION} 以实现向后兼容性。
     *
     * @param indicator 指标
     * @param barCount  计算周期
     */
    public StandardErrorIndicator(Indicator<Num> indicator, int barCount) {
        this(indicator, barCount, SampleType.POPULATION);
    }

    /**
     * 构造方法。
     *
     * @param indicator  指标
     * @param barCount   计算周期
     * @param sampleType 样本/总体方差选择
     * @since 0.22.4
     */
    public StandardErrorIndicator(Indicator<Num> indicator, int barCount, SampleType sampleType) {
        super(indicator);
        this.indicator = Objects.requireNonNull(indicator, "indicator must not be null");
        this.barCount = Math.max(barCount, 1);
        this.sampleType = Objects.requireNonNull(sampleType, "sampleType must not be null");
        this.sdev = this.sampleType.isSample() ? StandardDeviationIndicator.ofSample(indicator, this.barCount)
                : StandardDeviationIndicator.ofPopulation(indicator, this.barCount);
    }

    /**
     * 使用样本标准差创建一个指标。
     *
     * @param indicator 指标
     * @param barCount  计算周期
     * @return 一个样本-标准误差指标
     * @since 0.22.4
     */
    public static StandardErrorIndicator ofSample(Indicator<Num> indicator, int barCount) {
        return new StandardErrorIndicator(indicator, barCount, SampleType.SAMPLE);
    }

    /**
     * 使用总体标准差创建指标。
     *
     * @param indicator 指标
     * @param barCount  计算周期
     * @return 总体标准误差指标
     * @since 0.22.4
     */
    public static StandardErrorIndicator ofPopulation(Indicator<Num> indicator, int barCount) {
        return new StandardErrorIndicator(indicator, barCount, SampleType.POPULATION);
    }

    @Override
    protected Num calculate(int index) {
        // CachedIndicator 服务通过 calculate(0) 以读取值来驱逐指数
        // 锁定到第一个保留的 K 线；同时锁定有效的结束索引，以确保观察计数永远不会变为零或负数。
        final int endIndex = Math.max(index, getBarSeries().getBeginIndex());
        final int startIndex = Math.max(Math.max(0, getBarSeries().getBeginIndex()), endIndex - this.barCount + 1);
        final int numberOfObservations = endIndex - startIndex + 1;
        return sdev.getValue(index).dividedBy(getBarSeries().numFactory().numOf(numberOfObservations).sqrt());
    }

    @Override
    public int getCountOfUnstableBars() {
        return sdev.getCountOfUnstableBars();
    }
}
