/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.io.Serial;
import java.time.Instant;
import java.util.Objects;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.analysis.cost.RecordedTradeCostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.utils.DeprecationNotifier;

/**
 * 已弃用的实时交易兼容性接口
 *
 * <p>
 * 使用 {@link BaseTradingRecord} 表示新代码。这种类型在 0.22.x
 * 版本中仍然可用，因此现有的适配器可以在不造成硬性补丁线中断的情况下进行迁移。
 * </p>
 *
 * @since 0.22.2
 */
@Deprecated(since = "0.22.4")
public class LiveTradingRecord extends BaseTradingRecord implements PositionLedger {

    @Serial
    private static final long serialVersionUID = 7960596064337713648L;

    /**
     * 创建默认买入开仓、按先进先出（FIFO）方式匹配的实盘交易记录。
     *
     * @since 0.22.2
     */
    public LiveTradingRecord() {
        this(TradeType.BUY);
    }

    /**
     * 创建实时交易记录
     *
     * @param startingType 开仓交易类型
     * @since 0.22.2
     */
    public LiveTradingRecord(TradeType startingType) {
        this(startingType, ExecutionMatchPolicy.FIFO, RecordedTradeCostModel.INSTANCE, new ZeroCostModel(), null, null);
    }

    /**
     * 创建实时交易记录
     *
     * @param startingType         开仓交易类型
     * @param matchPolicy          匹配政策
     * @param transactionCostModel 以记录费用代替忽略
     * @param holdingCostModel     持仓成本模型
     * @param startIndex           可选起始索引
     * @param endIndex             可选结束索引
     * @since 0.22.2
     */
    public LiveTradingRecord(TradeType startingType, ExecutionMatchPolicy matchPolicy, CostModel transactionCostModel,
            CostModel holdingCostModel, Integer startIndex, Integer endIndex) {
        super(startingType, matchPolicy, RecordedTradeCostModel.INSTANCE,
                holdingCostModel == null ? new ZeroCostModel() : holdingCostModel, startIndex, endIndex);
        warnDeprecated();
    }

    /**
     * 使用自动递增的订单索引记录实时交易。
     *
     * @param trade 实时交易
     * @since 0.22.2
     */
    public void recordFill(LiveTrade trade) {
        Objects.requireNonNull(trade, "trade");
        TradeFill fill = new TradeFill(-1, trade.time(), trade.price(), trade.amount(), trade.fee(), trade.side(),
                trade.orderId(), trade.correlationId());
        super.operate(Trade.fromFill(fill));
    }

    /**
     * 使用提供的交易索引来记录实时交易。
     *
     * @param index 交易索引
     * @param trade 实时交易
     * @since 0.22.2
     */
    public void recordFill(int index, LiveTrade trade) {
        Objects.requireNonNull(trade, "trade");
        TradeFill fill = new TradeFill(index, trade.time(), trade.price(), trade.amount(), trade.fee(), trade.side(),
                trade.orderId(), trade.correlationId());
        super.operate(Trade.fromFill(fill));
    }

    /**
     * 使用已弃用的 {@link ExecutionFill} 合约记录实时成交。
     *
     * @param fill 实际成交
     * @since 0.22.2
     */
    public void recordExecutionFill(ExecutionFill fill) {
        Objects.requireNonNull(fill, "fill");
        ExecutionSide side = resolveExecutionSide(fill.side());
        Instant time = fill.time() == null ? Instant.EPOCH : fill.time();
        TradeFill tradeFill = new TradeFill(fill.index(), time, fill.price(), fill.amount(), fill.fee(), side,
                fill.orderId(), fill.correlationId());
        super.operate(Trade.fromFill(tradeFill));
    }

    /**
     * 在反序列化后重新为临时成本模型补水。
     *
     * <p>
     * 实时交易记录始终使用 {@link RecordedTradeCostModel} 表示交易成本。
     * </p>
     *
     * @param holdingCostModel 持仓成本模型，空值默认为 {@link ZeroCostModel}
     * @since 0.22.2
     */
    @Override
    public void rehydrate(CostModel holdingCostModel) {
        rehydrate(RecordedTradeCostModel.INSTANCE, holdingCostModel);
    }

    /**
     * 在反序列化后重新为临时成本模型补水。
     *
     * <p>
     * 实时交易记录始终使用 {@link RecordedTradeCostModel} 表示交易成本。提供的交易成本模型将被忽略。
     * </p>
     *
     * @param transactionCostModel 以记录费用代替忽略
     * @param holdingCostModel     持仓成本模型，空值默认为 {@link ZeroCostModel}
     * @since 0.22.2
     */
    @Override
    public void rehydrate(CostModel transactionCostModel, CostModel holdingCostModel) {
        super.rehydrate(RecordedTradeCostModel.INSTANCE, holdingCostModel);
    }

    private ExecutionSide resolveExecutionSide(ExecutionSide side) {
        if (side != null) {
            return side;
        }
        Position currentPosition = getCurrentPosition();
        if (currentPosition == null || !currentPosition.isOpened() || currentPosition.getEntry() == null) {
            return getStartingType() == TradeType.BUY ? ExecutionSide.BUY : ExecutionSide.SELL;
        }
        return currentPosition.getEntry().isBuy() ? ExecutionSide.SELL : ExecutionSide.BUY;
    }

    private static void warnDeprecated() {
        DeprecationNotifier.warnOnce(LiveTradingRecord.class, "org.ta4j.core.BaseTradingRecord");
    }
}
