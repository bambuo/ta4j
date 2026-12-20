/*
 * SPDX-License-Identifier: MIT
 */
/**
 * Elliott 波型波段检测及波段结构相关工具。
 *
 * <p>
 * 使用此包在下游的 Elliott 情景生成和验证之前配置波段提取行为。 这里的类型包括检测器、配置、枢轴点以及过滤器支持类型，而不是第一级
 * {@link org.ta4j.core.Indicator} 的实现；第一级指标仍然遵循 {@code *Indicator} 的命名规范。
 * ZigZag
 * 和分形检测器可以捕捉到急剧或固定窗口的转折点，{@link org.ta4j.core.analysis.elliott.swing.SlopeChangeSwingDetector}
 * 则针对圆滑的转折点，而宽容的复合检测则能够在不需要精确的分支点录一致性的情况下实现多数共识。
 * </p>
 */
package org.ta4j.core.analysis.elliott.swing;
