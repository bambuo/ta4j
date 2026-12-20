/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import org.ta4j.core.num.Num;

/**
 * {@link Bar} 的扩展版本，用于实时分析，可追踪交易侧和流动性分解情况。
 *
 * <p>
 * 考虑到成交量和流动性因素的值是可以选择的，因为交易所可能不会为每一笔交易都提供这些数值。当 {@link #hasSideData()} 或
 * {@link #hasLiquidityData()} 等于 {@code false} 时，相应的获取函数会返回零值。
 *
 * @since 0.22.2
 */
public interface RealtimeBar extends Bar {

    /**
     * 交易的激进执行方
     *
     * @since 0.22.2
     */
    enum Side {
        BUY, SELL
    }

    /**
     * 交易的流动性分类。
     *
     * @since 0.22.2
     */
    enum Liquidity {
        MAKER, TAKER
    }

    /**
     * @return {@code true} 如果至少有一个包含侧面信息的交易被汇总到这根 K 线中
     *
     * @since 0.22.2
     */
    boolean hasSideData();

    /**
     * @return {@code true} 如果至少有一个具有流动性信息的交易被汇总到这根 K 线中
     *
     * @since 0.22.2
     */
    boolean hasLiquidityData();

    /**
     * @return 买方成交量
     *
     * @since 0.22.2
     */
    Num getBuyVolume();

    /**
     * @return 卖方成交量
     *
     * @since 0.22.2
     */
    Num getSellVolume();

    /**
     * @return 买方交易金额
     *
     * @since 0.22.2
     */
    Num getBuyAmount();

    /**
     * @return 卖方交易金额
     *
     * @since 0.22.2
     */
    Num getSellAmount();

    /**
     * @return 买方订单数量
     *
     * @since 0.22.2
     */
    long getBuyTrades();

    /**
     * @return 卖方交易数量
     *
     * @since 0.22.2
     */
    long getSellTrades();

    /**
     * @return 做市商端的成交量。
     *
     * @since 0.22.2
     */
    Num getMakerVolume();

    /**
     * @return 庄家端的成交量。
     *
     * @since 0.22.2
     */
    Num getTakerVolume();

    /**
     * @return 做市商端的交易金额。
     *
     * @since 0.22.2
     */
    Num getMakerAmount();

    /**
     * @return 庄家端的交易金额。
     *
     * @since 0.22.2
     */
    Num getTakerAmount();

    /**
     * @return 做市商一侧的交易数量
     *
     * @since 0.22.2
     */
    long getMakerTrades();

    /**
     * @return 止损交易的数量
     *
     * @since 0.22.2
     */
    long getTakerTrades();

    /**
     * 添加具有可选边侧和流动性分类的交易。
     *
     * @param tradeVolume 成交量
     * @param tradePrice  交易价格
     * @param side        攻击方侧（可选）
     * @param liquidity   流动性分类（可选）
     *
     * @since 0.22.2
     */
    void addTrade(Num tradeVolume, Num tradePrice, Side side, Liquidity liquidity);
}
