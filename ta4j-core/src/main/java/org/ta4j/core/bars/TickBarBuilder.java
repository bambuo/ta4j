/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.bars;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Consumer;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import org.ta4j.core.Bar;
import org.ta4j.core.BarBuilder;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBar;
import org.ta4j.core.BaseRealtimeBar;
import org.ta4j.core.RealtimeBar;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 一根 K 线样本是在固定数量的 K 线之后采集的。
 */
@SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW", justification = "Fail-fast validation of tick count is a documented constructor contract; subclassing remains supported.")
public class TickBarBuilder implements BarBuilder {

    private final NumFactory numFactory;
    private final boolean realtimeBars;
    private final int tickCount;
    private int passedTicksCount;
    private Consumer<Bar> barAppender;
    private Duration timePeriod;
    private Instant beginTime;
    private Instant endTime;
    private Num volume;
    private Num openPrice;
    private Num highPrice;
    private Num closePrice;
    private Num lowPrice;
    private Num amount;
    private long trades;
    private Num buyVolume;
    private Num sellVolume;
    private Num buyAmount;
    private Num sellAmount;
    private long buyTrades;
    private long sellTrades;
    private boolean hasSideData;
    private Num makerVolume;
    private Num takerVolume;
    private Num makerAmount;
    private Num takerAmount;
    private long makerTrades;
    private long takerTrades;
    private boolean hasLiquidityData;

    /**
     * 一种用于构建新的 {@link BaseBar} 的构建器，带有 {@link DoubleNumFactory}
     *
     * @param tickCount 创建新 K 线所需的刻度数量； 必须为正值
     * @throws IllegalArgumentException 如果 {@code tickCount} 不为正
     */
    public TickBarBuilder(final int tickCount) {
        this(DoubleNumFactory.getInstance(), tickCount, false);
    }

    /**
     * 一个构建者，用于构建新的 {@link BaseBar}
     *
     * @param numFactory 支持数值工厂
     * @param tickCount  创建新 K 线所需的刻度数量； 必须为正值
     * @throws IllegalArgumentException 如果 {@code tickCount} 不为正
     * @throws NullPointerException     如果 {@code numFactory} 等于 {@code null}
     */
    public TickBarBuilder(final NumFactory numFactory, final int tickCount) {
        this(numFactory, tickCount, false);
    }

    /**
     * 用于构建新的 {@link BaseBar} 或 {@link BaseRealtimeBar} 的构建工具
     *
     * @param numFactory   支持数值工厂
     * @param tickCount    创建新 K 线所需的刻度数量； 必须为正值
     * @param realtimeBars {@code true} 用于构建 {@link BaseRealtimeBar} 实例
     *
     * @throws IllegalArgumentException 如果 {@code tickCount} 不为正
     * @throws NullPointerException     如果 {@code numFactory} 等于 {@code null}
     * @since 0.22.0
     */
    public TickBarBuilder(final NumFactory numFactory, final int tickCount, final boolean realtimeBars) {
        if (tickCount <= 0) {
            throw new IllegalArgumentException("tickCount must be positive");
        }
        this.numFactory = Objects.requireNonNull(numFactory, "numFactory");
        this.realtimeBars = realtimeBars;
        this.tickCount = tickCount;
        reset();
    }

    @Override
    public BarBuilder timePeriod(final Duration timePeriod) {
        this.timePeriod = this.timePeriod == null ? timePeriod : this.timePeriod.plus(timePeriod);
        return this;
    }

    @Override
    public BarBuilder beginTime(final Instant beginTime) {
        this.beginTime = beginTime;
        return this;
    }

    @Override
    public BarBuilder endTime(final Instant endTime) {
        this.endTime = endTime;
        return this;
    }

    @Override
    public BarBuilder openPrice(final Num openPrice) {
        throw new IllegalArgumentException("TickBar can only be built from closePrice");
    }

    @Override
    public BarBuilder openPrice(final Number openPrice) {
        throw new IllegalArgumentException("TickBar can only be built from closePrice");
    }

    @Override
    public BarBuilder openPrice(final String openPrice) {
        throw new IllegalArgumentException("TickBar can only be built from closePrice");
    }

    @Override
    public BarBuilder highPrice(final Number highPrice) {
        throw new IllegalArgumentException("TickBar can only be built from closePrice");
    }

    @Override
    public BarBuilder highPrice(final String highPrice) {
        throw new IllegalArgumentException("TickBar can only be built from closePrice");
    }

    @Override
    public BarBuilder highPrice(final Num highPrice) {
        throw new IllegalArgumentException("TickBar can only be built from closePrice");
    }

    @Override
    public BarBuilder lowPrice(final Num lowPrice) {
        throw new IllegalArgumentException("TickBar can only be built from closePrice");
    }

    @Override
    public BarBuilder lowPrice(final Number lowPrice) {
        throw new IllegalArgumentException("TickBar can only be built from closePrice");
    }

    @Override
    public BarBuilder lowPrice(final String lowPrice) {
        throw new IllegalArgumentException("TickBar can only be built from closePrice");
    }

    @Override
    public BarBuilder closePrice(final Num tickPrice) {
        closePrice = tickPrice;
        if (openPrice == null) {
            openPrice = tickPrice;
        }

        highPrice = highPrice.max(tickPrice);
        lowPrice = lowPrice.min(tickPrice);

        return this;
    }

    @Override
    public BarBuilder closePrice(final Number closePrice) {
        return closePrice(numFactory.numOf(closePrice));
    }

    @Override
    public BarBuilder closePrice(final String closePrice) {
        return closePrice(numFactory.numOf(closePrice));
    }

    @Override
    public BarBuilder volume(final Num volume) {
        this.volume = this.volume.plus(volume);
        return this;
    }

    @Override
    public BarBuilder volume(final Number volume) {
        volume(this.numFactory.numOf(volume));
        return this;
    }

    @Override
    public BarBuilder volume(final String volume) {
        volume(this.numFactory.numOf(volume));
        return this;
    }

    @Override
    public BarBuilder amount(final Num amount) {
        this.amount = this.amount == null ? amount : this.amount.plus(amount);
        return this;
    }

    @Override
    public BarBuilder amount(final Number amount) {
        amount(this.numFactory.numOf(amount));
        return this;
    }

    @Override
    public BarBuilder amount(final String amount) {
        amount(this.numFactory.numOf(amount));
        return this;
    }

    @Override
    public BarBuilder trades(final long trades) {
        this.trades += trades;
        return this;
    }

    @Override
    public BarBuilder trades(final String trades) {
        trades(Long.parseLong(trades));
        return this;
    }

    @Override
    public TickBarBuilder bindTo(final BarSeries barSeries) {
        this.barAppender = Objects.requireNonNull(barSeries)::addBar;
        return this;
    }

    /**
     * 绑定类似 {@link #bindTo(BarSeries)}，但不保留系列的可访问性，适用于由工厂缓存的构建器，这些缓存可能超过系列的生命周期。
     */
    TickBarBuilder bindWeaklyTo(final BarSeries barSeries) {
        this.barAppender = SeriesBuilderCache.weakAppender(barSeries);
        return this;
    }

    /**
     * 在当前 TickK 线中插入一个交易记录，并在达到阈值后附加该 K 线。
     *
     * @param time        交易时间戳（UTC）
     * @param tradeVolume 成交量
     * @param tradePrice  交易价格
     *
     * @since 0.22.0
     */
    @Override
    public void addTrade(final Instant time, final Num tradeVolume, final Num tradePrice) {
        addTrade(time, tradeVolume, tradePrice, null, null);
    }

    /**
     * 在当前 TickK 线中插入一个交易记录，并在达到阈值后附加该 K 线。
     *
     * @param time        交易时间戳（UTC）
     * @param tradeVolume 成交量
     * @param tradePrice  交易价格
     * @param side        攻击方侧（可选）
     * @param liquidity   流动性分类（可选）
     *
     * @since 0.22.0
     */
    @Override
    public void addTrade(final Instant time, final Num tradeVolume, final Num tradePrice, final RealtimeBar.Side side,
            final RealtimeBar.Liquidity liquidity) {
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(tradeVolume, "tradeVolume");
        Objects.requireNonNull(tradePrice, "tradePrice");
        ensureRealtimeTracking(side, liquidity);
        if (endTime != null && time.isBefore(endTime)) {
            throw new IllegalArgumentException(
                    String.format("Trade time %s is before current bar end time %s", time, endTime));
        }
        if (beginTime == null) {
            beginTime = time;
        }
        endTime = time;
        closePrice(tradePrice);
        volume(tradeVolume);
        trades(1);
        recordRealtimeTrade(tradeVolume, tradePrice, side, liquidity);
        add();
    }

    /**
     * 根据每个交易时刻的修改情况，构建 K 线。
     *
     * @return 当前状态的快照
     */
    @Override
    public Bar build() {
        if (realtimeBars) {
            return new BaseRealtimeBar(timePeriod, beginTime, endTime, openPrice, highPrice, lowPrice, closePrice,
                    volume, amount, trades, buyVolume, sellVolume, buyAmount, sellAmount, buyTrades, sellTrades,
                    makerVolume, takerVolume, makerAmount, takerAmount, makerTrades, takerTrades, hasSideData,
                    hasLiquidityData, numFactory);
        }
        return new BaseBar(timePeriod, beginTime, endTime, openPrice, highPrice, lowPrice, closePrice, volume, amount,
                trades);
    }

    @Override
    public void add() {
        if (++passedTicksCount % tickCount == 0) {
            if (amount == null && volume != null) {
                amount = closePrice.multipliedBy(volume);
            }

            boundBarAppender().accept(build());
            reset();
        }
    }

    Consumer<Bar> boundBarAppender() {
        return Objects.requireNonNull(barAppender, "barSeries");
    }

    private void reset() {
        final var zero = numFactory.zero();
        timePeriod = null;
        beginTime = null;
        endTime = null;
        openPrice = null;
        highPrice = zero;
        lowPrice = numFactory.numOf(Integer.MAX_VALUE);
        closePrice = null;
        amount = null;
        trades = 0;
        volume = zero;
        buyVolume = null;
        sellVolume = null;
        buyAmount = null;
        sellAmount = null;
        buyTrades = 0;
        sellTrades = 0;
        hasSideData = false;
        makerVolume = null;
        takerVolume = null;
        makerAmount = null;
        takerAmount = null;
        makerTrades = 0;
        takerTrades = 0;
        hasLiquidityData = false;
    }

    private void recordRealtimeTrade(final Num tradeVolume, final Num tradePrice, final RealtimeBar.Side side,
            final RealtimeBar.Liquidity liquidity) {
        if (side != null) {
            hasSideData = true;
            final Num tradeAmount = tradePrice.multipliedBy(tradeVolume);
            if (side == RealtimeBar.Side.BUY) {
                buyVolume = buyVolume == null ? tradeVolume : buyVolume.plus(tradeVolume);
                buyAmount = buyAmount == null ? tradeAmount : buyAmount.plus(tradeAmount);
                buyTrades++;
            } else {
                sellVolume = sellVolume == null ? tradeVolume : sellVolume.plus(tradeVolume);
                sellAmount = sellAmount == null ? tradeAmount : sellAmount.plus(tradeAmount);
                sellTrades++;
            }
        }

        if (liquidity != null) {
            hasLiquidityData = true;
            final Num tradeAmount = tradePrice.multipliedBy(tradeVolume);
            if (liquidity == RealtimeBar.Liquidity.MAKER) {
                makerVolume = makerVolume == null ? tradeVolume : makerVolume.plus(tradeVolume);
                makerAmount = makerAmount == null ? tradeAmount : makerAmount.plus(tradeAmount);
                makerTrades++;
            } else {
                takerVolume = takerVolume == null ? tradeVolume : takerVolume.plus(tradeVolume);
                takerAmount = takerAmount == null ? tradeAmount : takerAmount.plus(tradeAmount);
                takerTrades++;
            }
        }
    }

    private void ensureRealtimeTracking(final RealtimeBar.Side side, final RealtimeBar.Liquidity liquidity) {
        if (!realtimeBars && (side != null || liquidity != null)) {
            throw new IllegalStateException("Realtime trade data requires a realtime bar builder");
        }
    }
}
