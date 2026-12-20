/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.num.Num;

import static java.util.Objects.requireNonNull;

/**
 * 基于平均真实波幅（ATR）的止损规则。
 * <p>
 * 当参考价达到按当前 ATR 倍数设定的止损阈值时，规则成立。适用于多头和空头持仓。
 * <p>
 * 此规则使用 {@code tradingRecord}。
 *
 * @since 0.22.3
 */
public class AverageTrueRangeStopLossRule extends BaseVolatilityStopLossRule {

    private final Indicator<Num> referencePrice;
    private final ATRIndicator atrIndicator;
    private final Number atrCoefficient;

    /**
     * 默认使用收盘价作为参考价。
     *
     * @param series         K 线序列
     * @param atrBarCount    计算 ATR 使用的 K 线数量
     * @param atrCoefficient ATR 的乘数
     */
    public AverageTrueRangeStopLossRule(BarSeries series, int atrBarCount, Number atrCoefficient) {
        this(new ClosePriceIndicator(series), new ATRIndicator(series, atrBarCount), atrCoefficient);
    }

    /**
     * 使用自定义参考价。
     *
     * @param series         K 线序列
     * @param referencePrice 参考价指标
     * @param atrBarCount    计算 ATR 使用的 K 线数量
     * @param atrCoefficient ATR 的乘数
     */
    public AverageTrueRangeStopLossRule(final BarSeries series, final Indicator<Num> referencePrice,
            final int atrBarCount, final Number atrCoefficient) {
        this(referencePrice, new ATRIndicator(series, atrBarCount), atrCoefficient);
    }

    /**
     * 使用自定义参考价和 ATR 指标。
     *
     * @param referencePrice 参考价指标
     * @param atrIndicator   ATR 指标
     * @param atrCoefficient ATR 的乘数
     * @since 0.22.3
     */
    public AverageTrueRangeStopLossRule(final Indicator<Num> referencePrice, final ATRIndicator atrIndicator,
            final Number atrCoefficient) {
        this(new Config(referencePrice, requireNonNull(atrIndicator), atrCoefficient));
    }

    private AverageTrueRangeStopLossRule(Config config) {
        super(config.referencePrice(),
                BinaryOperationIndicator.product(config.atrIndicator(), config.atrCoefficient()));
        this.referencePrice = config.referencePrice();
        this.atrIndicator = config.atrIndicator();
        this.atrCoefficient = config.atrCoefficient();
    }

    private record Config(Indicator<Num> referencePrice, ATRIndicator atrIndicator, Number atrCoefficient) {

        private Config {
            if (atrCoefficient == null || Double.isNaN(atrCoefficient.doubleValue())
                    || atrCoefficient.doubleValue() <= 0) {
                throw new IllegalArgumentException("atrCoefficient must be positive");
            }
        }
    }
}
