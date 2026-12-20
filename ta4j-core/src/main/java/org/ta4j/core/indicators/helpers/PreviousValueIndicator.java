/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 返回某个指标的（n-1）次前的值。
 *
 * 如果前(n-1)个索引中的第一个索引低于 K 线序列中的第一个索引，则返回 {@link NaN#NaN}。
 */
public class PreviousValueIndicator extends CachedIndicator<Num> {

    private final int n;
    private final Indicator<Num> indicator;

    /**
     * 构造方法。
     *
     * @param indicator 用于计算前一值的指标
     */
    public PreviousValueIndicator(Indicator<Num> indicator) {
        this(validatedConfig(indicator, 1));
    }

    /**
     * 构造方法。
     *
     * @param indicator 用于计算前一值的指标
     * @param n         参数定义了前n 个值
     */
    public PreviousValueIndicator(Indicator<Num> indicator, int n) {
        this(validatedConfig(indicator, n));
    }

    private PreviousValueIndicator(Config config) {
        super(config.indicator());
        this.n = config.n();
        this.indicator = config.indicator();
    }

    private static Config validatedConfig(Indicator<Num> indicator, int n) {
        Indicator<Num> validatedIndicator = Objects.requireNonNull(indicator, "indicator must not be null");
        if (n < 1) {
            throw new IllegalArgumentException("n must be positive number, but was: " + n);
        }
        return new Config(validatedIndicator, n);
    }

    @Override
    protected Num calculate(int index) {
        int previousIndex = index - n;
        return previousIndex < getBarSeries().getBeginIndex() ? NaN.NaN : indicator.getValue(previousIndex);
    }

    /** @return {@link #n} */
    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + n;
    }

    @Override
    public String toString() {
        final String nInfo = n == 1 ? "" : "(" + n + ")";
        return getClass().getSimpleName() + nInfo + "[" + this.indicator + "]";
    }

    private record Config(Indicator<Num> indicator, int n) {
    }
}
