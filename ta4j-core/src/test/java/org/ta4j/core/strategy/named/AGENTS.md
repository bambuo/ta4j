# `org.ta4j.core.strategy.named`测试的代理指令

关注 `ta4j-core/src/test/java/AGENTS.md`以获取全球测试政策信息；此文件增加了特定策略的覆盖要求。

## 覆盖重点

- 镜像构造方法合同：测试 `(BarSeries, String...)`便捷构造和完全类型化构造。
- 验证序列化标签遵循 `<SimpleName>_<param...>`标准。
- 添加针对参数列表格式错误/参数不足的情况的负面测试。

## 对齐检查

- 确保固定设施和期望能够反映积极的确认行为（`IllegalArgumentException`路径）。
- 当引入新的公共策略 API 时，请验证相应的生产类文件是否包含 `@since`标签。
