/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * 描述了要求的分析窗口
 *
 * <p>
 * 窗口可以通过以下方式表示：
 * </p>
 * <ul>
 * <li>明确的 K 线索引范围（包含/不包含）</li>
 * <li>回看 Bars（以某个锚点结束的条数的计数）</li>
 * <li>明确的时间范围（包含/不包含）</li>
 * <li>查看期限（以某个基准点结束的期限）</li>
 * </ul>
 *
 * <p>
 * 使用其中一个静态工厂方法创建一个不可变的窗口。
 * </p>
 *
 * @since 0.22.4
 */
public sealed interface AnalysisWindow permits AnalysisWindow.BarRange, AnalysisWindow.LookbackBars,
        AnalysisWindow.TimeRange, AnalysisWindow.LookbackDuration {

    /**
     * 根据明确的 K 线指标创建窗口。
     *
     * @param startIndexInclusive 第一个包含索引的 K 线
     * @param endIndexInclusive   要包含的最后一根 K 线的索引
     * @return 所要求的 K 线窗口
     * @since 0.22.4
     */
    static AnalysisWindow barRange(int startIndexInclusive, int endIndexInclusive) {
        return new BarRange(startIndexInclusive, endIndexInclusive);
    }

    /**
     * 根据回顾的 K 线计数创建窗口。
     *
     * <p>
     * 计算时，锚点从 {@link AnalysisContext} 开始（或采用默认值）。
     * </p>
     *
     * @param barCount 要包含的 K 线的数量
     * @return 请求的回顾 K 线窗口。
     * @since 0.22.4
     */
    static AnalysisWindow lookbackBars(int barCount) {
        return new LookbackBars(barCount);
    }

    /**
     * 在指定的时间范围内创建一个窗口。
     *
     * <p>
     * 时间窗口采用包含开始和结束的语义。
     * </p>
     *
     * @param startInclusive 起始时刻（包括起始时刻）
     * @param endExclusive   结束时间（排他性）
     * @return 请求的时间范围窗口
     * @since 0.22.4
     */
    static AnalysisWindow timeRange(Instant startInclusive, Instant endExclusive) {
        return new TimeRange(startInclusive, endExclusive);
    }

    /**
     * 从指定回溯时间范围内创建一个窗口。
     *
     * <p>
     * 计算时，锚点从 {@link AnalysisContext} 开始（或采用默认值）。
     * </p>
     *
     * @param duration lookback 持续时间
     * @return 要求的回溯期窗口
     * @since 0.22.4
     */
    static AnalysisWindow lookbackDuration(Duration duration) {
        return new LookbackDuration(duration);
    }

    /**
     * 具有包含边界的明确 K 线-索引范围窗口。
     *
     * @param startIndexInclusive 起始索引（包含）
     * @param endIndexInclusive   结束索引（包含）
     * @since 0.22.4
     */
    record BarRange(int startIndexInclusive, int endIndexInclusive) implements AnalysisWindow {

        /**
         * 创建一根 K 线-索引范围。
         *
         * @param startIndexInclusive 起始索引（包含）
         * @param endIndexInclusive   结束索引（包含）
         */
        public BarRange {
            if (startIndexInclusive < 0) {
                throw new IllegalArgumentException("startIndexInclusive must be >= 0");
            }
            if (endIndexInclusive < startIndexInclusive) {
                throw new IllegalArgumentException("endIndexInclusive must be >= startIndexInclusive");
            }
        }
    }

    /**
     * 回顾时间-K 线数窗口。
     *
     * @param barCount 要包含的 K 线数量
     * @since 0.22.4
     */
    record LookbackBars(int barCount) implements AnalysisWindow {

        /**
         * 创建一个具有回溯窗口和计数功能的 K 线。
         *
         * @param barCount 要包含的 K 线数量
         */
        public LookbackBars {
            if (barCount <= 0) {
                throw new IllegalArgumentException("barCount must be > 0");
            }
        }
    }

    /**
     * 具有包含起始时间/不包括结束时间边界的明确时间范围窗口。
     *
     * @param startInclusive 起始时刻（包括起始时刻）
     * @param endExclusive   结束时间（排他性）
     * @since 0.22.4
     */
    record TimeRange(Instant startInclusive, Instant endExclusive) implements AnalysisWindow {

        /**
         * 创建一个时间范围窗口。
         *
         * @param startInclusive 起始时刻（包括起始时刻）
         * @param endExclusive   结束时间（排他性）
         */
        public TimeRange {
            Objects.requireNonNull(startInclusive, "startInclusive");
            Objects.requireNonNull(endExclusive, "endExclusive");
            if (!startInclusive.isBefore(endExclusive)) {
                throw new IllegalArgumentException("startInclusive must be before endExclusive");
            }
        }
    }

    /**
     * Lookback-duration 窗口。
     *
     * @param duration lookback 持续时间
     * @since 0.22.4
     */
    record LookbackDuration(Duration duration) implements AnalysisWindow {

        /**
         * 创建一个回顾持续时间窗口。
         *
         * @param duration lookback 持续时间
         */
        public LookbackDuration {
            Objects.requireNonNull(duration, "duration");
            if (duration.isZero() || duration.isNegative()) {
                throw new IllegalArgumentException("duration must be positive");
            }
        }
    }
}
