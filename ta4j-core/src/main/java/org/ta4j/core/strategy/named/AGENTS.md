# `org.ta4j.core.strategy.named`的代理指令

## 构造方法

- 提供一个接受 `(BarSeries series, String... params)`的构造方法，以及强类型构造方法。
- 在 varargs 构造方法中解析参数，然后将其委托给主构造方法，以避免重复的规则构建逻辑。
- 应积极验证输入参数，并对参数格式错误发出包含信息的 `IllegalArgumentException`通知。

## 注册和序列化协议

- 将每个命名的策略注册到 `NamedStrategy.registerImplementation(YourClass.class)`中，以便序列化器查找时能够正确解析简单的名称。
- 在启动过程中，项目可能会调用 `NamedStrategy.initializeRegistry()`（默认值）或 `NamedStrategy.initializeRegistry("com.mycompany.strategies")`进行数据包扫描。
- 策略标签/名称必须以 `<SimpleName>_<param...>`的形式进行序列化。
- JSON 的 `type`应保持不变为 `NamedStrategy`；使用 `NamedStrategy.buildLabel(...)`以保持标签格式的一致性。
- 确保标签包含所有需要重建的关键数据，包括不稳定的 K 线设置。

## 排列与文档

- 在发出参数组合时，优先选择 `NamedStrategy.buildAllStrategyPermutations(...)`。
- 在此包中的新公共类/构造方法中添加 `@since <current-version-without-SNAPSHOT>`。
