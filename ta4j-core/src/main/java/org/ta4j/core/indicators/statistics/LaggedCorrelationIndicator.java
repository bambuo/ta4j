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
 * 具有滚动滞后意识的互相关指标
 *
 * <p>
 * 该指标采用皮尔逊相关性分析方法来处理相关样本，其中第一个指标相对于第二个指标会偏移 {@code lag} 根 K 线。 “Positive
 * lag”意味着第一个指标领先于第二个指标，因此样本会比较 {@code first[t - lag]} 与 {@code second[t]}。
 * 负滞后意味着第一个指标在第二个指标之后出现。
 * 计算内容从当前索引开始，不会超过该索引；负延迟会将第二序列的最新样本向后移动足够长的时间，以确保双方数据都具有历史意义。 绝对值大于或等于
 * {@code barCount} 的滞后现象是有效的；它们比较不重叠的窗口，并且在指标稳定之前需要更多的历史数据。
 * </p>
 *
 * @since 0.22.7
 */
public class LaggedCorrelationIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> first;
    private final Indicator<Num> second;
    private final int barCount;
    private final int lag;

    /**
     * 构造方法。
     *
     * @param first    第一个数字指标
     * @param second   第二个数字指标
     * @param barCount 滚动窗口长度必须至少为 2
     * @param lag      那些使得第一个指标领先于（{@code > 0}）或落后于（{@code < 0}）第二个指标的 K 线
     * @throws IllegalArgumentException 如果
     *                                  {@code barCount < 2}，绝对滞后时间过长，无法安全进行索引，或者指标使用不同的序列
     * @throws NullPointerException     如果指标为 null
     * @since 0.22.7
     */
    public LaggedCorrelationIndicator(Indicator<Num> first, Indicator<Num> second, int barCount, int lag) {
        super(first, second);
        IndicatorUtils.requireSameSeries(first, second);
        this.first = first;
        this.second = second;
        this.barCount = CorrelationWindowSupport.validateBarCount(barCount);
        this.lag = CorrelationWindowSupport.validateLag(lag, this.barCount);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        CorrelationWindowSupport.NumericWindow window = CorrelationWindowSupport.laggedWindow(first, second, index,
                barCount, lag);
        if (window == null) {
            return NaN.NaN;
        }
        return CorrelationWindowSupport.pearson(getBarSeries().numFactory(), window);
    }

    @Override
    public int getCountOfUnstableBars() {
        return CorrelationWindowSupport.laggedUnstableBars(barCount, lag, first, second);
    }
}
