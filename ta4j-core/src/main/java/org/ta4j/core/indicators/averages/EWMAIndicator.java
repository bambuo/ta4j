/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import java.util.Objects;
import java.util.ArrayList;
import java.util.List;

import org.ta4j.core.Indicator;
import org.ta4j.core.analysis.frequency.SampleSummary;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 指数加权移动平均线指标，具有明确的衰减因子。
 *
 * <p>
 * 更新时间为 {@code previous * decayFactor + current * (1 - decayFactor)}。
 * 第一个稳定值是通过对配置的预热窗口期间进行简单的移动平均计算来初始化的。
 *
 * @since 0.22.9
 */
public class EWMAIndicator extends AbstractEMAIndicator {

    private final Indicator<Num> indicator;

    /**
     * 构造方法。
     *
     * @param indicator   来源指标
     * @param barCount    用于初始化的观测值数量
     * @param decayFactor {@code (0, 1)} 中的 EWMA 衰减因子
     * @since 0.22.9
     */
    public EWMAIndicator(Indicator<Num> indicator, int barCount, double decayFactor) {
        super(validateIndicator(indicator), validateBarCount(barCount), 1d - validateDecayFactor(decayFactor));
        this.indicator = indicator;
    }

    @Override
    protected Num initialValue(int index, Num current) {
        List<Num> values = new ArrayList<>(getBarCount());
        int startIndex = index - getBarCount() + 1;
        if (startIndex < getBarSeries().getBeginIndex()) {
            // 在有限区间的序列中，种子窗口不再被完全保留。
            // 从不将从已移除的 K 线中获取的平均值映射进来。
            return NaN.NaN;
        }
        for (int i = startIndex; i <= index; i++) {
            Num value = indicator.getValue(i);
            if (!Num.isFinite(value)) {
                return NaN.NaN;
            }
            values.add(value);
        }
        return SampleSummary.fromValues(values.stream(), getBarSeries().numFactory()).mean();
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + getBarCount() - 1;
    }

    private static Indicator<Num> validateIndicator(Indicator<Num> indicator) {
        return Objects.requireNonNull(indicator, "indicator must not be null");
    }

    private static int validateBarCount(int barCount) {
        if (barCount < 1) {
            throw new IllegalArgumentException("barCount must be >= 1");
        }
        return barCount;
    }

    private static double validateDecayFactor(double decayFactor) {
        if (Double.isNaN(decayFactor) || decayFactor <= 0d || decayFactor >= 1d) {
            throw new IllegalArgumentException("decayFactor must be in (0, 1)");
        }
        return decayFactor;
    }
}
