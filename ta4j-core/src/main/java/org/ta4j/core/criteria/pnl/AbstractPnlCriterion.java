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
 * 损益分析指标的基类。
 */
public abstract class AbstractPnlCriterion extends AbstractAnalysisCriterion {

    @Override
    public Num calculate(BarSeries series, Position position) {
        if (position.isClosed()) {
            return calculatePosition(position);
        }
        return series.numFactory().zero();
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        var zero = series.numFactory().zero();
        return tradingRecord.getContainedPositions(series)
                .stream()
                .filter(Position::isClosed)
                .map(this::calculatePosition)
                .reduce(zero, Num::plus);
    }

    /**
     * 计算给定持仓的指标值。
     *
     * @param position 交易持仓
     * @return 该持仓的价值
     */
    protected abstract Num calculatePosition(Position position);

    /**
     * 返回持仓的净收益或损失（包括成本）。
     *
     * @param position 持仓
     * @return 净利润或亏损
     */
    protected Num netPnL(Position position) {
        return position.getProfit();
    }

    /**
     * 返回该持仓的毛利润或亏损（不包括成本）。
     *
     * @param position 持仓
     * @return 毛利润或毛损失
     */
    protected Num grossPnL(Position position) {
        return position.getGrossProfit();
    }

    /**
     * 返回给定收益中的盈利部分，否则返回零。
     *
     * @param pnl 利润或亏损
     * @return 盈利或为零
     */
    protected Num profit(Num pnl) {
        if (pnl.isPositive()) {
            return pnl;
        }
        return pnl.getNumFactory().zero();
    }

    /**
     * 返回给定净利润中的亏损部分，否则为零。
     *
     * @param pnl 利润或亏损
     * @return 损失或为零
     */
    protected Num loss(Num pnl) {
        if (pnl.isNegative()) {
            return pnl;
        }
        return pnl.getNumFactory().zero();
    }

    /** 分析指标值越高越好。 */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isGreaterThan(criterionValue2);
    }
}
