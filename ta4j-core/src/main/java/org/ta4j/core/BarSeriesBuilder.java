/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

/**
 * 界面用于构建 {@link BarSeries}。
 *
 * <p>
 * 在确定性单线程工作流中，使用 {@link org.ta4j.core.BaseBarSeriesBuilder}；在 ingestion
 * 和评估可能同时发生的情况下，则使用 {@link org.ta4j.core.ConcurrentBarSeriesBuilder}。
 * </p>
 */
public interface BarSeriesBuilder {

    /**
     * 使用相应的参数构建 K 线序列。
     *
     * @return K 线序列
     */
    BarSeries build();
}
