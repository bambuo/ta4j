/*
 * SPDX-License-Identifier: MIT
 */
/**
 * {@link org.ta4j.core.num.Num Num} 接口以及 {@link org.ta4j.core.num.NaN
 * NaN}、{@link org.ta4j.core.num.DoubleNum DoubleNum}和
 * {@link org.ta4j.core.num.DecimalNum PrecisionNum} 的实现。
 *
 * <p>
 * {@link org.ta4j.core.num.Num Num interface} 允许在
 * {@link org.ta4j.core.BarSeries BarSeries}、{@link org.ta4j.core.Bar
 * Bars}、{@link org.ta4j.core.Indicator Indicators}和
 * {@link org.ta4j.core.criteria.AbstractAnalysisCriterion
 * AnalysisCriterions}中使用不同的代理（Double、{@link java.math.BigDecimal
 * BigDecimal}等）进行存储和计算。
 *
 * <p>
 * 用于值验证的实用方法：
 * <ul>
 * <li>{@link org.ta4j.core.num.Num#isNaNOrNull(Num)} - 检查值是否为空或 NaN</li>
 * <li>{@link org.ta4j.core.num.Num#isValid(Num)} - 检查一个值是否有效（既非 null 也非
 * NaN），{@code isNaNOrNull()} 的逻辑补数</li>
 * <li>{@link org.ta4j.core.num.Num#isFinite(Num)} -
 * 检查一个值是否有效，且不是由原始数据类型表示的无穷大值，同时保留具有有限精度值的情况。</li>
 * </ul>
 */
package org.ta4j.core.num;
