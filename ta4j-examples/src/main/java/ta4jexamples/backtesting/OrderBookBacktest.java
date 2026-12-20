/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.backtesting;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.BaseOrderBook;
import org.ta4j.core.BaseStrategy;
import org.ta4j.core.OrderBook;
import org.ta4j.core.OrderBookLevel;
import org.ta4j.core.Rule;
import org.ta4j.core.Strategy;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.backtest.BarSeriesManager;
import org.ta4j.core.backtest.TradeOnNextOpenModel;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.orderbook.OrderBookImbalanceIndicator;
import org.ta4j.core.indicators.orderbook.OrderBookIndicator;
import org.ta4j.core.indicators.orderbook.OrderBookSpreadIndicator;
import org.ta4j.core.num.NumFactory;
import org.ta4j.core.rules.OverIndicatorRule;
import org.ta4j.core.rules.UnderIndicatorRule;
import org.ta4j.core.rules.orderbook.OrderBookReadyRule;

/**
 * 从可获取的L2 快照和价格过滤器中获取的离线 K 线关闭信号。成交操作使用下一根 K
 * 线的开盘价，而不使用捕获的最佳报价。没有书籍浏览、排队、部分成交或延迟等模拟现象。特定场所的报价信息必须首先将价格、数量单位、可用时间戳和同步状态进行标准化，然后才能转换为不可更改的书籍格式。
 *
 * @since 0.28.1
 */
public final class OrderBookBacktest {
    private static final Logger LOG = LogManager.getLogger(OrderBookBacktest.class);

    private OrderBookBacktest() {
    }

    /**
     * 在不使用交易所凭证或网络访问的情况下运行确定性示例。
     *
     * @param args 未使用
     * @since 0.28.1
     */
    public static void main(String[] args) {
        BarSeries series = new BaseBarSeriesBuilder().withName("synthetic L2 market").build();
        NumFactory factory = series.numFactory();
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        List<OrderBook> history = new ArrayList<>();
        int[] closes = { 100, 102, 104, 103, 99, 98 };
        for (int index = 0; index < closes.length; index++) {
            Instant closeTime = start.plusSeconds((index + 1) * 60L);
            int price = closes[index];
            series.barBuilder()
                    .timePeriod(Duration.ofMinutes(1))
                    .endTime(closeTime)
                    .openPrice(price - 1)
                    .highPrice(price + 1)
                    .lowPrice(price - 2)
                    .closePrice(price)
                    .volume(100)
                    .add();
            // 到达先于决策。仅交易所时间本身并不具备资格。
            history.add(new BaseOrderBook(factory,
                    new OrderBook.Metadata("synthetic", "ASSET/QUOTE", "base units", closeTime.minusSeconds(2),
                            closeTime.minusSeconds(1), null,
                            index == 3 ? OrderBook.State.UNSYNCHRONIZED : OrderBook.State.SYNCHRONIZED, true, true),
                    List.of(new OrderBookLevel(factory.numOf(price - 1), factory.numOf(8)),
                            new OrderBookLevel(factory.numOf(price - 2), factory.numOf(4))),
                    List.of(new OrderBookLevel(factory.numOf(price + 1), factory.two()),
                            new OrderBookLevel(factory.numOf(price + 2), factory.two()))));
        }
        OrderBookIndicator books = new OrderBookIndicator(series, history, Duration.ofSeconds(5),
                OrderBookIndicator.BarTime.END);
        OrderBookSpreadIndicator spread = new OrderBookSpreadIndicator(books);
        OrderBookImbalanceIndicator imbalance = new OrderBookImbalanceIndicator(books, 2);
        Rule ready = new OrderBookReadyRule(books, 2);
        Rule priceFilter = new OverIndicatorRule(new ClosePriceIndicator(series), factory.numOf(101));
        Rule entry = ready.and(new UnderIndicatorRule(spread, factory.numOf(3)))
                .and(new OverIndicatorRule(imbalance, factory.numOf("0.25")))
                .and(priceFilter);
        // 在否定之外保持准备状态：无法使用的比较结果只是普通的假阴性结果。
        Rule exit = new UnderIndicatorRule(new ClosePriceIndicator(series), factory.numOf(101));
        Strategy strategy = new BaseStrategy(entry, exit);
        TradingRecord record = new BarSeriesManager(series, new TradeOnNextOpenModel()).run(strategy);
        for (int index = series.getBeginIndex(); index <= series.getEndIndex(); index++) {
            LOG.info("bar={} ready={} spread={} imbalance={} entry={}", index, ready.isSatisfied(index),
                    spread.getValue(index), imbalance.getValue(index), entry.isSatisfied(index));
        }
        LOG.info("Next-open, zero-cost bar simulation: {}", record);
        // 独立检查不需要 K 线；这种不可改变的捕获并不是实时适配器。
        OrderBook captured = history.getFirst();
        LOG.info("Captured quote midpoint={} depth-2 bid={} ask={}", captured.getMidPrice(),
                captured.getDepth(OrderBook.Side.BID, 2), captured.getDepth(OrderBook.Side.ASK, 2));
    }
}
