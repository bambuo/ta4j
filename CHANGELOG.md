## Unreleased


### 新增

- **窗口内的波段拐点索引（#1829）**：`RecentSwingIndicator.getSwingPointIndexesBetween(fromIndex, index)` 返回截至 `index` 已确认且索引不小于 `fromIndex` 的波段拐点。`AbstractRecentSwingIndicator` 通过二分查找确定边界，只复制所需窗口。原有的 `getSwingPointIndexesUpTo` 会复制此前的全部拐点，逐根 K 线读取时，时间开销随序列长度呈平方增长。趋势线指标和 `SwingPointMarkerIndicator` 现在只读取所需窗口或当前 K 线。在 80,000 根一分钟 K 线上，使用 200 根 K 线窗口、仅依据当时可用数据的 `TrendLineSupportIndicator` 逐根评估耗时由 1.9 秒降至 0.8 秒，`SwingPointMarkerIndicator` 由 820 毫秒降至 22 毫秒。计算结果不变。其他实现继承默认方法，对 `getSwingPointIndexesUpTo` 的结果进行筛选。
- **LPPLS 泡沫置信度**：`LPPLSConfidenceScanIndicator` 对以各根 K 线为终点的窗口拟合对数周期幂律奇异性模型，统计满足已发表的 Filter 1 边界条件的拟合次数。采用 Filimonov–Sornette 校准方法，通过网格初始化 `(tc, m, ω)` 搜索，用普通最小二乘法求解 `A, B, C1, C2`，再用 Nelder–Mead 方法细化。`LPPLSConfidenceIndicator` 返回正泡沫（加速冲顶）或负泡沫（恐慌探底）的合格拟合比例，`LPPLSCriticalTimeProximityIndicator` 返回 `1 - clip(median((tc - t2) / dt), 0, 1)`。可对日线或 4 小时 K 线的收盘价使用 `shortScale`（40–120 根）或 `longScale`（125–750 根）。单线程为每个资产更新一天的两种尺度约需 1.2 秒，见 ta4j-examples 测试中的 `LPPLSConfidenceJmhBenchmark`。只要窗口与源指标的预热期重叠，结果就未定义，即使报告的不稳定期 K 线数量已达到整数上限。


### 变更

- **拉取请求 CI 的 Javadoc 预检**：`core-static` 现在会执行发布流程的 `production-release` Javadoc 构建和基线比较（`scripts/javadoc-preflight.sh`）。未注册标签等新增警告会在拉取请求阶段触发失败。发布配置已注册 JDK 标准标签 `@apiNote`、`@implSpec` 和 `@implNote`。
- **拉取请求正确性监控**：维护者可以在不运行 Codex、不更改检查点的情况下预览核对队列。每轮三个名额中有一个留给最早遗漏的合并。事件中继会报告接收功能已启用、已禁用或仅限灰度试运行。仍可预览单个拉取请求。


### 修复

- **跨年假期后的日线枢轴点**：使用 `TimeLevel.DAY` 时，如果 1 月 1 日没有 K 线，查找上一交易日的逻辑会在年内第 1 天停止，导致 `PivotPointIndicator`、`DeMarkPivotPointIndicator` 及基于它们的反转指标在新年首个交易时段内始终返回 `NaN`。现在会使用假期前最后一个交易时段，其他值不变。
- **ConnorsRSI 按单根 K 线收益率排名（#1810）**：`ConnorsRSIIndicator` 的百分位排名分量原先按价格差的绝对单位排名。ConnorsRSI 应按相对前收盘价的单日涨跌幅排名，TradingView 的 CRSI 也以当日价格变化百分比排名。原算法会因价格水平变化而产生错误。例如，价格从 11 跳升至 20 后再上涨 1.5，涨幅只有 7.5%，却排在此前上涨 1、涨幅 10% 的记录之前。现在按 `PercentageChangeIndicator` 的值排名，两种排名不同时结果会发生变化。
- **精确十进制下的过程能力仓位计算与 Cpk**：在不限精度的 `DecimalNum` 上下文中，`ProcessCapabilityPositionSizer` 按 `baseAmount * controlLimit / (controlLimit + statistic)` 计算仓位。基数为 100、控制限为 3、统计量为 1 时，结果恰为 75。`ProcessCapabilityCriterion` 计算 Cpk 时避免中间除法，收益率为 [1, 3]、规格下限 LSL 为 -1 时，结果恰为 1。两者都不会再因中间商为无限小数而抛出异常。无法精确表示的 Cpk 返回 NaN。
- **累计资金费用溢出时结果未定义（#1773）**：即使每笔结算金额均有限，累计值仍可能溢出。此时 `FundingCostModel` 返回 `NaN`，避免给出无穷大的持仓成本。标量计算、区间重载的前缀累计值和逐索引成本均遵循此规则，之后的索引继续返回 `NaN`。可表示的 `DecimalNum` 总额不变。
- **精确分摊已记录的持仓成本（#1767、TA4J-13）**：使用十进制按批次分摊时，若每份金额和总额都可精确表示，分摊结果之和保持原结算金额及符号。无法精确表示时仍按原规则舍入。
- **分批平仓期间继续结算资金费用（#1783）**：`FundingCostModel` 之前会在合并平仓交易的首笔成交时停止结算，导致尚未平仓部分不再支付或收取资金费用。现在每根 K 线按该根 K 线成交前的持仓数量结算，开仓和平仓成交都计入持仓变化，直至最后一笔平仓成交。例如在索引 0 开仓两个单位，在索引 2 和 4 各平仓一个单位，价格恒为 100、资金费率为 1% 时，多头累计资金费用由 `[0, 2, 4, 4, 4]` 改为 `[0, 2, 4, 5, 6]`。后续成交不会改变先前成本。平仓数量超过当时累计开仓数量时，超出部分不结算，也不会导致费用变号。单笔平仓的结果不变。
- **`MutualInformationIndicator` 在无法完成算术运算时返回 `NaN`（#1780）**：使用不限精度的 `DecimalNum` 时，若分箱宽度、分箱坐标、概率或对数为无限小数（如 `1/3`），`getValue` 不再向外抛出 `ArithmeticException`。常量窗口或独立窗口等可表示的结果不变，精度和舍入配置也不变。
- **`ROCIndicator` 在无法完成算术运算时返回 `NaN`（#1778）**：使用不限精度的 `DecimalNum` 时，商为无限小数等舍入失败不再导致 `getValue` 向外抛出异常。`DoubleNum` 溢出时也不再返回无穷大。后续可表示的值不受影响，精度和舍入配置保持不变。
- **VIDYA 使用周期参数进行平滑**：`VIDYAIndicator` 原先忽略 `vidyaPeriod`，只用 `|CMO| / 100` 作为平滑常数，导致在持续上涨或下跌的序列中直接返回价格。现在按 Chande 的 VIDYA 公式，将 `|CMO| / 100` 乘以 `2 / (vidyaPeriod + 1)`，因此指标值会变化。已按该公式重新生成 `VIDYA.csv` 测试数据（#1808）。`vidyaPeriod` 小于 1 时抛出 `IllegalArgumentException`。若 `DecimalNum` 上下文无法在不舍入的情况下表示 `2 / (vidyaPeriod + 1)`、CMO 或某步计算结果，或某步 `DoubleNum` 运算溢出，则返回 `NaN`。与 EMA 一样，下一根具有有效值的 K 线会以自身价格重新初始化计算。
- **VolumeIndicator** 保留单根 K 线成交量，并在溢出、严格十进制舍入失败或数值相消后恢复滚动求和。无法表示结果的窗口返回 `NaN`。成交量和滚动总和的窗口重新扫描也能在最大逻辑 K 线索引处正确终止。
- **投入资本收益率无法表示时的处理（#1765）**：当前数值上下文无法表示利润或收益率运算结果时，`ReturnOnCapitalCriterion` 返回 `NaN`，包括不限精度十进制的商为无限小数，或严格上下文中的金额需要舍入。精确收益率和资本校验逻辑不变。
- **`WyckoffPhaseIndicator` 支持首次查询较远的索引**：由于每个阶段都要读取前一阶段，首次调用 `getValue` 时，若索引距离序列起点较远（默认线程栈下约 800 根 K 线），原实现会抛出 `StackOverflowError`。现在该指标继承 `RecursiveCachedIndicator`，通过迭代补算缺失的 K 线。计算结果不变。
