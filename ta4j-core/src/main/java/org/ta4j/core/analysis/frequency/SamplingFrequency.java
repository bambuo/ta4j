/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.frequency;

/**
 * 支持的返回采样粒度。
 *
 * <p>
 * 仅通过 {@link org.ta4j.core.BarSeries} 即可解析 K 线和时间相关的值。{@link #TRADE} 需要一个 API，该
 * API 还需要接收 {@link org.ta4j.core.TradingRecord}。
 *
 * @since 0.22.2
 */
public enum SamplingFrequency {
    BAR, SECOND, MINUTE, HOUR, DAY, WEEK, MONTH,

    /**
     * 每个包含的位置间隔返回一个样本。
     *
     * <p>
     * 使用可以检查持仓的分析指标，例如 {@link org.ta4j.core.criteria.SharpeRatioCriterion} 和
     * {@link org.ta4j.core.criteria.SortinoRatioCriterion}。那些只对 K 线索引进行分组的辅助工具，例如
     * {@link SamplingFrequencyIndexes}，会拒绝这个值，因为它们无法查看交易记录。
     *
     * @since 0.23.1
     */
    TRADE
}
