/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.num.Num;

/**
 * 基于波动率指标的止盈规则。
 * <p>
 * 指定波动率指标值乘以系数，得到以价格单位表示的止盈距离。
 * <p>
 * 此规则使用 {@code tradingRecord}。
 *
 * @since 0.22.3
 */
public class VolatilityStopGainRule extends BaseVolatilityStopGainRule {

    private final Indicator<Num> referencePrice;
    private final Indicator<Num> volatilityIndicator;
    private final Number coefficient;

    /**
     * 默认使用收盘价作为参考价。
     *
     * @param series              K 线序列
     * @param volatilityIndicator 波动率指标，例如 ATR 或标准差
     * @param coefficient         波动率乘数
     */
    public VolatilityStopGainRule(BarSeries series, Indicator<Num> volatilityIndicator, Number coefficient) {
        this(validatedConfig(series, volatilityIndicator, coefficient));
    }

    /**
     * 默认使用收盘价作为参考价，系数为 1。
     *
     * @param series              K 线序列
     * @param volatilityIndicator 波动率指标，例如 ATR 或标准差
     */
    public VolatilityStopGainRule(BarSeries series, Indicator<Num> volatilityIndicator) {
        this(validatedConfig(series, volatilityIndicator, 1));
    }

    /**
     * 使用自定义参考价。
     *
     * @param referencePrice      参考价指标
     * @param volatilityIndicator 波动率指标，例如 ATR 或标准差
     * @param coefficient         波动率乘数
     */
    public VolatilityStopGainRule(Indicator<Num> referencePrice, Indicator<Num> volatilityIndicator,
            Number coefficient) {
        this(validatedConfig(referencePrice, volatilityIndicator, coefficient));
    }

    /**
     * 使用自定义参考价，系数为 1。
     *
     * @param referencePrice      参考价指标
     * @param volatilityIndicator 波动率指标，例如 ATR 或标准差
     */
    public VolatilityStopGainRule(Indicator<Num> referencePrice, Indicator<Num> volatilityIndicator) {
        this(validatedConfig(referencePrice, volatilityIndicator, 1));
    }

    private VolatilityStopGainRule(Config config) {
        super(config.referencePrice(), config.stopGainThreshold());
        this.referencePrice = config.referencePrice();
        this.volatilityIndicator = config.volatilityIndicator();
        this.coefficient = config.coefficient();
    }

    private static Config validatedConfig(Indicator<Num> referencePrice, Indicator<Num> volatilityIndicator,
            Number coefficient) {
        if (referencePrice == null) {
            throw new IllegalArgumentException("referencePrice must not be null");
        }
        return new Config(referencePrice, volatilityIndicator, coefficient,
                createStopGainThreshold(volatilityIndicator, coefficient));
    }

    private static Config validatedConfig(BarSeries series, Indicator<Num> volatilityIndicator, Number coefficient) {
        return validatedConfig(new ClosePriceIndicator(series), volatilityIndicator, coefficient);
    }

    /**
     * 构建按波动率调整的止盈阈值指标。
     *
     * @param volatilityIndicator 提供波动率的指标
     * @param coefficient         波动率乘数
     * @return 表示止盈距离的指标
     */
    private static Indicator<Num> createStopGainThreshold(Indicator<Num> volatilityIndicator, Number coefficient) {
        if (volatilityIndicator == null) {
            throw new IllegalArgumentException("volatilityIndicator must not be null");
        }
        if (coefficient == null || Double.isNaN(coefficient.doubleValue()) || coefficient.doubleValue() <= 0) {
            throw new IllegalArgumentException("coefficient must be positive");
        }
        return BinaryOperationIndicator.product(volatilityIndicator, coefficient);
    }

    private record Config(Indicator<Num> referencePrice, Indicator<Num> volatilityIndicator, Number coefficient,
            Indicator<Num> stopGainThreshold) {
    }
}
