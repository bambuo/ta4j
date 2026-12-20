/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 预测预测合约、摘要值和点数适配器。
 * <p>
 * 预测指标将一种隐藏状态转化为未来的 {@link Forecast} 摘要。 点适配器将一个摘要字段，如中位数或分位数，作为规则与指标构成的正常
 * {@code Indicator<Num>} 进行展示。 {@link ForecastSupport} 区分不可用、经验性以及分析性分布。 兼容性
 * {@link Forecast#sampleCount()} 访问器仅提供经验性支持；估计器训练和校准观察结果仍属于模型元数据。
 * 因此，模拟投影会报告选定的邻近元素数量，而滚动的保形包装则能保持基础支撑不变。
 *
 * @since 0.22.9
 */
package org.ta4j.core.indicators.forecast.projection;
