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
 * 基于波动率指标的移动止盈规则。
 * <p>
 * 指定波动率指标值乘以系数，得到以价格单位表示的移动止盈距离。
 * <p>
 * 此规则使用 {@code tradingRecord}。
 *
 * @since 0.22.3
 */
public class VolatilityTrailingStopGainRule extends BaseVolatilityTrailingStopGainRule {

    private final Indicator<Num> referencePrice;
    private final Indicator<Num> volatilityIndicator;
    private final Number coefficient;
    private final int barCount;

    /**
     * 默认使用收盘价作为参考价。
     *
     * @param series              K 线序列
     * @param volatilityIndicator 波动率指标，例如 ATR 或标准差
     * @param coefficient         波动率乘数
     */
    public VolatilityTrailingStopGainRule(BarSeries series, Indicator<Num> volatilityIndicator, Number coefficient) {
        this(new ClosePriceIndicator(series), volatilityIndicator, coefficient, Integer.MAX_VALUE);
    }

    /**
     * 默认使用收盘价作为参考价，系数为 1。
     *
     * @param series              K 线序列
     * @param volatilityIndicator 波动率指标，例如 ATR 或标准差
     */
    public VolatilityTrailingStopGainRule(BarSeries series, Indicator<Num> volatilityIndicator) {
        this(new ClosePriceIndicator(series), volatilityIndicator, 1, Integer.MAX_VALUE);
    }

    /**
     * 使用自定义参考价。
     *
     * @param referencePrice      参考价指标
     * @param volatilityIndicator 波动率指标，例如 ATR 或标准差
     * @param coefficient         波动率乘数
     * @param barCount            计算时回溯的 K 线数量
     */
    public VolatilityTrailingStopGainRule(Indicator<Num> referencePrice, Indicator<Num> volatilityIndicator,
            Number coefficient, int barCount) {
        this(new Config(referencePrice, volatilityIndicator, coefficient, barCount));
    }

    /**
     * 使用自定义参考价。
     *
     * @param referencePrice      参考价指标
     * @param volatilityIndicator 波动率指标，例如 ATR 或标准差
     * @param coefficient         波动率乘数
     */
    public VolatilityTrailingStopGainRule(Indicator<Num> referencePrice, Indicator<Num> volatilityIndicator,
            Number coefficient) {
        this(referencePrice, volatilityIndicator, coefficient, Integer.MAX_VALUE);
    }

    /**
     * 使用自定义参考价，系数为 1。
     *
     * @param referencePrice      参考价指标
     * @param volatilityIndicator 波动率指标，例如 ATR 或标准差
     */
    public VolatilityTrailingStopGainRule(Indicator<Num> referencePrice, Indicator<Num> volatilityIndicator) {
        this(referencePrice, volatilityIndicator, 1, Integer.MAX_VALUE);
    }

    private VolatilityTrailingStopGainRule(Config config) {
        super(config.referencePrice(),
                BinaryOperationIndicator.product(config.volatilityIndicator(), config.coefficient()),
                config.barCount());
        this.referencePrice = config.referencePrice();
        this.volatilityIndicator = config.volatilityIndicator();
        this.coefficient = config.coefficient();
        this.barCount = config.barCount();
    }

    private record Config(Indicator<Num> referencePrice, Indicator<Num> volatilityIndicator, Number coefficient,
            int barCount) {

        private Config {
            if (coefficient == null || Double.isNaN(coefficient.doubleValue()) || coefficient.doubleValue() <= 0) {
                throw new IllegalArgumentException("coefficient must be positive");
            }
        }
    }
}
