/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

/**
 * 最大连续盈利或亏损持仓的分析指标。
 */
public class NumberOfConsecutivePositionsCriterion extends AbstractAnalysisCriterion {

    private final PositionFilter positionFilter;

    /**
     * 构造方法。
     *
     * @param positionFilter 考虑盈利或亏损持仓
     */
    public NumberOfConsecutivePositionsCriterion(PositionFilter positionFilter) {
        this.positionFilter = positionFilter;
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        return isConsecutive(position) ? series.numFactory().one() : series.numFactory().zero();
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        int maxConsecutive = 0;
        int consecutives = 0;
        for (Position position : tradingRecord.getContainedPositions(series)) {
            if (isConsecutive(position)) {
                consecutives = consecutives + 1;
            } else {
                if (maxConsecutive < consecutives) {
                    maxConsecutive = consecutives;
                }
                consecutives = 0; // 重置
            }
        }

        // 以防所有持仓都是连续持仓
        if (maxConsecutive < consecutives) {
            maxConsecutive = consecutives;
        }

        return series.numFactory().numOf(maxConsecutive);
    }

    /**
     * <ul>
     * <li>对于 {@link PositionFilter#PROFIT}：指标值越高越好。
     * <li>对于 {@link PositionFilter#LOSS}：指标值越低越好。
     * </ul>
     */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return positionFilter == PositionFilter.PROFIT ? criterionValue1.isGreaterThan(criterionValue2)
                : criterionValue1.isLessThan(criterionValue2);
    }

    private boolean isConsecutive(Position position) {
        if (position.isClosed()) {
            Num pnl = position.getProfit();
            return positionFilter == PositionFilter.PROFIT ? pnl.isPositive() : pnl.isNegative();
        }
        return false;
    }

}
