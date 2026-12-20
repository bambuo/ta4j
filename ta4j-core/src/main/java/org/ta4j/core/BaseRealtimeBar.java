/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.Serial;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * {@link Bar} 实现，用于跟踪实时侧和流动性分解。
 *
 * @since 0.22.2
 */
public class BaseRealtimeBar extends BaseBar implements RealtimeBar {

    private static final long serialVersionUID = -5572746191534014724L;

    private final NumFactory numFactory;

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
     * 构造方法。
     *
     * @param timePeriod   时间区间（如果给定了 beginTime 和 endTime 则可选）
     * @param beginTime    K 线周期的开始时间（以 UTC 表示）（如果指定了 endTime，则此为可选字段）
     * @param endTime      K 线周期结束时间（以 UTC 表示）（如果指定了 beginTime，则此项为可选）
     * @param openPrice    该周期的开盘价
     * @param highPrice    该 K 线周期的最高价
     * @param lowPrice     该 K 线周期的最低价
     * @param closePrice   该周期的收盘价
     * @param volume       该周期的总成交量
     * @param amount       该 K 线期间的总交易金额。
     * @param trades       该周期的成交笔数
     * @param buyVolume    买入方成交量
     * @param sellVolume   卖方成交量
     * @param buyAmount    买入方金额
     * @param sellAmount   卖方数量
     * @param buyTrades    买入方交易
     * @param sellTrades   卖方交易
     * @param makerVolume  做市商侧成交量
     * @param takerVolume  投机者侧成交量
     * @param makerAmount  做市商侧金额
     * @param takerAmount  投机者侧金额
     * @param makerTrades  做市商侧的交易
     * @param takerTrades  吞币方交易
     * @param hasSideData  {@code true} 如果提供了侧面数据
     * @param hasLiquidity {@code true}：如果提供了流动性数据
     * @param numFactory   支持此 K 线的数值生成器。
     *
     * @since 0.22.2
     */
    public BaseRealtimeBar(final Duration timePeriod, final Instant beginTime, final Instant endTime,
            final Num openPrice, final Num highPrice, final Num lowPrice, final Num closePrice, final Num volume,
            final Num amount, final long trades, final Num buyVolume, final Num sellVolume, final Num buyAmount,
            final Num sellAmount, final long buyTrades, final long sellTrades, final Num makerVolume,
            final Num takerVolume, final Num makerAmount, final Num takerAmount, final long makerTrades,
            final long takerTrades, final boolean hasSideData, final boolean hasLiquidity,
            final NumFactory numFactory) {
        super(timePeriod, beginTime, endTime, openPrice, highPrice, lowPrice, closePrice, volume, amount, trades);
        this.numFactory = Objects.requireNonNull(numFactory, "numFactory cannot be null");
        this.buyVolume = buyVolume;
        this.sellVolume = sellVolume;
        this.buyAmount = buyAmount;
        this.sellAmount = sellAmount;
        this.buyTrades = buyTrades;
        this.sellTrades = sellTrades;
        this.hasSideData = hasSideData;
        this.makerVolume = makerVolume;
        this.takerVolume = takerVolume;
        this.makerAmount = makerAmount;
        this.takerAmount = takerAmount;
        this.makerTrades = makerTrades;
        this.takerTrades = takerTrades;
        this.hasLiquidityData = hasLiquidity;
    }

    @Override
    public boolean hasSideData() {
        return hasSideData;
    }

    @Override
    public boolean hasLiquidityData() {
        return hasLiquidityData;
    }

    @Override
    public Num getBuyVolume() {
        return buyVolume == null ? numFactory.zero() : buyVolume;
    }

    @Override
    public Num getSellVolume() {
        return sellVolume == null ? numFactory.zero() : sellVolume;
    }

    @Override
    public Num getBuyAmount() {
        return buyAmount == null ? numFactory.zero() : buyAmount;
    }

    @Override
    public Num getSellAmount() {
        return sellAmount == null ? numFactory.zero() : sellAmount;
    }

    @Override
    public long getBuyTrades() {
        return buyTrades;
    }

    @Override
    public long getSellTrades() {
        return sellTrades;
    }

    @Override
    public Num getMakerVolume() {
        return makerVolume == null ? numFactory.zero() : makerVolume;
    }

    @Override
    public Num getTakerVolume() {
        return takerVolume == null ? numFactory.zero() : takerVolume;
    }

    @Override
    public Num getMakerAmount() {
        return makerAmount == null ? numFactory.zero() : makerAmount;
    }

    @Override
    public Num getTakerAmount() {
        return takerAmount == null ? numFactory.zero() : takerAmount;
    }

    @Override
    public long getMakerTrades() {
        return makerTrades;
    }

    @Override
    public long getTakerTrades() {
        return takerTrades;
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * 直接调用了由 {@link ConcurrentBarSeries} 实例保留的 K 线，该 K
     * 线在任意字段发生变化之前，都会等待每个序列的写锁，并在发布包含侧边和流动性分析的完整交易记录后，释放锁。
     * 因此，阅读这些系列内容的读者永远不会看到部分交易或历史修订后的新数据。 通过一系列交易、在写租协议中进行的交易，或者由另一根 K
     * 线突变引发的交易，本身并不持有任何锁仓。而那些在之后开始保留该 K 线的交易，或者保留了另一根 K 线的交易，在锁仓释放后才会被公布，正如
     * {@link BaseBar#addPrice(Num)} 中所描述的那样。
     */
    @Override
    public void addTrade(final Num tradeVolume, final Num tradePrice, final Side side, final Liquidity liquidity) {
        final MutationState scope = beginDirectMutation();
        Throwable failure = null;
        try {
            applyTrade(tradeVolume, tradePrice);
            try {
                addSideData(tradeVolume, tradePrice, side);
                addLiquidityData(tradeVolume, tradePrice, liquidity);
            } catch (RuntimeException | Error cause) {
                publishRetainedBarMutationAfterFailure(cause);
                throw cause;
            }
            publishRetainedBarMutation();
        } catch (RuntimeException | Error cause) {
            failure = cause;
            throw cause;
        } finally {
            endDirectMutation(scope, failure);
        }
    }

    private void addSideData(final Num tradeVolume, final Num tradePrice, final Side side) {
        if (side == null) {
            return;
        }
        hasSideData = true;
        final Num tradeAmount = tradePrice.multipliedBy(tradeVolume);
        if (side == Side.BUY) {
            buyVolume = buyVolume == null ? tradeVolume : buyVolume.plus(tradeVolume);
            buyAmount = buyAmount == null ? tradeAmount : buyAmount.plus(tradeAmount);
            buyTrades++;
        } else {
            sellVolume = sellVolume == null ? tradeVolume : sellVolume.plus(tradeVolume);
            sellAmount = sellAmount == null ? tradeAmount : sellAmount.plus(tradeAmount);
            sellTrades++;
        }
    }

    private void addLiquidityData(final Num tradeVolume, final Num tradePrice, final Liquidity liquidity) {
        if (liquidity == null) {
            return;
        }
        hasLiquidityData = true;
        final Num tradeAmount = tradePrice.multipliedBy(tradeVolume);
        if (liquidity == Liquidity.MAKER) {
            makerVolume = makerVolume == null ? tradeVolume : makerVolume.plus(tradeVolume);
            makerAmount = makerAmount == null ? tradeAmount : makerAmount.plus(tradeAmount);
            makerTrades++;
        } else {
            takerVolume = takerVolume == null ? tradeVolume : takerVolume.plus(tradeVolume);
            takerAmount = takerAmount == null ? tradeAmount : takerAmount.plus(tradeAmount);
            takerTrades++;
        }
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), buyVolume, sellVolume, buyAmount, sellAmount, buyTrades, sellTrades,
                hasSideData, makerVolume, takerVolume, makerAmount, takerAmount, makerTrades, takerTrades,
                hasLiquidityData);
    }

    @Override
    public boolean equals(final Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof BaseRealtimeBar)) {
            return false;
        }
        if (!super.equals(obj)) {
            return false;
        }
        final BaseRealtimeBar other = (BaseRealtimeBar) obj;
        return Objects.equals(buyVolume, other.buyVolume) && Objects.equals(sellVolume, other.sellVolume)
                && Objects.equals(buyAmount, other.buyAmount) && Objects.equals(sellAmount, other.sellAmount)
                && buyTrades == other.buyTrades && sellTrades == other.sellTrades && hasSideData == other.hasSideData
                && Objects.equals(makerVolume, other.makerVolume) && Objects.equals(takerVolume, other.takerVolume)
                && Objects.equals(makerAmount, other.makerAmount) && Objects.equals(takerAmount, other.takerAmount)
                && makerTrades == other.makerTrades && takerTrades == other.takerTrades
                && hasLiquidityData == other.hasLiquidityData;
    }

    @Serial
    private void readObject(final ObjectInputStream stream) throws IOException, ClassNotFoundException {
        stream.defaultReadObject();
        if (numFactory == null) {
            throw new InvalidObjectException("NumFactory must not be null");
        }
        if (buyVolume != null && buyVolume.isNegative()) {
            throw new InvalidObjectException("Buy volume cannot be negative, but was " + buyVolume);
        }
        if (sellVolume != null && sellVolume.isNegative()) {
            throw new InvalidObjectException("Sell volume cannot be negative, but was " + sellVolume);
        }
        if (buyAmount != null && buyAmount.isNegative()) {
            throw new InvalidObjectException("Buy amount cannot be negative, but was " + buyAmount);
        }
        if (sellAmount != null && sellAmount.isNegative()) {
            throw new InvalidObjectException("Sell amount cannot be negative, but was " + sellAmount);
        }
        if (buyTrades < 0) {
            throw new InvalidObjectException("Number of buy trades cannot be negative, but was " + buyTrades);
        }
        if (sellTrades < 0) {
            throw new InvalidObjectException("Number of sell trades cannot be negative, but was " + sellTrades);
        }
        if (makerVolume != null && makerVolume.isNegative()) {
            throw new InvalidObjectException("Maker volume cannot be negative, but was " + makerVolume);
        }
        if (takerVolume != null && takerVolume.isNegative()) {
            throw new InvalidObjectException("Taker volume cannot be negative, but was " + takerVolume);
        }
        if (makerAmount != null && makerAmount.isNegative()) {
            throw new InvalidObjectException("Maker amount cannot be negative, but was " + makerAmount);
        }
        if (takerAmount != null && takerAmount.isNegative()) {
            throw new InvalidObjectException("Taker amount cannot be negative, but was " + takerAmount);
        }
        if (makerTrades < 0) {
            throw new InvalidObjectException("Number of maker trades cannot be negative, but was " + makerTrades);
        }
        if (takerTrades < 0) {
            throw new InvalidObjectException("Number of taker trades cannot be negative, but was " + takerTrades);
        }
    }

    @Serial
    private void readObjectNoData() throws InvalidObjectException {
        throw new InvalidObjectException("BaseRealtimeBar class data is required");
    }
}
