# 代理们关于成交量指标的测试指南

请遵循 `ta4j-core/src/test/java/AGENTS.md`和 `.../indicators/AGENTS.md`；此文件添加了成交量窗口的详细信息。

- 明确指定了基于练习的复位行为（例如 `getAnchorIndex` / `getWindowStartIndex`）。
- 在数值比较中使用 `assertNumEquals`，在布尔值/断言中使用 AssertJ 和 `isNaN()`。
