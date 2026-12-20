/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.ta4j.core.Bar;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.helpers.DateTimeIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.NumFactory;

public class HourOfDayRuleTest extends AbstractIndicatorTest<Object, Object> {

    public HourOfDayRuleTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void isSatisfied() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();

        series.barBuilder().endTime(Instant.parse("2019-09-16T00:00:00Z")).add(); // 索引=0，小时为 0
        series.barBuilder().endTime(Instant.parse("2019-09-16T09:00:00Z")).add(); // 索引=1，第 9 小时
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:00:00Z")).add(); // 索引=2，时间 12 点
        series.barBuilder().endTime(Instant.parse("2019-09-16T15:00:00Z")).add(); // 索引=3，时间 15 点
        series.barBuilder().endTime(Instant.parse("2019-09-16T18:00:00Z")).add(); // 索引=4，时间 18 点
        series.barBuilder().endTime(Instant.parse("2019-09-16T21:00:00Z")).add(); // 索引=5，时间 21 点
        series.barBuilder().endTime(Instant.parse("2019-09-16T23:00:00Z")).add(); // 索引=6，23 点
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);
        HourOfDayRule rule = new HourOfDayRule(dateTime, 0, 9, 12, 15, 18);

        assertTrue(rule.isSatisfied(0, null));
        assertTrue(rule.isSatisfied(1, null));
        assertTrue(rule.isSatisfied(2, null));
        assertTrue(rule.isSatisfied(3, null));
        assertTrue(rule.isSatisfied(4, null));
        assertFalse(rule.isSatisfied(5, null));
        assertFalse(rule.isSatisfied(6, null));
    }

    @Test
    public void isSatisfiedWithSingleHour() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();

        series.barBuilder().endTime(Instant.parse("2019-09-16T12:00:00Z")).add(); // 索引=0，小时 12
        series.barBuilder().endTime(Instant.parse("2019-09-16T13:00:00Z")).add(); // 索引=1，小时 13
        series.barBuilder().endTime(Instant.parse("2019-09-16T14:00:00Z")).add(); // 索引=2，14 点
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);
        HourOfDayRule rule = new HourOfDayRule(dateTime, 12);

        assertTrue(rule.isSatisfied(0, null));
        assertFalse(rule.isSatisfied(1, null));
        assertFalse(rule.isSatisfied(2, null));
    }

    @Test
    public void isSatisfiedWithAllHours() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();

        for (int hour = 0; hour < 24; hour++) {
            series.barBuilder().endTime(Instant.parse("2019-09-16T" + String.format("%02d:00:00Z", hour))).add();
        }
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);
        int[] allHours = new int[24];
        for (int i = 0; i < 24; i++) {
            allHours[i] = i;
        }
        HourOfDayRule rule = new HourOfDayRule(dateTime, allHours);

        for (int i = 0; i < 24; i++) {
            assertTrue(rule.isSatisfied(i, null), "Hour " + i + " should be satisfied");
        }
    }

    @Test
    public void constructorWithInvalidHourNegative() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:00:00Z")).add();
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);

        try {
            new HourOfDayRule(dateTime, -1);
            fail("Expected IllegalArgumentException for negative hour");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("Hour of day must be in range 0-23"));
        }
    }

    @Test
    public void constructorWithInvalidHourTooLarge() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:00:00Z")).add();
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);

        try {
            new HourOfDayRule(dateTime, 24);
            fail("Expected IllegalArgumentException for hour > 23");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("Hour of day must be in range 0-23"));
        }
    }

    @Test
    public void constructorWithInvalidHourInArray() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:00:00Z")).add();
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);

        try {
            new HourOfDayRule(dateTime, 10, 15, 25);
            fail("Expected IllegalArgumentException for hour > 23 in array");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("Hour of day must be in range 0-23"));
        }
    }

    @Test
    public void constructorWithBoundaryHours() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().endTime(Instant.parse("2019-09-16T00:00:00Z")).add();
        series.barBuilder().endTime(Instant.parse("2019-09-16T23:00:00Z")).add();
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);

        HourOfDayRule rule = new HourOfDayRule(dateTime, 0, 23);
        assertTrue(rule.isSatisfied(0, null));
        assertTrue(rule.isSatisfied(1, null));
    }

    /**
     * 测试 HourOfDayRule 的序列化/反序列化功能。
     * <p>
     * 序列化规则及其描述符，重建它，并验证经过循环遍历的规则与原始规则是否等价且行为一致。任何序列化失败的情况都会使此测试失败。
     */
    @Test
    public void serializeAndDeserialize() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:00:00Z")).add();
        series.barBuilder().endTime(Instant.parse("2019-09-16T15:00:00Z")).add();
        series.barBuilder().endTime(Instant.parse("2019-09-16T18:00:00Z")).add();
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);
        HourOfDayRule rule = new HourOfDayRule(dateTime, 12, 15);
        RuleSerializationRoundTripTestSupport.assertRuleRoundTrips(series, rule);
        RuleSerializationRoundTripTestSupport.assertRuleJsonRoundTrips(series, rule);
    }

    @Test
    public void isSatisfiedWithDuplicateHours() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();

        series.barBuilder().endTime(Instant.parse("2019-09-16T12:00:00Z")).add(); // 索引=0，小时 12
        series.barBuilder().endTime(Instant.parse("2019-09-16T13:00:00Z")).add(); // 索引=1，小时 13
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);
        // 重复的小时应得到妥善处理（存储于 Set 中）
        HourOfDayRule rule = new HourOfDayRule(dateTime, 12, 12, 12);

        assertTrue(rule.isSatisfied(0, null));
        assertFalse(rule.isSatisfied(1, null));
    }
}
