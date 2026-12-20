/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.helpers.DateTimeIndicator;

/**
 * 当 {@link DateTimeIndicator} 的“一天中的小时”值与指定的小时范围（0-23）匹配时，视为满足条件。
 *
 * <p>
 * {@link java.time.Instant
 * UTC}代表时间轴上的一个时间点，通常以毫秒为单位进行测量。它不依赖于时区、星期几或月份。然而，这一规则会将 UTC 转换为
 * ZonedDateTime，以便在该时区得到一天中的具体时间。
 *
 * <p>
 * 此规则未使用 {@code tradingRecord}。
 *
 * @since 0.19
 */
public class HourOfDayRule extends AbstractRule {

    private final int[] hoursOfDay;
    private final Set<Integer> hoursOfDaySet;
    private final DateTimeIndicator timeIndicator;

    /**
     * 构造方法。
     *
     * @param timeIndicator {@link DateTimeIndicator}
     * @param hoursOfDay    一天中的小时数（0-23）
     * @throws IllegalArgumentException 如果任何小时不在 0-23 的范围内
     */
    public HourOfDayRule(DateTimeIndicator timeIndicator, int... hoursOfDay) {
        this(validatedConfig(timeIndicator, hoursOfDay));
    }

    private HourOfDayRule(Config config) {
        this.timeIndicator = config.timeIndicator();
        this.hoursOfDay = config.hoursOfDay();
        this.hoursOfDaySet = config.hoursOfDaySet();
    }

    private static Config validatedConfig(DateTimeIndicator timeIndicator, int... hoursOfDay) {
        DateTimeIndicator validatedTimeIndicator = Objects.requireNonNull(timeIndicator, "timeIndicator");
        Objects.requireNonNull(hoursOfDay, "hoursOfDay");
        int[] copiedHours = Arrays.copyOf(hoursOfDay, hoursOfDay.length);
        Set<Integer> copiedHourSet = new HashSet<>(copiedHours.length);
        for (int hour : copiedHours) {
            if (hour < 0 || hour > 23) {
                throw new IllegalArgumentException("Hour of day must be in range 0-23, but got: " + hour);
            }
            copiedHourSet.add(hour);
        }
        return new Config(validatedTimeIndicator, copiedHours, copiedHourSet);
    }

    /** 此规则未使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        Instant dateTime = timeIndicator.getValue(index);
        final boolean satisfied = hoursOfDaySet.contains(dateTime.atZone(ZoneOffset.UTC).getHour());
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }

    private record Config(DateTimeIndicator timeIndicator, int[] hoursOfDay, Set<Integer> hoursOfDaySet) {
    }
}
