/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.time.Duration;
import java.time.Instant;

import org.ta4j.core.num.Num;

/**
 * 用于绘制单个 OHLCV K 线的工具
 *
 * <p>
 * 在回测中，典型的用法是设置周期/时间以及 OHLCV 字段，并调用 {@link #add()}。对于实时交易数据摄取，建议使用系列级摄取 API，如
 * {@link ConcurrentBarSeries#ingestTrade(java.time.Instant, Number, Number)}，以确保滚动逻辑的一致性。
 * </p>
 */
public interface BarBuilder {
    /**
     * @param timePeriod 时间段（如果已给出 {@link #beginTime(Instant)} 和
     *                   {@link #endTime(Instant)} 则可选）
     * @return {@code this}
     */
    BarBuilder timePeriod(Duration timePeriod);

    /**
     * @param beginTime K 线周期的开始时间（如果指定了 {@link #endTime(Instant)}，则此为可选参数）
     * @return {@code this}
     */
    BarBuilder beginTime(Instant beginTime);

    /**
     * @param endTime K 线周期结束时间（如果指定了 {@link #beginTime(Instant)}，则可选）
     * @return {@code this}
     */
    BarBuilder endTime(Instant endTime);

    /**
     * @param openPrice 该周期的开盘价
     * @return {@code this}
     */
    BarBuilder openPrice(Num openPrice);

    /**
     * @param openPrice 该周期的开盘价
     * @return {@code this}
     */
    BarBuilder openPrice(Number openPrice);

    /**
     * @param openPrice 该周期的开盘价
     * @return {@code this}
     */
    BarBuilder openPrice(String openPrice);

    /**
     * @param highPrice 该 K 线周期的最高价
     * @return {@code this}
     */
    BarBuilder highPrice(Number highPrice);

    /**
     * @param highPrice 该 K 线周期的最高价
     * @return {@code this}
     */
    BarBuilder highPrice(String highPrice);

    /**
     * @param highPrice 该 K 线周期的最高价
     * @return {@code this}
     */
    BarBuilder highPrice(Num highPrice);

    /**
     * @param lowPrice 该 K 线周期的最低价
     * @return {@code this}
     */
    BarBuilder lowPrice(Num lowPrice);

    /**
     * @param lowPrice 该 K 线周期的最低价
     * @return {@code this}
     */
    BarBuilder lowPrice(Number lowPrice);

    /**
     * @param lowPrice 该 K 线周期的最低价
     * @return {@code this}
     */
    BarBuilder lowPrice(String lowPrice);

    /**
     * @param closePrice 该周期的收盘价
     * @return {@code this}
     */
    BarBuilder closePrice(Num closePrice);

    /**
     * @param closePrice 该周期的收盘价
     * @return {@code this}
     */
    BarBuilder closePrice(Number closePrice);

    /**
     * @param closePrice 该周期的收盘价
     * @return {@code this}
     */
    BarBuilder closePrice(String closePrice);

    /**
     * @param volume 该周期的总成交量
     * @return {@code this}
     */
    BarBuilder volume(Num volume);

    /**
     * @param volume 该周期的总成交量
     * @return {@code this}
     */
    BarBuilder volume(Number volume);

    /**
     * @param volume 该周期的总成交量
     * @return {@code this}
     */
    BarBuilder volume(String volume);

    /**
     * @param amount K 线期间的总交易金额（如果为 {@code null}，则通过 {@code closePrice * volume}
     *               计算）
     * @return {@code this}
     */
    BarBuilder amount(Num amount);

    /**
     * @param amount K 线期间的总交易金额（如果为 {@code null}，则通过 {@code closePrice * volume}
     *               计算）
     * @return {@code this}
     */
    BarBuilder amount(Number amount);

    /**
     * @param amount K 线期间的总交易金额（如果为 {@code null}，则通过 {@code closePrice * volume}
     *               计算）
     * @return {@code this}
     */
    BarBuilder amount(String amount);

    /**
     * @param trades 该周期的成交笔数
     * @return {@code this}
     */
    BarBuilder trades(long trades);

    /**
     * @param trades 该周期的成交笔数
     * @return {@code this}
     */
    BarBuilder trades(String trades);

    /**
     * 通过交易事件更新构建器，并根据需要添加或更新 K 线、指标、索引和持仓信息。
     *
     * @param time        交易时间戳（UTC）
     * @param tradeVolume 成交量
     * @param tradePrice  交易价格
     *
     * @since 0.22.2
     */
    default void addTrade(Instant time, Num tradeVolume, Num tradePrice) {
        throw new UnsupportedOperationException("Trade ingestion not supported by " + getClass().getSimpleName());
    }

    /**
     * 通过交易事件更新构建器，并根据需要添加或更新 K 线、指标、索引和持仓信息。
     *
     * @param time        交易时间戳（UTC）
     * @param tradeVolume 成交量
     * @param tradePrice  交易价格
     * @param side        攻击方侧（可选）
     * @param liquidity   流动性分类（可选）
     *
     * @since 0.22.2
     */
    default void addTrade(Instant time, Num tradeVolume, Num tradePrice, RealtimeBar.Side side,
            RealtimeBar.Liquidity liquidity) {
        addTrade(time, tradeVolume, tradePrice);
    }

    /**
     * @param barSeries 用于添加 K 线的数据序列
     * @return {@code this}
     */
    BarBuilder bindTo(BarSeries barSeries);

    /**
     * @return 由获取的数据生成的 K 线
     */
    Bar build();

    /**
     * 构建具有 {@link #build()} 的 K 线，并将其添加到序列中
     */
    void add();
}
