# 自适应卡尔曼噪声：一个选择性的组合示例

`ta4jexamples.analysis.forecast.AdaptiveKalmanNoiseExample`将过滤引擎与提供噪声的指标分离开来。它比较了三种运动学卡尔曼模型，并在相同的单步预测基础上使用最后收盘价作为基准。它不会更改任何核心默认设置，也不声称具有统计校准的“自动调优”功能。

## 运行

从仓库根目录开始：

```bash
./mvnw -pl ta4j-examples -am install \
  && ./mvnw -pl ta4j-examples exec:java \
  -Dexec.mainClass=ta4jexamples.analysis.forecast.AdaptiveKalmanNoiseExample
```

要提供前一 K 线的动态Q/R 数据，而不是同一 K 线的Q/R 数据，请附加：

```bash
-Dexec.args="--lag-noise"
```

该示例重用了来自 `KinematicKalmanForecastExample`的离线标准普尔 500 指数每周数据。 截至 2026 年 7 月 27 日的最终数据是一个部分周的数据，截至 7 月 30 日；此示例不包括那个最终的 K 线，而是将其视为一个已完成的周目标。 无需下载市场数据该报告列出了常见的样本数量、被跳过的来源、平均绝对误差/均方误差，每个模型相对于最近收盘价的平均绝对误差（超过 `1.000x`表示比当前收盘价更差），以及最新的修正状态的质量/比率。

## 配方和单位

以 K 线索引 `t`为例，示例政策如下：

```text
B[t] = max(ATR(14)[t]^2, 1e-8)
u[t] = clip(relativeVolume[t], 0.25, 4)
Q[t] = 0.01 * B[t]
R[t] = B[t] / u[t]^0.5
```

`B`、Q 和R 是此每 K 线模型的价差比例尺度。最低价是一个以平方价格单位表示的明确常数，而不是由 `KalmanNoiseIndicator`默认为是最低价或强制性的最低价。由于它在缩放之前就已经应用，因此这里的Q 最低价指的是 `1e-10`，而不是 `1e-8`。选择适合该工具以及数字精度的最低价和比例尺度。

原始 ATR 是一个价格比例指标，而不是方差。原始成交量也不是价格方差的度量。此外，直接使用 `R = volume`会导致高成交量时期的 K 线具有*较低的*测量权重，这与本例中的置信度假设相反。
现有的包装器特意验证的是数字单位，而非经济单位。

该实现重用了 `NumericIndicator.squared/max/min/pow/dividedBy`、`SMAIndicator`、`LowestValueIndicator`和 `KalmanNoiseIndicator`，而不是向卡尔曼引擎提供关于 ATR 或成交量的信息。这个小型的私有相对成交量指标仅用于体现示例中的缺失数据策略；它并不是一个新的公共核心 API 或序列化合同。

## 成交量策略

相对成交量将**单根 K 线的成交量**除以其 20 根 K 线的简单移动平均线，包括当前 K 线在内。而 `VolumeIndicator(series, 20)`则代表滚动总和，因此不用于作为分母。

| 情况 | 在裁剪之前输入相对成交量 |
| --- | --- |
| 完整的可用窗口和正向均值 | 当前成交量/简单移动平均线（成交量） |
| 成交量窗口仍在升温中 | 1：中立的信心 |
| 当前成交量或平均值缺失/非有限值 | 1：中立的信心 |
| 零或负均值 | 1：中立的信心 |
| 历史负增长数据仍保留在平均窗口中 | 1: 在离开该窗口之前保持中立的信任度 |
| 实际的零当前量值，但具有可用的正值。 | 0，随后裁剪为 0.25 |
| 负当前成交量 | 无法使用，未进行无声修复 |

该辅助工具等待 SMA 的整窗口边界，即使相关 SMA 可能会显示部分窗口值。因为它在中途调整阶段有意设定了中立的回退策略，所以它报告了零个不稳定 K 线。
滚动最小值检测到了历史上的负流量：之后的有效观测结果不应因人为压低的平均水平而失去可信度。一旦 corrupted 值离开该窗口，适应过程将重新开始。
在 ATR 升温期间，ATR 方差仍然无法获取：方差的下限**无法**用有效数值替代无法获取的 ATR 值。

对于固定的平均真实波动率，4 倍于R 的相对成交量；0.25 倍于R 的相对成交量。
高成交量意味着更高的信心，但这并非必然。在利用这一关系之前，需先验证数据中的成交量是否真实且一致。
要削弱或禁用该假设，请将 `VOLUME_EXPONENT`的值改为零；要增强该假设，请将其值改为一。提供的数值为 0.5。

## 构建和时机选择

整个流程是一个流畅的 `NumericIndicator`链，终止于现有的构造方法边界：

```java
NumericIndicator variance = NumericIndicator.of(new ATRIndicator(series, 14)).squared().max(1e-8);
NumericIndicator confidence = NumericIndicator.of(relativeVolume).max(0.25).min(4).pow(0.5);
KalmanNoiseIndicator q = new KalmanNoiseIndicator(variance, 0.01);
KalmanNoiseIndicator r = new KalmanNoiseIndicator(variance.dividedBy(confidence));
KinematicKalmanFilterIndicator filter =
        new KinematicKalmanFilterIndicator(new ClosePriceIndicator(series), q, r);
Forecast nextClose = filter.forecast().getValue(series.getEndIndex());
```

`relativeVolume`可以是任何 `Indicator<Num>`。 在干净的 feed 上，简单的比率 `volume.dividedBy(volume.sma(20))`与 `NumericIndicator volume = NumericIndicator.of(new VolumeIndicator(series))`就足够了；它在预热期间使用部分窗口，并且不会中和缺失或损坏的成交量。 示例中的私有 `RelativeVolumeIndicator`添加了以下政策，而包级 `NoiseInputs`记录则公开了用于重点测试的中间源。 不需要新的构造方法重载或策略枚举。

默认的时间调整方式使用最终确定的当前 K 线的 ATR 值和成交量来修正该 K 线的价格。这种调整在 K 线结束时进行，但在 K 线到来之前，这些数值是未知的。而严格的 K 线前噪声策略则使用：

```java
KalmanNoiseIndicator priorQ = new KalmanNoiseIndicator(new PreviousValueIndicator(q));
KalmanNoiseIndicator priorR = new KalmanNoiseIndicator(new PreviousValueIndicator(r));
```

`--lag-noise`将该组件应用于动态源。已知的恒定基线变化不会发生变化。滞后部分增加了一个预热条。
这两个选项都无法确保上游资源不会在未来出现泄漏问题。

该过滤器在源数据Q 和R 可用之前保持未初始化状态。然后，它以零速度在观察到的价格处启动。初始化后，不可用的输入只会使该 K 线不可见，并保留最后一个可用的状态；此示例并未改变核心中“跳过 K 线”的过渡语义。

## 正确读取比较结果

这三种模型分别是固定比例Q/R 的模型（`0.01`、`1`）、固定比率R 的 ATR 平方模型（`1`），以及上述的 ATR/相对量度模型。这些固定数值只是示例性的绝对波动幅度，并非经过单独优化的基准模型。

在原点 `t`处，预测值等于修正位置加上速度，`position[t] + velocity[t]`处，而目标位置为 `close[t + 1]`。将修正后的同一 K 线价格与 `close[t]`进行比较，实际上会减少平滑处理，并且无法衡量一步预测能力。

最后列出的 520 个原始持仓按时间顺序排列。 只有当**所有三个模型**以及观测数据都可用时，才计算一个起源值；最后一个关闭基准使用的是相同的被接受的数据集。 未处理的起源已报告。 由于没有共同样本，错误无法消除，并非零。 所提供的评估序列的最后一根 K 线仅表示目标，而非从未出现的下一根 K 线的起始点。

这是固定参数滚动前推的评分方法，而不是参数搜索或样本外优度的证明。 在研究中，使用训练周期来选择参数，在评估保留期之前冻结这些参数，并比较不同工具和制度之间的差异。 检查缺失情况以及错误。 如果添加预测区间，请分别评估覆盖率和宽度；此示例报告了点误差，并且没有提出校准声明。

最后，当Q 和R 都采用 ATR 平方比例时，它们的比值等于 `0.01 * u[t]^0.5`。仅持续较高的 ATR 并不会改变该比值。引入固定R 选项是为了在不同时改变R 的情况下，单独评估改变Q 的影响。

## 验证

`AdaptiveKalmanNoiseExampleTest`使用小型合成测试夹具，并对 `DoubleNumFactory`和 `DecimalNumFactory`进行数值行为测试。 它涵盖了噪声单位/公式、裁剪、预热、缺失与零量位的对比、负量位不可用性及随后的滚动窗口恢复、方差地板、首次观测值播种、前一根 K 线的时间匹配、共同起源评分、下一根 K 线目标，以及空值评估。 它并不断言一个未校准的自适应配方一定能优于一个基准测试。
