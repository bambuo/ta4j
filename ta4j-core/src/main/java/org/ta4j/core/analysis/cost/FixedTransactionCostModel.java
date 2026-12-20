/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.cost;

import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 根据这种成本模型，开仓或平仓的交易成本是通过每笔交易收取的固定费用来确定的。
 */
public class FixedTransactionCostModel implements CostModel {

    /** 固定费用，每 {@link Trade trade}。 */
    private final double feePerTrade;

    /**
     * 固定费用交易成本模型的构造方法。
     *
     * <pre>
     * 未平仓 {@link Position 持仓} 的成本为 (fixedFeePerTrade * 1)
     * 已平仓 {@link Position 持仓} 的成本为 (fixedFeePerTrade * 2)
     * </pre>
     *
     * @param feePerTrade {@link Trade trade} 的固定费用
     * @throws IllegalArgumentException 如果 {@code feePerTrade} 不是有限的
     */
    public FixedTransactionCostModel(double feePerTrade) {
        this(new Fee(feePerTrade));
    }

    private FixedTransactionCostModel(Fee fee) {
        this.feePerTrade = fee.value();
    }

    private record Fee(double value) {

        private Fee {
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("feePerTrade must be finite");
            }
        }
    }

    /**
     * @param position     持仓
     * @param currentIndex 当前 K 线索引（对 {@code FixedTransactionCostModel} 无关）
     * @return 单个 {@code position} 的交易成本
     */
    @Override
    public Num calculate(Position position, int currentIndex) {
        if (position.getEntry() == null) {
            return NaN.NaN;
        }
        final var numFactory = position.getEntry().getPricePerAsset().getNumFactory();
        Num multiplier = numFactory.one();
        if (position.isClosed()) {
            multiplier = numFactory.numOf(2);
        }
        return numFactory.numOf(feePerTrade).multipliedBy(multiplier);
    }

    /**
     * @return 单个 {@code position} 的交易成本
     */
    @Override
    public Num calculate(Position position) {
        return this.calculate(position, 0);
    }

    /**
     * <b>注意：</b>、{@code price} 和 {@code amount} 并不相关，因为
     * {@code FixedTransactionCostModel} 中的费用始终是相同的。
     *
     * @return {@link #feePerTrade}
     */
    @Override
    public Num calculate(Num price, Num amount) {
        return price.getNumFactory().numOf(feePerTrade);
    }

    @Override
    public boolean equals(CostModel otherModel) {
        boolean equality = false;
        if (this.getClass().equals(otherModel.getClass())) {
            equality = ((FixedTransactionCostModel) otherModel).feePerTrade == this.feePerTrade;
        }
        return equality;
    }
}
