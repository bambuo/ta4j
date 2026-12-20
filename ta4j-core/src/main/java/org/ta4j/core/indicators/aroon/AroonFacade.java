/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.aroon;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.numeric.NumericIndicator;

/**
 * 用于创建两个 Aroon 指标的框架。Aroon Oscillator 也可以根据需求进行创建。
 *
 * <p>
 * 此类会创建轻量级的“流畅”数值指标。这些对象不会被缓存，尽管它们可能会与已缓存的对象进行封装。
 */
public class AroonFacade {

    private final NumericIndicator up;
    private final NumericIndicator down;

    /**
     * 创建 Aroon 接口。
     *
     * @param series   K 线序列
     * @param barCount 用于这些指标的周期数量
     */
    public AroonFacade(BarSeries series, int barCount) {
        this.up = NumericIndicator.of(new AroonUpIndicator(series, barCount));
        this.down = NumericIndicator.of(new AroonDownIndicator(series, barCount));
    }

    /**
     * 一个流畅的 AroonUp 指标。
     *
     * @return 一个围绕缓存的 AroonUpIndicator 的 NumericIndicator
     */
    public NumericIndicator up() {
        return up;
    }

    /**
     * 一个流畅的 AroonDown 指标。
     *
     * @return 一个围绕缓存的 AroonDownIndicator 的 NumericIndicator
     */
    public NumericIndicator down() {
        return down;
    }

    /**
     * 轻量级的流畅 AroonOscillator。
     *
     * @return 一个未缓存的对象，用于计算 AoonUp 和 AroonDown 之间的差值。
     */
    public NumericIndicator oscillator() {
        return up.minus(down);
    }

}
