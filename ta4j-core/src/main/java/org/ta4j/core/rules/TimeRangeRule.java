/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.helpers.DateTimeIndicator;

/**
 * 当 {@link DateTimeIndicator} 的“本地时间”值处于指定的 {@link TimeRange} 集合内时，表示满足要求。
 *
 * <p>
 * {@link java.time.Instant UTC} 本身没有本地时间的概念，因为 UTC
 * 是一种时间标准，不包括如星期几这样的细节。然而，这个规则将 UTC 转换为系统默认时区的 ZonedDateTime，然后再转换为
 * LocalTime，以获得该时区的本地时间。
 *
 * <p>
 * 每个 {@link TimeRange} 必须有一个不在其 {@code to} 之后的 {@code from}；在构建过程中会拒绝倒序的窗口（例如
 * 22:00 到 02:00）。跨越午夜的隔夜会话是不被支持的，必须将其建模为两个范围。
 *
 * <p>
 * 此规则未使用 {@code tradingRecord}。
 */
public class TimeRangeRule extends AbstractRule {

    /**
     * 一天中的某个时间窗口。
     *
     * @param from 包含性窗口开始时间
     * @param to   包含窗口结束时间
     */
    public record TimeRange(LocalTime from, LocalTime to) {
    }

    private final List<TimeRange> timeRanges;
    private final DateTimeIndicator timeIndicator;
    private final int[] fromSecondOfDay;
    private final int[] toSecondOfDay;

    /**
     * 构造方法。
     *
     * @param timeRanges         时间范围列表
     * @param beginTimeIndicator beginTime 指标
     */
    public TimeRangeRule(List<TimeRange> timeRanges, DateTimeIndicator beginTimeIndicator) {
        this(validatedConfig(beginTimeIndicator, extractSeconds(timeRanges, true), extractSeconds(timeRanges, false)));
    }

    /**
     * 用于序列化的构造方法，能够接受以总秒数表示的日数组作为输入。
     *
     * @param beginTimeIndicator beginTime 指标
     * @param fromSecondOfDay    以秒为单位，从午夜开始计算的包含范围起点（0-86399）
     * @param toSecondOfDay      时间范围以秒为单位，从午夜开始计算（0-86399）
     */
    public TimeRangeRule(DateTimeIndicator beginTimeIndicator, int[] fromSecondOfDay, int[] toSecondOfDay) {
        this(validatedConfig(beginTimeIndicator, fromSecondOfDay, toSecondOfDay));
    }

    private TimeRangeRule(Config config) {
        this.timeIndicator = config.timeIndicator();
        this.fromSecondOfDay = config.fromSecondOfDay();
        this.toSecondOfDay = config.toSecondOfDay();
        this.timeRanges = config.timeRanges();
    }

    private static Config validatedConfig(DateTimeIndicator beginTimeIndicator, int[] fromSecondOfDay,
            int[] toSecondOfDay) {
        DateTimeIndicator validatedTimeIndicator = Objects.requireNonNull(beginTimeIndicator, "timeIndicator");
        Objects.requireNonNull(fromSecondOfDay, "fromSecondOfDay");
        Objects.requireNonNull(toSecondOfDay, "toSecondOfDay");
        if (fromSecondOfDay.length != toSecondOfDay.length) {
            throw new IllegalArgumentException("fromSecondOfDay and toSecondOfDay must have the same length");
        }
        if (fromSecondOfDay.length == 0) {
            throw new IllegalArgumentException("At least one time range is required");
        }
        int[] copiedFromSecondOfDay = Arrays.copyOf(fromSecondOfDay, fromSecondOfDay.length);
        int[] copiedToSecondOfDay = Arrays.copyOf(toSecondOfDay, toSecondOfDay.length);
        List<TimeRange> normalizedRanges = new ArrayList<>(copiedFromSecondOfDay.length);
        for (int i = 0; i < copiedFromSecondOfDay.length; i++) {
            LocalTime from = LocalTime.ofSecondOfDay(validateSecond(copiedFromSecondOfDay[i]));
            LocalTime to = LocalTime.ofSecondOfDay(validateSecond(copiedToSecondOfDay[i]));
            if (from.isAfter(to)) {
                throw new IllegalArgumentException(
                        "Time range 'from' must not be after 'to' but was " + from + " > " + to);
            }
            normalizedRanges.add(new TimeRange(from, to));
        }
        return new Config(validatedTimeIndicator, copiedFromSecondOfDay, copiedToSecondOfDay,
                List.copyOf(normalizedRanges));
    }

    /** 此规则未使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        var localTime = LocalTime.ofInstant(timeIndicator.getValue(index), ZoneOffset.UTC);
        final boolean satisfied = timeRanges.stream().anyMatch(range -> {
            return !localTime.isBefore(range.from()) && !localTime.isAfter(range.to());
        });
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }

    private static int validateSecond(int second) {
        if (second < 0 || second >= 24 * 60 * 60) {
            throw new IllegalArgumentException("Second of day must be between 0 and 86399 but was: " + second);
        }
        return second;
    }

    private static int[] extractSeconds(List<TimeRange> ranges, boolean useFrom) {
        Objects.requireNonNull(ranges, "timeRanges");
        if (ranges.isEmpty()) {
            throw new IllegalArgumentException("At least one time range is required");
        }
        int[] seconds = new int[ranges.size()];
        for (int i = 0; i < ranges.size(); i++) {
            TimeRange range = Objects.requireNonNull(ranges.get(i), "timeRange");
            LocalTime time = useFrom ? range.from() : range.to();
            seconds[i] = Objects.requireNonNull(time, "time").toSecondOfDay();
        }
        return seconds;
    }

    private record Config(DateTimeIndicator timeIndicator, int[] fromSecondOfDay, int[] toSecondOfDay,
            List<TimeRange> timeRanges) {
    }
}
