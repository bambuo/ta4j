/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

/**
 * 用于回测执行模型的共享辅助函数。
 *
 * <p>
 * 集中处理常见的执行问题，例如交易端的解算和策略映射，将 K 线信号具体映射到执行索引/价格对上。
 * </p>
 */
final class ExecutionModelSupport {

    private ExecutionModelSupport() {
    }

    static TradeExecutionModel.ExecutionTarget resolveExecutionTarget(int signalIndex, BarSeries barSeries,
            TradeExecutionModel.PriceSource priceSource) {
        if (signalIndex < barSeries.getBeginIndex()) {
            return null;
        }
        if (priceSource == TradeExecutionModel.PriceSource.CURRENT_CLOSE) {
            if (!hasAccessibleBar(signalIndex, barSeries)) {
                return null;
            }
            return createExecutionTarget(signalIndex, barSeries.getBar(signalIndex).getClosePrice());
        }
        // 在下一个开放期间执行操作需要下一根 K 线；使用“>=”符号可以保持之前的记录。
        // 即使在 signalIndex 为整数时也能进行精确检查。MAX_VALUE 中，当 signalIndex + 1
        // 的结果超出整数范围时，会将其转换为负索引。
        if (signalIndex >= barSeries.getEndIndex()) {
            return null;
        }
        int executionIndex = signalIndex + 1;
        if (executionIndex > barSeries.getEndIndex()) {
            return null;
        }
        return createExecutionTarget(executionIndex, barSeries.getBar(executionIndex).getOpenPrice());
    }

    private static boolean hasAccessibleBar(int signalIndex, BarSeries barSeries) {
        long visibleOffset = (long) signalIndex - barSeries.getBeginIndex();
        return visibleOffset >= 0 && visibleOffset < barSeries.getBarCount();
    }

    static TradeType nextTradeType(TradingRecord tradingRecord) {
        if (tradingRecord.isClosed()) {
            return tradingRecord.getStartingType();
        }
        Position currentPosition = tradingRecord.getCurrentPosition();
        if (currentPosition == null || currentPosition.getEntry() == null) {
            return tradingRecord.getStartingType();
        }
        return currentPosition.getEntry().getType().complementType();
    }

    private static TradeExecutionModel.ExecutionTarget createExecutionTarget(int index, Num price) {
        return new TradeExecutionModel.ExecutionTarget(index, price);
    }
}
