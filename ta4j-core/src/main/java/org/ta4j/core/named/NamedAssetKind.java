/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.named;

/**
 * 描述了拥有特定简称的 ta4j 组件系列。
 * <p>
 * 别名命名空间是专门为 Kind 特定的。例如，{@code SMA(7)} 可以命名一个单一指标，而 {@code SMA(7,21)}
 * 可以命名一个策略宏，而不会强制指标支持多输出值。
 *
 * @since 0.23.1
 */
public enum NamedAssetKind {

    /** 简写指标，例如 {@code SMA(7)}。 */
    INDICATOR,

    /** 规则简写，例如 {@code CrossedUp(SMA(7),SMA(21))}。 */
    RULE,

    /** 策略简写，例如 {@code SMA(7,21)}。 */
    STRATEGY,

    /** 分析指标的简写形式，例如 {@code NetProfit}。 */
    ANALYSIS_CRITERION
}
