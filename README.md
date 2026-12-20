# ta4j  [![构建验证](https://github.com/ta4j/ta4j/actions/workflows/test.yml/badge.svg)](https://github.com/ta4j/ta4j/actions/workflows/test.yml) [![Discord](https://img.shields.io/discord/745552125769023488.svg?label=&logo=discord&logoColor=ffffff&color=7389D8&labelColor=6A7EC2)](https://discord.gg/HX9MbWZ) [![MIT 许可证](https://img.shields.io/badge/License-MIT-brightgreen.svg)](https://opensource.org/licenses/MIT) [![Release version](https://img.shields.io/github/v/release/ta4j/ta4j?display_name=tag&color=blue&label=Version)](https://github.com/ta4j/ta4j/releases/latest) ![JDK](https://img.shields.io/badge/JDK-25%2B-orange)

**Java 技术分析库**

[文档](https://ta4j.github.io/ta4j-wiki/) · [Javadoc](https://ta4j.github.io/ta4j/) · [示例](ta4j-examples/README.md) · [术语表](docs/术语表.md) · [Discord](https://discord.gg/HX9MbWZ)

ta4j 是一个开源 Java 库，用于技术分析和交易系统研究。你可以构建指标与规则，设定交易成本和成交条件，回测策略并分析结果，还可以在实盘应用中复用同一套策略逻辑。

[为什么选择 ta4j](#why-ta4j) · [安装](#install-in-seconds) · [快速入门](#quick-start-your-first-strategy) · [工作流](#the-core-workflow) · [示例](#real-world-examples) · [参与贡献](#contributing)

---

<a id="why-ta4j"></a>

## 为什么选择 ta4j？

ta4j 为行情数据、指标、规则、策略、回测、分析和实盘成交记录提供了可组合的强类型模型。你可以将它直接集成到 JVM 应用和工具中，无需 Python 桥接、独立服务或专用策略语言。

ta4j 的目标是让研究**可以复现**。它帮助你准确描述交易思路，在明确的假设下验证思路，并追溯结果的来源。行情数据和经纪商接入由你管理。ta4j 不保证收益。

<a id="features-at-a-glance"></a>

### 主要功能

| 功能 | 用途 |
| --- | --- |
| **行情序列** | `BarSeries` 支持普通、滑动窗口和并发场景，记录开盘价、最高价、最低价、收盘价和成交量（OHLCV） |
| **指标与形态** | 涵盖移动平均线、动量、波动率、成交量、K 线形态和市场结构等 |
| **策略组合** | 使用 `Indicator`、`Rule` 和 `Strategy` 的流式 API，无需专用语言 |
| **回测与研究** | 支持单策略回测、大规模候选策略评估、排名、参数研究和滚动前推验证 |
| **成交模拟** | 考虑交易成本、借贷成本、滑点、止损限价单成交、仓位管理、部分成交和批次匹配 |
| **分析与展示** | 提供风险与收益分析指标、图表工具和 JSON 序列化支持 |
| **预测** | 提供仅依赖当时可用数据的预测状态和投影 API，支持蒙特卡洛、类比法、卡尔曼滤波和保形预测 |
| **实盘集成** | 复用策略逻辑，由应用负责行情接入、订单路由、对账和故障恢复 |

<a id="install-in-seconds"></a>

## 安装

ta4j 需要 **Java 25+**。大多数应用只需引入 `ta4j-core`。

<!-- TA4J_VERSION_BLOCK:core:stable:begin -->

```xml
<dependency>
  <groupId>org.ta4j</groupId>
  <artifactId>ta4j-core</artifactId>
  <version>0.31.1</version>
</dependency>
```

<!-- TA4J_VERSION_BLOCK:core:stable:end -->

`ta4j-examples` 提供可运行的示例、示例数据源和绘图流程，便于学习或移植到自己的项目中。`ta4j-core` 不依赖此模块。

<details>
<summary>快照版本和 ta4j-examples 依赖</summary>

快照版本通过 Sonatype Central 快照仓库发布。

<!-- TA4J_VERSION_BLOCK:core:snapshot:begin -->

```xml
<repository>
  <id>central-portal-snapshots</id>
  <url>https://central.sonatype.com/repository/maven-snapshots/</url>
  <releases><enabled>false</enabled></releases>
  <snapshots><enabled>true</enabled></snapshots>
</repository>

<dependency>
  <groupId>org.ta4j</groupId>
  <artifactId>ta4j-core</artifactId>
  <version>0.31.2-SNAPSHOT</version>
</dependency>
```

<!-- TA4J_VERSION_BLOCK:core:snapshot:end -->

示例模块的稳定版依赖

<!-- TA4J_VERSION_BLOCK:examples:stable:begin -->

```xml
<dependency>
  <groupId>org.ta4j</groupId>
  <artifactId>ta4j-examples</artifactId>
  <version>0.31.1</version>
</dependency>
```

<!-- TA4J_VERSION_BLOCK:examples:stable:end -->

示例模块的快照版依赖

<!-- TA4J_VERSION_BLOCK:examples:snapshot:begin -->

```xml
<dependency>
  <groupId>org.ta4j</groupId>
  <artifactId>ta4j-examples</artifactId>
  <version>0.31.2-SNAPSHOT</version>
</dependency>
```

<!-- TA4J_VERSION_BLOCK:examples:snapshot:end -->

</details>

<a id="quick-start-your-first-strategy"></a>

## 快速入门：编写第一个策略

<a id="run-the-included-example"></a>

### 运行内置示例

```bash
git clone https://github.com/ta4j/ta4j.git
cd ta4j

# 首先构建所有模块，然后运行默认的 Quickstart 示例。
./mvnw -DskipTests install
./mvnw -pl ta4j-examples exec:java
```

在 Windows 上请将 `./mvnw` 换成 `mvnw.cmd`。示例会加载内置的比特币行情数据，评估策略并输出绩效指标。如果有图形环境，还会显示图表。

指定其他主类即可运行相应示例。

```bash
./mvnw -pl ta4j-examples exec:java -Dexec.mainClass=ta4jexamples.backtesting.TradingRecordParityBacktest
```

<a id="use-the-core-api"></a>

### 使用核心 API

核心对象之间的关系如下。

> `BarSeries` → `Indicator` → `Rule` → `Strategy` → `TradingRecord`

```java
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseStrategy;
import org.ta4j.core.Rule;
import org.ta4j.core.Strategy;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.backtest.BarSeriesManager;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.rules.CrossedDownIndicatorRule;
import org.ta4j.core.rules.CrossedUpIndicatorRule;

BarSeries series = ...; // 加载 OHLCV 格式的 K 线数据。

ClosePriceIndicator close = new ClosePriceIndicator(series);
EMAIndicator fastEma = new EMAIndicator(close, 12);
EMAIndicator slowEma = new EMAIndicator(close, 26);

Rule entry = new CrossedUpIndicatorRule(fastEma, slowEma);
Rule exit = new CrossedDownIndicatorRule(fastEma, slowEma);
Strategy strategy = new BaseStrategy("EMA crossover", entry, exit);

TradingRecord record = new BarSeriesManager(series).run(strategy);
System.out.printf("Positions: %d%n", record.getPositionCount());
```

可直接运行的 [`Quickstart`](ta4j-examples/src/main/java/ta4jexamples/Quickstart.java) 在上述流程中加入了数据加载、绩效分析和绘图。

<a id="the-core-workflow"></a>

## 核心工作流

典型的 ta4j 应用按以下顺序运行。

> 行情数据 → `BarSeries` → 指标 → 规则 → 策略 → 回测或实盘评估 → 绩效指标与图表

<a id="sourcing-market-data"></a>

### 获取行情数据

`ta4j-core` 可接入任何 OHLCV 数据源。`ta4j-examples` 模块提供了统一的 `BarSeriesDataSource` 模型和以下可直接使用的加载器。

- [Yahoo Finance](ta4j-examples/src/main/java/ta4jexamples/datasources/YahooFinanceHttpBarSeriesDataSource.java) 提供股票、ETF 和加密货币行情
- [Coinbase](ta4j-examples/src/main/java/ta4jexamples/datasources/CoinbaseHttpBarSeriesDataSource.java) 提供加密货币交易对行情
- [CSV](ta4j-examples/src/main/java/ta4jexamples/datasources/CsvFileBarSeriesDataSource.java)、[JSON](ta4j-examples/src/main/java/ta4jexamples/datasources/JsonFileBarSeriesDataSource.java) 和逐笔成交数据 [Bitstamp CSV](ta4j-examples/src/main/java/ta4jexamples/datasources/BitStampCsvTradesFileBarSeriesDataSource.java)

在生产环境中，需要把来自经纪商、交易所、数据库、REST API 或 WebSocket 的数据转换为 K 线，并明确数据标准化、缺口处理和公司行为复权规则。

<a id="evaluate-performance-with-metrics"></a>

### 用绩效指标评估策略

在计算收益和风险之前，可以在回测中加入成本模型。

```java
TradingRecord record = new BarSeriesManager(
        series,
        new LinearTransactionCostModel(0.001),
        new LinearBorrowingCostModel(0.0001))
        .run(strategy);

Num netReturn = new NetReturnCriterion().calculate(series, record);
Num maximumDrawdown = new MaximumDrawdownCriterion().calculate(series, record);
```

如需模拟成交时点、滑点、止损限价单或部分成交，请使用 `TradeExecutionModel` 的相应实现。要批量评估独立的候选策略并排名，请使用 `BacktestExecutor`。[回测指南](https://ta4j.github.io/ta4j-wiki/Backtesting.html)和[回测真实性检查清单](https://ta4j.github.io/ta4j-wiki/Backtesting-Realism-Checklist.html)介绍了哪些假设最容易让看似出色的结果失去参考价值。

<a id="visualize-and-share-strategies"></a>

### 绘图与策略分享

`ta4j-examples` 基于 JFreeChart 提供绘图工具。

<!-- START_SNIPPET: ema-crossover -->
```java
// 简图只展示价格、指标和交易信号，不含副图
ChartWorkflow chartWorkflow = new ChartWorkflow();
JFreeChart chart = chartWorkflow.builder()
        .withTitle("EMA Crossover Strategy")
        .withSeries(series) // 价格 K 线
        .withIndicatorOverlay(fastEma) // 在价格图上叠加指标
        .withIndicatorOverlay(slowEma)
        .withTradingRecordOverlay(record) // 用箭头标记开仓和平仓点
        .toChart();
chartWorkflow.saveChartImage(chart, series, "ema-crossover-strategy", "output/charts"); // 保存为图片
```
<!-- END_SNIPPET: ema-crossover -->

![EMA crossover strategy chart](ta4j-examples/docs/img/ema-crossover-readme.jpg)

<details>
<summary>更多绘图示例</summary>

在独立副图中显示 RSI。

<!-- START_SNIPPET: rsi-strategy -->
```java
// 创建指标
ClosePriceIndicator close = new ClosePriceIndicator(series);
RSIIndicator rsi = new RSIIndicator(close, 14);

// RSI 下穿 30（超卖）时买入，
// 上穿 70（超买）时卖出。
Rule entry = new CrossedDownIndicatorRule(rsi, 30);
Rule exit = new CrossedUpIndicatorRule(rsi, 70);
Strategy strategy = new BaseStrategy("RSI Strategy", entry, exit);
TradingRecord record = new BarSeriesManager(series).run(strategy);

ChartWorkflow chartWorkflow = new ChartWorkflow();
JFreeChart chart = chartWorkflow.builder()
        .withTitle("RSI Strategy with Subchart")
        .withSeries(series) // 价格 K 线
        .withTradingRecordOverlay(record) // 标记开仓和平仓点
        .withSubChart(rsi) // 在独立副图中显示 RSI
        .toChart();
```
<!-- END_SNIPPET: rsi-strategy -->

![RSI strategy with subchart](ta4j-examples/docs/img/rsi-strategy-readme.jpg)

在策略图旁展示绩效指标。

<!-- START_SNIPPET: strategy-performance -->
```java
// 创建多条移动平均线
ClosePriceIndicator close = new ClosePriceIndicator(series);
SMAIndicator sma20 = new SMAIndicator(close, 20);
EMAIndicator ema12 = new EMAIndicator(close, 12);

// EMA 上穿 SMA 时买入，下穿 SMA 时卖出
Rule entry = new CrossedUpIndicatorRule(ema12, sma20);
Rule exit = new CrossedDownIndicatorRule(ema12, sma20);
Strategy strategy = new BaseStrategy("EMA/SMA Crossover", entry, exit);
TradingRecord record = new BarSeriesManager(series).run(strategy);

ChartWorkflow chartWorkflow = new ChartWorkflow();
JFreeChart chart = chartWorkflow.builder()
        .withTitle("Strategy Performance Analysis")
        .withSeries(series) // 价格 K 线
        .withIndicatorOverlay(sma20) // 在价格图上叠加 SMA
        .withIndicatorOverlay(ema12) // 在价格图上叠加 EMA
        .withTradingRecordOverlay(record) // 标记开仓和平仓点
        .withSubChart(new MaximumDrawdownCriterion(), record) // 在副图中显示绩效指标
        .toChart();
```
<!-- END_SNIPPET: strategy-performance -->

![Strategy performance analysis](ta4j-examples/docs/img/strategy-performance-readme.jpg)

叠加多个技术指标和绩效指标。

<!-- START_SNIPPET: advanced-strategy -->
```java
// 创建指标
ClosePriceIndicator close = new ClosePriceIndicator(series);
SMAIndicator sma50 = new SMAIndicator(close, 50);
EMAIndicator ema12 = new EMAIndicator(close, 12);
MACDIndicator macd = new MACDIndicator(close, 12, 26);
RSIIndicator rsi = new RSIIndicator(close, 14);

// EMA 上穿 SMA 且 RSI 大于 50 时买入，
// EMA 下穿 SMA 时卖出。
Rule entry = new CrossedUpIndicatorRule(ema12, sma50).and(new OverIndicatorRule(rsi, 50));
Rule exit = new CrossedDownIndicatorRule(ema12, sma50);
Strategy strategy = new BaseStrategy("Advanced Multi-Indicator Strategy", entry, exit);
TradingRecord record = new BarSeriesManager(series).run(strategy);

ChartWorkflow chartWorkflow = new ChartWorkflow();
JFreeChart chart = chartWorkflow.builder()
        .withTitle("Advanced Multi-Indicator Strategy")
        .withSeries(series) // 价格 K 线
        .withIndicatorOverlay(sma50) // 在价格图上叠加 SMA
        .withIndicatorOverlay(ema12) // 在价格图上叠加指标
        .withTradingRecordOverlay(record) // 标记开仓和平仓点
        .withSubChart(macd) // 在副图中显示 MACD
        .withSubChart(rsi) // 在副图中显示 RSI
        .withSubChart(new NetProfitLossCriterion(), record) // 净盈亏指标
        .toChart();
```
<!-- END_SNIPPET: advanced-strategy -->

![Advanced multi-indicator strategy](ta4j-examples/docs/img/advanced-strategy-readme.jpg)

布局、导出和时间轴选项请参阅[绘图指南](https://ta4j.github.io/ta4j-wiki/Charting.html)。

</details>

<a id="from-backtest-to-live-trading"></a>

### 从回测到实盘交易

同一个 `Strategy` 可以评估历史 K 线和实时更新的 K 线。订单管理由应用负责。接入实盘时需要完成以下工作。

- 明确选择在 K 线形成过程中评估，还是等到收盘后评估。
- 调用 `shouldEnter(index, tradingRecord)` 和 `shouldExit(index, tradingRecord)`。
- 记录经纪商确认的成交，并同步更新 `TradingRecord`。
- 防止重复下单，重启后核对状态，并处理拒单和部分成交。

建议先阅读[核心 API 选型指南](ta4j-core/README.md)、[实时 K 线与已收盘 K 线的评估差异](https://ta4j.github.io/ta4j-wiki/Live-Candle-vs-Closed-Candle-Evaluation.html)和[实盘交易操作手册](https://ta4j.github.io/ta4j-wiki/Live-Trading-Runbook.html)。

<a id="advanced-capabilities"></a>

## 高级功能

<a id="forecasting"></a>

### 预测

预测指标沿用常规的 `Indicator` 模型，输出固定预测期末的概率分布。在索引 `i` 处计算预测时，仅读取截至 `i` 的数据。这样就可以在事后与 `i + horizon` 处的实际值进行比较，避免使用未来信息。

```java
LogReturnIndicator returns = new LogReturnIndicator(series);
ReturnForecastStateIndicator<ReturnForecastState> state =
        new EwmaReturnForecastStateIndicator(returns);

ForecastProjectionIndicator fiveBarForecast =
        new MonteCarloPriceForecastIndicator(state, 5);

Indicator<Num> median = fiveBarForecast.median();
Indicator<Num> downside = fiveBarForecast.quantile(0.05);
```

如需复现结果，请固定随机种子并显式指定投影指标。示例模块提供了[滚动保形预测](ta4j-examples/src/main/java/ta4jexamples/analysis/forecast/RollingConformalForecastExample.java)和[运动学卡尔曼滤波](ta4j-examples/src/main/java/ta4jexamples/analysis/forecast/KinematicKalmanForecastExample.java)的完整示例。

<a id="strategy-and-component-serialization"></a>

### 策略与组件序列化

支持序列化的指标、规则和策略可用于持久化存储、共享以及与其他系统集成。

<details>
<summary>JSON 序列化示例</summary>

<!-- START_SNIPPET: serialize-indicator -->
```java
// 将 RSI 指标序列化为 JSON
ClosePriceIndicator close = new ClosePriceIndicator(series);
RSIIndicator rsi = new RSIIndicator(close, 14);
String rsiJson = rsi.toJson();
LOG.info("Output: {}", rsiJson);
// 输出：
// {"type":"RSIIndicator","parameters":{"barCount":14},"components":[{"type":"ClosePriceIndicator"}]}
```
<!-- END_SNIPPET: serialize-indicator -->

<!-- START_SNIPPET: serialize-rule -->
```java
// 将 AndRule 规则序列化为 JSON
Rule rule1 = new OverIndicatorRule(rsi, 50);
Rule rule2 = new UnderIndicatorRule(rsi, 80);
Rule andRule = new AndRule(rule1, rule2);
String ruleJson = ComponentSerialization.toJson(RuleSerialization.describe(andRule));
LOG.info("Output: {}", ruleJson);
// 输出：
// {"type":"AndRule","label":"AndRule","components":[{"type":"OverIndicatorRule","label":"OverIndicatorRule","components":[{"type":"RSIIndicator","parameters":{"barCount":14},"components":[{"type":"ClosePriceIndicator"}]}],"parameters":{"threshold":50.0}},{"type":"UnderIndicatorRule","label":"UnderIndicatorRule","components":[{"type":"RSIIndicator","parameters":{"barCount":14},"components":[{"type":"ClosePriceIndicator"}]}],"parameters":{"threshold":80.0}}]}
```
<!-- END_SNIPPET: serialize-rule -->

<!-- START_SNIPPET: serialize-strategy -->
```java
// 将 EMA 交叉策略序列化为 JSON
EMAIndicator fastEma = new EMAIndicator(close, 12);
EMAIndicator slowEma = new EMAIndicator(close, 26);
Rule entry = new CrossedUpIndicatorRule(fastEma, slowEma);
Rule exit = new CrossedDownIndicatorRule(fastEma, slowEma);
Strategy strategy = new BaseStrategy("EMA Crossover", entry, exit);
String strategyJson = strategy.toJson();
LOG.info("Output: {}", strategyJson);
// 输出： {"type":"BaseStrategy","label":"EMA
// Crossover","parameters":{"unstableBars":0},"rules":[{"type":"CrossedUpIndicatorRule","label":"entry","components":[{"type":"EMAIndicator","parameters":{"barCount":12},"components":[{"type":"ClosePriceIndicator"}]},{"type":"EMAIndicator","parameters":{"barCount":26},"components":[{"type":"ClosePriceIndicator"}]}]},{"type":"CrossedDownIndicatorRule","label":"exit","components":[{"type":"EMAIndicator","parameters":{"barCount":12},"components":[{"type":"ClosePriceIndicator"}]},{"type":"EMAIndicator","parameters":{"barCount":26},"components":[{"type":"ClosePriceIndicator"}]}]}]}
```
<!-- END_SNIPPET: serialize-strategy -->

使用 `Indicator.fromJson(series, json)` 和 `Strategy.fromJson(series, json)` 还原支持的组件。跨版本保存描述信息之前，请阅读[迁移与版本兼容性指南](https://ta4j.github.io/ta4j-wiki/Migration-and-Version-Compatibility.html)。

还原嵌套规则时，如果无法解析某个组件，可能需要排除相应的构造方法。
链接错误以及 `NullPointerException` 等运行时错误
不视为构造方法不匹配。

</details>

<a id="specialized-research-tools"></a>

### 专项研究工具

ta4j 还支持批量回测、固定目标权重的多资产组合回测、投资组合相关性聚类与最小方差配置、参数研究、仓位管理、仅依赖历史和当前数据的波段检测、滚动相关性、市场状态规则、K 线形态、艾略特波浪分析、LPPL 残差、逐笔交易流接入以及跟踪成交的实盘记录。

详细用法请参阅[示例索引](ta4j-examples/README.md)、[核心 API 指南](ta4j-core/README.md)、[Javadoc](https://ta4j.github.io/ta4j/) 和 [Wiki](https://ta4j.github.io/ta4j-wiki/)。

<a id="bounded-trading-records"></a>

### 限定分析范围的交易记录

为 `BaseTradingRecord` 指定起始或结束索引后，按持仓计算的分析指标只统计该范围内的持仓。起点前开仓的持仓不计入，终点后才平仓的持仓在终点仍视为未平仓。用 `TradingRecord.getContainedPositions(series)` 查看指标实际使用的已平仓头寸。对于未限定范围的记录，可结合 `AnalysisWindow` 和 `AnalysisContext` 选择其他纳入规则。

<a id="performance"></a>

### 性能

精度优先时可选择 `DecimalNum`，若能接受浮点误差且更看重吞吐量，可选择 `DoubleNum`。滑动序列可以限制保留的历史长度，指标值会被缓存，彼此独立的候选策略可以并行评估。

请在自己的工作负载下实测性能变化。可以借助 [`BacktestPerformanceTuningHarness`](ta4j-examples/src/main/java/ta4jexamples/backtesting/BacktestPerformanceTuningHarness.java)、[Num 指南](https://ta4j.github.io/ta4j-wiki/Num.html)和[性能评测指南](https://ta4j.github.io/ta4j-wiki/Performance-Characterization.html)进行可重复的比较。

<a id="optional-native-acceleration"></a>

### 可选的原生加速

`ta4j-acceleration` 是可选模块，版本与 `ta4j-core` 同步。它仅依赖 `ta4j-core`，通过核心模块的 `AccelerationRuntime.Provider` 服务接口为批量蒙特卡洛价格预测提供 CUDA、OpenCL 和 Metal 实现。包括独立的 [ta4j-cli](https://github.com/ta4j/ta4j-cli) 在内，任何 Java 应用都可以通过添加依赖引入该模块。

稳定版和快照版工作流只发布常规实现 JAR 及其标准附属构件。平台专用 JAR 需要从仓库根目录自行构建并安装。以 Apple 芯片为例：

```bash
./mvnw -pl ta4j-acceleration -am install -Pmetal-macos-aarch64
```

接下来，引入本地安装的平台专用构件。版本须与检出的 ta4j 和核心依赖一致。

```xml
<dependency>
    <groupId>org.ta4j</groupId>
    <artifactId>ta4j-acceleration</artifactId>
    <version>0.29.1-SNAPSHOT</version>
    <classifier>metal-macos-aarch64</classifier>
</dependency>
```

| 平台 | Maven 分类器 / 源码构建配置 |
| --- | --- |
| Apple 芯片 | `metal-macos-aarch64` |
| Linux 或 Windows x86-64 上的 CUDA | `cuda-linux-x86_64`、`cuda-windows-x86_64` |
| Linux 上的 OpenCL | `opencl-linux-x86_64`、`opencl-linux-aarch64` |

平台专用 JAR 包含实现类和匹配的原生库，不含 `ta4j-core` 及其依赖。未指定分类器的 JAR 仅包含实现类。请在安装命令中选择对应平台的配置。构建 CUDA 和 OpenCL 版本需安装相应工具链。执行 `package` 只会在 `ta4j-acceleration/target` 生成平台构件，其他应用通过 Maven 解析依赖前还需执行安装。

使用 JDK 25 或更高版本从类路径加载实现 JAR 时，请在启动 Java 时传入 `--enable-native-access=ALL-UNNAMED`，显式授权 JNI 访问。加速配置本身不会授予 JVM 原生访问权限。

**当前发布的实现均未通过自动卸载计算所需的性能验证。** 验证表中尚无工作负载与设备的实测数据。因此，即使分类器匹配且已设置近似计算容差，`-Dta4j.acceleration.enabled=auto` 仍使用 CPU 标量路径预测。若实现支持请求，但缺少该设备上的实测成本，则报告 `NOT_QUALIFIED`。实现不可用或不支持请求时，可能在更早的检查中被拒绝。可通过 `AccelerationRuntime.lastDiagnostic()` 查看原因。

默认采用精确计算。Metal 仅支持近似计算，必须显式设置 `-Dta4j.acceleration.approximateTolerance=<tolerance>` 并通过误差界检查。该选项只允许近似计算，不会启用自动选择。可将 `ta4j.acceleration.<metal|cuda|opencl>.library` 设为可信原生库的绝对路径，代替内置资源。内置库会解压到 `~/.ta4j/native` 并校验。若主目录只读，请用 `-Dta4j.acceleration.nativeDir=<absolute directory>` 指定其他目录。新目录仅允许所有者访问，其他用户可写的目录会被拒绝。实现会按 `-Dta4j.acceleration.maxDeviceBytes` 的限制分块处理请求，默认每块最多 512 MiB。

直接调用 `AccelerationRuntime.Provider.execute(...)` 可以验证原生内核，但会绕过自动成本选择与标量回退，调用方须自行处理失败。通过 SPI 直接运行 Metal 成功，只能证明该主机上的该内核能处理这项工作负载。它无法证明预测或回测已启用加速、性能有所提升，或 CUDA、OpenCL 和 Windows 已通过验证。要启用自动卸载，必须先记录匹配工作负载形状和设备系列的原生与标量实现冷启动及预热后耗时，再发布验证记录。

直接请求中的预测期、迭代次数和回溯期必须为 Java `int` 范围内的有限正整数，完整输出向量也必须能装入 Java 数组。实现会在原生初始化前拒绝格式错误或溢出的维度，避免静默截断、饱和处理或分配内存。若方差超出单精度输入表示范围而上溢或下溢，Metal 也会拒绝请求。

仅在未显式指定原生库时，CUDA 和 OpenCL 硬件验证测试才会跳过。显式路径必须指向可加载的现有文件，并通过原生探测和自检。初始化、ABI 或自检失败都会导致验证失败。

<a id="real-world-examples"></a>

## 实际应用示例

`ta4j-examples` 按照循序渐进的学习路线组织示例。

| 学习目标 | 推荐示例 |
| --- | --- |
| 第一个策略与绩效指标 | [`Quickstart`](ta4j-examples/src/main/java/ta4jexamples/Quickstart.java), [`StrategyAnalysis`](ta4j-examples/src/main/java/ta4jexamples/analysis/StrategyAnalysis.java) |
| 获取行情数据 | [`YahooFinanceBacktest`](ta4j-examples/src/main/java/ta4jexamples/backtesting/YahooFinanceBacktest.java), [`CoinbaseBacktest`](ta4j-examples/src/main/java/ta4jexamples/backtesting/CoinbaseBacktest.java) |
| 成交规则 | [`TradingRecordParityBacktest`](ta4j-examples/src/main/java/ta4jexamples/backtesting/TradingRecordParityBacktest.java), [`TradeFillRecordingExample`](ta4j-examples/src/main/java/ta4jexamples/backtesting/TradeFillRecordingExample.java) |
| 多资产投资组合 | [`StaticPortfolioBacktest`](ta4j-examples/src/main/java/ta4jexamples/portfolio/StaticPortfolioBacktest.java) 比较买入并持有和按月再平衡两种方案，目标权重组合包含现金，并计入交易成本 |
| 参数研究 | [`SimpleMovingAverageRangeBacktest`](ta4j-examples/src/main/java/ta4jexamples/backtesting/SimpleMovingAverageRangeBacktest.java), [`RelationshipObjectiveSearchExample`](ta4j-examples/src/main/java/ta4jexamples/research/RelationshipObjectiveSearchExample.java) |
| 预测与校准 | [`RollingConformalForecastExample`](ta4j-examples/src/main/java/ta4jexamples/analysis/forecast/RollingConformalForecastExample.java), [`KinematicKalmanForecastExample`](ta4j-examples/src/main/java/ta4jexamples/analysis/forecast/KinematicKalmanForecastExample.java) |
| 预测与稳健性 | [`CorrentropyKalmanExample`](ta4j-examples/src/main/java/ta4jexamples/analysis/forecast/CorrentropyKalmanExample.java) 使用固定的标普 500 周线数据，展示由 ATR 推导的 Q/R、稳健估计值、残差和观测权重 |
| 绘图与诊断 | [`IndicatorsToChart`](ta4j-examples/src/main/java/ta4jexamples/indicators/IndicatorsToChart.java), [`CashFlowToChart`](ta4j-examples/src/main/java/ta4jexamples/analysis/CashFlowToChart.java) |

完整学习顺序和运行命令见 [`ta4j-examples/README.md`](ta4j-examples/README.md)。

<a id="documentation"></a>

## 文档

初次使用 ta4j，建议按照[入门路线](https://ta4j.github.io/ta4j-wiki/Canonical-User-Journey.html)依次运行示例。开展正式研究时，请先用[回测真实性检查清单](https://ta4j.github.io/ta4j-wiki/Backtesting-Realism-Checklist.html)核对结果。准备接入实盘时，请参考[实盘交易操作手册](https://ta4j.github.io/ta4j-wiki/Live-Trading-Runbook.html)，尤其注意对账和故障恢复。

| 需求 | 参考资料 |
| --- | --- |
| 一小时入门 | [入门路线](https://ta4j.github.io/ta4j-wiki/Canonical-User-Journey.html) |
| 核心接口与执行方式 | [`ta4j-core/README.md`](ta4j-core/README.md) |
| 可运行示例 | [`ta4j-examples/README.md`](ta4j-examples/README.md) |
| 回测概念 | [回测指南](https://ta4j.github.io/ta4j-wiki/Backtesting.html) |
| 研究质量检查 | [回测真实性检查清单](https://ta4j.github.io/ta4j-wiki/Backtesting-Realism-Checklist.html) |
| 实盘运维 | [实盘交易操作手册](https://ta4j.github.io/ta4j-wiki/Live-Trading-Runbook.html) |
| API变更 | [迁移与版本兼容性](https://ta4j.github.io/ta4j-wiki/Migration-and-Version-Compatibility.html) |
| 故障排查 | [故障排查](https://ta4j.github.io/ta4j-wiki/Troubleshooting-Hub.html) |
| 完整API参考 | [Javadoc](https://ta4j.github.io/ta4j/) |

<a id="community--support"></a>

## 社区与支持

- 在 [Discord](https://discord.gg/HX9MbWZ) 讨论使用和开发问题。
- 在 [GitHub Issues](https://github.com/ta4j/ta4j/issues) 提交可复现的缺陷和功能建议。
- 在 [Wiki](https://ta4j.github.io/ta4j-wiki/) 查阅使用指南。
- 在 [Javadoc](https://ta4j.github.io/ta4j/) 查阅 API 细节。

<a id="contributing"></a>

## 参与贡献

请阅读[贡献指南](.github/CONTRIBUTING.md)、[行为准则](CODE_OF_CONDUCT.md)和[路线图](https://ta4j.github.io/ta4j-wiki/Roadmap-and-Tasks.html)。提交贡献时应附上有针对性的测试，并适当更新[未发布的变更日志](CHANGELOG.md)。历史变更见[各版本说明](release/)。

贡献者参考

- [Maven 构建命令](#build-commands-maven)

<a id="build-commands-maven"></a>

### Maven 构建命令

<details>
<summary>贡献者构建与验证命令</summary>

本仓库要求 Java 25 或更高版本，内置 Maven Wrapper 脚本固定使用 Maven 3.9.16。

- macOS/Linux 使用 `./mvnw ...`，Windows 使用 `mvnw.cmd ...`。也可自行选择系统安装的 Maven 3.9 或更高版本。
- 仅验证 Maven 项目时，在 macOS/Linux/Git Bash/WSL 下使用 `scripts/run-full-build-quiet.sh`，在 Windows PowerShell 下使用 `scripts/run-full-build-quiet.ps1`。修改脚本或 GitHub Actions 后，另行运行 `scripts/run-script-checks.sh`。Windows 的 `--preflight-only` 适配器优先使用 WSL，其次使用 Git Bash。只修改脚本或工作流时无需运行 Maven，只修改 Java 时无需运行脚本测试。
- 修复并验证 Maven 项目 `./mvnw -B clean license:format spotless:apply verify -Dta4j.excludedTestTags=analysis-demo,benchmark,requires-cuda,requires-metal,requires-opencl,requires-display,requires-headless`
- 只验证不修改 `./mvnw -B clean license:check spotless:check verify -Dta4j.excludedTestTags=analysis-demo,benchmark,requires-cuda,requires-metal,requires-opencl,requires-display,requires-headless`
- 修复格式 `./mvnw -B license:format spotless:apply`
- SpotBugs检查 `./mvnw -pl ta4j-core -am clean compile spotbugs:check`
- JaCoCo检查 `./mvnw -pl ta4j-core -am test jacoco:report jacoco:check`
- 指定测试的覆盖率报告 `./mvnw -pl ta4j-core -am -Dtest=BarSeriesManagerTest -Dsurefire.failIfNoSpecifiedTests=false test jacoco:report`

创建或更新拉取请求前，请完成所有适用的质量检查。提交前请复核许可证头和格式修复。Eclipse 用户可导入 `code-formatter.xml`，IntelliJ 用户可使用兼容 Eclipse 格式配置的插件。最终格式以 Maven 的执行结果为准。

</details>

<a id="release--snapshot-publishing"></a>

### 发布稳定版与快照版

快照版和稳定版均自动发布。维护者可查阅 [`RELEASE_PROCESS.md`](RELEASE_PROCESS.md)，了解发布流程、恢复步骤、必需配置和审计产物。

<a id="license-and-risk"></a>

## 许可证与风险提示

ta4j 按 [MIT 许可证](https://opensource.org/licenses/MIT)发布，按现状提供，不作任何担保，也不承诺正确性、盈利能力或对特定用途的适用性。回测反映的是你设定的假设，不能证明未来交易会盈利。

<a id="powered-by"></a>

## 技术支持

[![JetBrains logo](https://resources.jetbrains.com/storage/products/company/brand/logos/jetbrains.svg)](https://jb.gg/OpenSource)

<a href="https://github.com/ta4j/ta4j/graphs/contributors">
  <img src="https://contrib.rocks/image?repo=ta4j/ta4j" alt="ta4j contributors">
</a>
