/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

/**
 * 对艾略特波浪结构模式进行分类
 *
 * <p>
 * 使用此枚举来过滤或限制场景生成（{@link PatternSet}），并解释 {@link ElliottScenarioGenerator} 的结果。
 *
 * @since 0.22.0
 */
public enum ScenarioType {

    /**
     * 标准五波动力结构（1-2-3-4-5 波）。
     */
    IMPULSE,

    /**
     * 三波修正模式，伴有剧烈的波动（A-B-C，其中C 超过A）。
     */
    CORRECTIVE_ZIGZAG,

    /**
     * 三波修正模式，其中A 波和C 波的大小大致相等，而B 波的大部分内容都反映了A 波的形态。
     */
    CORRECTIVE_FLAT,

    /**
     * 五波修正形态，形成收敛或扩张的三角形（A-B-C-D-E）。
     */
    CORRECTIVE_TRIANGLE,

    /**
     * 多个修正模式的组合（双/三重之字形、双三等）。
     */
    CORRECTIVE_COMPLEX,

    /**
     * 模式类型无法确定。
     */
    UNKNOWN;

    /**
     * @return 如果这是一个推动浪/脉冲模式，则为 {@code true}
     * @since 0.22.0
     */
    public boolean isImpulse() {
        return this == IMPULSE;
    }

    /**
     * @return {@code true} 如果这是任何修正模式类型
     * @since 0.22.0
     */
    public boolean isCorrective() {
        return this == CORRECTIVE_ZIGZAG || this == CORRECTIVE_FLAT || this == CORRECTIVE_TRIANGLE
                || this == CORRECTIVE_COMPLEX;
    }

    /**
     * @return 该模式类型的预期波数（5 代表冲力型，3 代表之字形/平稳型，5 代表三角形型，0 代表未知/复杂型）
     * @since 0.22.0
     */
    public int expectedWaveCount() {
        return switch (this) {
        case IMPULSE -> 5;
        case CORRECTIVE_ZIGZAG, CORRECTIVE_FLAT -> 3;
        case CORRECTIVE_TRIANGLE -> 5;
        default -> 0;
        };
    }
}
