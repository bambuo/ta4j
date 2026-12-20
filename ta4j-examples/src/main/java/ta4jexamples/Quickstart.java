/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples;

import java.awt.GraphicsEnvironment;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jfree.chart.JFreeChart;
import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.AnalysisCriterion.PositionFilter;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseStrategy;
import org.ta4j.core.Rule;
import org.ta4j.core.Strategy;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.backtest.BarSeriesManager;
import org.ta4j.core.criteria.PositionsRatioCriterion;
import org.ta4j.core.criteria.drawdown.ReturnOverMaxDrawdownCriterion;
import org.ta4j.core.criteria.VersusEnterAndHoldCriterion;
import org.ta4j.core.criteria.pnl.NetProfitLossCriterion;
import org.ta4j.core.criteria.pnl.NetReturnCriterion;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.rules.CrossedDownIndicatorRule;
import org.ta4j.core.rules.CrossedUpIndicatorRule;
import org.ta4j.core.rules.StopGainRule;
import org.ta4j.core.rules.StopLossRule;
import ta4jexamples.charting.workflow.ChartWorkflow;
import ta4jexamples.datasources.BitStampCsvTradesFileBarSeriesDataSource;

/**
 * ta4j 的快速入门示例
 *
 * 此类演示了如何：
 * <ul>
 * <li>从 CSV 文件中加载一个 {@link BarSeries}</li>
 * <li>使用基础 {@link Rule rules} 和指标构建一个交易 {@link Strategy}。</li>
 * <li>使用 {@link BarSeriesManager} 对序列进行回测。</li>
 * <li>根据各种分析指标分析得到的 {@link TradingRecord} 结果。</li>
 * <li>在生成的图表中显示结果。</li>
 * </ul>
 */
public class Quickstart {

    private static final Logger LOG = LogManager.getLogger(Quickstart.class);

    public static void main(String[] args) {
        System.out.println("╔══════════════════════════════════════════════════════════════╗");
        System.out.println("║          Welcome to ta4j - Your First Trading Strategy       ║");
        System.out.println("╚══════════════════════════════════════════════════════════════╝");
        System.out.println();

        // 步骤 1：加载历史价格数据
        System.out.println("[1/6] Loading historical Bitcoin price data from Bitstamp...");
        BarSeries series = BitStampCsvTradesFileBarSeriesDataSource.loadBitstampSeries();
        if (series == null || series.isEmpty()) {
            System.err.println(
                    "   [ERROR] Failed to load price data. The Bitstamp CSV file may be missing from the classpath.");
            System.err.println(
                    "   [TIP] Ensure the file 'Bitstamp-BTC-USD-PT5M-20131125_20131201.csv' exists in src/main/resources");
            return;
        }
        System.out.printf("   [OK] Loaded %d bars of price data%n", series.getBarCount());
        System.out.println();

        // 步骤 2：创建指标
        System.out.println("[2/6] Creating technical indicators...");
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        SMAIndicator shortSma = new SMAIndicator(closePrice, 50); // 50 期简单移动平均线
        SMAIndicator longSma = new SMAIndicator(closePrice, 200); // 200 周期简单移动平均线
        System.out.println("   [OK] Created 50-period and 200-period Simple Moving Averages");
        System.out.println();

        // 步骤 3：构建交易规则
        System.out.println("[3/6] Building trading strategy rules...");
        // 开仓规则：当快速 SMA 超过慢速 SMA 时买入（金叉）
        Rule buyingRule = new CrossedUpIndicatorRule(shortSma, longSma);

        // 平仓规则：当快速移动平均线低于慢速移动平均线（死亡交叉）时卖出，或在上涨 6%时获利平仓，或在下跌 5%时削减亏损。
        Rule sellingRule = new CrossedDownIndicatorRule(shortSma, longSma)
                .or(new StopLossRule(closePrice, series.numFactory().numOf(5)))
                .or(new StopGainRule(closePrice, series.numFactory().numOf(6)));

        Strategy strategy = new BaseStrategy("SMA Crossover Strategy", buyingRule, sellingRule);
        System.out.println("   [OK] Strategy: SMA Crossover with stop-loss and take-profit");
        System.out.println();

        // 步骤 4：进行回测
        System.out.println("[4/6] Running backtest on historical data...");
        BarSeriesManager seriesManager = new BarSeriesManager(series);
        TradingRecord tradingRecord = seriesManager.run(strategy);
        System.out.printf("   [OK] Backtest complete: %d trades executed%n", tradingRecord.getPositionCount());
        System.out.println();

        // 步骤 5：分析结果
        System.out.println("[5/6] Performance Analysis");
        System.out.println("   ──────────────────────────────────────────");

        // 计算关键指标。
        AnalysisCriterion netReturn = new NetReturnCriterion();
        AnalysisCriterion winningPositionsRatio = new PositionsRatioCriterion(PositionFilter.PROFIT);
        AnalysisCriterion romad = new ReturnOverMaxDrawdownCriterion();
        AnalysisCriterion versusEnterAndHoldCriterion = new VersusEnterAndHoldCriterion(new NetReturnCriterion());

        Num netReturnValue = netReturn.calculate(series, tradingRecord);
        Num winRate = winningPositionsRatio.calculate(series, tradingRecord);
        Num romadValue = romad.calculate(series, tradingRecord);
        Num vsBuyHold = versusEnterAndHoldCriterion.calculate(series, tradingRecord);

        // 显示格式化结果
        System.out.printf("   Total Trades:        %d%n", tradingRecord.getPositionCount());
        System.out.printf("   Net Return:          %.2f%%%n",
                netReturnValue.multipliedBy(series.numFactory().numOf(100)).doubleValue());
        System.out.printf("   Win Rate:            %.1f%%%n",
                winRate.multipliedBy(series.numFactory().numOf(100)).doubleValue());
        System.out.printf("   Return/Max Drawdown: %.2f%n", romadValue.doubleValue());
        System.out.printf("   vs Buy & Hold:       %.2f%%%n",
                vsBuyHold.multipliedBy(series.numFactory().numOf(100)).doubleValue());
        System.out.println();

        // 步骤 6：可视化策略
        System.out.println("[6/6] Generating strategy visualization...");
        boolean isHeadless = GraphicsEnvironment.isHeadless();

        if (isHeadless) {
            System.out.println("   [WARN] Headless environment detected - skipping chart display");
            System.out.println("   [TIP] Run in a GUI environment to see interactive charts!");
        } else {
            try {
                ChartWorkflow chartWorkflow = new ChartWorkflow();
                JFreeChart chart = chartWorkflow.builder()
                        .withTitle("SMA Crossover Strategy - Quickstart Example")
                        .withSeries(series) // 价格条块（K 线图）
                        .withTradingRecordOverlay(tradingRecord) // 子图表中的交易头寸
                        .withIndicatorOverlay(shortSma) // 快速 SMA 叠加线
                        .withIndicatorOverlay(longSma) // 慢速 SMA 叠加线
                        .withSubChart(new NetProfitLossCriterion(), tradingRecord) // 子图表中的净收益/损失
                        .toChart();

                chartWorkflow.displayChart(chart, "ta4j Quickstart - SMA Crossover Strategy");
                System.out.println("   [OK] Chart displayed in new window");
                System.out.println("   [TIP] Net profit/loss shown in subchart below price chart");
            } catch (Exception ex) {
                LOG.warn("Failed to display chart: {}", ex.getMessage(), ex);
                System.out.println("   [WARN] Could not display chart: " + ex.getMessage());
            }
        }
        System.out.println();

        // 摘要
        System.out.println("╔══════════════════════════════════════════════════════════════╗");
        System.out.println("║                         Summary                              ║");
        System.out.println("╚══════════════════════════════════════════════════════════════╝");
        System.out.println();
        System.out.println("What just happened?");
        System.out.println();
        System.out.println("   1. We loaded historical Bitcoin price data");
        System.out.println("   2. Created two moving averages (50-period and 200-period)");
        System.out.println("   3. Built a strategy that:");
        System.out.println("      - Buys when the fast MA crosses above the slow MA");
        System.out.println("      - Sells when the fast MA crosses below the slow MA");
        System.out.println("      - Uses stop-loss (-5%) and take-profit (+6%) rules");
        System.out.println("   4. Backtested the strategy on historical data");
        System.out.println("   5. Analyzed the performance metrics");
        if (!isHeadless) {
            System.out.println("   6. Visualized the strategy with a chart");
        }
        System.out.println();
        System.out.println("Next Steps:");
        System.out.println("   - Modify the indicator periods (try 20/100 for more frequent trades)");
        System.out.println("   - Adjust stop-loss and take-profit percentages");
        System.out.println("   - Add more indicators (RSI, MACD, etc.)");
        System.out.println("   - Explore other examples in ta4j-examples");
        System.out.println("   - Check out the wiki: https://ta4j.github.io/ta4j-wiki/");
        System.out.println();
        System.out.println("Your turn! Modify this code and see how it affects performance.");
        System.out.println();
    }
}
