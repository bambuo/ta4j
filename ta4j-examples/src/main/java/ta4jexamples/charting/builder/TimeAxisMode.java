/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.builder;

/**
 * 控制图表如何解释时间轴上 K 线之间的间隙。
 *
 * <p>
 * 使用 {@link #REAL_TIME} 来保留实际的时间间隔（周末、节假日或缺失的 K 线）。使用 {@link #BAR_INDEX}
 * 来压缩域轴，使 K 线按照索引均匀分布，从而在保持底层数据不变的情况下消除视觉上的间隔。
 * </p>
 *
 * @since 0.22.2
 */
public enum TimeAxisMode {

    /**
     * 使用真实时间戳绘制 K 线。缺失的 K 线在时间轴上表现为空白。
     */
    REAL_TIME,

    /**
     * 根据索引位置绘制 K 线，形成等距分布的 K 线图，并排除时间间隔（例如，周末、节假日）。
     */
    BAR_INDEX
}
