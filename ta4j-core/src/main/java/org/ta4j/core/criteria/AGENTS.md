# org.ta4j.core.criteria 开发指南

- 实现 `AnalysisCriterion#calculate(BarSeries, TradingRecord)` 时，如果逻辑简单，优先调用 `calculate(BarSeries, Position)` 计算每个已平仓头寸的结果。
- 如果委托计算会导致实现复杂或效率低下，可以保留专用实现。其他情况下应复用单个持仓的计算逻辑，避免结果不一致。
