/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.zigzag;

import org.ta4j.core.num.Num;

/**
 * 不可变状态对象，表示在给定 K 线索引时 ZigZag 模式的当前状态。
 * <p>
 * 这个类封装了追踪 ZigZag 模式进展所需的所有信息，包括最近确认的波动最高点和最低点、当前趋势方向，以及正在追踪的当前极端点。
 * <p>
 * 状态由 {@link ZigZagStateIndicator} 在处理系列中的每根 K 线时更新，跟踪价格走势并在反转超过指定阈值时确认转折点。
 *
 * @see ZigZagStateIndicator
 * @since 0.20
 */
public final class ZigZagState {

    private final int lastHighIndex;
    private final Num lastHighPrice;

    private final int lastLowIndex;
    private final Num lastLowPrice;

    private final ZigZagTrend trend;
    private final int lastExtremeIndex;
    private final Num lastExtremePrice;
    private final Num lastExtremeReversalAmount;
    private final int initialHighIndex;
    private final Num initialHighPrice;
    private final Num initialHighReversalAmount;
    private final int initialLowIndex;
    private final Num initialLowPrice;
    private final Num initialLowReversalAmount;

    /**
     * 构建一个新的 ZigZagState。
     *
     * @param lastHighIndex    最近一次确认的高点对应的 K 线指标索引，如果尚未确认高点，则使用 {@code -1}
     * @param lastHighPrice    最近一次确认的高点价格，如果尚未确认高点，则记为 {@code null}
     * @param lastLowIndex     最近确认的最低点所对应的 K 线索引，如果尚未确认最低点，则使用 {@code -1}
     * @param lastLowPrice     最近一次确认的最低价，如果尚未确认最低价，则记为 {@code null}
     * @param trend            正在追踪的当前趋势方向
     * @param lastExtremeIndex 当前极端点（即上升趋势中的最高点或下降趋势中的最低点）的 K 线指标，该点可能成为确认的转折点
     * @param lastExtremePrice 当前极端点的价格值
     */
    public ZigZagState(int lastHighIndex, Num lastHighPrice, int lastLowIndex, Num lastLowPrice, ZigZagTrend trend,
            int lastExtremeIndex, Num lastExtremePrice) {
        this(lastHighIndex, lastHighPrice, lastLowIndex, lastLowPrice, trend, lastExtremeIndex, lastExtremePrice,
                lastExtremeIndex, lastExtremePrice, lastExtremeIndex, lastExtremePrice, null, null, null);
    }

    ZigZagState(int lastHighIndex, Num lastHighPrice, int lastLowIndex, Num lastLowPrice, ZigZagTrend trend,
            int lastExtremeIndex, Num lastExtremePrice, int initialHighIndex, Num initialHighPrice, int initialLowIndex,
            Num initialLowPrice, Num lastExtremeReversalAmount, Num initialHighReversalAmount,
            Num initialLowReversalAmount) {
        this.lastHighIndex = lastHighIndex;
        this.lastHighPrice = lastHighPrice;
        this.lastLowIndex = lastLowIndex;
        this.lastLowPrice = lastLowPrice;
        this.trend = trend;
        this.lastExtremeIndex = lastExtremeIndex;
        this.lastExtremePrice = lastExtremePrice;
        this.lastExtremeReversalAmount = lastExtremeReversalAmount;
        this.initialHighIndex = initialHighIndex;
        this.initialHighPrice = initialHighPrice;
        this.initialHighReversalAmount = initialHighReversalAmount;
        this.initialLowIndex = initialLowIndex;
        this.initialLowPrice = initialLowPrice;
        this.initialLowReversalAmount = initialLowReversalAmount;
    }

    /**
     * 返回最近一次确认波段高点的 K 线索引。
     *
     * @return 最近一次确认的高点对应的 K 线指标索引，如果尚未确认高点，则使用 {@code -1}
     */
    public int getLastHighIndex() {
        return lastHighIndex;
    }

    /**
     * 返回最近确认的高点时的价格值。
     *
     * @return 最近一次确认的高点价格，如果尚未确认高点，则记为 {@code null}
     */
    public Num getLastHighPrice() {
        return lastHighPrice;
    }

    /**
     * 返回最近一次确认的低点对应的 K 线索引。
     *
     * @return 最近确认的最低点所对应的 K 线索引，如果尚未确认最低点，则使用 {@code -1}
     */
    public int getLastLowIndex() {
        return lastLowIndex;
    }

    /**
     * 返回最近确认过的 Swing-Low 的价格值。
     *
     * @return 最近一次确认的最低价，如果尚未确认最低价，则记为 {@code null}
     */
    public Num getLastLowPrice() {
        return lastLowPrice;
    }

    /**
     * 返回 ZigZag 算法正在跟踪的当前趋势方向。
     *
     * @return 当前趋势方向（上涨、下跌或未定义）
     */
    public ZigZagTrend getTrend() {
        return trend;
    }

    /**
     * 返回当前被追踪的极端点的 K 线索引。
     * <p>
     * 极端点是指上涨趋势中的最高点、下跌趋势中的最低点，或是最近新增的明确候选点，而初始趋势尚未确定。如果价格至少反转到反转阈值，该点可能会成为确认的波段高点或低点。
     *
     * @return 当前极端点的 K 线指标索引
     */
    public int getLastExtremeIndex() {
        return lastExtremeIndex;
    }

    /**
     * 返回当前被追踪的极端点处的价格值。
     * <p>
     * 极端点是指上涨趋势中的最高点、下跌趋势中的最低点，或是最近新增的明确候选点，而初始趋势尚未确定。如果价格至少反转到反转阈值，该点可能会成为确认的波段高点或低点。
     *
     * @return 当前极端点的价格值
     */
    public Num getLastExtremePrice() {
        return lastExtremePrice;
    }

    /**
     * 返回被锁定在活跃极端位置的逆转幅度。
     *
     * <p>
     * 在下一个状态评估中，新的分支会延迟地解析这个值。当阈值源在极端 K
     * 线处仍在升温时，会保留第一个较晚的有限正值。这样可以防止升温值永久性地阻塞确认过程，同时使已确定的阈值在整个候选过程中保持稳定。
     *
     * @return 活跃反转金额，或 {@code null}，直至其明确。
     * @since 0.23.1
     */
    public Num getLastExtremeReversalAmount() {
        return lastExtremeReversalAmount;
    }

    int getInitialHighIndex() {
        return initialHighIndex;
    }

    Num getInitialHighPrice() {
        return initialHighPrice;
    }

    Num getInitialHighReversalAmount() {
        return initialHighReversalAmount;
    }

    int getInitialLowIndex() {
        return initialLowIndex;
    }

    Num getInitialLowPrice() {
        return initialLowPrice;
    }

    Num getInitialLowReversalAmount() {
        return initialLowReversalAmount;
    }
}
