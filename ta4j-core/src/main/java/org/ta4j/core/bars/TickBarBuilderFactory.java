/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.bars;

import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.Serial;
import java.util.Objects;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import org.ta4j.core.BarBuilderFactory;
import org.ta4j.core.BaseRealtimeBar;
import org.ta4j.core.BarBuilder;
import org.ta4j.core.BarSeries;

@SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW", justification = "Fail-fast validation of tick count is a documented constructor contract; subclassing remains supported.")
public class TickBarBuilderFactory implements BarBuilderFactory {

    private static final long serialVersionUID = 1L;

    private final boolean realtimeBars;
    private final int tickCount;
    private transient SeriesBuilderCache<TickBarBuilder> barBuilders;

    /**
     * 构造方法。
     *
     * @param tickCount 创建新 K 线所需的刻度数量； 必须为正值
     * @throws IllegalArgumentException 如果 {@code tickCount} 不为正
     */
    public TickBarBuilderFactory(final int tickCount) {
        this(tickCount, false);
    }

    /**
     * 构造方法。
     *
     * @param tickCount    创建新 K 线所需的刻度数量； 必须为正值
     * @param realtimeBars {@code true} 用于构建 {@link BaseRealtimeBar} 实例
     *
     * @throws IllegalArgumentException 如果 {@code tickCount} 不为正
     * @since 0.22.2
     */
    public TickBarBuilderFactory(final int tickCount, final boolean realtimeBars) {
        if (tickCount <= 0) {
            throw new IllegalArgumentException("tickCount must be positive");
        }
        this.tickCount = tickCount;
        this.realtimeBars = realtimeBars;
    }

    @Serial
    private void readObject(final ObjectInputStream stream) throws IOException, ClassNotFoundException {
        stream.defaultReadObject();
        if (tickCount <= 0) {
            throw new InvalidObjectException("tickCount must be positive");
        }
    }

    @Override
    public synchronized BarBuilder createBarBuilder(final BarSeries series) {
        final BarSeries requestedSeries = Objects.requireNonNull(series);
        return builders().get(requestedSeries, this::createBoundBuilder);
    }

    // 用于测试时采用包级私有方式。
    SeriesBuilderCache<TickBarBuilder> builders() {
        if (barBuilders == null) {
            barBuilders = new SeriesBuilderCache<>();
        }
        return barBuilders;
    }

    private TickBarBuilder createBoundBuilder(final BarSeries series) {
        return new TickBarBuilder(series.numFactory(), this.tickCount, this.realtimeBars).bindWeaklyTo(series);
    }
}
