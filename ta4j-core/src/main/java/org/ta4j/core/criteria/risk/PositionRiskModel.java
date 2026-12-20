/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.risk;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.num.Num;

/**
 * 计算一个持仓的初始风险金额。
 *
 * <p>
 * 实现应该返回一个表示每笔交易风险的正数金额（例如，距离初始止损点乘以持仓规模）。该值用于将盈亏转换为R 倍数。
 *
 * @since 0.22.3
 */
@FunctionalInterface
public interface PositionRiskModel {

    /**
     * 计算给定持仓的初始风险金额。
     *
     * @param series   价格序列
     * @param position 待评估的持仓
     * @return 风险金额，预期为正。
     */
    Num risk(BarSeries series, Position position);
}
