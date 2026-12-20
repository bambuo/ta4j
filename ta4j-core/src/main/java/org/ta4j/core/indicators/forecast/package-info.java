/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 预测指标与预测适配器。
 * <p>
 * 预测值是在一个决策索引上得出的，只能依赖于在该索引时或之前可获得的源数据。评估代码可能会将这些预测值与后来实现的 K
 * 线进行比较，但本套件中的预测指标在生成 {@code getValue(i)} 时不得读取未来的源值。
 * <p>
 * 该根包包含了用户通常实例化的主要预测指标：如
 * {@link org.ta4j.core.indicators.forecast.EwmaReturnForecastStateIndicator}
 * 这样的隐藏状态估计器，通过
 * {@link org.ta4j.core.indicators.forecast.RoughVolatilityForecastStateIndicator}
 * 表示更丰富的波动率状态，通过
 * {@link org.ta4j.core.indicators.forecast.OnlineChangePointForecastStateIndicator}
 * 表示贝叶斯制度状态，还有像
 * {@link org.ta4j.core.indicators.forecast.MonteCarloReturnProjectionIndicator}
 * 这样的投影指标，像
 * {@link org.ta4j.core.indicators.forecast.AnalogReturnProjectionIndicator}
 * 这样的状态条件性经验性预测，通过
 * {@link org.ta4j.core.indicators.forecast.RollingConformalForecastProjectionIndicator}
 * 表示滚动校准，以及通过
 * {@link org.ta4j.core.indicators.forecast.KinematicKalmanForecastStateIndicator}
 * 和
 * {@link org.ta4j.core.indicators.forecast.KinematicKalmanPriceForecastIndicator}
 * 表示的因果恒定速度状态和分析性价格预测，最后还有构造方法优先的模拟外观
 * {@link org.ta4j.core.indicators.forecast.MonteCarloPriceForecastIndicator}。
 * 框架合同、状态记录、点投影适配器以及明确的分析转换桥梁存在于 {@code state}、{@code projection} 和
 * {@code adapters} 子包中。 蒙特卡洛价格预测在总结之前会转换每个终端路径；仅摘要的转换被明确标记为分析近似。
 * 模拟候选者和符合性评分仅在它们的完整预测期限成熟后才能使用，同时保留了全包无展望合约的规定。
 * 累计收益率校准保留了语义收益率投影的契约性，而当无法扩展配置的尾部分位数时，符合性输出则无法获得。 在剧烈波动状态下，重新使用经典的 EWMA
 * 方法，并加入有界对数波状粗糙度、对数波动的变异性以及确定性的累积视界方差，同时不改变投影合约。
 * 运动学卡尔曼投影在设定的时间范围内，能够保持决策索引过程和测量噪声不变，因此一个缓存的相同 K 线状态可以适用于多个因果时间范围。
 *
 * @since 0.22.9
 */
package org.ta4j.core.indicators.forecast;
