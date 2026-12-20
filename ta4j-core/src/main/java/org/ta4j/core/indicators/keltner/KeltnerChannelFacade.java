/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.keltner;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;

/**
 * 用于创建 3 个 Keltner 通道指标的框架。以收盘价的指数移动平均线作为中间通道。
 *
 * <p>
 * 这个类会创建轻量级的“流畅”数值指标。这些对象不会被缓存，尽管它们可能会与已缓存的对象进行封装。总体而言，这种处理方式减少了缓存需求，可能还会提升性能。
 */
public class KeltnerChannelFacade {

    private final NumericIndicator middle;
    private final NumericIndicator upper;
    private final NumericIndicator lower;

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param emaCount {@code EmaIndicator} 的 K 线计数
     * @param atrCount {@code ATRIndicator} 的 K 线计数
     * @param k        {@link #upper} 和 {@link #lower} 通道的乘数
     */
    public KeltnerChannelFacade(BarSeries series, int emaCount, int atrCount, Number k) {
        NumericIndicator price = NumericIndicator.of(new ClosePriceIndicator(series));
        NumericIndicator atr = NumericIndicator.of(new ATRIndicator(series, atrCount));
        this.middle = price.ema(emaCount);
        this.upper = middle.plus(atr.multipliedBy(k));
        this.lower = middle.minus(atr.multipliedBy(k));
    }

    /** @return 通道中轨 */
    public NumericIndicator middle() {
        return middle;
    }

    /** @return 通道上轨 */
    public NumericIndicator upper() {
        return upper;
    }

    /** @return 通道下轨 */
    public NumericIndicator lower() {
        return lower;
    }

}
