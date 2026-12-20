/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.DoubleNum;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 相关系数指标。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:correlation_coeffici">
 *      http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:correlation_coeffici</a>
 */
public class CorrelationCoefficientIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator1;
    private final Indicator<Num> indicator2;
    private final int barCount;
    private final SampleType sampleType;
    private final transient VarianceIndicator variance1;
    private final transient VarianceIndicator variance2;
    private final transient CovarianceIndicator covariance;

    /**
     * 构造方法使用 {@link SampleType#POPULATION} 以实现向后兼容性。
     *
     * @param indicator1 第一个指标
     * @param indicator2 第二个指标
     * @param barCount   计算周期
     */
    public CorrelationCoefficientIndicator(Indicator<Num> indicator1, Indicator<Num> indicator2, int barCount) {
        this(indicator1, indicator2, barCount, SampleType.POPULATION);
    }

    /**
     * 构造方法。
     *
     * @param indicator1 第一个指标
     * @param indicator2 第二个指标
     * @param barCount   计算周期
     * @param sampleType 样本/总体方差选择
     * @since 0.22.4
     */
    public CorrelationCoefficientIndicator(Indicator<Num> indicator1, Indicator<Num> indicator2, int barCount,
            SampleType sampleType) {
        super(indicator1.getBarSeries(), indicator1, indicator2);
        this.indicator1 = indicator1;
        this.indicator2 = indicator2;
        this.barCount = Math.max(barCount, 1);
        this.sampleType = Objects.requireNonNull(sampleType, "sampleType must not be null");
        this.variance1 = this.sampleType.isSample() ? VarianceIndicator.ofSample(indicator1, this.barCount)
                : VarianceIndicator.ofPopulation(indicator1, this.barCount);
        this.variance2 = this.sampleType.isSample() ? VarianceIndicator.ofSample(indicator2, this.barCount)
                : VarianceIndicator.ofPopulation(indicator2, this.barCount);
        this.covariance = new CovarianceIndicator(indicator1.getBarSeries(), indicator1, indicator2, this.barCount);
    }

    /**
     * 使用样本方差/协方差归一化创建一个指标。
     *
     * @param indicator1 第一个指标
     * @param indicator2 第二个指标
     * @param barCount   计算周期
     * @return 一个样本相关系数指标
     * @since 0.22.4
     */
    public static CorrelationCoefficientIndicator ofSample(Indicator<Num> indicator1, Indicator<Num> indicator2,
            int barCount) {
        return new CorrelationCoefficientIndicator(indicator1, indicator2, barCount, SampleType.SAMPLE);
    }

    /**
     * 通过总体方差/协方差归一化来创建指标。
     *
     * @param indicator1 第一个指标
     * @param indicator2 第二个指标
     * @param barCount   计算周期
     * @return 用于两个窗口的群体相关系数指标
     * @since 0.22.4
     */
    public static CorrelationCoefficientIndicator ofPopulation(Indicator<Num> indicator1, Indicator<Num> indicator2,
            int barCount) {
        return new CorrelationCoefficientIndicator(indicator1, indicator2, barCount, SampleType.POPULATION);
    }

    @Override
    protected Num calculate(int index) {
        try {
            Num cov = covariance.getValue(index);
            if (sampleType.isSample()) {
                final int startIndex = Math.max(Math.max(0, getBarSeries().getBeginIndex()), index - barCount + 1);
                final int numberOfObservations = index - startIndex + 1;
                if (numberOfObservations > 1) {
                    final var numFactory = getBarSeries().numFactory();
                    cov = cov.multipliedBy(numFactory.numOf(numberOfObservations))
                            .dividedBy(numFactory.numOf(numberOfObservations - 1));
                }
            }
            return cov.dividedBy(denominator(variance1.getValue(index), variance2.getValue(index)));
        } catch (ArithmeticException nonTerminating) {
            return NaN.NaN;
        }
    }

    private static Num denominator(Num var1, Num var2) {
        Num product = var1.multipliedBy(var2);
        // 次正规双倍数由于保留的位太少，无法得到精确的根值。
        if (Num.isFinite(product)
                && (!(product instanceof DoubleNum) || Math.abs(product.doubleValue()) >= Double.MIN_NORMAL)) {
            return product.sqrt();
        }
        if (Num.isFinite(var1) && Num.isFinite(var2) && var1.isPositive() && var2.isPositive()) {
            return var1.sqrt().multipliedBy(var2.sqrt());
        }
        return product.sqrt();
    }

    @Override
    public boolean isStable() {
        return super.isStable() && covariance.isStable();
    }

    @Override
    public int getCountOfUnstableBars() {
        int unstableBars = Math.max(variance1.getCountOfUnstableBars(), variance2.getCountOfUnstableBars());
        return Math.max(unstableBars, covariance.getCountOfUnstableBars());
    }
}
