# K 线图指标规范

- 每根 K 线图模式指标在无法评估的索引上分别延伸 `CachedIndicator<Boolean>`并返回 `false`。
- 重用该包中现有的辅助指标（例如 `CandleBodyIndicator`、`CandleRangeIndicator`、`UpperShadowIndicator`、`LowerShadowIndicator`），而不是重复计算。`CandleBodyIndicator`提供身体大小（`|close - open|`）；传统的带符号 `RealBodyIndicator`已被弃用——建议使用 `Bar#isBullish()`/`Bar#isBearish()`来表示方向。
- 提供一个默认构造方法，带有合理的默认参数；还有一个额外的构造方法，用于暴露所有可调节的阈值。
- 文档中特定模式的默认设置直接体现在类级别的 Javadoc 中，其中至少引用了一个外部资源，该资源解释了该模式。
- 在可行的情况下，应尽量将字段设为私有（即不使用 `final`），而当局部变量的类型很明确时，则优先使用 `final var`。
