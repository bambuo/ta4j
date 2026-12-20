/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.helpers.DateTimeIndicator;

/**
 * 当 {@link DateTimeIndicator} 的“一周中的一天”值与指定的 {@link DayOfWeek} 集合匹配时，视为满足条件。
 *
 * <p>
 * {@link java.time.Instant
 * UTC}代表时间轴上的一个时间点，通常以毫秒为单位进行测量。它不依赖于时区、星期几或月份。然而，这一规则会将 UTC 转换为
 * ZonedDateTime，以便在该时区中确定日期、星期和月份。
 *
 * <p>
 * 此规则未使用 {@code tradingRecord}。
 */
public class DayOfWeekRule extends AbstractRule {

    private final Set<DayOfWeek> daysOfWeekSet;
    private final DateTimeIndicator timeIndicator;

    /**
     * 构造方法。
     *
     * @param timeIndicator {@link DateTimeIndicator}
     * @param daysOfWeek    一周中的天数
     */
    public DayOfWeekRule(DateTimeIndicator timeIndicator, DayOfWeek... daysOfWeek) {
        this(validatedConfig(timeIndicator, daysOfWeek));
    }

    private DayOfWeekRule(Config config) {
        this.timeIndicator = config.timeIndicator();
        this.daysOfWeekSet = config.daysOfWeekSet();
    }

    private static Config validatedConfig(DateTimeIndicator timeIndicator, DayOfWeek... daysOfWeek) {
        DateTimeIndicator validatedTimeIndicator = Objects.requireNonNull(timeIndicator, "timeIndicator");
        Objects.requireNonNull(daysOfWeek, "daysOfWeek");
        DayOfWeek[] copiedDays = Arrays.copyOf(daysOfWeek, daysOfWeek.length);
        Set<DayOfWeek> copiedDaySet = EnumSet.noneOf(DayOfWeek.class);
        for (DayOfWeek day : copiedDays) {
            copiedDaySet.add(Objects.requireNonNull(day, "dayOfWeek"));
        }
        return new Config(validatedTimeIndicator, Collections.unmodifiableSet(copiedDaySet));
    }

    /** 此规则未使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        Instant dateTime = timeIndicator.getValue(index);
        final boolean satisfied = daysOfWeekSet.contains(dateTime.atZone(ZoneOffset.UTC).getDayOfWeek());
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }

    private record Config(DateTimeIndicator timeIndicator, Set<DayOfWeek> daysOfWeekSet) {
    }
}
