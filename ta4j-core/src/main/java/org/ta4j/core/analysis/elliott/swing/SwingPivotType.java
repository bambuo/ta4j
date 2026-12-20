/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott.swing;

/**
 * 波段拐点的枢轴分类。
 *
 * <p>
 * 由 {@link SwingPivot} 和波段检测器用于标记高点与低点
 *
 * @since 0.22.2
 */
public enum SwingPivotType {
    HIGH, LOW;

    SwingPivotType opposite() {
        return this == HIGH ? LOW : HIGH;
    }
}
