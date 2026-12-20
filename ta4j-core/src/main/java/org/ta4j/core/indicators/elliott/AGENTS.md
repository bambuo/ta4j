# 艾略特指标的使用规范

- 在从指标计算中输出多个相关值时，优先使用轻量级的记录（例如 `ElliottRatio`、`ElliottChannel`、`ElliottConfidence`、`ElliottScenario`）。

- 保持新指标对稀疏波动输出的适应性：当可用的波动不足时，返回由 `NaN`支持的记录，并将比率/通道类型标记为 `NONE`，而不是放弃处理。

- 在绘制价格通道时，会重新使用最近的两个最高点和最低点，并依靠 `NumFactory`系列数据进行斜率计算，以避免工厂精度误差。

- 公开辅助方法（如 `ElliottRatioIndicator#isNearLevel`和 `ElliottConfluenceIndicator#isConfluent`），以便测试和下游规则能够在不重复计算的情况下查询中间状态。

- 保持艾略特相位逻辑纯净，并以元数据驱动：建议使用 `ElliottSwingMetadata`来分割波段窗口，使用 `ElliottFibonacciValidator`来进行比率检查，这样递归指标就不会产生副作用。

- 在信号无效时，优先使用能够重用现有验证器的布尔指标（例如参见 `ElliottInvalidationIndicator`）。

## 基于情景的分析

- 当需要多种可能的波浪解释时，使用 `ElliottScenarioIndicator`。它返回一个 `ElliottScenarioSet`，其中包含具有置信度得分的排名后的选项。

- `ElliottConfidenceScorer`通过五个加权因素来计算置信度：斐波那契接近度（35%）、时间比例（20%）、交替质量（15%）、通道遵守度（15%）以及结构完整性（15%）。可以自定义权重。

- 使用 `ElliottScenarioGenerator`通过探索不同的起始点、模式类型（冲动型与修正型）以及程度变化来生成不同的情景。它能够自动剔除置信度较低的情景（默认阈值 0.15）。

- 通过 `ElliottWaveFacade#scenarios()`、`#primaryScenario(int)`、`#alternativeScenarios(int)`、`#confidenceForPhase(int, ElliottPhase)`和 `#scenarioConsensus(int)`实现访问场景方法。

- 在无效化级别方面，当您需要实际的价格级别时，优先选择 `ElliottInvalidationLevelIndicator`而非布尔值 `ElliottInvalidationIndicator`。有三种模式可供选择：PRIMARY（从最高级别场景开始）、CONSERVATIVE（在高置信度场景下保持最紧密的范围）、AGGRESSIVE（在所有场景下保持最宽的范围）。

- 使用 `ElliottProjectionIndicator`来设定基于斐波那契原理的价格目标，这些目标源自主要情景。调用 `#allTargets(int)`以获取多个目标水平。

- `ElliottScenarioComparator`工具提供了比较场景的方法：`divergenceScore()`、`sharedInvalidation()`、`consensusPhase()`、`hasDirectionalConsensus()`和 `commonTargetRange()`。
