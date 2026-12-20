/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.macd;

import java.util.Objects;

import org.ta4j.core.num.Num;

/**
 * MACD 风格指标的直方图极性模式。
 *
 * @since 0.22.3
 */
public enum MACDHistogramMode {

    /** 直方图的计算公式为 {@code macd - signal}。 */
    MACD_MINUS_SIGNAL,
    /** 直方图的计算公式为 {@code signal - macd}。 */
    SIGNAL_MINUS_MACD;

    /**
     * 计算配置极性的直方图值。
     *
     * @param macdValue   MACD 线值
     * @param signalValue 信号线值
     * @return 直方图值
     * @since 0.22.3
     */
    public Num compute(Num macdValue, Num signalValue) {
        Num validatedMacdValue = Objects.requireNonNull(macdValue, "macdValue must not be null");
        Num validatedSignalValue = Objects.requireNonNull(signalValue, "signalValue must not be null");
        if (this == SIGNAL_MINUS_MACD) {
            return validatedSignalValue.minus(validatedMacdValue);
        }
        return validatedMacdValue.minus(validatedSignalValue);
    }
}
