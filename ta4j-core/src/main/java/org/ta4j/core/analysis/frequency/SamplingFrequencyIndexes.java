/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.frequency;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.WeekFields;
import java.util.Objects;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.ta4j.core.BarSeries;

/**
 * 将 K 线索引划分为采样周期，以便可以汇总收益计算数据。
 *
 * <p>
 * 分组逻辑根据提供的 {@link ZoneId} 中的 K 线结束时间来检测周期边界。按周分组遵循 ISO 周规则。每个采样间隔由一对索引
 * {@code (previousIndex, currentIndex)} 表示，该对索引涵盖了整个周期。第一对索引总是以提供的锚点索引作为起点。
 *
 * @since 0.22.2
 */
public final class SamplingFrequencyIndexes {

    private static final WeekFields ISO_WEEK_FIELDS = WeekFields.ISO;
    private static final String TRADE_REQUIRES_TRADING_RECORD = "SamplingFrequency.TRADE requires a trading record; "
            + "use a TradingRecord-aware sampling API";

    private final SamplingFrequency samplingFrequency;
    private final ZoneId groupingZoneId;

    /**
     * 为所选的聚合模式和时间区创建分组辅助工具。
     *
     * @param samplingFrequency 采样粒度
     * @param groupingZoneId    用于解释 K 线结束时间的时间区
     * @throws IllegalArgumentException 如果 {@code samplingFrequency} 等于
     *                                  {@link SamplingFrequency#TRADE}，因为交易采样需要交易记录
     * @since 0.22.2
     */
    public SamplingFrequencyIndexes(SamplingFrequency samplingFrequency, ZoneId groupingZoneId) {
        this.samplingFrequency = Objects.requireNonNull(samplingFrequency, "samplingFrequency must not be null");
        if (this.samplingFrequency == SamplingFrequency.TRADE) {
            throw new IllegalArgumentException(TRADE_REQUIRES_TRADING_RECORD);
        }
        this.groupingZoneId = Objects.requireNonNull(groupingZoneId, "groupingZoneId must not be null");
    }

    /**
     * 返回从指定范围内每个采样周期开始的索引对。
     *
     * @param series      K 线序列
     * @param anchorIndex 第一个采样对的起始索引
     * @param start       适合采样的第一个索引
     * @param end         最后可抽样的索引
     * @return 描述每个采样间隔的索引对序列
     * @since 0.22.2
     */
    public Stream<IndexPair> sample(BarSeries series, int anchorIndex, int start, int end) {
        return sample(index -> series.getBar(index).getEndTime(), anchorIndex, start, end);
    }

    /**
     * 根据不可变分析快照提供的结束时间，返回索引对。
     *
     * @param endTimeAtIndex 返回绝对 K 线指标的捕获结束时间
     * @param anchorIndex    第一个采样对的起始索引
     * @param start          适合采样的第一个索引
     * @param end            最后可抽样的索引
     * @return 描述每个采样间隔的索引对序列
     * @since 0.25.1
     */
    public Stream<IndexPair> sample(IntFunction<Instant> endTimeAtIndex, int anchorIndex, int start, int end) {
        Objects.requireNonNull(endTimeAtIndex, "endTimeAtIndex must not be null");
        if (start > end || end - start < 1) {
            return Stream.empty();
        }
        if (samplingFrequency == SamplingFrequency.BAR) {
            return IntStream.rangeClosed(start, end).mapToObj(i -> new IndexPair(i - 1, i));
        }

        int[] periodEndIndices = periodEndIndices(endTimeAtIndex, start, end).toArray();
        if (periodEndIndices.length == 0) {
            return Stream.empty();
        }

        Stream<IndexPair> firstPair = Stream.of(new IndexPair(anchorIndex, periodEndIndices[0]));
        Stream<IndexPair> consecutivePairs = IntStream.range(1, periodEndIndices.length)
                .mapToObj(k -> new IndexPair(periodEndIndices[k - 1], periodEndIndices[k]));

        return Stream.concat(firstPair, consecutivePairs);
    }

    private IntStream periodEndIndices(IntFunction<Instant> endTimeAtIndex, int start, int end) {
        return IntStream.rangeClosed(start, end).filter(i -> isPeriodEnd(endTimeAtIndex, i, end));
    }

    private boolean isPeriodEnd(IntFunction<Instant> endTimeAtIndex, int index, int endIndex) {
        if (index == endIndex) {
            return true;
        }

        ZonedDateTime now = endTimeZoned(endTimeAtIndex, index);
        ZonedDateTime next = endTimeZoned(endTimeAtIndex, index + 1);

        return switch (samplingFrequency) {
        case SECOND -> crossesChronoUnitBoundary(now, next, ChronoUnit.SECONDS);
        case MINUTE -> crossesChronoUnitBoundary(now, next, ChronoUnit.MINUTES);
        case HOUR -> crossesChronoUnitBoundary(now, next, ChronoUnit.HOURS);
        case DAY -> !now.toLocalDate().equals(next.toLocalDate());
        case WEEK -> !sameIsoWeek(now, next);
        case MONTH -> !YearMonth.from(now).equals(YearMonth.from(next));
        case BAR -> true;
        case TRADE -> throw new IllegalStateException(TRADE_REQUIRES_TRADING_RECORD);
        };
    }

    private boolean crossesChronoUnitBoundary(ZonedDateTime a, ZonedDateTime b, ChronoUnit chronoUnit) {
        return !a.truncatedTo(chronoUnit).equals(b.truncatedTo(chronoUnit));
    }

    private boolean sameIsoWeek(ZonedDateTime a, ZonedDateTime b) {
        var weekA = a.get(ISO_WEEK_FIELDS.weekOfWeekBasedYear());
        var weekB = b.get(ISO_WEEK_FIELDS.weekOfWeekBasedYear());
        var yearA = a.get(ISO_WEEK_FIELDS.weekBasedYear());
        var yearB = b.get(ISO_WEEK_FIELDS.weekBasedYear());
        return weekA == weekB && yearA == yearB;
    }

    private ZonedDateTime endTimeZoned(IntFunction<Instant> endTimeAtIndex, int index) {
        return endTimeAtIndex.apply(index).atZone(groupingZoneId);
    }

}
