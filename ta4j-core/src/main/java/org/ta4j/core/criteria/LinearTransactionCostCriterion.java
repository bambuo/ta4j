/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.criteria.pnl.GrossReturnCriterion;
import org.ta4j.core.num.Num;

/**
 * 线性交易成本分析指标。
 *
 * <p>
 * 根据初始交易金额和由a 和b 定义的线性函数（a * x + b）来计算交易成本。
 */
public class LinearTransactionCostCriterion extends AbstractAnalysisCriterion {

    private final double initialAmount;

    private final double a;
    private final double b;

    private final GrossReturnCriterion grossReturn;

    /**
     * 构造方法。（a * x）
     *
     * @param initialAmount 最初交易的金额
     * @param a             系数（例如，对于 {@link Trade trade} 的 0.5%，系数为 0.005）
     */
    public LinearTransactionCostCriterion(double initialAmount, double a) {
        this(initialAmount, a, 0);
    }

    /**
     * 构造方法。（a * x + b）
     *
     * @param initialAmount 最初交易的金额
     * @param a             系数（例如，对于 {@link Trade trade} 的 0.5%，系数为 0.005）
     * @param b             b 常数（例如，0.2 表示每 {@link Trade trade} 为 0.2 美元）
     */
    public LinearTransactionCostCriterion(double initialAmount, double a, double b) {
        this.initialAmount = initialAmount;
        this.a = a;
        this.b = b;
        // 使用 MULTIPLICATIVE（以 1 为基础）进行内部计算，因为我们是在乘以数值
        grossReturn = new GrossReturnCriterion(ReturnRepresentation.MULTIPLICATIVE);
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        return getTradeCost(series, position, series.numFactory().numOf(initialAmount));
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        Num totalCosts = series.numFactory().zero();
        Num tradedAmount = series.numFactory().numOf(initialAmount);

        for (Position position : tradingRecord.getContainedPositions(series)) {
            Num tradeCost = getTradeCost(series, position, tradedAmount);
            totalCosts = totalCosts.plus(tradeCost);
            // 计算新的交易金额：
            // - 去除*首次*交易的成本
            // - 乘以利润比率
            // - 扣除第二次交易的成本
            tradedAmount = tradedAmount.minus(getTradeCost(position.getEntry(), tradedAmount));
            tradedAmount = tradedAmount.multipliedBy(grossReturn.calculate(series, position));
            tradedAmount = tradedAmount.minus(getTradeCost(position.getExit(), tradedAmount));
        }

        // 仍处于开放状态的持仓仅支付其进入成本。
        for (Position openPosition : positionsOpenAtEnd(series, tradingRecord)) {
            totalCosts = totalCosts.plus(getTradeCost(openPosition.getEntry(), tradedAmount));
        }

        return totalCosts;
    }

    /** 分析指标值越低越好。 */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isLessThan(criterionValue2);
    }

    /**
     * @param trade        交易
     * @param tradedAmount 交易额
     * @return 绝对交易成本
     */
    private Num getTradeCost(Trade trade, Num tradedAmount) {
        final var numFactory = tradedAmount.getNumFactory();
        Num tradeCost = numFactory.zero();
        if (trade != null) {
            return numFactory.numOf(a).multipliedBy(tradedAmount).plus(numFactory.numOf(b));
        }
        return tradeCost;
    }

    /**
     * @param series        K 线序列
     * @param position      持仓
     * @param initialAmount 该持仓的初始交易金额。
     * @return 该持仓中所有交易的绝对值总成本
     */
    private Num getTradeCost(BarSeries series, Position position, Num initialAmount) {
        Num totalTradeCost = series.numFactory().zero();
        if (position != null && position.getEntry() != null) {
            totalTradeCost = getTradeCost(position.getEntry(), initialAmount);
            if (position.getExit() != null) {
                // 计算新的交易金额：
                // - 消除首次交易的成本
                // - 乘以利润比率
                Num newTradedAmount = initialAmount.minus(totalTradeCost)
                        .multipliedBy(grossReturn.calculate(series, position));
                totalTradeCost = totalTradeCost.plus(getTradeCost(position.getExit(), newTradedAmount));
            }
        }
        return totalTradeCost;
    }
}
