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
 * 固定价差移动止盈规则。
 * <p>
 * 止盈价与最有利价格保持固定的绝对价差。
 * <p>
 * 此规则使用 {@code tradingRecord}。
 *
 * @since 0.22.3
 */
public class TrailingFixedAmountStopGainRule extends AbstractRule implements StopGainPriceModel {

    /** 价格指标。 */
    private final Indicator<Num> priceIndicator;

    /** 回溯的 K 线数量。 */
    private final int barCount;

    /** 移动止盈的绝对价差。 */
    private final Num gainAmount;
    private final PositionPriceExtrema extrema;

    /**
     * 构造方法。
     *
     * @param indicator  收盘价指标
     * @param gainAmount 止盈价差的绝对值
     * @param barCount   计算时回溯的 K 线数量
     */
    public TrailingFixedAmountStopGainRule(Indicator<Num> indicator, Num gainAmount, int barCount) {
        this(validatedConfig(indicator, gainAmount, barCount));
    }

    private TrailingFixedAmountStopGainRule(Config config) {
        this.priceIndicator = config.priceIndicator();
        this.barCount = config.barCount();
        this.gainAmount = config.gainAmount();
        this.extrema = new PositionPriceExtrema(priceIndicator, barCount, false);
    }

    private static Config validatedConfig(Indicator<Num> indicator, Num gainAmount, int barCount) {
        if (indicator == null) {
            throw new IllegalArgumentException("indicator must not be null");
        }
        if (Num.isNaNOrNull(gainAmount) || gainAmount.isZero() || gainAmount.isNegative()) {
            throw new IllegalArgumentException("gainAmount must be positive");
        }
        if (barCount <= 0) {
            throw new IllegalArgumentException("barCount must be positive");
        }
        return new Config(indicator, gainAmount, barCount);
    }

    /**
     * 构造方法。
     *
     * @param indicator  收盘价指标
     * @param gainAmount 止盈价差的绝对值
     * @param barCount   计算时回溯的 K 线数量
     */
    public TrailingFixedAmountStopGainRule(Indicator<Num> indicator, Number gainAmount, int barCount) {
        this(validatedConfig(indicator, toNumGainAmount(indicator, gainAmount), barCount));
    }

    /**
     * 构造方法。
     *
     * @param indicator  收盘价指标
     * @param gainAmount 止盈价差的绝对值
     */
    public TrailingFixedAmountStopGainRule(Indicator<Num> indicator, Num gainAmount) {
        this(validatedConfig(indicator, gainAmount, Integer.MAX_VALUE));
    }

    /**
     * 构造方法。
     *
     * @param indicator  收盘价指标
     * @param gainAmount 止盈价差的绝对值
     */
    public TrailingFixedAmountStopGainRule(Indicator<Num> indicator, Number gainAmount) {
        this(validatedConfig(indicator, toNumGainAmount(indicator, gainAmount), Integer.MAX_VALUE));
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
            StopRuleTrace.traceDecision(this, index, false, buy, currentPrice, entryPrice, null, "gainAmount",
                    gainAmount, "priceUnavailable");
            return false;
        }
        Num activationPrice = StopGainRule.stopGainPriceFromDistance(entryPrice, gainAmount, buy);
        boolean activationReached = buy ? !extremePrice.isLessThan(activationPrice)
                : !extremePrice.isGreaterThan(activationPrice);
        Num stopPrice = StopGainRule.trailingStopGainPriceFromDistance(extremePrice, gainAmount, buy);
        boolean satisfied = buy ? activationReached && currentPrice.isLessThanOrEqual(stopPrice)
                : activationReached && currentPrice.isGreaterThanOrEqual(stopPrice);
        String extremeField = buy ? "highestPrice" : "lowestPrice";
        String reason = traceReason(satisfied, activationReached, buy);
        StopRuleTrace.traceTrailingGainDecision(this, index, satisfied, buy, currentPrice, entryPrice, stopPrice,
                extremeField, extremePrice, activationPrice, lookback, "gainAmount", gainAmount, reason);
        return satisfied;
    }

    /**
     * 根据指定的开仓交易返回止盈价。
     *
     * @param series   价格序列
     * @param position 待评估的持仓
     * @return 止盈价，不可用时返回 {@code null}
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
        return StopGainRule.trailingStopGainPriceFromDistance(extremePrice, gainAmount, position.getEntry().isBuy());
    }

    /**
     * 返回从开仓 K 线到当前 K 线的有效回溯长度。
     *
     * @param index         当前 K 线索引
     * @param positionIndex 开仓索引
     * @return 受 {@link #barCount} 限制的回溯长度
     */
    private int getValueIndicatorBarCount(int index, int positionIndex) {
        return Math.min(index - positionIndex + 1, this.barCount);
    }

    private static String traceReason(boolean satisfied, boolean activationReached, boolean buy) {
        if (satisfied) {
            return "stopReached";
        }
        if (!activationReached) {
            return "activationNotReached";
        }
        return buy ? "priceAboveStop" : "priceBelowStop";
    }

    private static Num toNumGainAmount(Indicator<Num> indicator, Number gainAmount) {
        if (indicator == null) {
            throw new IllegalArgumentException("indicator must not be null");
        }
        if (gainAmount == null) {
            throw new IllegalArgumentException("gainAmount must be positive");
        }
        return indicator.getBarSeries().numFactory().numOf(gainAmount);
    }

    private record Config(Indicator<Num> priceIndicator, Num gainAmount, int barCount) {
    }
}
