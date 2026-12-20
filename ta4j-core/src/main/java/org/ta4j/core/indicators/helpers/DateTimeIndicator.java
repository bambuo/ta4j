/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import java.time.Instant;
import java.util.function.Function;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;

/**
 * DateTime 指标。
 *
 * <p>
 * 返回一根 K 线的 {@link Instant}。
 */
public class DateTimeIndicator extends CachedIndicator<Instant> {

    private final Function<Bar, Instant> action;

    /**
     * 构造方法用于返回 {@link Bar#getBeginTime()} 的 K 线。
     *
     * @param barSeries K 线序列
     */
    public DateTimeIndicator(BarSeries barSeries) {
        this(barSeries, Bar::getBeginTime);
    }

    /**
     * 构造方法。
     *
     * @param barSeries K 线序列
     * @param action    该操作
     */
    public DateTimeIndicator(BarSeries barSeries, Function<Bar, Instant> action) {
        super(barSeries);
        this.action = action;
    }

    @Override
    protected Instant calculate(int index) {
        Bar bar = getBarSeries().getBar(index);
        return this.action.apply(bar);
    }

    /** @return {@code 0} */
    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }
}
