/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.strategies;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Strategy;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.NumFactory;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class DayOfWeekStrategyTest {

    private BarSeries series;

    @BeforeEach
    public void setUp() {
        NumFactory numFactory = DecimalNumFactory.getInstance();
        series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();

        // 为 2019-09-16 开始的每周的每一天创建 K 线。注意：DateTimeIndicator 默认构造方法使用
        // Bar::getBeginTime。我们明确设置 beginTime 以匹配我们想要测试的具体日期。使用 Duration.between 来计算精确的
        // timePeriod。
        Instant mondayBegin = Instant.parse("2019-09-16T00:00:00Z");
        Instant mondayEnd = Instant.parse("2019-09-16T23:59:59Z");
        series.barBuilder()
                .timePeriod(Duration.between(mondayBegin, mondayEnd))
                .beginTime(mondayBegin)
                .endTime(mondayEnd)
                .closePrice(100d)
                .add(); // 星期一
        Instant tuesdayBegin = Instant.parse("2019-09-17T00:00:00Z");
        Instant tuesdayEnd = Instant.parse("2019-09-17T23:59:59Z");
        series.barBuilder()
                .timePeriod(Duration.between(tuesdayBegin, tuesdayEnd))
                .beginTime(tuesdayBegin)
                .endTime(tuesdayEnd)
                .closePrice(101d)
                .add(); // 星期二
        Instant wednesdayBegin = Instant.parse("2019-09-18T00:00:00Z");
        Instant wednesdayEnd = Instant.parse("2019-09-18T23:59:59Z");
        series.barBuilder()
                .timePeriod(Duration.between(wednesdayBegin, wednesdayEnd))
                .beginTime(wednesdayBegin)
                .endTime(wednesdayEnd)
                .closePrice(102d)
                .add(); // 星期三
        Instant thursdayBegin = Instant.parse("2019-09-19T00:00:00Z");
        Instant thursdayEnd = Instant.parse("2019-09-19T23:59:59Z");
        series.barBuilder()
                .timePeriod(Duration.between(thursdayBegin, thursdayEnd))
                .beginTime(thursdayBegin)
                .endTime(thursdayEnd)
                .closePrice(103d)
                .add(); // 星期四
        Instant fridayBegin = Instant.parse("2019-09-20T00:00:00Z");
        Instant fridayEnd = Instant.parse("2019-09-20T23:59:59Z");
        series.barBuilder()
                .timePeriod(Duration.between(fridayBegin, fridayEnd))
                .beginTime(fridayBegin)
                .endTime(fridayEnd)
                .closePrice(104d)
                .add(); // 星期五
        Instant saturdayBegin = Instant.parse("2019-09-21T00:00:00Z");
        Instant saturdayEnd = Instant.parse("2019-09-21T23:59:59Z");
        series.barBuilder()
                .timePeriod(Duration.between(saturdayBegin, saturdayEnd))
                .beginTime(saturdayBegin)
                .endTime(saturdayEnd)
                .closePrice(105d)
                .add(); // 星期六
        Instant sundayBegin = Instant.parse("2019-09-22T00:00:00Z");
        Instant sundayEnd = Instant.parse("2019-09-22T23:59:59Z");
        series.barBuilder()
                .timePeriod(Duration.between(sundayBegin, sundayEnd))
                .beginTime(sundayBegin)
                .endTime(sundayEnd)
                .closePrice(106d)
                .add(); // 星期日
    }

    @Test
    public void testConstructorWithDayOfWeek() {
        DayOfWeekStrategy strategy = new DayOfWeekStrategy(series, DayOfWeek.MONDAY, DayOfWeek.FRIDAY);

        assertNotNull(strategy);
        assertEquals("DayOfWeekStrategy_MONDAY_FRIDAY", strategy.getName());
        assertEquals("{\"type\":\"NamedStrategy\",\"label\":\"DayOfWeekStrategy_MONDAY_FRIDAY\"}", strategy.toJson());
        assertNotNull(strategy.getEntryRule());
        assertNotNull(strategy.getExitRule());
    }

    @Test
    public void testConstructorWithStringParams() {
        DayOfWeekStrategy strategy = new DayOfWeekStrategy(series, "MONDAY", "FRIDAY");

        assertNotNull(strategy);
        assertEquals("DayOfWeekStrategy_MONDAY_FRIDAY", strategy.getName());
    }

    @Test
    public void testConstructorWithStringParamsAllDays() {
        for (DayOfWeek entryDay : DayOfWeek.values()) {
            for (DayOfWeek exitDay : DayOfWeek.values()) {
                if (entryDay != exitDay) {
                    DayOfWeekStrategy strategy = new DayOfWeekStrategy(series, entryDay.name(), exitDay.name());
                    assertNotNull(strategy);
                    assertEquals("DayOfWeekStrategy_" + entryDay + "_" + exitDay, strategy.getName());
                }
            }
        }
    }

    @Test
    public void testConstructorWithNullParams() {
        assertThrows(IllegalArgumentException.class, () -> {
            new DayOfWeekStrategy(series, (String[]) null);
        });
    }

    @Test
    public void testConstructorWithEmptyParams() {
        assertThrows(IllegalArgumentException.class, () -> {
            new DayOfWeekStrategy(series);
        });
    }

    @Test
    public void testConstructorWithInsufficientParams() {
        assertThrows(IllegalArgumentException.class, () -> {
            new DayOfWeekStrategy(series, "MONDAY");
        });
    }

    @Test
    public void testConstructorWithInvalidEntryDay() {
        assertThrows(IllegalArgumentException.class, () -> {
            new DayOfWeekStrategy(series, "INVALID_DAY", "FRIDAY");
        });
    }

    @Test
    public void testConstructorWithInvalidExitDay() {
        assertThrows(IllegalArgumentException.class, () -> {
            new DayOfWeekStrategy(series, "MONDAY", "INVALID_DAY");
        });
    }

    @Test
    public void testConstructorWithCaseSensitiveDayNames() {
        try {
            new DayOfWeekStrategy(series, "monday", "friday");
            fail("Expected IllegalArgumentException for lowercase day names");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("Invalid entry DayOfWeek value"));
        }
    }

    @Test
    public void testEntryRuleSatisfiedOnCorrectDay() {
        DayOfWeekStrategy strategy = new DayOfWeekStrategy(series, DayOfWeek.MONDAY, DayOfWeek.FRIDAY);
        TradingRecord tradingRecord = new BaseTradingRecord();

        // 索引 0 为星期一——应满足开仓规则
        assertTrue(strategy.getEntryRule().isSatisfied(0, tradingRecord));

        // 索引 1 为星期二 - 不应满足开仓规则
        assertFalse(strategy.getEntryRule().isSatisfied(1, tradingRecord));

        // 索引 4 为星期五——不符合开仓规则（今天是平仓日）
        assertFalse(strategy.getEntryRule().isSatisfied(4, tradingRecord));
    }

    @Test
    public void testExitRuleSatisfiedOnCorrectDay() {
        DayOfWeekStrategy strategy = new DayOfWeekStrategy(series, DayOfWeek.MONDAY, DayOfWeek.FRIDAY);
        TradingRecord tradingRecord = new BaseTradingRecord();

        // 索引 0 对应周一 - 不应满足平仓规则
        assertFalse(strategy.getExitRule().isSatisfied(0, tradingRecord));

        // 索引 4 是星期五——应满足平仓规则
        assertTrue(strategy.getExitRule().isSatisfied(4, tradingRecord));

        // 索引 1 对应星期二——不应满足平仓规则。
        assertFalse(strategy.getExitRule().isSatisfied(1, tradingRecord));
    }

    @Test
    public void testBuildAllStrategyPermutations() {
        List<Strategy> strategies = DayOfWeekStrategy.buildAllStrategyPermutations(series);

        assertNotNull(strategies);
        // 应该有 7 * 6 = 42 种策略（所有组合，除了进入的时间点）
        // 平仓)
        assertEquals(42, strategies.size());

        // 验证所有策略具有唯一的名称
        long uniqueNames = strategies.stream().map(Strategy::getName).distinct().count();
        assertEquals(42, uniqueNames);

        // 验证所有策略都是 DayOfWeekStrategy 实例
        for (Strategy strategy : strategies) {
            assertTrue(strategy instanceof DayOfWeekStrategy);
            assertNotNull(strategy.getName());
            assertTrue(strategy.getName().startsWith("DayOfWeekStrategy_"));
        }
    }

    @Test
    public void testBuildAllStrategyPermutationsNoDuplicateEntryExit() {
        List<Strategy> strategies = DayOfWeekStrategy.buildAllStrategyPermutations(series);

        // 验证没有策略具有相同的进入和平仓日期
        for (Strategy strategy : strategies) {
            String name = strategy.getName();
            String[] parts = name.split("_");
            assertNotEquals(parts[1], parts[2], "Strategy should not have same entry and exit day: " + name);
        }
    }

    @Test
    public void testStrategyNameFormat() {
        DayOfWeekStrategy strategy = new DayOfWeekStrategy(series, DayOfWeek.TUESDAY, DayOfWeek.THURSDAY);
        String name = strategy.getName();

        assertTrue(name.startsWith("DayOfWeekStrategy_"));
        assertTrue(name.contains("TUESDAY"));
        assertTrue(name.contains("THURSDAY"));
        assertEquals("DayOfWeekStrategy_TUESDAY_THURSDAY", name);
    }

    @Test
    public void testStrategyWithWeekendDays() {
        DayOfWeekStrategy strategy = new DayOfWeekStrategy(series, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);

        assertNotNull(strategy);
        assertEquals("DayOfWeekStrategy_SATURDAY_SUNDAY", strategy.getName());

        TradingRecord tradingRecord = new BaseTradingRecord();
        // 索引 5 表示星期六
        assertTrue(strategy.getEntryRule().isSatisfied(5, tradingRecord));
        // 索引 6 是星期日
        assertTrue(strategy.getExitRule().isSatisfied(6, tradingRecord));
    }

    @Test
    public void testStrategyWithAllDayCombinations() {
        for (DayOfWeek entryDay : DayOfWeek.values()) {
            for (DayOfWeek exitDay : DayOfWeek.values()) {
                if (entryDay != exitDay) {
                    DayOfWeekStrategy strategy = new DayOfWeekStrategy(series, entryDay, exitDay);
                    assertNotNull(strategy);
                    assertNotNull(strategy.getEntryRule());
                    assertNotNull(strategy.getExitRule());
                }
            }
        }
    }

    @Test
    public void testStrategyRulesAreNotNull() {
        DayOfWeekStrategy strategy = new DayOfWeekStrategy(series, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY);

        assertNotNull(strategy.getEntryRule());
        assertNotNull(strategy.getExitRule());
    }

    @Test
    public void testStrategyWithNullSeries() {
        try {
            new DayOfWeekStrategy(null, DayOfWeek.MONDAY, DayOfWeek.FRIDAY);
            fail("Expected NullPointerException or IllegalArgumentException for null series");
        } catch (Exception e) {
            // 预期结果 - 只能是 NullPointerException 或 IllegalArgumentException
            assertTrue(e instanceof NullPointerException || e instanceof IllegalArgumentException);
        }
    }

    @Test
    public void testParseEntryDayOfWeekErrorMessage() {
        try {
            new DayOfWeekStrategy(series, "INVALID", "FRIDAY");
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("Invalid entry DayOfWeek value"));
            assertTrue(e.getMessage().contains("Valid values are:"));
        }
    }

    @Test
    public void testParseExitDayOfWeekErrorMessage() {
        try {
            new DayOfWeekStrategy(series, "MONDAY", "INVALID");
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("Invalid exit DayOfWeek value"));
            assertTrue(e.getMessage().contains("Valid values are:"));
        }
    }

    @Test
    public void testInsufficientParamsErrorMessage() {
        try {
            new DayOfWeekStrategy(series, "MONDAY");
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("At least 2 parameters required"));
        }
    }
}
