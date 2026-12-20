/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics.event;

import org.ta4j.core.BarSeries;

/**
 * 在一个 {@link BarSeries} 上，对稀疏布尔事件流进行内部只读视图；不属于公共 API 的一部分。
 *
 * <p>
 * 公共 API 为 {@link EventSynchronizationIndicator}，它接受两个
 * {@code Indicator<Boolean>}
 * 实例；该接口对那些指标（以及测试和基准测试中使用的内部谓词形状）进行了标准化处理，以便用于共享的提取过程。
 *
 * <p>
 * 当 {@link #isEvent(int)} 返回 {@code true} 时，事件发生在 {@code i} 的 K
 * 线位置。实现必须具有确定性：对相同索引的重复调用必须返回相同的值，并且结果不得依赖于迭代顺序或并行调度。
 *
 * <p>
 * {@link #getCountOfUnstableBars()} 遵循 ta4j
 * 指标规范：它是从序列保留的头部开始计算的领先条数的数量，其事件值不可信。评估器永远不会读取低于
 * {@code getBarSeries().getBeginIndex() + getCountOfUnstableBars()}
 * 的事件，因此对于严格低于该边界的索引，实现可能会返回任意值。
 *
 * @see EventSignals
 */
interface EventSignal {

    /**
     * @return 此 K 线序列所定义的信号范围
     */
    BarSeries getBarSeries();

    /**
     * 返回事件值不可信赖的前导 K 线数量。
     *
     * <p>
     * 有效的评估范围总是从这一边界开始或之后，与 ta4j 指标中的不稳定 K 线合约相呼应。
     *
     * @return 不稳定 K 线的计数，始终为 {@code >= 0}
     */
    int getCountOfUnstableBars();

    /**
     * @param index K 线索引
     * @return 在事件发生在 {@code index} 时输出 {@code true}。
     */
    boolean isEvent(int index);
}
