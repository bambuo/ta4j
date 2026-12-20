# `org.ta4j.core.rules.named`的代理指令

## 构造方法

- 提供一个接受 `(BarSeries series, String... params)`的构造方法，以及强类型构造方法。
- 在 varargs 构造方法中解析参数，然后将其委托给主构造方法，以避免重复的规则构建逻辑。
- 应积极验证输入参数，并对参数格式错误发出包含信息的 `IllegalArgumentException`通知。
- 在传递给 `super(YourClass.class, params...)`的参数表达式中进行验证（静态帮助器），而不是在 `super(...)`之后进行验证：一个在超类构造方法之后抛出的构造方法会留下一个部分初始化的对象（SpotBugs `CT_CONSTRUCTOR_THROW`）。

## 注册表和标签合同

- 将每条命名规则注册到 `NamedRule.registerImplementation(YourClass.class)`中，以便标签查找能够解析出简单的名称。
- 在启动过程中，项目可能会调用 `NamedRule.initializeRegistry()`（默认值）或 `NamedRule.initializeRegistry("com.mycompany.rules")`进行数据包扫描。
- 规则标签必须以 `<SimpleName>_<param...>`的形式序列化。
- 将具体类别和标签参数传递给 `super(YourClass.class, params...)`；`NamedRule`用于构建标签。仅在不需要实例而需要标签时才使用 `NamedRule.buildLabel(...)`。
- 调用者根据其标签重新构建规则，其中 `NamedRule.fromLabel(series, label)`表示标签；将 `(BarSeries, String...)`构造方法设置为标签的完全逆函数。
- 确保标签包含所有对重建至关重要的数据。
