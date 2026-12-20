/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.AbstractAnalysisCriterion;
import org.ta4j.core.num.Num;

/**
 * 分析指标，用于确定已平仓头寸中最佳净利润。
 *
 * <p>
 * 分析指标返回了交易记录中发现的最高利润值。
 * </p>
 *
 * @since 0.19
 */
public final class MaxPositionNetProfitCriterion extends AbstractAnalysisCriterion {

    /**
     * 返回所提供持仓的净利润。
     *
     * @param s 用于数字生成的 K 线序列
     * @param p 评估后的持仓
     * @return 该持仓的净利润
     */
    @Override
    public Num calculate(BarSeries s, Position p) {
        if (p.isNew() || p.getEntry() == null) {
            return s.numFactory().zero();
        }
        return p.getProfit();
    }

    /**
     * 找出交易记录中所有已平仓头寸的最大净利润。
     *
     * @param barSeries     用于数字生成的 K 线序列
     * @param tradingRecord 包含要扫描的持仓的交易记录。
     * @return 当没有任何持仓以盈利状态结束时，最高利润值为零
     */
    @Override
    public Num calculate(BarSeries barSeries, TradingRecord tradingRecord) {
        return tradingRecord.getContainedPositions(barSeries)
                .stream()
                .filter(Position::isClosed)
                .map(Position::getProfit)
                .filter(Num::isPositive)
                .max(Num::compareTo)
                .orElse(barSeries.numFactory().zero());
    }

    /**
     * 表示第一个盈利值是否优于第二个。
     *
     * @param a 需要比较的第一个值
     * @param b 需要比较的第二个值
     * @return {@code true} 当第一个值较高时
     */
    @Override
    public boolean betterThan(Num a, Num b) {
        return a.isGreaterThan(b);
    }

}
