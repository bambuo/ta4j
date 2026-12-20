/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Strategy;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.CashFlow;
import org.ta4j.core.backtest.BarSeriesManager;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;

import ta4jexamples.charting.workflow.ChartWorkflow;
import ta4jexamples.datasources.BitStampCsvTradesFileBarSeriesDataSource;
import ta4jexamples.strategies.MovingMomentumStrategy;

/**
 * 此类别会生成一个图形图表，显示策略的现金流情况。
 *
 * <p>
 * 这个例子展示了在 {@link ChartWorkflow} 中使用双轴图表功能，在同一图表上同时显示交易策略的收盘价和现金流，并分别使用不同的Y
 * 轴进行展示。
 * </p>
 */
public class CashFlowToChart {

    public static void main(String[] args) {
        // 获取 K 线序列
        BarSeries series = BitStampCsvTradesFileBarSeriesDataSource.loadBitstampSeries();

        // 构建交易策略
        Strategy strategy = MovingMomentumStrategy.buildStrategy(series);

        // 运行策略
        BarSeriesManager seriesManager = new BarSeriesManager(series);
        TradingRecord tradingRecord = seriesManager.run(strategy);

        // 获取相关持仓的现金流。
        CashFlow cashFlow = new CashFlow(series, tradingRecord);

        // 为双轴图表创建指标
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);

        // 使用 ChartWorkflow 构建并显示双轴图表
        ChartWorkflow chartWorkflow = new ChartWorkflow();
        chartWorkflow.displayDualAxisChart(series, closePrice, "Price (USD)", cashFlow, "Cash Flow Ratio",
                "Bitstamp BTC", "Ta4j example - Cash flow to chart");
    }
}
