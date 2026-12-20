/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.strategies;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jfree.chart.JFreeChart;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseStrategy;
import org.ta4j.core.Rule;
import org.ta4j.core.Strategy;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.backtest.BarSeriesManager;
import org.ta4j.core.criteria.pnl.GrossReturnCriterion;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.rules.CrossedDownIndicatorRule;
import org.ta4j.core.rules.CrossedUpIndicatorRule;
import org.ta4j.core.rules.OverIndicatorRule;
import org.ta4j.core.rules.UnderIndicatorRule;
import ta4jexamples.charting.workflow.ChartWorkflow;
import ta4jexamples.datasources.BitStampCsvTradesFileBarSeriesDataSource;

/**
 * 2 周期 RSI 策略
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:trading_strategies:rsi2">
 *      http://stockcharts.com/school/doku.php?id=chart_school:trading_strategies:rsi2</a>
 */
public class RSI2Strategy {

    private static final Logger LOG = LogManager.getLogger(RSI2Strategy.class);

    /**
     * @param series K 线序列
     * @return 2 周期 RSI 策略
     */
    public static Strategy buildStrategy(BarSeries series) {
        if (series == null) {
            throw new IllegalArgumentException("Series cannot be null");
        }

        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        SMAIndicator shortSma = new SMAIndicator(closePrice, 5);
        SMAIndicator longSma = new SMAIndicator(closePrice, 200);

        // 我们使用 2 周期 RSI 指标来识别在更大趋势中的买入或卖出机会。
        RSIIndicator rsi = new RSIIndicator(closePrice, 2);

        // 开仓规则：当证券的价格高于其 200 周期移动平均线时，长期趋势为上涨。
        Rule entryRule = new OverIndicatorRule(shortSma, longSma) // 趋势
                .and(new CrossedDownIndicatorRule(rsi, 5)) // 信号 1
                .and(new OverIndicatorRule(shortSma, closePrice)); // 信号 2

        // 平仓规则：当证券的价格低于其 200 周期移动平均线时，长期趋势为下跌。
        Rule exitRule = new UnderIndicatorRule(shortSma, longSma) // 趋势
                .and(new CrossedUpIndicatorRule(rsi, 95)) // 信号 1
                .and(new UnderIndicatorRule(shortSma, closePrice)); // 信号 2

        String strategyName = "RSI2Strategy";
        return new BaseStrategy(strategyName, entryRule, exitRule);
    }

    public static void main(String[] args) {

        // 获取 K 线序列
        BarSeries series = BitStampCsvTradesFileBarSeriesDataSource.loadBitstampSeries();

        // 构建交易策略
        Strategy strategy = buildStrategy(series);

        // 运行策略
        BarSeriesManager seriesManager = new BarSeriesManager(series);
        TradingRecord tradingRecord = seriesManager.run(strategy);
        LOG.debug(() -> strategy.toJson());
        LOG.debug("{}'s number of positions: {}", strategy.getName(), tradingRecord.getPositionCount());

        // 分析
        var grossReturn = new GrossReturnCriterion().calculate(series, tradingRecord);
        LOG.debug("{}'s gross return: {}", strategy.getName(), grossReturn);

        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        SMAIndicator shortSma = new SMAIndicator(closePrice, 5);
        SMAIndicator longSma = new SMAIndicator(closePrice, 200);
        RSIIndicator rsiOverlay = new RSIIndicator(closePrice, 2);

        // 图表绘制
        ChartWorkflow chartWorkflow = new ChartWorkflow();
        JFreeChart chart = chartWorkflow.builder()
                .withSeries(series)
                .withTradingRecordOverlay(tradingRecord)
                .withIndicatorOverlay(shortSma)
                .withIndicatorOverlay(longSma)
                .withAnalysisCriterionOverlay(new GrossReturnCriterion(), tradingRecord)
                .withSubChart(rsiOverlay)
                .toChart();
        chartWorkflow.displayChart(chart);
        chartWorkflow.saveChartImage(chart, series, "rsi2-strategy", "temp/charts");
    }

}
