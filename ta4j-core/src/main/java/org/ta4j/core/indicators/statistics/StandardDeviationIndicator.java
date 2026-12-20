/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 标准差指标。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:standard_deviation_volatility">
 *      http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:standard_deviation_volatility</a>
 */
public class StandardDeviationIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int barCount;
    private final SampleType sampleType;
    private final transient VarianceIndicator variance;

    /**
     * 构造方法使用 {@link SampleType#POPULATION} 以实现向后兼容性。
     *
     * @param indicator 指标
     * @param barCount  计算周期
     */
    public StandardDeviationIndicator(Indicator<Num> indicator, int barCount) {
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
    public StandardDeviationIndicator(Indicator<Num> indicator, int barCount, SampleType sampleType) {
        super(indicator);
        this.indicator = indicator;
        this.barCount = barCount;
        this.sampleType = Objects.requireNonNull(sampleType, "sampleType must not be null");
        this.variance = this.sampleType.isSample() ? VarianceIndicator.ofSample(indicator, barCount)
                : VarianceIndicator.ofPopulation(indicator, barCount);
    }

    /**
     * 使用样本方差（{@code n - 1} 除数）创建一个指标。
     *
     * @param indicator 指标
     * @param barCount  计算周期
     * @return 样本标准差指标
     * @since 0.22.4
     */
    public static StandardDeviationIndicator ofSample(Indicator<Num> indicator, int barCount) {
        return new StandardDeviationIndicator(indicator, barCount, SampleType.SAMPLE);
    }

    /**
     * 使用总体方差（{@code n} 除数）创建指标。
     *
     * @param indicator 指标
     * @param barCount  计算周期
     * @return a 总体标准差指标
     * @since 0.22.4
     */
    public static StandardDeviationIndicator ofPopulation(Indicator<Num> indicator, int barCount) {
        return new StandardDeviationIndicator(indicator, barCount, SampleType.POPULATION);
    }

    @Override
    protected Num calculate(int index) {
        return variance.getValue(index).sqrt();
    }

    /**
     * @return 滚动窗口中的 K 线数量
     * @since 0.29.1
     */
    public int getBarCount() {
        return barCount;
    }

    @Override
    public int getCountOfUnstableBars() {
        return variance.getCountOfUnstableBars();
    }
}
