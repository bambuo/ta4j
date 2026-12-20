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
 * 将原始 K 线汇总为区间 K 线。
 *
 * <p>
 * 当聚合的高点-低点的区间达到配置的大小时，区间 K 线就会关闭。源 K 线必须连续且间隔均匀。
 *
 * <p>
 * 使用：
 *
 * <pre>{@code
 * BarAggregator rangeAggregator = new RangeBarAggregator(2.5);
 * List<Bar> rangeBars = rangeAggregator.aggregate(sourceBars);
 * }</pre>
 *
 * <p>
 * 只有当 {@code onlyFinalBars} 为 {@code false} 时，未能完成配置的范围的源数据才会被输出，并表现为 K 线。
 *
 * @since 0.22.4
 */
public class RangeBarAggregator implements BarAggregator {

    private final Number rangeSize;
    private final boolean onlyFinalBars;

    /**
     * 创建一个范围 K 线聚合器，该聚合器仅显示已完成的范围 K 线。
     *
     * @param rangeSize 关闭一根 K 线所需的最小高低范围
     * @throws NullPointerException     如果 {@code rangeSize} 等于 {@code null}
     * @throws IllegalArgumentException 如果 {@code rangeSize} 不是有限的正数
     *
     * @since 0.22.4
     */
    public RangeBarAggregator(Number rangeSize) {
        this(rangeSize, true);
    }

    /**
     * 创建一个范围 K 线聚合器。
     *
     * @param rangeSize     关闭一根 K 线所需的最小高低范围
     * @param onlyFinalBars 如果 {@code true}，则省略未完成的后续 K 线
     * @throws NullPointerException     如果 {@code rangeSize} 等于 {@code null}
     * @throws IllegalArgumentException 如果 {@code rangeSize} 不是有限的正数
     *
     * @since 0.22.4
     */
    public RangeBarAggregator(Number rangeSize, boolean onlyFinalBars) {
        this.rangeSize = BarAggregator.requirePositiveFiniteNumber(rangeSize, "rangeSize");
        this.onlyFinalBars = onlyFinalBars;
    }

    /**
     * 将 K 线汇总为区间 K 线。
     *
     * @param bars 按时间顺序排列的源 K 线
     * @return 范围 K 线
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
        Num resolvedRangeSize = numFactory.numOf(rangeSize);
        Num zero = numFactory.zero();

        return ThresholdBarAggregationSupport.aggregate(bars, numFactory, onlyFinalBars, snapshot -> {
            Num currentRange = zero;
            if (snapshot.highPrice() != null && snapshot.lowPrice() != null) {
                currentRange = snapshot.highPrice().minus(snapshot.lowPrice());
            }
            return currentRange.isGreaterThanOrEqual(resolvedRangeSize);
        }, snapshot -> ThresholdBarAggregationSupport.buildTimeBar(numFactory, snapshot));
    }
}
