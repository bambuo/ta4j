# `org.ta4j.core` 开发指南

本指南适用于当前包。子目录中更具体的 `AGENTS.md` 优先。

## API 与实现规范

- 新的序列类型应沿用现有 `BarSeries` 的构建方式，并在同一包中提供专用构建器。
- 通过继承 `BaseBarSeries` 复用校验、索引管理和移除 K 线的逻辑。
- 保证并发访问安全。使用 `ReentrantReadWriteLock` 的写锁保护写操作，用读锁保护以读取为主的路径，`getBarData()` 返回不可变快照。
- `CachedBuffer` 的只读查询是例外。它用 `writeStamp` 校验乐观读取（顺序锁），仅在校验失败时获取读锁。持有写锁的线程可直接读取。新增的所有 `CachedBuffer` 读取路径都必须遵循此模式。写线程获取最外层写锁后，在首次修改环形缓冲区之前将戳设为奇数，最后一次修改后、释放写锁前将戳恢复为偶数。读线程在再次检查戳之前调用 `VarHandle.acquireFence()`。按 `buffer.length` 映射槽位。
- 为本范围内每个新增的公开类或方法添加 `@since <current-version-without-SNAPSHOT>`。
- Javadoc 是 API 的一部分。新增公开 API 或变更行为时，必须清楚说明用途和使用方法。

## 编码风格与数据模型

- 日志使用 `LogManager` 和 `Logger`，避免使用 `System.out` 和 `System.err`。
- 实现代码优先导入类，减少使用全限定类名。
- 优先显式声明局部变量类型。只有类型一目了然且能明显简化代码时才使用 `var`。
- 已有可用的 `Num` 或 `BarSeries` 时，从中获取 `NumFactory`，避免另建默认工厂。
- 领域计算使用 `Num`，常量通过当前 `NumFactory` 创建。只有 `Num` 不支持所需操作时才可转换为基本类型 `double`，并须在调用处注明原因。
- 若调用处已保证引用可用，直接在该处明确这一前提，避免保留处理 null 或 NaN 的通用回退方法。
- DTO 和数据模型优先采用不可变结构。首选 `record`，其次是公开的 final 字段，仅在必要时采用带 getter 和 setter 的可变模型。
- 组件元数据 JSON 应复用 `org.ta4j.core.serialization` 中的 `ComponentDescriptor`、`ComponentSerialization` 等工具，避免手工拼装。

## 计算阶段的异常处理约定（必须遵守）

构造方法、工厂、构建器及反序列化流程应立即校验输入，发现错误时抛出异常。组件构建完成后，求值过程不得因数据本身的问题抛出异常。

- 对于 `Indicator#getValue` 和 `calculate`，若结果未定义，返回 `NaN.NaN`。这包括预热期、输入为 NaN 或无穷大、分母为零、历史数据缺失或退化，以及数值上溢或下溢。非 `Num` 指标返回文档约定的未定义值，例如 `false`、`Optional.empty()` 或 `unstable(...)` 状态，绝不返回 `null`。
- 早期 K 线被移除属于正常情况。索引小于 `getBeginIndex()` 时，按第一根保留的 K 线或第一个保留值处理，参照 `BaseBarSeries#getBar` 和 `CachedIndicator#getValue`。
- `Rule#isSatisfied` 遇到 NaN 或未定义的输入时返回 `false`。
- 对于 `AnalysisCriterion`、`CostModel`、`PositionRiskModel` 以及 `Position` 和 `TradingRecord` 中获取利润、成本或收益率的方法，输入为空时返回文档约定的中性值（例如没有持仓时返回零）。其他情况下若结果未定义，返回 `NaN`。

计算阶段仅允许在以下三种情况下抛出异常。

1. 调用方违反了可以事先检查的约定。必须用 `@throws` 声明，例如传入 null、索引为负或超过 `getEndIndex()`、索引范围无效，或向要求已平仓头寸的 API 传入未平仓头寸。
2. 库内部不变量遭到破坏。这属于代码缺陷，抛出 `IllegalStateException`。
3. 计算期间历史数据发生变化，无法读取一致快照。重试次数必须有上限，耗尽后只能抛出 `ConcurrentModificationException`。此约定适用于分析指标、成本模型、分析曲线以及回测和研究任务。对于 `Indicator#calculate`，应调用 `CachedIndicator.markResultTransient()` 并返回 `NaN`。本指标及依赖它的缓存指标均不得缓存此值，后续读取时应重新计算。数据源暂时不可用时同样处理。累计值、扫描边界、按索引维护的辅助映射等缓存之外的状态也不得写入临时值。提交状态前应检查 `isResultTransient()`，或经由 `readNonTransient(...)` 读取。

判断新情况时，若相同输入总是产生相同的未定义结果，则属于数据问题，返回 `NaN`。若调用方检查参数就能避免，应抛出异常。若重试可能成功，则按第三种情况处理。只有由数据确定的 `NaN` 才能缓存，因为调用方和缓存都会把它视为最终结果。

## 核心 API 范围控制（必须遵守）

- 只有确无其他可行方式时，才在 `org.ta4j.core` 中新增顶级类。
- 优先考虑包内可见的嵌套辅助类或现有扩展点。
- 优先复用共享 API（如共用枚举），避免为同一概念另建类型。
- 确须新增核心顶级类型时，在当前 PRD、检查清单或 PR 说明中简述理由。

## 子包指南

修改以下区域前，先阅读相应的指南。

- `indicators/AGENTS.md`
- `serialization/AGENTS.md`
- `strategy/named/AGENTS.md`
- `bars/AGENTS.md`
