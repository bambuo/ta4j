# `org.ta4j.core.indicators`的代理指令

除非有更详细的 `AGENTS.md`覆盖它，否则此规则适用于此包。

## 构造方法与组合

- 此包树中的一级公共指标必须实现 `Indicator`接口，并命名为 `*Indicator`。除非该指标属于某个特定指标所拥有的嵌套支持类型，或者属于明确记录的兼容性例外情况，否则不得引入公共的顶级 `*Detector`、`*Config`、`*Result`、`*Filter`、`*Runner`、`*Facade`或通用辅助类 `org.ta4j.core.indicators...`。
- 非指标策略、分析、检测器、配置、结果、执行器、外观层和模型 API 属于指标命名空间之外，通常位于 `org.ta4j.core.analysis...`、`org.ta4j.core.strategy...`、`org.ta4j.core.backtest...`或与其主要抽象相匹配的其他领域包中。
- 指标工厂可以使用多个工厂名称，例如 `RecentSwingIndicators`，但它们的 Javadocs 必须说明它们是工厂，而不是 `Indicator`的实现，并且它们必须返回一等 `*Indicator`类型或具有明确命名的值对象。
- 在添加或移动此包树中的公共类型之前，请审核文件名、包、实现的接口、Javadocs、wiki 清单、示例以及导入内容，以确保配置/辅助 API 不会作为指标显示。

- 提供一个 `BarSeries`便捷构造方法，并定义接受底层数据源指标的重载方法（如适用）。
- 优先使用现有的辅助指标（`BinaryOperationIndicator`、`VolumeIndicator`、数值/统计辅助工具），而非重新实现算术运算。
- 在添加特定上下文的包装器之前，先提取可重复使用的构建块。
- 偏好不可变性；如果需要具有状态属性的属性，请确保它们具有线程安全性。
- 将逻辑源指标进行序列化；将派生/缓存的帮助字段（`EMA`堆栈、内部算术帮助工具）标记为 `transient`，当它们是重建的伪象时。
- 线程安全性与 `transient`是正交的：只有用于重建的运行时辅助工具应该是 `transient`。
- 在编写指标时，应避免保留仅在构造方法内部使用的变量，因为这些变量在外部无法被重用。
- 跨序列的依赖性会直接利用其绝对索引来使缓存失效。
  相同索引的读数需要在相同的绝对索引处进行相应的观察；
  相等的范围或不同的保留窗口之间不存在对应关系。
  在读取映射结果时，不得从保留的头部信息中推断偏移量，也不得对映射结果进行无效化处理。
- 避免预测偏差：在索引 `i`时的结果可能永远不会依赖于 `i`之后的数据。在计算时输入的变量必须来自 `getBeginIndex()`到 `i`；具有无界历史依赖性的指标（`hasRecursiveDependencies()`）可能会携带它们从有界序列的 K 线中移除的状态。

## 数值安全性

- 要防范零成交量和无定义输入的情况；对于未定义的结果，返回 `NaN.NaN`，并且从 `getValue` / `calculate`开始时绝不出现异常（参见 `org/ta4j/core/AGENTS.md`中的计算时间失败条款）。
- `Indicator<Num>`计算应通过滚动窗口、比较、累积和返回转换来保持 `Num`。将 `doubleValue()`限制为明确的 `DoubleNum`验证、外部互操作性或不可避免的仅使用原语的数学运算。
- 在相关情况下，需要验证 `Num.isNaN()`和原始 `Double`/`Float`代表 NaN 或无限值，因为基于原生的工厂可能会生成非有限值。
- 有限值检查不得仅仅因为原始 `double`表示形式溢出，就拒绝有限的 `DecimalNum`值。
- 保护用于计算的当前值和相邻值；优先返回 `NaN`，而不是默默传播无效数据。
- 在扫描相邻的 K 线时，保持高低点处理对称。
- 对于类似 EMA 的平滑处理，建议延长 `AbstractEMAIndicator`的时间，以保留 NaN 的复位行为以及不稳定周期的处理方式。
- 在辅助方法（例如返回检测到的事件的源索引）能够改进测试并便于后续使用时，更倾向于使用这些辅助方法。

## 保留 K 线突变合约。

- 保留的 K 线必须将其变化发布到保留系列中，或者在添加了新的 K 线之后不得发生变化。
  `CachedIndicator` 指纹仅在终端状态下不显示非出版自定义 K 线；
  前端的晋升重新检查并不提供持续的历史变异检测。
- 为 `BaseBarSeries`和 `ConcurrentBarSeries`中任何保留的索引上支持的变化保留 `BaseBar`和 `BaseRealtimeBar`通知。不要对这些发布的 K 线施加历史不变性要求，也不要削弱指标在变化能力方面的明确优势。
- 测试支持在现有测试类中实现发布和终端提升行为。不要将来自不受支持、未宣布的历史突变的陈旧结果作为预期的指标合同。

## - 不稳定 K 线合约

- `getCountOfUnstableBars()`必须代表具有稳定输出的第一个索引。
- `Indicator<Num>`的实现应该通过 `if (index < getCountOfUnstableBars()) return NaN;`来保障预热过程的安全，除非该任务被安全地委托给复合指标来处理。
- 非 `Num`指标应能够返回确定性的预热值（`false`、`NONE`等），而无需读取预热历史数据。
- 从成分图中推导出不稳定期：
  - 顺序管道通常具有加性特性，即每个阶段都会增加预热时间。
  - 并行合并应在分支间使用 `max`。
  - 包含本地逻辑所需的明确回溯偏移量。
  - 避免重复计算已由组件包含的上游不稳定贡献。
- 在编写时仍需遵守以下特定于指标的注意事项：
  - `EMAIndicator`在计数中不包括输入的不稳定 K 线，因此 EMA-on-EMA 链通常是加法的。
  - `SMAIndicator`在其报告的数量中包含了上游的不稳定 K 线（`input + barCount - 1`），因此不再重复添加上游的 K 线。
- 那些结合固定 K 线形态回顾与趋势/确认指标的图表分析工具，应该使用更严格的边界值，例如 `Math.max(patternLookback, trendIndicator.getCountOfUnstableBars())`。
- 确保测试断言与合同保持一致：直接断言不稳定计数，并验证预热边界（`unstable - 1`与 `unstable`）。
- 在 `CachedIndicator`中，窗口起点前移缓存底层的设置默认适用于所有指标；只有那些具有真正无限制的历史依赖关系的指标（通过 `hasRecursiveDependencies()`进行启用）才会在有限序列上保持其推进前的数值，因此无需依赖重新播种的语义逻辑。 像 `VolumeIndicator`和 `PearsonCorrelationIndicator`这样的固定窗口递归指标会保持默认的 Floor，并且像任何窗口化指标一样重新计算：在清除下方区间时，Floor 会保留一个缓存的后缀，而来自被清除区间内的数据则通过从第一个缺失的索引开始逐步填充来提供。 `CachedBuffer.recursivePrefillStart`也从环的实际上限开始，经过一次不连续的反向阅读后，而不是从历史指标的高点开始。 不要覆盖 `minimumCacheableIndexAfterHeadAdvance(int)`以返回 `Integer.MAX_VALUE`，因为对于此类指标，放弃整个缓存会导致每次向有界序列添加数据后都需要重新构建O(`maximumBarCount`)的缓存。
- 无边界历史指标在窗口起点前移期间持续重复出现：保留的缓存值属于全历史值，而下一个添加的 K 线则从其缓存的前一个值延续该序列，因此一个移动序列与无边界序列在每根 K 线上的匹配是独立于 `maximumBarCount`的（#1666）。 由来源增加的数值下限（例如 `TRIndicator`会移除其第一个保留的条目）不会传播到这些条目中，因为在其输入存在时，这些数值已经被链消耗掉了；只有明确覆盖 `requiresFullCacheInvalidationAfterHeadAdvance()`的源才会破坏这一规则。 不要为平滑处理过的对象（`AbstractEMAIndicator`、`ATRIndicator`、`SMMAIndicator`、`WildersMAIndicator`）或它们的使用者添加完全重置的覆盖选项。 当没有缓存的前驱时，递归种子仅在保留的头部处重新播种，而 `AbstractEMAIndicator`则从该种子开始进行预热。
  当一根 K 线被添加时，`CachedIndicator`会保留递归指标之前的终端值，并对依赖序列的头部进展也应用同样的规则。
- 条件递归本身不足以成为重置的理由。当用于判定方向的基准值连续相等时，Klinger 趋势方向沿用前值。趋势、累计度量、成交量力度、两条常规 EMA 和外层振荡器都应延续原有状态。在预热期间，须在原始输入滑出短窗口前初始化整条依赖链。
- 那些合约被故意重新锚定在保留窗口中的指标，会覆盖 `requiresFullCacheInvalidationAfterHeadAdvance()`以返回 `true`。 `StochasticIndicator`遵循此策略，并扩展 `RecursiveCachedIndicator`，使得在驱逐后，继承的预填充会迭代地重新构建长时间的平坦区域。 在 `SchaffTrendCycleIndicator`阶段，私有的随机指标继续以平坦区间形态运行，同时 MACD 和平滑链也保持不变；独立随机指标的含义没有变化。
- 明确的重新锚定源会使所有下游组件失效，包括原本继续的克林格链。确保所有实际输入都被记录下来，这样在高位或低位进行重置时，都能通过日常测量、趋势、累积测量以及两个 EMA 来传递。
- `RecursiveCachedIndicator`默认采用选择式计算，因为其子类会从其前驱值计算每个值；在固定后延窗口内的递归子类，例如 `VolumeIndicator`和 `PearsonCorrelationIndicator`，必须重写到 `false`，以便它们的陈旧带状区域能够像任何带窗口指标一样重新计算。 直接继承自 `CachedIndicator`子类的子类，如果递归调用更早的 `getValue`结果，则必须重写到 `true`；
  `RecursiveCachedIndicator`子类继承 `true`，并且不得重新声明该覆盖方法。

## NetMomentumIndicator 具体细节

- 保留电池语义：折中价以下振荡器压力会带来正向反弹能量，折中价以上压力会带来负向消耗，而距折中价的距离则采用凸值加权。
- 保留衰减语义：`decay = 1`保持未衰减的电池总电量；`1`以下的值会应用指数式衰减。
- 保持递归加权和的公式不变（不要重新引入 `RunningTotalIndicator`）。
- 对于确定性的预期，使用稳态参考公式 `contribution * (1 - decay^window) / (1 - decay)`。
- 在测试/示例中优先选择 `NetMomentumIndicator.forRsi(...)`和 `NetMomentumIndicator.forRsiWithDecay(...)`，以避免构造方法的歧义。
