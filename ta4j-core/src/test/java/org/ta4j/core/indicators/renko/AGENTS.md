# 代理的 Renko 指标测试指令

请关注 `ta4j-core/src/test/java/AGENTS.md`和 `.../indicators/AGENTS.md`；此文件添加了关于 Renko 的特定预期。

- 将 `AbstractIndicatorTest<BarSeries, Num>`扩展为能够针对 `DoubleNum`和 `DecimalNum`进行情景测试。
- 测试类名称中的镜像生产类名称需保持一致。
- 使用 `MockBarSeriesBuilder`与确定性收盘价数据。
- 同时实现触发和重置功能（例如，由反转驱动的红砖重置）。
