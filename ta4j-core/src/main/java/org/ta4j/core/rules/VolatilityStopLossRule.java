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
 * 基于波动率指标的止损规则。
 * <p>
 * 指定波动率指标值乘以系数，得到以价格单位表示的止损距离。
 * <p>
 * 此规则使用 {@code tradingRecord}。
 *
 * @since 0.22.3
 */
public class VolatilityStopLossRule extends BaseVolatilityStopLossRule {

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
    public VolatilityStopLossRule(BarSeries series, Indicator<Num> volatilityIndicator, Number coefficient) {
        this(new ClosePriceIndicator(series), volatilityIndicator, coefficient);
    }

    /**
     * 默认使用收盘价作为参考价，系数为 1。
     *
     * @param series              K 线序列
     * @param volatilityIndicator 波动率指标，例如 ATR 或标准差
     */
    public VolatilityStopLossRule(BarSeries series, Indicator<Num> volatilityIndicator) {
        this(new ClosePriceIndicator(series), volatilityIndicator, 1);
    }

    /**
     * 使用自定义参考价。
     *
     * @param referencePrice      参考价指标
     * @param volatilityIndicator 波动率指标，例如 ATR 或标准差
     * @param coefficient         波动率乘数
     */
    public VolatilityStopLossRule(Indicator<Num> referencePrice, Indicator<Num> volatilityIndicator,
            Number coefficient) {
        this(new Config(referencePrice, volatilityIndicator, coefficient));
    }

    /**
     * 使用自定义参考价，系数为 1。
     *
     * @param referencePrice      参考价指标
     * @param volatilityIndicator 波动率指标，例如 ATR 或标准差
     */
    public VolatilityStopLossRule(Indicator<Num> referencePrice, Indicator<Num> volatilityIndicator) {
        this(referencePrice, volatilityIndicator, 1);
    }

    private VolatilityStopLossRule(Config config) {
        super(config.referencePrice(),
                BinaryOperationIndicator.product(config.volatilityIndicator(), config.coefficient()));
        this.referencePrice = config.referencePrice();
        this.volatilityIndicator = config.volatilityIndicator();
        this.coefficient = config.coefficient();
    }

    private record Config(Indicator<Num> referencePrice, Indicator<Num> volatilityIndicator, Number coefficient) {

        private Config {
            if (coefficient == null || Double.isNaN(coefficient.doubleValue()) || coefficient.doubleValue() <= 0) {
                throw new IllegalArgumentException("coefficient must be positive");
            }
        }
    }
}
