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
 * 当 {@link DateTimeIndicator} 的“小时分钟”值与指定的分钟范围（0-59）匹配时，视为满足条件。
 *
 * <p>
 * {@link java.time.Instant
 * UTC}代表时间轴上的一个时间点，通常以毫秒为单位进行测量。它不依赖于时区、星期几或月份。然而，这一规则会将 UTC 转换为
 * ZonedDateTime，以便在该时区内得到小时的分钟数。
 *
 * <p>
 * 此规则未使用 {@code tradingRecord}。
 *
 * @since 0.19
 */
public class MinuteOfHourRule extends AbstractRule {

    private final int[] minutesOfHour;
    private final Set<Integer> minutesOfHourSet;
    private final DateTimeIndicator timeIndicator;

    /**
     * 构造方法。
     *
     * @param timeIndicator {@link DateTimeIndicator}
     * @param minutesOfHour 小时分钟数（0-59）
     * @throws IllegalArgumentException 如果任何分钟不在 0-59 范围内
     */
    public MinuteOfHourRule(DateTimeIndicator timeIndicator, int... minutesOfHour) {
        this(validatedConfig(timeIndicator, minutesOfHour));
    }

    private MinuteOfHourRule(Config config) {
        this.timeIndicator = config.timeIndicator();
        this.minutesOfHour = config.minutesOfHour();
        this.minutesOfHourSet = config.minutesOfHourSet();
    }

    private static Config validatedConfig(DateTimeIndicator timeIndicator, int... minutesOfHour) {
        DateTimeIndicator validatedTimeIndicator = Objects.requireNonNull(timeIndicator, "timeIndicator");
        Objects.requireNonNull(minutesOfHour, "minutesOfHour");
        int[] copiedMinutes = Arrays.copyOf(minutesOfHour, minutesOfHour.length);
        Set<Integer> copiedMinuteSet = new HashSet<>(copiedMinutes.length);
        for (int minute : copiedMinutes) {
            if (minute < 0 || minute > 59) {
                throw new IllegalArgumentException("Minute of hour must be in range 0-59, but got: " + minute);
            }
            copiedMinuteSet.add(minute);
        }
        return new Config(validatedTimeIndicator, copiedMinutes, copiedMinuteSet);
    }

    /** 此规则未使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        Instant dateTime = timeIndicator.getValue(index);
        final boolean satisfied = minutesOfHourSet.contains(dateTime.atZone(ZoneOffset.UTC).getMinute());
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }

    private record Config(DateTimeIndicator timeIndicator, int[] minutesOfHour, Set<Integer> minutesOfHourSet) {
    }
}
