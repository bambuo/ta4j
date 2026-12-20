/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.aggregator;

import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import org.ta4j.core.Bar;
import org.ta4j.core.BaseBar;
import org.ta4j.core.bars.TimeBarBuilder;
import org.ta4j.core.num.Num;

/**
 * 将 {@link BaseBar bars} 列表通过 {@link BaseBar#timePeriod duration} 汇总到另一个列表中。
 */
public class DurationBarAggregator implements BarAggregator {

    /** 聚合 K 线应呈现的目标时间周期。 */
    private final Duration timePeriod;

    private final boolean onlyFinalBars;

    /**
     * 基于持续时间的 K 线聚合器。仅创建具有经过时间的 K 线（最终 K 线）。
     *
     * @param timePeriod 汇总 K 线数据的目标时间区间
     */
    @SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW", justification = "Rejecting a non-positive period is a "
            + "documented fail-fast constructor contract; the aggregator holds no resources to leak.")
    public DurationBarAggregator(Duration timePeriod) {
        this(timePeriod, true);
    }

    /**
     * 基于持续时间的 K 线聚合器
     *
     * @param timePeriod    汇总 K 线数据的目标时间区间
     * @param onlyFinalBars 如果为 true，则仅创建经过时间后的 K 线（最终 K 线），否则也会创建待处理的 K 线。
     * @throws IllegalArgumentException 如果 {@code timePeriod} 不为正
     */
    @SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW", justification = "Rejecting a non-positive period is a "
            + "documented fail-fast constructor contract; the aggregator holds no resources to leak.")
    public DurationBarAggregator(Duration timePeriod, boolean onlyFinalBars) {
        this.timePeriod = requirePositive(timePeriod, "timePeriod");
        this.onlyFinalBars = onlyFinalBars;
    }

    /**
     * 将 {@code bars} 通过 {@link #timePeriod} 汇总为另一个值。
     *
     * @param bars 实际的 K 线与实际的 {@code timePeriod}
     * @return 带有新 {@link #timePeriod} 标记的汇总 K 线
     * @throws IllegalArgumentException 如果源 K 线没有正值时期，或者 {@link #timePeriod} 不是实际
     *                                  {@code timePeriod} 的乘积
     */
    @Override
    public List<Bar> aggregate(List<Bar> bars) {
        final List<Bar> aggregated = new ArrayList<>();
        if (bars.isEmpty()) {
            return aggregated;
        }
        final Bar firstBar = bars.getFirst();
        // 获取实际的时间段
        final Duration actualDur = requirePositive(firstBar.getTimePeriod(), "source bar timePeriod");
        // 检查新的 timePeriod 是否实际上是当前时间段的乘积；
        // 比较整个持续时间时，亚秒级的时间条不会除以零，也不会仅以截断的秒数进行传递。
        final boolean isMultiplication = isMultipleOf(timePeriod, actualDur);
        if (!isMultiplication) {
            throw new IllegalArgumentException(
                    "Cannot aggregate bars: the new timePeriod must be a multiplication of the actual timePeriod.");
        }

        int i = 0;
        final Num zero = firstBar.numFactory().zero();
        while (i < bars.size()) {
            Bar bar = bars.get(i);
            final Instant beginTime = bar.getBeginTime();
            final Num open = bar.getOpenPrice();
            Num high = bar.getHighPrice();
            Num low = bar.getLowPrice();

            Num close = null;
            Num volume = zero;
            Num amount = zero;
            long trades = 0;
            Duration sumDur = Duration.ZERO;

            while (isInDuration(sumDur)) {
                if (i < bars.size()) {
                    if (!beginTimesInDuration(beginTime, bars.get(i).getBeginTime())) {
                        break;
                    }
                    bar = bars.get(i);
                    if (high == null || bar.getHighPrice().isGreaterThan(high)) {
                        high = bar.getHighPrice();
                    }
                    if (low == null || bar.getLowPrice().isLessThan(low)) {
                        low = bar.getLowPrice();
                    }
                    close = bar.getClosePrice();

                    if (bar.getVolume() != null) {
                        volume = volume.plus(bar.getVolume());
                    }
                    if (bar.getAmount() != null) {
                        amount = amount.plus(bar.getAmount());
                    }
                    if (bar.getTrades() != 0) {
                        trades = trades + bar.getTrades();
                    }
                }

                sumDur = sumDur.plus(actualDur);
                i++;
            }

            if (!onlyFinalBars || i <= bars.size()) {
                final Bar aggregatedBar = new TimeBarBuilder().timePeriod(timePeriod)
                        .endTime(beginTime.plus(timePeriod))
                        .openPrice(open)
                        .highPrice(high)
                        .lowPrice(low)
                        .closePrice(close)
                        .volume(volume)
                        .amount(amount)
                        .trades(trades)
                        .build();
                aggregated.add(aggregatedBar);
            }
        }

        return aggregated;
    }

    private static Duration requirePositive(final Duration duration, final String name) {
        if (duration == null || duration.isNegative() || duration.isZero()) {
            throw new IllegalArgumentException(name + " must be a positive duration: " + duration);
        }
        return duration;
    }

    private static boolean isMultipleOf(final Duration target, final Duration source) {
        final BigInteger targetNanos = toNanos(target);
        return targetNanos.mod(toNanos(source)).signum() == 0;
    }

    private static BigInteger toNanos(final Duration duration) {
        return BigInteger.valueOf(duration.getSeconds())
                .multiply(BigInteger.valueOf(1_000_000_000L))
                .add(BigInteger.valueOf(duration.getNano()));
    }

    private boolean beginTimesInDuration(Instant startTime, Instant endTime) {
        return Duration.between(startTime, endTime).compareTo(timePeriod) < 0;
    }

    private boolean isInDuration(Duration duration) {
        return duration.compareTo(timePeriod) < 0;
    }
}
