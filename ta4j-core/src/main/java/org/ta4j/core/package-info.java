/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 用于 ta4j 的核心领域模型和执行界面
 *
 * <p>
 * 该包提供了以下核心合约：
 * </p>
 * <ul>
 * <li>市场状态 ({@link org.ta4j.core.BarSeries}, {@link org.ta4j.core.Bar},
 * {@link org.ta4j.core.OrderBook})</li>
 * <li>信号生成 ({@link org.ta4j.core.Indicator}, {@link org.ta4j.core.Rule},
 * {@link org.ta4j.core.Strategy})</li>
 * <li>执行状态 ({@link org.ta4j.core.TradingRecord}, {@link org.ta4j.core.Trade},
 * {@link org.ta4j.core.TradeFill})</li>
 * <li>策略评估 ({@link org.ta4j.core.AnalysisCriterion})</li>
 * </ul>
 *
 * <p>
 * 开仓点选择：
 * </p>
 * <ul>
 * <li>使用 {@link org.ta4j.core.backtest.BarSeriesManager} 进行单一策略操作。</li>
 * <li>使用 {@link org.ta4j.core.backtest.BacktestExecutor} 表示大型候选集合和排名。</li>
 * <li>在经纪商确认的实时交易流程中，使用 {@link org.ta4j.core.BaseTradingRecord} 进行成交操作。</li>
 * </ul>
 *
 * <h2>独立二级观测值；</h2> An 和 {@link org.ta4j.core.OrderBook}
 * 是一个特定场所/工具/单位下显示数量的不可更改的观测值。它不需要 K
 * 线序列，也不意味着具有可执行的流动性或可以更改回测中的成交记录。例如，仅使用合成离线输入数据：
 * 
 * <pre>{@code
 * NumFactory factory = DecimalNumFactory.getInstance();
 * Instant available = Instant.parse("2026-01-01T00:00:00Z");
 * OrderBook.Metadata metadata = new OrderBook.Metadata("example", "BTC-USD", "BTC", null, available, "snapshot:0",
 *         OrderBook.State.SYNCHRONIZED, true, true);
 * BaseOrderBookBuilder builder = new BaseOrderBookBuilder(factory, "example", "BTC-USD", "BTC");
 * builder.replace(metadata, List.of(new OrderBookLevel(factory.numOf(99), factory.numOf(4))),
 *         List.of(new OrderBookLevel(factory.numOf(101), factory.two())));
 * OrderBook captured = builder.build();
 * Num spread = captured.getSpread(); // 2，以报价单位计
 * builder.invalidate(available.plusSeconds(1));
 * // 捕获后的数据仍然可以使用；builder.build() 保留了引号，但测量值则转换为 NaN。
 * }</pre>
 * 
 * 该代码片段使用了
 * {@code java.time.Instant}、{@code java.util.List}、{@code org.ta4j.core.num.Num}、{@code org.ta4j.core.num.NumFactory}、{@code org.ta4j.core.num.DecimalNumFactory}
 * 以及该包中的领域类型。
 *
 * <p>
 * 价格可能有符号；数量是总量，而非订单计数。 数值兼容性遵循 {@code NumFactory.produces} 标准，包括对不同小数精度上下文的接纳。
 * 数值永远不会被默默地转换。 买卖报价下降，卖价上升，且数值相等的报价（包括不同小数点的 decimals 和带符号的零）会被双方拒绝。
 * 完全填充的侧面深度为零；未完全填充的侧面会显示已知的最佳价格前缀，但不提供关于尾部的信息。 可以独立于同步性来检查覆盖范围。
 * 价差/中间价/不平衡要求有同步的、双向的、不交叉的报价；锁定报价是有效的。 深度需求需要在其要求的侧边进行同步和适当的覆盖。 预期不可用率为
 * NaN，包括那些在活跃数字环境中无法完成的计算，例如无限精度小数除法的溢出情况。测量方法会保留调用者的精度，而不是发明一种替代的精度。无效的边/深度配置会导致明确失败。
 * </p>
 *
 * <p>
 * 该线程限定的构建器接受绝对数量，将零删除一个级别。 在提交之前，会先验证双方的正确性。
 * 只有完整的存储侧才能接受非空量的增量批次；使用替换来为新的部分前缀或更改的完整性做准备。 源适配器具有缓冲、连续性、旧消息拒绝以及序列/校验和算法功能。
 * 在无效化之后，需要更换相关组件，才能继续进行后续更新。 当观察到或验证的连续性变得明确时，会记录其可用性；重建操作不会刷新该记录。
 * 事件时间和不透明的源序列可能缺失，但源时钟的偏差被保留。 不可变的快照可以安全地保留和分享，并且可以 Java 序列化；它们不定义持久化的市场数据线格式。
 * 构建/更新标准化排序复制级别；调用者选择快照采样和保留。该基础架构不提供任何交易所客户端或历史适配器。
 * </p>
 */
package org.ta4j.core;
