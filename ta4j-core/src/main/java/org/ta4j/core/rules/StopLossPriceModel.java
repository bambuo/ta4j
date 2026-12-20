/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.num.Num;

/**
 * 计算持仓的初始止损价。
 * <p>
 * 实现类应根据开仓时的情况确定止损价，可使用固定百分比、绝对价差或由指标确定的阈值（如 ATR 止损或移动止损）。
 * <p>
 * 有关止损概念的说明，请参阅<a href=
 * "https://www.investopedia.com/terms/s/stop-lossorder.asp">止损单</a>。
 *
 * @since 0.22.3
 */
@FunctionalInterface
public interface StopLossPriceModel {

    /**
     * 返回指定持仓的止损价。
     *
     * @param series   价格序列
     * @param position 待评估的持仓
     * @return 止损价，无法确定时返回 {@code null}
     * @since 0.22.3
     */
    Num stopPrice(BarSeries series, Position position);
}
