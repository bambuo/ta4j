/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.reports;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Strategy;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.NumberOfBreakEvenPositionsCriterion;
import org.ta4j.core.criteria.NumberOfLosingPositionsCriterion;
import org.ta4j.core.criteria.NumberOfWinningPositionsCriterion;
import org.ta4j.core.num.Num;

/**
 * 根据提供的交易记录和 K 线序列，生成一份 {@link PositionStatsReport} 格式的文档。
 */
public class PositionStatsReportGenerator implements ReportGenerator<PositionStatsReport> {

    @Override
    public PositionStatsReport generate(Strategy strategy, TradingRecord tradingRecord, BarSeries series) {
        final Num winningPositions = new NumberOfWinningPositionsCriterion().calculate(series, tradingRecord);
        final Num losingPositions = new NumberOfLosingPositionsCriterion().calculate(series, tradingRecord);
        final Num breakEvenPositions = new NumberOfBreakEvenPositionsCriterion().calculate(series, tradingRecord);
        return new PositionStatsReport(winningPositions, losingPositions, breakEvenPositions);
    }
}
