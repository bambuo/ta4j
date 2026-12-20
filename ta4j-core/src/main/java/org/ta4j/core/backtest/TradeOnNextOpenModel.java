/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import org.ta4j.core.BarSeries;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.backtest.TradeExecutionModel.ExecutionTarget;
import org.ta4j.core.num.Num;

/**
 * {@link BarSeriesManager} 对象的执行模型。
 *
 * 在下一根 K 线时以开盘价执行交易
 *
 * 这用于那些在 K 线索引`t + 1`处新的一波行情出现后立即进行交易的策略，目的是尽可能在开盘价附近执行新的交易或关闭现有的交易。
 */
public class TradeOnNextOpenModel implements TradeExecutionModel {

    @Override
    public void execute(int index, TradingRecord tradingRecord, BarSeries barSeries, Num amount) {
        ExecutionTarget executionTarget = ExecutionModelSupport.resolveExecutionTarget(index, barSeries,
                TradeExecutionModel.PriceSource.NEXT_OPEN);
        if (executionTarget != null) {
            tradingRecord.operate(executionTarget.index(), executionTarget.price(), amount);
        }
    }

}
