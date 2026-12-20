/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 滚动斯皮尔曼等级相关性指标。
 *
 * <p>
 * Spearman
 * 相关性通过用每个滚动窗口中的原始值替换它们对应的排名，然后对这些排名应用皮尔逊相关性来衡量单调关联。相等的数值会得到相同的平均排名，使得并列的样本具有确定性和对称性。
 * </p>
 *
 * @since 0.22.7
 */
public class SpearmanRankCorrelationIndicator extends CachedIndicator<Num> {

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
    public SpearmanRankCorrelationIndicator(Indicator<Num> first, Indicator<Num> second, int barCount) {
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
        Num[] firstRanks = CorrelationWindowSupport.averageRanks(getBarSeries().numFactory(), window.firstValues(),
                window.sampleCount());
        Num[] secondRanks = CorrelationWindowSupport.averageRanks(getBarSeries().numFactory(), window.secondValues(),
                window.sampleCount());
        return CorrelationWindowSupport.pearson(getBarSeries().numFactory(), firstRanks, secondRanks,
                window.sampleCount());
    }

    @Override
    public int getCountOfUnstableBars() {
        return CorrelationWindowSupport.unstableBars(barCount, first, second);
    }
}
