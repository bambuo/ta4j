/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.cost;

/**
 * 采用这种成本模型时，不存在交易费用。
 */
public class ZeroCostModel extends FixedTransactionCostModel {

    private static final double ZERO_FEE_PER_TRADE = 0.0;

    /**
     * {@code feePerTrade = 0} 的构造者。
     *
     * @see FixedTransactionCostModel
     */
    public ZeroCostModel() {
        super(ZERO_FEE_PER_TRADE);
    }

}
