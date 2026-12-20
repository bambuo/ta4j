# ta4jexamples.analysis 说明

- 本包中的分析演示课程应加载在 `ta4j-examples/src/main/resources`下提交的*骨化*的 OHLCV 数据集（避免在演示本身中进行实时 HTTP 调用）。
- 长期运行的分析/校准流程必须记录进度，并逐步保存主要成果。
- 在进行任何可移植性或二次检查之前，先写出主要数据集/工具的结果。
- 最终的汇总 JSON/包可能在之后添加，但不得作为唯一的持久化输出。
- 在添加新的分析演示时，首先需要在本地对数据集进行预处理：
  1. 通过 HTTP 数据源（对于加密货币示例，建议使用 `ta4jexamples.datasources.CoinbaseHttpBarSeriesDataSource`）获取所需的 OHLCV 数据，并启用响应缓存。
  2. 让数据源根据需要分页显示（Coinbase 的每次请求限制为 350 根 K 线图），并将缓存的 JSON 响应存储在 `ta4j-examples/temp/responses`目录下。
  3. 将分页的缓存文件合并成一个统一的 OHLCV JSON 文件（通过 K 线图开始时间去重，保持时间顺序）。
  4. 将合并文件重命名为符合资源命名规范的 `{Source}-{TICKER}-{INTERVAL}-{START}_{END}.json`（例如：`Coinbase-BTC-USD-PT1D-20230616_20231011.json`），并将其移动到 `ta4j-examples/src/main/resources`中。
     - 注意：缓存的响应文件名可能会使用`PT24H`表示每日K 线图；资源应使用`ta4jexamples.datasources.file.AbstractFileBarSeriesDataSource`所采用的`PT1D` / `PT4H` / `PT5M`格式。
  5. 更新演示类以从资源 JSON 中初始化其 `BarSeries`（通过 `ta4jexamples.datasources.JsonFileBarSeriesDataSource`）。
