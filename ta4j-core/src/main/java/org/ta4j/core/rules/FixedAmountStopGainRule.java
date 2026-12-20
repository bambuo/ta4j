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
 * 固定价差止盈规则。
 * <p>
 * 当价格沿有利方向变动，且相对开仓价的价差达到指定金额时，规则成立。例如，多头持仓的止盈目标可以设为高于开仓价 5 美元。
 * <p>
 * 此规则使用 {@code tradingRecord}。
 *
 * @since 0.22.3
 */
public class FixedAmountStopGainRule extends AbstractRule implements StopGainPriceModel {

    /** 价格指标。 */
    private final Indicator<Num> priceIndicator;

    /** 止盈价差的绝对值。 */
    private final Num gainAmount;

    /**
     * 构造方法。
     *
     * @param priceIndicator 价格指标
     * @param gainAmount     止盈价差的绝对值
     */
    public FixedAmountStopGainRule(Indicator<Num> priceIndicator, Number gainAmount) {
        this(validatedConfig(priceIndicator, toNumGainAmount(priceIndicator, gainAmount)));
    }

    /**
     * 构造方法。
     *
     * @param priceIndicator 价格指标
     * @param gainAmount     止盈价差的绝对值
     */
    public FixedAmountStopGainRule(Indicator<Num> priceIndicator, Num gainAmount) {
        this(validatedConfig(priceIndicator, gainAmount));
    }

    private FixedAmountStopGainRule(Config config) {
        this.priceIndicator = config.priceIndicator();
        this.gainAmount = config.gainAmount();
    }

    private static Config validatedConfig(Indicator<Num> priceIndicator, Num gainAmount) {
        if (priceIndicator == null) {
            throw new IllegalArgumentException("priceIndicator must not be null");
        }
        if (Num.isNaNOrNull(gainAmount) || gainAmount.isZero() || gainAmount.isNegative()) {
            throw new IllegalArgumentException("gainAmount must be positive");
        }
        return new Config(priceIndicator, gainAmount);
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
        boolean buy = currentPosition.getEntry().isBuy();
        if (Num.isNaNOrNull(entryPrice) || Num.isNaNOrNull(currentPrice)) {
            StopRuleTrace.traceDecision(this, index, false, buy, currentPrice, entryPrice, null, "gainAmount",
                    gainAmount, "priceUnavailable");
            return false;
        }
        Num stopPrice = StopGainRule.stopGainPriceFromDistance(entryPrice, gainAmount, buy);
        boolean satisfied = buy ? currentPrice.isGreaterThanOrEqual(stopPrice)
                : currentPrice.isLessThanOrEqual(stopPrice);
        String reason = satisfied ? "stopReached" : buy ? "priceBelowStop" : "priceAboveStop";
        StopRuleTrace.traceDecision(this, index, satisfied, buy, currentPrice, entryPrice, stopPrice, "gainAmount",
                gainAmount, reason);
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
        Num entryPrice = position.getEntry().getNetPrice();
        if (Num.isNaNOrNull(entryPrice)) {
            return null;
        }
        return StopGainRule.stopGainPriceFromDistance(entryPrice, gainAmount, position.getEntry().isBuy());
    }

    private static Num toNumGainAmount(Indicator<Num> priceIndicator, Number gainAmount) {
        if (priceIndicator == null) {
            throw new IllegalArgumentException("priceIndicator must not be null");
        }
        if (gainAmount == null) {
            throw new IllegalArgumentException("gainAmount must be positive");
        }
        return priceIndicator.getBarSeries().numFactory().numOf(gainAmount);
    }

    private record Config(Indicator<Num> priceIndicator, Num gainAmount) {
    }
}
