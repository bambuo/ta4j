/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.aggregator;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.Bar;

/**
 * 将 {@link Bar bars} 列表合并到另一个列表中。
 */
public interface BarAggregator {

    /**
     * 将 {@code bars} 中的内容汇总到另一个条目中。
     *
     * @param bars 需要聚合的 K 线
     * @return 汇总 K 线
     */
    List<Bar> aggregate(List<Bar> bars);

    /**
     * 验证源 K 线是连续的，并且具有一致的正值区间。
     *
     * @param bars 按时间顺序排列的源 K 线
     * @return 常见的源时间间隔
     * @throws NullPointerException     如果 {@code bars} 等于 {@code null}
     * @throws IllegalArgumentException 如果任何 K 线为空、期限无效、测量周期不一致、间隔不均匀，或者间隔之间存在间隙
     *
     * @since 0.22.4
     */
    default Duration requireEvenIntervals(List<Bar> bars) {
        Objects.requireNonNull(bars, "bars");
        if (bars.isEmpty()) {
            return Duration.ZERO;
        }

        String aggregatorName = getClass().getSimpleName();
        Bar firstBar = bars.getFirst();
        Duration expectedTimePeriod = requireConsistentPeriod(firstBar, aggregatorName, 0);
        Bar previousBar = firstBar;

        for (int i = 1; i < bars.size(); i++) {
            Bar currentBar = bars.get(i);
            Duration currentTimePeriod = requireConsistentPeriod(currentBar, aggregatorName, i);
            if (!expectedTimePeriod.equals(currentTimePeriod)) {
                throw new IllegalArgumentException(
                        String.format("%s requires even source intervals: bar %d has period %s but expected %s.",
                                aggregatorName, i, currentTimePeriod, expectedTimePeriod));
            }
            if (!currentBar.getBeginTime().equals(previousBar.getEndTime())) {
                throw new IllegalArgumentException(String.format(
                        "%s requires contiguous source intervals: bar %d begins at %s but previous bar ended at %s.",
                        aggregatorName, i, currentBar.getBeginTime(), previousBar.getEndTime()));
            }
            previousBar = currentBar;
        }

        return expectedTimePeriod;
    }

    /**
     * 验证数值阈值/配置值是否为有限且严格大于零的值。
     *
     * @param value         候选数值
     * @param parameterName 构造方法/参数名称
     * @return {@code value} 验证成功时
     * @throws NullPointerException     如果 {@code value} 等于 {@code null}
     * @throws IllegalArgumentException 如果 {@code value} 是非有限值、不可转换为小数或者不大于零
     *
     * @since 0.22.4
     */
    static Number requirePositiveFiniteNumber(Number value, String parameterName) {
        Objects.requireNonNull(value, parameterName);
        ensureFiniteNumber(value, parameterName);
        BigDecimal decimal = parseDecimal(value, parameterName);
        if (decimal.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(parameterName + " must be greater than zero.");
        }
        return value;
    }

    private static Duration requireConsistentPeriod(Bar bar, String aggregatorName, int index) {
        if (bar == null) {
            throw new IllegalArgumentException(
                    String.format("%s requires non-null source bars: bar %d is null.", aggregatorName, index));
        }
        Duration timePeriod = bar.getTimePeriod();
        if (timePeriod == null || timePeriod.isNegative() || timePeriod.isZero()) {
            throw new IllegalArgumentException(
                    String.format("%s requires positive source intervals: bar %d has invalid period %s.",
                            aggregatorName, index, timePeriod));
        }
        Instant beginTime = bar.getBeginTime();
        Instant endTime = bar.getEndTime();
        if (beginTime == null || endTime == null) {
            throw new IllegalArgumentException(
                    String.format("%s requires non-null source timestamps: bar %d has begin=%s, end=%s.",
                            aggregatorName, index, beginTime, endTime));
        }
        Duration measuredPeriod = Duration.between(beginTime, endTime);
        if (!measuredPeriod.equals(timePeriod)) {
            throw new IllegalArgumentException(
                    String.format("%s requires consistent source intervals: bar %d spans %s but period is %s.",
                            aggregatorName, index, measuredPeriod, timePeriod));
        }
        return timePeriod;
    }

    private static BigDecimal parseDecimal(Number value, String parameterName) {
        try {
            return new BigDecimal(value.toString());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(
                    parameterName + " must be a finite numeric value representable as decimal.", ex);
        }
    }

    private static void ensureFiniteNumber(Number value, String parameterName) {
        if (value instanceof Double d && !Double.isFinite(d)) {
            throw new IllegalArgumentException(parameterName + " must be finite.");
        }
        if (value instanceof Float f && !Float.isFinite(f)) {
            throw new IllegalArgumentException(parameterName + " must be finite.");
        }
    }
}
