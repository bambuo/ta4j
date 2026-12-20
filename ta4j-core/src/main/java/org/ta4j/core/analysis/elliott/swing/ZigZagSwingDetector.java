/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott.swing;

import java.util.List;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.indicators.elliott.ElliottDegree;
import org.ta4j.core.indicators.elliott.ElliottSwingIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.zigzag.ZigZagStateIndicator;
import org.ta4j.core.num.Num;

/**
 * Swing 检测器由 ZigZag 状态检测器支持。
 *
 * <p>
 * 当您希望基于反转阈值（固定或指标驱动）进行自适应 pivot
 * 确认时，可以使用此检测器。在波动较大的市场中，这是一个很好的选择，因为固定窗口的碎形图可能过于僵化。
 *
 * @since 0.22.2
 */
public final class ZigZagSwingDetector implements SwingDetector {

    private final Indicator<Num> reversalIndicator;

    /**
     * 创建一个带有自定义反转指标的检测器。
     *
     * @param reversalIndicator 反转阈值指标
     * @since 0.22.2
     */
    public ZigZagSwingDetector(final Indicator<Num> reversalIndicator) {
        this.reversalIndicator = Objects.requireNonNull(reversalIndicator, "reversalIndicator");
    }

    /**
     * 使用给定周期的天平来创建一个检测器。
     *
     * @param series    源系列
     * @param atrPeriod ATR 回溯期
     * @return ZigZag 波段检测器
     * @since 0.22.2
     */
    public static ZigZagSwingDetector atrBased(final BarSeries series, final int atrPeriod) {
        Objects.requireNonNull(series, "series");
        return new ZigZagSwingDetector(new ATRIndicator(series, atrPeriod));
    }

    @Override
    public SwingDetectorResult detect(final BarSeries series, final int index, final ElliottDegree degree) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(degree, "degree");
        if (!IndicatorUtils.isSameSeries(series, reversalIndicator.getBarSeries())) {
            throw new IllegalArgumentException("reversalIndicator must share the same BarSeries instance");
        }
        if (series.isEmpty()) {
            return new SwingDetectorResult(List.of(), List.of());
        }
        final int clampedIndex = Math.max(series.getBeginIndex(), Math.min(index, series.getEndIndex()));
        final Indicator<Num> highPrice = new HighPriceIndicator(series);
        final Indicator<Num> lowPrice = new LowPriceIndicator(series);
        final ZigZagStateIndicator state = new ZigZagStateIndicator(highPrice, lowPrice, reversalIndicator);
        final ElliottSwingIndicator indicator = ElliottSwingIndicator.zigZag(state, highPrice, lowPrice, degree);
        return SwingDetectorResult.fromSwings(indicator.getValue(clampedIndex));
    }

    /**
     * @return 此检测器使用的反转指标
     * @since 0.22.2
     */
    public Indicator<Num> getReversalIndicator() {
        return reversalIndicator;
    }
}
