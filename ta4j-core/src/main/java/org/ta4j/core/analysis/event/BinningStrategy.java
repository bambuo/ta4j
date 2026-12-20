/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.event;

/**
 * {@link EventMutualInformationEvaluator} 的预测离散化策略。
 *
 * @since 0.24.2
 */
public enum BinningStrategy {

    /**
     * 将预测范围划分为等宽的区间，与 {@code MutualInformationIndicator}
     * 的分箱方式相匹配。虽然简单，但分布不均的情况会导致大多数样本被集中分配在少数几个区间中。
     */
    EQUAL_WIDTH,
    /**
     * 将排序后的预测样本划分为数量大致相等的几个区间。 相同的预测值永远不会被分配到不同的区间中，因此实际的区间数量可能比要求的要少；这一点在结果中有所报告。
     */
    EQUAL_FREQUENCY
}
