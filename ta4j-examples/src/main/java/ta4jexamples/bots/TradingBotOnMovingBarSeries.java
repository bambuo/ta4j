/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.bots;

import java.time.Duration;
import java.time.Instant;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseStrategy;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Strategy;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.bars.TimeBarBuilder;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.rules.OverIndicatorRule;
import org.ta4j.core.rules.UnderIndicatorRule;

import ta4jexamples.datasources.BitStampCsvTradesFileBarSeriesDataSource;

/**
 * 在实时、动态变化的 {@link BarSeries} 上运行的交易机器人的示例。
 *
 * 此示例模拟了实时交易环境：
 * <ul>
 * <li>该策略会针对每个 Tick/迭代的最新一根 K 线进行评估。</li>
 * <li>该机器人保持一个 {@link BaseTradingRecord}，并使用 {@link Trade.TradeType}
 * 的进入/平仓信号进行更新。</li>
 * <li>该系列数据不断被新模拟的刻痕所填充，模拟了实时数据流动。</li>
 * </ul>
 */
public class TradingBotOnMovingBarSeries {

    private static final Logger LOG = LogManager.getLogger(TradingBotOnMovingBarSeries.class);

    /**
     * 最后一根 K 线的收盘价
     */
    private static Num LAST_BAR_CLOSE_PRICE;
    /**
     * 最后一个生成的 K 线的结束时间
     */
    private static Instant LAST_BAR_END_TIME;

    /**
     * 构建移动 K 线序列（即仅保留第 maxBarCount 条最后的 K 线）
     *
     * @param maxBarCount K 线序列中最多保留的 K 线数量
     * @return 一个移动 K 线序列
     */
    private static BarSeries initMovingBarSeries(int maxBarCount) {
        BarSeries series = BitStampCsvTradesFileBarSeriesDataSource.loadBitstampSeries();
        // 将 K 线数量限制为 maxBarCount
        series.setMaximumBarCount(maxBarCount);
        LAST_BAR_CLOSE_PRICE = series.getBar(series.getEndIndex()).getClosePrice();
        LAST_BAR_END_TIME = series.getBar(series.getEndIndex()).getEndTime();
        LOG.debug("Initial bar count: {} (limited to {}), close price = {}", series.getBarCount(), maxBarCount,
                LAST_BAR_CLOSE_PRICE);
        return series;
    }

    /**
     * @param series K 线序列
     * @return 虚拟策略
     */
    private static Strategy buildStrategy(BarSeries series) {
        if (series == null) {
            throw new IllegalArgumentException("Series cannot be null");
        }

        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        SMAIndicator sma = new SMAIndicator(closePrice, 12);

        // 信号：当收盘价超过短期支撑线时买入；当收盘价超过短期支撑线时卖出。
        Strategy buySellSignals = new BaseStrategy(new OverIndicatorRule(sma, closePrice),
                new UnderIndicatorRule(sma, closePrice));
        return buySellSignals;
    }

    /**
     * 在最小值和最大值之间生成一个随机小数。
     *
     * @param min 最低界限
     * @param max 最高界限
     * @return 一个介于最小值和最大值之间的随机小数
     */
    private static Num randDecimal(Num min, Num max) {
        Num randomDecimal = null;
        if (min != null && max != null && min.isLessThan(max)) {
            Num range = max.minus(min);
            Num position = range.multipliedBy(DecimalNum.valueOf(Math.random()));
            randomDecimal = min.plus(position);
        }
        return randomDecimal;
    }

    /**
     * 使用系统时钟生成随机 K 线
     *
     * @return 一个随机 K 线
     */
    private static Bar generateRandomBar() {
        return generateRandomBar(Instant::now);
    }

    /**
     * 根据提供的时钟值生成随机的 K 线。重复或过期的时钟值会每次递增一个纳秒，因此每个生成的 K 线都可以继续添加到系列中。
     *
     * @param timestampSource 候选 K 线的来源结束时间
     * @return 一个随机 K 线
     */
    static Bar generateRandomBar(final Supplier<Instant> timestampSource) {
        final Num maxRange = DecimalNum.valueOf("0.03"); // 3.0%
        Num openPrice = LAST_BAR_CLOSE_PRICE;
        Num lowPrice = openPrice.minus(maxRange.multipliedBy(DecimalNum.valueOf(Math.random())));
        Num highPrice = openPrice.plus(maxRange.multipliedBy(DecimalNum.valueOf(Math.random())));
        Num closePrice = randDecimal(lowPrice, highPrice);
        LAST_BAR_CLOSE_PRICE = closePrice;
        Instant endTime = timestampSource.get();
        if (LAST_BAR_END_TIME != null && !endTime.isAfter(LAST_BAR_END_TIME)) {
            endTime = LAST_BAR_END_TIME.plusNanos(1);
        }
        LAST_BAR_END_TIME = endTime;
        return new TimeBarBuilder(DecimalNumFactory.getInstance()).amount(1)
                .volume(1)
                .timePeriod(Duration.ofDays(1))
                .endTime(endTime)
                .openPrice(openPrice)
                .highPrice(highPrice)
                .lowPrice(lowPrice)
                .closePrice(closePrice)
                .build();
    }

    public static void main(String[] args) throws InterruptedException {
        runSimulation(50, Duration.ofMillis(30));
    }

    static void runSimulation(int iterationCount, Duration tickDelay) throws InterruptedException {
        runSimulation(iterationCount, tickDelay, () -> initMovingBarSeries(20),
                TradingBotOnMovingBarSeries::generateRandomBar);
    }

    static void runSimulation(int iterationCount, Duration tickDelay, Supplier<BarSeries> seriesSupplier,
            Supplier<Bar> barSupplier) throws InterruptedException {
        if (iterationCount < 0) {
            throw new IllegalArgumentException("Iteration count cannot be negative");
        }
        if (tickDelay == null || tickDelay.isNegative()) {
            throw new IllegalArgumentException("Tick delay cannot be null or negative");
        }

        LOG.debug("********************** Initialization **********************");
        // 获取 K 线序列
        BarSeries series = seriesSupplier.get();
        Bar lastBar = series.getBar(series.getEndIndex());
        LAST_BAR_CLOSE_PRICE = lastBar.getClosePrice();
        LAST_BAR_END_TIME = lastBar.getEndTime();

        // 构建交易策略
        Strategy strategy = buildStrategy(series);

        // 初始化交易历史记录
        TradingRecord tradingRecord = new BaseTradingRecord();
        LOG.debug("************************************************************");

        /*
         * 在配置指定的下一根 K 线上运行策略。
         */
        for (int i = 0; i < iterationCount; i++) {

            // 新的一根 K 线
            if (!tickDelay.isZero()) {
                Thread.sleep(tickDelay.toMillis());
            }
            Bar newBar = barSupplier.get();
            LOG.debug("------------------------------------------------------\nBar {} added, close price = {}", i,
                    newBar.getClosePrice().doubleValue());
            series.addBar(newBar);

            int endIndex = series.getEndIndex();
            if (strategy.shouldEnter(endIndex)) {
                // 我们的策略应该进入
                LOG.debug("Strategy should ENTER on {}", endIndex);
                boolean entered = tradingRecord.enter(endIndex, newBar.getClosePrice(), DecimalNum.valueOf(10));
                if (entered) {
                    Trade entry = tradingRecord.getLastEntry();
                    LOG.debug("Entered on {} (price={}, amount={})", entry.getIndex(),
                            entry.getNetPrice().doubleValue(), entry.getAmount().doubleValue());
                }
            } else if (strategy.shouldExit(endIndex)) {
                // 我们的策略应该进行平仓操作
                LOG.debug("Strategy should EXIT on {}", endIndex);
                boolean exited = tradingRecord.exit(endIndex, newBar.getClosePrice(), DecimalNum.valueOf(10));
                if (exited) {
                    Trade exit = tradingRecord.getLastExit();
                    LOG.debug("Exited on {} (price={}, amount={})", exit.getIndex(), exit.getNetPrice().doubleValue(),
                            exit.getAmount().doubleValue());
                }
            }
        }
    }
}
