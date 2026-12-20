/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.util.List;
import java.util.Objects;

import org.ta4j.core.num.Num;

/**
 * 一个具有确定性的有界拓扑候选：一段连续的已确认转折点，通过语法和方向进行评估。
 *
 * <p>
 * 所有腿部计算都保留在系列自身的 {@link Num} 域中，因此 {@code DecimalNum} 的精度在每次决策比较中都能得到保留；调用者可以在
 * {@code double} 域中进一步细化观察结果。
 *
 * @param grammar   语法该窗口的评估对象是
 * @param direction 假设的声明趋势方向。
 * @param pivots    连续确认的转折点；{@code grammar.legCount() + 1} 条目，其指数呈严格递增趋势，且类型交替
 */
record TopologyCandidate(TopologyGrammar grammar, WaveDirection direction, List<ConfirmedPivot> pivots) {

    TopologyCandidate {
        Objects.requireNonNull(grammar, "grammar");
        Objects.requireNonNull(direction, "direction");
        pivots = pivots == null ? List.of() : List.copyOf(pivots);
        validatePivots(grammar, pivots);
    }

    static void validatePivots(final TopologyGrammar grammar, final List<ConfirmedPivot> pivots) {
        if (pivots.size() != grammar.requiredPivots()) {
            throw new IllegalArgumentException(
                    grammar + " requires " + grammar.requiredPivots() + " pivots but got " + pivots.size());
        }
        for (int i = 1; i < pivots.size(); i++) {
            final ConfirmedPivot previous = pivots.get(i - 1);
            final ConfirmedPivot current = pivots.get(i);
            if (current.pivotIndex() <= previous.pivotIndex()) {
                throw new IllegalArgumentException("candidate pivots must have strictly increasing indices");
            }
            if (current.type() == previous.type()) {
                throw new IllegalArgumentException("candidate pivots must alternate types");
            }
        }
    }

    /**
     * @return {@code legIndex} 阶段支撑点的价格
     */
    Num legStartPrice(final int legIndex) {
        return pivots.get(legIndex).price();
    }

    /**
     * @return 第 {@code legIndex} 阶段结束时枢轴点的价格
     */
    Num legEndPrice(final int legIndex) {
        return pivots.get(legIndex + 1).price();
    }

    /**
     * @return 腿部 {@code legIndex} 的签名大小；趋势为正
     */
    Num legSize(final int legIndex) {
        final Num size = legEndPrice(legIndex).minus(legStartPrice(legIndex));
        return direction == WaveDirection.BULLISH ? size : size.negate();
    }

    /**
     * @return 该候选指标所覆盖的第一根 K 线的索引
     */
    int startBarIndex() {
        return pivots.get(0).pivotIndex();
    }

    /**
     * @return 该候选项覆盖的最后一根 K 线的索引
     */
    int endBarIndex() {
        return pivots.get(pivots.size() - 1).pivotIndex();
    }
}
