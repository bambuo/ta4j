/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis;

import org.ta4j.core.backtest.BarSeriesManager;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.Strategy;
import org.ta4j.core.BarSeries;

import ta4jexamples.strategies.MovingMomentumStrategy;
import ta4jexamples.datasources.BitStampCsvTradesFileBarSeriesDataSource;
import ta4jexamples.charting.workflow.ChartWorkflow;

/**
 * 此类构建了一个图形图表，显示策略的买卖信号。
 */
public class BuyAndSellSignalsToChart {

    public static void main(String[] args) {

        // 获取 K 线序列
        BarSeries series = BitStampCsvTradesFileBarSeriesDataSource.loadBitstampSeries();
        // 构建交易策略
        Strategy strategy = MovingMomentumStrategy.buildStrategy(series);

        // 运行策略
        BarSeriesManager seriesManager = new BarSeriesManager(series);
        TradingRecord tradingRecord = seriesManager.run(strategy);

        // 使用共享的 ChartWorkflow 工具显示图表
        ChartWorkflow chartWorkflow = new ChartWorkflow();
        String strategyName = strategy.getName() != null ? strategy.getName() : "Moving Momentum Strategy";
        chartWorkflow.displayTradingRecordChart(series, strategyName, tradingRecord);
    }
}
