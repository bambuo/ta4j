/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import org.ta4j.core.BarSeries;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.backtest.TradeExecutionModel.ExecutionTarget;
import org.ta4j.core.num.Num;

/**
 * {@link BarSeriesManager} 对象的执行模型。
 *
 * 使用收盘价在当前 K 线上执行交易。
 *
 * 这种策略用于在指数`t`的收盘前进行交易，以尽可能在收盘价附近执行新的交易或关闭现有的交易。
 */
public class TradeOnCurrentCloseModel implements TradeExecutionModel {

    @Override
    public void execute(int index, TradingRecord tradingRecord, BarSeries barSeries, Num amount) {
        ExecutionTarget executionTarget = ExecutionModelSupport.resolveExecutionTarget(index, barSeries,
                TradeExecutionModel.PriceSource.CURRENT_CLOSE);
        if (executionTarget != null) {
            tradingRecord.operate(executionTarget.index(), executionTarget.price(), amount);
        }
    }

    @Override
    public ExecutionTarget estimateEntryTarget(int signalIndex, BarSeries barSeries, TradeType tradeType) {
        return ExecutionModelSupport.resolveExecutionTarget(signalIndex, barSeries,
                TradeExecutionModel.PriceSource.CURRENT_CLOSE);
    }

}
