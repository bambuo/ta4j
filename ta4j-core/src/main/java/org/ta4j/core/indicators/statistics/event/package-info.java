/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 基于稀疏布尔事件流的事件依赖性分析。
 *
 * <p>
 * 进入点为
 * {@link org.ta4j.core.indicators.statistics.event.EventSynchronizationIndicator}，这是一个滚动的F1
 * 评分器，能够在领先/滞后容忍窗口下同步两个事件流，并报告确定性的一一匹配情况，同时提供精确度、召回率和偏移量统计信息。
 * 该包中剩余的类别是包级私有的支持机制（信号适配器、匹配引擎以及结果记录），它们用于支持指标及其测试。
 * </p>
 */
package org.ta4j.core.indicators.statistics.event;
