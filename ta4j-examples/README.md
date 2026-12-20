# ta4j-examples

`ta4j-examples` 是 `ta4j-core` 的配套示例模块。通过循序渐进的示例，Java 开发者可以从第一次运行策略开始，逐步学习如何构建可靠的交易执行流程。

## 环境要求

- JDK 25 或更高版本
- Maven 3.9 或更高版本
- 从同时包含 `ta4j-core` 和 `ta4j-examples` 的仓库根目录构建

## 运行示例

在仓库根目录运行下列命令。先安装依赖模块，让示例能从本地 Maven 仓库解析 `ta4j-core`，再只在 `ta4j-examples` 中运行示例。若直接对所有依赖模块执行同一目标，上游模块也会运行该目标，而 `ta4j-core` 没有主类。

```bash
mvn -pl ta4j-examples -am install -DskipTests \
  && mvn -pl ta4j-examples exec:java -Dexec.mainClass=ta4jexamples.Quickstart
```

首次克隆仓库后必须先完成安装，否则 `exec:java` 无法从本地仓库解析 ta4j-core 快照版。可将 `ta4jexamples.Quickstart` 替换为下文列出的其他示例类。

## 确认示例已成功运行

继续学习前，可以对照以下预期输出检查运行结果。

- `ta4jexamples.Quickstart` 依次输出执行阶段、交易指标和收益指标。
- `ta4jexamples.backtesting.TradingRecordParityBacktest` 记录不同成交模型的比较结果，并报告一致性检查通过。
- `ta4jexamples.backtesting.TradeFillRecordingExample` 对比逐笔处理和分组处理成交记录的方式，输出批次匹配结果。
- `ta4jexamples.backtesting.OrderBookBacktest` 展示仅使用当时可用的二级订单簿数据产生的开仓信号、数据缺口处不可用的观测值，以及按后续 K 线开盘价完成开平仓的交易。
- `ta4jexamples.rules.OrderBookEvaluatedExample` 记录不可变的流动性决策、普通规则与扩展规则的两种组合顺序，以及按下一根 K 线开盘价成交的一轮开平仓。
- `ta4jexamples.portfolio.StaticPortfolioBacktest` 对比买入并持有与按月再平衡，记录每次再平衡的换手率及成本，并核对分析指标计算的净收益率与结果中的总收益率是否一致。
- `ta4jexamples.portfolio.PortfolioCorrelationAnalysis` 输出匿名样本资产池的价格、简单收益率和对数收益率相关矩阵，以及完全链接聚类结果。
- `ta4jexamples.portfolio.DiversifiedPortfolioAnalysis` 输出使用调整后数据生成的相关性图表、资产配置对比、HTML 和 CSV 表格，还可选择输出外部 AI 的响应。

如果没有弹出图表窗口，当前环境可能不支持图形界面。可改为将图表保存到文件，或在支持图形界面的机器上运行。

## 学习路线

### 1) 第一个策略与绩效指标

- `ta4jexamples.Quickstart`
- `ta4jexamples.analysis.StrategyAnalysis`

### 2) 行情数据接入和标准化

- `ta4jexamples.backtesting.YahooFinanceBacktest`
- `ta4jexamples.backtesting.CoinbaseBacktest`
- `ta4jexamples.datasources.YahooFinanceHttpBarSeriesDataSource`
- `ta4jexamples.datasources.CoinbaseHttpBarSeriesDataSource`

### 3) 成交规则与绩效

- `ta4jexamples.backtesting.TradingRecordParityBacktest`
- `ta4jexamples.backtesting.TradeFillRecordingExample`
- [`ta4jexamples.backtesting.OrderBookBacktest`](src/main/java/ta4jexamples/backtesting/OrderBookBacktest.java)：冻结的L2 历史数据、价差/失衡阈值、准备状态以及价格过滤器
- [`ta4jexamples.rules.OrderBookEvaluatedExample`](src/main/java/ta4jexamples/rules/OrderBookEvaluatedExample.java): 捕获一个L2 观测数据以供检查和通过 `AbstractEvaluatedRule`进行布尔强制转换。
- `ta4jexamples.backtesting.SimpleMovingAverageRangeBacktest`
- `ta4jexamples.research.RelationshipObjectiveSearchExample`
- `ta4jexamples.backtesting.BacktestPerformanceTuningHarness`

离线订单簿示例选择了每根 K 线结束时的最新观测数据，且数据时效最长不超过五秒。 相同的可用时间使用最后的输入观测值；减少的时间则被拒绝。 一个未同步的快照仍然被选中，导致准备状态失效，并且测量值变为 NaN，永远不会回落到更旧的、健康的书籍版本。 在编写普通规则时，保持准备状态在否定之外。 历史记录是不可更改的，并且是采样自调用方的；存储规模与保留的时间、保存的深度有关。 外部历史 JSON/表达式重建不受支持，因为仅有一根 K 线序列无法提供书籍数据集。

`OrderBookBacktest`采用零成本的次日开盘 K 线成交方式，不采用最佳报价。
不模拟书籍浏览、队列位置、部分成交或延迟。

该评估规则变体将书籍、价差、不平衡、准备状态和包容性阈值整合到一个不可更改的结果中。检查 `evaluate(index, record)`并将该结果传递给 `toBoolean(result)`，无需重新阅读原始资料。后续的 `isSatisfied`调用是一个新的评估，而不是对之前评估结果的缓存。
缺失、陈旧、间隙、交叉以及深度不足的观测结果会导致错误结论；
在零阈值下，锁定报价和平衡深度仍然有效。这些是流动性指标，而非校准后的置信概率。这两个操作命令遵循传统规则，并可以直接传递给 `BaseStrategy`。
该示例使用了与普通版本相同的 K 线成交限制和外部历史数据序列化边界。

运行固定吞吐量矩阵并编写 `matrix_performance.json`：

```bash
mvn -pl ta4j-examples exec:java \
  -Dexec.mainClass=ta4jexamples.backtesting.BacktestPerformanceTuningHarness \
  -Dexec.args="--throughputControl --throughputOutputDir .agents/benchmarks/backtest-throughput/current --matrixStrategyCounts 250,500,1000 --matrixBarCounts 500,1000 --matrixMaxBarCountHints 0 --executionMode topK --topK 10 --parallelism 1"
```

比较同一主机/规格/数据集上的两个参考数据：

```bash
scripts/benchmark-backtest-throughput.sh HEAD^ HEAD
```

两个引用都必须包含吞吐量控制支持；在 harness 和优化提交完成后，使用 `HEAD^` 而不是 `HEAD`。JSON 产物包括哈希化的 `hostId` 以及 JVM/OS 元数据，因此可以在不暴露原始机器主机名的情况下共享报告。

### 4) 投资组合模拟

- `ta4jexamples.portfolio.StaticPortfolioBacktest`: `PortfolioSeries` -> `PortfolioAllocation` -> `PortfolioSeriesManager.run(...)`，包括现金仓位、按日历周期再平衡，以及将权益曲线输入到现有的分析指标中
- `ta4jexamples.portfolio.PortfolioCorrelationAnalysis`
- `ta4jexamples.portfolio.DiversifiedPortfolioAnalysis`

生成完整的年度报告：

```bash
./mvnw -pl ta4j-examples -am compile
./mvnw -pl ta4j-examples exec:java \
  -Dexec.mainClass=ta4jexamples.portfolio.DiversifiedPortfolioAnalysis
```

默认输出目录为 `ta4j-examples/target/portfolio-analysis`。若要在 HTML 报告中安全嵌入来自外部模型的响应，请使用 `-Dexec.args="--ai-analysis=/path/to/response.md"`重新运行。

### 5) 实盘交易流程

- `ta4jexamples.bots.TradingBotOnMovingBarSeries`
- `ta4jexamples.backtesting.TradeFillRecordingExample`

### 6) 绘图与诊断

- `ta4jexamples.indicators.IndicatorsToChart`
- `ta4jexamples.indicators.CandlestickChart`
- `ta4jexamples.analysis.CashFlowToChart`

### 7) 预测建模与校准

- `ta4jexamples.analysis.forecast.RollingConformalForecastExample`
- `ta4jexamples.analysis.forecast.KinematicKalmanForecastExample`
- `ta4jexamples.analysis.forecast.AdaptiveKalmanNoiseExample`
- `ta4jexamples.analysis.forecast.CorrentropyKalmanExample`

运行固定的 BTC 每日类比和滚动一致性的演练：

```bash
./mvnw -pl ta4j-examples -am install \
  && ./mvnw -pl ta4j-examples exec:java \
  -Dexec.mainClass=ta4jexamples.analysis.forecast.RollingConformalForecastExample
```

运行标准化的标普 500 指数每周运动卡尔曼滤波算法：

```bash
./mvnw -pl ta4j-examples -am install \
  && ./mvnw -pl ta4j-examples exec:java \
  -Dexec.mainClass=ta4jexamples.analysis.forecast.KinematicKalmanForecastExample
```

该示例将基于 ATR 的进程方差分析与逆 CHOP 测量方差机制相结合，在一个、四个和十三周预测中共享一个缓存状态，并对四个周的时间间隔进行滚动式符合性校准。所包含的 Yahoo Finance 快照截至 2026 年 7 月 30 日；其最终的 7 月 27 日每周汇总数据是一个部分完成的数据。

运行自适应 ATR/相对价值卡尔曼噪声比较算法：

```bash
./mvnw -pl ta4j-examples -am install \
  && ./mvnw -pl ta4j-examples exec:java \
  -Dexec.mainClass=ta4jexamples.analysis.forecast.AdaptiveKalmanNoiseExample
```

这个自愿参与的交易策略将固定噪声、ATR 平方以及 ATR/相对量模型与最近收盘价的基线进行比较，这些基线基于相同的单步预测模型。
添加 `-Dexec.args="--lag-noise"`以使用之前的动态噪声。它排除了快照中未完成的最后一周的数据，并且不适用于参数调整或自动校准。[adaptive Kalman noise walkthrough](adaptive-kalman-noise.md)解释了单位、预热、缺失值与零值、裁剪以及评估等方面的问题。

在相同的固定不变的标普 500 周度序列上，运行强大的相关性卡尔曼滤波算法：

```bash
./mvnw -pl ta4j-examples -am install \
  && ./mvnw -pl ta4j-examples exec:java \
  -Dexec.mainClass=ta4jexamples.analysis.forecast.CorrentropyKalmanExample
```

这个例子从 ATR 中推导出平方价格Q/R 差异，并使用相关性卡尔曼滤波器（无量纲核带宽）平滑收盘价，同时在持续波动期间，在隔离的窗口中记录稳健估计值、残差和测量权重，并使用 `(1 - measurement weight) * residual`作为拒绝残差的证据，而不激活任何交易策略。

每个动态源/Q/R 值都通过序列 `NumFactory`进行了归一化处理，这使得在转换过程有限的情况下，输入值能够返回不同的 `Num`实现方式。剩余视图可以接受那些显示基础序列或其只读视图的源指标。
有限的极端端点创新在减去之前就已经被抹去，因此 `DoubleNum`的范围限制不会将可表示的稳健更新转化为 `NaN.NaN`。

### 8) 逐根 K 线回放艾略特波浪研究

`ElliottReplayInspector`在每根 K 线中重现了研究运行（`ta4j-core/README.md`，即“艾略特波型研究”）所发现的规律。 它只读取运行目录：不会重新计算波数、获取数据或将数据写入运行目录中，并且会拒绝那些数据集、运行版本、指纹、源摘要或空块/成员坐标与 `run.json`不同的跟踪。 追踪索引、标题和选定成员的坐标，以及保留的价格 K 线行计数必须精确到 32 位整数：分数或超出范围的 JSON 数字在转换前会被拒绝，绝不会被包装到另一根 K 线或成员中。 包含未知拓扑状态、替代结果以及嵌套规则证据的状态，将在包含它们的追踪行中被拒绝，而不是作为记录的证据呈现。
所需的流身份标签和截至时间标记必须不为空，包括那些不在所请求家族中的记录；它们不能从证据中悄然消失。
内核语法范围需要拓扑记录，而结构替代范围需要替代记录；更改类型无法绕过拓扑验证检查。
每个已列出的记录还必须与数据集的 `traceSha256`地图中的条目在查看器打开之前匹配。重写的状态、标签集或观察流，包括在一个未选中的家族中移除的记录以及修复的页脚，并不是记录的包。重新生成较旧的未绑定运行，而不是重新播放不同的支持。
候选键必须匹配记录的语法、方向和有序的枢轴位置；每个版本必须将该键与其确切的排序规则证据绑定。
编辑或外来的身份信息会被排除，并标记为痕迹线和候选字段。
排序后的候选规则 ID 必须完全匹配 `activeRules`，并且比较的家族必须与其模式中的排序规则 ID 在 `comparisons.csv`中匹配，包括选定家族之外的真实和选定-空成员流。`COMPLETE`中有一个具有相同方向的候选。
`AMBIGUOUS`有 2 到 64 个候选者，且方向为空。 所有其他拓扑状态都没有候选者；只有 `FORMING`具有方向性。 支持的语法放置大小、与语法/方向特定的起源类型以及每条腿的严格价格移动，以非负索引和有限价格排列的轮流交替的枢轴点，严格排序的可见枢轴点以及交替的确认邻居，确认时间不早于其枢轴点索引（不是单调序列），以及在选择重放家族之前还会检查 `[0, 1]`中的空值或 PASS 分数。 在每个完整的部分/模式/语法/检测器/分区范围内，截至指数必须唯一，并且即使在未选择的流上也必须严格递增；不同的范围可以交错存在。
比较键必须唯一，并且与行字段中的生产者七部分标识相等，因此重复或重新标记的行无法改变选择语义。
在选择之前，完整的密钥清单必须与记录的配方、完成的数据集、检测器范围、分区、规则模式、指标以及 `run.json`中的空块相匹配。
每一行还必须与其资产、语法、有序的活跃规则、政策和要求的集成大小相匹配；缺失或虚构的家族无法作为部分比较。
这五个比率指标需要非负整数的支持，其分子不大于分母，并且它们的比值必须精确等于该比率（`0/0`不可用）。
这两个非费率指标没有分子或分母；未知的指标 ID 将被拒绝。
CSV 头标名称必须唯一，并且每一行必须恰好具有与头标名称相对应的单元格数量。
每个比较行都会保留生产者的完整 CSV 模式，并在选择之前验证空引用成员计数、有限有序的最近等级分位数、观测值减去中位数差异，以及 `(valid + 1)`经验等级构和其分位数界限。
空块、有效成员计数和观察结果决定了可用性；有效的小集合、平局、未定义的观察结果以及全未定义集合仍然被支持。
在没有引导式零值的情况下进行竞争性和鲁棒性控制时，空值引用计数、分位数、差异和等级单元格仍然为空。
跟踪标签数组是无重复的，必须描述记录的结果：
拓扑候选跨度、形成边界、无效性解释或无历史状态；结构 `3+3`和 `5+5`标签及结果必须与其捕获的枢轴窗口匹配。变化点标签仅绑定记录的结果，而不绑定新的关闭价格分类。其他方向必须为空，变化点基准枢轴窗口也为空。
每个拓扑记录都包含其解释和确切的形成边界，这些边界在 `-1`中位于 `FORMING`之外。形成的跨度必须是语法上有效的连续后缀，长度至少为 3，但少于完整语法中的枢轴计数，并且以最新的枢轴为终点，除非是即将被确认的后续记录。在不相交的完成之后，较短的有效后缀仍然有效。
候选位置必须与记录的 pivots 在索引、类型和精确的小数价格上匹配，不得跳过已确认的 pivots，并且保留的候选键必须唯一。
未来确认的转折点和候选点仍然可以检查，但会被从当前预测中排除，并显著标记为“泄漏”，而不是被悄悄重新分类。
报告中的畸形运行元数据也被记录为“人工产物”诊断信息，并附有修复和重建的指引，而不是以 Java 堆栈跟踪的形式被隐藏。

在打开选定的家族之前，replay 会从捕获的记录中重建其比较指标：完整、模糊且无匹配情况的占用率；个体和联合规则通过率；平均候选枢轴点确认延迟；或相邻标签集的 Jaccard 稳定性。 实际观测结果必须完全匹配，包括利率指标的分子和分母部分。 证据-分母计数所有具有规则的完整候选人；联合-分母则计数那些具有规则的候选人。 将每个完整候选者的转折点滞后时间平均化，然后再对候选者进行平均处理；同时，将相邻标签集交集与并集之间的稳定性进行平均化。
未定义的指标明确不可用，支持检查未成功完成。
选定的空成员仅报告其自身的贡献：它永远不会与真实的观测结果进行比较，也不会被作为未记录的空集合来呈现。

可复现的测试流程（使用合成数据，不涉及网络处理）：

```bash
./mvnw -q -pl ta4j-core test-compile exec:java "-Dexec.args=run smoke --out target/elliott-research/smoke --overwrite"
./mvnw -q -pl ta4j-core test-compile exec:java "-Dexec.args=inspect target/elliott-research/smoke '<key from comparisons.csv>'"
./mvnw -pl ta4j-examples -am install -DskipTests   # once, for exec:java
./mvnw -q -pl ta4j-examples exec:java \
  -Dexec.mainClass=ta4jexamples.charting.replay.ElliottReplayInspector \
  "-Dexec.args=target/elliott-research/smoke --key '<key>' --commands 'tnext;select 1;history;seek 40;export' --out target/elliott-replay"
```

`inspect`会打印出与之匹配的 `Replay:`命令，以便进行比较。因此，用于复现的关键就是那个你希望看到反例或规则不一致的例子。 当给定时，光标从 `--at`开始打开，否则从流中的第一个不明确的记录开始（或者在没有不明确的记录时，从第一个记录开始）； `next`/`prev` 按 K 线进行步进，`tnext`/`tprev` 跳转到下一个或上一个记录的状态变化（流的第一个记录是初始记录状态，而非变化），`seek <bar|instant>` 移动到最新记录处或之前，`select <candidate key|#>` 跟随一个候选值穿过 K 线，`history` 列出其记录的版本变化（当流的长度超过 5,000 个记录时，它会显示扫描历史开始的位置，而不是创造一个新的变化），`export` 写入 `frame-<bar>.json`、`frame-<bar>.txt`和 `frame-<bar>.jpg`。 按文件系统的方式解析 `--out` 中的符号链接和 `..`，解析结果不得指向运行目录及其子目录。 一个符号链接的帧文件会被拒绝，现有的文件或硬链接会被替换，但不会被就地覆盖；重放在写入任何内容之前会被拒绝。
`--interactive`开始一个提示（`help`列出命令）；`--display`在窗口中打开图表。

真实数据反例演练：运行冻结研究，并启用跟踪捕获功能（`run frozen-cf525 --trace real --out <dir>`;） 默认情况下，`frozen-cf525`不记录任何内容，而重放需要记录相关信息；`inspect <dir> '<key>'`用于记录其观测值位于其空区间之外的行；重放该关键内容时，使用打印命令；跳转到列出的反例条目的 `seek`；`select`是报告中的候选者；`export`作为证据。

这项冷冻研究重新播放了许多空成员磁带，而记录则完整地保留了每个时间段的可见枢轴历史，因此 `--trace real`是一个长时间的运行（预计比烟雾运行的时间要长得多），并且会生成很大的记录文件；预算和时间的安排也相应调整。只有上述合成烟雾的演练才是秒级级别的运行。

为了重新播放位于空引用带后面的重新采样空成员，使用 `run ... --trace selected-null-member --block <L> --member <M>`来捕获它（`L`必须是行的空块长度），并用 `--trace selected-null-member`进行重新播放。 只有 `h1`和 `h2`行与生产商的 `null`流相关（模式是 `h1`的语法，消融模式是 `h2`）；其他行则因解释而被拒绝。 显示的是成员自己记录的价格，而不是真实的价格序列。

Replay 在接受比较行之前会验证已完成的运行的 `comparisonsSha256`。如果缺少此元数据，或者 CSV 文件是从其他运行中被修改或复制的，则重新生成旧版本的数据包；仅匹配键无法将统计数据与记录的来源关联起来。

## 建议学习顺序

1. `ta4jexamples.Quickstart`
2. `ta4jexamples.backtesting.TradingRecordParityBacktest`
3. `ta4jexamples.backtesting.TradeFillRecordingExample`
4. `ta4jexamples.backtesting.SimpleMovingAverageRangeBacktest`
5. `ta4jexamples.portfolio.StaticPortfolioBacktest`
6. `ta4jexamples.portfolio.DiversifiedPortfolioAnalysis`
7. `ta4jexamples.backtesting.YahooFinanceBacktest`或 `ta4jexamples.backtesting.CoinbaseBacktest`
8. `ta4jexamples.bots.TradingBotOnMovingBarSeries`

## 配套指南

- Troubleshooting: https://ta4j.github.io/ta4j-wiki/Troubleshooting-Hub.html
- 回测真实性检查： https://ta4j.github.io/ta4j-wiki/Backtesting-Realism-Checklist.html
- 实盘运维手册： https://ta4j.github.io/ta4j-wiki/Live-Trading-Runbook.html
- Canonical end-to-end path: https://ta4j.github.io/ta4j-wiki/Canonical-User-Journey.html
- 示例预期输出特征： https://ta4j.github.io/ta4j-wiki/Examples-Expected-Outputs.html
- API 迁移兼容性对照表： https://ta4j.github.io/ta4j-wiki/Migration-and-Version-Compatibility.html
