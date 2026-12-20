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
 * 基于平均真实波幅（ATR）的移动止损规则。
 * <p>
 * 当参考价达到按当前 ATR 倍数确定的移动止损阈值时，规则成立。适用于多头和空头持仓。
 * <p>
 * 此规则使用 {@code tradingRecord}。
 *
 * @since 0.22.3
 */
public class AverageTrueRangeTrailingStopLossRule extends BaseVolatilityTrailingStopLossRule {

    private final Indicator<Num> referencePrice;
    private final ATRIndicator atrIndicator;
    private final Number atrCoefficient;
    private final int barCount;

    /**
     * 默认使用收盘价作为参考价。
     *
     * @param series         K 线序列
     * @param atrBarCount    计算 ATR 使用的 K 线数量
     * @param atrCoefficient ATR 的乘数
     */
    public AverageTrueRangeTrailingStopLossRule(BarSeries series, int atrBarCount, Number atrCoefficient) {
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
    public AverageTrueRangeTrailingStopLossRule(final BarSeries series, final Indicator<Num> referencePrice,
            final int atrBarCount, final Number atrCoefficient) {
        this(referencePrice, new ATRIndicator(series, atrBarCount), atrCoefficient, Integer.MAX_VALUE);
    }

    /**
     * 使用自定义参考价和回溯期。
     *
     * @param series         K 线序列
     * @param referencePrice 参考价指标
     * @param atrBarCount    计算 ATR 使用的 K 线数量
     * @param atrCoefficient ATR 的乘数
     * @param barCount       计算移动阈值时回溯的 K 线数量
     * @since 0.22.3
     */
    public AverageTrueRangeTrailingStopLossRule(final BarSeries series, final Indicator<Num> referencePrice,
            final int atrBarCount, final Number atrCoefficient, final int barCount) {
        this(referencePrice, new ATRIndicator(series, atrBarCount), atrCoefficient, barCount);
    }

    /**
     * 使用自定义参考价和 ATR 指标。
     *
     * @param referencePrice 参考价指标
     * @param atrIndicator   ATR 指标
     * @param atrCoefficient ATR 的乘数
     * @since 0.22.3
     */
    public AverageTrueRangeTrailingStopLossRule(final Indicator<Num> referencePrice, final ATRIndicator atrIndicator,
            final Number atrCoefficient) {
        this(referencePrice, atrIndicator, atrCoefficient, Integer.MAX_VALUE);
    }

    /**
     * 使用自定义参考价、ATR 指标和回溯期。
     *
     * @param referencePrice 参考价指标
     * @param atrIndicator   ATR 指标
     * @param atrCoefficient ATR 的乘数
     * @param barCount       计算移动阈值时回溯的 K 线数量
     * @since 0.22.3
     */
    public AverageTrueRangeTrailingStopLossRule(final Indicator<Num> referencePrice, final ATRIndicator atrIndicator,
            final Number atrCoefficient, final int barCount) {
        this(new Config(referencePrice, requireNonNull(atrIndicator), atrCoefficient, barCount));
    }

    private AverageTrueRangeTrailingStopLossRule(Config config) {
        super(config.referencePrice(), BinaryOperationIndicator.product(config.atrIndicator(), config.atrCoefficient()),
                config.barCount());
        this.referencePrice = config.referencePrice();
        this.atrIndicator = config.atrIndicator();
        this.atrCoefficient = config.atrCoefficient();
        this.barCount = config.barCount();
    }

    private record Config(Indicator<Num> referencePrice, ATRIndicator atrIndicator, Number atrCoefficient,
            int barCount) {

        private Config {
            if (atrCoefficient == null || Double.isNaN(atrCoefficient.doubleValue())
                    || atrCoefficient.doubleValue() <= 0) {
                throw new IllegalArgumentException("atrCoefficient must be positive");
            }
        }
    }
}
