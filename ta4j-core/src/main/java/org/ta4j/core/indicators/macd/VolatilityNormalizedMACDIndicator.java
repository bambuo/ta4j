/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.macd;

import java.util.Objects;
import java.util.function.BiFunction;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.Rule;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.rules.CrossedDownIndicatorRule;
import org.ta4j.core.rules.CrossedUpIndicatorRule;
import org.ta4j.core.rules.MomentumStateRule;

/**
 * 波动率归一化的 MACD（MACD-V）指标。
 *
 * <p>
 * 此实现遵循波动率归一化公式，即 EMA 价差除以平均真实波幅（ATR），并进行缩放：
 *
 * <pre>
 * MACD-V = ((EMA(fast) - EMA(slow)) / ATR(atrPeriod)) * scale
 * </pre>
 *
 * 典型的默认值为 {@code fast=12}、{@code slow=26}、{@code atrPeriod=26}、{@code signal=9}
 * 和 {@code scale=100}。
 *
 * @see <a href=
 *      "https://chartschool.stockcharts.com/table-of-contents/technical-indicators-and-overlays/technical-indicators/macd-v">
 *      https://chartschool.stockcharts.com/table-of-contents/technical-indicators-and-overlays/technical-indicators/macd-v
 *      </a>
 * @since 0.22.3
 */
public class VolatilityNormalizedMACDIndicator extends CachedIndicator<Num> {

    private static final int DEFAULT_FAST_BAR_COUNT = 12;
    private static final int DEFAULT_SLOW_BAR_COUNT = 26;
    private static final int DEFAULT_SIGNAL_BAR_COUNT = 9;
    private static final int DEFAULT_SCALE_FACTOR = 100;

    private final Indicator<Num> priceIndicator;
    private final int fastBarCount;
    private final int slowBarCount;
    private final int atrBarCount;
    private final int defaultSignalBarCount;
    private final Num scaleFactor;

    private final transient EMAIndicator fastEma;
    private final transient EMAIndicator slowEma;
    private final transient ATRIndicator averageTrueRange;

    /**
     * 默认设置的构造方法：
     *
     * <ul>
     * <li>{@code fastBarCount} = 12
     * <li>{@code slowBarCount} = 26
     * <li>{@code atrBarCount} = 26
     * <li>{@code signalBarCount} = 9
     * <li>{@code scaleFactor} = 100
     * </ul>
     *
     * @param series K 线序列
     * @since 0.22.3
     */
    public VolatilityNormalizedMACDIndicator(BarSeries series) {
        this(validateSeriesConfig(series, DEFAULT_FAST_BAR_COUNT, DEFAULT_SLOW_BAR_COUNT, DEFAULT_SLOW_BAR_COUNT,
                DEFAULT_SIGNAL_BAR_COUNT, DEFAULT_SCALE_FACTOR));
    }

    /**
     * 默认设置的构造方法：
     *
     * <ul>
     * <li>{@code fastBarCount} = 12
     * <li>{@code slowBarCount} = 26
     * <li>{@code atrBarCount} = 26
     * <li>{@code signalBarCount} = 9
     * <li>{@code scaleFactor} = 100
     * </ul>
     *
     * @param priceIndicator 价格指标
     * @since 0.22.3
     */
    public VolatilityNormalizedMACDIndicator(Indicator<Num> priceIndicator) {
        this(validateConfig(priceIndicator, DEFAULT_FAST_BAR_COUNT, DEFAULT_SLOW_BAR_COUNT, DEFAULT_SLOW_BAR_COUNT,
                DEFAULT_SIGNAL_BAR_COUNT, DEFAULT_SCALE_FACTOR));
    }

    /**
     * 构造方法。
     *
     * @param series         K 线序列
     * @param fastBarCount   快速 EMA 周期（通常为 12）
     * @param slowBarCount   慢速 EMA 周期（通常为 26）
     * @param signalBarCount 默认的信号 EMA 周期（通常为 9）
     * @since 0.22.3
     */
    public VolatilityNormalizedMACDIndicator(BarSeries series, int fastBarCount, int slowBarCount, int signalBarCount) {
        this(validateSeriesConfig(series, fastBarCount, slowBarCount, slowBarCount, signalBarCount,
                DEFAULT_SCALE_FACTOR));
    }

    /**
     * 构造方法。
     *
     * @param priceIndicator 价格指标
     * @param fastBarCount   快速 EMA 周期（通常为 12）
     * @param slowBarCount   慢速 EMA 周期（通常为 26）
     * @param signalBarCount 默认的信号 EMA 周期（通常为 9）
     * @since 0.22.3
     */
    public VolatilityNormalizedMACDIndicator(Indicator<Num> priceIndicator, int fastBarCount, int slowBarCount,
            int signalBarCount) {
        this(validateConfig(priceIndicator, fastBarCount, slowBarCount, slowBarCount, signalBarCount,
                DEFAULT_SCALE_FACTOR));
    }

    /**
     * 完全指定的构造方法
     *
     * @param series         K 线序列
     * @param fastBarCount   快速 EMA 周期
     * @param slowBarCount   慢速 EMA 周期
     * @param atrBarCount    ATR 周期
     * @param signalBarCount 默认信号 EMA 周期
     * @param scaleFactor    标量乘数（通常为 100）
     * @since 0.22.3
     */
    public VolatilityNormalizedMACDIndicator(BarSeries series, int fastBarCount, int slowBarCount, int atrBarCount,
            int signalBarCount, Number scaleFactor) {
        this(validateSeriesConfig(series, fastBarCount, slowBarCount, atrBarCount, signalBarCount, scaleFactor));
    }

    /**
     * 完全指定的构造方法
     *
     * @param priceIndicator 价格指标
     * @param fastBarCount   快速 EMA 周期
     * @param slowBarCount   慢速 EMA 周期
     * @param atrBarCount    ATR 周期
     * @param signalBarCount 默认信号 EMA 周期
     * @param scaleFactor    标量乘数（通常为 100）
     * @since 0.22.3
     */
    public VolatilityNormalizedMACDIndicator(Indicator<Num> priceIndicator, int fastBarCount, int slowBarCount,
            int atrBarCount, int signalBarCount, Number scaleFactor) {
        this(validateConfig(priceIndicator, fastBarCount, slowBarCount, atrBarCount, signalBarCount, scaleFactor));
    }

    private VolatilityNormalizedMACDIndicator(ValidatedConfig config) {
        EMAIndicator fast = new EMAIndicator(config.priceIndicator(), config.fastBarCount());
        EMAIndicator slow = new EMAIndicator(config.priceIndicator(), config.slowBarCount());
        ATRIndicator atr = new ATRIndicator(config.priceIndicator().getBarSeries(), config.atrBarCount());
        super(fast, slow, atr);
        this.priceIndicator = config.priceIndicator();
        this.fastBarCount = config.fastBarCount();
        this.slowBarCount = config.slowBarCount();
        this.atrBarCount = config.atrBarCount();
        this.defaultSignalBarCount = config.signalBarCount();
        this.scaleFactor = config.scaleFactor();
        this.fastEma = fast;
        this.slowEma = slow;
        this.averageTrueRange = atr;
    }

    private static void validatePeriods(int fastBarCount, int slowBarCount, int atrBarCount, int signalBarCount) {
        if (fastBarCount < 1) {
            throw new IllegalArgumentException("Fast EMA period must be greater than 0");
        }
        if (slowBarCount < 1) {
            throw new IllegalArgumentException("Slow EMA period must be greater than 0");
        }
        if (atrBarCount < 1) {
            throw new IllegalArgumentException("ATR period must be greater than 0");
        }
        if (signalBarCount < 1) {
            throw new IllegalArgumentException("Signal period must be greater than 0");
        }
        if (fastBarCount > slowBarCount) {
            throw new IllegalArgumentException("Slow EMA period must be greater than or equal to fast EMA period");
        }
    }

    private static void validateSignalBarCount(int signalBarCount) {
        if (signalBarCount < 1) {
            throw new IllegalArgumentException("Signal period must be greater than 0");
        }
    }

    private static void validateHistogramMode(MACDHistogramMode histogramMode) {
        if (histogramMode == null) {
            throw new IllegalArgumentException("Histogram mode must not be null");
        }
    }

    private static void validateSignalLineFactory(
            BiFunction<Indicator<Num>, Integer, Indicator<Num>> signalLineFactory) {
        if (signalLineFactory == null) {
            throw new IllegalArgumentException("Signal line factory must not be null");
        }
    }

    /**
     * @return 源价格指标
     * @since 0.22.3
     */
    public Indicator<Num> getPriceIndicator() {
        return priceIndicator;
    }

    /**
     * @return 配置的快速 EMA 周期
     * @since 0.22.3
     */
    public int getFastBarCount() {
        return fastBarCount;
    }

    /**
     * @return 配置慢速 EMA 周期
     * @since 0.22.3
     */
    public int getSlowBarCount() {
        return slowBarCount;
    }

    /**
     * @return 配置的 ATR 周期
     * @since 0.22.3
     */
    public int getAtrBarCount() {
        return atrBarCount;
    }

    /**
     * @return 默认信号周期
     * @since 0.22.3
     */
    public int getDefaultSignalBarCount() {
        return defaultSignalBarCount;
    }

    /**
     * @return 配置的比例因子
     * @since 0.22.3
     */
    public Num getScaleFactor() {
        return scaleFactor;
    }

    private static ValidatedConfig validateConfig(Indicator<Num> priceIndicator, int fastBarCount, int slowBarCount,
            int atrBarCount, int signalBarCount, Number scaleFactor) {
        Indicator<Num> validatedPriceIndicator = Objects.requireNonNull(priceIndicator, "priceIndicator");
        validatePeriods(fastBarCount, slowBarCount, atrBarCount, signalBarCount);
        if (scaleFactor == null) {
            throw new IllegalArgumentException("Scale factor must not be null");
        }

        Num resolvedScaleFactor = validatedPriceIndicator.getBarSeries().numFactory().numOf(scaleFactor);
        if (Num.isNaNOrNull(resolvedScaleFactor) || resolvedScaleFactor.isNegativeOrZero()) {
            throw new IllegalArgumentException("Scale factor must be greater than 0");
        }

        return new ValidatedConfig(validatedPriceIndicator, fastBarCount, slowBarCount, atrBarCount, signalBarCount,
                resolvedScaleFactor);
    }

    private static ValidatedConfig validateSeriesConfig(BarSeries series, int fastBarCount, int slowBarCount,
            int atrBarCount, int signalBarCount, Number scaleFactor) {
        return validateConfig(new ClosePriceIndicator(series), fastBarCount, slowBarCount, atrBarCount, signalBarCount,
                scaleFactor);
    }

    private record ValidatedConfig(Indicator<Num> priceIndicator, int fastBarCount, int slowBarCount, int atrBarCount,
            int signalBarCount, Num scaleFactor) {
    }

    /**
     * @return 快速 EMA 指标
     * @since 0.22.3
     */
    public EMAIndicator getFastEma() {
        return new EMAIndicator(priceIndicator, fastBarCount);
    }

    /**
     * @return 慢速 EMA 指标
     * @since 0.22.3
     */
    public EMAIndicator getSlowEma() {
        return new EMAIndicator(priceIndicator, slowBarCount);
    }

    /**
     * @return 用于标准化的 ATR 指标。
     * @since 0.22.3
     */
    public ATRIndicator getAtrIndicator() {
        return new ATRIndicator(getBarSeries(), atrBarCount);
    }

    /**
     * @return 使用配置的默认信号周期生成信号线。
     * @since 0.22.3
     */
    public EMAIndicator getSignalLine() {
        return getSignalLine(defaultSignalBarCount);
    }

    /**
     * @param signalBarCount 信号线周期
     * @return 此 MACD-V 指标的信号线
     * @since 0.22.3
     */
    public EMAIndicator getSignalLine(int signalBarCount) {
        validateSignalBarCount(signalBarCount);
        return new EMAIndicator(this, signalBarCount);
    }

    /**
     * @param signalLineFactory 信号线工厂
     * @return 使用默认的信号周期和自定义工厂生成信号线
     * @since 0.22.3
     */
    public Indicator<Num> getSignalLine(BiFunction<Indicator<Num>, Integer, Indicator<Num>> signalLineFactory) {
        return getSignalLine(defaultSignalBarCount, signalLineFactory);
    }

    /**
     * @param signalBarCount    信号线周期
     * @param signalLineFactory 从 {@code (this, signalBarCount)} 创建信号线指标的工厂
     * @return 自定义信号线指标
     * @since 0.22.3
     */
    public Indicator<Num> getSignalLine(int signalBarCount,
            BiFunction<Indicator<Num>, Integer, Indicator<Num>> signalLineFactory) {
        validateSignalBarCount(signalBarCount);
        validateSignalLineFactory(signalLineFactory);
        Indicator<Num> signalLine = signalLineFactory.apply(this, signalBarCount);
        if (signalLine == null) {
            throw new IllegalArgumentException("Signal line factory must not return null");
        }
        if (!IndicatorUtils.isSameSeries(getBarSeries(), signalLine.getBarSeries())) {
            throw new IllegalArgumentException("Signal line must share the same bar series");
        }
        return signalLine;
    }

    /**
     * @return 使用配置的默认信号周期和默认极性（{@link MACDHistogramMode#MACD_MINUS_SIGNAL}）进行直方图绘制
     * @since 0.22.3
     */
    public NumericIndicator getHistogram() {
        return getHistogram(defaultSignalBarCount, MACDHistogramMode.MACD_MINUS_SIGNAL);
    }

    /**
     * @param signalBarCount 信号线周期
     * @return 以 {@code macdV - signal} 表示的直方图
     * @since 0.22.3
     */
    public NumericIndicator getHistogram(int signalBarCount) {
        return getHistogram(signalBarCount, MACDHistogramMode.MACD_MINUS_SIGNAL);
    }

    /**
     * @param histogramMode 直方图极性模式
     * @return 使用默认的信号周期和提供的极性生成直方图。
     * @since 0.22.3
     */
    public NumericIndicator getHistogram(MACDHistogramMode histogramMode) {
        return getHistogram(defaultSignalBarCount, histogramMode);
    }

    /**
     * @param signalBarCount 信号线周期
     * @param histogramMode  直方图极性模式
     * @return 配置极性的直方图
     * @since 0.22.3
     */
    public NumericIndicator getHistogram(int signalBarCount, MACDHistogramMode histogramMode) {
        validateSignalBarCount(signalBarCount);
        validateHistogramMode(histogramMode);
        Indicator<Num> signalLine = getSignalLine(signalBarCount);
        return histogramMode == MACDHistogramMode.SIGNAL_MINUS_MACD ? NumericIndicator.of(signalLine).minus(this)
                : NumericIndicator.of(this).minus(signalLine);
    }

    /**
     * @param signalLineFactory 创建信号线指标的工厂。
     * @return 使用默认的信号周期、默认的符号以及自定义的信号线生成器来生成直方图
     * @since 0.22.3
     */
    public NumericIndicator getHistogram(BiFunction<Indicator<Num>, Integer, Indicator<Num>> signalLineFactory) {
        return getHistogram(defaultSignalBarCount, signalLineFactory, MACDHistogramMode.MACD_MINUS_SIGNAL);
    }

    /**
     * @param signalBarCount    信号线周期
     * @param signalLineFactory 创建信号线指标的工厂。
     * @return 使用自定义信号线生成器和默认极性进行直方图绘制。
     * @since 0.22.3
     */
    public NumericIndicator getHistogram(int signalBarCount,
            BiFunction<Indicator<Num>, Integer, Indicator<Num>> signalLineFactory) {
        return getHistogram(signalBarCount, signalLineFactory, MACDHistogramMode.MACD_MINUS_SIGNAL);
    }

    /**
     * @param signalBarCount    信号线周期
     * @param signalLineFactory 创建信号线指标的工厂。
     * @param histogramMode     直方图极性模式
     * @return 具有自定义信号线生成器和极性的直方图
     * @since 0.22.3
     */
    public NumericIndicator getHistogram(int signalBarCount,
            BiFunction<Indicator<Num>, Integer, Indicator<Num>> signalLineFactory, MACDHistogramMode histogramMode) {
        validateSignalBarCount(signalBarCount);
        validateHistogramMode(histogramMode);
        Indicator<Num> signalLine = getSignalLine(signalBarCount, signalLineFactory);
        return histogramMode == MACDHistogramMode.SIGNAL_MINUS_MACD ? NumericIndicator.of(signalLine).minus(this)
                : NumericIndicator.of(this).minus(signalLine);
    }

    /**
     * @return 此 MACD-V 线
     * @since 0.22.3
     */
    public VolatilityNormalizedMACDIndicator getMacdV() {
        return this;
    }

    /**
     * 使用默认的信号周期和默认的直方图极性，将 MACD、信号线和直方图值打包成一根 K 线索引。
     *
     * @param index K 线索引
     * @return 线值组合
     * @since 0.22.3
     */
    public MACDLineValues getLineValues(int index) {
        return getLineValues(index, defaultSignalBarCount, MACDHistogramMode.MACD_MINUS_SIGNAL);
    }

    /**
     * 使用默认的历史柱状极性，将 MACD、信号和直方图值合并为一根 K 线索引。
     *
     * @param index          K 线索引
     * @param signalBarCount 信号周期
     * @return 线值组合
     * @since 0.22.3
     */
    public MACDLineValues getLineValues(int index, int signalBarCount) {
        return getLineValues(index, signalBarCount, MACDHistogramMode.MACD_MINUS_SIGNAL);
    }

    /**
     * 将 MACD、信号和直方图值组合成一根 K 线索引。
     *
     * @param index          K 线索引
     * @param signalBarCount 信号周期
     * @param histogramMode  直方图极性
     * @return 线值组合
     * @since 0.22.3
     */
    public MACDLineValues getLineValues(int index, int signalBarCount, MACDHistogramMode histogramMode) {
        Num macd = getValue(index);
        Num signal = getSignalLine(signalBarCount).getValue(index);
        Num histogram = getHistogram(signalBarCount, histogramMode).getValue(index);
        return new MACDLineValues(macd, signal, histogram);
    }

    /**
     * 为具有自定义信号线工厂的 K 线索引，打包 MACD、信号和直方图值。
     *
     * @param index             K 线索引
     * @param signalBarCount    信号周期
     * @param signalLineFactory 信号线工厂
     * @param histogramMode     直方图极性
     * @return 线值组合
     * @since 0.22.3
     */
    public MACDLineValues getLineValues(int index, int signalBarCount,
            BiFunction<Indicator<Num>, Integer, Indicator<Num>> signalLineFactory, MACDHistogramMode histogramMode) {
        validateHistogramMode(histogramMode);
        Indicator<Num> signalLine = getSignalLine(signalBarCount, signalLineFactory);
        Num macd = getValue(index);
        Num signal = signalLine.getValue(index);
        Num histogram = histogramMode.compute(macd, signal);
        return new MACDLineValues(macd, signal, histogram);
    }

    /**
     * 使用默认的动量曲线对当前的 MACD-V 值进行分类。
     *
     * @param index K 线索引
     * @return {@code getValue(index)} 的动能状态
     * @since 0.22.3
     */
    public MACDVMomentumState getMomentumState(int index) {
        return getMomentumState(index, MACDVMomentumProfile.defaultProfile());
    }

    /**
     * 使用自定义的动量曲线对当前的 MACD-V 值进行分类处理。
     *
     * @param index           K 线索引
     * @param momentumProfile 动量曲线
     * @return {@code getValue(index)} 的动能状态
     * @since 0.22.3
     */
    public MACDVMomentumState getMomentumState(int index, MACDVMomentumProfile momentumProfile) {
        Num value = getValue(index);
        if (index < getCountOfUnstableBars()) {
            return MACDVMomentumState.UNDEFINED;
        }
        return MACDVMomentumState.fromMacdV(value, momentumProfile);
    }

    /**
     * @return 使用默认配置文件的动量状态指标
     * @since 0.22.3
     */
    public MACDVMomentumStateIndicator getMomentumStateIndicator() {
        return new MACDVMomentumStateIndicator(this);
    }

    /**
     * @param momentumProfile 动量曲线
     * @return 使用自定义配置的自然对数动量状态指标
     * @since 0.22.3
     */
    public MACDVMomentumStateIndicator getMomentumStateIndicator(MACDVMomentumProfile momentumProfile) {
        return new MACDVMomentumStateIndicator(this, momentumProfile);
    }

    /**
     * @return 当 MACD-V 交叉超过默认信号线时，满足该规则。
     * @since 0.22.3
     */
    public Rule crossedUpSignal() {
        return crossedUpSignal(defaultSignalBarCount);
    }

    /**
     * @param signalBarCount 信号周期
     * @return 当 MACD-V 穿越信号线时，满足的规则
     * @since 0.22.3
     */
    public Rule crossedUpSignal(int signalBarCount) {
        return new CrossedUpIndicatorRule(this, getSignalLine(signalBarCount));
    }

    /**
     * @param signalBarCount    信号周期
     * @param signalLineFactory 信号线工厂
     * @return 当 MACD-V 交叉超过自定义信号线时满足的规则
     * @since 0.22.3
     */
    public Rule crossedUpSignal(int signalBarCount,
            BiFunction<Indicator<Num>, Integer, Indicator<Num>> signalLineFactory) {
        return new CrossedUpIndicatorRule(this, getSignalLine(signalBarCount, signalLineFactory));
    }

    /**
     * @return 当 MACD-V 交叉低于默认信号线时，满足该规则。
     * @since 0.22.3
     */
    public Rule crossedDownSignal() {
        return crossedDownSignal(defaultSignalBarCount);
    }

    /**
     * @param signalBarCount 信号周期
     * @return 当 MACD-V 穿越信号线下方时，满足的规则
     * @since 0.22.3
     */
    public Rule crossedDownSignal(int signalBarCount) {
        return new CrossedDownIndicatorRule(this, getSignalLine(signalBarCount));
    }

    /**
     * @param signalBarCount    信号周期
     * @param signalLineFactory 信号线工厂
     * @return 当 MACD-V 交叉低于自定义信号线时满足的规则
     * @since 0.22.3
     */
    public Rule crossedDownSignal(int signalBarCount,
            BiFunction<Indicator<Num>, Integer, Indicator<Num>> signalLineFactory) {
        return new CrossedDownIndicatorRule(this, getSignalLine(signalBarCount, signalLineFactory));
    }

    /**
     * @param expectedState 预期的动量状态
     * @return 当默认配置模型的动量状态与预期状态相匹配时满足的规则
     * @since 0.22.3
     */
    public Rule inMomentumState(MACDVMomentumState expectedState) {
        return inMomentumState(MACDVMomentumProfile.defaultProfile(), expectedState);
    }

    /**
     * @param momentumProfile 动量曲线
     * @param expectedState   预期的动量状态
     * @return 当动量状态与预期状态一致时满足的规则。
     * @since 0.22.3
     */
    public Rule inMomentumState(MACDVMomentumProfile momentumProfile, MACDVMomentumState expectedState) {
        return new MomentumStateRule(getMomentumStateIndicator(momentumProfile), expectedState);
    }

    @Override
    protected Num calculate(int index) {
        Num fastValue = fastEma.getValue(index);
        Num slowValue = slowEma.getValue(index);
        Num atrValue = averageTrueRange.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return NaN.NaN;
        }

        if (Num.isNaNOrNull(fastValue) || Num.isNaNOrNull(slowValue) || Num.isNaNOrNull(atrValue)) {
            return NaN.NaN;
        }

        Num spread = fastValue.minus(slowValue);
        if (Num.isNaNOrNull(spread)) {
            return NaN.NaN;
        }
        if (atrValue.isZero()) {
            return spread.isZero() ? getBarSeries().numFactory().zero() : NaN.NaN;
        }

        Num macdV = spread.dividedBy(atrValue).multipliedBy(scaleFactor);
        return Num.isNaNOrNull(macdV) ? NaN.NaN : macdV;
    }

    /**
     * 保留由 EMA 和 ATR 分支所消耗的历史状态。
     *
     * @return {@code true}
     * @since 0.27.1
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    @Override
    public int getCountOfUnstableBars() {
        int emaUnstableBars = Math.max(fastEma.getCountOfUnstableBars(), slowEma.getCountOfUnstableBars());
        int spreadUnstableBars = priceIndicator.getCountOfUnstableBars() + emaUnstableBars;
        return Math.max(spreadUnstableBars, averageTrueRange.getCountOfUnstableBars());
    }

}
