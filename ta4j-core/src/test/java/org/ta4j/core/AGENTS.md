# `org.ta4j.core`测试的代理指令

遵循 `ta4j-core/src/test/java/AGENTS.md`的全局测试政策；此文件增加了特定于包的指南。

- 建议使用 `CountDownLatch` / `AtomicBoolean`以及有界执行器来进行确定性并发测试。
- 在 `Future#get`中始终应用超时机制，以防止构建过程挂起。
- 当时间语义性不是测试的重点时，使用 `MockBarBuilderFactory`来创建轻量级的 K 线。
- 保留 `BarSeries`中的历史记录，并在最小尺寸下实现滚动前推功能，以仍能够测试边界条件；不要将生产规模的历史记录复制到相邻的单元测试中。
- 在测试方法之间重复使用不可修改的解析配置，例如 `XlsTestsUtils`，而不是重新解析相同的资源，并且将一种详尽的数值生成或排列扫描作为行为规范。
- 在 `getBarData()`上通过验证返回的列表不可修改，来断言快照语义。
- 对于常见的常量，优先使用 `NumFactory`的便捷方法（`zero()`、`one()`、`two()`等），而不是 `numOf(...)`。
