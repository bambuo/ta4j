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
 * 止损规则。
 * <p>
 * 当指定价格指标触及或越过止损阈值时，规则成立。多头持仓在价格小于或等于止损价时触发，空头持仓在价格大于或等于止损价时触发。
 * <p>
 * 此规则使用 {@code tradingRecord}。
 */
public class StopLossRule extends AbstractRule implements StopLossPriceModel {

    /** 参考价指标。 */
    private final Indicator<Num> priceIndicator;

    /** 止损百分比。 */
    private final Num lossPercentage;

    /**
     * 构造方法。
     *
     * @param priceIndicator 价格指标
     * @param lossPercentage 止损百分比
     */
    public StopLossRule(Indicator<Num> priceIndicator, Number lossPercentage) {
        this(validatedConfig(priceIndicator, numOf(priceIndicator, lossPercentage, "lossPercentage")));
    }

    /**
     * 构造方法。
     *
     * @param priceIndicator 价格指标
     * @param lossPercentage 止损百分比
     */
    public StopLossRule(Indicator<Num> priceIndicator, Num lossPercentage) {
        this(validatedConfig(priceIndicator, lossPercentage));
    }

    private StopLossRule(Config config) {
        this.priceIndicator = config.priceIndicator();
        this.lossPercentage = config.lossPercentage();
    }

    private static Config validatedConfig(Indicator<Num> priceIndicator, Num lossPercentage) {
        Indicator<Num> validatedPriceIndicator = Objects.requireNonNull(priceIndicator, "priceIndicator");
        if (Num.isNaNOrNull(lossPercentage) || lossPercentage.isNegative()) {
            throw new IllegalArgumentException("lossPercentage must be >= 0");
        }
        return new Config(validatedPriceIndicator, lossPercentage);
    }

    /**
     * 根据开仓价和止损百分比计算止损价。
     *
     * @param entryPrice     开仓价
     * @param lossPercentage 止损百分比
     * @param isBuy          多头持仓为 true，空头持仓为 false
     * @return 止损价
     * @since 0.22.3
     */
    public static Num stopLossPrice(Num entryPrice, Num lossPercentage, boolean isBuy) {
        if (Num.isNaNOrNull(entryPrice)) {
            throw new IllegalArgumentException("entryPrice must not be null or NaN");
        }
        if (Num.isNaNOrNull(lossPercentage) || lossPercentage.isNegative()) {
            throw new IllegalArgumentException("lossPercentage must be >= 0");
        }
        Num hundred = entryPrice.getNumFactory().hundred();
        Num lossRatioThreshold = isBuy ? hundred.minus(lossPercentage).dividedBy(hundred)
                : hundred.plus(lossPercentage).dividedBy(hundred);
        return entryPrice.multipliedBy(lossRatioThreshold);
    }

    /**
     * 根据开仓价和止损绝对价差计算止损价。
     *
     * @param entryPrice   开仓价
     * @param lossDistance 开仓价与止损价之间的绝对价差
     * @param isBuy        多头持仓为 true，空头持仓为 false
     * @return 止损价
     * @since 0.22.3
     */
    public static Num stopLossPriceFromDistance(Num entryPrice, Num lossDistance, boolean isBuy) {
        if (Num.isNaNOrNull(entryPrice)) {
            throw new IllegalArgumentException("entryPrice must not be null or NaN");
        }
        if (Num.isNaNOrNull(lossDistance) || lossDistance.isNegative()) {
            throw new IllegalArgumentException("lossDistance must be >= 0");
        }
        return isBuy ? entryPrice.minus(lossDistance) : entryPrice.plus(lossDistance);
    }

    /**
     * 根据指定的开仓交易返回止损价。
     *
     * @param series   价格序列（此实现未使用，但 {@link StopLossPriceModel} 接口要求提供）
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
        return stopLossPrice(entryPrice, lossPercentage, position.getEntry().isBuy());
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
        boolean buy = currentPosition.getEntry().isBuy();
        if (Num.isNaNOrNull(entryPrice) || Num.isNaNOrNull(currentPrice)) {
            StopRuleTrace.traceDecision(this, index, false, buy, currentPrice, entryPrice, null, "lossPercentage",
                    lossPercentage, "priceUnavailable");
            return false;
        }

        Num stopPrice = stopLossPrice(entryPrice, lossPercentage, buy);
        boolean satisfied = buy ? currentPrice.isLessThanOrEqual(stopPrice)
                : currentPrice.isGreaterThanOrEqual(stopPrice);
        String reason = satisfied ? "stopReached" : buy ? "priceAboveStop" : "priceBelowStop";
        StopRuleTrace.traceDecision(this, index, satisfied, buy, currentPrice, entryPrice, stopPrice, "lossPercentage",
                lossPercentage, reason);
        return satisfied;
    }

    private static Num numOf(Indicator<Num> priceIndicator, Number value, String parameterName) {
        Objects.requireNonNull(priceIndicator, "priceIndicator");
        Objects.requireNonNull(value, parameterName);
        return priceIndicator.getBarSeries().numFactory().numOf(value);
    }

    private record Config(Indicator<Num> priceIndicator, Num lossPercentage) {
    }
}
