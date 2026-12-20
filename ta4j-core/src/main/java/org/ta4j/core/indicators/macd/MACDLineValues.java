/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.macd;

import org.ta4j.core.num.Num;

/**
 * 单个指数的 MACD 线值组合。
 *
 * @param macd      MACD 值
 * @param signal    信号线值
 * @param histogram 直方图值
 * @since 0.22.3
 */
public record MACDLineValues(Num macd, Num signal, Num histogram) {
}
