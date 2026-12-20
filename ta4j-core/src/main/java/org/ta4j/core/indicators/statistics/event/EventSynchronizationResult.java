/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics.event;

import java.util.List;
import java.util.Objects;

import org.ta4j.core.num.Num;

/**
 * 一个 {@link EventSynchronizationSupport} 同步的包级私有结果；不属于公共 API 的一部分。
 *
 * <p>
 * 该记录实现了公共 {@link EventSynchronizationIndicator.Result}
 * 视图的功能：{@link EventSynchronizationIndicator#getResult(int)}
 * 的调用者通过只读接口访问此实例，无法制造或修改结果。
 *
 * <p>
 * 所有列表都是不可修改且已排序的：{@link #matches()}
 * 按照时间顺序的匹配顺序进行排列（预测和参考索引均为升序排列），未匹配的列表也按升序排列。对相同输入进行重复评估会产生结构相同的结果。
 *
 * <p>
 * 数值输出（精确度、召回率、F1 分数、滞后摘要）由评估序列的 {@link org.ta4j.core.num.NumFactory}
 * 生成；计数和索引为原始整数。
 *
 * @param requestedStartIndex       请求的包含性评估起始索引。
 * @param requestedEndIndex         请求的包含性评估结束索引
 * @param effectiveStartIndex       实际评估的解析包含起始索引；对于不可用的窗口，会重复请求的范围，并且
 *                                  {@code windowAvailable} 变为
 *                                  {@code false}，而不是将空值编码为反向的索引对（容易产生溢出问题）
 * @param effectiveEndIndex         已解析的包容性结束索引实际已计算；参见
 *                                  {@code effectiveStartIndex}
 * @param predictedCount            在有效范围内预测的事件数量
 * @param referenceCount            有效范围内的参考事件数量
 * @param matchedCount              匹配对的数量（真阳性）
 * @param falsePositives            {@code predictedCount - matchedCount}
 * @param falseNegatives            {@code referenceCount - matchedCount}
 * @param precision                 {@code NaN} 当没有预测到的事件发生时
 * @param recall                    {@code NaN} 当没有参考事件时
 * @param f1Score                   F1 得分：当任一侧为空或没有匹配项时，结果为
 *                                  {@code 0}；当两侧均为空时，结果为 {@code NaN}。
 * @param matches                   按时间顺序排列的匹配对
 * @param unmatchedPredictedIndexes 按升序排列的未匹配预测事件索引
 * @param unmatchedReferenceIndexes 按升序排列的未匹配参考事件索引
 * @param exactMatchCount           与 {@code offsetBars == 0} 匹配的条数
 * @param meanSignedOffset          平均符号偏移量，{@code NaN} 表示无匹配项时的情况
 * @param meanAbsoluteOffset        平均绝对偏移量，{@code NaN} 表示无匹配项时的值
 * @param medianSignedOffset        中位符号偏移，{@code NaN}，当没有任何匹配项时
 * @param minSignedOffset           最小有符号偏移量，当没有匹配项时，为 {@code NaN}
 * @param maxSignedOffset           最大有符号偏移量，当没有匹配项时为 {@code NaN}
 * @param windowAvailable           {@code true} 当有效范围非空且实际进行评估时
 */
record EventSynchronizationResult(int requestedStartIndex, int requestedEndIndex, int effectiveStartIndex,
        int effectiveEndIndex, int predictedCount, int referenceCount, int matchedCount, int falsePositives,
        int falseNegatives, Num precision, Num recall, Num f1Score,
        List<EventSynchronizationIndicator.Result.Match> matches, List<Integer> unmatchedPredictedIndexes,
        List<Integer> unmatchedReferenceIndexes, int exactMatchCount, Num meanSignedOffset, Num meanAbsoluteOffset,
        Num medianSignedOffset, Num minSignedOffset, Num maxSignedOffset,
        boolean windowAvailable) implements EventSynchronizationIndicator.Result {

    /**
     * 验证度量标准参考，并防御性地复制列表。
     */
    EventSynchronizationResult {
        Objects.requireNonNull(precision, "precision");
        Objects.requireNonNull(recall, "recall");
        Objects.requireNonNull(f1Score, "f1Score");
        Objects.requireNonNull(meanSignedOffset, "meanSignedOffset");
        Objects.requireNonNull(meanAbsoluteOffset, "meanAbsoluteOffset");
        Objects.requireNonNull(medianSignedOffset, "medianSignedOffset");
        Objects.requireNonNull(minSignedOffset, "minSignedOffset");
        Objects.requireNonNull(maxSignedOffset, "maxSignedOffset");
        matches = List.copyOf(matches);
        // 基于原生的、无法匹配的视图已经是不可变的；复制它会导致数据重新固化，其程度取决于盒化索引的匹配能力。
        unmatchedPredictedIndexes = EventSynchronizationSupport.immutableUnmatched(unmatchedPredictedIndexes);
        unmatchedReferenceIndexes = EventSynchronizationSupport.immutableUnmatched(unmatchedReferenceIndexes);
    }

    @Override
    public int windowStartIndex() {
        return requestedStartIndex;
    }

    @Override
    public int windowEndIndex() {
        return requestedEndIndex;
    }
}
