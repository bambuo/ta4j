/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

/**
 * 执行模型在运行结束时，会在该运行的最后一根 K 线结束时关闭任何仍然开放的持仓，否则则按照其后续模型进行执行。
 *
 * <p>
 * 默认情况下，一个交易运行会在其窗口结束处留下一个持仓，并且可以通过
 * {@link org.ta4j.core.analysis.OpenPositionHandling} 将之标记为市场待处理或忽略。
 * 标记在最后成交价时持仓，但不收取平仓费用；如果滚动前推过程中出现亏损或任何未平仓头寸，则在不支付任何费用的情况下平仓平仓。
 * 将执行模型封装在这个类中，每次运行结束时都会以平稳的方式结束：平仓操作是在最后一根 K 线上进行的常规交易，其价格与
 * {@link TradeOnCurrentCloseModel}
 * 的结算价格相同，并通过记录的交易成本模型进行计费，因此每个分析指标都会看到一个已关闭的仓位。 平仓操作在运行结束后不会再次使用 K 线。
 * </p>
 *
 * <p>
 * {@link StrategyWalkForwardExecutor} 将此模型应用于每个折层，因此滚动前推的折层始终以平铺状态结束。将传递给
 * {@link BarSeriesManager} 或 {@link BacktestExecutor} 的模型也以平铺状态结束。
 * </p>
 *
 * <pre>{@code
 * BarSeriesManager manager = new BarSeriesManager(series, transactionCostModel, holdingCostModel,
 *         new ExitOnRunEndModel(new TradeOnNextOpenModel()));
 * }</pre>
 *
 * @since 0.25.1
 */
public final class ExitOnRunEndModel implements TradeExecutionModel {

    private final TradeExecutionModel delegate;

    /**
     * @param delegate 模型在运行结束前执行每笔交易
     * @since 0.25.1
     */
    public ExitOnRunEndModel(TradeExecutionModel delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public void onBar(int index, TradingRecord tradingRecord, BarSeries barSeries) {
        delegate.onBar(index, tradingRecord, barSeries);
    }

    @Override
    public void execute(int index, TradingRecord tradingRecord, BarSeries barSeries, Num amount) {
        delegate.execute(index, tradingRecord, barSeries, amount);
    }

    @Override
    public ExecutionTarget estimateEntryTarget(int signalIndex, BarSeries barSeries, TradeType tradeType) {
        return delegate.estimateEntryTarget(signalIndex, barSeries, tradeType);
    }

    /**
     * 让包装模型在没有运行序列的情况下完成最终处理；因为没有可用的收盘价，因此没有持仓被关闭。
     */
    @Override
    public void onRunEnd(int lastProcessedIndex, TradingRecord tradingRecord) {
        delegate.onRunEnd(lastProcessedIndex, tradingRecord);
    }

    /**
     * 让包装模型先完成最终处理（例如关闭即将到期的待处理订单，这些订单可能会导致部分成交），然后在 {@code lastProcessedIndex}
     * 结束时关闭仍然开放的仓位。
     */
    @Override
    public void onRunEnd(int lastProcessedIndex, TradingRecord tradingRecord, BarSeries barSeries) {
        delegate.onRunEnd(lastProcessedIndex, tradingRecord, barSeries);
        if (tradingRecord.isClosed()
                || barSeries instanceof RunWindowBarSeries runWindow && !runWindow.hasProcessedBar()) {
            return;
        }
        ExecutionTarget target = ExecutionModelSupport.resolveExecutionTarget(lastProcessedIndex, barSeries,
                PriceSource.CURRENT_CLOSE);
        if (target != null) {
            tradingRecord.operate(target.index(), target.price(), tradingRecord.getCurrentPosition().amount());
        }
    }
}
