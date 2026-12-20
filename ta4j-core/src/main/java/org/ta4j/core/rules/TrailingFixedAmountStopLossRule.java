/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.helpers.HighestValueIndicator;
import org.ta4j.core.indicators.helpers.LowestValueIndicator;
import org.ta4j.core.num.Num;

/**
 * 固定价差移动止损规则。
 * <p>
 * 止损价与最有利价格保持固定的绝对价差。
 * <p>
 * 此规则使用 {@code tradingRecord}。
 *
 * @since 0.22.3
 */
public class TrailingFixedAmountStopLossRule extends AbstractRule implements StopLossPriceModel {

    /** 价格指标。 */
    private final Indicator<Num> priceIndicator;

    /** 回溯的 K 线数量。 */
    private final int barCount;

    /** 移动止损的绝对价差。 */
    private final Num lossAmount;

    private final PositionPriceExtrema extrema;

    /**
     * 构造方法。
     *
     * @param indicator  收盘价指标
     * @param lossAmount 止损价差的绝对值
     * @param barCount   计算时回溯的 K 线数量
     */
    public TrailingFixedAmountStopLossRule(Indicator<Num> indicator, Num lossAmount, int barCount) {
        this(validatedConfig(indicator, lossAmount, barCount));
    }

    private TrailingFixedAmountStopLossRule(Config config) {
        this.priceIndicator = config.priceIndicator();
        this.barCount = config.barCount();
        this.lossAmount = config.lossAmount();
        this.extrema = new PositionPriceExtrema(priceIndicator, barCount, false);
    }

    private static Config validatedConfig(Indicator<Num> indicator, Num lossAmount, int barCount) {
        if (indicator == null) {
            throw new IllegalArgumentException("indicator must not be null");
        }
        if (Num.isNaNOrNull(lossAmount) || lossAmount.isZero() || lossAmount.isNegative()) {
            throw new IllegalArgumentException("lossAmount must be positive");
        }
        if (barCount <= 0) {
            throw new IllegalArgumentException("barCount must be positive");
        }
        return new Config(indicator, lossAmount, barCount);
    }

    /**
     * 构造方法。
     *
     * @param indicator  收盘价指标
     * @param lossAmount 止损价差的绝对值
     * @param barCount   计算时回溯的 K 线数量
     */
    public TrailingFixedAmountStopLossRule(Indicator<Num> indicator, Number lossAmount, int barCount) {
        this(validatedConfig(indicator, toNumLossAmount(indicator, lossAmount), barCount));
    }

    /**
     * 构造方法。
     *
     * @param indicator  收盘价指标
     * @param lossAmount 止损价差的绝对值
     */
    public TrailingFixedAmountStopLossRule(Indicator<Num> indicator, Num lossAmount) {
        this(validatedConfig(indicator, lossAmount, Integer.MAX_VALUE));
    }

    /**
     * 构造方法。
     *
     * @param indicator  收盘价指标
     * @param lossAmount 止损价差的绝对值
     */
    public TrailingFixedAmountStopLossRule(Indicator<Num> indicator, Number lossAmount) {
        this(validatedConfig(indicator, toNumLossAmount(indicator, lossAmount), Integer.MAX_VALUE));
    }

    /** 此规则使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        if (tradingRecord == null) {
            StopRuleTrace.traceUnavailable(this, index, "noTradingRecord");
            return false;
        }

        Position currentPosition = tradingRecord.getCurrentPosition();
        if (!currentPosition.isOpened()) {
            StopRuleTrace.traceUnavailable(this, index, "noOpenPosition");
            return false;
        }

        Num entryPrice = currentPosition.getEntry().getNetPrice();
        Num currentPrice = priceIndicator.getValue(index);
        int positionIndex = currentPosition.getEntry().getIndex();
        int lookback = getValueIndicatorBarCount(index, positionIndex);
        if (lookback <= 0) {
            StopRuleTrace.traceUnavailable(this, index, "indexBeforeEntry");
            return false;
        }
        boolean buy = currentPosition.getEntry().isBuy();
        Num extremePrice = extrema.value(index, positionIndex, buy);
        if (Num.isNaNOrNull(entryPrice) || Num.isNaNOrNull(currentPrice) || Num.isNaNOrNull(extremePrice)) {
            StopRuleTrace.traceDecision(this, index, false, buy, currentPrice, entryPrice, null, "lossAmount",
                    lossAmount, "priceUnavailable");
            return false;
        }
        Num stopPrice = StopLossRule.stopLossPriceFromDistance(extremePrice, lossAmount, buy);
        boolean satisfied = buy ? currentPrice.isLessThanOrEqual(stopPrice)
                : currentPrice.isGreaterThanOrEqual(stopPrice);
        String extremeField = buy ? "highestPrice" : "lowestPrice";
        String reason = satisfied ? "stopReached" : buy ? "priceAboveStop" : "priceBelowStop";
        StopRuleTrace.traceTrailingDecision(this, index, satisfied, buy, currentPrice, entryPrice, stopPrice,
                extremeField, extremePrice, lookback, "lossAmount", lossAmount, reason);
        return satisfied;
    }

    /**
     * 根据指定的开仓交易返回止损价。
     *
     * @param series   价格序列
     * @param position 待评估的持仓
     * @return 止损价，不可用时返回 {@code null}
     * @since 0.22.3
     */
    @Override
    public Num stopPrice(BarSeries series, Position position) {
        if (position == null || position.getEntry() == null) {
            return null;
        }
        int entryIndex = position.getEntry().getIndex();
        Num extremePrice = position.getEntry().isBuy()
                ? new HighestValueIndicator(priceIndicator, 1).getValue(entryIndex)
                : new LowestValueIndicator(priceIndicator, 1).getValue(entryIndex);
        if (Num.isNaNOrNull(extremePrice)) {
            return null;
        }
        return StopLossRule.stopLossPriceFromDistance(extremePrice, lossAmount, position.getEntry().isBuy());
    }

    private int getValueIndicatorBarCount(int index, int positionIndex) {
        return Math.min(index - positionIndex + 1, this.barCount);
    }

    private static Num toNumLossAmount(Indicator<Num> indicator, Number lossAmount) {
        if (indicator == null) {
            throw new IllegalArgumentException("indicator must not be null");
        }
        if (lossAmount == null) {
            throw new IllegalArgumentException("lossAmount must be positive");
        }
        return indicator.getBarSeries().numFactory().numOf(lossAmount);
    }

    private record Config(Indicator<Num> priceIndicator, Num lossAmount, int barCount) {
    }
}
