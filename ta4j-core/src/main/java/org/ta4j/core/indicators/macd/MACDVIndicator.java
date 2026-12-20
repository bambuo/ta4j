/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.macd;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.Objects;
import java.util.function.BiFunction;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.Rule;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.averages.VWMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.rules.CrossedDownIndicatorRule;
import org.ta4j.core.rules.CrossedUpIndicatorRule;
import org.ta4j.core.rules.MomentumStateRule;

/**
 * 移动平均收敛发散量（MACD-V）指标。
 *
 * <p>
 * 该实现是一种基于成交量/ATR 权重的 MACD 变体。它计算短线和长线的变权 EMA（VWEMA），其中每个权重为
 * {@code volume / ATR(period)}，并返回两者的差值。
 *
 * <p>
 * 与将 EMA 价差除以 ATR 的波动率标准化 MACD-V 公式不同，该指标仅在权重项中使用 ATR。
 *
 * @see <a href=
 *      "https://chartschool.stockcharts.com/table-of-contents/technical-indicators-and-overlays/technical-indicators/macd-v">
 *      https://chartschool.stockcharts.com/table-of-contents/technical-indicators-and-overlays/technical-indicators/macd-v
 *      </a>
 * @since 0.19
 */
public class MACDVIndicator extends CachedIndicator<Num> {

    private static final int DEFAULT_SHORT_BAR_COUNT = 12;
    private static final int DEFAULT_LONG_BAR_COUNT = 26;
    private static final int DEFAULT_SIGNAL_BAR_COUNT = 9;

    private final Indicator<Num> priceIndicator;
    private final int shortBarCount;
    private final int longBarCount;
    private final int defaultSignalBarCount;

    private final transient VWMAIndicator shortTermVwema;
    private final transient VWMAIndicator longTermVwema;
    private final transient ATRIndicator shortAtrIndicator;
    private final transient ATRIndicator longAtrIndicator;

    /**
     * 使用以下默认参数构造指标：
     *
     * <ul>
     * <li>{@code shortBarCount} = 12
     * <li>{@code longBarCount} = 26
     * <li>{@code signalBarCount} = 9
     * </ul>
     *
     * @param series K 线序列 {@link BarSeries}
     * @since 0.19
     */
    public MACDVIndicator(BarSeries series) {
        this(validateSeriesConfig(series, DEFAULT_SHORT_BAR_COUNT, DEFAULT_LONG_BAR_COUNT, DEFAULT_SIGNAL_BAR_COUNT));
    }

    /**
     * 使用以下默认参数构造指标：
     *
     * <ul>
     * <li>{@code shortBarCount} = 12
     * <li>{@code longBarCount} = 26
     * <li>{@code signalBarCount} = 9
     * </ul>
     *
     * @param priceIndicator 基于价格的 {@link Indicator}
     * @since 0.19
     */
    public MACDVIndicator(Indicator<Num> priceIndicator) {
        this(validateConfig(priceIndicator, DEFAULT_SHORT_BAR_COUNT, DEFAULT_LONG_BAR_COUNT, DEFAULT_SIGNAL_BAR_COUNT));
    }

    /**
     * 构造方法。
     *
     * @param series        K 线序列 {@link BarSeries}
     * @param shortBarCount 短期计算周期（通常为 12）
     * @param longBarCount  长期计算周期（通常为 26）
     * @since 0.19
     */
    public MACDVIndicator(BarSeries series, int shortBarCount, int longBarCount) {
        this(validateSeriesConfig(series, shortBarCount, longBarCount, DEFAULT_SIGNAL_BAR_COUNT));
    }

    /**
     * 构造方法。
     *
     * @param series         K 线序列 {@link BarSeries}
     * @param shortBarCount  短期计算周期（通常为 12）
     * @param longBarCount   长期计算周期（通常为 26）
     * @param signalBarCount 默认的信号时间周期（通常为 9）
     * @since 0.22.3
     */
    public MACDVIndicator(BarSeries series, int shortBarCount, int longBarCount, int signalBarCount) {
        this(validateSeriesConfig(series, shortBarCount, longBarCount, signalBarCount));
    }

    /**
     * 构造方法。
     *
     * @param priceIndicator 基于价格的 {@link Indicator}
     * @param shortBarCount  短期计算周期（通常为 12）
     * @param longBarCount   长期计算周期（通常为 26）
     * @since 0.19
     */
    public MACDVIndicator(Indicator<Num> priceIndicator, int shortBarCount, int longBarCount) {
        this(validateConfig(priceIndicator, shortBarCount, longBarCount, DEFAULT_SIGNAL_BAR_COUNT));
    }

    /**
     * 构造方法。
     *
     * @param priceIndicator 基于价格的 {@link Indicator}
     * @param shortBarCount  短期计算周期（通常为 12）
     * @param longBarCount   长期计算周期（通常为 26）
     * @param signalBarCount 默认的信号时间周期（通常为 9）
     * @since 0.22.3
     */
    public MACDVIndicator(Indicator<Num> priceIndicator, int shortBarCount, int longBarCount, int signalBarCount) {
        this(validateConfig(priceIndicator, shortBarCount, longBarCount, signalBarCount));
    }

    private MACDVIndicator(ValidatedConfig config) {
        BarSeries series = config.priceIndicator().getBarSeries();
        VolumeIndicator volume = new VolumeIndicator(series);
        ATRIndicator shortAtr = new ATRIndicator(series, config.shortBarCount());
        ATRIndicator longAtr = config.shortBarCount() == config.longBarCount() ? shortAtr
                : new ATRIndicator(series, config.longBarCount());
        Indicator<Num> shortWeights = NumericIndicator.of(volume).dividedBy(shortAtr);
        Indicator<Num> longWeights = shortAtr == longAtr ? shortWeights
                : NumericIndicator.of(volume).dividedBy(longAtr);
        VWMAIndicator shortAverage = new VWMAIndicator(config.priceIndicator(), shortWeights, config.shortBarCount(),
                EMAIndicator::new);
        VWMAIndicator longAverage = new VWMAIndicator(config.priceIndicator(), longWeights, config.longBarCount(),
                EMAIndicator::new);
        super(shortAtr, longAtr, shortAverage, longAverage);
        this.priceIndicator = config.priceIndicator();
        this.shortBarCount = config.shortBarCount();
        this.longBarCount = config.longBarCount();
        this.defaultSignalBarCount = config.signalBarCount();
        this.shortAtrIndicator = shortAtr;
        this.longAtrIndicator = longAtr;
        this.shortTermVwema = shortAverage;
        this.longTermVwema = longAverage;
    }

    private static void validateBarCounts(int shortBarCount, int longBarCount) {
        if (shortBarCount < 1) {
            throw new IllegalArgumentException("Short term period count must be greater than 0");
        }
        if (longBarCount < 1) {
            throw new IllegalArgumentException("Long term period count must be greater than 0");
        }
        if (shortBarCount > longBarCount) {
            throw new IllegalArgumentException("Long term period count must be greater than short term period count");
        }
    }

    private static void validateSignalBarCount(int signalBarCount) {
        if (signalBarCount < 1) {
            throw new IllegalArgumentException("Signal bar count must be greater than 0");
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
     * @return 该指标配置的短周期
     * @since 0.22.3
     */
    public int getShortBarCount() {
        return shortBarCount;
    }

    /**
     * @return 为该指标配置的长周期
     * @since 0.22.3
     */
    public int getLongBarCount() {
        return longBarCount;
    }

    /**
     * @return 为该指标配置的默认信号周期。
     * @since 0.22.3
     */
    public int getDefaultSignalBarCount() {
        return defaultSignalBarCount;
    }

    private static ValidatedConfig validateConfig(Indicator<Num> priceIndicator, int shortBarCount, int longBarCount,
            int signalBarCount) {
        Indicator<Num> validatedPriceIndicator = Objects.requireNonNull(priceIndicator, "priceIndicator");
        validateBarCounts(shortBarCount, longBarCount);
        validateSignalBarCount(signalBarCount);
        return new ValidatedConfig(validatedPriceIndicator, shortBarCount, longBarCount, signalBarCount);
    }

    private static ValidatedConfig validateSeriesConfig(BarSeries series, int shortBarCount, int longBarCount,
            int signalBarCount) {
        return validateConfig(new ClosePriceIndicator(series), shortBarCount, longBarCount, signalBarCount);
    }

    private record ValidatedConfig(Indicator<Num> priceIndicator, int shortBarCount, int longBarCount,
            int signalBarCount) {
    }

    /**
     * @return 短期加权 EMA 指标
     * @since 0.19
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "Existing API deliberately returns the shared VWMA helper; a copy would change its identity and consumed history.")
    public VWMAIndicator getShortTermVolumeWeightedEma() {
        return shortTermVwema;
    }

    /**
     * @return 长期成交量加权 EMA 指标
     * @since 0.19
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "Existing API deliberately returns the shared VWMA helper; a copy would change its identity and consumed history.")
    public VWMAIndicator getLongTermVolumeWeightedEma() {
        return longTermVwema;
    }

    /**
     * @return 短期 ATR 指标被加权链所使用
     * @since 0.22.3
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "Deliberate public accessor for a shared sub-indicator. Indicators are "
            + "effectively immutable after construction; the reference is shared, not mutated.")
    public ATRIndicator getShortAtrIndicator() {
        return shortAtrIndicator;
    }

    /**
     * @return 加权链中使用的长期 ATR 指标。
     * @since 0.22.3
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "Deliberate public accessor for a shared sub-indicator. Indicators are "
            + "effectively immutable after construction; the reference is shared, not mutated.")
    public ATRIndicator getLongAtrIndicator() {
        return longAtrIndicator;
    }

    /**
     * @return 使用配置的默认信号周期，为这个 MACD-V 指标绘制信号线。
     * @since 0.22.3
     */
    public EMAIndicator getSignalLine() {
        return getSignalLine(defaultSignalBarCount);
    }

    /**
     * @param signalBarCount 信号周期
     * @return 此 MACD-V 指标的信号线
     * @since 0.19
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
     * @param signalBarCount    信号周期
     * @param signalLineFactory 信号线工厂
     * @return 使用自定义工厂配置的信号线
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
        if (!Objects.equals(signalLine.getBarSeries(), getBarSeries())) {
            throw new IllegalArgumentException("Signal line must share the same bar series");
        }
        return signalLine;
    }

    /**
     * @return 使用默认的信号周期和默认极性（{@link MACDHistogramMode#MACD_MINUS_SIGNAL}）进行直方图处理。
     * @since 0.22.3
     */
    public NumericIndicator getHistogram() {
        return getHistogram(defaultSignalBarCount, MACDHistogramMode.MACD_MINUS_SIGNAL);
    }

    /**
     * @param signalBarCount 信号周期
     * @return 使用默认极性生成直方图（{@link MACDHistogramMode#MACD_MINUS_SIGNAL}）
     * @since 0.19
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
     * @param signalBarCount 信号周期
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
     * @param signalLineFactory 信号线工厂
     * @return 使用默认的信号周期、默认的符号以及自定义的信号线生成器来生成直方图
     * @since 0.22.3
     */
    public NumericIndicator getHistogram(BiFunction<Indicator<Num>, Integer, Indicator<Num>> signalLineFactory) {
        return getHistogram(defaultSignalBarCount, signalLineFactory, MACDHistogramMode.MACD_MINUS_SIGNAL);
    }

    /**
     * @param signalBarCount    信号周期
     * @param signalLineFactory 信号线工厂
     * @return 使用默认的极性及自定义信号线工厂来生成直方图。
     * @since 0.22.3
     */
    public NumericIndicator getHistogram(int signalBarCount,
            BiFunction<Indicator<Num>, Integer, Indicator<Num>> signalLineFactory) {
        return getHistogram(signalBarCount, signalLineFactory, MACDHistogramMode.MACD_MINUS_SIGNAL);
    }

    /**
     * @param signalBarCount    信号周期
     * @param signalLineFactory 信号线工厂
     * @param histogramMode     直方图极性模式
     * @return 使用自定义信号线生成器和极性的直方图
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
     * @return 这条 MACD 线。
     * @since 0.22.3
     */
    public MACDVIndicator getMacd() {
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
     * 使用默认的阈值对当前值进行动量状态分析。
     *
     * @param index K 线索引
     * @return 动量状态
     * @since 0.22.3
     */
    public MACDVMomentumState getMomentumState(int index) {
        return getMomentumState(index, MACDVMomentumProfile.defaultProfile());
    }

    /**
     * 使用自定义的动量曲线对当前价值进行分类。
     *
     * @param index           K 线索引
     * @param momentumProfile 动量曲线
     * @return 动量状态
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
     * @return 使用默认配置的情绪状态指标
     * @since 0.22.3
     */
    public MACDVMomentumStateIndicator getMomentumStateIndicator() {
        return new MACDVMomentumStateIndicator(this);
    }

    /**
     * @param momentumProfile 动量曲线
     * @return 使用自定义轮廓的动量状态指标
     * @since 0.22.3
     */
    public MACDVMomentumStateIndicator getMomentumStateIndicator(MACDVMomentumProfile momentumProfile) {
        return new MACDVMomentumStateIndicator(this, momentumProfile);
    }

    /**
     * @return 当 MACD 超过默认信号线时，满足的规则。
     * @since 0.22.3
     */
    public Rule crossedUpSignal() {
        return crossedUpSignal(defaultSignalBarCount);
    }

    /**
     * @param signalBarCount 信号周期
     * @return 当 MACD 超过信号线时满足的规则
     * @since 0.22.3
     */
    public Rule crossedUpSignal(int signalBarCount) {
        return new CrossedUpIndicatorRule(this, getSignalLine(signalBarCount));
    }

    /**
     * @param signalBarCount    信号周期
     * @param signalLineFactory 信号线工厂
     * @return 当 MACD 突破自定义信号线时满足的规则
     * @since 0.22.3
     */
    public Rule crossedUpSignal(int signalBarCount,
            BiFunction<Indicator<Num>, Integer, Indicator<Num>> signalLineFactory) {
        return new CrossedUpIndicatorRule(this, getSignalLine(signalBarCount, signalLineFactory));
    }

    /**
     * @return 当 MACD 低于默认信号线时，满足的规则。
     * @since 0.22.3
     */
    public Rule crossedDownSignal() {
        return crossedDownSignal(defaultSignalBarCount);
    }

    /**
     * @param signalBarCount 信号周期
     * @return 当 MACD 跌破信号线时，触发规则。
     * @since 0.22.3
     */
    public Rule crossedDownSignal(int signalBarCount) {
        return new CrossedDownIndicatorRule(this, getSignalLine(signalBarCount));
    }

    /**
     * @param signalBarCount    信号周期
     * @param signalLineFactory 信号线工厂
     * @return 当 MACD 跌破自定义信号线时触发规则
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
        shortAtrIndicator.getValue(index);
        if (longAtrIndicator != shortAtrIndicator) {
            longAtrIndicator.getValue(index);
        }
        Num shortValue = shortTermVwema.getValue(index);
        Num longValue = longTermVwema.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        if (Num.isNaNOrNull(shortValue) || Num.isNaNOrNull(longValue)) {
            return NaN.NaN;
        }
        Num macdValue = shortValue.minus(longValue);
        if (Num.isNaNOrNull(macdValue)) {
            return NaN.NaN;
        }
        return macdValue;
    }

    /**
     * 保留由 EMA 加权分支所消耗的历史状态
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
        return Math.max(shortTermVwema.getCountOfUnstableBars(), longTermVwema.getCountOfUnstableBars());
    }

}
