/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

/**
 * 基于波动率的止损规则共用的计算逻辑。
 *
 * @since 0.22.3
 */
abstract class BaseVolatilityStopLossRule extends AbstractRule implements StopLossPriceModel {

    private final Indicator<Num> referencePrice;
    private final Indicator<Num> stopLossThreshold;

    /**
     * 构造方法。
     *
     * @param referencePrice    参考价指标
     * @param stopLossThreshold 按波动率调整的止损阈值指标
     */
    protected BaseVolatilityStopLossRule(Indicator<Num> referencePrice, Indicator<Num> stopLossThreshold) {
        this(validatedConfig(referencePrice, stopLossThreshold));
    }

    private BaseVolatilityStopLossRule(Config config) {
        this.referencePrice = config.referencePrice();
        this.stopLossThreshold = config.stopLossThreshold();
    }

    private static Config validatedConfig(Indicator<Num> referencePrice, Indicator<Num> stopLossThreshold) {
        if (referencePrice == null) {
            throw new IllegalArgumentException("referencePrice must not be null");
        }
        if (stopLossThreshold == null) {
            throw new IllegalArgumentException("stopLossThreshold must not be null");
        }
        return new Config(referencePrice, stopLossThreshold);
    }

    /**
     * 判断当前未平仓头寸是否满足止损条件。
     *
     * @param index         当前 K 线索引
     * @param tradingRecord 包含未平仓头寸的交易记录
     * @return 满足止损条件时返回 {@code true}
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

        Num entryPrice = position.getEntry().getNetPrice();
        Num currentPrice = referencePrice.getValue(index);
        Num threshold = stopLossThreshold.getValue(index);
        if (Num.isNaNOrNull(entryPrice) || Num.isNaNOrNull(currentPrice) || Num.isNaNOrNull(threshold)
                || threshold.isNegative()) {
            StopRuleTrace.traceUnavailable(this, index, "nanInput");
            return false;
        }

        boolean buy = position.getEntry().isBuy();
        Num stopPrice = StopLossRule.stopLossPriceFromDistance(entryPrice, threshold, buy);
        boolean satisfied = buy ? currentPrice.isLessThanOrEqual(stopPrice)
                : currentPrice.isGreaterThanOrEqual(stopPrice);
        String reason = satisfied ? "stopReached" : buy ? "priceAboveStop" : "priceBelowStop";
        StopRuleTrace.traceDecision(this, index, satisfied, buy, currentPrice, entryPrice, stopPrice, "lossAmount",
                threshold, reason);
        return satisfied;
    }

    /**
     * 返回开仓时的初始止损价。
     *
     * @param series   K 线序列
     * @param position 待评估的持仓
     * @return 开仓时的止损价，不可用时返回 {@code null}
     */
    @Override
    public Num stopPrice(BarSeries series, Position position) {
        if (position == null || position.getEntry() == null) {
            return null;
        }
        Num entryPrice = position.getEntry().getNetPrice();
        if (Num.isNaNOrNull(entryPrice)) {
            return null;
        }
        Num threshold = stopLossThreshold.getValue(position.getEntry().getIndex());
        if (Num.isNaNOrNull(threshold) || threshold.isNegative()) {
            return null;
        }
        // stopPrice 模型在进入时采用初始停止策略，因此阈值是在开仓索引处读取，而不是在当前评估索引处读取。
        return StopLossRule.stopLossPriceFromDistance(entryPrice, threshold, position.getEntry().isBuy());
    }

    private record Config(Indicator<Num> referencePrice, Indicator<Num> stopLossThreshold) {
    }
}
