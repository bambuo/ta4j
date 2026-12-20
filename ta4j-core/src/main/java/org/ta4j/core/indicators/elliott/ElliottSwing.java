/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.Objects;

import org.ta4j.core.num.Num;

/**
 * 在两个转折点之间，单个艾略特波浪的不可变表示。
 *
 * <p>
 * 摆动是由 {@link ElliottSwingIndicator}
 * 产生的，是波浪计数、阶段分类和情景生成的基础。在需要分析从转折点到下一个转折点的运动，或在图表上标注摆动时，可以使用此记录。
 *
 * @since 0.22.0
 */
public record ElliottSwing(int fromIndex, int toIndex, Num fromPrice, Num toPrice, ElliottDegree degree) {

    public ElliottSwing {
        if (fromIndex < 0 || toIndex < 0) {
            throw new IllegalArgumentException("Swing indices must be non-negative");
        }
        if (fromIndex == toIndex) {
            throw new IllegalArgumentException("Swing indices must be different");
        }
        Objects.requireNonNull(fromPrice, "fromPrice");
        Objects.requireNonNull(toPrice, "toPrice");
        Objects.requireNonNull(degree, "degree");
    }

    /**
     * @return 如果波动从起始枢轴开始向结束枢轴上升，则 {@code true}
     * @since 0.22.0
     */
    public boolean isRising() {
        return !toPrice.isLessThan(fromPrice);
    }

    /**
     * @return 两个 pivots 之间的绝对价格位移。
     * @since 0.22.0
     */
    public Num amplitude() {
        return toPrice.minus(fromPrice).abs();
    }

    /**
     * @return 被波段覆盖的 K 线数量
     * @since 0.22.0
     */
    public int length() {
        return Math.abs(toIndex - fromIndex);
    }
}
