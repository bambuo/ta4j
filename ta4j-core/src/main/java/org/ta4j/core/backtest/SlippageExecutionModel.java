/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import java.util.Objects;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.backtest.TradeExecutionModel.ExecutionTarget;
import org.ta4j.core.num.Num;

/**
 * 一种执行模型，对每笔交易都应用可配置的滑点机制。
 *
 * <p>
 * 买入订单以更低的价格被成交（{@code +slippage}），而卖出订单也以更低的价格被成交（{@code -slippage}）。
 * </p>
 *
 * @since 0.22.4
 */
public class SlippageExecutionModel implements TradeExecutionModel {

    private final Num slippageRatio;
    private final PriceSource priceSource;

    /**
     * 基于下一根 K 线的开盘价来创建滑点执行模型。
     *
     * @param slippageRatio 滑点比例（例如，对于 10 个基点，为 0.001）
     * @since 0.22.4
     */
    public SlippageExecutionModel(Num slippageRatio) {
        this(validatedConfig(slippageRatio, PriceSource.NEXT_OPEN));
    }

    /**
     * 创建滑点执行模型
     *
     * @param slippageRatio 滑点比例在[0,1)之间
     * @param priceSource   基础价格来源
     * @since 0.22.4
     */
    public SlippageExecutionModel(Num slippageRatio, PriceSource priceSource) {
        this(validatedConfig(slippageRatio, priceSource));
    }

    private SlippageExecutionModel(Config config) {
        this.slippageRatio = config.slippageRatio();
        this.priceSource = config.priceSource();
    }

    private static Config validatedConfig(Num slippageRatio, PriceSource priceSource) {
        Num validatedSlippageRatio = Objects.requireNonNull(slippageRatio, "slippageRatio");
        PriceSource validatedPriceSource = Objects.requireNonNull(priceSource, "priceSource");
        if (validatedSlippageRatio.isNaN() || validatedSlippageRatio.isNegative()) {
            throw new IllegalArgumentException("slippageRatio must be positive or zero");
        }
        Num one = validatedSlippageRatio.getNumFactory().one();
        if (validatedSlippageRatio.isGreaterThanOrEqual(one)) {
            throw new IllegalArgumentException("slippageRatio must be less than 1");
        }
        return new Config(validatedSlippageRatio, validatedPriceSource);
    }

    /**
     * @return 配置滑点比例
     * @since 0.22.4
     */
    public Num getSlippageRatio() {
        return slippageRatio;
    }

    /**
     * @return 配置基础执行价格来源
     * @since 0.22.4
     */
    public PriceSource getPriceSource() {
        return priceSource;
    }

    @Override
    public void execute(int index, TradingRecord tradingRecord, BarSeries barSeries, Num amount) {
        TradeType tradeType = ExecutionModelSupport.nextTradeType(tradingRecord);
        ExecutionTarget executionTarget = estimateEntryTarget(index, barSeries, tradeType);
        if (executionTarget == null) {
            return;
        }
        tradingRecord.operate(executionTarget.index(), executionTarget.price(), amount);
    }

    @Override
    public ExecutionTarget estimateEntryTarget(int signalIndex, BarSeries barSeries, TradeType tradeType) {
        ExecutionTarget referenceTarget = ExecutionModelSupport.resolveExecutionTarget(signalIndex, barSeries,
                priceSource);
        if (referenceTarget == null) {
            return null;
        }
        Num slippedPrice = applySlippage(referenceTarget.price(), tradeType, slippageRatio);
        return new ExecutionTarget(referenceTarget.index(), slippedPrice);
    }

    private static Num applySlippage(Num price, TradeType tradeType, Num slippageRatio) {
        Num one = price.getNumFactory().one();
        if (tradeType == TradeType.BUY) {
            return price.multipliedBy(one.plus(slippageRatio));
        }
        return price.multipliedBy(one.minus(slippageRatio));
    }

    private record Config(Num slippageRatio, PriceSource priceSource) {
    }
}
