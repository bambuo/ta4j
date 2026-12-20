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
 * 基于平均真实波幅（ATR）的移动止盈规则。
 * <p>
 * 由 ATR 确定止盈距离，止盈价按该距离跟踪最有利价格。价格回撤至止盈价时触发。
 * <p>
 * 此规则使用 {@code tradingRecord}。
 *
 * @since 0.22.3
 */
public class AverageTrueRangeTrailingStopGainRule extends BaseVolatilityTrailingStopGainRule {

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
    public AverageTrueRangeTrailingStopGainRule(BarSeries series, int atrBarCount, Number atrCoefficient) {
        this(validatedConfig(series, atrBarCount, atrCoefficient, Integer.MAX_VALUE));
    }

    /**
     * 使用自定义参考价。
     *
     * @param series         K 线序列
     * @param referencePrice 参考价指标
     * @param atrBarCount    计算 ATR 使用的 K 线数量
     * @param atrCoefficient ATR 的乘数
     * @param barCount       计算时回溯的 K 线数量
     */
    public AverageTrueRangeTrailingStopGainRule(final BarSeries series, final Indicator<Num> referencePrice,
            final int atrBarCount, final Number atrCoefficient, int barCount) {
        this(validatedConfig(referencePrice, series, atrBarCount, atrCoefficient, barCount));
    }

    /**
     * 使用自定义参考价和默认回溯期。
     *
     * @param series         K 线序列
     * @param referencePrice 参考价指标
     * @param atrBarCount    计算 ATR 使用的 K 线数量
     * @param atrCoefficient ATR 的乘数
     */
    public AverageTrueRangeTrailingStopGainRule(final BarSeries series, final Indicator<Num> referencePrice,
            final int atrBarCount, final Number atrCoefficient) {
        this(validatedConfig(referencePrice, series, atrBarCount, atrCoefficient, Integer.MAX_VALUE));
    }

    /**
     * 使用自定义参考价和 ATR 指标。
     *
     * @param referencePrice 参考价指标
     * @param atrIndicator   ATR 指标
     * @param atrCoefficient ATR 的乘数
     * @since 0.22.3
     */
    public AverageTrueRangeTrailingStopGainRule(final Indicator<Num> referencePrice, final ATRIndicator atrIndicator,
            final Number atrCoefficient) {
        this(validatedConfig(referencePrice, atrIndicator, atrCoefficient, Integer.MAX_VALUE));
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
    public AverageTrueRangeTrailingStopGainRule(final Indicator<Num> referencePrice, final ATRIndicator atrIndicator,
            final Number atrCoefficient, int barCount) {
        this(validatedConfig(referencePrice, atrIndicator, atrCoefficient, barCount));
    }

    private AverageTrueRangeTrailingStopGainRule(Config config) {
        super(config.referencePrice(), config.stopGainThreshold(), config.barCount());
        this.referencePrice = config.referencePrice();
        this.atrIndicator = config.atrIndicator();
        this.atrCoefficient = config.atrCoefficient();
        this.barCount = config.barCount();
    }

    private static Config validatedConfig(Indicator<Num> referencePrice, ATRIndicator atrIndicator,
            Number atrCoefficient, int barCount) {
        return validatedConfig(referencePrice, atrIndicator, atrCoefficient,
                createStopGainThreshold(atrIndicator, atrCoefficient), barCount);
    }

    private static Config validatedConfig(Indicator<Num> referencePrice, ATRIndicator atrIndicator,
            Number atrCoefficient, Indicator<Num> stopGainThreshold, int barCount) {
        if (referencePrice == null) {
            throw new IllegalArgumentException("referencePrice must not be null");
        }
        return new Config(referencePrice, atrIndicator, atrCoefficient, stopGainThreshold, barCount);
    }

    private static Config validatedConfig(BarSeries series, int atrBarCount, Number atrCoefficient, int barCount) {
        return validatedConfig(new ClosePriceIndicator(series), series, atrBarCount, atrCoefficient, barCount);
    }

    private static Config validatedConfig(Indicator<Num> referencePrice, BarSeries series, int atrBarCount,
            Number atrCoefficient, int barCount) {
        ATRIndicator atrIndicator = new ATRIndicator(series, atrBarCount);
        return validatedConfig(referencePrice, atrIndicator, atrCoefficient,
                createStopGainThreshold(atrIndicator, atrCoefficient), barCount);
    }

    private static Indicator<Num> createStopGainThreshold(ATRIndicator atrIndicator, Number atrCoefficient) {
        return BinaryOperationIndicator.product(requireNonNull(atrIndicator),
                requirePositiveAtrCoefficient(atrCoefficient));
    }

    private static Number requirePositiveAtrCoefficient(Number atrCoefficient) {
        if (atrCoefficient == null || Double.isNaN(atrCoefficient.doubleValue()) || atrCoefficient.doubleValue() <= 0) {
            throw new IllegalArgumentException("atrCoefficient must be positive");
        }
        return atrCoefficient;
    }

    private record Config(Indicator<Num> referencePrice, ATRIndicator atrIndicator, Number atrCoefficient,
            Indicator<Num> stopGainThreshold, int barCount) {
    }
}
