/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import static org.ta4j.core.num.NaN.NaN;

import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;

import org.ta4j.core.BaseTradingRecord.RecordedHoldingCostModel;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.num.Num;

/**
 * {@code Position} 表示一笔持仓。已平仓的持仓包含开仓和平仓两笔交易，未平仓的持仓快照只包含开仓交易。
 *
 * <p>
 * 平仓交易与开仓交易方向相反，具体如下：
 * <ul>
 * <li>多头持仓：买入开仓，卖出平仓。
 * <li>空头持仓：卖出开仓，买入平仓。
 * </ul>
 *
 * <p>
 * {@link TradingRecord} 查询未平仓头寸时也使用此类型，便于用统一的接口查询逐笔持仓和净敞口。
 * </p>
 *
 * <p>
 * Java 反序列化要求起始交易类型非空。有平仓交易时必须有开仓交易，开仓方向必须与起始交易类型一致，平仓方向必须与开仓方向相反，且交易成本模型不能为空。
 * 若缺少类数据、保存的状态不一致或保留的模型相互冲突，则抛出
 * {@link InvalidObjectException}。仍支持有效的初始、未平仓和已平仓状态，包括通过构造方法创建且平仓索引早于开仓索引的交易对。
 * </p>
 * <p>
 * 成本模型字段不参与序列化。加载后，持仓使用保留的交易成本模型，若没有则按零成本计算，再加上已记录的持仓成本。
 * </p>
 */
public class Position implements Serializable {

    @Serial
    private static final long serialVersionUID = -5484709075767220358L;

    private static final CostModel ZERO_COST_MODEL = new ZeroCostModel();

    /** 开仓交易 */
    private Trade entry;

    /** 平仓交易 */
    private Trade exit;

    /** 开仓交易类型 */
    private final TradeType startingType;

    /** 该资产交易的成本模型 */
    private final transient CostModel transactionCostModel;

    /** 持有资产的成本模型 */
    private final transient CostModel holdingCostModel;

    private final RecordedHoldingCostModel recordedHoldingCostModel;

    /** 构造方法，{@link #startingType} = 买入。 */
    public Position() {
        this(validateDefaultStartingPosition());
    }

    /**
     * 构造方法。
     *
     * @param startingType 该持仓的起始 {@link TradeType trade type}（即开仓交易的类型）
     */
    public Position(TradeType startingType) {
        this(validateDefaultStartingPosition(startingType));
    }

    /**
     * 构造方法。
     *
     * @param startingType         该持仓的起始 {@link TradeType trade type}（即开仓交易的类型）
     * @param transactionCostModel 该资产交易的成本模型
     * @param holdingCostModel     持有资产的成本模型（例如，借款）
     */
    public Position(TradeType startingType, CostModel transactionCostModel, CostModel holdingCostModel) {
        this(validateStartingPosition(startingType, transactionCostModel, holdingCostModel));
    }

    /**
     * 构造方法。
     *
     * @param entry 开仓交易 {@link Trade trade}
     * @param exit  平仓交易 {@link Trade trade}
     */
    public Position(Trade entry, Trade exit) {
        this(validateClosedPositionWithDefaults(entry, exit));
    }

    /**
     * 构造方法。
     *
     * @param entry                开仓交易 {@link Trade trade}
     * @param exit                 平仓交易 {@link Trade trade}
     * @param transactionCostModel 该资产交易的成本模型
     * @param holdingCostModel     持有资产的成本模型（例如，借款）
     */
    public Position(Trade entry, Trade exit, CostModel transactionCostModel, CostModel holdingCostModel) {
        this(validateClosedPosition(entry, exit, transactionCostModel, holdingCostModel));
    }

    /**
     * 创建未平仓头寸
     *
     * @param entry                开仓交易 {@link Trade trade}
     * @param transactionCostModel 该资产交易的成本模型
     * @param holdingCostModel     持有资产的成本模型（例如，借款）
     * @since 0.22.2
     */
    public Position(Trade entry, CostModel transactionCostModel, CostModel holdingCostModel) {
        this(validateOpenPosition(entry, transactionCostModel, holdingCostModel));
    }

    /**
     * @return 该持仓的开仓交易 {@link Trade trade}
     */
    public Trade getEntry() {
        return entry;
    }

    /**
     * @return 该持仓的平仓交易 {@link Trade trade}
     */
    public Trade getExit() {
        return exit;
    }

    /**
     * 返回该持仓的开仓方向。
     *
     * @return 开仓方向，尚未开仓时返回 {@code null}
     * @since 0.22.4
     */
    public ExecutionSide side() {
        if (entry == null) {
            return null;
        }
        return entry.isBuy() ? ExecutionSide.BUY : ExecutionSide.SELL;
    }

    /**
     * 返回该持仓的开仓数量。
     *
     * <p>
     * 对于汇总的未平仓头寸，此值为净持仓数量。
     * </p>
     *
     * @return 持仓数量，尚未开仓时返回 {@code null}
     * @since 0.22.4
     */
    public Num amount() {
        return entry == null ? null : entry.getAmount();
    }

    /**
     * 返回该持仓的平均开仓价格。
     *
     * <p>
     * 对于标准持仓，这是开仓交易的价格。对于累计未平仓持仓，这是净持仓的加权平均开仓价格。
     * </p>
     *
     * @return 平均开仓价，尚未开仓时返回 {@code null}
     * @since 0.22.4
     */
    public Num averageEntryPrice() {
        return entry == null ? null : entry.getPricePerAsset();
    }

    /**
     * 返回该持仓的总开仓成本。
     *
     * @return 开仓总成本，尚未开仓时返回 {@code null}
     * @since 0.22.4
     */
    public Num totalEntryCost() {
        return entry == null ? null : entry.getValue();
    }

    /**
     * 返回当前持仓对应的开仓手续费。
     *
     * <p>
     * 对于汇总的未平仓头寸，此值为剩余开仓手续费之和。
     * </p>
     *
     * @return 开仓手续费，尚未开仓时返回 {@code null}
     * @since 0.22.4
     */
    public Num totalFees() {
        return entry == null ? null : entry.getCost();
    }

    @Override
    public boolean equals(Object obj) {
        if (obj instanceof Position p) {
            return (entry == null ? p.getEntry() == null : entry.equals(p.getEntry()))
                    && (exit == null ? p.getExit() == null : exit.equals(p.getExit()));
        }
        return false;
    }

    @Override
    public int hashCode() {
        return Objects.hash(entry, exit);
    }

    /**
     * 在指定索引处执行开仓或平仓操作。
     *
     * @param index K 线索引
     * @return 交易
     * @see #operate(int, Num, Num)
     */
    public Trade operate(int index) {
        return operate(index, NaN, NaN);
    }

    /**
     * 在指定索引处执行开仓或平仓操作。
     *
     * @param index  K 线索引
     * @param price  价格
     * @param amount 数量
     * @return 交易
     * @throws IllegalStateException 当 {@link #isOpened()} 为真且索引 {@literal <}
     *                               开仓索引时抛出
     */
    public Trade operate(int index, Num price, Num amount) {
        CostModel effectiveTransactionCostModel = getTransactionCostModel();
        Trade trade = null;
        if (isNew()) {
            trade = operate(new BaseTrade(index, startingType, price, amount, effectiveTransactionCostModel));
        } else if (isOpened()) {
            if (index < entry.getIndex()) {
                throw new IllegalStateException("The index i is less than the entryTrade index");
            }
            trade = operate(
                    new BaseTrade(index, startingType.complementType(), price, amount, effectiveTransactionCostModel));
        }
        return trade;
    }

    /**
     * 以预构建的交易记录来操作持仓
     *
     * @param trade 要执行的交易
     * @return 交易
     * @since 0.22.4
     */
    public Trade operate(Trade trade) {
        Objects.requireNonNull(trade, "trade");
        CostModel effectiveTransactionCostModel = getTransactionCostModel();
        if (!trade.getCostModel().equals(effectiveTransactionCostModel)) {
            throw new IllegalArgumentException("Trades and the position must incorporate the same trading cost model");
        }
        if (isNew()) {
            if (trade.getType() != startingType) {
                throw new IllegalArgumentException("The first trade type must match the starting type");
            }
            entry = trade;
            return trade;
        }
        if (isOpened()) {
            if (trade.getType() != startingType.complementType()) {
                throw new IllegalArgumentException("The exit trade type must complement the entry trade type");
            }
            if (trade.getIndex() < entry.getIndex()) {
                throw new IllegalStateException("The index i is less than the entryTrade index");
            }
            exit = trade;
            return trade;
        }
        return null;
    }

    /**
     * @return 如果已平仓，则为 true；否则为 false
     */
    public boolean isClosed() {
        return (entry != null) && (exit != null);
    }

    /**
     * @return 如果已开仓且尚未平仓，则为 true；否则为 false
     */
    public boolean isOpened() {
        return (entry != null) && (exit == null);
    }

    /**
     * @return 如果持仓是新的，则返回 true，否则返回 false
     */
    public boolean isNew() {
        return (entry == null) && (exit == null);
    }

    /**
     * @return 如果已平仓且 {@link #getProfit()} > 0，则结果为真
     */
    public boolean hasProfit() {
        return getProfit().isPositive();
    }

    /**
     * @return 如果已平仓且 {@link #getProfit()} {@literal <} 0，则结果为 true
     */
    public boolean hasLoss() {
        return getProfit().isNegative();
    }

    /**
     * 计算如果平仓，该持仓的净利润。净利润包括所有交易成本。
     *
     * @return 该持仓的盈亏情况
     */
    public Num getProfit() {
        if (entry == null) {
            return NaN;
        }
        if (isOpened()) {
            return zero();
        } else {
            return getGrossProfit(exit.getPricePerAsset()).minus(getPositionCost());
        }
    }

    /**
     * 计算该持仓的净利润。如果持仓处于开放状态，则计算到最后一根 K 线为止的盈利。净利润包括所有交易费用。
     *
     * @param finalIndex 需要考虑的最终一根 K 线的索引（如果尚未平仓）
     * @param finalPrice 需要考虑的最终一根 K 线的价格（如果尚未平仓）
     * @return 该持仓的盈亏情况
     */
    public Num getProfit(int finalIndex, Num finalPrice) {
        if (entry == null) {
            return NaN;
        }
        Num grossProfit = getGrossProfit(finalPrice);
        Num tradingCost = getPositionCost(finalIndex);
        return grossProfit.minus(tradingCost);
    }

    /**
     * 计算如果平仓，该持仓的毛利润。毛利润不包括任何交易成本。
     *
     * @return 该持仓的毛利润
     */
    public Num getGrossProfit() {
        if (entry == null) {
            return NaN;
        }
        if (isOpened()) {
            return zero();
        } else {
            return getGrossProfit(exit.getPricePerAsset());
        }
    }

    /**
     * 计算该持仓的毛利润。毛利润不包括任何交易成本。
     *
     * @param finalPrice 需要考虑的最终一根 K 线的价格（如果尚未平仓）
     * @return 该持仓的盈亏情况
     */
    public Num getGrossProfit(Num finalPrice) {
        if (entry == null) {
            return NaN;
        }
        Num grossProfit;
        if (isOpened()) {
            grossProfit = entry.getAmount().multipliedBy(finalPrice).minus(entry.getValue());
        } else {
            grossProfit = exit.getValue().minus(entry.getValue());
        }

        // 多头持仓的利润等于空头持仓的损失
        if (entry.isSell()) {
            grossProfit = grossProfit.negate();
        }
        return grossProfit;
    }

    /**
     * 计算已平仓头寸的毛收益增长因子。计算时不扣除交易成本，并包含本金。
     *
     * @return 持仓的毛收益增长因子
     * @see #getGrossReturn(Num)
     */
    public Num getGrossReturn() {
        if (entry == null) {
            return NaN;
        }
        if (isOpened()) {
            return zero();
        } else {
            return getGrossReturn(exit.getPricePerAsset());
        }
    }

    /**
     * 计算按指定价格平仓时的毛收益增长因子，包含本金且不扣除交易成本。
     *
     * @param finalPrice 需要考虑的最终一根 K 线的价格（如果尚未平仓）
     * @return 持仓的毛收益增长因子
     * @see #getGrossReturn(Num, Num)
     */
    public Num getGrossReturn(Num finalPrice) {
        if (entry == null) {
            return NaN;
        }
        return getGrossReturn(getEntry().getPricePerAsset(), finalPrice);
    }

    /**
     * 计算持仓的毛收益增长因子。若开仓价或平仓价为 {@code NaN}，则使用给定 {@code barSeries} 中相应 K 线的收盘价。
     * 结果包含本金，未扣除交易成本。
     *
     * @param barSeries
     * @return 根据开仓价和平仓价计算的毛收益增长因子
     * @see #getGrossReturn(Num, Num)
     */
    public Num getGrossReturn(BarSeries barSeries) {
        Num entryPrice = getEntry().getPricePerAsset(barSeries);
        Num exitPrice = getExit().getPricePerAsset(barSeries);
        return getGrossReturn(entryPrice, exitPrice);
    }

    /**
     * 根据开仓价和平仓价计算毛收益增长因子，结果包含本金。
     *
     * <p>
     * 例如：
     * <ul>
     * <li>多头持仓盈利 4% 时返回 1.04。
     * <li>空头持仓亏损 4% 时返回 0.96。
     * </ul>
     *
     * @param entryPrice 开仓价
     * @param exitPrice  平仓价
     * @return 根据 entryPrice 和 exitPrice 计算的毛收益增长因子
     */
    public Num getGrossReturn(Num entryPrice, Num exitPrice) {
        if (getEntry().isBuy()) {
            return exitPrice.dividedBy(entryPrice);
        } else {
            Num one = entryPrice.getNumFactory().one();
            return ((exitPrice.dividedBy(entryPrice).minus(one)).negate()).plus(one);
        }
    }

    /**
     * 计算该持仓的总成本。
     *
     * @param finalIndex 需要考虑的最终一根 K 线的索引（如果尚未平仓）
     * @return 持仓成本
     */
    public Num getPositionCost(int finalIndex) {
        Num transactionCost = getTransactionCostModel().calculate(this, finalIndex);
        Num borrowingCost = getHoldingCost(finalIndex);
        return transactionCost.plus(borrowingCost);
    }

    /**
     * 计算已平仓头寸的总成本。
     *
     * @return 持仓成本
     */
    public Num getPositionCost() {
        Num transactionCost = getTransactionCostModel().calculate(this);
        Num borrowingCost = getHoldingCost();
        return transactionCost.plus(borrowingCost);
    }

    /**
     * 计算已平仓头寸的持仓成本。
     *
     * @return 持仓成本
     */
    public Num getHoldingCost() {
        return getHoldingCostModel().calculate(this);
    }

    /**
     * 计算该持仓的持仓成本。
     *
     * @param finalIndex 需要考虑的最终一根 K 线的索引（如果尚未平仓）
     * @return 持仓成本
     */
    public Num getHoldingCost(int finalIndex) {
        return getHoldingCostModel().calculate(this, finalIndex);
    }

    /**
     * @return 交易成本模型。反序列化后使用保留的交易成本模型，优先使用开仓交易的模型，均不可用时按零成本计算。
     *
     * @since 0.22.2
     */
    public CostModel getTransactionCostModel() {
        if (transactionCostModel != null) {
            return transactionCostModel;
        }
        if (entry == null) {
            return ZERO_COST_MODEL;
        }
        CostModel entryModel = entry.getCostModel();
        if (exit != null && hasRestoredDefaultCostModel(entry, entryModel)) {
            CostModel exitModel = exit.getCostModel();
            if (!hasRestoredDefaultCostModel(exit, exitModel)) {
                return exitModel;
            }
        }
        return entryModel;
    }

    private static boolean hasRestoredDefaultCostModel(Trade trade, CostModel model) {
        // BaseTrade 没有保持其配置好的模型，与保留的模型不同。
        return trade instanceof BaseTrade && model instanceof ZeroCostModel;
    }

    /**
     * @return 持仓成本模型；在反序列化后，只记录成本。
     *
     * @since 0.22.2
     */
    public CostModel getHoldingCostModel() {
        if (holdingCostModel != null) {
            return holdingCostModel;
        }
        return recordedHoldingCostModel == null ? ZERO_COST_MODEL : recordedHoldingCostModel;
    }

    /**
     * @return {@link #startingType}
     */
    public TradeType getStartingType() {
        return startingType;
    }

    private Position(ValidatedStartingPosition config) {
        this.startingType = config.startingType();
        this.transactionCostModel = config.transactionCostModel();
        this.holdingCostModel = config.holdingCostModel();
        this.recordedHoldingCostModel = holdingCostModel instanceof RecordedHoldingCostModel recorded ? recorded : null;
    }

    private Position(ValidatedClosedPosition config) {
        this.startingType = config.entry().getType();
        this.entry = config.entry();
        this.exit = config.exit();
        this.transactionCostModel = config.transactionCostModel();
        this.holdingCostModel = config.holdingCostModel();
        this.recordedHoldingCostModel = holdingCostModel instanceof RecordedHoldingCostModel recorded ? recorded : null;
    }

    private Position(ValidatedOpenPosition config) {
        this.startingType = config.entry().getType();
        this.entry = config.entry();
        this.exit = null;
        this.transactionCostModel = config.transactionCostModel();
        this.holdingCostModel = config.holdingCostModel();
        this.recordedHoldingCostModel = holdingCostModel instanceof RecordedHoldingCostModel recorded ? recorded : null;
    }

    private static ValidatedStartingPosition validateStartingPosition(TradeType startingType,
            CostModel transactionCostModel, CostModel holdingCostModel) {
        if (startingType == null) {
            throw new IllegalArgumentException("Starting type must not be null");
        }
        return new ValidatedStartingPosition(startingType, transactionCostModel, holdingCostModel);
    }

    private static ValidatedStartingPosition validateDefaultStartingPosition() {
        return validateStartingPosition(TradeType.BUY, new ZeroCostModel(), new ZeroCostModel());
    }

    private static ValidatedStartingPosition validateDefaultStartingPosition(TradeType startingType) {
        return validateStartingPosition(startingType, new ZeroCostModel(), new ZeroCostModel());
    }

    private static CostModel defaultTransactionCostModel(Trade entry) {
        return Objects.requireNonNull(entry, "entry").getCostModel();
    }

    private static ValidatedClosedPosition validateClosedPositionWithDefaults(Trade entry, Trade exit) {
        return validateClosedPosition(entry, exit, defaultTransactionCostModel(entry), new ZeroCostModel());
    }

    private static ValidatedClosedPosition validateClosedPosition(Trade entry, Trade exit,
            CostModel transactionCostModel, CostModel holdingCostModel) {
        Trade validatedEntry = Objects.requireNonNull(entry, "entry");
        Trade validatedExit = Objects.requireNonNull(exit, "exit");

        if (validatedEntry.getType().equals(validatedExit.getType())) {
            throw new IllegalArgumentException("Both trades must have different types");
        }
        if (!(validatedEntry.getCostModel().equals(transactionCostModel))
                || !(validatedExit.getCostModel().equals(transactionCostModel))) {
            throw new IllegalArgumentException("Trades and the position must incorporate the same trading cost model");
        }

        return new ValidatedClosedPosition(validatedEntry, validatedExit, transactionCostModel, holdingCostModel);
    }

    private static ValidatedOpenPosition validateOpenPosition(Trade entry, CostModel transactionCostModel,
            CostModel holdingCostModel) {
        Trade validatedEntry = Objects.requireNonNull(entry, "entry");
        if (!(validatedEntry.getCostModel().equals(transactionCostModel))) {
            throw new IllegalArgumentException("Trades and the position must incorporate the same trading cost model");
        }
        return new ValidatedOpenPosition(validatedEntry, transactionCostModel, holdingCostModel);
    }

    private record ValidatedStartingPosition(TradeType startingType, CostModel transactionCostModel,
            CostModel holdingCostModel) {
    }

    private record ValidatedClosedPosition(Trade entry, Trade exit, CostModel transactionCostModel,
            CostModel holdingCostModel) {
    }

    private record ValidatedOpenPosition(Trade entry, CostModel transactionCostModel, CostModel holdingCostModel) {
    }

    /**
     * @return 数字 0 的数量
     */
    private Num zero() {
        return entry.getNetPrice().getNumFactory().zero();
    }

    /**
     * 恢复并验证已保存的持仓信息。
     *
     * @param stream 对象流
     * @throws IOException            如果阅读失败
     * @throws ClassNotFoundException 如果序列化类不可用
     * @throws InvalidObjectException 如果保存的持仓不一致
     */
    @Serial
    private void readObject(ObjectInputStream stream) throws IOException, ClassNotFoundException {
        stream.defaultReadObject();
        if (startingType == null) {
            throw new InvalidObjectException("Starting type must not be null");
        }
        if (entry == null) {
            if (exit != null) {
                throw new InvalidObjectException("Position cannot have an exit without an entry");
            }
            return;
        }
        if (entry.getType() != startingType) {
            throw new InvalidObjectException("Entry trade type must match the starting type");
        }
        CostModel entryCostModel = entry.getCostModel();
        if (entryCostModel == null) {
            throw new InvalidObjectException("Entry trade cost model must not be null");
        }
        if (exit != null) {
            if (exit.getType() != startingType.complementType()) {
                throw new InvalidObjectException("Exit trade type must complement the entry trade type");
            }
            CostModel exitCostModel = exit.getCostModel();
            if (exitCostModel == null
                    || (!entryCostModel.equals(exitCostModel) && !hasRestoredDefaultCostModel(entry, entryCostModel)
                            && !hasRestoredDefaultCostModel(exit, exitCostModel))) {
                throw new InvalidObjectException("Trades must incorporate the same trading cost model");
            }
        }
    }

    @Serial
    private void readObjectNoData() throws InvalidObjectException {
        throw new InvalidObjectException("Position class data is required");
    }

    @Override
    public String toString() {
        return "Entry: " + entry + " exit: " + exit;
    }
}
