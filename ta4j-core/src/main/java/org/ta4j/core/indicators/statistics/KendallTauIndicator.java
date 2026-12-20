/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 滚动 Kendall tau-b 相关性指标。
 *
 * <p>
 * 肯德尔τα-β通过比较滚动窗口中的每对观测值来评估顺序关联度。一致的观测值会增加得分，不一致的观测值会减少得分，而两边均为一致的观测值则包含在分母修正中。两边均为一致的观测值不会增加关联度。
 * </p>
 *
 * @since 0.22.7
 */
public class KendallTauIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> first;
    private final Indicator<Num> second;
    private final int barCount;

    /**
     * 构造方法。
     *
     * @param first    第一个数字指标
     * @param second   第二个数字指标
     * @param barCount 滚动窗口长度必须至少为 2
     * @throws IllegalArgumentException 如果 {@code barCount < 2} 或指标使用不同的序列
     * @throws NullPointerException     如果指标为 null
     * @since 0.22.7
     */
    public KendallTauIndicator(Indicator<Num> first, Indicator<Num> second, int barCount) {
        super(first, second);
        IndicatorUtils.requireSameSeries(first, second);
        this.first = first;
        this.second = second;
        this.barCount = CorrelationWindowSupport.validateBarCount(barCount);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        CorrelationWindowSupport.NumericWindow window = CorrelationWindowSupport.pairedWindow(first, second, index,
                barCount);
        if (window == null) {
            return NaN.NaN;
        }

        long concordant = 0L;
        long discordant = 0L;
        long firstTies = 0L;
        long secondTies = 0L;
        for (int i = 0; i < window.sampleCount() - 1; i++) {
            for (int j = i + 1; j < window.sampleCount(); j++) {
                int firstComparison = window.firstValues()[i].compareTo(window.firstValues()[j]);
                int secondComparison = window.secondValues()[i].compareTo(window.secondValues()[j]);
                if (firstComparison == 0 && secondComparison == 0) {
                    continue;
                }
                if (firstComparison == 0) {
                    firstTies++;
                } else if (secondComparison == 0) {
                    secondTies++;
                } else if (firstComparison == secondComparison) {
                    concordant++;
                } else {
                    discordant++;
                }
            }
        }

        NumFactory numFactory = getBarSeries().numFactory();
        Num numerator = numFactory.numOf(concordant).minus(numFactory.numOf(discordant));
        Num firstDenominator = numFactory.numOf(concordant)
                .plus(numFactory.numOf(discordant))
                .plus(numFactory.numOf(firstTies));
        Num secondDenominator = numFactory.numOf(concordant)
                .plus(numFactory.numOf(discordant))
                .plus(numFactory.numOf(secondTies));
        Num denominatorSquared = firstDenominator.multipliedBy(secondDenominator);
        if (!Num.isFinite(denominatorSquared) || !denominatorSquared.isPositive()) {
            return NaN.NaN;
        }
        Num denominator = denominatorSquared.sqrt();
        if (!Num.isFinite(denominator) || denominator.isZero()) {
            return NaN.NaN;
        }
        Num result = numerator.dividedBy(denominator);
        return Num.isFinite(result) ? result : NaN.NaN;
    }

    @Override
    public int getCountOfUnstableBars() {
        return CorrelationWindowSupport.unstableBars(barCount, first, second);
    }
}
