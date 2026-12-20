/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.num.Num;

/**
 * 计算持仓的初始止盈价。
 * <p>
 * 实现类应根据开仓时的情况确定止盈价，可使用固定百分比、绝对价差或指标给出的阈值。
 * <p>
 * 有关背景知识，请参阅<a href=
 * "https://www.investopedia.com/terms/s/stoporder.asp">触发单</a>。
 *
 * @since 0.22.3
 */
@FunctionalInterface
public interface StopGainPriceModel {

    /**
     * 返回指定持仓的止盈价。
     *
     * @param series   价格序列
     * @param position 待评估的持仓
     * @return 止盈价，无法确定时返回 {@code null}
     * @since 0.22.3
     */
    Num stopPrice(BarSeries series, Position position);
}
