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

public class MinuteOfHourRuleTest extends AbstractIndicatorTest<Object, Object> {

    public MinuteOfHourRuleTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void isSatisfied() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();

        series.barBuilder().endTime(Instant.parse("2019-09-16T12:00:00Z")).add(); // 索引=0，分钟数=0
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:15:00Z")).add(); // 索引=1，15 分钟
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:30:00Z")).add(); // 索引=2，30 分钟
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:45:00Z")).add(); // 索引=3，45 分钟
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:50:00Z")).add(); // 索引=4，50 分钟
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:55:00Z")).add(); // 索引=5，55 分钟
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:59:00Z")).add(); // 索引=6，59 分钟
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);
        MinuteOfHourRule rule = new MinuteOfHourRule(dateTime, 0, 15, 30, 45, 50);

        assertTrue(rule.isSatisfied(0, null));
        assertTrue(rule.isSatisfied(1, null));
        assertTrue(rule.isSatisfied(2, null));
        assertTrue(rule.isSatisfied(3, null));
        assertTrue(rule.isSatisfied(4, null));
        assertFalse(rule.isSatisfied(5, null));
        assertFalse(rule.isSatisfied(6, null));
    }

    @Test
    public void isSatisfiedWithSingleMinute() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();

        series.barBuilder().endTime(Instant.parse("2019-09-16T12:30:00Z")).add(); // 索引=0，分钟数 30
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:31:00Z")).add(); // 索引=1，第 31 分钟
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:32:00Z")).add(); // 索引=2，32 分钟
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);
        MinuteOfHourRule rule = new MinuteOfHourRule(dateTime, 30);

        assertTrue(rule.isSatisfied(0, null));
        assertFalse(rule.isSatisfied(1, null));
        assertFalse(rule.isSatisfied(2, null));
    }

    @Test
    public void isSatisfiedWithAllMinutes() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();

        for (int minute = 0; minute < 60; minute++) {
            series.barBuilder().endTime(Instant.parse("2019-09-16T12:" + String.format("%02d:00Z", minute))).add();
        }
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);
        int[] allMinutes = new int[60];
        for (int i = 0; i < 60; i++) {
            allMinutes[i] = i;
        }
        MinuteOfHourRule rule = new MinuteOfHourRule(dateTime, allMinutes);

        for (int i = 0; i < 60; i++) {
            assertTrue(rule.isSatisfied(i, null), "Minute " + i + " should be satisfied");
        }
    }

    @Test
    public void constructorWithInvalidMinuteNegative() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:30:00Z")).add();
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);

        try {
            new MinuteOfHourRule(dateTime, -1);
            fail("Expected IllegalArgumentException for negative minute");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("Minute of hour must be in range 0-59"));
        }
    }

    @Test
    public void constructorWithInvalidMinuteTooLarge() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:30:00Z")).add();
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);

        try {
            new MinuteOfHourRule(dateTime, 60);
            fail("Expected IllegalArgumentException for minute > 59");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("Minute of hour must be in range 0-59"));
        }
    }

    @Test
    public void constructorWithInvalidMinuteInArray() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:30:00Z")).add();
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);

        try {
            new MinuteOfHourRule(dateTime, 10, 30, 60);
            fail("Expected IllegalArgumentException for minute > 59 in array");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("Minute of hour must be in range 0-59"));
        }
    }

    @Test
    public void constructorWithBoundaryMinutes() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:00:00Z")).add();
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:59:00Z")).add();
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);

        MinuteOfHourRule rule = new MinuteOfHourRule(dateTime, 0, 59);
        assertTrue(rule.isSatisfied(0, null));
        assertTrue(rule.isSatisfied(1, null));
    }

    /**
     * 测试 MinuteOfHourRule 的序列化/反序列化功能。
     * <p>
     * 序列化规则及其描述符，重建它，并验证经过循环遍历的规则与原始规则是否等价且行为一致。任何序列化失败的情况都会使此测试失败。
     */
    @Test
    public void serializeAndDeserialize() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:15:00Z")).add();
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:30:00Z")).add();
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:45:00Z")).add();
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);
        MinuteOfHourRule rule = new MinuteOfHourRule(dateTime, 15, 30);
        RuleSerializationRoundTripTestSupport.assertRuleRoundTrips(series, rule);
        RuleSerializationRoundTripTestSupport.assertRuleJsonRoundTrips(series, rule);
    }

    @Test
    public void isSatisfiedWithDuplicateMinutes() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();

        series.barBuilder().endTime(Instant.parse("2019-09-16T12:30:00Z")).add(); // 索引=0，分钟数 30
        series.barBuilder().endTime(Instant.parse("2019-09-16T12:31:00Z")).add(); // 索引=1，第 31 分钟
        var dateTime = new DateTimeIndicator(series, Bar::getEndTime);
        // 重复的分钟记录应得到妥善处理（存储于 Set 中）
        MinuteOfHourRule rule = new MinuteOfHourRule(dateTime, 30, 30, 30);

        assertTrue(rule.isSatisfied(0, null));
        assertFalse(rule.isSatisfied(1, null));
    }
}
