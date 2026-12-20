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
 * 在固定数量的金额（= 价格 * 成交量）被交易后，会采样一个金额 K 线。
 */
@SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW", justification = "Fail-fast validation of amount threshold is a documented constructor contract; subclassing remains supported.")
public class AmountBarBuilder implements BarBuilder {

    private Num distinctVolume;
    private final Num amountThreshold;
    private final boolean setAmountByVolume;

    private final NumFactory numFactory;
    private final RemainderCarryOverPolicy carryOverPolicy;
    private final boolean realtimeBars;
    private Consumer<Bar> barAppender;
    private Duration timePeriod;
    private Instant beginTime;
    private Instant endTime;
    private Num openPrice;
    private Num highPrice;
    private Num lowPrice;
    private Num closePrice;
    private Num volume;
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
    private Num lastTradeVolume;
    private Num lastTradePrice;
    private RealtimeBar.Side lastTradeSide;
    private RealtimeBar.Liquidity lastTradeLiquidity;

    /**
     * 一种用于构建新的 {@link BaseBar} 的构建器，带有 {@link DoubleNumFactory}
     *
     * @param amountThreshold   生成新 K 线的触发阈值， 必须为正值
     * @param setAmountByVolume 如果 {@code true} 的 {@link #amount} 由 {@link #volume}
     *                          * {@link #closePrice} 设置，否则必须显式设置 {@link #amount}
     * @throws IllegalArgumentException 如果 {@code amountThreshold} 不为正
     */
    public AmountBarBuilder(final int amountThreshold, final boolean setAmountByVolume) {
        this(DoubleNumFactory.getInstance(), amountThreshold, setAmountByVolume, false, RemainderCarryOverPolicy.NONE);
    }

    /**
     * 一个构建者，用于构建新的 {@link BaseBar}
     *
     * @param numFactory        支持数值工厂
     * @param amountThreshold   生成新 K 线的触发阈值， 必须为正值
     * @param setAmountByVolume 如果 {@code true} 的 {@link #amount} 由 {@link #volume}
     *                          * {@link #closePrice} 设置，否则必须显式设置 {@link #amount}
     * @throws IllegalArgumentException 如果 {@code amountThreshold} 不为正
     * @throws NullPointerException     如果 {@code numFactory} 等于 {@code null}
     */
    public AmountBarBuilder(final NumFactory numFactory, final int amountThreshold, final boolean setAmountByVolume) {
        this(numFactory, amountThreshold, setAmountByVolume, false, RemainderCarryOverPolicy.NONE);
    }

    /**
     * 用于构建新的 {@link BaseBar} 或 {@link BaseRealtimeBar} 的构建工具
     *
     * @param numFactory        支持数值工厂
     * @param amountThreshold   生成新 K 线的触发阈值， 必须为正值
     * @param setAmountByVolume 如果 {@code true} 的 {@link #amount} 由 {@link #volume}
     *                          * {@link #closePrice} 设置，否则必须显式设置 {@link #amount}
     * @param realtimeBars      {@code true} 用于构建 {@link BaseRealtimeBar} 实例
     *
     * @throws IllegalArgumentException 如果 {@code amountThreshold} 不为正
     * @throws NullPointerException     如果 {@code numFactory} 等于 {@code null}
     * @since 0.22.0
     */
    public AmountBarBuilder(final NumFactory numFactory, final int amountThreshold, final boolean setAmountByVolume,
            final boolean realtimeBars) {
        this(numFactory, amountThreshold, setAmountByVolume, realtimeBars, RemainderCarryOverPolicy.NONE);
    }

    /**
     * 用于构建新的 {@link BaseBar} 或 {@link BaseRealtimeBar} 的构建工具
     *
     * @param numFactory        支持数值工厂
     * @param amountThreshold   生成新 K 线的触发阈值， 必须为正值
     * @param setAmountByVolume 如果 {@code true} 的 {@link #amount} 由 {@link #volume}
     *                          * {@link #closePrice} 设置，否则必须显式设置 {@link #amount}
     * @param realtimeBars      {@code true} 用于构建 {@link BaseRealtimeBar} 实例
     * @param carryOverPolicy   处理侧边/流动性剩余股份分割的政策
     *
     * @throws IllegalArgumentException 如果 {@code amountThreshold} 不为正
     * @throws NullPointerException     如果 {@code numFactory} 等于 {@code null}
     * @since 0.22.0
     */
    public AmountBarBuilder(final NumFactory numFactory, final int amountThreshold, final boolean setAmountByVolume,
            final boolean realtimeBars, final RemainderCarryOverPolicy carryOverPolicy) {
        if (amountThreshold <= 0) {
            throw new IllegalArgumentException("amountThreshold must be positive");
        }
        this.numFactory = Objects.requireNonNull(numFactory, "numFactory");
        this.amountThreshold = numFactory.numOf(amountThreshold);
        this.setAmountByVolume = setAmountByVolume;
        this.carryOverPolicy = carryOverPolicy == null ? RemainderCarryOverPolicy.NONE : carryOverPolicy;
        this.realtimeBars = realtimeBars;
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
        throw new IllegalArgumentException("AmountBar can only be built from closePrice");
    }

    @Override
    public BarBuilder openPrice(final Number openPrice) {
        throw new IllegalArgumentException("AmountBar can only be built from closePrice");
    }

    @Override
    public BarBuilder openPrice(final String openPrice) {
        throw new IllegalArgumentException("AmountBar can only be built from closePrice");
    }

    @Override
    public BarBuilder highPrice(final Number highPrice) {
        throw new IllegalArgumentException("AmountBar can only be built from closePrice");
    }

    @Override
    public BarBuilder highPrice(final String highPrice) {
        throw new IllegalArgumentException("AmountBar can only be built from closePrice");
    }

    @Override
    public BarBuilder highPrice(final Num highPrice) {
        throw new IllegalArgumentException("AmountBar can only be built from closePrice");
    }

    @Override
    public BarBuilder lowPrice(final Num lowPrice) {
        throw new IllegalArgumentException("AmountBar can only be built from closePrice");
    }

    @Override
    public BarBuilder lowPrice(final Number lowPrice) {
        throw new IllegalArgumentException("AmountBar can only be built from closePrice");
    }

    @Override
    public BarBuilder lowPrice(final String lowPrice) {
        throw new IllegalArgumentException("AmountBar can only be built from closePrice");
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
        this.distinctVolume = volume;
        this.volume = this.volume == null ? volume : this.volume.plus(volume);
        return this;
    }

    @Override
    public BarBuilder volume(final Number volume) {
        volume(numFactory.numOf(volume));
        return this;
    }

    @Override
    public BarBuilder volume(final String volume) {
        volume(numFactory.numOf(volume));
        return this;
    }

    @Override
    public BarBuilder amount(final Num amount) {
        if (setAmountByVolume) {
            throw new IllegalArgumentException("AmountBar.amount can only be built from closePrice*volume");
        }
        this.amount = this.amount == null ? amount : this.amount.plus(amount);
        return this;
    }

    @Override
    public BarBuilder amount(final Number amount) {
        amount(numFactory.numOf(amount));
        return this;
    }

    @Override
    public BarBuilder amount(final String amount) {
        amount(numFactory.numOf(amount));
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
    public AmountBarBuilder bindTo(final BarSeries barSeries) {
        this.barAppender = Objects.requireNonNull(barSeries)::addBar;
        return this;
    }

    /**
     * 绑定类似 {@link #bindTo(BarSeries)}，但不保留系列的可访问性，适用于由工厂缓存的构建器，这些缓存可能超过系列的生命周期。
     */
    AmountBarBuilder bindWeaklyTo(final BarSeries barSeries) {
        this.barAppender = SeriesBuilderCache.weakAppender(barSeries);
        return this;
    }

    /**
     * 将一笔成交计入当前成交额 K 线，累计成交额达到阈值后将这根 K 线追加到序列中。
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
     * 将一笔成交计入当前成交额 K 线，累计成交额达到阈值后将这根 K 线追加到序列中。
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
        if (!setAmountByVolume) {
            amount(tradePrice.multipliedBy(tradeVolume));
        }
        trades(1);
        lastTradeVolume = tradeVolume;
        lastTradePrice = tradePrice;
        lastTradeSide = side;
        lastTradeLiquidity = liquidity;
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

        if (setAmountByVolume) {
            final var calculatedAmount = closePrice.multipliedBy(distinctVolume);
            amount = amount == null ? calculatedAmount : amount.plus(calculatedAmount);
        }

        if (amount.isGreaterThanOrEqual(amountThreshold)) {
            // 将剩余移动量分配到下一根 K 线中
            var amountRemainder = numFactory.zero();
            // 将剩余成交量移动到下一根 K 线
            var volumeRemainder = numFactory.zero();
            CarryOverSnapshot carryOverSnapshot = null;
            if (amount.isGreaterThan(amountThreshold)) {
                amountRemainder = amount.minus(amountThreshold);
                // 使用 closePrice 进行除法运算，但如果 closePrice 为零，则改用
                // lastTradePrice。这样可以避免在当前交易价格为零时发生除以零的错误。
                final Num priceForDivision = (closePrice == null || closePrice.isZero()) && lastTradePrice != null
                        && !lastTradePrice.isZero() ? lastTradePrice : closePrice;
                if (priceForDivision == null || priceForDivision.isZero()) {
                    throw new IllegalStateException(
                            "Cannot calculate volume remainder: both closePrice and lastTradePrice are zero or null, but amount remainder exists");
                }
                volumeRemainder = amountRemainder.dividedBy(priceForDivision);

                // 当前持仓的 K 线，数量随后恢复至 amountRemainder
                amount = amountThreshold;
                // 当前构建的 K 线，随后成交量将恢复到 volumeRemainder
                volume = volume.minus(volumeRemainder);
                if (carryOverPolicy == RemainderCarryOverPolicy.PROPORTIONAL
                        || carryOverPolicy == RemainderCarryOverPolicy.PROPORTIONAL_WITH_TRADE_COUNT) {
                    carryOverSnapshot = applyProportionalCarryOver(volumeRemainder, amountRemainder);
                }
            }

            boundBarAppender().accept(build());
            amount = amountRemainder;
            volume = volumeRemainder;

            reset();
            if (carryOverSnapshot != null) {
                carryOverSnapshot.applyTo(this);
            }
        }
    }

    private void reset() {
        distinctVolume = null;

        timePeriod = null;
        beginTime = null;
        endTime = null;
        openPrice = null;
        highPrice = numFactory.zero();
        lowPrice = numFactory.numOf(Integer.MAX_VALUE);
        closePrice = null;
        trades = 0;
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
        lastTradeVolume = null;
        lastTradePrice = null;
        lastTradeSide = null;
        lastTradeLiquidity = null;
    }

    private CarryOverSnapshot applyProportionalCarryOver(final Num volumeRemainder, final Num amountRemainder) {
        if (volumeRemainder == null || volumeRemainder.isZero() || amountRemainder == null || lastTradeVolume == null
                || lastTradePrice == null) {
            return null;
        }
        final CarryOverSnapshot snapshot = new CarryOverSnapshot();
        final boolean carryTradeCount = shouldCarryTradeCount(volumeRemainder);
        if (lastTradeSide != null) {
            if (lastTradeSide == RealtimeBar.Side.BUY) {
                buyVolume = subtractOrNull(buyVolume, volumeRemainder);
                buyAmount = subtractOrNull(buyAmount, amountRemainder);
                snapshot.buyVolume = volumeRemainder;
                snapshot.buyAmount = amountRemainder;
                if (carryTradeCount) {
                    buyTrades = Math.max(0, buyTrades - 1);
                    snapshot.buyTrades = 1;
                }
            } else {
                sellVolume = subtractOrNull(sellVolume, volumeRemainder);
                sellAmount = subtractOrNull(sellAmount, amountRemainder);
                snapshot.sellVolume = volumeRemainder;
                snapshot.sellAmount = amountRemainder;
                if (carryTradeCount) {
                    sellTrades = Math.max(0, sellTrades - 1);
                    snapshot.sellTrades = 1;
                }
            }
        }
        if (lastTradeLiquidity != null) {
            if (lastTradeLiquidity == RealtimeBar.Liquidity.MAKER) {
                makerVolume = subtractOrNull(makerVolume, volumeRemainder);
                makerAmount = subtractOrNull(makerAmount, amountRemainder);
                snapshot.makerVolume = volumeRemainder;
                snapshot.makerAmount = amountRemainder;
                if (carryTradeCount) {
                    makerTrades = Math.max(0, makerTrades - 1);
                    snapshot.makerTrades = 1;
                }
            } else {
                takerVolume = subtractOrNull(takerVolume, volumeRemainder);
                takerAmount = subtractOrNull(takerAmount, amountRemainder);
                snapshot.takerVolume = volumeRemainder;
                snapshot.takerAmount = amountRemainder;
                if (carryTradeCount) {
                    takerTrades = Math.max(0, takerTrades - 1);
                    snapshot.takerTrades = 1;
                }
            }
        }
        if (carryTradeCount) {
            trades = Math.max(0, trades - 1);
            snapshot.trades = 1;
        }
        snapshot.hasSideData = snapshot.buyVolume != null || snapshot.sellVolume != null;
        snapshot.hasLiquidityData = snapshot.makerVolume != null || snapshot.takerVolume != null;
        return snapshot;
    }

    private boolean shouldCarryTradeCount(final Num volumeRemainder) {
        if (carryOverPolicy != RemainderCarryOverPolicy.PROPORTIONAL_WITH_TRADE_COUNT) {
            return false;
        }
        if (lastTradeVolume == null || lastTradeVolume.isZero()) {
            return false;
        }
        return volumeRemainder.multipliedBy(numFactory.numOf(2)).isGreaterThanOrEqual(lastTradeVolume);
    }

    private Num subtractOrNull(final Num current, final Num remainder) {
        if (current == null) {
            return null;
        }
        final Num updated = current.minus(remainder);
        return updated.isZero() ? null : updated;
    }

    Consumer<Bar> boundBarAppender() {
        return Objects.requireNonNull(barAppender, "barSeries");
    }

    private static final class CarryOverSnapshot {
        private Num buyVolume;
        private Num sellVolume;
        private Num buyAmount;
        private Num sellAmount;
        private Num makerVolume;
        private Num takerVolume;
        private Num makerAmount;
        private Num takerAmount;
        private long trades;
        private long buyTrades;
        private long sellTrades;
        private long makerTrades;
        private long takerTrades;
        private boolean hasSideData;
        private boolean hasLiquidityData;

        private void applyTo(final AmountBarBuilder builder) {
            builder.buyVolume = buyVolume;
            builder.sellVolume = sellVolume;
            builder.buyAmount = buyAmount;
            builder.sellAmount = sellAmount;
            builder.makerVolume = makerVolume;
            builder.takerVolume = takerVolume;
            builder.makerAmount = makerAmount;
            builder.takerAmount = takerAmount;
            builder.trades = trades;
            builder.buyTrades = buyTrades;
            builder.sellTrades = sellTrades;
            builder.makerTrades = makerTrades;
            builder.takerTrades = takerTrades;
            builder.hasSideData = hasSideData;
            builder.hasLiquidityData = hasLiquidityData;
        }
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
