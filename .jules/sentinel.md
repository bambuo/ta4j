## 2026-10-15 - `readObject`中的反序列化域不变性验证
**漏洞：** 标准 Java 反序列化（`readObject`）会绕过构造方法，导致序列化后的负载具有负的 `volume`/`amount`/`trades`值，或者时间戳/周期为空，从而实例化出无效的域对象（`BaseBar`）。
**学习：** 在 `readObject`中添加验证并抛出 `InvalidObjectException`，可以对反序列化对象施加域约束，而不会影响有效的序列化实例。
**预防：** 在 ta4j 中，任何实现 `readObject`的 `Serializable`类都必须验证所有构造方法领域的不变量。
## 2026-10-19 - 针对序列化的 BarSeries 进行 Java 反序列化不变性验证
**漏洞：** `BaseBarSeries.readObject()`重新初始化了临时字段，如日志记录器中的字段，但并未验证反序列化对象的不变性，导致损坏的负载（例如空值 `bars`、`numFactory`、`barBuilderFactory`，或超出范围的序列索引）能够反序列化成无效的对象状态。
**学习：** 在 Java 序列化中（`ObjectInputStream`），`defaultReadObject()`直接填充字段，而不调用构造方法或工厂验证。
**预防：** 在 `readObject()`中始终实现一个私有的 `validateDeserializedState()`辅助函数，如果反序列化后的字段违反了结构不变性，则抛出 `java.io.InvalidObjectException`。
## 2026-10-21 - 通过缓存文件进行路径遍历说明参数
**漏洞：** 在 `AbstractHttpBarSeriesDataSource`缓存文件路径生成过程中，未经过清洗的 `notes`参数允许路径遍历序列（`..`、`/`、`\`）来写入或读取配置在 `responseCacheDir`之外的缓存文件。
**学习：** 如果缓存文件名称后附加的字符串参数（如可选的注释或标签）在连接时不进行清洗或路径边界验证，则可以作为路径遍历向量。用占位符替换不允许的字符可以阻止路径遍历，但允许不同的输入在同一个缓存文件上竞争（`run/a`和 `run a`都变成了 `run_a`），因此一次运行可以访问到另一次运行的缓存数据。
**预防：** 将用户提供的文件名组件以注入式方式编码，而不是替换字符：对小写允许列表之外的每个字节进行百分比编码（`[a-z0-9_-]`；`%`、`.`、大写字母和路径分隔符始终需要转义，因此名称在不区分大小写的文件系统中也能保持唯一性），同时仍使用 `resolvedPath.normalize().startsWith(baseDir.normalize())`进行路径边界检查。

## 2026-10-27 - `BaseTradingRecord`中的反序列化域不变性验证
**漏洞：** `BaseTradingRecord.readObject()`和嵌套的 `PositionBook.readObject()`重新初始化了临时锁和成本模型，但并未验证结构不变量，因此可能会出现包含空 `startingType`、`matchPolicy`或 `positionBook`的损坏负载，或者出现负 `nextTradeIndex`/`nextSequence`的情况，从而导致实例化无效对象。
**学习：** 在 Java 序列化中，`defaultReadObject()`直接设置字段，而不需要构造方法检查。 对于具有内部账本的复合状态对象（如 `PositionBook`），反序列化检查必须同时验证外部容器和内部状态对象。 检查的标准也不应比构造方法更严格：一个不与序列重叠的 `BarSeriesManager`运行窗口会产生 `startIndex > endIndex`，而构造方法可以接受这种情况，因此空窗口必须保持不可序列化状态。
**预防：** 始终验证非空的要求、非负计数器以及 `readObject()`中的嵌套容器状态，当不变量被违反时抛出 `java.io.InvalidObjectException`，但绝不要拒绝构造方法或运行时合法产生的状态。用格式不正确的流测试来覆盖被拒绝的状态，用往返测试来支持边缘状态。
## 2026-10-28 - Java 序列化反序列化不变性验证，用于序列化的 BaseTrade
**漏洞：** 标准 Java 反序列化（`readObject`）绕过了构造方法，允许具有低于-1 或 null 的贸易指数以及缺失的必需字段（类型、价格、数量、成本、netPrice、填充）的序列化负载实例化出无效的 `BaseTrade`域对象。标量交易可能包含零或负数金额，而索引-1 表示延迟赋值。
**学习：** `BaseTrade`实现了 `Serializable`，但缺乏 `readObject`的验证。在 `readObject`中验证字段，并在 `InvalidObjectException`中抛出异常，可以防止损坏的流导致无效的交易。
**预防：** 在 ta4j 中，任何 `Serializable` 领域模型都必须实现 `readObject`，以便在反序列化时验证所有构造方法约束。
## 2026-11-02 - 可序列化子类中缺少 `readObjectNoData`
**漏洞：** 在 Java 的反序列化过程中，如果传入的序列化流层次结构省略了子类特有的数据（例如，不同版本之间的子类化或恶意流构造），则会绕过 `readObject()`，而是调用 `readObjectNoData()`。如果没有 `readObjectNoData()`，`ConcurrentBarSeries`会使得临时锁处于未初始化的状态。
**学习：** 那些依赖于 `readObject()`来初始化瞬态不变性的可序列化类，在扩展其他可序列化类时，必须实现 `readObjectNoData()`以拒绝缺少预期类数据的流。
**预防：** 在可序列化的子类中实现 `@Serial private void readObjectNoData() throws InvalidObjectException`，以拒绝缺少类数据的流。

## 2026-11-02 - Java 反序列化不变性验证，适用于 DecimalNum 和 DecimalNumFactory
**漏洞：** `DecimalNum`和 `DecimalNumFactory`通过 `Num`和 `NumFactory`实现 `Serializable`，但未定义 `readObject`。包含空 `delegate`、空 `mathContext`或预缓存的空常量在内的序列化负载可能会实例化未初始化的数值类型，导致在算术计算或指标评估过程中出现意外的 `NullPointerException`。
**学习：** 核心价值类型和数值工厂必须在反序列化过程中确保委托对象、数学上下文和预缓存常数的非空性，以保持 Java 序列化流中的不可变性。
**预防：** 在数值类型和工厂函数中，始终使用 `readObject`进行显式的非空检查，并在 `Serializable`情况下触发 `InvalidObjectException`。
## 2026-10-29 - BarBuilderFactories 和 BarBuilders 中的不变性验证
**漏洞：** `TickBarBuilderFactory`、`VolumeBarBuilderFactory`和 `AmountBarBuilderFactory`没有验证构造方法参数或反序列化对象的状态，这可能导致零/负阈值或空策略在导入交易数据时出现算术除零错误，或者导致无效的 K 线计算。
**学习：** `BarBuilderFactory`实现是 `Serializable`组件，由 `BarSeries`使用。因为反序列化会直接恢复原始类型字段，而无需进行构造方法检查，因此必须在 `readObject()`中验证工厂阈值，并在 `InvalidObjectException`中触发相应的操作。
**预防：** 每个具有阈值限制或策略配置的 `BarBuilderFactory`和 `BarBuilder`类必须在构造方法和 `readObject()`方法中验证正值（`threshold > 0`）以及非空的枚举引用。
## 2026-11-02 - NaN 中的单例反序列化不变性解析
**漏洞：** 在 Standard Java 中，如果不使用 `readResolve()`进行反序列化，则会在堆上为像 `NaN.NaN`这样的单例对象创建重复的实例，这会破坏引用相等性（`== NaN.NaN`），导致堆使用率增加，并违反领域单例的不变性。
**学习：** 在 Java 中，`Serializable`单例实例必须实现 `readResolve()`接口，返回规范的单例实例（以及 `readObjectNoData()`接口，以防范流演化过程中的边缘情况），从而在反序列化过程中避免出现重复或初始化不正确的实例。
**预防：** 始终实现 `readResolve()`，为任何单例 `Serializable`类型返回规范实例。

## 2026-11-08 - TimeBarBuilderFactory 中的持续时间不变性验证
**漏洞：** 在构造方法或 Java 反序列化过程中，`TimeBarBuilderFactory`没有验证其可选的 `timePeriod`持续时间参数，这可能导致负或零的持续时间在接收交易数据时出现算术除零错误或非法状态异常。
**学习：** 接受 `Duration`的可序列化工厂可以实例化或反序列化具有无效的非正持续时间的对象，因为 `defaultReadObject()`会绕过构造方法的检查。在 `readObject()`中验证 `!timePeriod.isNegative() && !timePeriod.isZero()`并在 `InvalidObjectException`中抛出错误，这强制在序列化边界之间强制执行域约束。
**预防：** 任何配置 `Duration`的 `BarBuilderFactory`都必须确保非空值在构造方法和 `readObject()`中均为严格正数。
