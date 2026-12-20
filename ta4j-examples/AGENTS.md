# ta4j-examples 说明

- 在这个模块中，基于 GUI 的测试（`CandlestickChartTest`、`IndicatorsToChartTest`、`BuyAndSellSignalsToChartTest`、`CashFlowToChartTest`）需要X11 显示。在无头运行的环境中，这些测试会抛出 `HeadlessException`错误。
- 在单元测试中，不要直接操作 Swing/AWT 组件，而是使用 `Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Headless environment");`来短接无头环境（根据需要添加 `org.junit.jupiter.api.Assumptions`导入），而不是依赖于条件注释。
- 当您仅需要在无头环境中验证 `ta4j-core`的变更时，建议在开发期间运行 `scripts/run-full-build-quiet.sh -pl ta4j-core`以处理过滤后的日志，然后在交付变更之前重新运行完整的安静构建（不带 `-pl`标志）。
- 如果您必须执行图表测试，请在工作站上运行这些测试，并启用图形用户界面支持，或者配置虚拟帧缓冲器（例如，`xvfb-run`）。
- 图表测试通过 `ChartingTestFixtures`进行共享，并依赖于 `org.ta4j.core.mocks.*`；在生成序列或 OHLC 数据集时，优先使用这些辅助工具，而非临时的构建工具。
- 建议采用显式导入方式来处理图表依赖项（例如 `org.jfree.*`、Swing），而不是在代码内重复完全限定的名称；这样在快速迭代时，样本代码会更易于阅读。
- 图表代码被划分为几个子包：`charting.builder`（构建器/计划）、`charting.workflow`（外观层）、`charting.compose`（工厂/渲染器）、`charting.display`、`charting.storage`和 `charting.renderer`。建议将新的类也按照类似的方式分组，而不是在根目录下创建更多文件。
- 基准测试被标记为 `benchmark`，并且不会包含在默认构建中；需要通过 `-Dgroups=benchmark -Dta4j.excludedTestTags=`来显式运行这些测试。这些被标记的方法与回归测试一起存在，因此默认情况下 CI 运行速度仍然保持较快。
- 在进行示例测试时，需要注意整个构建过程中的时间限制：如果某个测试已经执行了完整的策略排列矩阵或数据集扫描操作，那么应在附近的测试中使用具有代表性的边界案例，而不是重复执行整个矩阵。
- 在测试类中重用不可变的示例配置项时，仅当测试只是读取它们时才使用；除非变异隔离是断言的一部分，否则避免在每次测试的设置中重新构建相同的 K 线历史记录。
- 示例类应展示实际的使用流程，以及如何在实践中推理 API 的功能；不要将示例转化为充满断言的测试环境。
- 将结果一致性检查、行为断言以及详细的正确性验证纳入单元测试中；示例内容应侧重于操作指南、日志记录以及面向用户的用法模式。
- 在示例中，当某个分析指标已经明确表达了指标的含义时，优先选择现有的 `AnalysisCriterion`实现方式，而非手动计算的收益或绩效指标。
- 当已经存在一个 `BarSeries`时，应该从 `series.numFactory()`派生出 `NumFactory`，而不是创建一个独立的 `DoubleNumFactory`实例。
- 如果提取私有辅助方法会让读者为一两行代码来回跳转，请在示例中直接内联这段逻辑。
