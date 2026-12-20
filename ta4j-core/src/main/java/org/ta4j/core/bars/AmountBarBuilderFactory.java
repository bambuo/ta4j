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

@SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW", justification = "Fail-fast validation of amount threshold is a documented constructor contract; subclassing remains supported.")
public class AmountBarBuilderFactory implements BarBuilderFactory {

    private static final long serialVersionUID = 1L;

    private final int amountThreshold;
    private final boolean setAmountByVolume;
    private final RemainderCarryOverPolicy carryOverPolicy;
    private final boolean realtimeBars;
    private transient SeriesBuilderCache<AmountBarBuilder> barBuilders;

    /**
     * 构造方法。
     *
     * @param amountThreshold   生成新 K 线的触发阈值， 必须为正值
     * @param setAmountByVolume 如果 {@code true}，则 {@code amount} 由
     *                          {@code volume * closePrice} 设定，否则必须明确设定
     *                          {@code amount}
     * @throws IllegalArgumentException 如果 {@code amountThreshold} 不为正
     */
    public AmountBarBuilderFactory(final int amountThreshold, final boolean setAmountByVolume) {
        this(amountThreshold, setAmountByVolume, false, RemainderCarryOverPolicy.NONE);
    }

    /**
     * 构造方法。
     *
     * @param amountThreshold   生成新 K 线的触发阈值， 必须为正值
     * @param setAmountByVolume 如果 {@code true}，则 {@code amount} 由
     *                          {@code volume * closePrice} 设定，否则必须明确设定
     *                          {@code amount}
     * @param realtimeBars      {@code true} 用于构建 {@link BaseRealtimeBar} 实例
     *
     * @throws IllegalArgumentException 如果 {@code amountThreshold} 不为正
     * @since 0.22.2
     */
    public AmountBarBuilderFactory(final int amountThreshold, final boolean setAmountByVolume,
            final boolean realtimeBars) {
        this(amountThreshold, setAmountByVolume, realtimeBars, RemainderCarryOverPolicy.NONE);
    }

    /**
     * 构造方法。
     *
     * @param amountThreshold   生成新 K 线的触发阈值， 必须为正值
     * @param setAmountByVolume 如果 {@code true}，则 {@code amount} 由
     *                          {@code volume * closePrice} 设定，否则必须明确设定
     *                          {@code amount}
     * @param carryOverPolicy   处理侧边/流动性剩余股份分割的政策
     *
     * @throws IllegalArgumentException 如果 {@code amountThreshold} 不为正
     * @since 0.22.2
     */
    public AmountBarBuilderFactory(final int amountThreshold, final boolean setAmountByVolume,
            final RemainderCarryOverPolicy carryOverPolicy) {
        this(amountThreshold, setAmountByVolume, false, carryOverPolicy);
    }

    /**
     * 构造方法。
     *
     * @param amountThreshold   生成新 K 线的触发阈值， 必须为正值
     * @param setAmountByVolume 如果 {@code true}，则 {@code amount} 由
     *                          {@code volume * closePrice} 设定，否则必须明确设定
     *                          {@code amount}
     * @param realtimeBars      {@code true} 用于构建 {@link BaseRealtimeBar} 实例
     * @param carryOverPolicy   处理侧边/流动性剩余股份分割的政策
     *
     * @throws IllegalArgumentException 如果 {@code amountThreshold} 不为正
     * @since 0.22.2
     */
    public AmountBarBuilderFactory(final int amountThreshold, final boolean setAmountByVolume,
            final boolean realtimeBars, final RemainderCarryOverPolicy carryOverPolicy) {
        if (amountThreshold <= 0) {
            throw new IllegalArgumentException("amountThreshold must be positive");
        }
        this.amountThreshold = amountThreshold;
        this.setAmountByVolume = setAmountByVolume;
        this.realtimeBars = realtimeBars;
        this.carryOverPolicy = carryOverPolicy == null ? RemainderCarryOverPolicy.NONE : carryOverPolicy;
    }

    @Serial
    private void readObject(final ObjectInputStream stream) throws IOException, ClassNotFoundException {
        stream.defaultReadObject();
        if (amountThreshold <= 0) {
            throw new InvalidObjectException("amountThreshold must be positive");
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
    SeriesBuilderCache<AmountBarBuilder> builders() {
        if (barBuilders == null) {
            barBuilders = new SeriesBuilderCache<>();
        }
        return barBuilders;
    }

    private AmountBarBuilder createBoundBuilder(final BarSeries series) {
        return new AmountBarBuilder(series.numFactory(), this.amountThreshold, this.setAmountByVolume,
                this.realtimeBars, this.carryOverPolicy).bindWeaklyTo(series);
    }
}
