/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import java.util.List;

import org.ta4j.core.BarSeries;

/**
 * 生成 K 线序列的滚动前推功能，适用于 K 线序列和配置。
 *
 * @since 0.22.4
 */
@FunctionalInterface
public interface WalkForwardSplitter {

    /**
     * 为指定序列按顺序构建滚动前推测试的各折。
     *
     * @param series 要分割的序列
     * @param config 滚动前推配置
     * @return 已排序的分割定义
     * @since 0.22.4
     */
    List<WalkForwardSplit> split(BarSeries series, WalkForwardConfig config);
}
