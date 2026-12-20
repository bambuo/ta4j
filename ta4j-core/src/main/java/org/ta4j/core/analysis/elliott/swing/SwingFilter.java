/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott.swing;

import java.util.List;

import org.ta4j.core.indicators.elliott.ElliottSwing;

/**
 * 对波段列表进行后处理，以去除噪声或应用自定义约束。
 *
 * <p>
 * 实现此接口，以在 {@link org.ta4j.core.indicators.elliott.ElliottWaveAnalysisRunner}
 * 中添加额外的过滤功能。
 *
 * @since 0.22.2
 */
@FunctionalInterface
public interface SwingFilter {

    /**
     * 过滤掉提供的波段列表。
     *
     * @param swings 检测到的波动
     * @return 过滤后的波动（不可更改）
     * @since 0.22.2
     */
    List<ElliottSwing> filter(List<ElliottSwing> swings);
}
