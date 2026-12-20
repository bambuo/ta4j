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
 * 用于识别已平仓头寸中亏损最严重的分析指标。
 *
 * <p>
 * 该分析指标返回了交易记录中发现的负收益值。
 * </p>
 *
 * @since 0.19
 */
public final class MaxPositionNetLossCriterion extends AbstractAnalysisCriterion {

    /**
     * 返回所提供持仓的净利润。
     *
     * @param barSeries 用于数字生成的 K 线序列
     * @param position  评估后的持仓
     * @return 净利润，对于亏损来说将是负的
     */
    @Override
    public Num calculate(BarSeries barSeries, Position position) {
        if (position.isNew() || position.getEntry() == null) {
            return barSeries.numFactory().zero();
        }
        return position.getProfit();
    }

    /**
     * 找出交易记录中所有已平仓头寸的最大净亏损。
     *
     * @param barSeries     用于数字生成的 K 线序列
     * @param tradingRecord 包含要扫描的持仓的交易记录。
     * @return 当所有持仓都盈利或持平时，最负的盈利值或为零
     */
    @Override
    public Num calculate(BarSeries barSeries, TradingRecord tradingRecord) {
        return tradingRecord.getContainedPositions(barSeries)
                .stream()
                .filter(Position::isClosed)
                .map(Position::getProfit)
                .filter(Num::isNegative)
                .min(Num::compareTo)
                .orElse(barSeries.numFactory().zero());
    }

    /**
     * 指示第一次亏损值与第二次亏损值哪个更可取。
     *
     * @param a 需要比较的第一个值
     * @param b 需要比较的第二个值
     * @return {@code true} 当第一个值更高时（损失较小）
     */
    @Override
    public boolean betterThan(Num a, Num b) {
        return a.isGreaterThan(b);
    }

}
