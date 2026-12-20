/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import java.util.List;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 分析指标，用于计算在有效交易时段或记录窗口结束时，该持仓的未实现盈亏。
 *
 * <p>
 * 在窗口期间平仓的订单被视为未平仓订单，并标记在最后包含的那根 K 线上。如果在窗口结束时没有活跃订单，则返回零。
 * </p>
 *
 * @since 0.22.2
 */
public class OpenPositionUnrealizedProfitCriterion extends AbstractAnalysisCriterion {

    @Override
    public Num calculate(BarSeries series, Position position) {
        return calculateAt(series, position, series.getEndIndex());
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        int finalIndex = Math.min(series.getEndIndex(), tradingRecord.getEndIndex(series));
        Num totalProfit = series.numFactory().zero();
        for (Position position : tradingRecord.getPositions()) {
            if (isOpenAt(position, finalIndex)) {
                totalProfit = totalProfit.plus(calculateAt(series, position, finalIndex));
            }
        }
        for (Position openLot : openLots(tradingRecord)) {
            if (isOpenAt(openLot, finalIndex)) {
                totalProfit = totalProfit.plus(calculateAt(series, openLot, finalIndex));
            }
        }
        return totalProfit;
    }

    /**
     * 每手持仓的未平仓头寸，因此，在逻辑结束之后进入的大量持仓被单独排除在外；累计的当前持仓则保留最早的进入记录。
     */
    static List<Position> openLots(TradingRecord tradingRecord) {
        List<Position> openLots = tradingRecord.getOpenPositions();
        if (!openLots.isEmpty()) {
            return openLots;
        }
        Position current = tradingRecord.getCurrentPosition();
        return current != null && current.isOpened() ? List.of(current) : List.of();
    }

    private boolean isOpenAt(Position position, int finalIndex) {
        if (position == null || position.getEntry() == null || position.getEntry().getIndex() > finalIndex) {
            return false;
        }
        return position.getExit() == null || position.getExit().getIndex() > finalIndex;
    }

    private Num calculateAt(BarSeries series, Position position, int finalIndex) {
        NumFactory factory = series.numFactory();
        if (finalIndex < series.getBeginIndex() || position.getEntry() == null
                || position.getEntry().getIndex() > finalIndex) {
            return factory.zero();
        }
        if (!position.isOpened()) {
            if (position.getExit().getIndex() <= finalIndex) {
                return factory.zero();
            }
            position = new Position(position.getEntry(), position.getTransactionCostModel(),
                    position.getHoldingCostModel());
        }
        Num closePrice = series.getBar(finalIndex).getClosePrice();
        Num profit = position.getProfit(finalIndex, closePrice);
        return toSeriesNum(factory, profit);
    }

    @Override
    public boolean betterThan(Num v1, Num v2) {
        return v1.isGreaterThan(v2);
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
