/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

/**
 * 拓扑假设的方向性定位。
 *
 * <p>
 * 与 {@code org.ta4j.core.indicators.elliott.ElliottTrendBias.Direction}
 * 有显著区别：该公共枚举包含 {@code NEUTRAL} 和 {@code UNKNOWN}
 * 两个参数，这些参数在此处没有方向性含义——穷尽的方向迭代（例如，在核心中镜像每个假设）会导致无意义的状态迭代，并会默默地破坏匹配集。
 * 一个封闭的两值类型保留了详尽的开关总数，并避免将这一实验性内核与公共指标 API 接口相耦合。
 */
enum WaveDirection {
    BULLISH, BEARISH;

    WaveDirection mirror() {
        return this == BULLISH ? BEARISH : BULLISH;
    }
}
