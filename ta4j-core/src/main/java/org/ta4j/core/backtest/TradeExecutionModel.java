/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import org.ta4j.core.BarSeries;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.num.Num;

/**
 * {@link BarSeriesManager} 对象的执行模型。
 *
 * 用于回测。指导 {@link BarSeriesManager} 如何执行交易。
 *
 * <p>
 * 选择指南：
 * </p>
 * <ul>
 * <li>使用 {@link TradeOnNextOpenModel} 在收盘时发出保守信号，并在次日开盘时模拟补仓操作。</li>
 * <li>当您的策略在 K 线结束时有意进行平仓时，使用 {@link TradeOnCurrentCloseModel}。</li>
 * <li>在需要具有方向性价格影响假设的情况下，使用 {@link SlippageExecutionModel}。</li>
 * <li>在待价订单生命周期和部分成交方面，使用 {@link StopLimitExecutionModel}。</li>
 * </ul>
 */
public interface TradeExecutionModel {

    /**
     * 表示一次动态仓位计算上下文查询所估算的成交 K 线和成交价。
     *
     * @since 0.22.9
     */
    record ExecutionTarget(int index, Num price) {
    }

    /**
     * 用于执行模型的通用价格来源合约
     *
     * @since 0.22.4
     */
    enum PriceSource {
        /** 使用当前 K 线收盘价。 */
        CURRENT_CLOSE,
        /** 使用下一根 K 线的开盘价。 */
        NEXT_OPEN
    }

    /**
     * 在评估策略信号之前，每根 K 线对应的处理执行状态。
     *
     * <p>
     * 实现中可以利用这个钩子来推进待处理订单（例如，具有部分成交功能的止损/限价订单），即使当前 K 线没有发出新的策略信号。
     * </p>
     *
     * @param index         当前 K 线索引
     * @param tradingRecord 交易记录要发生变更
     * @param barSeries     K 线序列
     * @since 0.22.4
     */
    default void onBar(int index, TradingRecord tradingRecord, BarSeries barSeries) {
        // 对于即时执行模型，默认不进行操作。
    }

    /**
     * 在 {@link BarSeriesManager} 运行结束时确定模型状态。
     *
     * <p>
     * 实现可以使用这个钩子来过期或刷新那些在没有更多 K 线数据的情况下会被滞留的待处理订单。
     * </p>
     *
     * @param lastProcessedIndex 运行期间检查的最后一根 K 线索引
     * @param tradingRecord      交易记录要发生变更
     * @since 0.22.4
     */
    default void onRunEnd(int lastProcessedIndex, TradingRecord tradingRecord) {
        // 对于即时执行模型，默认不进行操作。
    }

    /**
     * 在 {@link BarSeriesManager} 运行结束时，确定模型状态，该运行期间观察到的数据。{@link BarSeriesManager}
     * 会调用此功能；默认情况下，职责由 {@link #onRunEnd(int, TradingRecord)} 承担，因此仅需要撤销 pending
     * 订单的模型无需覆盖此功能。
     *
     * @param lastProcessedIndex 运行期间检查的最后一根 K 线索引
     * @param tradingRecord      交易记录要发生变更
     * @param barSeries          运行系列以最后一个索引为结束点。
     * @since 0.25.1
     */
    default void onRunEnd(int lastProcessedIndex, TradingRecord tradingRecord, BarSeries barSeries) {
        onRunEnd(lastProcessedIndex, tradingRecord);
    }

    /**
     * 估计用于策略信号动态持仓定价的 K 线指标和索引，以及持仓数量。
     *
     * <p>
     * 当使用 {@link PositionSizer} 时，仅 {@link BarSeriesManager}
     * 需要返回的上下文。如果执行环境与下一个开放价格或时间不同，则必须重写此方法。
     * </p>
     *
     * @param signalIndex 策略发出的信号索引
     * @param barSeries   正在回测的 K 线序列
     * @param tradeType   拟开仓交易的交易类型
     * @return 用于确定规模的执行目标，如果无法确定目标，则使用 {@code null}。
     * @since 0.22.9
     */
    default ExecutionTarget estimateEntryTarget(int signalIndex, BarSeries barSeries, TradeType tradeType) {
        return ExecutionModelSupport.resolveExecutionTarget(signalIndex, barSeries, PriceSource.NEXT_OPEN);
    }

    /**
     * 在指定的 {@code tradingRecord} 处执行交易。
     *
     * @param index         来自 {@code barSeries} 的交易指数
     * @param tradingRecord 进行交易的记录
     * @param barSeries     K 线序列
     * @param amount        交易数量
     */
    void execute(int index, TradingRecord tradingRecord, BarSeries barSeries, Num amount);

}
