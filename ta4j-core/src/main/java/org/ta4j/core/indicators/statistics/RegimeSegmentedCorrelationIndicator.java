/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.indicators.helpers.BooleanTransformIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 根据布尔条件筛选的样本，计算滚动皮尔森相关系数。
 *
 * <p>
 * 只有那些在指定的指标状态下返回 {@code true} 的 K 线，才会对相关性贡献样本。 所有非有限数值的活动 K
 * 线将被忽略；当剩余的活动样本少于两个，或者皮尔逊相关性无法定义时，指标将返回 {@code NaN}。
 * 当需要分别评估同一信号对在趋势、区间、波动率或任何自定义状态中的表现时，这一点非常有用。
 * 数值制度可以转换为布尔制度，{@link BooleanTransformIndicator} 为转换条件。
 * </p>
 *
 * @since 0.22.7
 */
public class RegimeSegmentedCorrelationIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> first;
    private final Indicator<Num> second;
    private final Indicator<Boolean> regime;
    private final int barCount;

    /**
     * 构造方法。
     *
     * @param first    第一个数字指标
     * @param second   第二个数字指标
     * @param regime   布尔模式选择器；仅使用 {@code true} 根 K 线
     * @param barCount 滚动窗口长度必须至少为 2
     * @throws IllegalArgumentException 如果 {@code barCount < 2} 或指标使用不同的序列
     * @throws NullPointerException     如果指标为 null
     * @since 0.22.7
     */
    public RegimeSegmentedCorrelationIndicator(Indicator<Num> first, Indicator<Num> second, Indicator<Boolean> regime,
            int barCount) {
        super(first, second, regime);
        IndicatorUtils.requireSameSeries(first, second, regime);
        this.first = first;
        this.second = second;
        this.regime = regime;
        this.barCount = CorrelationWindowSupport.validateBarCount(barCount);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        CorrelationWindowSupport.NumericWindow activeValues = CorrelationWindowSupport.activeRegimeWindow(first, second,
                regime, index, barCount);
        if (activeValues == null || activeValues.sampleCount() < 2) {
            return NaN.NaN;
        }
        return CorrelationWindowSupport.pearson(getBarSeries().numFactory(), activeValues);
    }

    @Override
    public int getCountOfUnstableBars() {
        return CorrelationWindowSupport.unstableBars(barCount, first, second, regime);
    }
}
