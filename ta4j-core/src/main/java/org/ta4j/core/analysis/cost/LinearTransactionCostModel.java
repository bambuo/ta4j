/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.cost;

import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 在这种成本模式下，开仓或平仓的交易成本呈线性增长。
 */
public class LinearTransactionCostModel implements CostModel {

    /** 线性模型的斜率（每持仓的费用）。 */
    private final double feePerPosition;

    /**
     * {@code feePerPosition * x} 的构造者。
     *
     * @param feePerPosition feePerPosition 系数（例如，0.005 表示每 {@link Trade trade} 的
     *                       0.5%）
     * @throws IllegalArgumentException 如果 {@code feePerPosition} 不是有限的
     */
    public LinearTransactionCostModel(double feePerPosition) {
        this(new Fee(feePerPosition));
    }

    private LinearTransactionCostModel(Fee fee) {
        this.feePerPosition = fee.value();
    }

    private record Fee(double value) {

        private Fee {
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("feePerPosition must be finite");
            }
        }
    }

    /**
     * @param position     持仓
     * @param currentIndex 当前 K 线索引（对 LinearTransactionCostModel 无关）
     * @return 单个 {@code position} 的交易成本
     */
    @Override
    public Num calculate(Position position, int currentIndex) {
        return this.calculate(position);
    }

    @Override
    public Num calculate(Position position) {
        Num totalPositionCost = NaN.NaN;
        Trade entryTrade = position.getEntry();
        if (entryTrade != null) {
            // 开仓交易的交易成本
            totalPositionCost = entryTrade.getCost();
            if (position.getExit() != null) {
                totalPositionCost = totalPositionCost.plus(position.getExit().getCost());
            }
        }
        return totalPositionCost;
    }

    @Override
    public Num calculate(Num price, Num amount) {
        return amount.getNumFactory().numOf(feePerPosition).multipliedBy(price).multipliedBy(amount);
    }

    @Override
    public boolean equals(CostModel otherModel) {
        boolean equality = false;
        if (this.getClass().equals(otherModel.getClass())) {
            equality = ((LinearTransactionCostModel) otherModel).feePerPosition == this.feePerPosition;
        }
        return equality;
    }
}
