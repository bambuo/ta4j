# BTC 宏观艾略特波浪演示指南

`ElliottWaveBtcMacroCycleDemo`现在是在统一核心艾略特引擎上用于报告 BTC 的封装工具。历史上的 BTC 宏观研究以及实时 BTC 预设不再依赖于特定的 demo-local 解释路径。

## 您可以运行的内容

- 历史真实性验证：
  - 使用固定的 BTC 日度数据集以及锁定的 BTC 锚点注册表
  - 将候选者档案与主要的宏观趋势进行对比评估。
  - 生成宏观周期 JSON 报告和回归图表。
- 日常预设的实时数据：
  - 仅使用您在运行时提供的 `BarSeries`
  - 仅根据所提供的窗口来推断当前周期的开始
  - 生成当前周期 JSON 摘要、情景展望 JSON，以及基础案例和四个替代图表

## 规范化的入口点。

- 通用规范演示：
  - `ElliottWaveMacroCycleDemo`
  - 拥有系列原生历史研究、实时预设以及共享图表/报告渲染流程。
- 稳定的 BTC 包装：
  - `ElliottWaveBtcMacroCycleDemo`
  - 固定用户和回归测试所需的 BTC 资源、默认文件名以及以 BTC 为标准的入口点。
- 校准和兼容性工具：
  - `ElliottWaveAnchorCalibrationHarness`
  - 包含真实目标评分、常规/目标校准的伪像，以及临时遗留的对比路径

重要的是，基于传统技术的研究已不再是一个一流的运行时演示。如果您需要比较传统技术与标准技术之间的差异，请使用相关工具，而不是将旧的基于传统技术的路径视为第二个生产引擎。

## 保持不变

- BTC 演示仍然显示相同的图表/报告格式。
- 实时预设仍然与现有的文件命名和报告流程保持兼容性。

## 选择运行入口

- 在您需要固定的骨化 BTC 数据集、锁定的 BTC 真实注册表以及稳定的 BTC 产物名称时，请使用 `ElliottWaveBtcMacroCycleDemo`。
- 当您已经拥有 `BarSeries`，并且希望进行规范的歷史研究或实时预设，而不需要特定于 BTC 的資源加载時，请使用 `ElliottWaveMacroCycleDemo`。
- 当您需要任何支持的日常金融工具的实时五观察快照包时，请使用 `ElliottWavePresetDemo live <Coinbase|YahooFinance> <ticker> PT1D <lookbackDays>`。
- 仅在您有意进行离线校准作业以进行基准测试或比较规范输出与已提交的 BTC 真实目标时，才使用 `ElliottWaveAnchorCalibrationHarness`；整个过程可能需要 8 小时以上。

## 发生了什么变化

- 历史上的锚点至锚点的拟合结果以及当前周期中的实时拟合结果，现在都源自相同的核心排序艾略特逻辑。
- BTC 的真相集合是核心引擎的回归护栏，而不是第二个“更智能的仅 BTC 引擎”。
- 首选的 BTC 答案不再是一个传统的本地结构路径。如果包装器仍然存在，它的作用是加载 BTC 资源、选择预验证的默认配置文件，并渲染输出。

## BTC 真实目标

BTC 锚定注册现在是一种校准资产，而不是运行时输入。它编码了被承诺的宏观真实目标，这是规范引擎必须学会仅通过价格来复现的内容。

- 早期参考段：
  - `2011-06-09` 顶部
  - `2011-11-18` 低点
  - 仅提供校准阶段的证据，而非实际运行时的结构信息。
- 接受的验证周期包括：
  - `2013-11-30`顶部，预期 `WAVE5`
  - `2015-08-19` 低，预期 `CORRECTIVE_C`
  - `2017-12-18`顶部，预期 `WAVE5`
  - `2018-12-16` 低，预期 `CORRECTIVE_C`
- 持有周期变化：
  - `2021-11-11`顶部，预期 `WAVE5`
  - `2022-11-22` 低，预期 `CORRECTIVE_C`

该算法将多个已确定的注册窗口与固定的 BTC 日数据集进行对比，然后将每个窗口边缘与已确定的极端值之间的距离转换为 `toleranceBefore`和 `toleranceAfter`。这样可以将匹配的窗口固定在确定的目标位置，而不是通过运行时启发式算法进行漂移。

## 运行时合约

- 运行历史数据的分解不得依赖于 BTC 锚点注册表。
- 实时周期分析不得依赖于 BTC 锚点注册表。
- `ElliottWaveMacroCycleDemo`是标准的运行时间控制器/视图界面。
- `ElliottWaveBtcMacroCycleDemo`可能仍然只是一个简单的 BTC 便捷工具，但它必须拥有独立的结构推理逻辑。
- `ElliottWavePresetDemo` 的每日实时运行通过 `ElliottWaveMacroCycleDemo` 进行传输；非每日实时运行则保留在通用指标套件的路径上。
- 该注册表仅适用于：
  - 离线校准
  - 离线回归
  - 保留样本评分
  - 调试和证据输出
- 如果运行时图表或报告需要锚点来确定结构，那么该路径仍然不是标准的引擎。

## 维护者备注

- 将 BTC 锚点注册表和固定的 BTC 数据集视为核心 Elliott 行为验证资产。
- 在更改艾略特等级、波段保留或当前周期拟合时，重新运行真实的 BTC 宏观回归，并进行比较：
  - 选定的配置文件/假设
  - 接受的历史周期/阶段
  - 当前波动
  - 阶段和结构无效性输出
- 历史真实性验证的回答是：“核心概念是否仍然能够解释锁定 BTC 周期的转变？”
- 实时运行分析会回答：“当前提供的 K 线数据，统一核心引擎会从中推断出什么？”
- 在验证更改时，请优先选择以下操作模式：
  - `--targeted` 用于快速检查 BTC 窗口
  - `routine` 用于默认的完整历史 BTC 合理性评估路径
  - `--exhaustive`仅在你明确需要更广泛的搜索和可移植性扫描时才会被使用。

## 发布验证

在调整那些影响典型宏观周期流动性的因素之前，先重新运行专注的 BTC 回归切片和全面的构建过程：

```bash
./mvnw -q -pl ta4j-examples -am -Dsurefire.failIfNoSpecifiedTests=false \
  -Dtest=ElliottWaveBtcMacroCycleDemoTest,ElliottWaveMacroCycleTruthTargetScoringTest,ElliottWaveMacroCycleDetectorTest,ElliottWavePresetDemoTest \
  test

scripts/run-full-build-quiet.sh
```

这个专注的切片证明了目标恢复的真实性、规范的历史/实时重用，以及图表/报告的持久性。安静的全屏构建就是生产门。
