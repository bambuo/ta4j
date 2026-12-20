/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 预测指标中共享的可交换蒙特卡洛采样技术。
 * <p>
 * A {@link org.ta4j.core.analysis.montecarlo.MonteCarloMethod} 仅负责终端样本生成：它仅从
 * {@link org.ta4j.core.analysis.montecarlo.MonteCarloContext#random() context
 * random generator}中抽取随机性，并返回累积的终端收益率，或者当技术无法生成可用的样本集时，使用 {@code null}。
 * {@code org.ta4j.core.indicators.forecast}
 * 中的调用引擎持续进行门控操作、回溯窗口的构建、种子值设定、分位数计算以及价格映射。 由外国 {@code NumFactory}
 * 产生的样本在汇总之前会被强制转换为系列格式。
 * <p>
 * 股票递归冲击路径方案存在于
 * {@link org.ta4j.core.analysis.montecarlo.ShockPathMonteCarloMethod}
 * 中，而共轭贝叶斯替代方案则存在于
 * {@link org.ta4j.core.analysis.montecarlo.NormalInverseGammaForecastMethod} 中。
 * 这些技术通过 {@link org.ta4j.core.analysis.montecarlo.MonteCarloMethod}
 * 的默认方法（如合并、近期波动放大、学生t 尾分布）和
 * {@link org.ta4j.core.analysis.montecarlo.NormalInverseGammaForecastMethod#overResiduals(org.ta4j.core.analysis.montecarlo.MonteCarloMethod)}
 * 的后期参数不确定性来组合，后者是另一种技术中残差形状的不确定性处理方法。
 *
 * @since 0.24.2
 */
package org.ta4j.core.analysis.montecarlo;
