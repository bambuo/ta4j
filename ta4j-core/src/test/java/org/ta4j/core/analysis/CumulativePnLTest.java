/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.ta4j.core.TestUtils.assertNumEquals;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.ConcurrentBarSeries;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.ta4j.core.Bar;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.BaseTrade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.ExecutionMatchPolicy;
import org.ta4j.core.ExecutionSide;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.ConstrainedSeriesSupport;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.analysis.cost.FixedTransactionCostModel;
import org.ta4j.core.analysis.cost.FundingCostModel;
import org.ta4j.core.analysis.cost.LinearBorrowingCostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.helpers.FixedNumIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.NumFactory;

public class CumulativePnLTest extends AbstractIndicatorTest<org.ta4j.core.Indicator<Num>, Num> {

    public CumulativePnLTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void capturesRollingWindowUnderOneReadLease() {
        AtomicBoolean appendBeforeLock = new AtomicBoolean();
        ConcurrentBarSeries series = ConstrainedSeriesSupport.rollingSeriesWithAppendBeforeReadLock(numFactory,
                appendBeforeLock, 1.5d, 2.5d, 3.5d);
        BaseTradingRecord record = new BaseTradingRecord(Trade.buyAt(0, series));
        appendBeforeLock.set(true);

        CumulativePnL pnl = new CumulativePnL(series, record, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);

        // 在租赁中，追加操作会移除该条目对应的K 线：该窗口为[1, 2]，而该条目的价值等于窗口的第一个关闭价格（2.5）。因此，在索引 1 处损益为 0，在索引
        // 2 处为 3.5 - 2.5。
        assertEquals(1, pnl.getBeginIndex());
        assertNumEquals(numFactory.zero(), pnl.getValue(1));
        assertNumEquals(numFactory.numOf(3.5d).minus(numFactory.numOf(2.5d)), pnl.getValue(2));
        List<Num> materialized = pnl.stream().toList();
        series.barBuilder().closePrice(4.5d).add();
        // 在[2, 3]区间重新设定或重新计算的曲线将显示为 0 和 4.5 - 3.5；
        // 已实化的部分保持其数值不变。
        assertEquals(materialized, pnl.stream().toList());
        assertEquals(List.of(numFactory.zero(), numFactory.numOf(3.5d).minus(numFactory.numOf(2.5d))),
                pnl.stream().toList());
    }

    @Test
    public void sizeRemainsBoundToMaterializedValues() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        CumulativePnL pnl = new CumulativePnL(series, new BaseTradingRecord());

        series.barBuilder().closePrice(4d).add();
        assertEquals(3, pnl.getSize());
        series.setMaximumBarCount(1);
        assertEquals(3, pnl.getSize());
        assertEquals(3L, pnl.stream().count());
    }

    @Test
    public void sizeWithoutTrades() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5).build();
        var pnl = new CumulativePnL(series, new BaseTradingRecord());

        assertEquals(5, pnl.getSize());
        assertNumEquals(0, pnl.getValue(0));
        assertNumEquals(0, pnl.getValue(4));
    }

    @Test
    public void getBarSeriesReturnsBorrowedInstance() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 105, 110).build();
        CumulativePnL pnl = new CumulativePnL(series, new BaseTradingRecord());

        assertSame(series, pnl.getBarSeries());
    }

    @Test
    public void valuesPreWindowEntryAtFirstRetainedClose() {
        // 一个以两根 K 线为限的滚动窗口会移除进入窗口中的第一根 K 线（收盘 30）。
        // 该窗口仅包含从首次关闭时（40）开始的涨幅，因此其初始水平为零，而平仓后增加的数量为 50 - 40，而不是 50 - 30。
        BarSeries rolling = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        rolling.setMaximumBarCount(2);
        rolling.barBuilder().closePrice(30d).add();
        Trade entry = Trade.buyAt(0, rolling);
        rolling.barBuilder().closePrice(40d).add();
        rolling.barBuilder().closePrice(50d).add();
        var record = new BaseTradingRecord(entry, Trade.sellAt(2, rolling));

        CumulativePnL pnl = new CumulativePnL(rolling, record, EquityCurveMode.MARK_TO_MARKET);

        assertEquals(1, rolling.getBeginIndex());
        assertNumEquals(0, pnl.getValue(1));
        assertNumEquals(10, pnl.getValue(2));
    }

    @Test
    public void baselineValueIsTheCarriedPnLOfPositionsClosedBeforeTheWindow() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 110d, 121d, 131d)
                .build();
        var record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series), Trade.buyAt(2, series),
                Trade.sellAt(3, series));
        CumulativePnL fullHistory = new CumulativePnL(series, record);
        series.setMaximumBarCount(2);

        CumulativePnL retained = new CumulativePnL(series, record);

        assertEquals(2, retained.getBeginIndex());
        // 第一个交易在窗口关闭前结束：其第 10 位数据进入了窗口。
        assertNumEquals(10, retained.getBaselineValue());
        assertNumEquals(10, retained.getValue(2));
        assertNumEquals(fullHistory.getValue(3), retained.getValue(3));
        assertNumEquals(0, fullHistory.getBaselineValue());
    }

    @Test
    public void closedPositionMarkedBeforeExitExcludesFutureSettlements() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 100d, 100d, 100d, 100d, 100d)
                .build();
        var funding = new FundingCostModel(new FixedNumIndicator(series, 0, 0, 0.02, 0, -0.05, 0.1));
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(), funding);
        record.enter(0, numFactory.hundred(), numFactory.one());
        record.exit(4, numFactory.hundred(), numFactory.one());

        CumulativePnL throughTwo = new CumulativePnL(series, record, 2);
        CumulativePnL throughExit = new CumulativePnL(series, record);

        assertNumEquals(0, throughTwo.getValue(1));
        assertNumEquals(-2, throughTwo.getValue(2));
        assertNumEquals(throughTwo.getValue(2), throughExit.getValue(2));
        assertNumEquals(-2, throughExit.getValue(3));
        assertNumEquals(3, throughExit.getValue(4));
        assertNumEquals(3, throughExit.getValue(5));
    }

    @Test
    public void holdingCostUsesModelAtEachIndexRatherThanSmearingFinalCost() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 100d, 100d, 100d)
                .build();
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(),
                new FixedTransactionCostModel(1.5d));
        record.enter(0, numFactory.hundred(), numFactory.one());
        record.exit(3, numFactory.hundred(), numFactory.one());

        CumulativePnL marked = new CumulativePnL(series, record, EquityCurveMode.MARK_TO_MARKET);
        assertNumEquals(-1.5d, marked.getValue(1));
        assertNumEquals(-1.5d, marked.getValue(2));
        assertNumEquals(-3d, marked.getValue(3));
    }

    @Test
    public void sizedLongAndShortIncludeAccruedFundingAndTransactionFees() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 110d, 120d, 130d, 140d, 150d)
                .build();
        var funding = new FundingCostModel(new FixedNumIndicator(series, 0, 0.001, 0, 0.002, 0, 0));

        for (TradeType side : TradeType.values()) {
            BaseTradingRecord record = new BaseTradingRecord(side, new FixedTransactionCostModel(1d), funding);
            record.enter(0, numFactory.numOf(100d), numFactory.two());
            record.exit(4, numFactory.numOf(140d), numFactory.two());

            CumulativePnL marked = new CumulativePnL(series, record, EquityCurveMode.MARK_TO_MARKET);
            CumulativePnL realized = new CumulativePnL(series, record, EquityCurveMode.REALIZED);
            boolean isLong = side == TradeType.BUY;
            assertNumEquals(isLong ? 18.78d : -20.78d, marked.getValue(1));
            assertNumEquals(isLong ? 38.78d : -40.78d, marked.getValue(2));
            assertNumEquals(isLong ? 58.26d : -60.26d, marked.getValue(3));
            assertNumEquals(isLong ? 77.26d : -81.26d, marked.getValue(4));
            assertNumEquals(marked.getValue(4), marked.getValue(5));
            assertNumEquals(numFactory.zero(), realized.getValue(3));
            assertNumEquals(marked.getValue(4), realized.getValue(4));
            assertNumEquals(record.getPositions().get(0).getProfit(), marked.getValue(4), 1e-12);
        }
    }

    @Test
    public void sizedPnlDeductsWholeTradeFeesWithoutPerUnitRounding() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d, 101d).build();
        var fees = new FixedTransactionCostModel(1d);
        Position position = new Position(Trade.buyAt(0, numFactory.numOf(100d), numFactory.three(), fees),
                Trade.sellAt(1, numFactory.numOf(101d), numFactory.three(), fees));

        CumulativePnL marked = new CumulativePnL(series, position, EquityCurveMode.MARK_TO_MARKET);
        CumulativePnL realized = new CumulativePnL(series, position, EquityCurveMode.REALIZED);
        assertEquals(numFactory.one(), position.getProfit());
        assertEquals(position.getProfit(), marked.getValue(1));
        assertEquals(position.getProfit(), realized.getValue(1));
    }

    @Test
    public void realizedPnlUsesTheActualAmountsOfBothTrades() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d, 110d, 120d).build();
        Position position = new Position(Trade.buyAt(0, numFactory.numOf(100d), numFactory.three()),
                Trade.sellAt(2, numFactory.numOf(120d), numFactory.one()));

        CumulativePnL marked = new CumulativePnL(series, new BaseTradingRecord(), EquityCurveMode.MARK_TO_MARKET);
        CumulativePnL realized = new CumulativePnL(series, new BaseTradingRecord(), EquityCurveMode.REALIZED);
        marked.calculatePosition(position, 2);
        realized.calculatePosition(position, 2);
        assertNumEquals(30, marked.getValue(1));
        assertNumEquals(-180, position.getProfit());
        assertNumEquals(position.getProfit(), marked.getValue(2));
        assertNumEquals(position.getProfit(), realized.getValue(2));
    }

    @Test
    public void sizedPnlUsesRetainedBasisAndCarriesPreWindowRealizedProfit() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 110d, 120d, 130d, 140d, 150d)
                .build();
        var borrowing = new LinearBorrowingCostModel(0.01d, LinearBorrowingCostModel.Applicability.LONG_ONLY);
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, new FixedTransactionCostModel(1d), borrowing);
        record.enter(0, numFactory.numOf(100d), numFactory.two());
        record.exit(4, numFactory.numOf(140d), numFactory.two());

        CumulativePnL fullHistory = new CumulativePnL(series, record);
        assertNumEquals(70, fullHistory.getValue(4));
        series.setMaximumBarCount(4);
        CumulativePnL retained = new CumulativePnL(series, record, EquityCurveMode.MARK_TO_MARKET);
        assertNumEquals(0, retained.getValue(2));
        assertNumEquals(18, retained.getValue(3));
        assertNumEquals(35, retained.getValue(4));
        assertNumEquals(35, retained.getValue(5));

        series.setMaximumBarCount(1);
        CumulativePnL carried = new CumulativePnL(series, record, EquityCurveMode.MARK_TO_MARKET);
        assertNumEquals(70, carried.getBaselineValue());
        assertNumEquals(70, carried.getValue(5));
    }

    @Test
    public void stagedPartialExitsUseLotAmountsAndAllocatedFees() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 110d, 120d, 130d)
                .build();
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, ExecutionMatchPolicy.FIFO, new ZeroCostModel(),
                new ZeroCostModel(), null, null);
        record.operate(new BaseTrade(0, Instant.EPOCH, numFactory.numOf(100d), numFactory.three(), numFactory.numOf(3d),
                ExecutionSide.BUY, null, null));
        record.operate(new BaseTrade(2, Instant.EPOCH, numFactory.numOf(120d), numFactory.one(), numFactory.one(),
                ExecutionSide.SELL, null, null));
        record.operate(new BaseTrade(3, Instant.EPOCH, numFactory.numOf(130d), numFactory.two(), numFactory.two(),
                ExecutionSide.SELL, null, null));

        CumulativePnL marked = new CumulativePnL(series, record, EquityCurveMode.MARK_TO_MARKET);
        CumulativePnL realized = new CumulativePnL(series, record, EquityCurveMode.REALIZED);
        assertNumEquals(27, marked.getValue(1));
        assertNumEquals(56, marked.getValue(2));
        assertNumEquals(74, marked.getValue(3));
        assertNumEquals(0, realized.getValue(1));
        assertNumEquals(18, realized.getValue(2));
        assertNumEquals(74, realized.getValue(3));
        assertNumEquals(record.getPositions().get(0).getProfit().plus(record.getPositions().get(1).getProfit()),
                marked.getValue(3));

        for (EquityCurveMode mode : EquityCurveMode.values()) {
            CumulativePnL incremental = new CumulativePnL(series, new BaseTradingRecord(), mode);
            for (Position position : record.getPositions()) {
                incremental.calculatePosition(position, series.getEndIndex());
            }
            assertSameValues(mode == EquityCurveMode.MARK_TO_MARKET ? marked : realized, incremental);
        }
    }

    @Test
    public void retainedHeadNetsPreWindowHoldingPeriodsOutOfTheValuationBasis() {
        BarSeries rolling = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        rolling.setMaximumBarCount(2);
        rolling.barBuilder().closePrice(100d).add();
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(),
                new LinearBorrowingCostModel(4d / 300d, LinearBorrowingCostModel.Applicability.LONG_ONLY));
        record.enter(0, rolling.getBar(0).getClosePrice(), numFactory.one());
        rolling.barBuilder().closePrice(110d).add();
        rolling.barBuilder().closePrice(120d).add();
        rolling.barBuilder().closePrice(130d).add();
        assertEquals(2, rolling.getBeginIndex());

        CumulativePnL pnl = new CumulativePnL(rolling, record, EquityCurveMode.MARK_TO_MARKET);

        // 每根 K 线包含 4/3 的持仓变化；窗口基础已包含 8/3。
        Num averageCost = numFactory.numOf(4d).dividedBy(numFactory.numOf(3));
        assertNumEquals(numFactory.zero(), pnl.getValue(2), 1e-12);
        Num expectedNext = numFactory.numOf(10d).minus(averageCost);
        assertNumEquals(expectedNext, pnl.getValue(3), 1e-12);
    }

    @Test
    public void markToMarketHoldingCostAccruesPerPeriodAndEndsAtRealizedValue() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 100d, 100d, 100d)
                .build();
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(),
                new LinearBorrowingCostModel(0.01d, LinearBorrowingCostModel.Applicability.LONG_ONLY));
        record.enter(0, series.getBar(0).getClosePrice(), numFactory.one());
        record.exit(3, series.getBar(3).getClosePrice(), numFactory.one());

        CumulativePnL markToMarket = new CumulativePnL(series, record, EquityCurveMode.MARK_TO_MARKET);
        CumulativePnL realized = new CumulativePnL(series, record, EquityCurveMode.REALIZED);

        assertNumEquals(-1, markToMarket.getValue(1));
        assertNumEquals(-2, markToMarket.getValue(2));
        assertNumEquals(-3, markToMarket.getValue(3));
        assertNumEquals(realized.getValue(3), markToMarket.getValue(3));
    }

    @Test
    public void flatPriceHoldingCostRemainsCumulativeInsideRetainedWindow() {
        BarSeries rolling = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        rolling.setMaximumBarCount(3);
        rolling.barBuilder().closePrice(100d).add();
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(),
                new LinearBorrowingCostModel(0.01d, LinearBorrowingCostModel.Applicability.LONG_ONLY));
        record.enter(0, rolling.getBar(0).getClosePrice(), numFactory.one());
        rolling.barBuilder().closePrice(100d).add();
        rolling.barBuilder().closePrice(100d).add();
        rolling.barBuilder().closePrice(100d).add();
        rolling.barBuilder().closePrice(100d).add();

        CumulativePnL pnl = new CumulativePnL(rolling, record, EquityCurveMode.MARK_TO_MARKET);

        // 每根 K 线对应一个单位的数据，以窗口为基础进行衡量。
        assertEquals(2, rolling.getBeginIndex());
        assertNumEquals(numFactory.zero(), pnl.getValue(2), 1e-12);
        assertNumEquals(numFactory.numOf(-1d), pnl.getValue(3), 1e-12);
        assertNumEquals(numFactory.numOf(-2d), pnl.getValue(4), 1e-12);
    }

    @Test
    public void exitAtFirstRetainedIndexIsNotDoubleCounted() {
        // endIndex == seriesBegin：窗口前的进入操作在那一根 K 线上的价值
        // 关闭（40）后，平仓的成交价在 45，所以水平是 45 - 40，加一次作为标记，再加一次作为平仓的 delta。
        BarSeries rolling = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        rolling.setMaximumBarCount(2);
        rolling.barBuilder().closePrice(30d).add();
        Trade entry = Trade.buyAt(0, rolling);
        rolling.barBuilder().closePrice(40d).add();
        Trade exitTrade = Trade.sellAt(1, numFactory.numOf(45d), numFactory.one());
        rolling.barBuilder().closePrice(50d).add();
        var record = new BaseTradingRecord(entry, exitTrade);

        CumulativePnL pnl = new CumulativePnL(rolling, record, EquityCurveMode.MARK_TO_MARKET);
        assertNumEquals(5, pnl.getValue(1));
        assertNumEquals(5, pnl.getValue(2));
    }

    @Test
    public void markToMarketPreWindowEntryMatchesEntryAtTheRetainedWindowStart() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 110d, 99d, 121d, 110d, 132d)
                .build();
        // Oracle：无需持仓成本，在窗口之前进入的多头持仓将获得收益。
        // 与在窗口首次关闭时买入的投资者所持有的相同损益（121）。
        TradingRecord predating = new BaseTradingRecord(Trade.buyAt(1, series), Trade.sellAt(4, series));
        TradingRecord atStart = new BaseTradingRecord(Trade.buyAt(3, series), Trade.sellAt(4, series));
        series.setMaximumBarCount(3);

        CumulativePnL pnl = new CumulativePnL(series, predating, EquityCurveMode.MARK_TO_MARKET);
        CumulativePnL oracle = new CumulativePnL(series, atStart, EquityCurveMode.MARK_TO_MARKET);

        assertEquals(3, series.getBeginIndex());
        assertNumEquals(-11, pnl.getValue(5));
        for (int index = 3; index <= 5; index++) {
            assertNumEquals(oracle.getValue(index), pnl.getValue(index));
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

        CumulativePnL pnl = new CumulativePnL(series, record, EquityCurveMode.MARK_TO_MARKET);

        // 每根 K 线借入 1%的 100，即每根 K 线为 1。窗口[3, 5]的值表示……
        // 以 100 + 2 表示指数 3 带来的进位；标记所欠的金额为 103 和 104，因此利润分别为 0、-1、-2：仅指窗口内的进位，不包括开仓时的 4。
        assertEquals(3, series.getBeginIndex());
        assertNumEquals(numFactory.zero(), pnl.getValue(3), 1e-12);
        assertNumEquals(numFactory.numOf(-1d), pnl.getValue(4), 1e-12);
        assertNumEquals(numFactory.numOf(-2d), pnl.getValue(5), 1e-12);
    }

    @Test
    public void realizedKeepsEntryPriceCostBasisForPreWindowEntry() {
        BarSeries rolling = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(30d, 40d, 50d).build();
        TradingRecord record = new BaseTradingRecord(Trade.buyAt(0, rolling), Trade.sellAt(2, rolling));
        rolling.setMaximumBarCount(2);

        CumulativePnL realized = new CumulativePnL(rolling, record, EquityCurveMode.REALIZED);
        CumulativePnL markToMarket = new CumulativePnL(rolling, record, EquityCurveMode.MARK_TO_MARKET);

        // 实现的净利润为收益减去 30 倍的成本基础，在平仓时记录；
        // 按市值计价时，仅对窗口进行 50 - 40 的扣减。
        assertEquals(1, rolling.getBeginIndex());
        assertNumEquals(0, realized.getValue(1));
        assertNumEquals(20, realized.getValue(2));
        assertNumEquals(10, markToMarket.getValue(2));
    }

    @Test
    public void longAndShortPositions() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 105, 95, 90).build();
        var record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series), Trade.sellAt(2, series),
                Trade.buyAt(3, series));

        var pnl = new CumulativePnL(series, record);
        assertNumEquals(0, pnl.getValue(0));
        assertNumEquals(5, pnl.getValue(1));
        assertNumEquals(5, pnl.getValue(2));
        assertNumEquals(10, pnl.getValue(3));
    }

    @Test
    public void openPositionUsesFinalPrice() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 105, 102).build();
        var record = new BaseTradingRecord(Trade.buyAt(0, series));

        var pnl = new CumulativePnL(series, record);
        assertNumEquals(0, pnl.getValue(0));
        assertNumEquals(5, pnl.getValue(1));
        assertNumEquals(2, pnl.getValue(2));
    }

    @Test
    public void realizedModeUsesExitOnly() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 110, 105).build();
        var record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(2, series));

        var pnl = new CumulativePnL(series, record, EquityCurveMode.REALIZED);
        assertNumEquals(0, pnl.getValue(0));
        assertNumEquals(0, pnl.getValue(1));
        assertNumEquals(5, pnl.getValue(2));
    }

    @Test
    public void realizedModeIgnoresOpenPosition() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 105, 102).build();
        var record = new BaseTradingRecord(Trade.buyAt(0, series));

        var pnl = new CumulativePnL(series, record, EquityCurveMode.REALIZED);
        assertNumEquals(0, pnl.getValue(0));
        assertNumEquals(0, pnl.getValue(1));
        assertNumEquals(0, pnl.getValue(2));
    }

    @Test
    public void cumulativePnLTwoPositionsPinsExitDeltaOnExitBar() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d, 4d).build();
        var record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(2, series), Trade.buyAt(2, series),
                Trade.sellAt(3, series));

        var pnl = new CumulativePnL(series, record);

        assertNumEquals(0, pnl.getValue(0));
        assertNumEquals(1, pnl.getValue(1));
        assertNumEquals(2, pnl.getValue(2));
        assertNumEquals(3, pnl.getValue(3));
    }

    @Test
    public void cumulativePnLRealizedTwoPositionsWithAdjacentExits() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d, 4d).build();
        var record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(2, series), Trade.buyAt(2, series),
                Trade.sellAt(3, series));

        var pnl = new CumulativePnL(series, record, EquityCurveMode.REALIZED);

        assertNumEquals(0, pnl.getValue(0));
        assertNumEquals(0, pnl.getValue(1));
        assertNumEquals(2, pnl.getValue(2));
        assertNumEquals(3, pnl.getValue(3));
    }

    @Test
    public void markToMarketCanIgnoreOpenPosition() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 105, 102).build();
        var record = new BaseTradingRecord(Trade.buyAt(0, series));

        var pnl = new CumulativePnL(series, record, EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.IGNORE);
        assertNumEquals(0, pnl.getValue(0));
        assertNumEquals(0, pnl.getValue(1));
        assertNumEquals(0, pnl.getValue(2));
    }

    @Test
    public void realizedModeIgnoresOpenPositionEvenWithMarkToMarketHandling() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 105, 102).build();
        var record = new BaseTradingRecord(Trade.buyAt(0, series));

        var pnl = new CumulativePnL(series, record, EquityCurveMode.REALIZED, OpenPositionHandling.MARK_TO_MARKET);
        assertNumEquals(0, pnl.getValue(0));
        assertNumEquals(0, pnl.getValue(1));
        assertNumEquals(0, pnl.getValue(2));
    }

    @Test
    public void markToMarketRespectsFinalIndexForOpenPositions() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 110, 120).build();
        var record = new BaseTradingRecord(Trade.buyAt(0, series));

        var pnl = new CumulativePnL(series, record, 1, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);
        assertNumEquals(0, pnl.getValue(0));
        assertNumEquals(10, pnl.getValue(1));
    }

    @Test
    public void openShortPositionMarkToMarketAndRealized() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 95, 90).build();
        var record = new BaseTradingRecord(Trade.sellAt(0, series));

        var markToMarket = new CumulativePnL(series, record);
        assertNumEquals(0, markToMarket.getValue(0));
        assertNumEquals(5, markToMarket.getValue(1));
        assertNumEquals(10, markToMarket.getValue(2));

        var realized = new CumulativePnL(series, record, EquityCurveMode.REALIZED);
        assertNumEquals(0, realized.getValue(0));
        assertNumEquals(0, realized.getValue(1));
        assertNumEquals(0, realized.getValue(2));
    }

    @Test
    public void positionConstructorUsesMarkToMarket() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 110, 105).build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(2, series));

        var pnl = new CumulativePnL(series, position);
        assertNumEquals(0, pnl.getValue(0));
        assertNumEquals(10, pnl.getValue(1));
        assertNumEquals(5, pnl.getValue(2));
    }

    @Test
    public void positionConstructorUsesRealizedMode() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 110, 105).build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(2, series));

        var pnl = new CumulativePnL(series, position, EquityCurveMode.REALIZED);
        assertNumEquals(0, pnl.getValue(0));
        assertNumEquals(0, pnl.getValue(1));
        assertNumEquals(5, pnl.getValue(2));
    }

    @Test
    public void cumulativePnL_markToMarket_doesNotUseFutureExitPriceWhenExitAfterFinalIndex() {
        var series = new MockBarSeriesBuilder().withData(10d, 11d, 12d, 13d, 100d).build();
        var tradingRecord = new BaseTradingRecord();
        tradingRecord.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        tradingRecord.exit(4, series.getBar(4).getClosePrice(), series.numFactory().one());

        var cumulativePnL = new CumulativePnL(series, tradingRecord, 2, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);

        var expected = series.getBar(2).getClosePrice().minus(series.getBar(0).getClosePrice());
        assertNumEquals(cumulativePnL.getValue(2), expected);
    }

    @Test
    public void cumulativePnL_ignore_skipsPositionsThatAreOpenAtFinalIndex() {
        var series = new MockBarSeriesBuilder().withData(10d, 11d, 12d, 13d, 100d).build();
        var tradingRecord = new BaseTradingRecord();
        tradingRecord.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        tradingRecord.exit(4, series.getBar(4).getClosePrice(), series.numFactory().one());

        var cumulativePnL = new CumulativePnL(series, tradingRecord, 2, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.IGNORE);

        assertNumEquals(cumulativePnL.getValue(2), series.numFactory().zero());
    }

    @Test
    public void cumulativePnLIncludesMultipleOpenLotsFromBaseTradingRecord() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10d, 12d, 14d).build();
        var record = new BaseTradingRecord(TradeType.BUY, ExecutionMatchPolicy.FIFO, new ZeroCostModel(),
                new ZeroCostModel(), null, null);

        record.operate(new BaseTrade(0, Instant.EPOCH, series.getBar(0).getClosePrice(), numFactory.one(), null,
                ExecutionSide.BUY, null, null));
        record.operate(new BaseTrade(1, Instant.EPOCH, series.getBar(1).getClosePrice(), numFactory.one(), null,
                ExecutionSide.BUY, null, null));

        var pnl = new CumulativePnL(series, record, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);

        assertNumEquals(0, pnl.getValue(0));
        assertNumEquals(2, pnl.getValue(1));
        assertNumEquals(6, pnl.getValue(2));
    }

    @Test
    public void constructorWithFinalIndexDelegatesToMain() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 110, 105).build();
        var record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(2, series));

        int typicalIndex = series.getEndIndex();
        int beyondEnd = series.getEndIndex() + 2;

        var expectedTypical = new CumulativePnL(series, record, typicalIndex, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);
        var actualTypical = new CumulativePnL(series, record, typicalIndex);
        assertSameValues(expectedTypical, actualTypical);

        var expectedBeyond = new CumulativePnL(series, record, beyondEnd, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);
        var actualBeyond = new CumulativePnL(series, record, beyondEnd);
        assertSameValues(expectedBeyond, actualBeyond);
    }

    @Test
    public void constructorWithFinalIndexAndModeDelegatesToMain() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 110, 105).build();
        var record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(2, series));

        int typicalIndex = series.getEndIndex();
        int beyondEnd = series.getEndIndex() + 2;

        var expectedTypical = new CumulativePnL(series, record, typicalIndex, EquityCurveMode.REALIZED,
                OpenPositionHandling.MARK_TO_MARKET);
        var actualTypical = new CumulativePnL(series, record, typicalIndex, EquityCurveMode.REALIZED);
        assertSameValues(expectedTypical, actualTypical);

        var expectedBeyond = new CumulativePnL(series, record, beyondEnd, EquityCurveMode.REALIZED,
                OpenPositionHandling.MARK_TO_MARKET);
        var actualBeyond = new CumulativePnL(series, record, beyondEnd, EquityCurveMode.REALIZED);
        assertSameValues(expectedBeyond, actualBeyond);
    }

    @Test
    public void constructorWithOpenPositionHandlingDelegatesToMain() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 110, 105).build();
        var record = new BaseTradingRecord(Trade.buyAt(0, series));

        var expected = new CumulativePnL(series, record, record.getEndIndex(series), EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.IGNORE);
        var actual = new CumulativePnL(series, record, OpenPositionHandling.IGNORE);

        assertSameValues(expected, actual);
    }

    @Test
    public void cumulativePnLHandlesDecreasingExitIndices() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10d, 11d, 12d, 13d, 14d, 15d)
                .build();
        // 先进先出匹配规则会先关闭最新的单笔交易：在持仓列表中，即使 3 < 5，5 的平仓操作也会优先于 3 的平仓操作。
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, ExecutionMatchPolicy.LIFO, new ZeroCostModel(),
                new ZeroCostModel(), null, null);
        record.operate(new BaseTrade(0, Instant.EPOCH, series.getBar(0).getClosePrice(), numFactory.one(), null,
                ExecutionSide.BUY, null, null));
        record.operate(new BaseTrade(2, Instant.EPOCH, series.getBar(2).getClosePrice(), numFactory.one(), null,
                ExecutionSide.BUY, null, null));
        record.operate(new BaseTrade(5, Instant.EPOCH, series.getBar(5).getClosePrice(), numFactory.one(), null,
                ExecutionSide.SELL, null, null));
        record.operate(new BaseTrade(3, Instant.EPOCH, series.getBar(3).getClosePrice(), numFactory.one(), null,
                ExecutionSide.SELL, null, null));

        for (EquityCurveMode mode : EquityCurveMode.values()) {
            CumulativePnL actual = new CumulativePnL(series, record, mode);
            CumulativePnL reference = new CumulativePnL(series, new BaseTradingRecord(), mode);
            for (Position position : record.getPositions()) {
                reference.calculatePosition(position, series.getEndIndex());
            }

            assertSameValues(reference, actual);
        }
    }

    @Test
    public void repeatedCalculateComposesOntoPriorCurveData() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10d, 11d, 12d, 13d, 14d, 15d)
                .build();
        TradingRecord recordA = closedPositionRecord(series, 0, 2);
        TradingRecord recordB = closedPositionRecord(series, 3, 5);

        for (EquityCurveMode mode : EquityCurveMode.values()) {
            // 参考：通过每个持仓组合而成的每个持仓
            // 将信息绘制在一条共享的曲线上。
            CumulativePnL reference = new CumulativePnL(series, new BaseTradingRecord(), mode,
                    OpenPositionHandling.IGNORE);
            for (Position position : recordA.getPositions()) {
                reference.calculatePosition(position, series.getEndIndex());
            }
            for (Position position : recordB.getPositions()) {
                reference.calculatePosition(position, series.getEndIndex());
            }

            CumulativePnL reused = new CumulativePnL(series, new BaseTradingRecord(), mode,
                    OpenPositionHandling.IGNORE);
            reused.calculate(recordA, series.getEndIndex(), OpenPositionHandling.IGNORE);
            Num valueAfterFirst = reused.getValue(4);

            // 计算空记录时，不得重置之前的曲线数据。
            reused.calculate(new BaseTradingRecord(), series.getEndIndex(), OpenPositionHandling.IGNORE);
            assertNumEquals(valueAfterFirst, reused.getValue(4));

            reused.calculate(recordB, series.getEndIndex(), OpenPositionHandling.IGNORE);
            for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
                assertNumEquals(reference.getValue(i), reused.getValue(i));
            }
        }
    }

    @Test
    public void repeatedCalculatePreservesPerPositionArithmeticOrder() {
        // 这些价格产生的差额总和超过了小数精度，这导致了加法顺序的差异：将多个持仓的记录组合后的平仓差额，在一步内完成，其最后一位数字可能会与逐个执行每个持仓时的最后一位数字不同。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(DecimalNumFactory.getInstance())
                .withData(31.12345678901234d, 37.98765432109876d, 41.13579111357911d, 43.2468101224681d,
                        47.36912151836912d, 53.4851620485162d, 59.61723429617234d, 61.73935654739356d)
                .build();
        TradingRecord recordA = closedPositionRecord(series, 0, 2);
        TradingRecord recordB = multiPositionRecord(series, 3, 5, 6, 7);

        for (EquityCurveMode mode : EquityCurveMode.values()) {
            CumulativePnL reference = new CumulativePnL(series, new BaseTradingRecord(), mode,
                    OpenPositionHandling.IGNORE);
            for (Position position : recordA.getPositions()) {
                reference.calculatePosition(position, series.getEndIndex());
            }
            for (Position position : recordB.getPositions()) {
                reference.calculatePosition(position, series.getEndIndex());
            }

            CumulativePnL reused = new CumulativePnL(series, new BaseTradingRecord(), mode,
                    OpenPositionHandling.IGNORE);
            reused.calculate(recordA, series.getEndIndex(), OpenPositionHandling.IGNORE);
            reused.calculate(recordB, series.getEndIndex(), OpenPositionHandling.IGNORE);
            for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
                assertNumEquals(reference.getValue(i), reused.getValue(i));
            }
        }
    }

    @Test
    public void cumulativePnLPreservesPrunedSeriesBeginIndex() {
        BarSeries full = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d, 4d, 5d).build();
        TradingRecord fullRecord = closedPositionRecord(full, 3, 4);
        CumulativePnL reference = new CumulativePnL(full, fullRecord);

        BarSeries pruned = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d, 4d, 5d).build();
        TradingRecord prunedRecord = closedPositionRecord(pruned, 3, 4);
        pruned.setMaximumBarCount(3);
        assertEquals(2, pruned.getBeginIndex());

        CumulativePnL cumulativePnL = new CumulativePnL(pruned, prunedRecord);
        for (int i = pruned.getBeginIndex(); i <= pruned.getEndIndex(); i++) {
            assertNumEquals(reference.getValue(i), cumulativePnL.getValue(i));
        }
    }

    private static TradingRecord closedPositionRecord(BarSeries series, int entryIndex, int exitIndex) {
        NumFactory numFactory = series.numFactory();
        BaseTradingRecord record = new BaseTradingRecord();
        record.operate(new BaseTrade(entryIndex, Instant.EPOCH, series.getBar(entryIndex).getClosePrice(),
                numFactory.one(), null, ExecutionSide.BUY, null, null));
        record.operate(new BaseTrade(exitIndex, Instant.EPOCH, series.getBar(exitIndex).getClosePrice(),
                numFactory.one(), null, ExecutionSide.SELL, null, null));
        return record;
    }

    private static TradingRecord multiPositionRecord(BarSeries series, int... entryExitIndexes) {
        if (entryExitIndexes.length % 2 != 0) {
            throw new IllegalArgumentException("entryExitIndexes must contain complete (entry, exit) pairs");
        }
        NumFactory numFactory = series.numFactory();
        BaseTradingRecord record = new BaseTradingRecord();
        for (int i = 0; i < entryExitIndexes.length; i += 2) {
            int entryIndex = entryExitIndexes[i];
            int exitIndex = entryExitIndexes[i + 1];
            record.operate(new BaseTrade(entryIndex, Instant.EPOCH, series.getBar(entryIndex).getClosePrice(),
                    numFactory.one(), null, ExecutionSide.BUY, null, null));
            record.operate(new BaseTrade(exitIndex, Instant.EPOCH, series.getBar(exitIndex).getClosePrice(),
                    numFactory.one(), null, ExecutionSide.SELL, null, null));
        }
        return record;
    }

    private void assertSameValues(CumulativePnL expected, CumulativePnL actual) {
        assertEquals(expected.getSize(), actual.getSize());
        for (int i = 0; i < expected.getSize(); i++) {
            assertNumEquals(expected.getValue(i), actual.getValue(i));
        }
    }

    @Test
    public void preservesLogicalOffsetForTradeAtNonzeroIndex() {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10d, 20d, 30d).build();
        BarSeries offset = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withBars(source.getBarData())
                .withBeginIndex(10)
                .build();
        var record = new BaseTradingRecord(Trade.buyAt(10, offset), Trade.sellAt(12, offset));

        CumulativePnL pnl = new CumulativePnL(offset, record, EquityCurveMode.REALIZED);

        assertEquals(10, pnl.getBarSeries().getBeginIndex());
        assertEquals(12, pnl.getBarSeries().getEndIndex());
        assertEquals(10, pnl.getBarSeries().getRemovedBarsCount());
        assertNumEquals(20, pnl.getValue(12));
    }

    @Test
    public void valuesAreAddressableAtTerminalOffsetWithoutAbsoluteSizing() {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10d).build();
        BarSeries terminal = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withBars(source.getBarData())
                .withBeginIndex(Integer.MAX_VALUE)
                .build();
        CumulativePnL pnl = new CumulativePnL(terminal, new BaseTradingRecord());

        assertEquals(Integer.MAX_VALUE, pnl.getBarSeries().getEndIndex());
        assertEquals(1, pnl.getSize());
        assertNumEquals(0, pnl.getValue(Integer.MAX_VALUE));
    }

    @Test
    public void openTerminalPositionDoesNotWrapLoopIndexes() {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10d).build();
        BarSeries terminal = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withBars(source.getBarData())
                .withBeginIndex(Integer.MAX_VALUE)
                .build();
        var record = new BaseTradingRecord(Trade.buyAt(Integer.MAX_VALUE, terminal));

        CumulativePnL pnl = new CumulativePnL(terminal, record);

        assertNumEquals(0, pnl.getValue(Integer.MAX_VALUE));
    }

    @Test
    public void outOfWindowReadsReturnNeutralZero() {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10d, 20d, 30d).build();
        BarSeries offset = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withBars(source.getBarData())
                .withBeginIndex(10)
                .build();
        var record = new BaseTradingRecord(Trade.buyAt(10, offset), Trade.sellAt(12, offset));
        CumulativePnL pnl = new CumulativePnL(offset, record, EquityCurveMode.REALIZED);

        assertNumEquals(0, pnl.getValue(9));
        assertNumEquals(0, pnl.getValue(13));
        assertNumEquals(20, pnl.getValue(12));
    }

    @Test
    public void ignoresTradesOutsideAnEmptyLogicalWindow() {
        BarSeries series = ConstrainedSeriesSupport.emptyLogicalSeries("empty-window", numFactory, 100d);
        Num one = numFactory.one();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, numFactory.numOf(100d), one),
                Trade.sellAt(0, numFactory.numOf(50d), one));

        CumulativePnL pnl = new CumulativePnL(series, tradingRecord);

        assertNumEquals(0, pnl.getValue(0));
        assertEquals(0, pnl.getSize());
    }

    @Test
    public void marksPositionExitingAfterTheWindowAtTheWindowClose() {
        BarSeries series = ConstrainedSeriesSupport.trailingConstrainedSeries("trailing-exit", numFactory, 1, 10d, 20d,
                30d);
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.TradeType.BUY, 0, 1, null, null);
        tradingRecord.enter(0, series.getBar(0).getClosePrice(), numFactory.one());
        tradingRecord.exit(2, series.getBar(2).getClosePrice(), numFactory.one());

        CumulativePnL pnl = new CumulativePnL(series, tradingRecord);

        // 标记在最后一个窗口关闭时（20 - 10），而不是在之后的平仓时（30 - 10）。
        assertNumEquals(10, pnl.getValue(1));
        assertEquals(List.of(numFactory.zero(), numFactory.numOf(10)), pnl.stream().toList());
        assertEquals(1, pnl.getEndIndex());
    }

    @Test
    public void neverPricesHoldingCostOfPositionsOutsideTheWindow() {
        BarSeries series = OutOfWindowPositions.series(numFactory);
        List<Num> flat = OutOfWindowPositions.values(new CumulativePnL(series, new BaseTradingRecord()));

        CumulativePnL curve = new CumulativePnL(series, OutOfWindowPositions.closedBeforeTheWindow(numFactory));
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
        CumulativePnL curve = new CumulativePnL(series, record);
        Bar captured = series.getBar(1);
        series.replaceBar(1,
                series.barBuilder()
                        .timePeriod(captured.getTimePeriod())
                        .endTime(captured.getEndTime())
                        .closePrice(200d)
                        .build());
        Position later = new Position(Trade.buyAt(0, series), Trade.sellAt(2, series));

        // 该曲线包含了从捕获的 K 线数据中提取的值；根据被替换的 K 线数据来定价新的持仓，会混合两种 K 线历史数据。
        assertThrows(ConcurrentModificationException.class, () -> curve.calculatePosition(later, 2));
    }

    @Test
    public void carriesRealizedPnlAcrossPrunedBegin() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 110d, 120d, 130d)
                .build();
        BaseTradingRecord record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series));
        series.setMaximumBarCount(2);

        CumulativePnL pnl = new CumulativePnL(series, record);

        assertEquals(2, pnl.getBeginIndex());
        assertNumEquals(10d, pnl.getValue(2));
        assertNumEquals(10d, pnl.getValue(3));
    }

    @Test
    public void matchesEquivalentLogicalWindowAcrossModesHandlingAndIncrementalPricing() {
        for (EquityCurveMode mode : EquityCurveMode.values()) {
            for (OpenPositionHandling handling : OpenPositionHandling.values()) {
                BarSeries series = ConstrainedSeriesSupport.offsetSeries("bounded-pnl", numFactory, 2, 4, 0, 100d, 80d,
                        120d, 90d, 110d, 55d);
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

                CumulativePnL actual = new CumulativePnL(series, record, 4, mode, handling);
                CumulativePnL expected = new CumulativePnL(freshSeries, equivalentRecord, 2, mode, handling);
                String context = "mode=" + mode + ", handling=" + handling;
                assertEquals(expected.stream().toList(), actual.stream().toList(), context);

                CumulativePnL incremental = new CumulativePnL(series, boundedRecord(2, 5), 4, mode, handling);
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
                BarSeries series = ConstrainedSeriesSupport.trailingConstrainedSeries("late-exit-pnl", numFactory, 4,
                        100d, 80d, 120d, 90d, 110d, 55d);
                BarSeries freshSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                        .withData(120d, 90d, 110d)
                        .build();
                BaseTradingRecord record = boundedRecord(2, 5);
                record.enter(3, numFactory.numOf(90d), numFactory.one());
                record.exit(5, numFactory.numOf(55d), numFactory.one());
                BaseTradingRecord equivalentRecord = boundedRecord(0, 3);
                equivalentRecord.enter(1, numFactory.numOf(90d), numFactory.one());

                CumulativePnL actual = new CumulativePnL(series, record, 4, mode, handling);
                CumulativePnL expected = new CumulativePnL(freshSeries, equivalentRecord, 2, mode, handling);
                String context = "mode=" + mode + ", handling=" + handling;
                assertEquals(expected.stream().toList(), actual.stream().toList(), context);

                CumulativePnL incremental = new CumulativePnL(series, boundedRecord(2, 5), 4, mode, handling);
                if (handling != OpenPositionHandling.IGNORE) {
                    incremental.calculatePosition(record.getPositions().get(0), 4);
                }
                assertEquals(actual.stream().toList(), incremental.stream().toList(), context + " incremental");
            }
        }
    }

    private BaseTradingRecord boundedRecord(int startIndex, int endIndex) {
        return new BaseTradingRecord(TradeType.BUY, startIndex, endIndex, new ZeroCostModel(), new ZeroCostModel());
    }

    @Test
    public void recapturesWhenABarBeforeTheWindowChangesDuringHoldingCostEvaluation() {
        PreWindowCostRace race = new PreWindowCostRace(numFactory);

        CumulativePnL raced = new CumulativePnL(race.series(), race.recordWithPosition());
        CumulativePnL settled = new CumulativePnL(race.series(), race.recordWithPosition());

        assertNumEquals(150d, race.entryClose());
        assertEquals(settled.stream().toList(), raced.stream().toList());
    }

    @Test
    public void recordedSettlementsReachEquityOnlyAtTheirIndices() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 110d, 120d, 130d)
                .build();
        BaseTradingRecord record = new BaseTradingRecord();
        record.operate(Trade.buyAt(0, series, numFactory.two()));
        record.recordHoldingCost(2, numFactory.numOf(6));
        record.recordHoldingCost(3, numFactory.numOf(-2));
        record.operate(Trade.sellAt(3, series, numFactory.two()));
        CumulativePnL curve = new CumulativePnL(series, record, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);
        assertNumEquals(0, curve.getValue(0));
        assertNumEquals(20, curve.getValue(1));
        assertNumEquals(34, curve.getValue(2));
        assertNumEquals(56, curve.getValue(3));
    }

    @Test
    public void rejectsAnIncrementalPositionWhoseHoldingCostReadsABarThatChangedBeforeTheWindow() {
        PreWindowCostRace race = new PreWindowCostRace(numFactory);
        CumulativePnL curve = new CumulativePnL(race.series(), race.emptyRecord());
        List<Num> before = curve.stream().toList();

        assertThrows(ConcurrentModificationException.class,
                () -> curve.calculatePosition(race.position(), PreWindowCostRace.WINDOW_END));

        assertEquals(before, curve.stream().toList());
    }
}
