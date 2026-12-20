# 代理的 indicator 测试说明

遵循 `ta4j-core/src/test/java/AGENTS.md`以获取全球政策；此文件添加了与指标相关的测试规则。

## 结构：

- 镜像生产命名（`MyIndicator` -> `MyIndicatorTest`）。
- 在所属的指标或外观测试类中保持序列化和反序列化功能的覆盖。不要为新的序列化功能添加指标汇总库存测试类。
- 建议延长 `AbstractIndicatorTest<BarSeries, Num>`，以便多个情景都能在 `DoubleNum`和 `DecimalNum`中运行。

## 数据和断言

- 使用 `MockBarSeriesBuilder`（当 OHLC 细节重要时，也使用 `barBuilder()`）。
- 在填充上游指标输出时使用 `MockIndicator`。
- 优先选择 AssertJ，并比较 `Num`与 `isEqualByComparingTo`的值。
- 不要跳过带有假设的 DecimalNum 路径；确保断言对两个工厂都有效。

## 覆盖预期

- 对于支持序列化的指标，需要同时通过 `IndicatorSerialization.fromDescriptor(series, indicator.toDescriptor())`的描述符往返测试和通过 `Indicator.fromJson(series, indicator.toJson())`的 JSON 往返测试来验证其性能。
- 对于那些往返测试，在重建后确认规范描述符的等价性，并将重建的指标输出与原始数据在代表性索引上进行比较。
- 测试了各种辅助方法以及数字输出。
- 包括缺失的/NaN 数据场景以及适用的平台边缘案例；确保它们返回 `NaN`结果，而不是抛出异常。
- 对于振荡器/参考序列的检查，需要嵌入来自权威计算器或参考资料的预期数组。
- 如果特定工厂的舍入方式有所不同，请为每个工厂保留独立的预期序列，而不是放宽断言。

## 不稳定 K 线合约测试

- 任何触及 `getCountOfUnstableBars()`的变化必须包含直接的不稳定计数断言。
- 在 `unstableBars - 1`（不稳定输出）和 `unstableBars`（稳定输出路径）处添加边界检查。
- 对于复合指标，从各个组成部分的图表中计算预期的不稳定计数，并断言其相等性。
- 至少包含一个回归案例，证明在查看历史记录/回溯逻辑时不需要预热的歷史数据。
