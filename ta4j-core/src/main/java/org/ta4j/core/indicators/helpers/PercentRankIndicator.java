/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 百分比等级指标
 *
 * <p>
 * 计算当前值在指定时期的滚动窗口中的百分位数排名。百分位数排名是指窗口中小于当前值的值所占的百分比，取值范围在 0 到 100 之间。
 *
 * <p>
 * 例如，如果当前值超过窗口内数值的 80%，则百分比排名将为 80。
 *
 * <p>
 * 在计算百分比排名时，会忽略窗口中的 NaN 值。
 *
 * <p>
 * <strong>百分比表示法：</strong> 该指标采用百分比刻度表示（0-100）。 该计算通过将比率（0-1）乘以
 * 100，将其转换为百分比（0-100）。 例如，一个比例为 0.8 的数据会转换为 80.0（表示第 80 百分位数）。
 * 这不是乘法总收益率或加性收益率的表示方式，而是一种标准的百分比比例转换。 收益率表示方式不适用于百分位数排名。
 *
 * @see <a href=
 *      "https://www.investopedia.com/terms/p/percentile-rank.asp">Investopedia:
 *      百分位排名</a>
 * @since 0.20
 */
public class PercentRankIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int period;

    /**
     * 构造方法。
     *
     * @param indicator {@link Indicator} 用于计算百分位排名
     * @param period    百分位等级计算所使用的回溯期
     * @throws IllegalArgumentException 如果周期小于 1
     * @since 0.20
     */
    public PercentRankIndicator(Indicator<Num> indicator, int period) {
        this(validatedConfig(indicator, period));
    }

    private PercentRankIndicator(Config config) {
        super(config.indicator());
        this.indicator = config.indicator();
        this.period = config.period();
    }

    private static Config validatedConfig(Indicator<Num> indicator, int period) {
        Indicator<Num> validatedIndicator = Objects.requireNonNull(indicator, "indicator must not be null");
        if (period < 1) {
            throw new IllegalArgumentException("Period must be at least 1");
        }
        return new Config(validatedIndicator, period);
    }

    @Override
    protected Num calculate(int index) {
        Num current = indicator.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }
        if (Num.isNaNOrNull(current)) {
            return NaN;
        }

        int beginIndex = getBarSeries().getBeginIndex();
        // 记录基础指标不稳定时期的数值，避免包含 NaN 值
        int adjustedBeginIndex = beginIndex + indicator.getCountOfUnstableBars();
        int startIndex = Math.max(adjustedBeginIndex, index - period);
        int valid = 0;
        int lessThanCount = 0;
        for (int i = startIndex; i < index; i++) {
            Num candidate = indicator.getValue(i);
            if (Num.isNaNOrNull(candidate)) {
                continue;
            }
            valid++;
            if (candidate.isLessThan(current)) {
                lessThanCount++;
            }
        }
        if (valid == 0) {
            return NaN;
        }
        Num ratio = getBarSeries().numFactory()
                .numOf(lessThanCount)
                .dividedBy(getBarSeries().numFactory().numOf(valid));
        return convertRatioToPercentage(ratio);
    }

    /**
     * 将比率（0-1）转换为百分比（0-100），使用百分比刻度表示。
     *
     * @param ratio 0 到 1 之间的比例值
     * @return 0 到 100 之间的百分比值。
     */
    protected Num convertRatioToPercentage(Num ratio) {
        // 百分比刻度：比率 * 100 例如：0.8 -> 80.0（第 80 百分位）
        return ratio.multipliedBy(getBarSeries().numFactory().hundred());
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + period - 1;
    }

    private record Config(Indicator<Num> indicator, int period) {
    }
}
