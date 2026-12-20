/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 艾略特波浪分析指标
 *
 * <p>
 * 艾略特波浪理论，由拉尔夫·纳尔逊·艾略特提出，是一种技术分析方法，用于识别市场价格波动中的重复模式。
 * 该理论认为，市场价格会按照可预测的波浪模式波动，这些模式反映了投资者的心理和情绪。
 *
 * <p>
 * 该软件包提供了一整套用于自动化艾略特波浪分析的指标，包括：
 * <ul>
 * <li><b>波的检测与计数</b>:
 * {@link org.ta4j.core.indicators.elliott.ElliottSwingIndicator}
 * 根据波段拐点数据生成艾略特波浪形态，{@link org.ta4j.core.indicators.elliott.ElliottWaveCountIndicator}
 * 统计当前形态中的波浪数量，而
 * {@link org.ta4j.core.indicators.elliott.ElliottSwingCompressor}
 * 则对波浪进行过滤和压缩，以识别波浪结构。</li>
 * <li><b>阶段识别</b>：
 * {@link org.ta4j.core.indicators.elliott.ElliottPhaseIndicator} 用于追踪当前波浪阶段（冲动浪
 * 1-5，修正浪A-B-C），其中 {@link org.ta4j.core.indicators.elliott.ElliottPhase}
 * 代表具有度数信息的波浪阶段。</li>
 * <li><b>斐波那契分析</b>:
 * {@link org.ta4j.core.indicators.elliott.ElliottRatioIndicator}
 * 计算波浪之间的斐波那契回调/延伸比率，{@link org.ta4j.core.indicators.elliott.ElliottFibonacciValidator}
 * 提供连续的接近度评分，而
 * {@link org.ta4j.core.indicators.elliott.ElliottConfluenceIndicator}
 * 则识别出多个斐波那契比率汇聚的价格水平。</li>
 * <li><b>通道投影</b>：
 * {@link org.ta4j.core.indicators.elliott.ElliottChannelIndicator}
 * 为波浪验证而生成平行趋势通道，其中 {@link org.ta4j.core.indicators.elliott.ElliottChannel}
 * 代表通道的边界。</li>
 * <li><b>基于情景的分析</b>：
 * {@link org.ta4j.core.indicators.elliott.ElliottScenarioIndicator}
 * 以置信度得分对多个可能的波浪解释进行生成。
 * {@link org.ta4j.core.indicators.elliott.ElliottConfidenceScorer}
 * 根据加权因素计算置信度，而 {@link org.ta4j.core.indicators.elliott.ElliottScenarioSet}
 * 则保留排名后的替代方案。
 * {@link org.ta4j.core.indicators.elliott.ElliottTrendBiasIndicator}
 * 汇总了不同情景下的方向性偏好。
 * 在一分钟和五分钟的交易中，{@link org.ta4j.core.indicators.elliott.EmpiricalElliottWaveForecastIndicator}
 * 仅将之前观察到的看涨冲动情景转换为最相似的因果阶段分布；当历史数据中没有可识别的结构时，该模型仍然不稳定。</li>
 * <li><b>可插拔的一次性分析</b>：
 * {@link org.ta4j.core.indicators.elliott.ElliottWaveAnalysisRunner}
 * 负责波段检测、情景生成和置信度分析，其中 {@code org.ta4j.core.analysis.elliott.swing} 包含可插件的检测器，而
 * {@code org.ta4j.core.indicators.elliott.confidence}
 * 则包含分析辅助工具。最终，{@link org.ta4j.core.indicators.elliott.ElliottWaveAnalysisResult}
 * 会提供每度分析、排序后的情景以及分析元数据。 它还可以选择性地验证相邻等级之间的基础等级情景，并通过跨等级兼容性评分对结果进行重新排序。</li>
 * <li><b>无效化与预测</b>：
 * {@link org.ta4j.core.indicators.elliott.ElliottInvalidationIndicator}
 * 在波浪计数突破规范无效级别时发出标志，{@link org.ta4j.core.indicators.elliott.ElliottInvalidationLevelIndicator}
 * 返回特定的价格水平，而
 * {@link org.ta4j.core.indicators.elliott.ElliottProjectionIndicator}
 * 则提供基于斐波那契的技术目标。</li>
 * <li><b>外观层 API</b>:
 * {@link org.ta4j.core.indicators.elliott.ElliottWaveFacade} 提供了一个高级的
 * API，可以协调所有指标的配置，确保配置的一致性。</li>
 * </ul>
 *
 * <p>
 * <b>进入点</b>：当您希望以指标风格的方式，按根 K 线访问艾略特输出（阶段、比率、情景、无效化）时，使用
 * {@link org.ta4j.core.indicators.elliott.ElliottWaveFacade}。 当您需要一次性的分析流程时，请使用
 * {@link org.ta4j.core.indicators.elliott.ElliottWaveAnalysisRunner}。如果希望将基础度场景与支持度进行验证以减少歧义，也可以选择此选项。
 * 对于低持续时间的实时行情系列，配置运行器时请使用
 * {@link org.ta4j.core.indicators.elliott.ElliottLogicProfile#INTRADAY_LIVE}；
 * 其分析结果报告分别确认了终端波和临时终端波。 兼容的默认设置包括用于实时图表绘制的形成性终端波动。 需要确认检测器转折点才能执行的交易规则，可以使用
 * {@link org.ta4j.core.indicators.elliott.ElliottWaveAnalysisRunner.Builder#includeProvisionalTerminalSwing(boolean)}
 * 与 {@code false} 进行调用。 当交易规则需要基于经验性的阶段概率，而不是仅基于图表形成的计数时，使用
 * {@link org.ta4j.core.indicators.elliott.EmpiricalElliottWaveForecastIndicator}。
 * 其训练候选者总是先于决策条出现，其默认的 ATR 标准化特征适用于一分钟和五分钟 K 线。
 *
 * <p>
 * <b>入门指南</b>:
 * <p>
 * 使用艾略特波浪分析的最简单方式是通过
 * {@link org.ta4j.core.indicators.elliott.ElliottWaveFacade}：
 *
 * <pre>
 * // 使用基于分形的波段检测来创建外观层
 * ElliottWaveFacade facade = ElliottWaveFacade.fractal(series, 5, ElliottDegree.INTERMEDIATE);
 *
 * // 获取当前波浪阶段
 * ElliottPhase phase = facade.phase().getValue(index);
 *
 * // 检查斐波那契比率
 * ElliottRatio ratio = facade.ratio().getValue(index);
 *
 * // 能够自信地进行基于场景的分析
 * ElliottScenarioSet scenarios = facade.scenarios().getValue(index);
 * </pre>
 *
 * <p>
 * 所有指标都使用来自 {@link org.ta4j.core.indicators.RecentSwingIndicator} 实现（fractal 或
 * ZigZag）的波段拐点数据。系统通过 {@link org.ta4j.core.num.Num#isNaNOrNull(Num)} 和
 * {@link org.ta4j.core.num.Num#isValid(Num)} 将
 * {@link org.ta4j.core.num.DoubleNum} 和 NaN 的值视为无效，从而防止 NaN 的转折点、比率和目标值泄露到分析中。
 *
 * <p>
 * <b>关键概念</b>:
 * <ul>
 * <li><b>波度</b>： {@link org.ta4j.core.indicators.elliott.ElliottDegree}
 * 代表波浪度数（从 SUBMINUETTE 到 GRAND_SUPERCYCLE），并采用更高/更低度数的导航方法。</li>
 * <li><b>情景类型</b>： {@link org.ta4j.core.indicators.elliott.ScenarioType}
 * 对模式类型进行分类（如 IMPULSE、CORRECTIVE_ZIGZAG、CORRECTIVE_FLAT、CORRECTIVE_TRIANGLE
 * 等）。</li>
 * <li><b>信心评分</b>：信心评分由五个加权因素计算得出：斐波那契关系接近度（35%）、时间比例（20%）、交替质量（15%）、通道遵守情况（15%）以及结构完整性（15%）。</li>
 * </ul>
 *
 * @see <a href=
 *      "https://www.investopedia.com/terms/e/elliottwavetheory.asp">Investopedia:
 *      艾略特波浪理论</a>
 * @see org.ta4j.core.indicators.elliott.ElliottWaveFacade
 * @see org.ta4j.core.indicators.RecentSwingIndicator
 * @since 0.22.0
 */
package org.ta4j.core.indicators.elliott;
