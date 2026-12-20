/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott.swing;

import java.util.Objects;

import org.ta4j.core.num.Num;

/**
 * 表示确认的波段枢轴点。
 *
 * <p>
 * 在需要枢轴级别的诊断或重建波段序列时，可以使用此记录，适用于
 * {@link org.ta4j.core.indicators.elliott.ElliottSwingIndicator} 之外的场景。
 *
 * @param index 枢轴点所在的 K 线索引
 * @param price 枢轴价格水平
 * @param type  pivote 类型（高/低）
 * @since 0.22.2
 */
public record SwingPivot(int index, Num price, SwingPivotType type) {

    public SwingPivot {
        if (index < 0) {
            throw new IllegalArgumentException("index must be non-negative");
        }
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(type, "type");
    }
}
