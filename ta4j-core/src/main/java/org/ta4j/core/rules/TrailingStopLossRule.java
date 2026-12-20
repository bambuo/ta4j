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
 * 移动止损规则。
 * <p>
 * 价格达到移动止损阈值时，规则成立。
 * <p>
 * 此规则使用 {@code tradingRecord}。
 */
public class TrailingStopLossRule extends AbstractRule implements StopLossPriceModel {

    /** 价格指标。 */
    private final Indicator<Num> priceIndicator;

    /** 回溯的 K 线数量。 */
    private final int barCount;

    /** 移动止损的回撤百分比 */
    private final Num lossPercentage;

    private final PositionPriceExtrema extrema;

    /**
     * 构造方法。
     *
     * @param indicator      收盘价指标
     * @param lossPercentage 止损百分比
     * @param barCount       计算时回溯的 K 线数量
     */
    public TrailingStopLossRule(Indicator<Num> indicator, Num lossPercentage, int barCount) {
        this(validatedConfig(indicator, lossPercentage, barCount));
    }

    private TrailingStopLossRule(Config config) {
        this.priceIndicator = config.priceIndicator();
        this.barCount = config.barCount();
        this.lossPercentage = config.lossPercentage();
        this.extrema = new PositionPriceExtrema(priceIndicator, barCount);
    }

    private static Config validatedConfig(Indicator<Num> indicator, Num lossPercentage, int barCount) {
        Indicator<Num> validatedIndicator = Objects.requireNonNull(indicator, "priceIndicator");
        if (Num.isNaNOrNull(lossPercentage) || lossPercentage.isNegative()) {
            throw new IllegalArgumentException("lossPercentage must be >= 0");
        }
        if (barCount <= 0) {
            throw new IllegalArgumentException("barCount must be positive");
        }
        return new Config(validatedIndicator, lossPercentage, barCount);
    }

    /**
     * 构造方法。
     *
     * @param indicator      收盘价指标
     * @param lossPercentage 止损百分比
     */
    public TrailingStopLossRule(Indicator<Num> indicator, Num lossPercentage) {
        this(validatedConfig(indicator, lossPercentage, Integer.MAX_VALUE));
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
        if (Num.isNaNOrNull(currentPrice)) {
            StopRuleTrace.traceTrailingDecision(this, index, false, buy, currentPrice, entryPrice, null, extremeField,
                    null, lookback, "lossPercentage", lossPercentage, "priceUnavailable");
            return false;
        }

        Num extremePrice;
        Num stopPrice;
        boolean satisfied;
        if (buy) {
            extremePrice = extrema.value(index, positionIndex, true);
            if (Num.isNaNOrNull(extremePrice)) {
                StopRuleTrace.traceTrailingDecision(this, index, false, true, currentPrice, entryPrice, null,
                        extremeField, extremePrice, lookback, "lossPercentage", lossPercentage,
                        "extremePriceUnavailable");
                return false;
            }
            stopPrice = StopLossRule.stopLossPrice(extremePrice, lossPercentage, true);
            satisfied = currentPrice.isLessThanOrEqual(stopPrice);
        } else {
            extremePrice = extrema.value(index, positionIndex, false);
            if (Num.isNaNOrNull(extremePrice)) {
                StopRuleTrace.traceTrailingDecision(this, index, false, false, currentPrice, entryPrice, null,
                        extremeField, extremePrice, lookback, "lossPercentage", lossPercentage,
                        "extremePriceUnavailable");
                return false;
            }
            stopPrice = StopLossRule.stopLossPrice(extremePrice, lossPercentage, false);
            satisfied = currentPrice.isGreaterThanOrEqual(stopPrice);
        }
        String reason = satisfied ? "stopReached" : buy ? "priceAboveStop" : "priceBelowStop";
        StopRuleTrace.traceTrailingDecision(this, index, satisfied, buy, currentPrice, entryPrice, stopPrice,
                extremeField, extremePrice, lookback, "lossPercentage", lossPercentage, reason);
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
        // 如果进入的 K 线因最大 K 线计数保留规则而被移除，则退回到第一个被保留的 K 线作为锚点（近似于开仓时间止损）。
        int entryIndex = retainedStartIndex(position.getEntry().getIndex());
        if (position.getEntry().isBuy()) {
            Num highestCloseNum = priceIndicator.getValue(entryIndex);
            if (Num.isNaNOrNull(highestCloseNum)) {
                return null;
            }
            return StopLossRule.stopLossPrice(highestCloseNum, lossPercentage, true);
        }
        Num lowestCloseNum = priceIndicator.getValue(entryIndex);
        if (Num.isNaNOrNull(lowestCloseNum)) {
            return null;
        }
        return StopLossRule.stopLossPrice(lowestCloseNum, lossPercentage, false);
    }

    private int windowStartIndex(int index, int positionIndex) {
        int activeBarCount = Math.min(index - positionIndex + 1, barCount);
        return retainedStartIndex(index - activeBarCount + 1);
    }

    private int retainedStartIndex(int requestedStartIndex) {
        return Math.max(requestedStartIndex, priceIndicator.getBarSeries().getBeginIndex());
    }

    private record Config(Indicator<Num> priceIndicator, Num lossPercentage, int barCount) {
    }
}
