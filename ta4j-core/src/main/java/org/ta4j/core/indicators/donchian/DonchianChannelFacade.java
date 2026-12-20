/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.donchian;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.numeric.NumericIndicator;

/**
 * 用于创建 3 个 Donchian 通道指标的界面。
 *
 * <p>
 * 这个类会创建轻量级的“流畅”数值指标。这些对象不会被缓存，尽管它们可能会与已缓存的对象进行封装。总体而言，这种处理方式减少了缓存需求，可能还会提升性能。
 *
 * @since 0.22.2
 */
public class DonchianChannelFacade {
    private final NumericIndicator lower;
    private final NumericIndicator upper;
    private final NumericIndicator middle;

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 计算周期
     *
     * @since 0.22.2
     */
    public DonchianChannelFacade(BarSeries series, int barCount) {
        DonchianChannelLowerIndicator donchianChannelLowerIndicator = new DonchianChannelLowerIndicator(series,
                barCount);
        DonchianChannelUpperIndicator donchianChannelUpperIndicator = new DonchianChannelUpperIndicator(series,
                barCount);
        this.lower = NumericIndicator.of(donchianChannelLowerIndicator);
        this.upper = NumericIndicator.of(donchianChannelUpperIndicator);
        this.middle = NumericIndicator.of(new DonchianChannelMiddleIndicator(series, barCount,
                donchianChannelLowerIndicator, donchianChannelUpperIndicator));
    }

    /**
     * 一个流畅的 DonchianChannelLower 指标。
     *
     * @return 一个围绕缓存的 DonchianChannelLowerIndicator 的 NumericIndicator
     *
     * @since 0.22.2
     */
    public NumericIndicator lower() {
        return lower;
    }

    /**
     * 一个流畅的 DonchianChannelUpper 指标。
     *
     * @return 一个围绕缓存的 DonchianChannelUpperIndicator 的 NumericIndicator
     *
     * @since 0.22.2
     */
    public NumericIndicator upper() {
        return upper;
    }

    /**
     * 一个流畅的 DonchianChannelMiddle 指标。
     *
     * @return 一个围绕缓存的 DonchianChannelMiddleIndicator 的 NumericIndicator
     *
     * @since 0.22.2
     */
    public NumericIndicator middle() {
        return middle;
    }

}
