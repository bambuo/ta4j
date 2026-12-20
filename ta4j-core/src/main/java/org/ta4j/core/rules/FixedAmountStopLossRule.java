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
 * 固定价差止损规则。
 * <p>
 * 当价格沿不利方向变动，且相对开仓价的价差达到指定金额时，规则成立。例如，多头持仓的止损价可以设为低于开仓价 5 美元。
 * <p>
 * 此规则使用 {@code tradingRecord}。
 * <p>
 * 有关止损概念的说明，请参阅<a href=
 * "https://www.investopedia.com/terms/s/stop-lossorder.asp">止损单</a>。
 *
 * @since 0.22.3
 */
public class FixedAmountStopLossRule extends AbstractRule implements StopLossPriceModel {

    /** 价格指标。 */
    private final Indicator<Num> priceIndicator;

    /** 止损价差的绝对值。 */
    private final Num lossAmount;

    /**
     * 构造方法。
     *
     * @param priceIndicator 价格指标
     * @param lossAmount     止损价差的绝对值
     */
    public FixedAmountStopLossRule(Indicator<Num> priceIndicator, Number lossAmount) {
        this(validatedConfig(priceIndicator, toNumLossAmount(priceIndicator, lossAmount)));
    }

    /**
     * 构造方法。
     *
     * @param priceIndicator 价格指标
     * @param lossAmount     止损价差的绝对值
     */
    public FixedAmountStopLossRule(Indicator<Num> priceIndicator, Num lossAmount) {
        this(validatedConfig(priceIndicator, lossAmount));
    }

    private FixedAmountStopLossRule(Config config) {
        this.priceIndicator = config.priceIndicator();
        this.lossAmount = config.lossAmount();
    }

    private static Config validatedConfig(Indicator<Num> priceIndicator, Num lossAmount) {
        if (priceIndicator == null) {
            throw new IllegalArgumentException("priceIndicator must not be null");
        }
        if (Num.isNaNOrNull(lossAmount) || lossAmount.isZero() || lossAmount.isNegative()) {
            throw new IllegalArgumentException("lossAmount must be positive");
        }
        return new Config(priceIndicator, lossAmount);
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
            StopRuleTrace.traceDecision(this, index, false, buy, currentPrice, entryPrice, null, "lossAmount",
                    lossAmount, "priceUnavailable");
            return false;
        }
        Num stopPrice = StopLossRule.stopLossPriceFromDistance(entryPrice, lossAmount, buy);
        boolean satisfied = buy ? currentPrice.isLessThanOrEqual(stopPrice)
                : currentPrice.isGreaterThanOrEqual(stopPrice);
        String reason = satisfied ? "stopReached" : buy ? "priceAboveStop" : "priceBelowStop";
        StopRuleTrace.traceDecision(this, index, satisfied, buy, currentPrice, entryPrice, stopPrice, "lossAmount",
                lossAmount, reason);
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
        Num entryPrice = position.getEntry().getNetPrice();
        if (Num.isNaNOrNull(entryPrice)) {
            return null;
        }
        return StopLossRule.stopLossPriceFromDistance(entryPrice, lossAmount, position.getEntry().isBuy());
    }

    private static Num toNumLossAmount(Indicator<Num> priceIndicator, Number lossAmount) {
        if (priceIndicator == null) {
            throw new IllegalArgumentException("priceIndicator must not be null");
        }
        if (lossAmount == null) {
            throw new IllegalArgumentException("lossAmount must be positive");
        }
        return priceIndicator.getBarSeries().numFactory().numOf(lossAmount);
    }

    private record Config(Indicator<Num> priceIndicator, Num lossAmount) {
    }
}
