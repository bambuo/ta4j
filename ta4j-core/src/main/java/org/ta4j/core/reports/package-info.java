/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 报告与声明类型用于回测和实时评估的输出。
 *
 * <p>
 * 使用此包可以将 {@link org.ta4j.core.TradingRecord} 结果转换为结构化摘要，用于策略比较、回归检查以及运营仪表板。
 * </p>
 *
 * <p>
 * 从以下开始：
 * </p>
 * <ul>
 * <li>{@link org.ta4j.core.reports.TradingStatementGenerator} 用于每次运行的语句</li>
 * <li>{@link org.ta4j.core.reports.BaseTradingStatement} 用于持仓/分析指标摘要</li>
 * <li>{@link org.ta4j.core.reports.BasePerformanceReport} 用于汇总性能视图</li>
 * </ul>
 */
package org.ta4j.core.reports;