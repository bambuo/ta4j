/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

/**
 * 通过实验拓扑内核识别的结构化波格马斯。
 *
 * <p>
 * 一种语法规则完全由连续交替的支点上的腿部结构定义：{@code MOTIVE_5}
 * 是五条腿，其中三条在声明趋势的方向上，{@code CORRECTIVE_3} 是三条逆趋势的腿，而 {@code CYCLE_5_3}
 * 则是一个完整的趋势阶段，之后是一个修正阶段。
 */
enum TopologyGrammar {

    /** 包含三个趋势方向推动的五个交替阶段。 */
    MOTIVE_5(5),

    /** 三个交替的逆趋势阶段。 */
    CORRECTIVE_3(3),

    /** 一个完整的推动浪之后是一个三阶段的修正波段。 */
    CYCLE_5_3(8);

    private final int legCount;

    TopologyGrammar(final int legCount) {
        this.legCount = legCount;
    }

    /**
     * @return 腿的数量；候选项需要达到 {@code legCount + 1} 个转折点
     */
    int legCount() {
        return legCount;
    }

    /**
     * @return 需要达到的最小确认枢轴点，以尝试完成匹配
     */
    int requiredPivots() {
        return legCount + 1;
    }
}
