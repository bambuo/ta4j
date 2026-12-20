/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.reports;

import org.ta4j.core.num.Num;

/**
 * 提供包含持仓统计数据的报告。
 */
public class PositionStatsReport {

    /** 盈利的持仓数量。 */
    private final Num profitCount;

    /** 导致亏损的持仓数量 */
    private final Num lossCount;

    /** 盈亏平衡的持仓数量。 */
    private final Num breakEvenCount;

    /**
     * 构造方法。
     *
     * @param profitCount    盈利持仓的数量
     * @param lossCount      亏损的持仓数量
     * @param breakEvenCount 具有盈亏平衡点的持仓数量，
     */
    public PositionStatsReport(Num profitCount, Num lossCount, Num breakEvenCount) {
        this.profitCount = profitCount;
        this.lossCount = lossCount;
        this.breakEvenCount = breakEvenCount;
    }

    /** @return {@link #profitCount} */
    public Num getProfitCount() {
        return profitCount;
    }

    /** @return {@link #lossCount} */
    public Num getLossCount() {
        return lossCount;
    }

    /** @return {@link #breakEvenCount} */
    public Num getBreakEvenCount() {
        return breakEvenCount;
    }
}
