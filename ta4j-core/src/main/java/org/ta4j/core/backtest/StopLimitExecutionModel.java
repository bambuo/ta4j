/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;
import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.ExecutionSide;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.TradeFill;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.backtest.TradeExecutionModel.ExecutionTarget;
import org.ta4j.core.num.Num;

/**
 * 具有部分成交进度的限价执行模型。
 *
 * <p>
 * 策略信号会下达止损-限价订单。 待处理订单在每根 K 线上通过 {@link #onBar(int, TradingRecord, BarSeries)}
 * 进行评估，并可以根据可用的 K 线成交量逐步被执行。 当目标交易记录支持部分结束的会计处理时，部分已完成的订单将在到期时得到确认。
 * 生成的成交记录包括执行端和 K 线结束的时间戳，因此回测结果与实时成交记录的元数据格式一致。
 * </p>
 *
 * <p>
 * 该模型可以安全地与不同的交易记录同时使用：对所有内部待处理/被拒绝订单的访问都是同步的，因此可以并行处理策略批次（例如：
 * {@link BacktestExecutor})可以共享一个模型实例，而不会丢失或损坏订单。
 * 保留了弱键语义：订单在成交或到期时被移除，而过期的键在它们的交易记录变得不可访问后会被回收。 一个交易记录仍然需要由一次一个的线程来驱动。
 * </p>
 *
 * @since 0.22.4
 */
public class StopLimitExecutionModel implements TradeExecutionModel {

    private final Num stopTriggerRatio;
    private final Num limitOffsetRatio;
    private final Num maxBarParticipationRate;
    private final int maxBarsToFill;
    private final PriceSource priceSource;

    /**
     * 保护 {@link #pendingOrders} 和 {@link #rejectedOrders}： {@link WeakHashMap}
     * 不具备线程安全性，因此所有结构映射的访问都需要在这个锁上同步进行。
     */
    private final Object stateLock = new Object();

    private final Map<TradingRecord, PendingOrder> pendingOrders = new WeakHashMap<>();
    private final Map<TradingRecord, List<RejectedOrder>> rejectedOrders = new WeakHashMap<>();

    /**
     * 采用下一根 K 线的开盘价作为参考价格，创建一个限价执行模型。
     *
     * @param stopTriggerRatio    止损触发比例在[0,1)之间
     * @param limitOffsetRatio    限制偏移比例在[0,1)之间
     * @param maxBarParticipation 每根 K 线中的最大成交参与程度为(0,1]。
     * @param maxBarsToFill       以 K 线表示的时间到生存时间（>= 1）
     * @since 0.22.4
     */
    public StopLimitExecutionModel(Num stopTriggerRatio, Num limitOffsetRatio, Num maxBarParticipation,
            int maxBarsToFill) {
        this(validatedConfig(stopTriggerRatio, limitOffsetRatio, maxBarParticipation, maxBarsToFill,
                PriceSource.NEXT_OPEN));
    }

    /**
     * 创建一种止损-限制执行模型
     *
     * @param stopTriggerRatio    止损触发比例在[0,1)之间
     * @param limitOffsetRatio    限制偏移比例在[0,1)范围内（必须大于等于停止比例）
     * @param maxBarParticipation 每根 K 线中的最大成交参与程度为(0,1]。
     * @param maxBarsToFill       以 K 线表示的时间到生存时间（>= 1）
     * @param priceSource         基础信号价格来源
     * @since 0.22.4
     */
    public StopLimitExecutionModel(Num stopTriggerRatio, Num limitOffsetRatio, Num maxBarParticipation,
            int maxBarsToFill, PriceSource priceSource) {
        this(validatedConfig(stopTriggerRatio, limitOffsetRatio, maxBarParticipation, maxBarsToFill, priceSource));
    }

    private StopLimitExecutionModel(Config config) {
        this.stopTriggerRatio = config.stopTriggerRatio();
        this.limitOffsetRatio = config.limitOffsetRatio();
        this.maxBarParticipationRate = config.maxBarParticipation();
        this.maxBarsToFill = config.maxBarsToFill();
        this.priceSource = config.priceSource();
    }

    private static Config validatedConfig(Num stopTriggerRatio, Num limitOffsetRatio, Num maxBarParticipation,
            int maxBarsToFill, PriceSource priceSource) {
        Num validatedStopTriggerRatio = validateRatio(stopTriggerRatio, "stopTriggerRatio");
        Num validatedLimitOffsetRatio = validateRatio(limitOffsetRatio, "limitOffsetRatio");
        Num validatedMaxBarParticipation = validateRatio(maxBarParticipation, "maxBarParticipation");
        PriceSource validatedPriceSource = Objects.requireNonNull(priceSource, "priceSource");
        Num one = validatedStopTriggerRatio.getNumFactory().one();
        if (validatedStopTriggerRatio.isGreaterThanOrEqual(one)) {
            throw new IllegalArgumentException("stopTriggerRatio must be < 1");
        }
        if (validatedLimitOffsetRatio.isGreaterThanOrEqual(one)) {
            throw new IllegalArgumentException("limitOffsetRatio must be < 1");
        }
        if (validatedMaxBarParticipation.isZero()) {
            throw new IllegalArgumentException("maxBarParticipation must be > 0");
        }
        if (validatedMaxBarParticipation.isGreaterThan(one)) {
            throw new IllegalArgumentException("maxBarParticipation must be <= 1");
        }
        if (validatedLimitOffsetRatio.isLessThan(validatedStopTriggerRatio)) {
            throw new IllegalArgumentException("limitOffsetRatio must be >= stopTriggerRatio");
        }
        if (maxBarsToFill < 1) {
            throw new IllegalArgumentException("maxBarsToFill must be >= 1");
        }
        return new Config(validatedStopTriggerRatio, validatedLimitOffsetRatio, validatedMaxBarParticipation,
                maxBarsToFill, validatedPriceSource);
    }

    /**
     * 返回被拒绝的订单，用于交易记录。
     *
     * @param tradingRecord 交易记录
     * @return 被拒绝的订单
     * @since 0.22.4
     */
    public List<RejectedOrder> getRejectedOrders(TradingRecord tradingRecord) {
        synchronized (stateLock) {
            List<RejectedOrder> rejected = rejectedOrders.get(tradingRecord);
            return rejected == null ? List.of() : List.copyOf(rejected);
        }
    }

    /**
     * 返回当前交易记录中的待处理订单快照。
     *
     * @param tradingRecord 交易记录
     * @return 待处理订单快照
     * @since 0.22.4
     */
    public Optional<PendingOrderSnapshot> getPendingOrder(TradingRecord tradingRecord) {
        synchronized (stateLock) {
            PendingOrder order = pendingOrders.get(tradingRecord);
            if (order == null) {
                return Optional.empty();
            }
            return Optional.of(order.snapshot());
        }
    }

    @Override
    public ExecutionTarget estimateEntryTarget(int signalIndex, BarSeries barSeries, TradeType tradeType) {
        ExecutionTarget referenceTarget = ExecutionModelSupport.resolveExecutionTarget(signalIndex, barSeries,
                priceSource);
        if (referenceTarget == null) {
            return null;
        }
        return activationTarget(referenceTarget, barSeries, tradeType);
    }

    @Override
    public void execute(int index, TradingRecord tradingRecord, BarSeries barSeries, Num amount) {
        Objects.requireNonNull(tradingRecord, "tradingRecord");
        Objects.requireNonNull(barSeries, "barSeries");
        expireIfStale(index, tradingRecord);
        if (amount == null || amount.isNaN() || amount.isZero() || amount.isNegative()) {
            Num requestedAmount = amountOrZero(amount, barSeries);
            addRejectedOrder(tradingRecord,
                    new RejectedOrder(index, index, ExecutionModelSupport.nextTradeType(tradingRecord), requestedAmount,
                            requestedAmount.getNumFactory().zero(), "Invalid requested amount"));
            return;
        }
        Num requestedAmount = resolveRequestedAmount(tradingRecord, amount);
        PendingOrder pendingOrder = pendingOrderOf(tradingRecord);
        if (pendingOrder != null) {
            addRejectedOrder(tradingRecord,
                    new RejectedOrder(index, index, pendingOrder.tradeType, requestedAmount,
                            requestedAmount.getNumFactory().zero(),
                            "Signal ignored while another stop-limit order is pending"));
            return;
        }
        ExecutionTarget referenceTarget = ExecutionModelSupport.resolveExecutionTarget(index, barSeries, priceSource);
        if (referenceTarget == null) {
            addRejectedOrder(tradingRecord,
                    new RejectedOrder(index, index, ExecutionModelSupport.nextTradeType(tradingRecord), requestedAmount,
                            requestedAmount.getNumFactory().zero(),
                            "Unable to resolve reference bar for stop-limit order"));
            return;
        }

        TradeType tradeType = ExecutionModelSupport.nextTradeType(tradingRecord);
        Num stopPrice = toStopPrice(referenceTarget.price(), tradeType);
        Num limitPrice = toLimitPrice(referenceTarget.price(), tradeType);
        ExecutionTarget activation = activationTarget(referenceTarget, barSeries, tradeType);
        if (activation == null) {
            addRejectedOrder(tradingRecord, new RejectedOrder(index, index, tradeType, requestedAmount,
                    requestedAmount.getNumFactory().zero(), "Unable to resolve activation bar for stop-limit order"));
            return;
        }
        putPendingOrder(tradingRecord, new PendingOrder(index, activation.index(), tradeType, requestedAmount,
                stopPrice, limitPrice, expiryIndex(activation.index(), maxBarsToFill)));
    }

    @Override
    public void onBar(int index, TradingRecord tradingRecord, BarSeries barSeries) {
        PendingOrder order = pendingOrderOf(tradingRecord);
        if (order == null || index < order.activationIndex) {
            return;
        }

        Bar bar = barSeries.getBar(index);
        if (!order.triggered) {
            order.triggered = triggerReached(order.tradeType, bar, order.stopPrice);
        }

        if (order.triggered && limitReachable(order.tradeType, bar, order.limitPrice)) {
            Num fillAmount = fillAmount(order.remainingAmount(), bar.getVolume());
            if (fillAmount.isPositive()) {
                order.recordFill(index, bar, order.limitPrice, fillAmount);
            }
        }

        if (order.isCompletelyFilled()) {
            tradingRecord.operate(order.toTrade(tradingRecord));
            removePendingOrder(tradingRecord);
            return;
        }

        if (index >= order.expiryIndex) {
            expireOrder(index, tradingRecord, order);
        }
    }

    @Override
    public void onRunEnd(int lastProcessedIndex, TradingRecord tradingRecord) {
        PendingOrder order = pendingOrderOf(tradingRecord);
        if (order == null) {
            return;
        }
        expireOrder(lastProcessedIndex, tradingRecord, order);
    }

    private void expireIfStale(int index, TradingRecord tradingRecord) {
        PendingOrder order = pendingOrderOf(tradingRecord);
        if (order == null || index <= order.expiryIndex) {
            return;
        }
        expireOrder(index, tradingRecord, order);
    }

    private void expireOrder(int index, TradingRecord tradingRecord, PendingOrder order) {
        if (shouldCommitPartial(order, tradingRecord)) {
            tradingRecord.operate(order.toTrade(tradingRecord));
        }
        addRejectedOrder(tradingRecord, order.toExpiryRejection(index));
        removePendingOrder(tradingRecord);
    }

    private static boolean shouldCommitPartial(PendingOrder order, TradingRecord tradingRecord) {
        if (!order.hasAnyFill()) {
            return false;
        }
        if (order.tradeType == tradingRecord.getStartingType()) {
            return true;
        }
        return !tradingRecord.getOpenPositions().isEmpty();
    }

    private static Num validateRatio(Num ratio, String name) {
        Num validatedRatio = Objects.requireNonNull(ratio, name);
        if (validatedRatio.isNaN() || validatedRatio.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive or zero");
        }
        return validatedRatio;
    }

    private int resolveActivationIndex(int referenceIndex) {
        if (priceSource == PriceSource.CURRENT_CLOSE) {
            return referenceIndex + 1;
        }
        return referenceIndex;
    }

    /**
     * 解决在 {@code referenceTarget} 或 {@code null} 处激活的止损限价订单的 K 线，当不存在激活的 K 线时。
     *
     * <p>
     * {@link PriceSource#CURRENT_CLOSE} 在参考点之后的 K 线上激活。 当参考值是最后一个可表示的索引时，该 K
     * 线就不存在了，而简单的 {@code referenceIndex + 1} 会一直跳转到负的索引，从而违反后续的最终索引检查。
     * </p>
     *
     * @param referenceTarget 已解决的引用执行目标
     * @param barSeries       正在执行的序列
     * @param tradeType       待处理订单的交易方向
     * @return 激活目标，若不存在对应的激活 K 线则为 {@code null}
     */
    private ExecutionTarget activationTarget(ExecutionTarget referenceTarget, BarSeries barSeries,
            TradeType tradeType) {
        if (priceSource == PriceSource.CURRENT_CLOSE && referenceTarget.index() == Integer.MAX_VALUE) {
            return null;
        }
        int activationIndex = resolveActivationIndex(referenceTarget.index());
        if (activationIndex > barSeries.getEndIndex()) {
            return null;
        }
        return new ExecutionTarget(activationIndex, toLimitPrice(referenceTarget.price(), tradeType));
    }

    /**
     * 计算最后一个可能触发限价订单的 K 线，采用更宽的算术方法，并通过 {@link Integer#MAX_VALUE}
     * 进行限制。在最大指数附近激活时，不应使到期指数变为负数，因为这会导致订单在第一个激活的 K
     * 线上到期，而不是按照配置的时间间隔到期。到期时间并未被限制在序列的末尾： K 线序列管理器可以处理超过限制收盘价的原始 K 线，以平仓。
     *
     * @param activationIndex 激活 K 线索引
     * @param maxBarsToFill   可填写的 K 线数量，包括激活 K 线
     * @return 锁定到期指数，始终不低于激活指数
     */
    private static int expiryIndex(int activationIndex, int maxBarsToFill) {
        return (int) Math.min((long) activationIndex + maxBarsToFill - 1L, Integer.MAX_VALUE);
    }

    private Num toStopPrice(Num reference, TradeType tradeType) {
        Num one = reference.getNumFactory().one();
        if (tradeType == TradeType.BUY) {
            return reference.multipliedBy(one.plus(stopTriggerRatio));
        }
        return reference.multipliedBy(one.minus(stopTriggerRatio));
    }

    private Num toLimitPrice(Num reference, TradeType tradeType) {
        Num one = reference.getNumFactory().one();
        if (tradeType == TradeType.BUY) {
            return reference.multipliedBy(one.plus(limitOffsetRatio));
        }
        return reference.multipliedBy(one.minus(limitOffsetRatio));
    }

    private Num fillAmount(Num remainingAmount, Num barVolume) {
        Num availableAmount = remainingAmount;
        if (!Num.isNaNOrNull(barVolume)) {
            if (!barVolume.isPositive()) {
                return remainingAmount.getNumFactory().zero();
            }
            availableAmount = barVolume.multipliedBy(maxBarParticipationRate);
        }
        if (availableAmount.isNaN() || availableAmount.isNegativeOrZero()) {
            return remainingAmount.getNumFactory().zero();
        }
        if (availableAmount.isGreaterThan(remainingAmount)) {
            return remainingAmount;
        }
        return availableAmount;
    }

    private static boolean triggerReached(TradeType tradeType, Bar bar, Num stopPrice) {
        if (tradeType == TradeType.BUY) {
            return bar.getHighPrice().isGreaterThanOrEqual(stopPrice);
        }
        return bar.getLowPrice().isLessThanOrEqual(stopPrice);
    }

    private static boolean limitReachable(TradeType tradeType, Bar bar, Num limitPrice) {
        if (tradeType == TradeType.BUY) {
            return bar.getLowPrice().isLessThanOrEqual(limitPrice);
        }
        return bar.getHighPrice().isGreaterThanOrEqual(limitPrice);
    }

    private static Num amountOrZero(Num amount, BarSeries barSeries) {
        if (amount == null || amount.isNaN()) {
            return barSeries.numFactory().zero();
        }
        return amount;
    }

    private static Num resolveRequestedAmount(TradingRecord tradingRecord, Num defaultAmount) {
        if (tradingRecord.isClosed()) {
            return defaultAmount;
        }
        Position currentPosition = tradingRecord.getCurrentPosition();
        if (currentPosition.isOpened() && currentPosition.getEntry() != null
                && currentPosition.getEntry().getAmount() != null && !currentPosition.getEntry().getAmount().isNaN()) {
            return currentPosition.getEntry().getAmount();
        }
        return defaultAmount;
    }

    private void addRejectedOrder(TradingRecord tradingRecord, RejectedOrder rejection) {
        synchronized (stateLock) {
            rejectedOrders.computeIfAbsent(tradingRecord, ignored -> new ArrayList<>()).add(rejection);
        }
    }

    private PendingOrder pendingOrderOf(TradingRecord tradingRecord) {
        synchronized (stateLock) {
            return pendingOrders.get(tradingRecord);
        }
    }

    private void putPendingOrder(TradingRecord tradingRecord, PendingOrder order) {
        synchronized (stateLock) {
            pendingOrders.put(tradingRecord, order);
        }
    }

    private void removePendingOrder(TradingRecord tradingRecord) {
        synchronized (stateLock) {
            pendingOrders.remove(tradingRecord);
        }
    }

    private record Config(Num stopTriggerRatio, Num limitOffsetRatio, Num maxBarParticipation, int maxBarsToFill,
            PriceSource priceSource) {
    }

    /**
     * 已拒绝的限价订单元数据。
     *
     * @param signalIndex     策略信号索引
     * @param rejectionIndex  出现拒绝的 K 线索引
     * @param tradeType       交易方
     * @param requestedAmount 请求的数量
     * @param filledAmount    在拒绝之前，资金已被占用。
     * @param reason          拒绝原因
     * @since 0.22.4
     */
    public record RejectedOrder(int signalIndex, int rejectionIndex, TradeType tradeType, Num requestedAmount,
            Num filledAmount, String reason) {
    }

    /**
     * 待执行限价单的快照。
     *
     * @param signalIndex     策略信号索引
     * @param activationIndex 订单可执行的第一个索引
     * @param tradeType       订单方
     * @param requestedAmount 请求的数量
     * @param filledAmount    已成交的数量
     * @param stopPrice       停止触发价格
     * @param limitPrice      限价
     * @param expiryIndex     可填充的最后一根 K 线的索引
     * @param triggered       如果达到止损触发条件，则返回 true。
     * @param fills           当前成交量
     * @since 0.22.4
     */
    public record PendingOrderSnapshot(int signalIndex, int activationIndex, TradeType tradeType, Num requestedAmount,
            Num filledAmount, Num stopPrice, Num limitPrice, int expiryIndex, boolean triggered,
            List<TradeFill> fills) {
        public PendingOrderSnapshot {
            fills = List.copyOf(Objects.requireNonNull(fills, "fills must not be null"));
        }

        public List<TradeFill> fills() {
            return List.copyOf(fills);
        }
    }

    private static final class PendingOrder {
        private final int signalIndex;
        private final int activationIndex;
        private final TradeType tradeType;
        private final Num requestedAmount;
        private final Num stopPrice;
        private final Num limitPrice;
        private final int expiryIndex;
        private boolean triggered;
        private Num filledAmount;
        private final List<TradeFill> fills;

        private PendingOrder(int signalIndex, int activationIndex, TradeType tradeType, Num requestedAmount,
                Num stopPrice, Num limitPrice, int expiryIndex) {
            this.signalIndex = signalIndex;
            this.activationIndex = activationIndex;
            this.tradeType = tradeType;
            this.requestedAmount = requestedAmount;
            this.stopPrice = stopPrice;
            this.limitPrice = limitPrice;
            this.expiryIndex = expiryIndex;
            this.triggered = false;
            this.filledAmount = requestedAmount.getNumFactory().zero();
            this.fills = new ArrayList<>();
        }

        private Num remainingAmount() {
            return requestedAmount.minus(filledAmount);
        }

        private void recordFill(int index, Bar bar, Num price, Num amount) {
            fills.add(new TradeFill(index, bar.getEndTime(), price, amount, sideOf(tradeType)));
            filledAmount = filledAmount.plus(amount);
        }

        private boolean isCompletelyFilled() {
            return !requestedAmount.minus(filledAmount).isPositive();
        }

        private boolean hasAnyFill() {
            return filledAmount.isPositive();
        }

        private Trade toTrade(TradingRecord tradingRecord) {
            return Trade.fromFills(tradeType, fills, tradingRecord.getTransactionCostModel());
        }

        private RejectedOrder toExpiryRejection(int rejectionIndex) {
            return new RejectedOrder(signalIndex, rejectionIndex, tradeType, requestedAmount, filledAmount,
                    "Stop-limit order expired before filling requested amount");
        }

        private PendingOrderSnapshot snapshot() {
            return new PendingOrderSnapshot(signalIndex, activationIndex, tradeType, requestedAmount, filledAmount,
                    stopPrice, limitPrice, expiryIndex, triggered, List.copyOf(fills));
        }

        private static ExecutionSide sideOf(TradeType tradeType) {
            if (tradeType == TradeType.BUY) {
                return ExecutionSide.BUY;
            }
            return ExecutionSide.SELL;
        }
    }
}
