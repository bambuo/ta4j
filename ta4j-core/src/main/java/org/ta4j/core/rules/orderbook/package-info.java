/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 为不可变的L2 观测值提供普通的布尔准备保护。将
 * {@link org.ta4j.core.rules.orderbook.OrderBookReadyRule}
 * 与现有的阈值和价格/成交量规则相结合；不需要新的规则或策略框架。
 *
 * <p>
 * 缺失的测量值遵循常规的布尔语义：否定一个不可用的比较结果仍然可以返回真值。例如，将“就绪”状态保留在否定语句之外，即
 * {@code ready.and(condition.negation())}。来源决定了因果可用性和新鲜度；就绪检查会同步处理双向引用以及所要求的已知深度。被锁定的引用是有效的；
 * 在要求的深度之前，可能只能完成部分交易，而无法创造尾部流动性。
 *
 * @since 0.28.1
 */
package org.ta4j.core.rules.orderbook;
