# `org.ta4j.core.serialization`的代理指令

在更改组件描述符模式、JSON 序列化或重建逻辑时，请应用本指南。

## 模式不变式（必须保留）

- **指标**：`type`, 可选 `parameters`, 可选 `components`; 指标名称与序列号不重复。
- **规则**：`type`，必填；`label`，可选；`parameters`，可选；`components`。
- **策略**：`type`，必需；`label`，必需；`parameters`（包括 `unstableBars`），可选；`rules`，可选。
- 子字段名称必须严格遵循规范：
  - 策略使用 `rules`（进入/平仓对）。
  - 指标和规则使用 `components`。

## 类型检测与字段路由

- `ComponentSerialization.getComponentsFieldName()`应优先进行严格的类型检查（`Class` + `isAssignableFrom`）。
- 为未解决的类提供命名规范备用方案：
  - `*Strategy` -> `rules`
  - `*Indicator` / `*Rule` -> `components`
- 相同的决策路径控制着标签的发射和重建预期；保持各方法之间的行为一致性。

## 构造方法推理与重建

- 构造方法匹配必须包含所有描述符组件和所有 JSON 参数，以避免歧义。
- 在将数值原语转换为布尔参数之前，请先检查相关参数，以避免原语强制转换的错误。
- 保留枚举元数据键（`__enumType_*`），并避免其在构造方法参数匹配中出现的混淆。
- 规则重建应该直接从指标描述符中重建指标子项；不要依赖位置匹配。
- `ReconstructionContext`应该缓存策略级交叉引用所需的标记描述符，并对嵌套规则使用父上下文查找。

## 序列化约束条件

- 更倾向于在派生指标缓存中使用 `transient`，而不是在忽略列表中添加字段。
- 除非没有其他结构选项，否则不要修改 `IGNORED_CHILD_INDICATORS` / `IGNORED_CHILD_FIELDS`。
- 如果无法避免进入忽略列表，请明确记录该条目，并附上 `TODO`文档说明如何移除它。
- 描述符 `type`字符串不可信任：只能通过 `ComponentDescriptor.resolveSubtype`进行解析（绝不要使用单参数 `Class.forName`），并报告缺失的类别以及错误类型的类别，同时使用相同的消息进行通知。
- 除非有意引入破坏性变更，否则请保留旧的输入支持（`children`、`baseIndicators`）。

## 重构检查清单。

- 同时更新 `ComponentDescriptor`和 `ComponentSerialization`。
- 更新指标/规则/策略序列化器，并处理 `AbstractRule`名称。
- 更新测试中所有受影响的 JSON 配置项和预期值。
- 在模式键发生变化时，进行兼容性处理。

## 测试预期值

在开发过程中，您可以运行：

- `scripts/run-full-build-quiet.sh -pl ta4j-core`

在完成之前，请运行根目录下的完整仓库门控：

- `scripts/run-full-build-quiet.sh`

主要回归套件：

- `ComponentSerializationTest`
- `IndicatorSerializationTest`
- `RuleSerializationTest`
- `StrategySerializationTest`
- `RuleNameTest`

在更新往返断言时，优先使用通过 `RuleSerializationRoundTripTestSupport`进行的规范描述符比较，而不是使用易失性的原始 JSON 字符串相等性，尤其是在存在规范化的情况下。

## 常见故障分类。

- 错误的 `rules`与 `components`键 -> 检查 `ComponentSerialization`路由。
- 缺失或多余的标签 -> 核实指标标签的抑制与规则/策略标签要求之间的关系。
- 构造方法不匹配 -> 检查推理消耗顺序以及基本类型/枚举的处理方式。
- 回归测试在旧的配置环境下失败 -> 搜索/更新所有因模式变更而改变的 JSON 字面量。
