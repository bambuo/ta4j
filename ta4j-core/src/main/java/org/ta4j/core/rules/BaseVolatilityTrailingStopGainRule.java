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
 * 基于波动率的移动止盈规则共用的计算逻辑。
 * <p>
 * 止盈价跟踪最有利价格，两者的距离随波动率调整。当价格回撤至止盈价时触发。
 *
 * @since 0.22.3
 */
abstract class BaseVolatilityTrailingStopGainRule extends AbstractRule implements StopGainPriceModel {

    private final Indicator<Num> referencePrice;
    private final Indicator<Num> stopGainThreshold;
    private final int barCount;
    private final PositionPriceExtrema extrema;

    /**
     * 构造方法。
     *
     * @param referencePrice    参考价指标
     * @param stopGainThreshold 按波动率调整的止盈阈值指标
     * @param barCount          计算移动参考价时的最大回溯期
     */
    protected BaseVolatilityTrailingStopGainRule(Indicator<Num> referencePrice, Indicator<Num> stopGainThreshold,
            int barCount) {
        this(validatedConfig(referencePrice, stopGainThreshold, barCount));
    }

    private BaseVolatilityTrailingStopGainRule(Config config) {
        this.referencePrice = config.referencePrice();
        this.stopGainThreshold = config.stopGainThreshold();
        this.barCount = config.barCount();
        this.extrema = new PositionPriceExtrema(referencePrice, barCount, false);
    }

    private static Config validatedConfig(Indicator<Num> referencePrice, Indicator<Num> stopGainThreshold,
            int barCount) {
        if (referencePrice == null) {
            throw new IllegalArgumentException("referencePrice must not be null");
        }
        if (stopGainThreshold == null) {
            throw new IllegalArgumentException("stopGainThreshold must not be null");
        }
        if (barCount <= 0) {
            throw new IllegalArgumentException("barCount must be positive");
        }
        return new Config(referencePrice, stopGainThreshold, barCount);
    }

    /**
     * 判断当前未平仓头寸是否满足移动止盈条件。
     *
     * @param index         当前 K 线索引
     * @param tradingRecord 包含未平仓头寸的交易记录
     * @return 满足移动止盈条件时返回 {@code true}
     */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        if (tradingRecord == null) {
            StopRuleTrace.traceUnavailable(this, index, "noTradingRecord");
            return false;
        }
        if (tradingRecord.isClosed()) {
            StopRuleTrace.traceUnavailable(this, index, "closedTradingRecord");
            return false;
        }
        Position position = tradingRecord.getCurrentPosition();
        if (!position.isOpened()) {
            StopRuleTrace.traceUnavailable(this, index, "noOpenPosition");
            return false;
        }
        int entryIndex = position.getEntry().getIndex();
        if (index < entryIndex) {
            StopRuleTrace.traceUnavailable(this, index, "indexBeforeEntry");
            return false;
        }

        Num entryPrice = position.getEntry().getNetPrice();
        Num currentPrice = referencePrice.getValue(index);
        Num threshold = stopGainThreshold.getValue(index);
        if (Num.isNaNOrNull(entryPrice) || Num.isNaNOrNull(currentPrice) || Num.isNaNOrNull(threshold)
                || threshold.isNegative()) {
            StopRuleTrace.traceUnavailable(this, index, "nanInput");
            return false;
        }

        int barsSinceEntry = index - entryIndex + 1;
        int lookback = Math.min(barsSinceEntry, barCount);
        boolean buy = position.getEntry().isBuy();
        Num extremePrice;
        Num activationPrice;
        Num stopPrice;
        boolean activationReached;
        boolean satisfied;
        String extremeField;
        if (buy) {
            Num highestValue = extrema.value(index, entryIndex, true);
            activationPrice = StopGainRule.stopGainPriceFromDistance(entryPrice, threshold, true);
            activationReached = !highestValue.isLessThan(activationPrice);
            extremePrice = entryPrice.max(highestValue);
            stopPrice = StopGainRule.trailingStopGainPriceFromDistance(extremePrice, threshold, true);
            satisfied = activationReached && currentPrice.isLessThanOrEqual(stopPrice);
            extremeField = "highestPrice";
        } else {
            Num lowestValue = extrema.value(index, entryIndex, false);
            activationPrice = StopGainRule.stopGainPriceFromDistance(entryPrice, threshold, false);
            activationReached = !lowestValue.isGreaterThan(activationPrice);
            extremePrice = entryPrice.min(lowestValue);
            stopPrice = StopGainRule.trailingStopGainPriceFromDistance(extremePrice, threshold, false);
            satisfied = activationReached && currentPrice.isGreaterThanOrEqual(stopPrice);
            extremeField = "lowestPrice";
        }
        String reason = traceReason(satisfied, activationReached, buy);
        StopRuleTrace.traceTrailingGainDecision(this, index, satisfied, buy, currentPrice, entryPrice, stopPrice,
                extremeField, extremePrice, activationPrice, lookback, "gainAmount", threshold, reason);
        return satisfied;
    }

    /**
     * 返回开仓时的初始移动止盈价。
     *
     * @param series   K 线序列
     * @param position 待评估的持仓
     * @return 初始移动止盈价，不可用时返回 {@code null}
     */
    @Override
    public Num stopPrice(BarSeries series, Position position) {
        if (position == null || position.getEntry() == null) {
            return null;
        }
        int entryIndex = position.getEntry().getIndex();
        Num entryPrice = position.getEntry().getNetPrice();
        if (Num.isNaNOrNull(entryPrice)) {
            return null;
        }
        Num threshold = stopGainThreshold.getValue(entryIndex);
        if (Num.isNaNOrNull(threshold) || threshold.isNegative()) {
            return null;
        }

        if (position.getEntry().isBuy()) {
            Num reference = entryPrice.max(new HighestValueIndicator(referencePrice, 1).getValue(entryIndex));
            return StopGainRule.trailingStopGainPriceFromDistance(reference, threshold, true);
        }
        Num reference = entryPrice.min(new LowestValueIndicator(referencePrice, 1).getValue(entryIndex));
        return StopGainRule.trailingStopGainPriceFromDistance(reference, threshold, false);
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

    private record Config(Indicator<Num> referencePrice, Indicator<Num> stopGainThreshold, int barCount) {
    }
}
