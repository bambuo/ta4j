/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 静态目标权重，多资产投资组合回测。
 *
 * <p>
 * 工作流与 ta4j 的单序列 API 类似： {@link org.ta4j.core.portfolio.PortfolioSeries} 将命名的 K
 * 线序列按照共同结束时间进行排列，{@link org.ta4j.core.portfolio.PortfolioAllocation}
 * 表示目标权重（剩余部分为现金），{@link org.ta4j.core.portfolio.PortfolioSeriesManager} 采用
 * {@link org.ta4j.core.portfolio.RebalancePolicy} 和交易成本模型进行分配，最终得到一个不可更改的
 * {@link org.ta4j.core.portfolio.PortfolioExecutionResult}。
 * </p>
 *
 * <p>
 * {@link org.ta4j.core.portfolio.MinimumVarianceOptimizer}
 * 是此包中的可选分配计算。它为相同的工作流生成
 * {@code PortfolioAllocation}；明确的静态权重不需要优化器。其他优化器家族可以作为该分配合约的消费者，而无需添加另一个执行接口。
 * </p>
 *
 * @since 0.25.1
 */
package org.ta4j.core.portfolio;
