/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.commissions;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.AbstractAnalysisCriterion;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 汇总交易记录中的成交手续费。
 * <p>
 * {@link CommissionsCriterion} 使用配置的交易成本模型估算费用。若 {@link TradingRecord}
 * 提供实际成交手续费，本指标直接汇总记录值。 这样既能保持模型成本分析的一致性，也能在实盘中反映部分成交、挂单与吃单的组合以及交易所费率变化。
 * </p>
 * <p>
 * 若交易记录未提供成交手续费，或显式指定了起始或结束索引，则无法将手续费总额准确分摊到子区间。 此时按交易记录逻辑范围内的持仓和交易成本模型计算，语义与
 * {@link CommissionsCriterion} 一致。
 * </p>
 *
 * @since 0.22.2
 */
public class TotalFeesCriterion extends AbstractAnalysisCriterion {

    @Override
    public Num calculate(BarSeries series, Position position) {
        NumFactory factory = series.numFactory();
        if (position.isClosed()) {
            Num cost = position.getEntry().getCostModel().calculate(position);
            return toSeriesNum(factory, cost);
        }
        if (position.isOpened()) {
            int endIndex = series.getEndIndex();
            Num cost = position.getEntry().getCostModel().calculate(position, endIndex);
            return toSeriesNum(factory, cost);
        }
        return factory.zero();
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        NumFactory factory = series.numFactory();
        boolean bounded = tradingRecord.getStartIndex() != null || tradingRecord.getEndIndex() != null;
        if (!bounded) {
            Num recordedFees = tradingRecord.getRecordedTotalFees();
            if (recordedFees != null) {
                return toSeriesNum(factory, recordedFees);
            }
        }
        Num fees = tradingRecord.getContainedPositions(series)
                .stream()
                .filter(Position::isClosed)
                .map(position -> calculate(series, position))
                .reduce(factory.zero(), Num::plus);

        if (!bounded) {
            Position current = tradingRecord.getCurrentPosition();
            return current.isOpened() ? fees.plus(calculate(series, current)) : fees;
        }
        int endIndex = tradingRecord.getEndIndex(series);
        for (Position openPosition : positionsOpenAtEnd(series, tradingRecord)) {
            Num cost = openPosition.getEntry().getCostModel().calculate(openPosition, endIndex);
            fees = fees.plus(toSeriesNum(factory, cost));
        }
        return fees;
    }

    @Override
    public boolean betterThan(Num v1, Num v2) {
        return v1.isLessThan(v2);
    }

    private Num toSeriesNum(NumFactory factory, Num value) {
        if (value == null) {
            return factory.zero();
        }
        if (value.isNaN()) {
            return NaN.NaN;
        }
        return factory.numOf(value.getDelegate());
    }
}
