/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott.swing;

import java.util.List;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.elliott.ElliottDegree;

/**
 * 检测艾略特波浪形态转折点并构建波浪序列。
 *
 * <p>
 * 实现此接口以将自定义波段检测算法插入到
 * {@link org.ta4j.core.indicators.elliott.ElliottWaveAnalysisRunner} 中。
 *
 * @since 0.22.2
 */
@FunctionalInterface
public interface SwingDetector {

    /**
     * 检测向上波动至提供的 K 线索引。
     *
     * @param series 源 K 线序列
     * @param index  要评估的 K 线指标索引
     * @param degree 生成波动的 Elliott 度元数据。
     * @return 包含转折点和波动的检测结果
     * @since 0.22.2
     */
    SwingDetectorResult detect(BarSeries series, int index, ElliottDegree degree);

    /**
     * 能够检测已确认的转折点，而无需要求调用者选择艾略特级别元数据。
     *
     * <p>
     * 在 {@link #detect(BarSeries, int, ElliottDegree)}
     * 标签中，度量的参数用于识别艾略特波浪的波动，并且不得改变枢轴点的检测。这种视图允许检测器系列使用一般的近期波动指标，而不会将元数据泄露到它们的 API
     * 中。
     *
     * @param series 源 K 线序列
     * @param index  要评估的 K 线指标索引
     * @return 已确认的顺序枢轴点
     * @since 0.23.1
     */
    default List<SwingPivot> detectPivots(final BarSeries series, final int index) {
        return detect(series, index, ElliottDegree.MINUETTE).pivots();
    }
}
