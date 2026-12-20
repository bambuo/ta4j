/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.io.Serializable;

/**
 * 一个提供 K 线构建器的工厂。
 *
 * <p>
 * 将工厂与您需要的 K 线语义相结合：用于时钟对齐的 K 线图的时间 K 线，或者用于基于成交量/数量/成交量的聚合的替代工厂。
 * 在大多数工作流中，这一配置在系列构建时一次性完成。
 * </p>
 */
public interface BarBuilderFactory extends Serializable {

    /**
     * 构造方法。
     *
     * @param series 要添加创建的新 K 线的 K 线序列
     * @return K 线构建器
     */
    BarBuilder createBarBuilder(BarSeries series);
}
