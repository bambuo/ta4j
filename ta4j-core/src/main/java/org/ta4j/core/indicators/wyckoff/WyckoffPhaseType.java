/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.wyckoff;

/**
 * 列举市场周期内的字母标识 Wyckoff 阶段。
 *
 * @since 0.22.3
 */
public enum WyckoffPhaseType {

    /** 阶段A：停止操作。 */
    PHASE_A('A'),

    /** 阶段B：构建原因。 */
    PHASE_B('B'),

    /** 阶段C：测试。 */
    PHASE_C('C'),

    /** 阶段D：趋势确认。 */
    PHASE_D('D'),

    /** 阶段E：趋势持续。 */
    PHASE_E('E');

    private final char letter;

    WyckoffPhaseType(char letter) {
        this.letter = letter;
    }

    /**
     * 返回规范的阶段字母。
     *
     * @return 代表阶段的字母
     * @since 0.22.3
     */
    public char getLetter() {
        return letter;
    }
}
