/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import java.util.ConcurrentModificationException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Future;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.CountDownLatch;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Bar;
import org.ta4j.core.BaseBar;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.BaseTrade;
import org.ta4j.core.ConstrainedSeriesSupport;
import org.ta4j.core.ConcurrentBarSeries;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.ExecutionMatchPolicy;
import org.ta4j.core.ExecutionSide;
import org.ta4j.core.Indicator;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.analysis.cost.FixedTransactionCostModel;
import org.ta4j.core.analysis.cost.FundingCostModel;
import org.ta4j.core.analysis.cost.LinearBorrowingCostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import static org.ta4j.core.TestUtils.assertNumEquals;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.helpers.FixedNumIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class CashFlowTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    public CashFlowTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void capturesRollingWindowUnderOneReadLease() {
        AtomicBoolean appendBeforeLock = new AtomicBoolean();
        ConcurrentBarSeries series = ConstrainedSeriesSupport.rollingSeriesWithAppendBeforeReadLock(numFactory,
                appendBeforeLock, 1.5d, 2.5d, 3.5d);
        BaseTradingRecord record = new BaseTradingRecord(Trade.buyAt(0, series));
        appendBeforeLock.set(true);

        CashFlow cashFlow = new CashFlow(series, record, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);

        // 在租赁合同中，追加内容会移除该条目栏：该窗口为[1, 2]，而该条目的价值等于窗口的第一个关闭点（2.5），因此在索引 1 处为 1，在索引 2 处为
        // 3.5 / 2.5。
        assertEquals(1, cashFlow.getBeginIndex());
        assertNumEquals(numFactory.one(), cashFlow.getValue(1));
        assertNumEquals(numFactory.numOf(3.5d).dividedBy(numFactory.numOf(2.5d)), cashFlow.getValue(2));
        List<Num> materialized = cashFlow.stream().toList();
        series.barBuilder().closePrice(4.5d).add();
        // 在[2, 3]区间重新定位或重新计算的曲线将从 1 开始，结束于
        // 4.5 / 3.5；已实化的部分保持其数值不变。
        assertEquals(materialized, cashFlow.stream().toList());
        assertEquals(List.of(numFactory.one(), numFactory.numOf(3.5d).dividedBy(numFactory.numOf(2.5d))),
                cashFlow.stream().toList());
    }

    @Test
    public void sizeRemainsBoundToMaterializedValues() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        CashFlow cashFlow = new CashFlow(series, new BaseTradingRecord());

        series.barBuilder().closePrice(4d).add();
        assertEquals(3, cashFlow.getSize());
        series.setMaximumBarCount(1);
        assertEquals(3, cashFlow.getSize());
        assertEquals(3L, cashFlow.stream().count());
    }

    @Test
    public void cashFlowSize() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d)
                .build();
        var cashFlow = new CashFlow(sampleBarSeries, new BaseTradingRecord());
        assertEquals(5, cashFlow.getSize());

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(1, cashFlow.getValue(1));
        assertNumEquals(1, cashFlow.getValue(2));
        assertNumEquals(1, cashFlow.getValue(3));
        assertNumEquals(1, cashFlow.getValue(4));
    }

    @Test
    public void getBarSeriesReturnsBorrowedInstance() {
        BarSeries sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        CashFlow cashFlow = new CashFlow(sampleBarSeries, new BaseTradingRecord());

        assertSame(sampleBarSeries, cashFlow.getBarSeries());
    }

    @Test
    public void nonTerminatingPerAssetHoldingCostDoesNotThrow() {
        var factory = org.ta4j.core.num.DecimalNumFactory.getInstance(java.math.MathContext.UNLIMITED);
        var series = new MockBarSeriesBuilder().withNumFactory(factory).withData(100d, 100d).build();
        var position = new Position(Trade.buyAt(0, series.getBar(0).getClosePrice(), factory.three()),
                Trade.sellAt(1, series.getBar(1).getClosePrice(), factory.three()), new ZeroCostModel(),
                new FixedTransactionCostModel(1));

        assertDoesNotThrow(() -> new CashFlow(series, position));
    }

    @Test
    public void cashFlowBuyWithOnlyOnePosition() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d).build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, sampleBarSeries), Trade.sellAt(1, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(2, cashFlow.getValue(1));
    }

    @Test
    public void cashFlowRealizedKeepsEntryValueUntilExit() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, sampleBarSeries), Trade.sellAt(2, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord, EquityCurveMode.REALIZED);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(1, cashFlow.getValue(1));
        assertNumEquals(3, cashFlow.getValue(2));
    }

    @Test
    public void cashFlowRealizedIgnoresOpenPositions() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord, EquityCurveMode.REALIZED);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(1, cashFlow.getValue(1));
        assertNumEquals(1, cashFlow.getValue(2));
    }

    @Test
    public void cashFlowMarkToMarketOpenPositionRespectsFinalIndexAndPadsAfterwards() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord, 1, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(2, cashFlow.getValue(1));
        assertNumEquals(2, cashFlow.getValue(2)); // 以 finalIndex 处最后计算的值填充
    }

    @Test
    public void cashFlowWindowedMarkToMarketValuesPreWindowEntryAtWindowStartClose() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 120d, 110d, 90d)
                .build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, sampleBarSeries), Trade.sellAt(3, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord, 1, 3, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);

        // 窗口[1, 3]仅在其首次收盘时（120）获得移动：100 -> 120 的涨幅，在此窗口之前该涨幅并不计入此窗口的权益。
        assertNumEquals(1d, cashFlow.getValue(1));
        assertNumEquals(numFactory.numOf(110d).dividedBy(numFactory.numOf(120d)), cashFlow.getValue(2));
        assertNumEquals(numFactory.numOf(90d).dividedBy(numFactory.numOf(120d)), cashFlow.getValue(3));
    }

    @Test
    public void cashFlowWindowedRealizedKeepsWindowStartFlatForOpenPosition() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d, 120d, 110d).build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, sampleBarSeries), Trade.sellAt(2, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord, 1, 2, EquityCurveMode.REALIZED,
                OpenPositionHandling.MARK_TO_MARKET);

        assertNumEquals(1d, cashFlow.getValue(1));
        assertNumEquals(1.1d, cashFlow.getValue(2));
    }

    @Test
    public void cashFlowMarkToMarketCanIgnoreOpenPositions() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.IGNORE);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(1, cashFlow.getValue(1));
        assertNumEquals(1, cashFlow.getValue(2));
    }

    @Test
    public void cashFlowMarkToMarketIncludesOpenPositionsByDefault() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord, EquityCurveMode.MARK_TO_MARKET);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(2, cashFlow.getValue(1));
        assertNumEquals(3, cashFlow.getValue(2));
    }

    @Test
    public void cashFlowWithSellAndBuyTrades() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(2, 1, 3, 5, 6, 3, 20)
                .build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, sampleBarSeries), Trade.sellAt(1, sampleBarSeries),
                Trade.buyAt(3, sampleBarSeries), Trade.sellAt(4, sampleBarSeries), Trade.sellAt(5, sampleBarSeries),
                Trade.buyAt(6, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals("0.5", cashFlow.getValue(1));
        assertNumEquals("0.5", cashFlow.getValue(2));
        assertNumEquals("0.5", cashFlow.getValue(3));
        assertNumEquals("0.6", cashFlow.getValue(4));
        assertNumEquals("0.6", cashFlow.getValue(5));
        assertNumEquals(numOf(-2.8), cashFlow.getValue(6), 1e-12);
    }

    @Test
    public void cashFlowSell() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 4, 8, 16, 32)
                .build();
        var tradingRecord = new BaseTradingRecord(Trade.sellAt(2, sampleBarSeries), Trade.buyAt(3, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(1, cashFlow.getValue(1));
        assertNumEquals(1, cashFlow.getValue(2));
        assertNumEquals(0, cashFlow.getValue(3));
        assertNumEquals(0, cashFlow.getValue(4));
        assertNumEquals(0, cashFlow.getValue(5));
    }

    @Test
    public void cashFlowShortSell() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 4, 8, 16, 32)
                .build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, sampleBarSeries), Trade.sellAt(2, sampleBarSeries),
                Trade.sellAt(2, sampleBarSeries), Trade.buyAt(4, sampleBarSeries), Trade.buyAt(4, sampleBarSeries),
                Trade.sellAt(5, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(2, cashFlow.getValue(1));
        assertNumEquals(4, cashFlow.getValue(2));
        assertNumEquals(0, cashFlow.getValue(3));
        assertNumEquals(-8, cashFlow.getValue(4));
        assertNumEquals(-8, cashFlow.getValue(5));
    }

    @Test
    public void cashFlowShortSellWith20PercentGain() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(110, 100, 90, 80).build();
        var tradingRecord = new BaseTradingRecord(Trade.sellAt(1, sampleBarSeries), Trade.buyAt(3, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(1, cashFlow.getValue(1));
        assertNumEquals(1.1, cashFlow.getValue(2));
        assertNumEquals(1.2, cashFlow.getValue(3));
    }

    @Test
    public void cashFlowShortSellWith20PercentLoss() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(90, 100, 110, 120).build();
        var tradingRecord = new BaseTradingRecord(Trade.sellAt(1, sampleBarSeries), Trade.buyAt(3, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(1, cashFlow.getValue(1));
        assertNumEquals(0.9, cashFlow.getValue(2));
        assertNumEquals(0.8, cashFlow.getValue(3));
    }

    @Test
    public void cashFlowShortSellWith100PercentLoss() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(90, 100, 110, 120, 130, 140, 150, 160, 170, 180, 190, 200)
                .build();
        var tradingRecord = new BaseTradingRecord(Trade.sellAt(1, sampleBarSeries), Trade.buyAt(11, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(1, cashFlow.getValue(1));
        assertNumEquals(0.9, cashFlow.getValue(2));
        assertNumEquals(0.8, cashFlow.getValue(3));
        assertNumEquals(0.7, cashFlow.getValue(4));
        assertNumEquals(0.6, cashFlow.getValue(5));
        assertNumEquals(0.5, cashFlow.getValue(6));
        assertNumEquals(0.4, cashFlow.getValue(7));
        assertNumEquals(0.3, cashFlow.getValue(8));
        assertNumEquals(0.2, cashFlow.getValue(9));
        assertNumEquals(0.1, cashFlow.getValue(10));
        assertNumEquals(0.0, cashFlow.getValue(11));
    }

    @Test
    public void cashFlowShortSellWithOver100PercentLoss() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 150, 200, 210)
                .build();
        var tradingRecord = new BaseTradingRecord(Trade.sellAt(0, sampleBarSeries), Trade.buyAt(3, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(0.5, cashFlow.getValue(1));
        assertNumEquals(0.0, cashFlow.getValue(2));
        assertNumEquals(-0.1, cashFlow.getValue(3));
    }

    @Test
    public void cashFlowShortSellBigLossWithNegativeCashFlow() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(3, 20).build();
        var tradingRecord = new BaseTradingRecord(Trade.sellAt(0, sampleBarSeries), Trade.buyAt(1, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(-4.6667, cashFlow.getValue(1));
    }

    @Test
    public void cashFlowValueWithOnlyOnePositionAndAGapBefore() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 1d, 2d).build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(1, sampleBarSeries), Trade.sellAt(2, sampleBarSeries));

        CashFlow cashFlow = new CashFlow(sampleBarSeries, tradingRecord);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(1, cashFlow.getValue(1));
        assertNumEquals(2, cashFlow.getValue(2));
    }

    @Test
    public void cashFlowValueWithOnlyOnePositionAndAGapAfter() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 2d).build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, sampleBarSeries), Trade.sellAt(1, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord);

        assertEquals(3, cashFlow.getSize());
        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(2, cashFlow.getValue(1));
        assertNumEquals(2, cashFlow.getValue(2));
    }

    @Test
    public void cashFlowValueWithTwoPositionsAndLongTimeWithoutTrades() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 4d, 8d, 16d, 32d)
                .build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(1, sampleBarSeries), Trade.sellAt(2, sampleBarSeries),
                Trade.buyAt(4, sampleBarSeries), Trade.sellAt(5, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(1, cashFlow.getValue(1));
        assertNumEquals(2, cashFlow.getValue(2));
        assertNumEquals(2, cashFlow.getValue(3));
        assertNumEquals(2, cashFlow.getValue(4));
        assertNumEquals(4, cashFlow.getValue(5));
    }

    @Test
    public void cashFlowValue() {
        // 第一个样本系列
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(3d, 2d, 5d, 1000d, 5000d, 0.0001d, 4d, 7d, 6d, 7d, 8d, 5d, 6d)
                .build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, sampleBarSeries), Trade.sellAt(2, sampleBarSeries),
                Trade.buyAt(6, sampleBarSeries), Trade.sellAt(8, sampleBarSeries), Trade.buyAt(9, sampleBarSeries),
                Trade.sellAt(11, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(2d / 3, cashFlow.getValue(1));
        assertNumEquals(5d / 3, cashFlow.getValue(2));
        assertNumEquals(5d / 3, cashFlow.getValue(3));
        assertNumEquals(5d / 3, cashFlow.getValue(4));
        assertNumEquals(5d / 3, cashFlow.getValue(5));
        assertNumEquals(5d / 3, cashFlow.getValue(6));
        assertNumEquals(5d / 3 * 7d / 4, cashFlow.getValue(7));
        assertNumEquals(5d / 3 * 6d / 4, cashFlow.getValue(8));
        assertNumEquals(5d / 3 * 6d / 4, cashFlow.getValue(9));
        assertNumEquals(5d / 3 * 6d / 4 * 8d / 7, cashFlow.getValue(10));
        assertNumEquals(5d / 3 * 6d / 4 * 5d / 7, cashFlow.getValue(11));
        assertNumEquals(5d / 3 * 6d / 4 * 5d / 7, cashFlow.getValue(12));

        // 第二个样本序列
        sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(5d, 6d, 3d, 7d, 8d, 6d, 10d, 15d, 6d)
                .build();
        tradingRecord = new BaseTradingRecord(Trade.buyAt(4, sampleBarSeries), Trade.sellAt(5, sampleBarSeries),
                Trade.buyAt(6, sampleBarSeries), Trade.sellAt(8, sampleBarSeries));

        var flow = new CashFlow(sampleBarSeries, tradingRecord);
        assertNumEquals(1, flow.getValue(0));
        assertNumEquals(1, flow.getValue(1));
        assertNumEquals(1, flow.getValue(2));
        assertNumEquals(1, flow.getValue(3));
        assertNumEquals(1, flow.getValue(4));
        assertNumEquals("0.75", flow.getValue(5));
        assertNumEquals("0.75", flow.getValue(6));
        assertNumEquals("1.125", flow.getValue(7));
        assertNumEquals(numOf(0.45), flow.getValue(8), 1e-12);
    }

    @Test
    public void cashFlowValueWithNoPositions() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(3d, 2d, 5d, 4d, 7d, 6d, 7d, 8d, 5d, 6d)
                .build();
        var cashFlow = new CashFlow(sampleBarSeries, new BaseTradingRecord());
        assertNumEquals(1, cashFlow.getValue(4));
        assertNumEquals(1, cashFlow.getValue(7));
        assertNumEquals(1, cashFlow.getValue(9));
    }

    @Test
    public void cashFlowWithZeroCostsProducesConsistentValuesForCompressedSeries() {
        double[] originalPrices = { 100, 105, 110, 115, 120 };
        double[] compressedPrices = { 100, 110, 120 };

        var originalSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(originalPrices).build();
        var compressedSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(compressedPrices).build();

        var originalRecord = new BaseTradingRecord(Trade.buyAt(0, originalSeries),
                Trade.sellAt(originalSeries.getEndIndex(), originalSeries));
        var compressedRecord = new BaseTradingRecord(Trade.buyAt(0, compressedSeries),
                Trade.sellAt(compressedSeries.getEndIndex(), compressedSeries));

        var originalCashFlow = new CashFlow(originalSeries, originalRecord);
        var compressedCashFlow = new CashFlow(compressedSeries, compressedRecord);

        assertNumEquals(originalCashFlow.getValue(2), compressedCashFlow.getValue(1));
        assertNumEquals(originalCashFlow.getValue(4), compressedCashFlow.getValue(2));
    }

    @Test
    public void reallyLongCashFlow() {
        int size = 1000000;
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(Collections.nCopies(size, 10d))
                .build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, sampleBarSeries),
                Trade.sellAt(size - 1, sampleBarSeries));
        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord);
        assertNumEquals(1, cashFlow.getValue(size - 1));
    }

    @Test
    public void cashFlowBuyExitSameBarShouldNotReturnNaN() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d, 100d).build();

        var entryPrice = numFactory.hundred();
        var exitPrice = numFactory.numOf(90);
        var amount = numFactory.one();

        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, entryPrice, amount),
                Trade.sellAt(0, exitPrice, amount));

        var cashFlow = new CashFlow(sampleBarSeries, tradingRecord);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(0.9, cashFlow.getValue(1));
    }

    @Test
    public void cashFlowIgnoresOpenPositionWhenConfigured() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d, 120d, 180d).build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, sampleBarSeries), Trade.sellAt(1, sampleBarSeries),
                Trade.buyAt(1, sampleBarSeries));

        var markToMarket = new CashFlow(sampleBarSeries, tradingRecord, OpenPositionHandling.MARK_TO_MARKET);
        var ignore = new CashFlow(sampleBarSeries, tradingRecord, OpenPositionHandling.IGNORE);

        assertNumEquals(1.8, markToMarket.getValue(2));
        assertNumEquals(1.2, ignore.getValue(2));
    }

    @Test
    public void cashFlowFromPositionUsesMarkToMarketCurve() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        var position = new Position(Trade.buyAt(0, sampleBarSeries), Trade.sellAt(2, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, position);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(2, cashFlow.getValue(1));
        assertNumEquals(3, cashFlow.getValue(2));
    }

    @Test
    public void cashFlowFromPositionPreservesCostModels() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d, 100d, 100d).build();
        var transactionCost = new FixedTransactionCostModel(1d);
        var holdingCost = new LinearBorrowingCostModel(0.02d, LinearBorrowingCostModel.Applicability.LONG_ONLY);
        var amount = numFactory.one();
        var entry = Trade.buyAt(0, sampleBarSeries.getBar(0).getClosePrice(), amount, transactionCost);
        var exit = Trade.sellAt(2, sampleBarSeries.getBar(2).getClosePrice(), amount, transactionCost);
        var position = new Position(entry, exit, transactionCost, holdingCost);

        var cashFlow = new CashFlow(sampleBarSeries, position);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(98d / 101d, cashFlow.getValue(1));
        assertNumEquals(95d / 101d, cashFlow.getValue(2));
    }

    @Test
    public void evaluatesHoldingCostModelsWithoutHoldingTheSeriesLock() throws Exception {
        ReentrantReadWriteLock seriesLock = new ReentrantReadWriteLock();
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10d, 11d, 12d).build();
        ConcurrentBarSeries series = ConstrainedSeriesSupport.seriesWithReadWriteLock(source, seriesLock);
        series.setMaximumBarCount(Integer.MAX_VALUE);
        CountDownLatch readerHoldsCache = new CountDownLatch(1);
        CountDownLatch releaseReader = new CountDownLatch(1);
        CountDownLatch costRequested = new CountDownLatch(1);
        ConstrainedSeriesSupport.PausingCloseIndicator shared = new ConstrainedSeriesSupport.PausingCloseIndicator(
                series, readerHoldsCache, releaseReader);
        // 一个读取共享指标的用户成本模型
        CostModel indicatorBackedCost = new CostModel() {
            @Override
            public Num calculate(Position position, int finalIndex) {
                costRequested.countDown();
                return shared.getValue(finalIndex).multipliedBy(numFactory.zero());
            }

            @Override
            public Num calculate(Position position) {
                return calculate(position, position.getExit().getIndex());
            }

            @Override
            public Num calculate(Num price, Num amount) {
                return numFactory.zero();
            }

            @Override
            public boolean equals(CostModel otherModel) {
                return otherModel == this;
            }
        };
        Position position = new Position(Trade.buyAt(0, series), Trade.sellAt(2, series), new ZeroCostModel(),
                indicatorBackedCost);
        Bar appended = series.barBuilder().timePeriod(Duration.ofDays(1)).closePrice(13d).build();
        AtomicBoolean writerDone = new AtomicBoolean();
        ExecutorService threads = Executors.newFixedThreadPool(3, runnable -> {
            Thread thread = new Thread(runnable, "cash-flow-cost-lock-order");
            thread.setDaemon(true);
            return thread;
        });
        try {
            // 读者计算共享指标，并锁定其缓存。
            Future<Num> reader = threads.submit(() -> shared.getValue(2));
            ConstrainedSeriesSupport.awaitLatch(readerHoldsCache);
            // 分析涉及到成本模型，该模型在等待缓存锁的释放。
            Future<CashFlow> analysis = threads.submit(() -> new CashFlow(series, position));
            ConstrainedSeriesSupport.awaitLatch(costRequested);
            // 一个数据输入器已经到达；它不应该在分析租赁之后排队。
            Future<?> writer = threads.submit(() -> {
                series.addBar(appended);
                writerDone.set(true);
            });
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!writerDone.get() && !seriesLock.hasQueuedThreads() && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            releaseReader.countDown();

            writer.get(5, TimeUnit.SECONDS);
            assertNumEquals(12d, reader.get(5, TimeUnit.SECONDS));
            assertNumEquals(12d / 10d, analysis.get(5, TimeUnit.SECONDS).getValue(2));
        } finally {
            releaseReader.countDown();
            threads.shutdownNow();
        }
    }

    @Test
    public void recapturesWhenAWindowBarIsReplacedWhileHoldingCostsAreEvaluated() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d, 110d, 120d).build();
        Bar lastBar = series.getLastBar();
        Bar replacement = series.barBuilder()
                .timePeriod(lastBar.getTimePeriod())
                .endTime(lastBar.getEndTime())
                .closePrice(150d)
                .build();
        AtomicBoolean replaceOnNextCost = new AtomicBoolean(true);
        // 用户成本模型是根据关闭时刻的读数来定价的；数据推送会在读数之后、从 K 线数据构建曲线之前立即替换原来的 K 线。
        CostModel closeBackedCost = new CostModel() {
            @Override
            public Num calculate(Position position, int finalIndex) {
                Num cost = series.getBar(finalIndex).getClosePrice().multipliedBy(numFactory.numOf(0.1d));
                if (replaceOnNextCost.compareAndSet(true, false)) {
                    series.addBar(replacement, true);
                }
                return cost;
            }

            @Override
            public Num calculate(Position position) {
                return calculate(position, position.getExit().getIndex());
            }

            @Override
            public Num calculate(Num price, Num amount) {
                return numFactory.zero();
            }

            @Override
            public boolean equals(CostModel otherModel) {
                return otherModel == this;
            }
        };
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(), closeBackedCost);
        record.enter(0, series.getBar(0).getClosePrice(), numFactory.one());

        CashFlow raced = new CashFlow(series, record);
        CashFlow settled = new CashFlow(series, record);

        assertNumEquals(150d, series.getBar(2).getClosePrice());
        assertEquals(settled.stream().toList(), raced.stream().toList());
    }

    @Test
    public void recapturesWhenAWindowBarChangesWithoutMovingTheRevision() {
        List<Bar> bars = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 110d, 120d)
                .build()
                .getBarData();
        Bar last = bars.get(2);
        Num[] lastClose = { last.getClosePrice() };
        // 一个自定义 K 线类，其收盘位置发生变动，但并未发布相关变更信息，因此系列修订无法显示这一变动。
        Bar mutableLast = new BaseBar(last.getTimePeriod(), last.getBeginTime(), last.getEndTime(), last.getOpenPrice(),
                last.getHighPrice(), last.getLowPrice(), last.getClosePrice(), last.getVolume(), last.getAmount(),
                last.getTrades()) {
            @Override
            public Num getClosePrice() {
                return lastClose[0];
            }
        };
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withBars(List.of(bars.get(0), bars.get(1), mutableLast))
                .build();
        long revision = series.getBarHistoryRevision();
        AtomicBoolean updateOnNextCost = new AtomicBoolean(true);
        // 用户成本模型根据关闭时间进行定价；数据更新会在读取数据后、曲线构建之前立即显示在该栏中。
        CostModel closeBackedCost = new CostModel() {
            @Override
            public Num calculate(Position position, int finalIndex) {
                Num cost = series.getBar(finalIndex).getClosePrice().multipliedBy(numFactory.numOf(0.1d));
                if (updateOnNextCost.compareAndSet(true, false)) {
                    lastClose[0] = numFactory.numOf(150d);
                }
                return cost;
            }

            @Override
            public Num calculate(Position position) {
                return calculate(position, position.getExit().getIndex());
            }

            @Override
            public Num calculate(Num price, Num amount) {
                return numFactory.zero();
            }

            @Override
            public boolean equals(CostModel otherModel) {
                return otherModel == this;
            }
        };
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(), closeBackedCost);
        record.enter(0, series.getBar(0).getClosePrice(), numFactory.one());

        CashFlow raced = new CashFlow(series, record);
        CashFlow settled = new CashFlow(series, record);

        assertNumEquals(150d, series.getBar(2).getClosePrice());
        assertEquals(revision, series.getBarHistoryRevision());
        assertEquals(settled.stream().toList(), raced.stream().toList());
    }

    @Test
    public void shortMarksOnlySettledCostsPerAssetAndKeepsTransactionFees() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 100d, 100d, 100d, 100d)
                .build();
        CostModel funding = new FundingCostModel(new FixedNumIndicator(series, 0, 0, -0.02, 0, 0.05));
        BaseTradingRecord record = new BaseTradingRecord(TradeType.SELL, new FixedTransactionCostModel(2d), funding);
        record.enter(0, numFactory.hundred(), numFactory.two());
        record.exit(4, numFactory.hundred(), numFactory.two());

        CashFlow cashFlow = new CashFlow(series, record, EquityCurveMode.MARK_TO_MARKET);

        // 空头持仓在索引 2 时支付 4，在索引 4 时获得 10；平仓价包括费用。
        assertNumEquals(numFactory.numOf(2d - 100d / 99d), cashFlow.getValue(1), 1e-12);
        assertNumEquals(numFactory.numOf(2d - 102d / 99d), cashFlow.getValue(2), 1e-12);
        assertNumEquals(numFactory.numOf(2d - 102d / 99d), cashFlow.getValue(3), 1e-12);
        assertNumEquals(numFactory.numOf(2d - 98d / 99d), cashFlow.getValue(4), 1e-12);

        CashFlow incremental = new CashFlow(series, new BaseTradingRecord());
        incremental.calculatePosition(record.getPositions().get(0), 4);
        assertEquals(cashFlow.stream().toList(), incremental.stream().toList());
    }

    @Test
    public void markToMarketHoldingCostEndsAtRealizedEquity() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d, 100d, 100d).build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(2, series), new ZeroCostModel(),
                new LinearBorrowingCostModel(0.02d, LinearBorrowingCostModel.Applicability.LONG_ONLY));

        var markToMarket = new CashFlow(series, position, EquityCurveMode.MARK_TO_MARKET);
        var realized = new CashFlow(series, position, EquityCurveMode.REALIZED);

        assertNumEquals(0.98d, markToMarket.getValue(1));
        assertNumEquals(0.96d, markToMarket.getValue(2));
        assertNumEquals(realized.getValue(2), markToMarket.getValue(2));
    }

    @Test
    public void retainedMarksAccrueOnlyInWindowHoldingCostAtTheWholeHoldRate() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 100d, 100d, 100d, 100d, 100d, 100d, 100d, 100d, 100d, 100d, 100d, 100d)
                .build();
        CostModel transactionCost = new ZeroCostModel();
        Position position = new Position(Trade.buyAt(0, series), Trade.sellAt(12, series), transactionCost,
                new LinearBorrowingCostModel(0.01d, LinearBorrowingCostModel.Applicability.LONG_ONLY));
        CashFlow fullHistory = new CashFlow(series, position);
        series.setMaximumBarCount(3);

        CashFlow retained = new CashFlow(series, position);

        // 每根 K 线代表一个单位的交叉交易；只有窗口内的交易才会改变资产状况。
        assertNumEquals(1d, retained.getValue(10));
        assertNumEquals(numFactory.numOf(89d).dividedBy(numFactory.numOf(90d)), retained.getValue(11));
        assertNumEquals(numFactory.numOf(88d).dividedBy(numFactory.numOf(90d)), retained.getValue(12));
        // 每个窗口级别与完整历史数据的级别相匹配。
        for (int index = 11; index <= 12; index++) {
            assertNumEquals(fullHistory.getValue(index).dividedBy(fullHistory.getValue(index - 1)),
                    retained.getValue(index).dividedBy(retained.getValue(index - 1)), 1e-12);
        }
    }

    @Test
    public void baselineValueIsTheCarriedRatioOfPositionsClosedBeforeTheWindow() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 110d, 121d, 133.1d)
                .build();
        TradingRecord record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));
        CashFlow fullHistory = new CashFlow(series, record);
        series.setMaximumBarCount(2);

        CashFlow retained = new CashFlow(series, record);

        assertEquals(2, retained.getBeginIndex());
        // 第一笔交易在窗口关闭前结束：其 1.1 进入窗口。
        assertNumEquals(numFactory.numOf(1.1d), retained.getBaselineValue());
        assertNumEquals(numFactory.numOf(1.1d), retained.getValue(2));
        assertNumEquals(fullHistory.getValue(3), retained.getValue(3));
        // 如果没有修剪历史数据，则没有任何数据进入窗口。
        assertNumEquals(1, fullHistory.getBaselineValue());
    }

    @Test
    public void markToMarketPreWindowEntryMatchesEntryAtTheRetainedWindowStart() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 110d, 99d, 121d, 110d, 132d)
                .build();
        // Oracle：没有持仓成本的情况下，在窗口开启前进入的仓位
        // 与在窗口首次关闭时购买的价格相同（121）。
        TradingRecord closedPredating = new BaseTradingRecord(Trade.buyAt(1, series), Trade.sellAt(4, series));
        TradingRecord closedAtStart = new BaseTradingRecord(Trade.buyAt(3, series), Trade.sellAt(4, series));
        TradingRecord openPredating = new BaseTradingRecord(Trade.buyAt(2, series));
        TradingRecord openAtStart = new BaseTradingRecord(Trade.buyAt(3, series));
        series.setMaximumBarCount(3);

        CashFlow closed = new CashFlow(series, closedPredating, EquityCurveMode.MARK_TO_MARKET);
        CashFlow closedOracle = new CashFlow(series, closedAtStart, EquityCurveMode.MARK_TO_MARKET);
        CashFlow open = new CashFlow(series, openPredating, EquityCurveMode.MARK_TO_MARKET);
        CashFlow openOracle = new CashFlow(series, openAtStart, EquityCurveMode.MARK_TO_MARKET);

        assertEquals(3, series.getBeginIndex());
        // 110 / 121 在出口处，延续到窗口末端；开单：132 / 121。
        assertNumEquals(numFactory.numOf(110d).dividedBy(numFactory.numOf(121d)), closed.getValue(5));
        assertNumEquals(numFactory.numOf(132d).dividedBy(numFactory.numOf(121d)), open.getValue(5));
        for (int index = 3; index <= 5; index++) {
            assertNumEquals(closedOracle.getValue(index), closed.getValue(index));
            assertNumEquals(openOracle.getValue(index), open.getValue(index));
        }
    }

    @Test
    public void preWindowShortCarriesOnlyBorrowingAccruedInsideTheWindow() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 100d, 100d, 100d, 100d, 100d)
                .build();
        BaseTradingRecord record = new BaseTradingRecord(TradeType.SELL, new ZeroCostModel(),
                new LinearBorrowingCostModel(0.01d));
        record.enter(1, series.getBar(1).getClosePrice(), numFactory.one());
        series.setMaximumBarCount(3);

        CashFlow cashFlow = new CashFlow(series, record, EquityCurveMode.MARK_TO_MARKET);

        // 每根 K 线借入 1%的 100，即每根 K 线为 1。窗口[3, 5]的值表示……
        // 100 加上索引 3 所累积的 2，即 102；4 和 5 的标记分别为 103 和 104，因此权益为 2 - 103/102 和 2 -
        // 104/102。只有窗口期间的两个收益能够减少这一数值。
        assertEquals(3, series.getBeginIndex());
        assertNumEquals(1d, cashFlow.getValue(3));
        assertNumEquals(numFactory.numOf(101d).dividedBy(numFactory.numOf(102d)), cashFlow.getValue(4), 1e-12);
        assertNumEquals(numFactory.numOf(100d).dividedBy(numFactory.numOf(102d)), cashFlow.getValue(5), 1e-12);
    }

    @Test
    public void realizedKeepsEntryPriceCostBasisForPreWindowEntry() {
        BarSeries rolling = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(30d, 40d, 50d).build();
        TradingRecord record = new BaseTradingRecord(Trade.buyAt(0, rolling), Trade.sellAt(2, rolling));
        rolling.setMaximumBarCount(2);

        CashFlow realized = new CashFlow(rolling, record, EquityCurveMode.REALIZED);
        CashFlow markToMarket = new CashFlow(rolling, record, EquityCurveMode.MARK_TO_MARKET);

        // 在平仓时，实现的股票资产收益与 30 的 cost basis 相抵。
        // 市值计量法测量从其第一个收盘点（40）开始的时间段。
        assertEquals(1, rolling.getBeginIndex());
        assertNumEquals(1d, realized.getValue(1));
        assertNumEquals(numFactory.numOf(50d).dividedBy(numFactory.numOf(30d)), realized.getValue(2));
        assertNumEquals(numFactory.numOf(50d).dividedBy(numFactory.numOf(40d)), markToMarket.getValue(2));
    }

    @Test
    public void positionExitingAfterTheWindowAccruesHoldingCostOnlyInsideIt() {
        double[] closes = { 100d, 100d, 100d, 100d, 100d, 100d, 100d, 100d, 100d, 100d };
        BarSeries series = ConstrainedSeriesSupport.trailingConstrainedSeries("borrow-past-window", numFactory, 4,
                closes);
        CostModel borrowing = new LinearBorrowingCostModel(0.01d);
        BaseTradingRecord record = new BaseTradingRecord(TradeType.SELL, new ZeroCostModel(), borrowing);
        record.enter(1, series.getBar(1).getClosePrice(), numFactory.one());
        record.exit(8, series.getBar(8).getClosePrice(), numFactory.one());
        // 甲骨文：同一空头持仓在窗口结束处被截断后仍然保持开放状态。
        BarSeries truncated = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 100d, 100d, 100d, 100d)
                .build();
        BaseTradingRecord openAtWindowEnd = new BaseTradingRecord(TradeType.SELL, new ZeroCostModel(), borrowing);
        openAtWindowEnd.enter(1, truncated.getBar(1).getClosePrice(), numFactory.one());
        CashFlow expected = new CashFlow(truncated, openAtWindowEnd);

        CashFlow materialized = new CashFlow(series, record);
        CashFlow calculated = new CashFlow(series, new BaseTradingRecord());
        calculated.calculatePosition(record.getPositions().getFirst(), 4);

        assertTrue(expected.getValue(4).isLessThan(numFactory.one()));
        for (int index = 0; index <= 4; index++) {
            assertNumEquals(expected.getValue(index), materialized.getValue(index));
            assertNumEquals(expected.getValue(index), calculated.getValue(index));
        }
    }

    @Test
    public void calculatePositionKeepsSameBarExitAtBoundedAnalysisEnd() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 100d, 120d, 130d)
                .build();
        Position closedAtBoundedEnd = new Position(Trade.buyAt(2, numFactory.numOf(100d), numFactory.one()),
                Trade.sellAt(2, numFactory.numOf(120d), numFactory.one()));
        CashFlow cashFlow = new CashFlow(series, new BaseTradingRecord(), 0, 2, EquityCurveMode.REALIZED,
                OpenPositionHandling.IGNORE);

        cashFlow.calculatePosition(closedAtBoundedEnd, 2);

        assertEquals(2, cashFlow.getEndIndex());
        assertNumEquals(1.2d, cashFlow.getValue(2));
    }

    @Test
    public void keepsSameBarExitAtABoundedRecordsEnd() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 100d, 120d, 130d)
                .build();
        TradingRecord record = new BaseTradingRecord(Trade.TradeType.BUY, 0, 2, null, null);
        record.enter(2, numFactory.numOf(100d), numFactory.one());
        record.exit(2, numFactory.numOf(120d), numFactory.one());

        CashFlow cashFlow = new CashFlow(series, record);

        assertEquals(2, cashFlow.getEndIndex());
        assertNumEquals(1.2d, cashFlow.getValue(2));
    }

    @Test
    public void calculatePositionBumpsSameBarRatioOnlyWithinTheCapturedSeriesEnd() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d, 100d, 100d).build();
        Position openOnLastBar = new Position(Trade.buyAt(2, numFactory.numOf(80d), numFactory.one()),
                new ZeroCostModel(), new ZeroCostModel());
        CashFlow cashFlow = new CashFlow(series, new BaseTradingRecord());

        series.barBuilder().closePrice(100d).add();
        cashFlow.calculatePosition(openOnLastBar, 2);

        assertEquals(2, cashFlow.getEndIndex());
        assertNumEquals(1.25d, cashFlow.getValue(2));
    }

    @Test
    public void cashFlowFromPositionUsesRealizedCurve() {
        var sampleBarSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        var position = new Position(Trade.buyAt(0, sampleBarSeries), Trade.sellAt(2, sampleBarSeries));

        var cashFlow = new CashFlow(sampleBarSeries, position, EquityCurveMode.REALIZED);

        assertNumEquals(1, cashFlow.getValue(0));
        assertNumEquals(1, cashFlow.getValue(1));
        assertNumEquals(3, cashFlow.getValue(2));
    }

    @Test
    public void cashFlowMarkToMarketDoesNotUseFutureExitPriceWhenExitAfterFinalIndex() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10d, 11d, 12d, 13d, 100d).build();
        var tradingRecord = new BaseTradingRecord();
        tradingRecord.enter(0, series.getBar(0).getClosePrice(), numFactory.one());
        tradingRecord.exit(4, series.getBar(4).getClosePrice(), numFactory.one());

        var cashFlow = new CashFlow(series, tradingRecord, 2, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);

        var expected = series.getBar(2).getClosePrice().dividedBy(series.getBar(0).getClosePrice());
        assertTrue(cashFlow.getValue(2).isEqual(expected));
        assertNumEquals(expected, cashFlow.getValue(2));
    }

    @Test
    public void cashFlowIgnoreSkipsPositionsThatAreOpenAtFinalIndex() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10d, 11d, 12d, 13d, 100d).build();
        var tradingRecord = new BaseTradingRecord();
        tradingRecord.enter(0, series.getBar(0).getClosePrice(), numFactory.one());
        tradingRecord.exit(4, series.getBar(4).getClosePrice(), numFactory.one());

        var cashFlow = new CashFlow(series, tradingRecord, 2, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.IGNORE);

        assertNumEquals(series.numFactory().one(), cashFlow.getValue(2));
    }

    @Test
    public void cashFlowIncludesMultipleOpenLotsFromBaseTradingRecord() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10d, 12d, 14d).build();
        var record = new BaseTradingRecord(TradeType.BUY, ExecutionMatchPolicy.FIFO, new ZeroCostModel(),
                new ZeroCostModel(), null, null);

        record.operate(new BaseTrade(0, Instant.EPOCH, series.getBar(0).getClosePrice(), numFactory.one(), null,
                ExecutionSide.BUY, null, null));
        record.operate(new BaseTrade(1, Instant.EPOCH, series.getBar(1).getClosePrice(), numFactory.one(), null,
                ExecutionSide.BUY, null, null));

        var cashFlow = new CashFlow(series, record, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);

        var expectedAt1 = series.getBar(1).getClosePrice().dividedBy(series.getBar(0).getClosePrice());
        var ratioFirst = series.getBar(2).getClosePrice().dividedBy(series.getBar(0).getClosePrice());
        var ratioSecond = series.getBar(2).getClosePrice().dividedBy(series.getBar(1).getClosePrice());
        var expectedAt2 = ratioFirst.multipliedBy(ratioSecond);

        assertNumEquals(expectedAt1, cashFlow.getValue(1));
        assertNumEquals(expectedAt2, cashFlow.getValue(2));
    }

    @Test
    public void preservesLogicalOffsetForTradeAtNonzeroIndex() {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10d, 20d, 30d).build();
        BarSeries offset = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withBars(source.getBarData())
                .withBeginIndex(10)
                .build();
        var record = new BaseTradingRecord(Trade.buyAt(10, offset), Trade.sellAt(12, offset));

        CashFlow cashFlow = new CashFlow(offset, record);

        assertEquals(10, cashFlow.getBarSeries().getBeginIndex());
        assertEquals(12, cashFlow.getBarSeries().getEndIndex());
        assertEquals(10, cashFlow.getBarSeries().getRemovedBarsCount());
        assertNumEquals(3, cashFlow.getValue(12));
    }

    @Test
    public void materializesLargeOffsetWindowWithoutAbsoluteAllocation() {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10d, 20d, 30d).build();
        int beginIndex = 1_000_000_000;
        BarSeries offset = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withBars(source.getBarData())
                .withBeginIndex(beginIndex)
                .build();
        TradingRecord record = new BaseTradingRecord(Trade.buyAt(beginIndex, offset),
                Trade.sellAt(beginIndex + 2, offset));

        CashFlow cashFlow = new CashFlow(offset, record);

        assertEquals(3, cashFlow.getSize());
        assertNumEquals(3, cashFlow.getValue(beginIndex + 2));
    }

    @Test
    public void valuesAreAddressableAtTerminalOffsetWithoutAbsoluteSizing() {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10d).build();
        BarSeries terminal = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withBars(source.getBarData())
                .withBeginIndex(Integer.MAX_VALUE)
                .build();
        CashFlow cashFlow = new CashFlow(terminal, new BaseTradingRecord());

        assertEquals(Integer.MAX_VALUE, cashFlow.getBarSeries().getEndIndex());
        assertEquals(1, cashFlow.getSize());
        assertNumEquals(1, cashFlow.getValue(Integer.MAX_VALUE));
    }

    @Test
    public void outOfWindowReadsReturnNeutralOne() {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10d, 20d, 30d).build();
        BarSeries offset = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withBars(source.getBarData())
                .withBeginIndex(10)
                .build();
        CashFlow cashFlow = new CashFlow(offset, new BaseTradingRecord());

        assertNumEquals(1, cashFlow.getValue(9));
        assertNumEquals(1, cashFlow.getValue(13));
    }

    @Test
    public void disjointWindowReturnsNeutralValuesWithoutBuildingInvertedBuffer() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10d, 20d, 30d).build();

        CashFlow cashFlow = new CashFlow(series, new BaseTradingRecord(), 10, 12, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);

        assertNumEquals(1, cashFlow.getValue(10));
        assertNumEquals(1, cashFlow.getValue(12));
    }

    @Test
    public void marksPositionExitingAfterTheWindowAtTheWindowClose() {
        BarSeries series = ConstrainedSeriesSupport.trailingConstrainedSeries("trailing-exit", numFactory, 1, 10d, 20d,
                30d);
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.TradeType.BUY, 0, 1, null, null);
        tradingRecord.enter(0, series.getBar(0).getClosePrice(), numFactory.one());
        tradingRecord.exit(2, series.getBar(2).getClosePrice(), numFactory.one());

        CashFlow cashFlow = new CashFlow(series, tradingRecord);

        // 在 30 点的平仓操作发生在窗口关闭后：资产净值在最后一个窗口关闭时显示（20），而永远不会在之后的平仓价时出现。
        assertNumEquals(2, cashFlow.getValue(1));
        assertEquals(List.of(numFactory.one(), numFactory.numOf(2)), cashFlow.stream().toList());
        assertEquals(1, cashFlow.getEndIndex());
    }

    @Test
    public void ignoresTradesOutsideAnEmptyLogicalWindow() {
        BarSeries series = ConstrainedSeriesSupport.emptyLogicalSeries("empty-window", numFactory, 100d);
        Num one = numFactory.one();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, numFactory.numOf(100d), one),
                Trade.sellAt(0, numFactory.numOf(50d), one));

        CashFlow cashFlow = new CashFlow(series, tradingRecord);

        assertNumEquals(1, cashFlow.getValue(0));
        assertEquals(0, cashFlow.getSize());
    }

    @Test
    public void sameBarPositionOnTerminalIndexDoesNotOverflow() {
        BarSeries series = ConstrainedSeriesSupport.terminalOneBarSeries("terminal", numFactory, 100d);
        var record = new BaseTradingRecord(Trade.buyAt(Integer.MAX_VALUE, series),
                Trade.sellAt(Integer.MAX_VALUE, series));

        CashFlow cashFlow = new CashFlow(series, record);

        assertNumEquals(1, cashFlow.getValue(Integer.MAX_VALUE));
    }

    @Test
    public void neverPricesHoldingCostOfPositionsOutsideTheWindow() {
        BarSeries series = OutOfWindowPositions.series(numFactory);
        List<Num> flat = OutOfWindowPositions.values(new CashFlow(series, new BaseTradingRecord()));

        CashFlow curve = new CashFlow(series, OutOfWindowPositions.closedBeforeTheWindow(numFactory));
        assertEquals(flat, OutOfWindowPositions.values(curve));

        OutOfWindowPositions.calculateAll(curve);
        assertEquals(flat, OutOfWindowPositions.values(curve));
    }

    @Test
    public void calculatePositionRejectsBarsChangedSinceMaterialization() {
        BaseBarSeries series = (BaseBarSeries) new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 110d, 120d)
                .build();
        TradingRecord record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series));
        CashFlow cashFlow = new CashFlow(series, record);
        Bar captured = series.getBar(1);
        series.replaceBar(1,
                series.barBuilder()
                        .timePeriod(captured.getTimePeriod())
                        .endTime(captured.getEndTime())
                        .closePrice(200d)
                        .build());
        Position later = new Position(Trade.buyAt(0, series), Trade.sellAt(2, series));

        // 该曲线包含了从捕获的 K 线数据中提取的值；根据被替换的 K 线数据来定价新的持仓，会混合两种 K 线历史数据。
        assertThrows(ConcurrentModificationException.class, () -> cashFlow.calculatePosition(later, 2));
    }

    @Test
    public void boundedCurveIgnoresBarsChangingAfterItsFinalIndex() {
        BaseBarSeries series = (BaseBarSeries) new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 110d, 120d, 130d)
                .build();
        Bar trailing = series.getBar(3);
        AtomicBoolean flip = new AtomicBoolean();
        // 每当重新评估持仓成本时，该数据源会不断重绘最后一根 K 线，该 K 线位于曲线的最后一个索引之后。
        CostModel rewritesTrailingBar = new CostModel() {
            @Override
            public Num calculate(Position position, int finalIndex) {
                series.replaceBar(3,
                        series.barBuilder()
                                .timePeriod(trailing.getTimePeriod())
                                .endTime(trailing.getEndTime())
                                .closePrice(flip.getAndSet(!flip.get()) ? 140d : 150d)
                                .build());
                return numFactory.zero();
            }

            @Override
            public Num calculate(Position position) {
                return calculate(position, position.getExit().getIndex());
            }

            @Override
            public Num calculate(Num price, Num amount) {
                return numFactory.zero();
            }

            @Override
            public boolean equals(CostModel otherModel) {
                return otherModel == this;
            }
        };
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(), rewritesTrailingBar);
        record.enter(0, series.getBar(0).getClosePrice(), numFactory.one());

        CashFlow bounded = new CashFlow(series, record, 0, 1, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);

        // 只读取了[0, 1]区间的 K 线，因此对第 3 根 K 线的修改不会强制进行重新捕获。
        assertEquals(List.of(numFactory.one(), numFactory.numOf(1.1d)), bounded.stream().toList());
    }

    @Test
    public void readsTheRecordEndWithoutHoldingTheSeriesLock() {
        ReentrantReadWriteLock seriesLock = new ReentrantReadWriteLock();
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10d, 11d, 12d).build();
        ConcurrentBarSeries series = ConstrainedSeriesSupport.seriesWithReadWriteLock(source, seriesLock);
        AtomicBoolean readUnderSeriesLock = new AtomicBoolean();
        // 如果同步记录在其边界被读取时，而当前线程持有序列读取锁，那么该记录将会死锁。
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(), new ZeroCostModel()) {
            @Override
            public Integer getEndIndex() {
                if (seriesLock.getReadHoldCount() > 0) {
                    readUnderSeriesLock.set(true);
                }
                return super.getEndIndex();
            }
        };
        record.enter(0, series.getBar(0).getClosePrice(), numFactory.one());

        CashFlow cashFlow = new CashFlow(series, record);

        assertFalse(readUnderSeriesLock.get());
        assertNumEquals(12d / 10d, cashFlow.getValue(2));
    }

    @Test
    public void recapturesWhenAWindowBarChangesWhileTheCurveIsBuilt() {
        CloseMutatingSeries mutating = new CloseMutatingSeries(numFactory);
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(),
                mutating.closeBackedCost());
        record.enter(0, mutating.series.getBar(0).getClosePrice(), numFactory.one());
        // 在构建者读取该更改信息时，在窗口验证完成后但更改尚未发布之前，会进行最后的局部更改。
        mutating.changeCloseOnBuildRead();

        CashFlow raced = new CashFlow(mutating.series, record);
        CashFlow settled = new CashFlow(mutating.series, record);

        assertNumEquals(150d, mutating.series.getBar(2).getClosePrice());
        assertEquals(settled.stream().toList(), raced.stream().toList());
    }

    @Test
    public void calculatePositionRejectsABarChangedWhileTheUpdateReadsIt() {
        CloseMutatingSeries mutating = new CloseMutatingSeries(numFactory);
        TradingRecord empty = new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(), new ZeroCostModel());
        CashFlow cashFlow = new CashFlow(mutating.series, empty);
        List<Num> before = cashFlow.stream().toList();
        Position open = new Position(TradeType.BUY, new ZeroCostModel(), mutating.closeBackedCost());
        open.operate(0, mutating.series.getBar(0).getClosePrice(), numFactory.one());
        mutating.changeCloseOnBuildRead();

        // 采用该持仓时，其价格将基于调整后的收盘价来定价，而持仓成本则基于旧有的持仓成本来估算。
        assertThrows(ConcurrentModificationException.class, () -> cashFlow.calculatePosition(open, 2));
        assertEquals(before, cashFlow.stream().toList());
    }

    @Test
    public void calculatePositionPricesABoundedCurveOnlyThroughItsCapturedBars() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 110d, 120d, 130d)
                .build();
        List<Integer> costEndIndices = new ArrayList<>();
        // 一种持仓成本，随着它所覆盖的 K 线数量的增加而增长，记录其每个被成交的端点。
        CostModel perBarCost = new CostModel() {
            @Override
            public Num calculate(Position position, int finalIndex) {
                costEndIndices.add(finalIndex);
                return numFactory.numOf(finalIndex - position.getEntry().getIndex());
            }

            @Override
            public Num calculate(Position position) {
                return calculate(position, position.getExit().getIndex());
            }

            @Override
            public Num calculate(Num price, Num amount) {
                return numFactory.zero();
            }

            @Override
            public boolean equals(CostModel otherModel) {
                return otherModel == this;
            }
        };
        TradingRecord empty = new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(), perBarCost);
        CashFlow bounded = new CashFlow(series, empty, 0, 1, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);
        Position open = new Position(TradeType.BUY, new ZeroCostModel(), perBarCost);
        open.operate(0, series.getBar(0).getClosePrice(), numFactory.one());
        BaseTradingRecord withOpen = new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(), perBarCost);
        withOpen.enter(0, series.getBar(0).getClosePrice(), numFactory.one());
        List<Num> expected = new CashFlow(series, withOpen, 0, 1, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET).stream().toList();
        costEndIndices.clear();

        // 第 2 和第 3 根 K 线位于曲线之外，因此后续请求的数量上限为 1。
        bounded.calculatePosition(open, 3);

        assertEquals(List.of(1), costEndIndices);
        assertEquals(expected, bounded.stream().toList());
    }

    /**
     * 一个已锁定的系列，其最后一根 K 线的结束时间可以像 {@code BaseBar.addPrice}
     * 在发布前所做的那样进行更改，在成本模型运行后，在该系列的读取锁定状态下，对该 K 线进行第二次读取时可以实现这一操作。
     */
    private static final class CloseMutatingSeries {

        private final NumFactory numFactory;
        private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
        private final Num[] lastClose;
        private final AtomicBoolean armed = new AtomicBoolean();
        private final AtomicBoolean costEvaluated = new AtomicBoolean();
        private int lockedReadsAfterCost;
        private final ConcurrentBarSeries series;

        private CloseMutatingSeries(NumFactory numFactory) {
            this.numFactory = numFactory;
            List<Bar> bars = new MockBarSeriesBuilder().withNumFactory(numFactory)
                    .withData(100d, 110d, 120d)
                    .build()
                    .getBarData();
            Bar last = bars.get(2);
            this.lastClose = new Num[] { last.getClosePrice() };
            Bar mutableLast = new BaseBar(last.getTimePeriod(), last.getBeginTime(), last.getEndTime(),
                    last.getOpenPrice(), last.getHighPrice(), last.getLowPrice(), last.getClosePrice(),
                    last.getVolume(), last.getAmount(), last.getTrades()) {
                @Override
                public Num getClosePrice() {
                    return lastClose[0];
                }
            };
            BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory)
                    .withBars(List.of(bars.get(0), bars.get(1), mutableLast))
                    .build();
            this.series = ConstrainedSeriesSupport.seriesWithReadWriteLock(source, lock, this::beforeBarRead);
        }

        private void changeCloseOnBuildRead() {
            costEvaluated.set(false);
            lockedReadsAfterCost = 0;
            armed.set(true);
        }

        private void beforeBarRead(int index) {
            if (index != 2 || !costEvaluated.get() || lock.getReadHoldCount() == 0) {
                return;
            }
            // 第一个锁定读取用于验证窗口；第二个则是构建过程。
            if (++lockedReadsAfterCost == 2 && armed.compareAndSet(true, false)) {
                lastClose[0] = numFactory.numOf(150d);
            }
        }

        private CostModel closeBackedCost() {
            return new CostModel() {
                @Override
                public Num calculate(Position position, int finalIndex) {
                    costEvaluated.set(true);
                    return series.getBar(finalIndex).getClosePrice().multipliedBy(numFactory.numOf(0.1d));
                }

                @Override
                public Num calculate(Position position) {
                    return calculate(position, position.getExit().getIndex());
                }

                @Override
                public Num calculate(Num price, Num amount) {
                    return numFactory.zero();
                }

                @Override
                public boolean equals(CostModel otherModel) {
                    return otherModel == this;
                }
            };
        }
    }

    @Test
    public void carriesRealizedPositionAcrossPrunedBeginButNotAnExplicitLaterStart() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 110d, 120d, 130d)
                .build();
        BaseTradingRecord record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series));
        series.setMaximumBarCount(2);

        CashFlow retainedHistory = new CashFlow(series, record);
        CashFlow laterWindow = new CashFlow(series, record, 2, 3, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);

        assertEquals(2, retainedHistory.getBeginIndex());
        assertNumEquals(1.1d, retainedHistory.getValue(2));
        assertNumEquals(1.1d, retainedHistory.getValue(3));
        assertNumEquals(1d, laterWindow.getValue(2));
        assertNumEquals(1d, laterWindow.getValue(3));
    }

    @Test
    public void recapturesWhenAHighPriceChangesDuringHoldingCostEvaluation() {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d, 110d, 120d).build();
        List<Bar> bars = new ArrayList<>();
        for (Bar bar : source.getBarData()) {
            Num price = bar.getClosePrice();
            bars.add(new BaseBar(bar.getTimePeriod(), bar.getBeginTime(), bar.getEndTime(), price, price, price, price,
                    bar.getVolume(), bar.getAmount(), bar.getTrades()));
        }
        Bar last = bars.get(2);
        Num[] lastHigh = { numFactory.numOf(125d) };
        Bar mutableLast = new BaseBar(last.getTimePeriod(), last.getBeginTime(), last.getEndTime(), last.getOpenPrice(),
                lastHigh[0], last.getLowPrice(), last.getClosePrice(), last.getVolume(), last.getAmount(),
                last.getTrades()) {
            @Override
            public Num getHighPrice() {
                return lastHigh[0];
            }
        };
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withBars(List.of(bars.get(0), bars.get(1), mutableLast))
                .build();
        long revision = series.getBarHistoryRevision();
        AtomicBoolean updateOnNextCost = new AtomicBoolean(true);
        CostModel highBackedCost = new CostModel() {
            @Override
            public Num calculate(Position position, int finalIndex) {
                Num high = new HighPriceIndicator(series).getValue(finalIndex);
                Num cost = high.multipliedBy(numFactory.numOf(0.1d));
                if (updateOnNextCost.compareAndSet(true, false)) {
                    lastHigh[0] = numFactory.numOf(150d);
                }
                return cost;
            }

            @Override
            public Num calculate(Position position) {
                return calculate(position, position.getExit().getIndex());
            }

            @Override
            public Num calculate(Num price, Num amount) {
                return numFactory.zero();
            }

            @Override
            public boolean equals(CostModel otherModel) {
                return otherModel == this;
            }
        };
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(), highBackedCost);
        record.enter(0, series.getBar(0).getClosePrice(), numFactory.one());

        CashFlow raced = new CashFlow(series, record);
        CashFlow settled = new CashFlow(series, record);

        assertNumEquals(150d, series.getBar(2).getHighPrice());
        assertEquals(revision, series.getBarHistoryRevision());
        assertEquals(settled.stream().toList(), raced.stream().toList());
    }

    @Test
    public void matchesEquivalentLogicalWindowAcrossModesHandlingAndIncrementalPricing() {
        for (EquityCurveMode mode : EquityCurveMode.values()) {
            for (OpenPositionHandling handling : OpenPositionHandling.values()) {
                BarSeries series = ConstrainedSeriesSupport.offsetSeries("bounded-cash-flow", numFactory, 2, 4, 0, 100d,
                        80d, 120d, 90d, 110d, 55d);
                BarSeries freshSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                        .withData(120d, 90d, 110d)
                        .build();

                BaseTradingRecord record = boundedRecord(2, 5);
                record.enter(0, numFactory.numOf(100d), numFactory.one());
                record.exit(1, numFactory.numOf(80d), numFactory.one());
                record.enter(1, numFactory.numOf(80d), numFactory.one());
                record.exit(3, numFactory.numOf(90d), numFactory.one());
                record.enter(4, numFactory.numOf(110d), numFactory.one());
                record.exit(4, numFactory.numOf(110d), numFactory.one());

                BaseTradingRecord equivalentRecord = boundedRecord(0, 2);
                Num entryPrice = mode == EquityCurveMode.MARK_TO_MARKET ? numFactory.numOf(120d)
                        : numFactory.numOf(80d);
                equivalentRecord.enter(0, entryPrice, numFactory.one());
                equivalentRecord.exit(1, numFactory.numOf(90d), numFactory.one());
                equivalentRecord.enter(2, numFactory.numOf(110d), numFactory.one());
                equivalentRecord.exit(2, numFactory.numOf(110d), numFactory.one());

                CashFlow actual = new CashFlow(series, record, 2, 4, mode, handling);
                CashFlow expected = new CashFlow(freshSeries, equivalentRecord, 0, 2, mode, handling);
                String context = "mode=" + mode + ", handling=" + handling;
                assertEquals(expected.stream().toList(), actual.stream().toList(), context);

                BaseTradingRecord emptyRecord = boundedRecord(2, 5);
                CashFlow incremental = new CashFlow(series, emptyRecord, 2, 4, mode, handling);
                incremental.calculatePosition(record.getPositions().get(1), 4);
                incremental.calculatePosition(record.getPositions().get(2), 4);
                assertEquals(actual.stream().toList(), incremental.stream().toList(), context + " incremental");
            }
        }
    }

    @Test
    public void treatsAnExitAfterTheLogicalEndAsOpenAtTheWindowClose() {
        for (EquityCurveMode mode : EquityCurveMode.values()) {
            for (OpenPositionHandling handling : OpenPositionHandling.values()) {
                BarSeries series = ConstrainedSeriesSupport.trailingConstrainedSeries("late-exit-cash-flow", numFactory,
                        4, 100d, 80d, 120d, 90d, 110d, 55d);
                BarSeries freshSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                        .withData(120d, 90d, 110d)
                        .build();
                BaseTradingRecord record = boundedRecord(2, 5);
                record.enter(3, numFactory.numOf(90d), numFactory.one());
                record.exit(5, numFactory.numOf(55d), numFactory.one());
                BaseTradingRecord equivalentRecord = boundedRecord(0, 3);
                equivalentRecord.enter(1, numFactory.numOf(90d), numFactory.one());

                CashFlow actual = new CashFlow(series, record, 2, 4, mode, handling);
                CashFlow expected = new CashFlow(freshSeries, equivalentRecord, 0, 2, mode, handling);
                String context = "mode=" + mode + ", handling=" + handling;
                assertEquals(expected.stream().toList(), actual.stream().toList(), context);

                CashFlow incremental = new CashFlow(series, boundedRecord(2, 5), 2, 4, mode, handling);
                if (handling != OpenPositionHandling.IGNORE) {
                    incremental.calculatePosition(record.getPositions().get(0), 4);
                }
                assertEquals(actual.stream().toList(), incremental.stream().toList(), context + " incremental");
            }
        }
    }

    @Test
    public void recapturesWhenABarBeforeTheWindowChangesDuringHoldingCostEvaluation() {
        PreWindowCostRace race = new PreWindowCostRace(numFactory);

        CashFlow raced = new CashFlow(race.series(), race.recordWithPosition(), PreWindowCostRace.WINDOW_BEGIN,
                PreWindowCostRace.WINDOW_END, EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.MARK_TO_MARKET);
        CashFlow settled = new CashFlow(race.series(), race.recordWithPosition(), PreWindowCostRace.WINDOW_BEGIN,
                PreWindowCostRace.WINDOW_END, EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.MARK_TO_MARKET);

        assertNumEquals(150d, race.entryClose());
        assertEquals(settled.stream().toList(), raced.stream().toList());
    }

    @Test
    public void rejectsAnIncrementalPositionWhoseHoldingCostReadsABarThatChangedBeforeTheWindow() {
        PreWindowCostRace race = new PreWindowCostRace(numFactory);
        CashFlow curve = new CashFlow(race.series(), race.emptyRecord(), PreWindowCostRace.WINDOW_BEGIN,
                PreWindowCostRace.WINDOW_END, EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.MARK_TO_MARKET);
        List<Num> before = curve.stream().toList();

        assertThrows(ConcurrentModificationException.class,
                () -> curve.calculatePosition(race.position(), PreWindowCostRace.WINDOW_END));

        assertEquals(before, curve.stream().toList());
    }

    private BaseTradingRecord boundedRecord(int startIndex, int endIndex) {
        return new BaseTradingRecord(TradeType.BUY, startIndex, endIndex, new ZeroCostModel(), new ZeroCostModel());
    }
}
