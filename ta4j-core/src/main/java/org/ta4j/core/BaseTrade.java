/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.Serial;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.analysis.cost.RecordedTradeCostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.num.Num;

/**
 * 用于回测和实时操作的统一 {@link Trade} 实现。
 *
 * <ul>
 * <li>执行交易的索引（在 {@link BarSeries bar series} 中）
 * <li>a {@link Trade.TradeType type}（买入或卖出）
 * <li>a pricePerAsset（可选）
 * <li>交易数量（可选）
 * </ul>
 *
 * A {@link Position position} 是一对互补的交易。
 *
 * <p>
 * 这些交易由一个或多个 {@link TradeFill} 条目支持。标量构造方法会创建单个成交；聚合构造方法则保留完整的成交过程。
 * </p>
 *
 * @since 0.22.4
 */
public class BaseTrade implements Trade {

    @Serial
    private static final long serialVersionUID = -905474949010114150L;

    private static final Gson GSON = new Gson();
    private static final CostModel DEFAULT_COST_MODEL = new ZeroCostModel();

    /** 交易的类型。 */
    private final Trade.TradeType type;

    /** 执行交易的索引 */
    private final int index;

    /** 每资产交易价格。 */
    private Num pricePerAsset;

    /**
     * 该交易每资产的总价格（即 {@link #pricePerAsset} 与 {@link #cost} 的乘积）。
     */
    private Num netPrice;

    /** 交易数量。 */
    private final Num amount;

    /** 该交易的实际成交（标量交易为单一成交）。 */
    private final List<TradeFill> fills;

    /** 执行时间戳 */
    private final Instant time;

    /** 执行方。 */
    private final ExecutionSide side;

    /** 可选订单编号 */
    private final String orderId;

    /** 可选的关联 ID。 */
    private final String correlationId;

    /**
     * 此交易的模拟执行成本，源自配置的 {@link CostModel}。
     */
    private Num cost;

    /** 交易执行的成本模型。 */
    private transient CostModel costModel;

    /**
     * 构造方法。
     *
     * @param index  执行交易时的 K 线索引
     * @param series K 线序列
     * @param type   交易类型
     */
    protected BaseTrade(int index, BarSeries series, Trade.TradeType type) {
        this(seriesConfig(index, series, type));
    }

    /**
     * 构造方法。
     *
     * @param index  执行交易时的 K 线索引
     * @param series K 线序列
     * @param type   交易类型
     * @param amount 交易数量
     */
    protected BaseTrade(int index, BarSeries series, Trade.TradeType type, Num amount) {
        this(seriesConfig(index, series, type, amount));
    }

    /**
     * 构造方法。
     *
     * @param index                执行交易时的 K 线索引
     * @param series               K 线序列
     * @param type                 交易类型
     * @param amount               交易数量
     * @param transactionCostModel 交易执行的成本模型
     */
    protected BaseTrade(int index, BarSeries series, Trade.TradeType type, Num amount, CostModel transactionCostModel) {
        this(seriesConfig(index, series, type, amount, transactionCostModel));
    }

    /**
     * 构造方法。
     *
     * @param index         执行交易时的 K 线索引
     * @param type          交易类型
     * @param pricePerAsset 每单位资产的成交价
     */
    protected BaseTrade(int index, Trade.TradeType type, Num pricePerAsset) {
        this(priceConfig(index, type, pricePerAsset));
    }

    /**
     * 构造方法。
     *
     * @param index         执行交易时的 K 线索引
     * @param type          交易类型
     * @param pricePerAsset 每单位资产的成交价
     * @param amount        交易数量
     */
    protected BaseTrade(int index, Trade.TradeType type, Num pricePerAsset, Num amount) {
        this(priceConfig(index, type, pricePerAsset, amount));
    }

    /**
     * 构造方法。
     *
     * @param index                执行交易时的 K 线索引
     * @param type                 交易类型
     * @param pricePerAsset        每单位资产的成交价
     * @param amount               交易数量
     * @param transactionCostModel 交易执行的成本模型
     */
    protected BaseTrade(int index, Trade.TradeType type, Num pricePerAsset, Num amount,
            CostModel transactionCostModel) {
        this(priceConfig(index, type, pricePerAsset, amount, transactionCostModel));
    }

    /**
     * 多成交交易的构造方法
     *
     * @param type                 交易类型
     * @param fills                实际成交（不能为空）
     * @param transactionCostModel 交易执行的成本模型
     * @since 0.22.4
     */
    protected BaseTrade(Trade.TradeType type, List<TradeFill> fills, CostModel transactionCostModel) {
        this(fillConfig(type, fills, transactionCostModel));
    }

    private BaseTrade(TradeConfig config) {
        this.type = config.type();
        this.index = config.index();
        this.pricePerAsset = config.pricePerAsset();
        this.netPrice = config.netPrice();
        this.amount = config.amount();
        this.fills = config.fills();
        this.time = config.time();
        this.side = config.side();
        this.orderId = config.orderId();
        this.correlationId = config.correlationId();
        this.cost = config.cost();
        this.costModel = config.costModel();
    }

    private static TradeConfig seriesConfig(int index, BarSeries series, Trade.TradeType type) {
        return seriesConfig(index, series, type, series.numFactory().one());
    }

    private static TradeConfig seriesConfig(int index, BarSeries series, Trade.TradeType type, Num amount) {
        return seriesConfig(index, series, type, amount, new ZeroCostModel());
    }

    private static TradeConfig seriesConfig(int index, BarSeries series, Trade.TradeType type, Num amount,
            CostModel transactionCostModel) {
        Num executionPrice = series.getBar(index).getClosePrice();
        Instant executionTime = series.getBar(index).getEndTime();
        ExecutionSide side = executionSide(type);
        List<TradeFill> fills = List.of(new TradeFill(index, executionTime, executionPrice, amount, side));
        return config(type, index, executionTime, executionPrice, amount, side, null, null, fills,
                transactionCostModel);
    }

    private static TradeConfig priceConfig(int index, Trade.TradeType type, Num pricePerAsset) {
        return priceConfig(index, type, pricePerAsset, pricePerAsset.getNumFactory().one());
    }

    private static TradeConfig priceConfig(int index, Trade.TradeType type, Num pricePerAsset, Num amount) {
        return priceConfig(index, type, pricePerAsset, amount, new ZeroCostModel());
    }

    private static TradeConfig priceConfig(int index, Trade.TradeType type, Num pricePerAsset, Num amount,
            CostModel transactionCostModel) {
        ExecutionSide side = executionSide(type);
        List<TradeFill> fills = List.of(new TradeFill(index, null, pricePerAsset, amount, side));
        return config(type, index, null, pricePerAsset, amount, side, null, null, fills, transactionCostModel);
    }

    private static TradeConfig fillConfig(Trade.TradeType type, List<TradeFill> fills, CostModel transactionCostModel) {
        Objects.requireNonNull(type, "type");
        CostModel validatedCostModel = Objects.requireNonNull(transactionCostModel, "transactionCostModel");
        FillSummary fillSummary = summarizeFills(type, fills);
        FillMetadata metadata = summarizeMetadata(type, fillSummary.firstFill());
        return config(type, fillSummary.firstFill().index(), metadata.time(), fillSummary.weightedAveragePrice(),
                fillSummary.totalAmount(), metadata.side(), metadata.orderId(), metadata.correlationId(),
                fillSummary.fills(), validatedCostModel);
    }

    /**
     * 用于实时执行交易的构造方法。
     *
     * @param index         交易索引
     * @param time          执行时间戳
     * @param pricePerAsset 每资产执行价格
     * @param amount        执行金额
     * @param fee           记录的执行费用（可选，默认为零）
     * @param side          执行方
     * @param orderId       可选的订单编号
     * @param correlationId 可选相关性编号
     * @since 0.22.4
     */
    public BaseTrade(int index, Instant time, Num pricePerAsset, Num amount, Num fee, ExecutionSide side,
            String orderId, String correlationId) {
        this(liveConfig(index, time, pricePerAsset, amount, fee, side, orderId, correlationId));
    }

    private static TradeConfig liveConfig(int index, Instant time, Num pricePerAsset, Num amount, Num fee,
            ExecutionSide side, String orderId, String correlationId) {
        if (index < 0) {
            throw new IllegalArgumentException("index must be >= 0");
        }
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(pricePerAsset, "pricePerAsset");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(side, "side");
        Num normalizedFee = fee == null ? pricePerAsset.getNumFactory().zero() : fee;
        List<TradeFill> fills = List
                .of(new TradeFill(index, time, pricePerAsset, amount, normalizedFee, side, orderId, correlationId));
        return config(side.toTradeType(), index, time, pricePerAsset, amount, side, orderId, correlationId, fills,
                RecordedTradeCostModel.INSTANCE);
    }

    @Override
    public Trade.TradeType getType() {
        return type;
    }

    @Override
    public Num getCost() {
        return cost;
    }

    @Override
    public int getIndex() {
        return index;
    }

    @Override
    public Num getPricePerAsset() {
        return pricePerAsset;
    }

    @Override
    public Num getPricePerAsset(BarSeries barSeries) {
        if (pricePerAsset.isNaN()) {
            return barSeries.getBar(index).getClosePrice();
        }
        return pricePerAsset;
    }

    @Override
    public Num getNetPrice() {
        return netPrice;
    }

    @Override
    public Num getAmount() {
        return amount;
    }

    @Override
    public Instant getTime() {
        return time;
    }

    @Override
    public String getOrderId() {
        return orderId;
    }

    @Override
    public String getCorrelationId() {
        return correlationId;
    }

    @Override
    public List<TradeFill> getFills() {
        return exportedFills();
    }

    @Override
    public List<TradeFill> getRecordedFills() {
        return List.copyOf(fills);
    }

    /**
     * @return 执行时间戳
     * @since 0.22.4
     */
    public Instant time() {
        return time;
    }

    /**
     * @return 每资产执行价格
     * @since 0.22.4
     */
    public Num price() {
        return pricePerAsset;
    }

    /**
     * @return 执行金额
     * @since 0.22.4
     */
    public Num amount() {
        return amount;
    }

    /**
     * @return 记录费用/成本
     * @since 0.22.4
     */
    public Num fee() {
        return cost;
    }

    /**
     * @return 执行方
     * @since 0.22.4
     */
    public ExecutionSide side() {
        return side;
    }

    /**
     * @return 可选的订单编号
     * @since 0.22.4
     */
    public String orderId() {
        return orderId;
    }

    /**
     * @return 可选相关性编号
     * @since 0.22.4
     */
    public String correlationId() {
        return correlationId;
    }

    /**
     * @return 配置的成本模型，或者在未设置瞬态模型时，反序列化后的零成本模型。
     *
     * @since 0.22.4
     */
    @Override
    public CostModel getCostModel() {
        return costModel == null ? DEFAULT_COST_MODEL : costModel;
    }

    private static TradeConfig config(Trade.TradeType type, int index, Instant time, Num pricePerAsset, Num amount,
            ExecutionSide side, String orderId, String correlationId, List<TradeFill> fills,
            CostModel transactionCostModel) {
        CostModel validatedCostModel = Objects.requireNonNull(transactionCostModel, "transactionCostModel");
        PriceCost priceCost = priceCost(type, pricePerAsset, amount, fills, validatedCostModel);
        return new TradeConfig(type, index, pricePerAsset, priceCost.netPrice(), amount, List.copyOf(fills), time, side,
                orderId, correlationId, priceCost.cost(), validatedCostModel);
    }

    private static PriceCost priceCost(Trade.TradeType type, Num pricePerAsset, Num amount, List<TradeFill> fills,
            CostModel transactionCostModel) {
        Num cost = resolveCost(transactionCostModel, pricePerAsset, amount, fills);

        final Num netPrice;
        if (amount.isZero()) {
            netPrice = pricePerAsset;
        } else {
            Num costPerAsset = cost.dividedBy(amount);
            // 在交易中将交易成本计入 pricePerAsset
            if (type.equals(Trade.TradeType.BUY)) {
                netPrice = pricePerAsset.plus(costPerAsset);
            } else {
                netPrice = pricePerAsset.minus(costPerAsset);
            }
        }
        return new PriceCost(cost, netPrice);
    }

    private static Num resolveCost(CostModel transactionCostModel, Num pricePerAsset, Num amount,
            List<TradeFill> fills) {
        if (transactionCostModel instanceof RecordedTradeCostModel) {
            return sumFillFees(pricePerAsset.getNumFactory().zero(), fills);
        }
        return transactionCostModel.calculate(pricePerAsset, amount);
    }

    private static Num sumFillFees(Num zero, List<TradeFill> fills) {
        Num totalFee = zero;
        for (TradeFill fill : fills) {
            totalFee = totalFee.plus(fill.fee());
        }
        return totalFee;
    }

    private static FillSummary summarizeFills(Trade.TradeType tradeType, List<TradeFill> fills) {
        Objects.requireNonNull(fills, "fills");
        if (fills.isEmpty()) {
            throw new IllegalArgumentException("fills must not be empty");
        }
        Num totalAmount = fills.getFirst().amount().getNumFactory().zero();
        Num weightedPrice = fills.getFirst().price().getNumFactory().zero();
        TradeFill earliestFill = fills.getFirst();
        ExecutionSide expectedSide = executionSide(tradeType);
        for (TradeFill fill : fills) {
            if (fill.side() != null && fill.side() != expectedSide) {
                throw new IllegalArgumentException("fill side must match trade type at index " + fill.index());
            }
            if (fill.price().isNaN()) {
                throw new IllegalArgumentException("fill price must be set");
            }
            if (fill.amount().isNaN() || fill.amount().isZero() || fill.amount().isNegative()) {
                throw new IllegalArgumentException("fill amount must be positive");
            }
            if (fill.index() < earliestFill.index()) {
                earliestFill = fill;
            }
            totalAmount = totalAmount.plus(fill.amount());
            weightedPrice = weightedPrice.plus(fill.price().multipliedBy(fill.amount()));
        }
        return new FillSummary(List.copyOf(fills), earliestFill, totalAmount, weightedPrice.dividedBy(totalAmount));
    }

    private static FillMetadata summarizeMetadata(Trade.TradeType tradeType, TradeFill firstFill) {
        Instant firstTime = firstFill.time();
        String firstOrderId = firstFill.orderId();
        String firstCorrelationId = firstFill.correlationId();
        ExecutionSide resolvedSide = firstFill.side() == null ? executionSide(tradeType) : firstFill.side();
        return new FillMetadata(firstTime, resolvedSide, firstOrderId, firstCorrelationId);
    }

    /**
     * 将成交操作按照建模后的交易级别成本重新分配，当未记录具体的每笔成交费用时，即采用此方式处理成交操作。
     */
    private List<TradeFill> exportedFills() {
        if (fills.isEmpty() || cost == null || cost.isNaN()) {
            return fills;
        }

        CostModel effectiveCostModel = getCostModel();
        if (effectiveCostModel instanceof RecordedTradeCostModel) {
            return fills;
        }

        Num zero = fills.getFirst().price().getNumFactory().zero();
        Num recordedFeeTotal = sumFillFees(zero, fills);
        Num residualFee = cost.minus(recordedFeeTotal);
        if (!residualFee.isPositive()) {
            return fills;
        }

        Num totalWeight = totalFillWeight(zero);
        if (totalWeight.isZero()) {
            return fills;
        }

        Num remainingFee = residualFee;
        List<TradeFill> adjustedFills = new ArrayList<>(fills.size());
        for (int i = 0; i < fills.size(); i++) {
            TradeFill fill = fills.get(i);
            Num feeShare = i == fills.size() - 1 ? remainingFee
                    : residualFee.multipliedBy(fillWeight(fill)).dividedBy(totalWeight);
            remainingFee = remainingFee.minus(feeShare);
            adjustedFills.add(copyWithFee(fill, fill.fee().plus(feeShare)));
        }
        return List.copyOf(adjustedFills);
    }

    private Num totalFillWeight(Num zero) {
        Num totalWeight = zero;
        for (TradeFill fill : fills) {
            totalWeight = totalWeight.plus(fillWeight(fill));
        }
        return totalWeight;
    }

    private Num fillWeight(TradeFill fill) {
        return fill.price().multipliedBy(fill.amount());
    }

    private TradeFill copyWithFee(TradeFill fill, Num fee) {
        return new TradeFill(fill.index(), fill.time(), fill.price(), fill.amount(), fee, fill.side(), fill.orderId(),
                fill.correlationId());
    }

    private static ExecutionSide executionSide(Trade.TradeType tradeType) {
        if (tradeType == Trade.TradeType.BUY) {
            return ExecutionSide.BUY;
        }
        return ExecutionSide.SELL;
    }

    @Override
    public boolean isBuy() {
        return type == Trade.TradeType.BUY;
    }

    @Override
    public boolean isSell() {
        return type == Trade.TradeType.SELL;
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, index, time, pricePerAsset, amount, cost, side, orderId, correlationId);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof BaseTrade other)) {
            return false;
        }
        return Objects.equals(type, other.type) && Objects.equals(index, other.index)
                && Objects.equals(time, other.time) && Objects.equals(pricePerAsset, other.pricePerAsset)
                && Objects.equals(amount, other.amount) && Objects.equals(cost, other.cost)
                && Objects.equals(side, other.side) && Objects.equals(orderId, other.orderId)
                && Objects.equals(correlationId, other.correlationId);
    }

    @Override
    public String toString() {
        JsonObject json = new JsonObject();
        json.addProperty("type", type == null ? null : type.name());
        json.addProperty("index", index);
        json.addProperty("time", time == null ? null : time.toString());
        json.addProperty("pricePerAsset", pricePerAsset == null ? null : pricePerAsset.toString());
        json.addProperty("netPrice", netPrice == null ? null : netPrice.toString());
        json.addProperty("amount", amount == null ? null : amount.toString());
        json.addProperty("cost", cost == null ? null : cost.toString());
        json.addProperty("side", side == null ? null : side.name());
        json.addProperty("orderId", orderId);
        json.addProperty("correlationId", correlationId);
        return GSON.toJson(json);
    }

    /**
     * 返回此交易的副本，并赋予新的索引
     *
     * @param index 交易索引
     * @return 使用提供的索引进行交易
     * @since 0.22.4
     */
    public BaseTrade withIndex(int index) {
        if (index < 0) {
            throw new IllegalArgumentException("index must be >= 0");
        }
        int delta = index - this.index;
        List<TradeFill> indexedFills = fills.stream()
                .map(fill -> new TradeFill(fill.index() + delta, fill.time(), fill.price(), fill.amount(), fill.fee(),
                        fill.side(), fill.orderId(), fill.correlationId()))
                .toList();
        return new BaseTrade(type, indexedFills, resolveCopyCostModel(indexedFills));
    }

    private CostModel resolveCopyCostModel(List<TradeFill> indexedFills) {
        if (costModel != null) {
            return costModel;
        }
        Num fillFeeTotal = sumFillFees(cost.getNumFactory().zero(), indexedFills);
        if (cost.equals(fillFeeTotal)) {
            return RecordedTradeCostModel.INSTANCE;
        }
        return new PreservedTradeCostModel(cost);
    }

    private record FillSummary(List<TradeFill> fills, TradeFill firstFill, Num totalAmount, Num weightedAveragePrice) {
    }

    private record FillMetadata(Instant time, ExecutionSide side, String orderId, String correlationId) {
    }

    private record PriceCost(Num cost, Num netPrice) {
    }

    private record TradeConfig(Trade.TradeType type, int index, Num pricePerAsset, Num netPrice, Num amount,
            List<TradeFill> fills, Instant time, ExecutionSide side, String orderId, String correlationId, Num cost,
            CostModel costModel) {
    }

    private static final class PreservedTradeCostModel implements CostModel {

        private final Num preservedCost;

        private PreservedTradeCostModel(Num preservedCost) {
            this.preservedCost = Objects.requireNonNull(preservedCost, "preservedCost");
        }

        @Override
        public Num calculate(Position position, int finalIndex) {
            return preservedCost;
        }

        @Override
        public Num calculate(Position position) {
            return preservedCost;
        }

        @Override
        public Num calculate(Num price, Num amount) {
            return preservedCost;
        }

        @Override
        public boolean equals(CostModel otherModel) {
            if (!(otherModel instanceof PreservedTradeCostModel other)) {
                return false;
            }
            return preservedCost.equals(other.preservedCost);
        }
    }

    @Serial
    private void readObject(ObjectInputStream stream) throws IOException, ClassNotFoundException {
        stream.defaultReadObject();
        if (index < -1) {
            throw new InvalidObjectException("Index must be at least -1");
        }
        if (type == null) {
            throw new InvalidObjectException("Type must not be null");
        }
        if (pricePerAsset == null) {
            throw new InvalidObjectException("Price per asset must not be null");
        }
        if (amount == null) {
            throw new InvalidObjectException("Amount must not be null");
        }
        if (fills == null) {
            throw new InvalidObjectException("Fills list must not be null");
        }
        if (cost == null) {
            throw new InvalidObjectException("Cost must not be null");
        }
        if (netPrice == null) {
            throw new InvalidObjectException("Net price must not be null");
        }
    }

    @Serial
    private void readObjectNoData() throws InvalidObjectException {
        throw new InvalidObjectException("BaseTrade class data is required");
    }

}
