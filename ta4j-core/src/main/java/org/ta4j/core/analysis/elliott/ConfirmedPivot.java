/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.util.Objects;

import org.ta4j.core.analysis.elliott.swing.SwingPivotType;
import org.ta4j.core.num.Num;

/**
 * 无度数的波段枢轴点，带有已证实的因果确认来源。
 *
 * <p>
 * 实验性拓扑-核心输入类型：{@code pivotIndex} 是检测到的极端值的 K 线索引，{@code confirmationIndex}
 * 是确认枢轴可见的第一根 K 线索引。在 {@code confirmationIndex} 之前，不得消耗源自该枢轴的任何状态。
 *
 * @param pivotIndex        枢轴极值的 K 线指标
 * @param confirmationIndex 确认枢轴点出现的第一根 K 线索引
 * @param price             枢轴价格水平
 * @param type              pivote 类型（高/低）
 */
record ConfirmedPivot(int pivotIndex, int confirmationIndex, Num price, SwingPivotType type) {

    ConfirmedPivot {
        if (pivotIndex < 0) {
            throw new IllegalArgumentException("pivotIndex must be non-negative");
        }
        if (confirmationIndex < pivotIndex) {
            throw new IllegalArgumentException("confirmationIndex must not precede pivotIndex");
        }
        Objects.requireNonNull(price, "price");
        if (!Num.isFinite(price)) {
            throw new IllegalArgumentException("price must be finite");
        }
        Objects.requireNonNull(type, "type");
    }

    boolean confirmedAt(final int barIndex) {
        return confirmationIndex <= barIndex;
    }
}
