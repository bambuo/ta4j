/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 隐藏的预测状态合同和数据记录。
 * <p>
 * 状态指标可以估计潜在的输入，例如滚动收益率均值和波动率，这些指标可以通过不依赖于特定估计器实现的方式被预测。 {@link ForecastState}
 * 仅提供索引和稳定性生命周期； {@link ReturnMomentState} 构成了经过验证的、具有表示意识的
 * {@link ReturnMoments}，用于收益率模型。 基于收益率的估计器实现了
 * {@link ReturnForecastStateIndicator} 功能。 特征提取器在距离和回归模型使用的原始边界之前发布
 * {@link ForecastFeatureSchema}。 {@link RoughVolatilityForecastState}
 * 展示了丰富状态的结构模式：共性元素可以重复使用，而模型特定的粗糙度、成交量以及时间范围变化字段则保持类型化且不可更改。
 * {@link OnlineChangePointForecastState} 将相同的组合模式应用于窗口限定的最近变更概率和不可变的、类型化的
 * {@link RunLengthPosterior} 摘要，而不会暴露过滤器的内部数组。
 * {@link KinematicKalmanForecastState}
 * 发布了一个简洁的对称位置/速度协方差加决策指数噪声，用于因果价格水平预测，而不采用特定于收益率的状态契约。
 *
 * @since 0.22.9
 */
package org.ta4j.core.indicators.forecast.state;
