/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.bars;

import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.Serial;
import java.time.Duration;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import org.ta4j.core.BarBuilder;
import org.ta4j.core.BarBuilderFactory;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseRealtimeBar;

@SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW", justification = "Fail-fast validation of time period is a documented constructor contract; subclassing remains supported.")
public class TimeBarBuilderFactory implements BarBuilderFactory {

    private static final long serialVersionUID = -1417573901424958954L;

    private final boolean realtimeBars;
    private final Duration timePeriod;

    /**
     * 构造方法。
     *
     * @since 0.22.2
     */
    public TimeBarBuilderFactory() {
        this(null, false);
    }

    /**
     * 构造方法。
     *
     * @param realtimeBars {@code true} 用于构建 {@link BaseRealtimeBar} 实例
     *
     * @since 0.22.2
     */
    public TimeBarBuilderFactory(final boolean realtimeBars) {
        this(null, realtimeBars);
    }

    /**
     * 构造方法。
     *
     * @param timePeriod 默认的时间段用于时间 K 线
     *
     * @since 0.22.0
     */
    public TimeBarBuilderFactory(final Duration timePeriod) {
        this(timePeriod, false);
    }

    /**
     * 构造方法。
     *
     * @param timePeriod   默认的时间段用于时间 K 线
     * @param realtimeBars {@code true} 用于构建 {@link BaseRealtimeBar} 实例
     *
     * @throws IllegalArgumentException 如果 {@code timePeriod} 不为空且不为正数
     * @since 0.22.2
     */
    public TimeBarBuilderFactory(final Duration timePeriod, final boolean realtimeBars) {
        if (timePeriod != null && (timePeriod.isNegative() || timePeriod.isZero())) {
            throw new IllegalArgumentException("timePeriod must be positive");
        }
        this.timePeriod = timePeriod;
        this.realtimeBars = realtimeBars;
    }

    @Serial
    private void readObject(final ObjectInputStream stream) throws IOException, ClassNotFoundException {
        stream.defaultReadObject();
        if (timePeriod != null && (timePeriod.isNegative() || timePeriod.isZero())) {
            throw new InvalidObjectException("timePeriod must be positive");
        }
    }

    @Override
    public BarBuilder createBarBuilder(BarSeries series) {
        BarBuilder builder = new TimeBarBuilder(series.numFactory(), realtimeBars).bindTo(series);
        if (timePeriod != null) {
            builder.timePeriod(timePeriod);
        }
        return builder;
    }
}
