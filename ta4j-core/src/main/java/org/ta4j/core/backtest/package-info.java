/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 回测执行基础设施
 *
 * <p>
 * 该文档定义了策略如何在历史数据上执行，以及不同运行结果如何被排序或比较。
 * </p>
 *
 * <p>
 * 根据工作负载进行选择：
 * </p>
 * <ul>
 * <li>{@link org.ta4j.core.backtest.BarSeriesManager} 用于一个策略在一个系列中的表现</li>
 * <li>{@link org.ta4j.core.backtest.BacktestExecutor} 用于许多策略、遥测和排名</li>
 * <li>{@link org.ta4j.core.backtest.TradeExecutionModel}
 * 实现方式旨在使成交语义与您的仿真假设保持一致。</li>
 * </ul>
 */
package org.ta4j.core.backtest;
