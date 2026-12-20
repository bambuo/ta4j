/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 连阳指标。
 *
 * <p>
 * 该指标用于追踪指标值连续上涨或下跌的情况。对于连续上涨的情况，返回正整数（1、2、3 等）；对于连续下跌的情况，返回负整数（-1、-2、-3
 * 等）；如果指标值没有变化，则返回零。在不稳定时期（即第一根 K 线期间），返回 NaN。
 *
 * <p>
 * 当方向改变时，连胜记录会重置。例如，如果指标数值为[10, 11, 12, 11, 10]，那么连胜记录的数值将变为[0, 1, 2, -1, -2]。
 *
 * @since 0.20
 */
public class StreakIndicator extends RecursiveCachedIndicator<Num> {

    private final Indicator<Num> indicator;

    /**
     * 构造方法。
     *
     * @param indicator {@link Indicator} 用于追踪异常波动。
     * @since 0.20
     */
    public StreakIndicator(Indicator<Num> indicator) {
        super(indicator);
        this.indicator = indicator;
    }

    @Override
    protected Num calculate(int index) {
        Num current = indicator.getValue(index);
        // 在不稳定期间返回的 NaN
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }

        int beginIndex = getBarSeries().getBeginIndex();
        if (Num.isNaNOrNull(current)) {
            return NaN;
        }

        if (index <= beginIndex) {
            return getBarSeries().numFactory().zero();
        }
        Num previousPrice = indicator.getValue(index - 1);
        if (Num.isNaNOrNull(previousPrice)) {
            return NaN;
        }

        Num priceChange = current.minus(previousPrice);
        if (priceChange.isZero()) {
            return getBarSeries().numFactory().zero();
        }
        Num previousStreak = getValue(index - 1);
        if (Num.isNaNOrNull(previousStreak)) {
            previousStreak = getBarSeries().numFactory().zero();
        }

        Num one = getBarSeries().numFactory().one();
        if (priceChange.isPositive()) {
            return previousStreak.isPositive() ? previousStreak.plus(one) : one;
        }
        Num negativeOne = one.negate();
        return previousStreak.isNegative() ? previousStreak.minus(one) : negativeOne;
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + 1;
    }

}
