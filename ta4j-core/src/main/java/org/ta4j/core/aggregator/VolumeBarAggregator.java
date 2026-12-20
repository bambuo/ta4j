/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.aggregator;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.Bar;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 将源 K 线汇总为达到阈值数量的 K 线。
 *
 * <p>
 * 当累计成交量达到配置的阈值时，一个成交量 K 线将关闭。源 K 线必须连续且间隔均匀。
 *
 * <p>
 * 使用：
 *
 * <pre>{@code
 * BarAggregator volumeAggregator = new VolumeBarAggregator(10_000);
 * List<Bar> volumeBars = volumeAggregator.aggregate(sourceBars);
 * }</pre>
 *
 * <p>
 * 只有当 {@code onlyFinalBars} 转换为 {@code false} 时，那些未达到配置成交量阈值的源 K 线才会被记录。
 *
 * @since 0.22.4
 */
public class VolumeBarAggregator implements BarAggregator {

    private final Number volumeThreshold;
    private final boolean onlyFinalBars;

    /**
     * 创建一个仅显示已完成的成交量 K 线的聚合器。
     *
     * @param volumeThreshold 关闭一根 K 线所需的最小累计成交量
     * @throws NullPointerException     如果 {@code volumeThreshold} 等于 {@code null}
     * @throws IllegalArgumentException 如果 {@code volumeThreshold} 不是有限的正数
     *
     * @since 0.22.4
     */
    public VolumeBarAggregator(Number volumeThreshold) {
        this(volumeThreshold, true);
    }

    /**
     * 创建一个成交量 K 线聚合器。
     *
     * @param volumeThreshold 关闭一根 K 线所需的最小累计成交量
     * @param onlyFinalBars   如果 {@code true}，则省略未完成的后续 K 线
     * @throws NullPointerException     如果 {@code volumeThreshold} 等于 {@code null}
     * @throws IllegalArgumentException 如果 {@code volumeThreshold} 不是有限的正数
     *
     * @since 0.22.4
     */
    public VolumeBarAggregator(Number volumeThreshold, boolean onlyFinalBars) {
        this.volumeThreshold = BarAggregator.requirePositiveFiniteNumber(volumeThreshold, "volumeThreshold");
        this.onlyFinalBars = onlyFinalBars;
    }

    /**
     * 将 K 线汇总为成交量 K 线
     *
     * @param bars 按时间顺序排列的源 K 线
     * @return 成交量 K 线
     * @throws NullPointerException     如果 {@code bars} 等于 {@code null}
     * @throws IllegalArgumentException 如果源间隔不均匀或非连续
     */
    @Override
    public List<Bar> aggregate(List<Bar> bars) {
        Objects.requireNonNull(bars, "bars");
        if (bars.isEmpty()) {
            return new ArrayList<>();
        }

        requireEvenIntervals(bars);

        NumFactory numFactory = bars.getFirst().numFactory();
        Num resolvedVolumeThreshold = numFactory.numOf(volumeThreshold);
        return ThresholdBarAggregationSupport.aggregate(bars, numFactory, onlyFinalBars,
                snapshot -> snapshot.volume().isGreaterThanOrEqual(resolvedVolumeThreshold),
                snapshot -> ThresholdBarAggregationSupport.buildTimeBar(numFactory, snapshot));
    }
}
