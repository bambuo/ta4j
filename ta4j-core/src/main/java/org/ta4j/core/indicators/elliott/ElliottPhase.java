/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

/**
 * 列举艾略特波结构中的连续阶段。
 *
 * <p>
 * 使用这个枚举来标记规则、报告或场景过滤中的当前波浪位置。它由 {@link ElliottPhaseIndicator}
 * 生成，并在场景和置信度计算中被广泛使用。
 *
 * @since 0.22.0
 */
public enum ElliottPhase {

    /** 未检测到任何特徵性的波動結構。 */
    NONE,
    /** 第一冲动波 */
    WAVE1,
    /** 第二次冲动波的回调。 */
    WAVE2,
    /** 第三冲动波的延伸 */
    WAVE3,
    /** 第四个脉冲波整理 */
    WAVE4,
    /** 第五个冲动波完成。 */
    WAVE5,
    /** 第一个修正波（A 波）。 */
    CORRECTIVE_A,
    /** 第二次修正波段（B 波段）。 */
    CORRECTIVE_B,
    /** 第三个修正波（C 波）。 */
    CORRECTIVE_C;

    /**
     * @return {@code true} 当阶段代表冲动性走势（波浪 1-5）时
     * @since 0.22.0
     */
    public boolean isImpulse() {
        return impulseIndex() > 0;
    }

    /**
     * @return {@code true} 当阶段代表修正阶段（A-C 波）时
     * @since 0.22.0
     */
    public boolean isCorrective() {
        return correctiveIndex() > 0;
    }

    /**
     * @return {@code true} 当阶段完成其相应的结构时
     * @since 0.22.0
     */
    public boolean completesStructure() {
        return this == WAVE5 || this == CORRECTIVE_C;
    }

    /**
     * @return 当阶段不是冲动阶段时，结果为零；否则为基于 1 的冲动序数。
     * @since 0.22.0
     */
    public int impulseIndex() {
        return switch (this) {
        case WAVE1 -> 1;
        case WAVE2 -> 2;
        case WAVE3 -> 3;
        case WAVE4 -> 4;
        case WAVE5 -> 5;
        default -> 0;
        };
    }

    /**
     * @return 当阶段不是修正阶段时为零，否则采用基于 1 的修正序号
     * @since 0.22.0
     */
    public int correctiveIndex() {
        return switch (this) {
        case CORRECTIVE_A -> 1;
        case CORRECTIVE_B -> 2;
        case CORRECTIVE_C -> 3;
        default -> 0;
        };
    }
}
