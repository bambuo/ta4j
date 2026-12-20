/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.NumberOfPositionsCriterion;
import org.ta4j.core.criteria.ExpectancyCriterion;
import org.ta4j.core.criteria.pnl.NetProfitCriterion;
import org.ta4j.core.num.Num;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link AnalysisCriterionIndicator} 的单元测试
 */
class AnalysisCriterionIndicatorTest {

    private BarSeries barSeries;
    private TradingRecord tradingRecord;

    @BeforeEach
    void setUp() {
        barSeries = ChartingTestFixtures.standardDailySeries();
        tradingRecord = ChartingTestFixtures.completedTradeRecord(barSeries);
    }

    @Test
    void testConstructorNullSeries() {
        AnalysisCriterion criterion = new NumberOfPositionsCriterion();
        assertThrows(NullPointerException.class, () -> new AnalysisCriterionIndicator(null, criterion, tradingRecord),
                "Should throw exception for null series");
    }

    @Test
    void testConstructorNullCriterion() {
        assertThrows(NullPointerException.class, () -> new AnalysisCriterionIndicator(barSeries, null, tradingRecord),
                "Should throw exception for null criterion");
    }

    @Test
    void testConstructorNullTradingRecord() {
        AnalysisCriterion criterion = new NumberOfPositionsCriterion();
        assertThrows(NullPointerException.class, () -> new AnalysisCriterionIndicator(barSeries, criterion, null),
                "Should throw exception for null trading record");
    }

    @Test
    void testGetCountOfUnstableBars() {
        AnalysisCriterion criterion = new NumberOfPositionsCriterion();
        AnalysisCriterionIndicator indicator = new AnalysisCriterionIndicator(barSeries, criterion, tradingRecord);

        assertEquals(0, indicator.getCountOfUnstableBars(), "Analysis criteria should have no unstable bars");
    }

    @Test
    void testNumberOfPositionsCriterionCalculation() {
        // 创建包含多个已完成持仓的交易记录。
        TradingRecord record = new BaseTradingRecord();
        // 第一个位置：在索引 1 买入，在索引 3 卖出
        record.enter(1, barSeries.getBar(1).getClosePrice(), barSeries.numFactory().numOf(1));
        record.exit(3, barSeries.getBar(3).getClosePrice(), barSeries.numFactory().numOf(1));
        // 第二位置：在指数 5 时买入，在指数 7 时卖出
        record.enter(5, barSeries.getBar(5).getClosePrice(), barSeries.numFactory().numOf(1));
        record.exit(7, barSeries.getBar(7).getClosePrice(), barSeries.numFactory().numOf(1));

        AnalysisCriterion criterion = new NumberOfPositionsCriterion();
        AnalysisCriterionIndicator indicator = new AnalysisCriterionIndicator(barSeries, criterion, record);

        // 任何交易之前
        assertEquals(barSeries.numFactory().numOf(0), indicator.getValue(0), "Should be 0 positions before any trades");

        // 首次买入后（持仓已打开但未平仓）
        assertEquals(barSeries.numFactory().numOf(0), indicator.getValue(1),
                "Should be 0 positions (position not yet closed)");

        // 在第一个持仓关闭后
        assertEquals(barSeries.numFactory().numOf(1), indicator.getValue(3),
                "Should be 1 position after first position closed");

        // 第二次买入后
        assertEquals(barSeries.numFactory().numOf(1), indicator.getValue(5),
                "Should still be 1 position (second position not yet closed)");

        // 第二持仓之后关闭
        assertEquals(barSeries.numFactory().numOf(2), indicator.getValue(7),
                "Should be 2 positions after second position closed");

        // 最后
        assertEquals(barSeries.numFactory().numOf(2), indicator.getValue(barSeries.getEndIndex()),
                "Should be 2 positions at end");
    }

    @Test
    void testPartialTradingRecordFiltering() {
        // 创建包含不同指数交易的交易记录
        TradingRecord record = new BaseTradingRecord();
        record.enter(1, barSeries.getBar(1).getClosePrice(), barSeries.numFactory().numOf(1));
        record.exit(3, barSeries.getBar(3).getClosePrice(), barSeries.numFactory().numOf(1));
        record.enter(5, barSeries.getBar(5).getClosePrice(), barSeries.numFactory().numOf(1));
        record.exit(7, barSeries.getBar(7).getClosePrice(), barSeries.numFactory().numOf(1));

        AnalysisCriterion criterion = new NumberOfPositionsCriterion();
        AnalysisCriterionIndicator indicator = new AnalysisCriterionIndicator(barSeries, criterion, record);

        // 在索引 2 处，应仅包含第一个买入指令（尚未卖出）
        Num valueAt2 = indicator.getValue(2);
        // 手动创建部分记录以进行验证
        TradingRecord partialAt2 = new BaseTradingRecord();
        partialAt2.enter(1, barSeries.getBar(1).getClosePrice(), barSeries.numFactory().numOf(1));
        Num expectedAt2 = criterion.calculate(barSeries, partialAt2);
        assertEquals(expectedAt2, valueAt2, "Value at index 2 should match partial record calculation");

        // 在指数 4 时，第一个位置应已完成，第二个位置尚未开始。
        Num valueAt4 = indicator.getValue(4);
        TradingRecord partialAt4 = new BaseTradingRecord();
        partialAt4.enter(1, barSeries.getBar(1).getClosePrice(), barSeries.numFactory().numOf(1));
        partialAt4.exit(3, barSeries.getBar(3).getClosePrice(), barSeries.numFactory().numOf(1));
        Num expectedAt4 = criterion.calculate(barSeries, partialAt4);
        assertEquals(expectedAt4, valueAt4, "Value at index 4 should match partial record calculation");
    }

    @Test
    void testEmptyTradingRecord() {
        TradingRecord emptyRecord = new BaseTradingRecord();
        AnalysisCriterion criterion = new NumberOfPositionsCriterion();
        AnalysisCriterionIndicator indicator = new AnalysisCriterionIndicator(barSeries, criterion, emptyRecord);

        // 如果某个空记录在所有索引中都没有返回指标值，则应该进行验证
        for (int i = barSeries.getBeginIndex(); i <= barSeries.getEndIndex(); i++) {
            Num value = indicator.getValue(i);
            Num expected = criterion.calculate(barSeries, emptyRecord);
            assertEquals(expected, value, "Value at index " + i + " should match empty record calculation");
        }
    }

    @Test
    void testExpectancyCriterionCalculation() {
        // 创建一个包含一个已完成的持仓的交易记录
        TradingRecord record = new BaseTradingRecord();
        record.enter(1, barSeries.getBar(1).getClosePrice(), barSeries.numFactory().numOf(1));
        record.exit(3, barSeries.getBar(3).getClosePrice(), barSeries.numFactory().numOf(1));

        AnalysisCriterion criterion = new ExpectancyCriterion();
        AnalysisCriterionIndicator indicator = new AnalysisCriterionIndicator(barSeries, criterion, record);

        // 任何交易之前
        Num valueBefore = indicator.getValue(0);
        TradingRecord emptyRecord = new BaseTradingRecord();
        Num expectedBefore = criterion.calculate(barSeries, emptyRecord);
        assertEquals(expectedBefore, valueBefore, "Expectancy before trades should match empty record");

        // 仓位关闭后
        Num valueAfter = indicator.getValue(3);
        Num expectedAfter = criterion.calculate(barSeries, record);
        assertEquals(expectedAfter, valueAfter, "Expectancy after position closed should match full record");
    }

    @Test
    void testNetProfitCriterionCalculation() {
        // 创建一个包含一个已完成的持仓的交易记录
        TradingRecord record = new BaseTradingRecord();
        record.enter(1, barSeries.getBar(1).getClosePrice(), barSeries.numFactory().numOf(1));
        record.exit(3, barSeries.getBar(3).getClosePrice(), barSeries.numFactory().numOf(1));

        AnalysisCriterion criterion = new NetProfitCriterion();
        AnalysisCriterionIndicator indicator = new AnalysisCriterionIndicator(barSeries, criterion, record);

        // 任何交易之前
        Num valueBefore = indicator.getValue(0);
        TradingRecord emptyRecord = new BaseTradingRecord();
        Num expectedBefore = criterion.calculate(barSeries, emptyRecord);
        assertEquals(expectedBefore, valueBefore, "Net profit before trades should be zero or match empty record");

        // 仓位关闭后
        Num valueAfter = indicator.getValue(3);
        Num expectedAfter = criterion.calculate(barSeries, record);
        assertEquals(expectedAfter, valueAfter, "Net profit after position closed should match full record");
    }

    @Test
    void testCachingBehavior() {
        AnalysisCriterion criterion = new NumberOfPositionsCriterion();
        AnalysisCriterionIndicator indicator = new AnalysisCriterionIndicator(barSeries, criterion, tradingRecord);

        // 多次获取值——应返回相同的结果（缓存）
        Num value1 = indicator.getValue(3);
        Num value2 = indicator.getValue(3);
        Num value3 = indicator.getValue(3);

        assertEquals(value1, value2, "Cached values should be equal");
        assertEquals(value2, value3, "Cached values should be equal");
        assertSame(value1, value2, "Cached values should be the same instance");
    }

    @Test
    void testMultiplePositionsAtDifferentIndices() {
        // 创建包含三个已平仓头寸的交易记录
        TradingRecord record = new BaseTradingRecord();
        // 持仓 1：指数 0-2
        record.enter(0, barSeries.getBar(0).getClosePrice(), barSeries.numFactory().numOf(1));
        record.exit(2, barSeries.getBar(2).getClosePrice(), barSeries.numFactory().numOf(1));
        // 持仓 2：指数 3-5
        record.enter(3, barSeries.getBar(3).getClosePrice(), barSeries.numFactory().numOf(1));
        record.exit(5, barSeries.getBar(5).getClosePrice(), barSeries.numFactory().numOf(1));
        // 持仓 3：指数 6-8
        record.enter(6, barSeries.getBar(6).getClosePrice(), barSeries.numFactory().numOf(1));
        record.exit(8, barSeries.getBar(8).getClosePrice(), barSeries.numFactory().numOf(1));

        AnalysisCriterion criterion = new NumberOfPositionsCriterion();
        AnalysisCriterionIndicator indicator = new AnalysisCriterionIndicator(barSeries, criterion, record);

        // 验证渐进式计数方法
        assertEquals(barSeries.numFactory().numOf(0), indicator.getValue(0), "Should be 0 positions at index 0");
        assertEquals(barSeries.numFactory().numOf(1), indicator.getValue(2), "Should be 1 position after first closed");
        assertEquals(barSeries.numFactory().numOf(1), indicator.getValue(3),
                "Should still be 1 position (second not yet closed)");
        assertEquals(barSeries.numFactory().numOf(2), indicator.getValue(5),
                "Should be 2 positions after second closed");
        assertEquals(barSeries.numFactory().numOf(3), indicator.getValue(8),
                "Should be 3 positions after third closed");
    }

    @Test
    void testOpenPositionNotCounted() {
        // 创建一个包含单个未平仓头寸的交易记录（未平仓）。
        TradingRecord record = new BaseTradingRecord();
        record.enter(1, barSeries.getBar(1).getClosePrice(), barSeries.numFactory().numOf(1));
        // 没有平仓

        AnalysisCriterion criterion = new NumberOfPositionsCriterion();
        AnalysisCriterionIndicator indicator = new AnalysisCriterionIndicator(barSeries, criterion, record);

        // 未平仓头寸不应被计算
        Num value = indicator.getValue(barSeries.getEndIndex());
        TradingRecord emptyRecord = new BaseTradingRecord();
        Num expected = criterion.calculate(barSeries, emptyRecord);
        assertEquals(expected, value, "Open position should not be counted in number of positions");
    }

    @Test
    void testIndexBeforeFirstTrade() {
        TradingRecord record = new BaseTradingRecord();
        record.enter(5, barSeries.getBar(5).getClosePrice(), barSeries.numFactory().numOf(1));
        record.exit(7, barSeries.getBar(7).getClosePrice(), barSeries.numFactory().numOf(1));

        AnalysisCriterion criterion = new NumberOfPositionsCriterion();
        AnalysisCriterionIndicator indicator = new AnalysisCriterionIndicator(barSeries, criterion, record);

        // 在指数 4 时，在进行任何交易之前
        Num value = indicator.getValue(4);
        TradingRecord emptyRecord = new BaseTradingRecord();
        Num expected = criterion.calculate(barSeries, emptyRecord);
        assertEquals(expected, value, "Value before first trade should match empty record");
    }

    @Test
    void testIndexAfterLastTrade() {
        TradingRecord record = new BaseTradingRecord();
        record.enter(1, barSeries.getBar(1).getClosePrice(), barSeries.numFactory().numOf(1));
        record.exit(3, barSeries.getBar(3).getClosePrice(), barSeries.numFactory().numOf(1));

        AnalysisCriterion criterion = new NumberOfPositionsCriterion();
        AnalysisCriterionIndicator indicator = new AnalysisCriterionIndicator(barSeries, criterion, record);

        // 在最后一笔交易后的指数中，应该包含所有交易记录。
        Num valueAtEnd = indicator.getValue(barSeries.getEndIndex());
        Num expectedAtEnd = criterion.calculate(barSeries, record);
        assertEquals(expectedAtEnd, valueAtEnd, "Value after last trade should match full record");
    }
}
