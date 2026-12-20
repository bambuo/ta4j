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
 * 止盈规则。
 * <p>
 * 当指定价格指标触及或越过止盈阈值时，规则成立。多头持仓在价格大于或等于目标价时触发，空头持仓在价格小于或等于目标价时触发。
 * <p>
 * 此规则使用 {@code tradingRecord}。
 */
public class StopGainRule extends AbstractRule implements StopGainPriceModel {

    /** 参考价指标。 */
    private final Indicator<Num> priceIndicator;

    /** 止盈百分比。 */
    private final Num gainPercentage;

    /**
     * 构造方法。
     *
     * @param priceIndicator 价格指标
     * @param gainPercentage 止盈百分比
     */
    public StopGainRule(Indicator<Num> priceIndicator, Number gainPercentage) {
        this(validatedConfig(priceIndicator, numOf(priceIndicator, gainPercentage, "gainPercentage")));
    }

    /**
     * 构造方法。
     *
     * @param priceIndicator 价格指标
     * @param gainPercentage 止盈百分比
     */
    public StopGainRule(Indicator<Num> priceIndicator, Num gainPercentage) {
        this(validatedConfig(priceIndicator, gainPercentage));
    }

    private StopGainRule(Config config) {
        this.priceIndicator = config.priceIndicator();
        this.gainPercentage = config.gainPercentage();
    }

    private static Config validatedConfig(Indicator<Num> priceIndicator, Num gainPercentage) {
        Indicator<Num> validatedPriceIndicator = Objects.requireNonNull(priceIndicator, "priceIndicator");
        if (Num.isNaNOrNull(gainPercentage) || gainPercentage.isNegative()) {
            throw new IllegalArgumentException("gainPercentage must be >= 0");
        }
        return new Config(validatedPriceIndicator, gainPercentage);
    }

    /**
     * 根据开仓价和止盈百分比计算止盈价。
     *
     * @param entryPrice     开仓价
     * @param gainPercentage 止盈百分比
     * @param isBuy          多头持仓为 true，空头持仓为 false
     * @return 止盈价
     * @since 0.22.3
     */
    public static Num stopGainPrice(Num entryPrice, Num gainPercentage, boolean isBuy) {
        if (Num.isNaNOrNull(entryPrice)) {
            throw new IllegalArgumentException("entryPrice must not be null or NaN");
        }
        if (Num.isNaNOrNull(gainPercentage) || gainPercentage.isNegative()) {
            throw new IllegalArgumentException("gainPercentage must be >= 0");
        }
        Num hundred = entryPrice.getNumFactory().hundred();
        Num gainRatioThreshold = isBuy ? hundred.plus(gainPercentage).dividedBy(hundred)
                : hundred.minus(gainPercentage).dividedBy(hundred);
        return entryPrice.multipliedBy(gainRatioThreshold);
    }

    /**
     * 根据开仓价和止盈绝对价差计算止盈价。
     *
     * @param entryPrice   开仓价
     * @param gainDistance 开仓价与止盈目标价之间的绝对价差
     * @param isBuy        多头持仓为 true，空头持仓为 false
     * @return 止盈价
     * @since 0.22.3
     */
    public static Num stopGainPriceFromDistance(Num entryPrice, Num gainDistance, boolean isBuy) {
        if (Num.isNaNOrNull(entryPrice)) {
            throw new IllegalArgumentException("entryPrice must not be null or NaN");
        }
        if (Num.isNaNOrNull(gainDistance) || gainDistance.isNegative()) {
            throw new IllegalArgumentException("gainDistance must be >= 0");
        }
        return isBuy ? entryPrice.plus(gainDistance) : entryPrice.minus(gainDistance);
    }

    /**
     * 根据最有利价格和回撤百分比计算移动止盈触发价。
     *
     * @param favorablePrice        迄今为止对该持仓最有利的价格
     * @param retracementPercentage 回撤百分比
     * @param isBuy                 多头持仓为 true，空头持仓为 false
     * @return 移动止盈触发价
     * @since 0.22.3
     */
    public static Num trailingStopGainPrice(Num favorablePrice, Num retracementPercentage, boolean isBuy) {
        if (Num.isNaNOrNull(favorablePrice)) {
            throw new IllegalArgumentException("favorablePrice must not be null or NaN");
        }
        if (Num.isNaNOrNull(retracementPercentage) || retracementPercentage.isNegative()) {
            throw new IllegalArgumentException("retracementPercentage must be >= 0");
        }
        Num hundred = favorablePrice.getNumFactory().hundred();
        Num retracementRatioThreshold = isBuy ? hundred.minus(retracementPercentage).dividedBy(hundred)
                : hundred.plus(retracementPercentage).dividedBy(hundred);
        return favorablePrice.multipliedBy(retracementRatioThreshold);
    }

    /**
     * 根据最有利价格和回撤价差计算移动止盈触发价。
     *
     * @param favorablePrice      迄今为止对该持仓最有利的价格
     * @param retracementDistance 回撤价差
     * @param isBuy               多头持仓为 true，空头持仓为 false
     * @return 移动止盈触发价
     * @since 0.22.3
     */
    public static Num trailingStopGainPriceFromDistance(Num favorablePrice, Num retracementDistance, boolean isBuy) {
        if (Num.isNaNOrNull(favorablePrice)) {
            throw new IllegalArgumentException("favorablePrice must not be null or NaN");
        }
        if (Num.isNaNOrNull(retracementDistance) || retracementDistance.isNegative()) {
            throw new IllegalArgumentException("retracementDistance must be >= 0");
        }
        return isBuy ? favorablePrice.minus(retracementDistance) : favorablePrice.plus(retracementDistance);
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
        return stopGainPrice(entryPrice, gainPercentage, position.getEntry().isBuy());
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
            StopRuleTrace.traceDecision(this, index, false, buy, currentPrice, entryPrice, null, "gainPercentage",
                    gainPercentage, "priceUnavailable");
            return false;
        }

        Num stopPrice = stopGainPrice(entryPrice, gainPercentage, buy);
        boolean satisfied = buy ? currentPrice.isGreaterThanOrEqual(stopPrice)
                : currentPrice.isLessThanOrEqual(stopPrice);
        String reason = satisfied ? "stopReached" : buy ? "priceBelowStop" : "priceAboveStop";
        StopRuleTrace.traceDecision(this, index, satisfied, buy, currentPrice, entryPrice, stopPrice, "gainPercentage",
                gainPercentage, reason);
        return satisfied;
    }

    private static Num numOf(Indicator<Num> priceIndicator, Number value, String parameterName) {
        Objects.requireNonNull(priceIndicator, "priceIndicator");
        Objects.requireNonNull(value, parameterName);
        return priceIndicator.getBarSeries().numFactory().numOf(value);
    }

    private record Config(Indicator<Num> priceIndicator, Num gainPercentage) {
    }
}
