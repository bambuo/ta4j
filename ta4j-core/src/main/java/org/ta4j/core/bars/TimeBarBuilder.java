/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.bars;

import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
 * 在固定的时间间隔后采样一个时间 K 线。
 *
 * <p>
 * 在接收交易时，缺失的时间间隔会被忽略。只有当交易在指定时间内完成时，才会生成 K 线。如果需要连续性，请在上游重新整理并填充 OHLCV
 * 数据（通常是通过获取一个重叠的窗口，并在 K 线结束时间进行 upsert 操作）。
 */
public class TimeBarBuilder implements BarBuilder {

    private static final Logger LOG = LoggerFactory.getLogger(TimeBarBuilder.class);

    private final NumFactory numFactory;
    private final boolean realtimeBars;
    Duration timePeriod;
    Instant beginTime;
    Instant endTime;
    Num openPrice;
    Num highPrice;
    Num lowPrice;
    Num closePrice;
    Num volume;
    Num amount;
    long trades;
    private Consumer<Bar> barAppender;
    private BiConsumer<Bar, Boolean> replacingBarAppender;
    private Supplier<Boolean> seriesEmpty;
    private Supplier<Bar> lastBar;
    private Supplier<String> seriesName;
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

    /** 一种用于构建新的 {@link BaseBar} 的构建器，带有 {@link DoubleNumFactory} */
    public TimeBarBuilder() {
        this(DoubleNumFactory.getInstance(), false);
    }

    /**
     * 一个构建者，用于构建新的 {@link BaseBar}
     *
     * @param numFactory
     */
    public TimeBarBuilder(final NumFactory numFactory) {
        this(numFactory, false);
    }

    /**
     * 用于构建新的 {@link BaseBar} 或 {@link BaseRealtimeBar} 的构建工具
     *
     * @param numFactory
     * @param realtimeBars {@code true} 用于构建 {@link BaseRealtimeBar} 实例
     *
     * @since 0.22.2
     */
    public TimeBarBuilder(final NumFactory numFactory, final boolean realtimeBars) {
        this.numFactory = numFactory;
        this.realtimeBars = realtimeBars;
    }

    @Override
    public BarBuilder timePeriod(final Duration timePeriod) {
        this.timePeriod = timePeriod;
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
        this.openPrice = openPrice;
        return this;
    }

    @Override
    public BarBuilder openPrice(final Number openPrice) {
        openPrice(this.numFactory.numOf(openPrice));
        return this;
    }

    @Override
    public BarBuilder openPrice(final String openPrice) {
        openPrice(this.numFactory.numOf(openPrice));
        return this;
    }

    @Override
    public BarBuilder highPrice(final Number highPrice) {
        highPrice(this.numFactory.numOf(highPrice));
        return this;
    }

    @Override
    public BarBuilder highPrice(final String highPrice) {
        highPrice(this.numFactory.numOf(highPrice));
        return this;
    }

    @Override
    public BarBuilder highPrice(final Num highPrice) {
        this.highPrice = highPrice;
        return this;
    }

    @Override
    public BarBuilder lowPrice(final Num lowPrice) {
        this.lowPrice = lowPrice;
        return this;
    }

    @Override
    public BarBuilder lowPrice(final Number lowPrice) {
        lowPrice(this.numFactory.numOf(lowPrice));
        return this;
    }

    @Override
    public BarBuilder lowPrice(final String lowPrice) {
        lowPrice(this.numFactory.numOf(lowPrice));
        return this;
    }

    @Override
    public BarBuilder closePrice(final Num closePrice) {
        this.closePrice = closePrice;
        return this;
    }

    @Override
    public BarBuilder closePrice(final Number closePrice) {
        closePrice(this.numFactory.numOf(closePrice));
        return this;
    }

    @Override
    public BarBuilder closePrice(final String closePrice) {
        closePrice(this.numFactory.numOf(closePrice));
        return this;
    }

    @Override
    public BarBuilder volume(final Num volume) {
        this.volume = volume;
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
        this.amount = amount;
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
        this.trades = trades;
        return this;
    }

    @Override
    public BarBuilder trades(final String trades) {
        trades(Long.parseLong(trades));
        return this;
    }

    @Override
    public BarBuilder bindTo(final BarSeries barSeries) {
        final BarSeries series = Objects.requireNonNull(barSeries);
        this.barAppender = series::addBar;
        this.replacingBarAppender = series::addBar;
        this.seriesEmpty = series::isEmpty;
        this.lastBar = series::getLastBar;
        this.seriesName = series::getName;
        return this;
    }

    /**
     * 将一笔交易插入到当前时间栏中，并在已绑定系列中增加或替换该栏。根据当前 {@link #timePeriod} 的设定，K 线会与 UTC
     * 纪元的边界对齐。如果交易时间跨越了一个或多个完整的周期，这些间隔将被省略；在间隔处不会插入任何 K 线。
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
     * 将一笔交易插入到当前时间栏中，并在已绑定系列中增加或替换该栏。根据当前 {@link #timePeriod} 的设定，K 线会与 UTC
     * 纪元的边界对齐。如果交易时间跨越了一个或多个完整的周期，这些间隔将被省略；在间隔处不会插入任何 K 线。
     *
     * @param time        交易时间戳（UTC）
     * @param tradeVolume 成交量
     * @param tradePrice  交易价格
     * @param side        攻击方侧（可选）
     * @param liquidity   流动性分类（可选）
     *
     * @since 0.22.2
     */
    @Override
    public void addTrade(final Instant time, final Num tradeVolume, final Num tradePrice, final RealtimeBar.Side side,
            final RealtimeBar.Liquidity liquidity) {
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(tradeVolume, "tradeVolume");
        Objects.requireNonNull(tradePrice, "tradePrice");
        ensureRealtimeTracking(side, liquidity);
        if (timePeriod == null) {
            throw new IllegalStateException("Time period must be set before ingesting trades");
        }
        if (timePeriod.isNegative() || timePeriod.isZero()) {
            throw new IllegalStateException("Time period must be positive");
        }
        ensureBoundSeries();
        ensureTimeRange(time);
        if (time.isBefore(beginTime)) {
            throw new IllegalArgumentException(
                    String.format("Trade time %s is before current bar begin time %s", time, beginTime));
        }
        Instant previousEndTime = endTime;
        long skippedPeriods = 0;
        if (!time.isBefore(endTime)) {
            persistCurrentBarIfPresent();
            resetTradeState();
            // 直接跳转到包含该交易期的部分：每次跨一个时期，就会形成一个巨大的间隔（或极小的时期），这个间隔会持续整个时期的长度。
            final long periodsAfterEnd = wholePeriodsBetween(endTime, time);
            beginTime = endTime.plus(timePeriod.multipliedBy(periodsAfterEnd));
            endTime = beginTime.plus(timePeriod);
            skippedPeriods = periodsAfterEnd + 1;
        }
        if (skippedPeriods > 1) {
            long missingPeriods = skippedPeriods - 1;
            LOG.warn("Detected {} missing bar period(s) between {} and {} for series {}", missingPeriods,
                    previousEndTime, beginTime, seriesName.get());
        }
        recordTrade(tradeVolume, tradePrice, side, liquidity);
        appendBar(build(), shouldReplaceCurrentBar());
    }

    @Override
    public Bar build() {
        if (realtimeBars) {
            return new BaseRealtimeBar(this.timePeriod, this.beginTime, this.endTime, this.openPrice, this.highPrice,
                    this.lowPrice, this.closePrice, this.volume, this.amount, this.trades, buyVolume, sellVolume,
                    buyAmount, sellAmount, buyTrades, sellTrades, makerVolume, takerVolume, makerAmount, takerAmount,
                    makerTrades, takerTrades, hasSideData, hasLiquidityData, numFactory);
        }
        return new BaseBar(this.timePeriod, this.beginTime, this.endTime, this.openPrice, this.highPrice, this.lowPrice,
                this.closePrice, this.volume, this.amount, this.trades);
    }

    @Override
    public void add() {
        if (amount == null && closePrice != null && volume != null) {
            amount = closePrice.multipliedBy(volume);
        }

        appendBar(build());
    }

    private void ensureTimeRange(final Instant time) {
        if (beginTime == null && endTime == null) {
            beginTime = alignToTimePeriodStart(time);
            endTime = beginTime.plus(timePeriod);
            return;
        }
        if (beginTime == null) {
            beginTime = endTime.minus(timePeriod);
        } else if (endTime == null) {
            endTime = beginTime.plus(timePeriod);
        }
    }

    private long wholePeriodsBetween(final Instant from, final Instant to) {
        final BigInteger elapsed = toNanos(Duration.between(from, to));
        final BigInteger periods = elapsed.divide(toNanos(timePeriod));
        if (periods.bitLength() >= Long.SIZE - 1) {
            throw new IllegalArgumentException(String.format("Trade time %s is too far beyond %s", to, from));
        }
        return periods.longValueExact();
    }

    private static BigInteger toNanos(final Duration duration) {
        return BigInteger.valueOf(duration.getSeconds())
                .multiply(BigInteger.valueOf(1_000_000_000L))
                .add(BigInteger.valueOf(duration.getNano()));
    }

    private Instant alignToTimePeriodStart(final Instant time) {
        try {
            final long periodNanos = timePeriod.toNanos();
            if (periodNanos <= 0) {
                throw new IllegalStateException("Time period must be positive");
            }
            final long timeNanos = Math.addExact(Math.multiplyExact(time.getEpochSecond(), 1_000_000_000L),
                    time.getNano());
            final long alignedNanos = timeNanos - Math.floorMod(timeNanos, periodNanos);
            final long alignedSeconds = Math.floorDiv(alignedNanos, 1_000_000_000L);
            final int alignedNanoPart = (int) Math.floorMod(alignedNanos, 1_000_000_000L);
            return Instant.ofEpochSecond(alignedSeconds, alignedNanoPart);
        } catch (ArithmeticException ex) {
            throw new IllegalStateException("Time period too large to align trade time", ex);
        }
    }

    private void recordTrade(final Num tradeVolume, final Num tradePrice, final RealtimeBar.Side side,
            final RealtimeBar.Liquidity liquidity) {
        if (openPrice == null) {
            openPrice = tradePrice;
            highPrice = tradePrice;
            lowPrice = tradePrice;
        } else {
            highPrice = highPrice == null ? tradePrice : highPrice.max(tradePrice);
            lowPrice = lowPrice == null ? tradePrice : lowPrice.min(tradePrice);
        }
        closePrice = tradePrice;
        volume = volume == null ? tradeVolume : volume.plus(tradeVolume);
        Num tradeAmount = tradePrice.multipliedBy(tradeVolume);
        amount = amount == null ? tradeAmount : amount.plus(tradeAmount);
        trades++;

        if (side != null) {
            hasSideData = true;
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

    private void persistCurrentBarIfPresent() {
        if (!hasBarData()) {
            return;
        }
        if (amount == null && closePrice != null && volume != null) {
            amount = closePrice.multipliedBy(volume);
        }
        appendBar(build(), shouldReplaceCurrentBar());
    }

    private boolean shouldReplaceCurrentBar() {
        if (barAppender == null || seriesEmpty.get()) {
            return false;
        }
        return lastBar.get().getEndTime().equals(endTime);
    }

    private boolean hasBarData() {
        return openPrice != null || highPrice != null || lowPrice != null || closePrice != null || volume != null
                || amount != null || trades > 0 || hasSideData || hasLiquidityData || buyVolume != null
                || sellVolume != null || buyAmount != null || sellAmount != null || buyTrades > 0 || sellTrades > 0
                || makerVolume != null || takerVolume != null || makerAmount != null || takerAmount != null
                || makerTrades > 0 || takerTrades > 0;
    }

    private void resetTradeState() {
        openPrice = null;
        highPrice = null;
        lowPrice = null;
        closePrice = null;
        volume = null;
        amount = null;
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
    }

    private void ensureRealtimeTracking(final RealtimeBar.Side side, final RealtimeBar.Liquidity liquidity) {
        if (!realtimeBars && (side != null || liquidity != null)) {
            throw new IllegalStateException("Realtime trade data requires a realtime bar builder");
        }
    }

    private void appendBar(final Bar bar) {
        Objects.requireNonNull(barAppender, "barSeries").accept(bar);
    }

    private void appendBar(final Bar bar, final boolean replace) {
        Objects.requireNonNull(replacingBarAppender, "barSeries").accept(bar, replace);
    }

    private void ensureBoundSeries() {
        Objects.requireNonNull(barAppender, "barSeries");
        Objects.requireNonNull(replacingBarAppender, "barSeries");
        Objects.requireNonNull(seriesEmpty, "barSeries");
        Objects.requireNonNull(lastBar, "barSeries");
        Objects.requireNonNull(seriesName, "barSeries");
    }

}
