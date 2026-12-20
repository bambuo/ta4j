/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.backtesting;

import java.awt.GraphicsEnvironment;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jfree.chart.JFreeChart;
import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseStrategy;
import org.ta4j.core.Rule;
import org.ta4j.core.Strategy;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.backtest.BarSeriesManager;
import org.ta4j.core.criteria.LinearTransactionCostCriterion;
import org.ta4j.core.num.Num;
import org.ta4j.core.criteria.ValueAtRiskCriterion;
import org.ta4j.core.criteria.pnl.GrossProfitLossCriterion;
import org.ta4j.core.criteria.pnl.GrossReturnCriterion;
import org.ta4j.core.criteria.pnl.NetProfitLossCriterion;
import org.ta4j.core.criteria.pnl.NetReturnCriterion;
import org.ta4j.core.criteria.pnl.NetAverageProfitCriterion;
import org.ta4j.core.criteria.pnl.NetAverageLossCriterion;
import org.ta4j.core.criteria.pnl.MaxConsecutiveLossCriterion;
import org.ta4j.core.criteria.pnl.MaxConsecutiveProfitCriterion;
import org.ta4j.core.indicators.MACDIndicator;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.keltner.KeltnerChannelFacade;
import org.ta4j.core.indicators.volume.MoneyFlowIndexIndicator;
import org.ta4j.core.indicators.volume.VWAPIndicator;
import org.ta4j.core.rules.CrossedDownIndicatorRule;
import org.ta4j.core.rules.CrossedUpIndicatorRule;
import org.ta4j.core.rules.OverIndicatorRule;
import org.ta4j.core.rules.StopGainRule;
import org.ta4j.core.rules.TrailingStopLossRule;
import org.ta4j.core.rules.UnderIndicatorRule;
import ta4jexamples.charting.workflow.ChartWorkflow;
import ta4jexamples.datasources.CoinbaseHttpBarSeriesDataSource;

/**
 * Coinbase 数据来源回测 - 高级风险管理 &amp; 交易成本
 * <p>
 * 这个例子展示了专注于实际交易考虑的高级 Ta4j 功能：
 * <ul>
 * <li>从 Coinbase 高级交易 API 加载历史 OHLCV 数据</li>
 * <li>移动平均线收敛与发散（MACD）结合信号线和直方图</li>
 * <li>凯尔特纳通道（替代布林带，使用 ATR 指标）</li>
 * <li>VWAP（成交量加权平均价格）——对加密货币交易至关重要</li>
 * <li>- 资金流量指数（MFI）——基于成交量加权的 RSI</li>
 * <li>移动止损 - 跟随价格上涨的动态止损</li>
 * <li>止盈规则，用于设置盈利目标</li>
 * <li>交易成本分析——实际中的费用影响</li>
 * <li>风险值（VaR）- 风险量化</li>
 * <li>毛额与净额的指标对比——理解差异</li>
 * <li>多种策略的比较</li>
 * </ul>
 * <p>
 * <strong>策略概念：</strong> 一种趋势跟随策略，采用 MACD 交叉点以及 Keltner 通道进行确认，以 VWAP
 * 作为开仓时机，并采用先进的风险管理手段，包括移动止损和获利目标。
 * <p>
 * <strong>数据来源：</strong> 本示例使用 Coinbase 的公共市场数据 API 来获取真实的加密货币数据。无需 API
 * 密钥，但请注意速率限制（每个请求最多 350 个数据点，数据会自动分页）。
 * <p>
 * <strong>关键要点：</strong> 这个例子强调了实际交易中对交易成本的重要性。请注意，毛收益与扣除费用后的净收益之间存在显著差异！
 */
public class CoinbaseBacktest {

    private static final Logger LOG = LogManager.getLogger(CoinbaseBacktest.class);

    public static void main(String[] args) {
        System.out.println("╔══════════════════════════════════════════════════════════════╗");
        System.out.println("║     Coinbase Data Source - Advanced Risk Management          ║");
        System.out.println("╚══════════════════════════════════════════════════════════════╝");
        System.out.println();

        // 步骤 1：从 Coinbase 加载历史价格数据
        System.out.println("[1/8] Loading historical price data from Coinbase...");
        System.out.println("   Fetching 1 year of daily data for Bitcoin (BTC-USD)...");
        System.out.println("   (Crypto markets are 24/7 - perfect for trend strategies)");

        // 加载 1 年的日数据
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(true);
        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, 365);
        // 您可以尝试的替代方法：
        // BarSeries 系列 = dataSource.loadSeriesInstance("ETH-USD")
        // CoinbaseInterval.ONE_DAY, 500); // 500 根 K 线
        // BarSeries 系列 = dataSource.loadSeriesInstance("BTC-USD",
        // CoinbaseInterval.FOUR_HOUR, 1000); // 4 小时数据
        // BarSeries 系列 = dataSource.loadSeriesInstance("ETH-USD")
        // CoinbaseInterval.ONE_DAY, Instant.parse("2023-01-01T00:00:00Z"),
        // Instant.parse("2023-12-31T23:59:59Z")); // 日期范围

        if (series == null || series.getBarCount() == 0) {
            System.err.println("   [ERROR] Failed to load data from Coinbase");
            System.err.println("   [TIP] Check your internet connection and try again");
            System.err.println("   [TIP] Coinbase API may have rate limits - wait a few minutes and retry");
            return;
        }

        System.out.printf("   [OK] Loaded %d bars of price data%n", series.getBarCount());
        System.out.printf("   [INFO] Date range: %s to %s%n", series.getFirstBar().getEndTime(),
                series.getLastBar().getEndTime());
        System.out.println();

        // 步骤 2：创建高级指标
        System.out.println("[2/8] Creating advanced technical indicators...");
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);

        // MACD：趋势跟随动量指标
        // MACD = 12 周期 EMA - 26 周期 EMA
        // 信号 = MACD 的 9 周期 EMA
        // 直方图 = MACD - 信号线
        MACDIndicator macd = new MACDIndicator(closePrice, 12, 26);
        EMAIndicator macdSignal = macd.getSignalLine(9);
        // 直方图：MACD 与信号线之间的差值
        // 正直方图 = 看涨趋势，负直方图 = 看跌趋势
        org.ta4j.core.indicators.numeric.NumericIndicator macdHistogram = macd.getHistogram(9);

        // 凯尔特纳通道：基于波动率的通道，使用 ATR 指标。与布林带类似，但使用 ATR 而非标准差。对波动率的变化反应更为灵敏。
        KeltnerChannelFacade keltner = new KeltnerChannelFacade(series, 20, 10, 2.0);
        // keltner.middle() = 20 周期 EMA
        // keltner.upper() = 中间值 + (2.0 * 平均交易时间)
        // keltner.lower() = 中间值 - (2.0 * ATR)

        // VWAP：加权平均价格
        // 对加密货币交易至关重要——显示机构级的价格水平，通常起到支撑/阻力位的作用，利用所有可用的 K 线数据来计算 VWAP。
        VWAPIndicator vwap = new VWAPIndicator(series, series.getBarCount());

        // 资金流量指数：基于成交量的 RSI（0-100）
        // > 80 = 超买，< 20 = 超卖
        // 比 RSI 更可靠，因为它包含了成交量信息
        MoneyFlowIndexIndicator mfi = new MoneyFlowIndexIndicator(series, 14);

        System.out.println("   [OK] Created MACD (12, 26, 9) with signal line and histogram");
        System.out.println("   [OK] Created Keltner Channels (20 EMA, 10 ATR, 2.0 multiplier)");
        System.out.println("   [OK] Created VWAP (Volume-Weighted Average Price)");
        System.out.println("   [OK] Created Money Flow Index (14-period)");
        System.out.println();

        // 步骤 3：构建具有风险管理的趋势跟随策略
        System.out.println("[3/8] Building trend-following strategy with advanced risk management...");
        System.out.println("   Strategy: MACD crossover with Keltner Channel confirmation");

        // 开仓规则：当 MACD 突破信号线（看涨交叉）且价格高于 VWAP（机构支撑）且价格高于 Keltner 中间线（上升趋势）且 MFI 不超买（<
        // 80）时买入
        Rule macdBullishCrossover = new CrossedUpIndicatorRule(macd, macdSignal);
        Rule priceAboveVWAP = new OverIndicatorRule(closePrice, vwap);
        Rule priceAboveKeltnerMiddle = new OverIndicatorRule(closePrice, keltner.middle());
        Rule mfiNotOverbought = new UnderIndicatorRule(mfi, series.numFactory().numOf(80));

        Rule buyingRule = macdBullishCrossover.and(priceAboveVWAP).and(priceAboveKeltnerMiddle).and(mfiNotOverbought);

        // 平仓规则：当 MACD 跌破信号线（熊势交叉）时卖出，或触发 移动止损（保护利润），或触发 stop gain（以
        // 15%的价格点设置获利目标）时卖出，或者当价格跌至 Keltner 下轨以下时卖出（破位）。
        Rule macdBearishCrossover = new CrossedDownIndicatorRule(macd, macdSignal);
        // trailing stop：5%的 移动止损（随着价格上涨而向上移动）。这种策略通过随着价格上涨将止损点向上移动来保护利润
        TrailingStopLossRule trailingStop = new TrailingStopLossRule(closePrice, series.numFactory().numOf(5.0));
        // 获利目标：在 15%的涨幅时获利
        StopGainRule stopGain = new StopGainRule(closePrice, series.numFactory().numOf(15.0));
        Rule priceBelowKeltnerLower = new UnderIndicatorRule(closePrice, keltner.lower());

        Rule sellingRule = macdBearishCrossover.or(trailingStop).or(stopGain).or(priceBelowKeltnerLower);

        Strategy strategy = new BaseStrategy("MACD Trend Following (Risk Managed)", buyingRule, sellingRule);
        System.out.println("   [OK] Entry: MACD bullish crossover + Price > VWAP + Price > Keltner middle + MFI < 80");
        System.out.println(
                "   [OK] Exit: MACD bearish crossover OR 5% trailing stop OR 15% stop gain OR Price < Keltner lower");
        System.out.println();

        // 步骤 4：进行回测
        System.out.println("[4/8] Running backtest on historical data...");
        BarSeriesManager seriesManager = new BarSeriesManager(series);
        TradingRecord tradingRecord = seriesManager.run(strategy);
        System.out.printf("   [OK] Backtest complete: %d positions executed%n", tradingRecord.getPositionCount());
        System.out.println();

        // 步骤 5：考虑交易成本的绩效分析
        System.out.println("[5/8] Performance Analysis (WITH Transaction Costs)");
        System.out.println("   ──────────────────────────────────────────");

        // 交易成本参数（加密货币交易所常见）Coinbase 高级交易：0.4%的做市商费用，0.6%的接盘费用
        // 每笔交易使用 0.5%的平均值（0.005），即每次交易中的进出差额总计为 1%。
        double initialAmount = 10000.0; // $10,000 starting capital
        double feePercentage = 0.005; // 每笔交易 0.5%

        // 毛额指标（在交易成本之前）
        AnalysisCriterion grossReturn = new GrossReturnCriterion();
        AnalysisCriterion grossProfitLoss = new GrossProfitLossCriterion();
        Num grossReturnValue = grossReturn.calculate(series, tradingRecord);
        Num grossProfitLossValue = grossProfitLoss.calculate(series, tradingRecord);

        // 净指标（扣除交易成本后）
        AnalysisCriterion netReturn = new NetReturnCriterion();
        AnalysisCriterion netProfitLoss = new NetProfitLossCriterion();
        Num netReturnValue = netReturn.calculate(series, tradingRecord);
        Num netProfitLossValue = netProfitLoss.calculate(series, tradingRecord);

        // 交易成本
        LinearTransactionCostCriterion transactionCosts = new LinearTransactionCostCriterion(initialAmount,
                feePercentage);
        Num totalCosts = transactionCosts.calculate(series, tradingRecord);

        // 每笔交易的平均利润/亏损
        AnalysisCriterion avgProfit = new NetAverageProfitCriterion();
        AnalysisCriterion avgLoss = new NetAverageLossCriterion();
        Num avgProfitValue = avgProfit.calculate(series, tradingRecord);
        Num avgLossValue = avgLoss.calculate(series, tradingRecord);

        // 连续趋势
        AnalysisCriterion maxConsecutiveProfit = new MaxConsecutiveProfitCriterion();
        AnalysisCriterion maxConsecutiveLoss = new MaxConsecutiveLossCriterion();
        Num maxConsecutiveProfitValue = maxConsecutiveProfit.calculate(series, tradingRecord);
        Num maxConsecutiveLossValue = maxConsecutiveLoss.calculate(series, tradingRecord);

        // 风险指标
        ValueAtRiskCriterion var95 = new ValueAtRiskCriterion(0.95); // 95%的置信度水平
        Num var95Value = var95.calculate(series, tradingRecord);

        // 显示全面的结果
        System.out.println("   Gross Performance (Before Fees):");
        System.out.printf("      Gross Return:          %.2f%%%n",
                grossReturnValue.multipliedBy(series.numFactory().numOf(100)).doubleValue());
        System.out.printf("      Gross Profit/Loss:     $%.2f%n", grossProfitLossValue.doubleValue());
        System.out.println();
        System.out.println("   Transaction Costs:");
        System.out.printf("      Total Fees Paid:       $%.2f (%.2f%% of initial capital)%n", totalCosts.doubleValue(),
                totalCosts.dividedBy(series.numFactory().numOf(initialAmount))
                        .multipliedBy(series.numFactory().numOf(100))
                        .doubleValue());
        System.out.printf("      Fee per Trade:         %.2f%% (entry + exit)%n", feePercentage * 200);
        System.out.println();
        System.out.println("   Net Performance (After Fees):");
        System.out.printf("      Net Return:            %.2f%%%n",
                netReturnValue.multipliedBy(series.numFactory().numOf(100)).doubleValue());
        System.out.printf("      Net Profit/Loss:       $%.2f%n", netProfitLossValue.doubleValue());
        System.out.printf("      Impact of Fees:        %.2f%% (difference between gross and net)%n",
                grossReturnValue.minus(netReturnValue).multipliedBy(series.numFactory().numOf(100)).doubleValue());
        System.out.println();
        System.out.println("   Trade Statistics:");
        System.out.printf("      Average Profit:        $%.2f%n", avgProfitValue.doubleValue());
        System.out.printf("      Average Loss:          $%.2f%n", avgLossValue.doubleValue());
        System.out.printf("      Max Consecutive Wins:  %d%n", maxConsecutiveProfitValue.intValue());
        System.out.printf("      Max Consecutive Losses: %d%n", maxConsecutiveLossValue.intValue());
        System.out.println();
        System.out.println("   Risk Metrics:");
        System.out.printf("      Value at Risk (95%%):   %.2f%% (worst expected loss)%n",
                var95Value.multipliedBy(series.numFactory().numOf(100)).doubleValue());
        System.out.println();

        // 步骤 6：比较不同策略（有无移动止损的情况）
        System.out.println("[6/8] Strategy Comparison: With vs Without Trailing Stop");
        System.out.println("   ──────────────────────────────────────────");

        // 仅使用 MACD 交叉的没有 trailing stop 的策略
        Rule simpleBuyingRule = macdBullishCrossover.and(priceAboveVWAP);
        Rule simpleSellingRule = macdBearishCrossover.or(stopGain).or(priceBelowKeltnerLower);
        Strategy simpleStrategy = new BaseStrategy("MACD Simple (No Trailing Stop)", simpleBuyingRule,
                simpleSellingRule);

        TradingRecord simpleRecord = seriesManager.run(simpleStrategy);
        Num simpleNetReturn = netReturn.calculate(series, simpleRecord);
        Num strategyNetReturn = netReturn.calculate(series, tradingRecord);

        System.out.printf("   Simple Strategy (no trailing stop): %.2f%% net return%n",
                simpleNetReturn.multipliedBy(series.numFactory().numOf(100)).doubleValue());
        System.out.printf("   Risk-Managed Strategy (with trailing stop): %.2f%% net return%n",
                strategyNetReturn.multipliedBy(series.numFactory().numOf(100)).doubleValue());
        System.out.printf("   Difference: %.2f%%%n",
                strategyNetReturn.minus(simpleNetReturn).multipliedBy(series.numFactory().numOf(100)).doubleValue());
        System.out.println();

        // 步骤 7：可视化策略
        System.out.println("[7/8] Generating comprehensive strategy visualization...");
        boolean isHeadless = GraphicsEnvironment.isHeadless();

        if (isHeadless) {
            System.out.println("   [WARN] Headless environment detected - skipping chart display");
            System.out.println("   [TIP] Run in a GUI environment to see interactive charts!");
        } else {
            try {
                ChartWorkflow chartWorkflow = new ChartWorkflow();
                JFreeChart chart = chartWorkflow.builder()
                        .withTitle("MACD Trend Following Strategy - Coinbase Data (BTC-USD)")
                        .withSeries(series) // 价格条块（K 线图）
                        .withTradingRecordOverlay(tradingRecord) // 在价格图表上标记交易头寸
                        .withIndicatorOverlay(keltner.middle()) // 凯尔特纳中间带
                        .withIndicatorOverlay(keltner.upper()) // 凯尔特纳上带
                        .withIndicatorOverlay(keltner.lower()) // 凯尔特纳下带
                        .withIndicatorOverlay(vwap) // VWAP 叠加
                        .withSubChart(macd) // 第一个子图表中的 MACD
                        .withIndicatorOverlay(macdSignal) // MACD 信号线
                        .withSubChart(macdHistogram) // 第二子图中的 MACD 直方图
                        .withSubChart(mfi) // 第三子图中的资金流量指数
                        .withSubChart(new NetProfitLossCriterion(), tradingRecord) // 第四子图表中的净利润
                        .toChart();

                chartWorkflow.displayChart(chart, "ta4j Coinbase Backtest - MACD Trend Following with Risk Management");
                System.out.println("   [OK] Multi-subchart displayed in new window");
                System.out.println("   [TIP] Chart shows: Price with Keltner Channels & VWAP, MACD, MFI, and P&L");
            } catch (Exception ex) {
                LOG.warn("Failed to display chart: {}", ex.getMessage(), ex);
                System.out.println("   [WARN] Could not display chart: " + ex.getMessage());
            }
        }
        System.out.println();

        // 步骤 8：解释高级概念
        System.out.println("[8/8] Advanced Concepts Demonstrated");
        System.out.println("   ──────────────────────────────────────────");
        System.out.println("   ✓ MACD: Trend-following momentum indicator");
        System.out.println("     - Bullish crossover: MACD crosses above signal line");
        System.out.println("     - Histogram shows momentum strength");
        System.out.println();
        System.out.println("   ✓ Keltner Channels: Volatility-based price channels");
        System.out.println("     - Uses ATR instead of standard deviation (more responsive)");
        System.out.println("     - Upper/lower bands adapt to market volatility");
        System.out.println();
        System.out.println("   ✓ VWAP: Volume-Weighted Average Price");
        System.out.println("     - Critical for crypto trading (institutional levels)");
        System.out.println("     - Price above VWAP = bullish, below = bearish");
        System.out.println();
        System.out.println("   ✓ Trailing Stop Loss: Dynamic risk management");
        System.out.println("     - Follows price upward, protecting profits");
        System.out.println("     - More effective than fixed stop loss in trending markets");
        System.out.println();
        System.out.println("   ✓ Stop Gain: Take-profit targets");
        System.out.println("     - Locks in profits at predetermined levels");
        System.out.println("     - Prevents giving back gains in volatile markets");
        System.out.println();
        System.out.println("   ✓ Transaction Costs: Real-world impact");
        System.out.println("     - Gross returns vs Net returns (after fees)");
        System.out.println("     - Fees can significantly impact profitability");
        System.out.println("     - Always account for costs in backtesting!");
        System.out.println();
        System.out.println("   ✓ Value at Risk (VaR): Risk quantification");
        System.out.println("     - Measures worst expected loss at confidence level");
        System.out.println("     - Helps understand downside risk");
        System.out.println();
        System.out.println("   ✓ Gross vs Net Metrics: Understanding the difference");
        System.out.println("     - Gross: Before transaction costs");
        System.out.println("     - Net: After transaction costs (real-world)");
        System.out.println("     - Always use net metrics for real trading decisions");
        System.out.println();

        // 摘要
        System.out.println("╔══════════════════════════════════════════════════════════════╗");
        System.out.println("║                         Summary                              ║");
        System.out.println("╚══════════════════════════════════════════════════════════════╝");
        System.out.println();
        System.out.println("What just happened?");
        System.out.println();
        System.out.println("   1. Loaded 1 year of daily OHLCV data for BTC-USD from Coinbase");
        System.out.println("   2. Created advanced indicators:");
        System.out.println("      - MACD with signal line and histogram (trend momentum)");
        System.out.println("      - Keltner Channels (volatility-based channels)");
        System.out.println("      - VWAP (institutional price levels)");
        System.out.println("      - Money Flow Index (volume-weighted momentum)");
        System.out.println("   3. Built a trend-following strategy with risk management:");
        System.out.println("      - Entry: MACD bullish crossover + Price > VWAP + Price > Keltner middle + MFI < 80");
        System.out.println(
                "      - Exit: MACD bearish crossover OR 5% trailing stop OR 15% stop gain OR Price < Keltner lower");
        System.out.println("   4. Backtested with transaction costs (0.5% per trade)");
        System.out.println("   5. Analyzed gross vs net performance (impact of fees)");
        System.out.println("   6. Compared strategies (with/without trailing stop)");
        System.out.println("   7. Calculated risk metrics (Value at Risk)");
        if (!isHeadless) {
            System.out.println("   8. Visualized with multi-subchart (Price, MACD, MFI, P&L)");
        }
        System.out.println();
        System.out.println("Advanced Features Demonstrated:");
        System.out.println("   ✓ MACD with signal line and histogram");
        System.out.println("   ✓ Keltner Channels (ATR-based volatility bands)");
        System.out.println("   ✓ VWAP for institutional price levels");
        System.out.println("   ✓ Money Flow Index (volume-weighted RSI)");
        System.out.println("   ✓ Trailing Stop Loss (dynamic profit protection)");
        System.out.println("   ✓ Stop Gain (take-profit targets)");
        System.out.println("   ✓ Transaction cost analysis (real-world impact)");
        System.out.println("   ✓ Value at Risk (risk quantification)");
        System.out.println("   ✓ Gross vs Net metrics comparison");
        System.out.println("   ✓ Multiple strategy comparison");
        System.out.println();
        System.out.println("Coinbase Data Source Features:");
        System.out.println("   - Load data by number of days: loadSeries(\"BTC-USD\", 365)");
        System.out.println("   - Load data by bar count: loadSeries(\"BTC-USD\", ONE_DAY, 500)");
        System.out.println("   - Load data by date range: loadSeries(\"BTC-USD\", ONE_DAY, start, end)");
        System.out.println("   - Supports multiple intervals: 1m, 5m, 15m, 30m, 1h, 2h, 4h, 6h, 1d");
        System.out.println("   - Works with all Coinbase trading pairs (BTC-USD, ETH-USD, etc.)");
        System.out.println("   - Automatic pagination for large date ranges (350 candles per request)");
        System.out.println();
        System.out.println("Key Takeaways:");
        System.out.println("   • Transaction costs matter! Always use net returns for decisions.");
        System.out.println("   • Trailing stops protect profits better than fixed stops.");
        System.out.println("   • VWAP is critical for crypto trading (institutional levels).");
        System.out.println("   • Risk metrics (VaR) help quantify downside risk.");
        System.out.println("   • Gross vs Net metrics show the real impact of fees.");
        System.out.println();
        System.out.println("Next Steps - Experiment with:");
        System.out.println("   - Different cryptocurrencies: \"ETH-USD\", \"SOL-USD\", \"ADA-USD\"");
        System.out.println("   - Adjust MACD periods (try 8/21 or 19/39)");
        System.out.println("   - Modify trailing stop percentage (try 3% or 7%)");
        System.out.println("   - Change stop gain targets (try 10% or 20%)");
        System.out.println("   - Test different fee structures (0.1%, 0.25%, 1.0%)");
        System.out.println("   - Try different intervals: FOUR_HOUR, SIX_HOUR for shorter timeframes");
        System.out.println("   - Explore other examples in ta4j-examples");
        System.out.println("   - Check out the wiki: https://ta4j.github.io/ta4j-wiki/");
        System.out.println();
        System.out.println("Your turn! Modify this code and see how transaction costs affect profitability.");
        System.out.println();
    }
}
