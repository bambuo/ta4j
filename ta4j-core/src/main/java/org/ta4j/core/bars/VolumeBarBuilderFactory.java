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

@SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW", justification = "Fail-fast validation of volume threshold is a documented constructor contract; subclassing remains supported.")
public class VolumeBarBuilderFactory implements BarBuilderFactory {

    private static final long serialVersionUID = 1L;

    private final int volumeThreshold;
    private final RemainderCarryOverPolicy carryOverPolicy;
    private final boolean realtimeBars;
    private transient SeriesBuilderCache<VolumeBarBuilder> barBuilders;

    /**
     * 构造方法。
     *
     * @param volumeThreshold 生成新 K 线的触发阈值， 必须为正值
     * @throws IllegalArgumentException 如果 {@code volumeThreshold} 不为正
     */
    public VolumeBarBuilderFactory(final int volumeThreshold) {
        this(volumeThreshold, false, RemainderCarryOverPolicy.NONE);
    }

    /**
     * 构造方法。
     *
     * @param volumeThreshold 生成新 K 线的触发阈值， 必须为正值
     * @param realtimeBars    {@code true} 用于构建 {@link BaseRealtimeBar} 实例
     *
     * @throws IllegalArgumentException 如果 {@code volumeThreshold} 不为正
     * @since 0.22.2
     */
    public VolumeBarBuilderFactory(final int volumeThreshold, final boolean realtimeBars) {
        this(volumeThreshold, realtimeBars, RemainderCarryOverPolicy.NONE);
    }

    /**
     * 构造方法。
     *
     * @param volumeThreshold 生成新 K 线的触发阈值， 必须为正值
     * @param carryOverPolicy 处理侧边/流动性剩余股份分割的政策
     *
     * @throws IllegalArgumentException 如果 {@code volumeThreshold} 不为正
     * @since 0.22.0
     */
    public VolumeBarBuilderFactory(final int volumeThreshold, final RemainderCarryOverPolicy carryOverPolicy) {
        this(volumeThreshold, false, carryOverPolicy);
    }

    /**
     * 构造方法。
     *
     * @param volumeThreshold 生成新 K 线的触发阈值， 必须为正值
     * @param realtimeBars    {@code true} 用于构建 {@link BaseRealtimeBar} 实例
     * @param carryOverPolicy 处理侧边/流动性剩余股份分割的政策
     *
     * @throws IllegalArgumentException 如果 {@code volumeThreshold} 不为正
     * @since 0.22.2
     */
    public VolumeBarBuilderFactory(final int volumeThreshold, final boolean realtimeBars,
            final RemainderCarryOverPolicy carryOverPolicy) {
        if (volumeThreshold <= 0) {
            throw new IllegalArgumentException("volumeThreshold must be positive");
        }
        this.volumeThreshold = volumeThreshold;
        this.realtimeBars = realtimeBars;
        this.carryOverPolicy = carryOverPolicy == null ? RemainderCarryOverPolicy.NONE : carryOverPolicy;
    }

    @Serial
    private void readObject(final ObjectInputStream stream) throws IOException, ClassNotFoundException {
        stream.defaultReadObject();
        if (volumeThreshold <= 0) {
            throw new InvalidObjectException("volumeThreshold must be positive");
        }
        if (carryOverPolicy == null) {
            throw new InvalidObjectException("carryOverPolicy must not be null");
        }
    }

    @Override
    public synchronized BarBuilder createBarBuilder(final BarSeries series) {
        final BarSeries requestedSeries = Objects.requireNonNull(series);
        return builders().get(requestedSeries, this::createBoundBuilder);
    }

    // 用于测试时采用包级私有方式。
    SeriesBuilderCache<VolumeBarBuilder> builders() {
        if (barBuilders == null) {
            barBuilders = new SeriesBuilderCache<>();
        }
        return barBuilders;
    }

    private VolumeBarBuilder createBoundBuilder(final BarSeries series) {
        return new VolumeBarBuilder(series.numFactory(), this.volumeThreshold, this.realtimeBars, this.carryOverPolicy)
                .bindWeaklyTo(series);
    }
}
