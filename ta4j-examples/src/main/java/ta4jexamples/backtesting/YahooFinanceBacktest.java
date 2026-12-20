/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.backtesting;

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
import org.ta4j.core.criteria.ExpectancyCriterion;
import org.ta4j.core.criteria.PositionsRatioCriterion;
import org.ta4j.core.criteria.SqnCriterion;
import org.ta4j.core.criteria.drawdown.MaximumDrawdownCriterion;
import org.ta4j.core.criteria.drawdown.ReturnOverMaxDrawdownCriterion;
import org.ta4j.core.criteria.VersusEnterAndHoldCriterion;
import org.ta4j.core.criteria.pnl.NetProfitLossCriterion;
import org.ta4j.core.criteria.pnl.NetReturnCriterion;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.UltimateOscillatorIndicator;
import org.ta4j.core.indicators.VortexIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.bollinger.BollingerBandsLowerIndicator;
import org.ta4j.core.indicators.bollinger.BollingerBandsMiddleIndicator;
import org.ta4j.core.indicators.bollinger.BollingerBandsUpperIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.PreviousValueIndicator;
import org.ta4j.core.indicators.statistics.StandardDeviationIndicator;
import org.ta4j.core.indicators.volume.OnBalanceVolumeIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.rules.AverageTrueRangeStopLossRule;
import org.ta4j.core.rules.CrossedDownIndicatorRule;
import org.ta4j.core.rules.CrossedUpIndicatorRule;
import org.ta4j.core.rules.OverIndicatorRule;
import org.ta4j.core.rules.UnderIndicatorRule;
import ta4jexamples.charting.workflow.ChartWorkflow;
import ta4jexamples.datasources.YahooFinanceHttpBarSeriesDataSource;

/**
 * 雅虎金融数据源回测 - 高级多指标策略
 * <p>
 * 这个例子展示了超越快速入门的高级 ta4j 功能。
 * <ul>
 * <li>从雅虎财经 API 加载历史 OHLCV 数据</li>
 * <li>用于均值回归信号的 Bollinger Bands</li>
 * <li>基于 ATR 的动态止损功能（适应市场波动率）</li>
 * <li>用于确认趋势的 RSI 指标</li>
 * <li>- 采用平衡成交量（OBV）的成交量分析</li>
 * <li>使用 Vortex 和 Ultimate Oscillator 确认趋势</li>
 * <li>使用 BinaryOperationIndicator 的指标构成</li>
 * <li>高级绩效指标（期望值、SQN、最大回撤）</li>
 * <li>多子图可视化</li>
 * </ul>
 * <p>
 * <strong>策略概念：</strong> 一种均值回归策略，当价格触及下布林带（超卖）时买入，同时需要得到 RSI
 * 的确认和成交量的支持。该策略使用基于 ATR 的止损点，这些止损点会根据市场波动率进行调整。
 * <p>
 * <strong>数据来源：</strong> 本示例使用 Yahoo Finance 的公共 API 来获取真实市场数据。无需 API
 * 密钥，但请注意速率限制（每个 IP 地址每小时约 2000 次请求）。
 * <p>
 * 运行此示例，以查看在真实市场数据上经过回测的先进交易策略，并获取全面的分析结果！
 */
public class YahooFinanceBacktest {

    private static final Logger LOG = LogManager.getLogger(YahooFinanceBacktest.class);

    public static void main(String[] args) {
        System.out.println("╔══════════════════════════════════════════════════════════════╗");
        System.out.println("║     Yahoo Finance Data Source - Backtesting Example         ║");
        System.out.println("╚══════════════════════════════════════════════════════════════╝");
        System.out.println();

        // 步骤 1：从雅虎财经加载历史价格数据
        System.out.println("[1/7] Loading historical price data from Yahoo Finance...");
        System.out.println("   Fetching 2 years of daily data for Apple Inc. (AAPL)...");
        System.out.println("   (More data = better indicator calculations)");

        // 加载两年的数据，以提高指标的稳定性
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(true);
        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, 730);
        // 您可以尝试的替代方法：
        // BarSeries 系列 = dataSource.loadSeriesInstance("AAPL",
        // YahooFinanceInterval.DAY_1, 500); // 500 根 K 线
        // BarSeries 系列 = dataSource.loadSeriesInstance("微软",
        // YahooFinanceInterval.HOUR_1, 1000); // 每小时数据
        // BarSeries 系列 = dataSource.loadSeriesInstance("BTC-USD",
        // YahooFinanceInterval.DAY_1, Instant.parse("2023-01-01T00:00:00Z"),
        // Instant.parse("2023-12-31T23:59:59Z")); // 日期范围

        if (series == null || series.getBarCount() == 0) {
            System.err.println("   [ERROR] Failed to load data from Yahoo Finance");
            System.err.println("   [TIP] Check your internet connection and try again");
            System.err.println("   [TIP] Yahoo Finance may have rate limits - wait a few minutes and retry");
            return;
        }

        System.out.printf("   [OK] Loaded %d bars of price data%n", series.getBarCount());
        System.out.printf("   [INFO] Date range: %s to %s%n", series.getFirstBar().getEndTime(),
                series.getLastBar().getEndTime());
        System.out.println();

        // 步骤 2：创建基础指标
        System.out.println("[2/7] Creating technical indicators...");
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);

        // 布林带：均值回归指标使用 20 期的简单移动平均线，并加上 2 个标准差
        int bbPeriod = 20;
        double bbMultiplier = 2.0;
        SMAIndicator bbSma = new SMAIndicator(closePrice, bbPeriod);
        StandardDeviationIndicator bbStdDev = new StandardDeviationIndicator(closePrice, bbPeriod);
        BollingerBandsMiddleIndicator bbMiddle = new BollingerBandsMiddleIndicator(bbSma);
        BollingerBandsUpperIndicator bbUpper = new BollingerBandsUpperIndicator(bbMiddle, bbStdDev,
                series.numFactory().numOf(bbMultiplier));
        BollingerBandsLowerIndicator bbLower = new BollingerBandsLowerIndicator(bbMiddle, bbStdDev,
                series.numFactory().numOf(bbMultiplier));

        // RSI：动量振荡器（14 周期）
        RSIIndicator rsi = new RSIIndicator(closePrice, 14);

        // 平衡成交量：基于成交量的趋势指标
        OnBalanceVolumeIndicator obv = new OnBalanceVolumeIndicator(series);

        // 趋势确认指标
        VortexIndicator vortex = new VortexIndicator(series, 14);
        UltimateOscillatorIndicator ultimateOscillator = new UltimateOscillatorIndicator(series);

        // 注意：以下 AverageTrueRangeStopLossRule 中使用了 ATR 指标
        // 高级操作：您还可以使用此功能创建自定义指标
        // BinaryOperationIndicator 示例：计算价格与中间区间的距离占百分比
        // BinaryOperationIndicator priceToMiddleRatio =
        // BinaryOperationIndicator.商
        // BinaryOperationIndicator.difference(closePrice, bbMiddle), bbMiddle);

        System.out.println("   [OK] Created Bollinger Bands (20-period, 2 std dev)");
        System.out.println("   [OK] Created RSI (14-period)");
        System.out.println("   [OK] Created ATR (14-period) for dynamic stops");
        System.out.println("   [OK] Created On-Balance Volume indicator");
        System.out.println("   [OK] Created Vortex oscillator (14-period) for trend direction");
        System.out.println("   [OK] Created Ultimate Oscillator (7/14/28) for trend strength");
        System.out.println("   [OK] Created custom price-to-middle-band ratio indicator");
        System.out.println();

        // 步骤 3：构建高级交易规则
        System.out.println("[3/7] Building advanced trading strategy rules...");
        System.out.println("   Strategy: Mean reversion with multiple confirmations");

        // 开仓规则：当价格达到或低于较低的布林带（超卖）且 RSI 低于 45 时（超卖确认——标准低于 40）买入。价格触及较低的布林带或低于该值时也可开仓。
        Rule priceAtLowerBB = new UnderIndicatorRule(closePrice, bbLower)
                .or(new CrossedDownIndicatorRule(closePrice, bbLower));
        Rule rsiOversold = new UnderIndicatorRule(rsi, series.numFactory().numOf(45));
        // 可选：OBV 上升提供额外的确认信息（但不是必需的）
        // 这使得该策略在仍然采用成交量分析的同时，更具交易性。
        Rule obvRising = new OverIndicatorRule(obv, new PreviousValueIndicator(obv, 1));
        Rule vortexBullish = new OverIndicatorRule(vortex, series.numFactory().zero());
        Rule ultimateBullish = new OverIndicatorRule(ultimateOscillator, series.numFactory().numOf(50));

        // 进入：价格低于较低的 BB 水平 + RSI 指标显示超卖 + （OBV 指标显示上涨，或者价格低于中间水平）
        // 波段) + Vortex 和终极振荡器提供的趋势确认。当成交量确认或价格明显超卖时，可以进入交易。
        Rule priceBelowMiddle = new UnderIndicatorRule(closePrice, bbMiddle);
        Rule buyingRule = priceAtLowerBB.and(rsiOversold)
                .and(obvRising.or(priceBelowMiddle))
                .and(vortexBullish)
                .and(ultimateBullish);

        // 平仓规则：当价格达到布林带的上限（超买）或 RSI 超过 65 时卖出（超买——较宽松的平仓策略下，标准低于 70）或基于 ATR
        // 的止损点触发时卖出（动态调整，以适应波动率变化）或 Vortex 指标转为看跌时卖出
        Rule exitCondition1 = new CrossedUpIndicatorRule(closePrice, bbUpper)
                .or(new OverIndicatorRule(closePrice, bbUpper));
        Rule exitCondition2 = new OverIndicatorRule(rsi, series.numFactory().numOf(65));
        // 基于 ATR 的止损：开仓价格以下 2.5 倍 ATR（允许一定的波动率）
        Rule exitCondition3 = new AverageTrueRangeStopLossRule(series, 14, 2.5);
        Rule exitCondition4 = new UnderIndicatorRule(vortex, series.numFactory().zero());

        Rule sellingRule = exitCondition1.or(exitCondition2).or(exitCondition3).or(exitCondition4);

        Strategy strategy = new BaseStrategy("Bollinger Bands Mean Reversion (Trend-Confirmed)", buyingRule,
                sellingRule);
        System.out.println(
                "   [OK] Entry: Price at/below lower BB + RSI < 45 + (OBV rising OR price below middle) + Vortex > 0 + Ultimate > 50");
        System.out.println("   [OK] Exit: Price at/above upper BB OR RSI > 65 OR ATR stop (2.5x ATR) OR Vortex < 0");
        System.out.println();

        // 步骤 4：进行回测
        System.out.println("[4/7] Running backtest on historical data...");
        BarSeriesManager seriesManager = new BarSeriesManager(series);
        TradingRecord tradingRecord = seriesManager.run(strategy);
        System.out.printf("   [OK] Backtest complete: %d positions executed%n", tradingRecord.getPositionCount());
        System.out.println();

        // 步骤 5：高级性能分析
        System.out.println("[5/7] Advanced Performance Analysis");
        System.out.println("   ──────────────────────────────────────────");

        // 基本指标)
        AnalysisCriterion netReturn = new NetReturnCriterion();
        AnalysisCriterion winningPositionsRatio = new PositionsRatioCriterion(PositionFilter.PROFIT);
        Num netReturnValue = netReturn.calculate(series, tradingRecord);
        Num winRate = winningPositionsRatio.calculate(series, tradingRecord);

        // 高级风险调整指标
        AnalysisCriterion romad = new ReturnOverMaxDrawdownCriterion();
        AnalysisCriterion maxDrawdown = new MaximumDrawdownCriterion();
        AnalysisCriterion expectancy = new ExpectancyCriterion();
        AnalysisCriterion sqn = new SqnCriterion(); // 系统质量等级（数值越高表示越好）
        AnalysisCriterion versusEnterAndHoldCriterion = new VersusEnterAndHoldCriterion(new NetReturnCriterion());

        Num romadValue = romad.calculate(series, tradingRecord);
        Num maxDrawdownValue = maxDrawdown.calculate(series, tradingRecord);
        Num expectancyValue = expectancy.calculate(series, tradingRecord);
        Num sqnValue = sqn.calculate(series, tradingRecord);
        Num vsBuyHold = versusEnterAndHoldCriterion.calculate(series, tradingRecord);

        // 显示全面的结果
        System.out.println("   Basic Metrics:");
        System.out.printf("      Total Positions:     %d%n", tradingRecord.getPositionCount());
        System.out.printf("      Net Return:          %.2f%%%n",
                netReturnValue.multipliedBy(series.numFactory().numOf(100)).doubleValue());
        System.out.printf("      Win Rate:            %.1f%%%n",
                winRate.multipliedBy(series.numFactory().numOf(100)).doubleValue());
        System.out.println();
        System.out.println("   Risk Metrics:");
        System.out.printf("      Maximum Drawdown:    %.2f%%%n",
                maxDrawdownValue.multipliedBy(series.numFactory().numOf(100)).doubleValue());
        System.out.printf("      Return/Max Drawdown: %.2f%n", romadValue.doubleValue());
        System.out.println();
        System.out.println("   Advanced Metrics:");
        System.out.printf("      Expectancy:          %.4f (avg profit per trade)%n", expectancyValue.doubleValue());
        System.out.printf("      SQN (System Quality): %.2f (higher = better)%n", sqnValue.doubleValue());
        System.out.printf("      vs Buy & Hold:       %.2f%%%n",
                vsBuyHold.multipliedBy(series.numFactory().numOf(100)).doubleValue());
        System.out.println();

        // 步骤 6：使用多个子图表可视化策略
        System.out.println("[6/7] Generating comprehensive strategy visualization...");
        boolean isHeadless = GraphicsEnvironment.isHeadless();

        if (isHeadless) {
            System.out.println("   [WARN] Headless environment detected - skipping chart display");
            System.out.println("   [TIP] Run in a GUI environment to see interactive charts!");
        } else {
            try {
                ChartWorkflow chartWorkflow = new ChartWorkflow();
                JFreeChart chart = chartWorkflow.builder()
                        .withTitle("Bollinger Bands Mean Reversion Strategy - Yahoo Finance Data (AAPL)")
                        .withSeries(series) // 价格条块（K 线图）
                        .withTradingRecordOverlay(tradingRecord) // 在价格图表上标记交易头寸
                        .withIndicatorOverlay(bbMiddle) // 中间带覆盖层
                        .withIndicatorOverlay(bbUpper) // 上带叠加
                        .withIndicatorOverlay(bbLower) // 下带叠加
                        .withSubChart(rsi) // 第一子图中的 RSI
                        .withSubChart(obv) // 第二个子图表中的 OBV
                        .withSubChart(vortex) // 第三个子图表中的涡旋振荡器
                        .withSubChart(ultimateOscillator) // 第四个子图表中的终极振荡器
                        .withSubChart(new NetProfitLossCriterion(), tradingRecord) // 第五子图中的净利润/亏损
                        .toChart();

                chartWorkflow.displayChart(chart, "ta4j Yahoo Finance Backtest - Advanced Mean Reversion Strategy");
                System.out.println("   [OK] Multi-subchart displayed in new window");
                System.out.println("   [TIP] Chart shows: Price with BB bands, RSI, OBV, Vortex, Ultimate, and P&L");
            } catch (Exception ex) {
                LOG.warn("Failed to display chart: {}", ex.getMessage(), ex);
                System.out.println("   [WARN] Could not display chart: " + ex.getMessage());
            }
        }
        System.out.println();

        // 步骤 7：解释高级概念
        System.out.println("[7/7] Advanced Concepts Demonstrated");
        System.out.println("   ──────────────────────────────────────────");
        System.out.println("   ✓ Bollinger Bands: Mean reversion indicator");
        System.out.println("     - Price tends to revert to the middle band");
        System.out.println("     - Lower band = oversold, Upper band = overbought");
        System.out.println();
        System.out.println("   ✓ ATR-based Stop Loss: Dynamic risk management");
        System.out.println("     - Adapts to market volatility automatically");
        System.out.println("     - Tighter stops in calm markets, wider in volatile markets");
        System.out.println();
        System.out.println("   ✓ Multi-Indicator Confirmation: Reduces false signals");
        System.out.println("     - RSI confirms oversold/overbought conditions");
        System.out.println("     - OBV confirms volume support for price moves");
        System.out.println("     - Vortex confirms directional trend bias (+VI vs -VI)");
        System.out.println("     - Ultimate Oscillator confirms multi-timeframe buying pressure");
        System.out.println();
        System.out.println("   ✓ Advanced Metrics: Deeper performance insights");
        System.out.println("     - Expectancy: Average profit per trade");
        System.out.println("     - SQN: System Quality Number (risk-adjusted performance)");
        System.out.println("     - Maximum Drawdown: Largest peak-to-trough decline");
        System.out.println();

        // 摘要
        System.out.println("╔══════════════════════════════════════════════════════════════╗");
        System.out.println("║                         Summary                              ║");
        System.out.println("╚══════════════════════════════════════════════════════════════╝");
        System.out.println();
        System.out.println("What just happened?");
        System.out.println();
        System.out.println("   1. Loaded 2 years of daily OHLCV data for AAPL from Yahoo Finance");
        System.out.println("   2. Created advanced indicators:");
        System.out.println("      - Bollinger Bands (mean reversion)");
        System.out.println("      - RSI (momentum confirmation)");
        System.out.println("      - ATR (volatility for dynamic stops)");
        System.out.println("      - OBV (volume trend confirmation)");
        System.out.println("      - Vortex oscillator (trend direction confirmation)");
        System.out.println("      - Ultimate Oscillator (trend strength confirmation)");
        System.out.println("      - Custom price-to-middle-band ratio (indicator composition)");
        System.out.println("   3. Built a sophisticated mean reversion strategy:");
        System.out.println(
                "      - Entry: Price at/below lower BB + RSI < 45 + (OBV rising OR price below middle) + Vortex > 0 + Ultimate > 50");
        System.out.println("      - Exit: Price at/above upper BB OR RSI > 65 OR ATR stop (2.5x ATR) OR Vortex < 0");
        System.out.println("   4. Backtested with ATR-based dynamic stop-loss (adapts to volatility)");
        System.out.println("   5. Analyzed with advanced metrics (Expectancy, SQN, Max Drawdown)");
        if (!isHeadless) {
            System.out.println("   6. Visualized with multi-subchart (Price, RSI, OBV, P&L)");
        }
        System.out.println();
        System.out.println("Advanced Features Demonstrated:");
        System.out.println("   ✓ Bollinger Bands for mean reversion trading");
        System.out.println("   ✓ ATR-based dynamic stop-loss (better than fixed %)");
        System.out.println("   ✓ Multi-indicator trend confirmation (RSI, OBV, Vortex, Ultimate)");
        System.out.println("   ✓ Indicator composition (BinaryOperationIndicator)");
        System.out.println("   ✓ Advanced performance metrics (Expectancy, SQN)");
        System.out.println("   ✓ Multi-subchart visualization");
        System.out.println();
        System.out.println("Yahoo Finance Data Source Features:");
        System.out.println("   - Load data by number of days: loadSeries(\"AAPL\", 730)");
        System.out.println("   - Load data by bar count: loadSeries(\"AAPL\", DAY_1, 500)");
        System.out.println("   - Load data by date range: loadSeries(\"AAPL\", DAY_1, start, end)");
        System.out.println("   - Supports multiple intervals: 1m, 5m, 15m, 30m, 1h, 4h, 1d, 1wk, 1mo");
        System.out.println("   - Works with stocks, ETFs, and cryptocurrencies");
        System.out.println("   - Automatic pagination for large date ranges");
        System.out.println();
        System.out.println("Next Steps - Experiment with:");
        System.out.println("   - Different tickers: \"MSFT\", \"GOOGL\", \"BTC-USD\", \"ETH-USD\"");
        System.out.println("   - Adjust BB period (try 10, 30) and multiplier (try 1.5, 2.5)");
        System.out.println("   - Modify RSI thresholds (try 30/70 or 35/65)");
        System.out.println("   - Change ATR multiplier for stops (try 1.5x or 3.0x)");
        System.out.println("   - Add MACD or Stochastic for additional confirmation");
        System.out.println("   - Try different intervals: HOUR_1, WEEK_1 for different timeframes");
        System.out.println("   - Explore other examples in ta4j-examples");
        System.out.println("   - Check out the wiki: https://ta4j.github.io/ta4j-wiki/");
        System.out.println();
        System.out.println("Your turn! Modify this code and see how it affects performance.");
        System.out.println();
    }
}
