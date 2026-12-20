/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

/**
 * K 线数量分析指标。
 *
 * <p>
 * 返回所有已平仓头寸中的总 K 线数。仅统计记录逻辑结束时间之前已平仓的持仓；之后的平仓操作仍然会占用相应的持仓。
 */
public class NumberOfBarsCriterion extends AbstractAnalysisCriterion {

    @Override
    public Num calculate(BarSeries series, Position position) {
        if (position.isClosed()) {
            final int exitIndex = position.getExit().getIndex();
            final int entryIndex = position.getEntry().getIndex();
            return series.numFactory().numOf(exitIndex - entryIndex + 1);
        }
        return series.numFactory().zero();
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        int endIndex = tradingRecord.getEndIndex(series);
        return tradingRecord.getPositions()
                .stream()
                .filter(position -> position.isClosed() && position.getExit().getIndex() <= endIndex)
                .map(t -> calculate(series, t))
                .reduce(series.numFactory().zero(), Num::plus);
    }

    /** 分析指标值越低越好。 */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isLessThan(criterionValue2);
    }
}
