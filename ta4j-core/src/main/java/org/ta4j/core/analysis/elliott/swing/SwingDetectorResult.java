/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott.swing;

import java.util.List;
import java.util.Objects;

import org.ta4j.core.indicators.elliott.ElliottDegree;
import org.ta4j.core.indicators.elliott.ElliottSwing;

/**
 * 捕获检测到的波浪转折点以及特定指数的波浪走势。
 *
 * <p>
 * 使用此记录可以从 {@link SwingDetector} 中返回枢轴级别和波段级别的数据。当下游用户需要枢轴诊断或重新分析波动时，这一点非常有用。
 *
 * <p>
 * 转折和波动是同一曲折走势的相互一致的表现：波动必须形成一个连续的链条，其中每个波动都从前一个波动的确切位置开始，而当两者都不为空时，所提供的转折点必须等于从所提供的波动中推导出的转折链（{@link #fromSwings}
 * 所使用的推导方法以及 {@link #fromPivots} 的逆运算）。 如果链断开或配对错误，将会被拒绝，并标记为
 * {@link IllegalArgumentException}。
 *
 * @param pivots 检测到的枢轴点的有序列表
 * @param swings 由支撑点产生的波段列表
 * @since 0.22.2
 */
public record SwingDetectorResult(List<SwingPivot> pivots, List<ElliottSwing> swings) {

    public SwingDetectorResult {
        pivots = pivots == null ? List.of() : List.copyOf(pivots);
        swings = swings == null ? List.of() : List.copyOf(swings);
        // 枢轴链推导仅检查第一个波段的起点和每个波段的终点，因此会明确排除那些不连续的链：
        // 每次波动必须从前一次波动的确切位置开始。
        for (int i = 1; i < swings.size(); i++) {
            final ElliottSwing previous = swings.get(i - 1);
            final ElliottSwing current = swings.get(i);
            if (current.fromIndex() != previous.toIndex() || !current.fromPrice().equals(previous.toPrice())) {
                throw new IllegalArgumentException("swings must form a contiguous chain: swing " + i + " starts at ("
                        + current.fromIndex() + ", " + current.fromPrice() + ") but swing " + (i - 1) + " ends at ("
                        + previous.toIndex() + ", " + previous.toPrice() + ")");
            }
        }
        if (!pivots.isEmpty() && !swings.isEmpty()) {
            final List<SwingPivot> derivedPivots = SwingDetectorSupport.pivotsFromSwings(swings);
            if (!derivedPivots.equals(pivots)) {
                throw new IllegalArgumentException(describePivotMismatch(derivedPivots, pivots));
            }
        }
    }

    /**
     * 将第一个不匹配的枢轴点命名为“第一个枢轴点”，而不是两个完整的枢轴点链，这样消息就会保持简洁，无论调用者提供了多少个枢轴点。
     */
    private static String describePivotMismatch(final List<SwingPivot> derived, final List<SwingPivot> supplied) {
        int mismatch = 0;
        final int shared = Math.min(derived.size(), supplied.size());
        while (mismatch < shared && derived.get(mismatch).equals(supplied.get(mismatch))) {
            mismatch++;
        }
        final String detail = mismatch < shared
                ? "pivot " + mismatch + " derived from the swings is " + derived.get(mismatch)
                        + " but the supplied pivot is " + supplied.get(mismatch)
                : "the swings derive " + derived.size() + " pivots but " + supplied.size() + " were supplied";
        return "pivots and swings are inconsistent: " + detail;
    }

    /**
     * 通过派生枢轴数据，从波段列表中创建结果。
     *
     * @param swings 检测到的波动
     * @return 包含衍生枢轴点的检测结果
     * @since 0.22.2
     */
    public static SwingDetectorResult fromSwings(final List<ElliottSwing> swings) {
        Objects.requireNonNull(swings, "swings");
        final List<SwingPivot> pivots = SwingDetectorSupport.pivotsFromSwings(swings);
        return new SwingDetectorResult(pivots, swings);
    }

    /**
     * 通过推导波动来创建从 pivots 得到的结果。
     *
     * @param pivots 检测到的转折点
     * @param degree Elliott 度元数据
     * @return 包含衍生波动的检测结果
     * @since 0.22.2
     */
    public static SwingDetectorResult fromPivots(final List<SwingPivot> pivots, final ElliottDegree degree) {
        Objects.requireNonNull(degree, "degree");
        final List<SwingPivot> normalized = SwingDetectorSupport.normalizePivots(pivots);
        final List<ElliottSwing> swings = SwingDetectorSupport.swingsFromPivots(normalized, degree);
        return new SwingDetectorResult(normalized, swings);
    }

    /**
     * @return {@code true} 当未检测到波动时
     * @since 0.22.2
     */
    public boolean isEmpty() {
        return swings.isEmpty();
    }
}
