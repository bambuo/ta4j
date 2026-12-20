/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.reports;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Strategy;
import org.ta4j.core.TradingRecord;

/**
 * 根据提供的交易记录和 K 线序列，生成一份 {@link BaseTradingStatement} 格式的数据。
 */
public record TradingStatementGenerator(PerformanceReportGenerator performanceReportGenerator,
        PositionStatsReportGenerator positionStatsReportGenerator) implements ReportGenerator<TradingStatement> {

    /**
     * 带有新 {@link PerformanceReportGenerator} 和新
     * {@link PositionStatsReportGenerator} 的构造方法。
     */
    public TradingStatementGenerator() {
        this(new PerformanceReportGenerator(), new PositionStatsReportGenerator());
    }

    /**
     * 构造方法。
     *
     * @param performanceReportGenerator   {@link PerformanceReportGenerator}
     * @param positionStatsReportGenerator {@link PositionStatsReportGenerator}
     */
    public TradingStatementGenerator {
    }

    @Override
    public TradingStatement generate(Strategy strategy, TradingRecord tradingRecord, BarSeries series) {
        final BasePerformanceReport performanceReport = performanceReportGenerator.generate(strategy, tradingRecord,
                series);
        final PositionStatsReport positionStatsReport = positionStatsReportGenerator.generate(strategy, tradingRecord,
                series);
        return new BaseTradingStatement(strategy, tradingRecord, positionStatsReport, performanceReport);
    }
}
