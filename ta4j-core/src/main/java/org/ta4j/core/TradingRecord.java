/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import static org.ta4j.core.num.NaN.NaN;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.num.Num;

/**
 * {@code TradingRecord} 保存运行 {@link Strategy 策略} 期间的完整交易历史，可用于：
 *
 * <ul>
 * <li>分析 {@link Strategy 策略} 的表现
 * <li>检查某些 {@link Rule rules} 条件是否得到满足（在策略运行时）
 * </ul>
 *
 * <p>
 * {@link Trade} 是公开交易合同。具体的交易实现细节属于内部信息，不应被策略或回测代码所要求。
 * </p>
 *
 * <p>
 * 在模拟环境中，关于交易/平仓的执行元数据（{@code time}、{@code side}、{@code orderId}、{@code correlationId}）可能缺失。实现应保留这些元数据，并在其缺失时应用确定的回退机制。
 * </p>
 */
public interface TradingRecord extends Serializable {

    /**
     * @return 交易时段中第一笔交易的买入或卖出类型
     */
    TradeType getStartingType();

    /**
     * @return TradingRecord 的名称
     */
    String getName();

    /**
     * 在交易记录中下达交易指令。
     *
     * @param index 放置交易的指数
     */
    default void operate(int index) {
        operate(index, NaN, NaN);
    }

    /**
     * 在交易记录中下达交易指令。
     *
     * @param index  放置交易的指数
     * @param price  每单位资产的成交价
     * @param amount 交易数量
     */
    void operate(int index, Num price, Num amount);

    /**
     * 在交易记录中记录一个实际成交。
     *
     * <p>
     * 这是一种将流式部分成交直接导入到具有成交意识的记录中的便捷方式。这与 {@code operate(Trade.fromFill(fill))}
     * 是等效的。
     * </p>
     *
     * <p>
     * 成交必须显示 {@link TradeFill#side()}，以便在接收时明确交易方向。
     * </p>
     *
     * @param fill 需要执行的成交订单
     * @throws IllegalArgumentException 当 {@code fill.side()} 缺失时
     * @since 0.22.4
     */
    default void operate(TradeFill fill) {
        operate(Trade.fromFill(fill));
    }

    /**
     * 将预构建的交易记录放入交易记录中。
     *
     * <p>
     * 这对于那些将部分成交合并为单一交易进行执行的模型来说非常有用。
     * </p>
     *
     * <p>
     * 默认实现委托给 {@link #operate(int, Num, Num)}，因此仅支持索引/价格/数量语义。需要存储额外执行元数据的实现应覆盖此方法。
     * </p>
     *
     * @param trade 要进行的交易
     * @throws UnsupportedOperationException 如果 {@code trade} 包含多个成交，并且此实现没有覆盖此方法。
     * @since 0.22.4
     */
    default void operate(Trade trade) {
        Objects.requireNonNull(trade, "trade");
        List<TradeFill> fills = Trade.executionFillsOf(trade);
        if (fills.size() > 1) {
            throw new UnsupportedOperationException(
                    "This TradingRecord implementation must override operate(Trade) to preserve multi-fill trades");
        }
        TradeFill fill = fills.getFirst();
        operate(fill.index(), fill.price(), fill.amount());
    }

    /**
     * 在交易记录中下达开仓订单。
     *
     * @param index 放置开仓点的指数
     * @return 若已执行开仓交易，则返回 true，否则返回 false
     */
    default boolean enter(int index) {
        return enter(index, NaN, NaN);
    }

    /**
     * 在交易记录中下达开仓订单。
     *
     * @param index  放置开仓点的指数
     * @param price  每单位资产的成交价
     * @param amount 交易数量
     * @return 若已执行开仓交易，则返回 true，否则返回 false
     */
    boolean enter(int index, Num price, Num amount);

    /**
     * 在交易记录中下达开仓订单。
     *
     * @param trade 要执行的交易记录
     * @return 若已执行开仓交易，则返回 true，否则返回 false
     * @throws IllegalArgumentException 当交易类型与配置的开仓交易类型不一致时抛出
     * @since 0.22.4
     */
    default boolean enter(Trade trade) {
        Objects.requireNonNull(trade, "trade");
        TradeType expectedEntryType = getStartingType();
        if (trade.getType() != expectedEntryType) {
            throw new IllegalArgumentException("Entry trade type must be " + expectedEntryType);
        }
        if (isClosed()) {
            operate(trade);
            return true;
        }
        return false;
    }

    /**
     * 在交易记录中安排一个平仓交易。
     *
     * @param index 放置出局的索引
     * @return 如果已执行平仓操作，则返回 true；否则返回 false。
     */
    default boolean exit(int index) {
        return exit(index, NaN, NaN);
    }

    /**
     * 在交易记录中安排一个平仓交易。
     *
     * @param index  放置出局的索引
     * @param price  每单位资产的成交价
     * @param amount 交易数量
     * @return 如果已执行平仓操作，则返回 true；否则返回 false。
     */
    boolean exit(int index, Num price, Num amount);

    /**
     * 在交易记录中安排一个平仓交易。
     *
     * @param trade 要执行的平仓交易
     * @return 如果已执行平仓操作，则返回 true；否则返回 false。
     * @throws IllegalArgumentException 当交易类型不是配置的平仓类型时
     * @since 0.22.4
     */
    default boolean exit(Trade trade) {
        Objects.requireNonNull(trade, "trade");
        TradeType expectedExitType = getStartingType().complementType();
        if (trade.getType() != expectedExitType) {
            throw new IllegalArgumentException("Exit trade type must be " + expectedExitType);
        }
        if (!isClosed()) {
            operate(trade);
            return true;
        }
        return false;
    }

    /**
     * @return 如果没有持仓，则返回 true，否则返回 false
     */
    default boolean isClosed() {
        return !getCurrentPosition().isOpened();
    }

    /**
     * @return 交易成本模型
     */
    CostModel getTransactionCostModel();

    /**
     * @return 持仓成本模型
     */
    CostModel getHoldingCostModel();

    /**
     * 记录已支付的（正数）或已收到的（负数）持仓成本，按持仓数量进行分配。该数值会加到 {@link #getHoldingCostModel()}
     * 中，因此请勿重复建模相同的结算过程。
     *
     * @param index 结算的系列索引
     * @param cost  持仓利润货币中的已签署成本
     * @throws NullPointerException          如果 {@code cost} 为空
     * @throws IllegalArgumentException      如果 {@code cost} 不是有限的或不兼容，或者
     *                                       {@code index} 在开仓之前出现
     * @throws IllegalStateException         如果没有未平仓合约
     * @throws UnsupportedOperationException 如果这种实施方式不支持已记录的持仓成本
     * @since 0.30.2
     */
    default void recordHoldingCost(int index, Num cost) {
        throw new UnsupportedOperationException("Recorded holding costs are not supported");
    }

    /**
     * @return 已记录的已平仓头寸
     */
    List<Position> getPositions();

    /**
     * @return 已记录的已平仓头寸数量
     */
    default int getPositionCount() {
        return getPositions().size();
    }

    /**
     * 返回此记录逻辑范围内包含的已平仓头寸： 在 {@link #getStartIndex(BarSeries)} 时进入，在
     * {@link #getEndIndex(BarSeries)} 时或之后平仓。
     *
     * <p>
     * 在逻辑起点之前进入的仓位位于分析范围内之外。在逻辑终点之后平仓的仓位在终点处仍然保持开放状态，因此不会被退回。没有明确起点或终点索引的记录将以
     * {@link #getPositions()} 的形式保持不变。当所有仓位都被包含在内时，返回的列表即为 {@link #getPositions()}
     * 列表本身。
     * </p>
     *
     * @param series 用于确定逻辑范围的 K 线序列，而非空值
     * @return 按记录顺序列出已平仓的持仓
     * @since 0.26.1
     */
    default List<Position> getContainedPositions(BarSeries series) {
        Objects.requireNonNull(series, "series");
        List<Position> positions = getPositions();
        if (getStartIndex() == null && getEndIndex() == null) {
            return positions;
        }
        int startIndex = getStartIndex(series);
        int endIndex = getEndIndex(series);
        List<Position> contained = null;
        for (int i = 0; i < positions.size(); i++) {
            Position position = positions.get(i);
            boolean isContained = position != null && position.isClosed()
                    && position.getEntry().getIndex() >= startIndex && position.getExit().getIndex() <= endIndex;
            if (contained != null) {
                if (isContained) {
                    contained.add(position);
                }
            } else if (!isContained) {
                contained = new ArrayList<>(positions.subList(0, i));
            }
        }
        return contained == null ? positions : Collections.unmodifiableList(contained);
    }

    /**
     * 返回该记录的规范当前位置视图。
     *
     * <p>
     * 当记录存在未平仓头寸时，这就是累计的净未平仓 {@link Position}。当记录处于平稳状态时，会返回一个新的/空的
     * {@link Position} 快照，而不是 {@code null}。
     * </p>
     *
     * @return 当前持仓的标准视图
     */
    Position getCurrentPosition();

    /**
     * 当实现维护一个与建模的交易成本不同的费用账本时，会返回记录的执行费用。
     *
     * <p>
     * 传统的交易记录实现可以依赖这一默认值，并且在仅支持模型衍生交易成本时返回 {@code null}。
     * </p>
     *
     * @return 已记录的执行费用，或当无法获取时显示为 {@code null}
     * @since 0.22.4
     */
    default Num getRecordedTotalFees() {
        return null;
    }

    /**
     * 在实现支持的情况下，返回未平仓头寸信息。
     *
     * <p>
     * 具有批量处理功能的实现应该为每个剩余的未平仓订单返回一个开放的 {@link Position}
     * 快照。而仅对单个合成当前持仓进行建模的旧式交易记录实现可以依赖此默认设置，并返回一个空列表。
     * </p>
     *
     * @return 每手敞口持仓快照
     * @since 0.22.4
     */
    default List<Position> getOpenPositions() {
        return List.of();
    }

    /**
     * 返回在实施支持的情况下，累计的净持仓。
     *
     * <p>
     * 新代码应优先选择
     * {@link #getCurrentPosition()}。此方法仍作为对之前请求专用开仓视图的调用者的兼容性别名。那些不提供独立净开仓快照的旧实现可以依赖默认设置，并返回
     * {@code null}。
     * </p>
     *
     * @return 汇总未平仓头寸，或称为 {@code null}，表示没有持仓
     * @since 0.22.4
     */
    @Deprecated(since = "0.22.4")
    default Position getNetOpenPosition() {
        return null;
    }

    /**
     * @return 最近记录的已平仓头寸
     */
    default Position getLastPosition() {
        List<Position> positions = getPositions();
        if (!positions.isEmpty()) {
            return positions.getLast();
        }
        return null;
    }

    /**
     * @return 记录的交易
     */
    List<Trade> getTrades();

    /**
     * @return 最后记录的交易
     */
    default Trade getLastTrade() {
        List<Trade> trades = getTrades();
        if (!trades.isEmpty()) {
            return trades.getLast();
        }
        return null;
    }

    /**
     * @param tradeType 要进行的交易类型
     * @return 最后一笔交易（所提供类型的交易）已记录
     */
    default Trade getLastTrade(TradeType tradeType) {
        List<Trade> trades = getTrades();
        for (int i = trades.size() - 1; i >= 0; i--) {
            Trade trade = trades.get(i);
            if (trade.getType() == tradeType) {
                return trade;
            }
        }
        return null;
    }

    /**
     * @return 最后记录的交易记录
     */
    default Trade getLastEntry() {
        return getLastTrade(getStartingType());
    }

    /**
     * @return 最后记录的平仓交易
     */
    default Trade getLastExit() {
        return getLastTrade(getStartingType().complementType());
    }

    /**
     * @return 记录的开始时间（包括在内）
     */
    Integer getStartIndex();

    /**
     * @return 记录结束时间（包含）
     */
    Integer getEndIndex();

    /**
     * @param series K 线序列，不为空
     * @return 若 {@link #getStartIndex()} 非空且大于
     *         {@link BarSeries#getBeginIndex()}，则返回该值，否则返回
     *         {@link BarSeries#getBeginIndex()}
     */
    default int getStartIndex(BarSeries series) {
        return getStartIndex() == null ? series.getBeginIndex() : Math.max(getStartIndex(), series.getBeginIndex());
    }

    /**
     * @param series K 线序列，不为空
     * @return 如果 {@link #getEndIndex()} 不为空且小于 {@link BarSeries#getEndIndex()}，则为
     *         {@link BarSeries#getEndIndex()}。这是一个逻辑执行限制； 保留的原始 K 线数据并未超出基准窗口的范围。
     */
    default int getEndIndex(BarSeries series) {
        Integer endIndex = getEndIndex();
        return endIndex == null ? series.getEndIndex() : Math.min(endIndex, series.getEndIndex());
    }
}
