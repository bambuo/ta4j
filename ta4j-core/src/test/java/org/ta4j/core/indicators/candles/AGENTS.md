# 针对 K 线图指标的代理程序说明

请关注 `ta4j-core/src/test/java/AGENTS.md`和 `.../indicators/AGENTS.md`；此文件增加了关于 K 线图模式的具体说明。

- 正在测试的反向类名称（`BullishMarubozuIndicator` -> `BullishMarubozuIndicatorTest`）。
- 偏好将 `AbstractIndicatorTest<BarSeries, Num>`延长，以同时执行 `DoubleNum`和 `DecimalNum`操作。
- 使用 `MockBarSeriesBuilder`或 `BaseBarSeriesBuilder`工具构建可确定性的 K 线图。
- 验证每个模式中的正、负和边界触发情景。
