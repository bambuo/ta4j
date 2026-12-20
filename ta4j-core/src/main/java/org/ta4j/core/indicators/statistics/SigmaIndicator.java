/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.num.Num;

/**
 * Sigma-指标（也称为“z 分数”或“标准分数”）。
 *
 * @see <a href=
 *      "http://www.statisticshowto.com/probability-and-statistics/z-score/">
 *      Statistics How To：标准分数</a>
 */
public class SigmaIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> ref;
    private final int barCount;

    private final SMAIndicator mean;
    private final StandardDeviationIndicator sd;

    /**
     * 构造方法使用 {@link SampleType#POPULATION} 以实现向后兼容性。
     *
     * @param ref      指标
     * @param barCount 计算周期
     */
    public SigmaIndicator(Indicator<Num> ref, int barCount) {
        this(ref, barCount, SampleType.POPULATION);
    }

    /**
     * 构造方法。
     *
     * @param ref        指标
     * @param barCount   计算周期
     * @param sampleType 样本/总体方差选择
     * @since 0.22.4
     */
    public SigmaIndicator(Indicator<Num> ref, int barCount, SampleType sampleType) {
        super(ref);
        this.ref = ref;
        this.barCount = barCount;
        this.mean = new SMAIndicator(ref, barCount);
        this.sd = Objects.requireNonNull(sampleType, "sampleType must not be null").isSample()
                ? StandardDeviationIndicator.ofSample(ref, barCount)
                : StandardDeviationIndicator.ofPopulation(ref, barCount);
    }

    /**
     * 使用样本标准差创建 sigma 指标。
     *
     * @param ref      指标
     * @param barCount 计算周期
     * @return 一个样本 sigma 指标
     * @since 0.22.4
     */
    public static SigmaIndicator ofSample(Indicator<Num> ref, int barCount) {
        return new SigmaIndicator(ref, barCount, SampleType.SAMPLE);
    }

    /**
     * 使用总体标准差创建西格玛指标。
     *
     * @param ref      指标
     * @param barCount 计算周期
     * @return 总体标准差指标
     * @since 0.22.4
     */
    public static SigmaIndicator ofPopulation(Indicator<Num> ref, int barCount) {
        return new SigmaIndicator(ref, barCount, SampleType.POPULATION);
    }

    @Override
    protected Num calculate(int index) {
        // z 分数 = (参考值 - 平均值) / 标准差
        return (ref.getValue(index).minus(mean.getValue(index))).dividedBy(sd.getValue(index));
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(mean.getCountOfUnstableBars(), sd.getCountOfUnstableBars());
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }
}
