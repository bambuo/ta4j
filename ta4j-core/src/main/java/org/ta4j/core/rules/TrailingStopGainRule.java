/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

/**
 * 移动止盈规则。
 * <p>
 * 止盈价按指定百分比跟踪最有利价格，价格回撤达到该百分比时触发止盈。
 * <p>
 * 此规则使用 {@code tradingRecord}。
 *
 * @since 0.22.3
 */
public class TrailingStopGainRule extends AbstractRule implements StopGainPriceModel {

    /** 价格指标。 */
    private final Indicator<Num> priceIndicator;

    /** 回溯的 K 线数量。 */
    private final int barCount;

    /** 移动止盈的回撤百分比 */
    private final Num gainPercentage;

    private final PositionPriceExtrema extrema;

    /**
     * 构造方法。
     *
     * @param indicator      收盘价指标
     * @param gainPercentage 止盈百分比
     * @param barCount       计算时回溯的 K 线数量
     */
    public TrailingStopGainRule(Indicator<Num> indicator, Num gainPercentage, int barCount) {
        this(validatedConfig(indicator, gainPercentage, barCount));
    }

    private TrailingStopGainRule(Config config) {
        this.priceIndicator = config.priceIndicator();
        this.barCount = config.barCount();
        this.gainPercentage = config.gainPercentage();
        this.extrema = new PositionPriceExtrema(priceIndicator, barCount);
    }

    private static Config validatedConfig(Indicator<Num> indicator, Num gainPercentage, int barCount) {
        Indicator<Num> validatedIndicator = Objects.requireNonNull(indicator, "priceIndicator");
        if (Num.isNaNOrNull(gainPercentage) || gainPercentage.isNegative()) {
            throw new IllegalArgumentException("gainPercentage must be >= 0");
        }
        if (barCount <= 0) {
            throw new IllegalArgumentException("barCount must be positive");
        }
        return new Config(validatedIndicator, gainPercentage, barCount);
    }

    /**
     * 构造方法。
     *
     * @param indicator      收盘价指标
     * @param gainPercentage 止盈百分比
     */
    public TrailingStopGainRule(Indicator<Num> indicator, Num gainPercentage) {
        this(validatedConfig(indicator, gainPercentage, Integer.MAX_VALUE));
    }

    /** 此规则使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        if (tradingRecord == null) {
            StopRuleTrace.traceUnavailable(this, index, "noTradingRecord");
            return false;
        }

        Position currentPosition = tradingRecord.getCurrentPosition();
        if (currentPosition == null || !currentPosition.isOpened() || currentPosition.getEntry() == null) {
            StopRuleTrace.traceUnavailable(this, index, "noOpenPosition");
            return false;
        }

        Num entryPrice = currentPosition.getEntry().getNetPrice();
        Num currentPrice = priceIndicator.getValue(index);
        int positionIndex = currentPosition.getEntry().getIndex();
        if (index < positionIndex) {
            StopRuleTrace.traceUnavailable(this, index, "indexBeforeEntry");
            return false;
        }
        boolean buy = currentPosition.getEntry().isBuy();
        int windowStartIndex = windowStartIndex(index, positionIndex);
        int lookback = index - windowStartIndex + 1;
        String extremeField = buy ? "highestPrice" : "lowestPrice";
        if (Num.isNaNOrNull(entryPrice) || Num.isNaNOrNull(currentPrice)) {
            StopRuleTrace.traceTrailingGainDecision(this, index, false, buy, currentPrice, entryPrice, null,
                    extremeField, null, null, lookback, "gainPercentage", gainPercentage, "priceUnavailable");
            return false;
        }

        Num extremePrice;
        Num activationPrice;
        Num stopPrice;
        boolean activationReached;
        boolean satisfied;
        if (buy) {
            extremePrice = extrema.value(index, positionIndex, true);
            if (Num.isNaNOrNull(extremePrice)) {
                StopRuleTrace.traceTrailingGainDecision(this, index, false, true, currentPrice, entryPrice, null,
                        extremeField, extremePrice, null, lookback, "gainPercentage", gainPercentage,
                        "extremePriceUnavailable");
                return false;
            }
            activationPrice = StopGainRule.stopGainPrice(entryPrice, gainPercentage, true);
            activationReached = !extremePrice.isLessThan(activationPrice);
            stopPrice = StopGainRule.trailingStopGainPrice(extremePrice, gainPercentage, true);
            satisfied = activationReached && currentPrice.isLessThanOrEqual(stopPrice);
        } else {
            extremePrice = extrema.value(index, positionIndex, false);
            if (Num.isNaNOrNull(extremePrice)) {
                StopRuleTrace.traceTrailingGainDecision(this, index, false, false, currentPrice, entryPrice, null,
                        extremeField, extremePrice, null, lookback, "gainPercentage", gainPercentage,
                        "extremePriceUnavailable");
                return false;
            }
            activationPrice = StopGainRule.stopGainPrice(entryPrice, gainPercentage, false);
            activationReached = !extremePrice.isGreaterThan(activationPrice);
            stopPrice = StopGainRule.trailingStopGainPrice(extremePrice, gainPercentage, false);
            satisfied = activationReached && currentPrice.isGreaterThanOrEqual(stopPrice);
        }
        String reason = traceReason(satisfied, activationReached, buy);
        StopRuleTrace.traceTrailingGainDecision(this, index, satisfied, buy, currentPrice, entryPrice, stopPrice,
                extremeField, extremePrice, activationPrice, lookback, "gainPercentage", gainPercentage, reason);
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
        // 如果进入的 K 线因最大 K 线计数保留规则而被移除，则退回到第一个被保留的 K 线作为锚点（近似于开仓时间止损）。
        int entryIndex = retainedStartIndex(position.getEntry().getIndex());
        if (position.getEntry().isBuy()) {
            Num highestCloseNum = priceIndicator.getValue(entryIndex);
            if (Num.isNaNOrNull(highestCloseNum)) {
                return null;
            }
            return StopGainRule.trailingStopGainPrice(highestCloseNum, gainPercentage, true);
        }
        Num lowestCloseNum = priceIndicator.getValue(entryIndex);
        if (Num.isNaNOrNull(lowestCloseNum)) {
            return null;
        }
        return StopGainRule.trailingStopGainPrice(lowestCloseNum, gainPercentage, false);
    }

    private int windowStartIndex(int index, int positionIndex) {
        int activeBarCount = Math.min(index - positionIndex + 1, barCount);
        return retainedStartIndex(index - activeBarCount + 1);
    }

    private int retainedStartIndex(int requestedStartIndex) {
        return Math.max(requestedStartIndex, priceIndicator.getBarSeries().getBeginIndex());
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

    private record Config(Indicator<Num> priceIndicator, Num gainPercentage, int barCount) {
    }
}
