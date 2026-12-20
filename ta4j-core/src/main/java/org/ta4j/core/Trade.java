/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.io.Serializable;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.analysis.cost.RecordedTradeCostModel;
import org.ta4j.core.num.Num;

/**
 * 模拟成交与实盘成交共用的只读交易接口。
 *
 * <ul>
 * <li>执行交易时在 {@link BarSeries K 线序列} 中的索引</li>
 * <li>a {@link TradeType type}（买入或卖出）</li>
 * <li>每资产价格（可选）</li>
 * <li>交易数量（可选）</li>
 * </ul>
 *
 * <p>
 * 元数据字段（时间戳、交易标的 ID、交易 ID）是可选的，可能会返回 {@code null}。这些字段大致反映了 XChange 交易 DTO
 * 中的属性，以便适配器在可用时能够保留交易所提供的标识符。
 * </p>
 *
 * <p>
 * 在 {@link Trade} 上使用静态工厂方法创建新代码。具体实现类型属于内部细节。
 * </p>
 *
 * @since 0.22.2
 */
public interface Trade extends Serializable {

    /** 交易类型 */
    enum TradeType {

        /** “买入”对应于<i>BID</i>类型的交易。 */
        BUY {
            @Override
            public TradeType complementType() {
                return SELL;
            }
        },

        /** “卖出”对应于<i>ASK</i>类型的交易。 */
        SELL {
            @Override
            public TradeType complementType() {
                return BUY;
            }
        };

        /**
         * @return 方向相反的交易类型
         */
        public abstract TradeType complementType();
    }

    /**
     * @return 交易类型（买入或卖出）
     */
    TradeType getType();

    /**
     * @return 执行交易时的 K 线索引
     */
    int getIndex();

    /**
     * @return 每单位资产的成交价
     */
    Num getPricePerAsset();

    /**
     * @param barSeries K 线序列
     * @return 每笔资产的价格，或者，如果为 {@code NaN}，则使用提供的 {@link BarSeries} 中的收盘价
     */
    default Num getPricePerAsset(BarSeries barSeries) {
        Num price = getPricePerAsset();
        if (price.isNaN()) {
            return barSeries.getBar(getIndex()).getClosePrice();
        }
        return price;
    }

    /**
     * @return 该交易中每单位资产的净价（即 {@link #getPricePerAsset()} 计入交易成本后所得的价格)
     */
    Num getNetPrice();

    /**
     * @return 交易数量
     */
    Num getAmount();

    /**
     * @return 根据配置的 {@link CostModel} 计算出的该交易的模拟成本。
     */
    Num getCost();

    /**
     * @return 交易执行的成本模型
     */
    CostModel getCostModel();

    /**
     * @return 如果可用，则执行时间戳；否则为 {@code null}
     * @since 0.22.2
     */
    default Instant getTime() {
        return null;
    }

    /**
     * @return 如果可用，则提供交易所提供的交易 ID；否则为 {@code null}
     * @since 0.22.2
     */
    default String getId() {
        return null;
    }

    /**
     * @return 如果可用，则显示工具标识符（符号/对）；否则显示 {@code null}
     * @since 0.22.2
     */
    default String getInstrument() {
        return null;
    }

    /**
     * @return 如果可用，则转换为 原始订单 ID；否则为 {@code null}
     * @since 0.22.2
     */
    default String getOrderId() {
        return null;
    }

    /**
     * @return 如果相关，则返回关联 ID；否则为 {@code null}。
     * @since 0.22.2
     */
    default String getCorrelationId() {
        return null;
    }

    /**
     * @return 如果这是买入交易，则返回 true，否则返回 false
     */
    default boolean isBuy() {
        return getType() == TradeType.BUY;
    }

    /**
     * @return 如果这是卖出交易，则值为 true；否则为 false
     */
    default boolean isSell() {
        return getType() == TradeType.SELL;
    }

    /**
     * @return 一笔交易的价值（不包括交易成本）
     */
    default Num getValue() {
        return getPricePerAsset().multipliedBy(getAmount());
    }

    /**
     * 返回该交易的执行完成状态。
     *
     * <p>
     * 默认模拟交易仅显示单个成交价。聚合/部分交易可能会显示多个成交价。默认的单次成交价格会反映交易级别的元数据（如时间、手续费、订单/相关性编号等，如果有的话）。
     * </p>
     *
     * @return 这笔交易的执行成交
     * @since 0.22.4
     */
    default List<TradeFill> getFills() {
        ExecutionSide side = getType() == TradeType.BUY ? ExecutionSide.BUY : ExecutionSide.SELL;
        return List.of(new TradeFill(getIndex(), getTime(), getPricePerAsset(), getAmount(), getCost(), side,
                getOrderId(), getCorrelationId()));
    }

    /**
     * 返回该交易记录的执行数量，不采用模型化的费用分配方式。
     *
     * <p>
     * 与 {@link #getFills()}
     * 不同，这种方法不会将建模后的交易成本重新分配到各个交易段中，因此返回的手续费不会依赖于在某一评估指标下可能不可见的交易段。此功能适用于部分窗口的计算。
     * </p>
     *
     * <p>
     * 当这笔交易不涉及单独记录的费用时，返回 {@code null}。调用方必须将 {@code null} 视为“记录费用不可用”，而不是回到
     * {@link #getFills()}。
     * </p>
     *
     * @return 该交易中的已记录成交成交数量，或 {@code null}（如果不可用）
     * @since 0.29.1
     */
    default List<TradeFill> getRecordedFills() {
        return null;
    }

    /**
     * 解决所提供交易的交割问题。
     *
     * <p>
     * 交易应通过 {@link #getFills()} 来显示成交记录。当实现返回空列表时，该方法会回退到索引/价格/金额，以保持与旧版标量交易语义的兼容性。
     * </p>
     *
     * @param trade 待检查的交易
     * @return 该交易的不可更改执行完成状态。
     * @since 0.22.4
     */
    static List<TradeFill> executionFillsOf(Trade trade) {
        Objects.requireNonNull(trade, "trade");
        List<TradeFill> fills = List.copyOf(trade.getFills());
        if (!fills.isEmpty()) {
            return fills;
        }
        ExecutionSide side = trade.getType() == TradeType.BUY ? ExecutionSide.BUY : ExecutionSide.SELL;
        return List.of(new TradeFill(trade.getIndex(), trade.getTime(), trade.getPricePerAsset(), trade.getAmount(),
                trade.getCost(), side, trade.getOrderId(), trade.getCorrelationId()));
    }

    /**
     * 使用记录费用语义，从一个实际成交中创建交易。
     *
     * <p>
     * 成交必须显示 {@link TradeFill#side()}，以便在构建时明确交易方向。
     * </p>
     *
     * @param fill 实际成交
     * @return 代表所提供数据的交易记录
     * @throws IllegalArgumentException 当 {@code fill.side()} 缺失时
     * @since 0.22.4
     */
    static Trade fromFill(TradeFill fill) {
        return fromFill(fill, RecordedTradeCostModel.INSTANCE);
    }

    /**
     * 使用明确的成本模型，从一次执行中创建交易。
     *
     * <p>
     * 成交必须显示 {@link TradeFill#side()}，以便在构建时明确交易方向。
     * </p>
     *
     * @param fill                 实际成交
     * @param transactionCostModel 交易成本模型
     * @return 代表所提供数据的交易记录
     * @throws IllegalArgumentException 当 {@code fill.side()} 缺失时
     * @since 0.22.4
     */
    static Trade fromFill(TradeFill fill, CostModel transactionCostModel) {
        Objects.requireNonNull(fill, "fill");
        if (fill.side() == null) {
            throw new IllegalArgumentException("fill.side must be set when trade type is not provided");
        }
        return fromFill(fill.side().toTradeType(), fill, transactionCostModel);
    }

    /**
     * 使用记录费用语义，从一个实际成交中创建交易。
     *
     * @param type 交易类型
     * @param fill 实际成交
     * @return 代表所提供数据的交易记录
     * @since 0.22.4
     */
    static Trade fromFill(TradeType type, TradeFill fill) {
        return fromFill(type, fill, RecordedTradeCostModel.INSTANCE);
    }

    /**
     * 从一次执行操作中创建交易。
     *
     * @param type                 交易类型
     * @param fill                 实际成交
     * @param transactionCostModel 交易成本模型
     * @return 代表所提供数据的交易记录
     * @since 0.22.4
     */
    static Trade fromFill(TradeType type, TradeFill fill, CostModel transactionCostModel) {
        Objects.requireNonNull(fill, "fill");
        return fromFills(type, List.of(fill), transactionCostModel);
    }

    /**
     * 根据记录的费用语义，通过一个或多个实际成交来创建交易。
     *
     * @param type  交易类型
     * @param fills 实际成交（不能为空）
     * @return 代表所提供的成交的订单
     * @since 0.22.4
     */
    static Trade fromFills(TradeType type, List<TradeFill> fills) {
        return fromFills(type, fills, RecordedTradeCostModel.INSTANCE);
    }

    /**
     * 根据一个或多个执行操作创建交易。
     *
     * <p>
     * 返回的交易记录为 {@link BaseTrade} 类型。单填充输入保持标量语义；多填充输入则保留完整填充的进展，同时显示汇总的价格/金额信息。
     * </p>
     *
     * @param type                 交易类型
     * @param fills                实际成交（不能为空）
     * @param transactionCostModel 交易成本模型
     * @return 代表所提供的成交的订单
     * @throws IllegalArgumentException 当持仓为空或无效时
     * @since 0.22.4
     */
    static Trade fromFills(TradeType type, List<TradeFill> fills, CostModel transactionCostModel) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(fills, "fills");
        Objects.requireNonNull(transactionCostModel, "transactionCostModel");
        if (fills.isEmpty()) {
            throw new IllegalArgumentException("fills must not be empty");
        }
        return new BaseTrade(type, fills, transactionCostModel);
    }

    /**
     * @param index  执行交易时的 K 线索引
     * @param series K 线序列
     * @return 买入交易
     */
    static Trade buyAt(int index, BarSeries series) {
        return new BaseTrade(index, series, TradeType.BUY);
    }

    /**
     * @param index                执行交易时的 K 线索引
     * @param price                每单位资产的成交价
     * @param amount               交易数量
     * @param transactionCostModel 交易执行的成本模型
     * @return 买入交易
     */
    static Trade buyAt(int index, Num price, Num amount, CostModel transactionCostModel) {
        return new BaseTrade(index, TradeType.BUY, price, amount, transactionCostModel);
    }

    /**
     * @param index  执行交易时的 K 线索引
     * @param price  每单位资产的成交价
     * @param amount 交易数量
     * @return 买入交易
     */
    static Trade buyAt(int index, Num price, Num amount) {
        return new BaseTrade(index, TradeType.BUY, price, amount);
    }

    /**
     * @param index  执行交易时的 K 线索引
     * @param series K 线序列
     * @param amount 交易数量
     * @return 买入交易
     */
    static Trade buyAt(int index, BarSeries series, Num amount) {
        return new BaseTrade(index, series, TradeType.BUY, amount);
    }

    /**
     * @param index                执行交易时的 K 线索引
     * @param series               K 线序列
     * @param amount               交易数量
     * @param transactionCostModel 交易执行的成本模型
     * @return 买入交易
     */
    static Trade buyAt(int index, BarSeries series, Num amount, CostModel transactionCostModel) {
        return new BaseTrade(index, series, TradeType.BUY, amount, transactionCostModel);
    }

    /**
     * @param index  执行交易时的 K 线索引
     * @param series K 线序列
     * @return a SELL 交易
     */
    static Trade sellAt(int index, BarSeries series) {
        return new BaseTrade(index, series, TradeType.SELL);
    }

    /**
     * @param index  执行交易时的 K 线索引
     * @param price  每单位资产的成交价
     * @param amount 交易数量
     * @return a SELL 交易
     */
    static Trade sellAt(int index, Num price, Num amount) {
        return new BaseTrade(index, TradeType.SELL, price, amount);
    }

    /**
     * @param index                执行交易时的 K 线索引
     * @param price                每单位资产的成交价
     * @param amount               交易数量
     * @param transactionCostModel 交易执行的成本模型
     * @return a SELL 交易
     */
    static Trade sellAt(int index, Num price, Num amount, CostModel transactionCostModel) {
        return new BaseTrade(index, TradeType.SELL, price, amount, transactionCostModel);
    }

    /**
     * @param index  执行交易时的 K 线索引
     * @param series K 线序列
     * @param amount 交易数量
     * @return a SELL 交易
     */
    static Trade sellAt(int index, BarSeries series, Num amount) {
        return new BaseTrade(index, series, TradeType.SELL, amount);
    }

    /**
     * @param index                执行交易时的 K 线索引
     * @param series               K 线序列
     * @param amount               交易数量
     * @param transactionCostModel 交易执行的成本模型
     * @return a SELL 交易
     */
    static Trade sellAt(int index, BarSeries series, Num amount, CostModel transactionCostModel) {
        return new BaseTrade(index, series, TradeType.SELL, amount, transactionCostModel);
    }
}
