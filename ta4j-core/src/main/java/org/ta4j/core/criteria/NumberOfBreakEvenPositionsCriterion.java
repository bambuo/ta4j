/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

/**
 * 盈亏平衡持仓的分析指标。
 */
public class NumberOfBreakEvenPositionsCriterion extends AbstractAnalysisCriterion {

    @Override
    public Num calculate(BarSeries series, Position position) {
        return isBreakEvenPosition(position) ? series.numFactory().one() : series.numFactory().zero();
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        long numberOfBreakEvenTrades = tradingRecord.getContainedPositions(series)
                .stream()
                .filter(Position::isClosed)
                .filter(this::isBreakEvenPosition)
                .count();
        return series.numFactory().numOf(numberOfBreakEvenTrades);
    }

    private boolean isBreakEvenPosition(Position position) {
        return position.isClosed() && position.getProfit().isZero();
    }

    /** 分析指标值越低越好。 */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isLessThan(criterionValue2);
    }
}
