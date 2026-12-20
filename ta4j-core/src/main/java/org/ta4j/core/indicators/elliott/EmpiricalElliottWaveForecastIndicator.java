/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.indicators.forecast.projection.Forecast;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 根据可获得的因果相关数据和经验观察，预测下一个日内艾略特趋势的上升阶段。
 *
 * <p>
 * 内置的管道使用确定的艾略特阶段追踪器来标记之前的 K 线，然后需要在相同阶段的看涨情景下，才能确认每个标记的可靠性。
 * 这避免了将场景集的完整性偏好基础排名视为历史阶段。 该指标随后将当前 K 线的 ATR
 * 标准化的一分钟、三分钟和五分钟收益率值、范围以及相对成交量，与之前的特性观察结果以及每次观察后的一分钟数据进行比较。
 * 最近的合格观测数据构成了一个经验性的下一阶段分布，以及一个标准的 {@link Forecast} 摘要，其中包含了波数的信息。
 * 在决策索引或之后的标签永远不会进入训练集。
 *
 * <p>
 * 在历史窗口中包含配置的最小数量的看涨趋势观察结果之前，不会发出任何预测。这意味着之前观察到的波浪结构缺失被视为非信号，而不是低置信度的综合计数。默认目标是针对一分钟和五分钟的序列，并使用以
 * ATR 为比例缩放的 {@link ElliottDegree#SUB_MINUETTE} 波动。
 *
 * @since 0.23.1
 */
public final class EmpiricalElliottWaveForecastIndicator
        extends CachedIndicator<EmpiricalElliottWaveForecastIndicator.WaveForecast> {

    private static final int ATR_BAR_COUNT = 14;
    private static final int FEATURE_LOOKBACK = 20;
    private static final int FORECAST_HORIZON = 1;

    private final Indicator<ElliottScenarioSet> scenarioIndicator;
    private final Indicator<ElliottPhase> phaseIndicator;
    private final ATRIndicator atr;
    private final Settings settings;

    /**
     * 使用默认设置构建日内预测。
     *
     * @param series 一分钟或五分钟的 K 线序列
     * @since 0.23.1
     */
    public EmpiricalElliottWaveForecastIndicator(final BarSeries series) {
        this(series, Settings.intradayDefaults());
    }

    /**
     * 使用自定义经验窗口构建日内预测
     *
     * @param series   一分钟或五分钟的 K 线序列
     * @param settings 经验性匹配设置
     * @since 0.23.1
     */
    public EmpiricalElliottWaveForecastIndicator(final BarSeries series, final Settings settings) {
        this(series, builtInSources(series, Objects.requireNonNull(settings, "settings").degree()), settings);
    }

    private EmpiricalElliottWaveForecastIndicator(final BarSeries series, final BuiltInSources sources,
            final Settings settings) {
        this(series, sources.scenarioIndicator(), sources.phaseIndicator(), settings);
    }

    /**
     * 从提供的场景源构建预测。当应用程序已经拥有场景管道或需要一个受控的历史标签源时，这种重载非常有用。提供的场景源使用其基础场景的阶段作为标签，因为它们不提供相应的确定性阶段跟踪器。
     *
     * @param series            支撑 K 线序列
     * @param scenarioIndicator 因果历史情景来源
     * @param settings          经验性匹配设置
     * @since 0.23.1
     */
    public EmpiricalElliottWaveForecastIndicator(final BarSeries series,
            final Indicator<ElliottScenarioSet> scenarioIndicator, final Settings settings) {
        this(series, scenarioIndicator, null, settings);
    }

    private EmpiricalElliottWaveForecastIndicator(final BarSeries series,
            final Indicator<ElliottScenarioSet> scenarioIndicator, final Indicator<ElliottPhase> phaseIndicator,
            final Settings settings) {
        this(series, scenarioIndicator, phaseIndicator, settings,
                new ATRIndicator(Objects.requireNonNull(series, "series"), ATR_BAR_COUNT));
    }

    private EmpiricalElliottWaveForecastIndicator(final BarSeries series,
            final Indicator<ElliottScenarioSet> scenarioIndicator, final Indicator<ElliottPhase> phaseIndicator,
            final Settings settings, final ATRIndicator averageTrueRange) {
        super(series, sources(scenarioIndicator, phaseIndicator, averageTrueRange));
        this.scenarioIndicator = Objects.requireNonNull(scenarioIndicator, "scenarioIndicator");
        if (!IndicatorUtils.isSameSeries(series, scenarioIndicator.getBarSeries())) {
            throw new IllegalArgumentException("scenarioIndicator must use the same BarSeries instance");
        }
        if (phaseIndicator != null && !IndicatorUtils.isSameSeries(series, phaseIndicator.getBarSeries())) {
            throw new IllegalArgumentException("phaseIndicator must use the same BarSeries instance");
        }
        this.phaseIndicator = phaseIndicator;
        this.settings = Objects.requireNonNull(settings, "settings");
        this.atr = averageTrueRange;
    }

    private static Indicator<?>[] sources(final Indicator<ElliottScenarioSet> scenarioIndicator,
            final Indicator<ElliottPhase> phaseIndicator, final ATRIndicator averageTrueRange) {
        Indicator<?> scenarios = Objects.requireNonNull(scenarioIndicator, "scenarioIndicator");
        if (phaseIndicator == null) {
            return new Indicator<?>[] { scenarios, averageTrueRange };
        }
        return new Indicator<?>[] { scenarios, phaseIndicator, averageTrueRange };
    }

    /**
     * 经验性训练数据来源于保留的窗口期，因此头部进展会改变每个缓存预测后的有效历史记录。
     *
     * @return {@code true}
     */
    @Override
    protected boolean requiresFullCacheInvalidationAfterHeadAdvance() {
        return true;
    }

    private static BuiltInSources builtInSources(final BarSeries series, final ElliottDegree degree) {
        ElliottSwingIndicator swings = ElliottSwingIndicator.zigZag(Objects.requireNonNull(series, "series"), degree);
        return new BuiltInSources(new ElliottScenarioIndicator(swings), new ElliottPhaseIndicator(swings));
    }

    @Override
    protected WaveForecast calculate(final int index) {
        if (index < getCountOfUnstableBars()) {
            return WaveForecast.unstable(index);
        }
        FeatureVector current = features(index);
        if (current == null) {
            return WaveForecast.unstable(index);
        }

        int firstCandidate = Math.max(getBarSeries().getBeginIndex() + FEATURE_LOOKBACK,
                index - settings.trainingLookbackBars());
        List<Analog> analogs = new ArrayList<>();
        for (int candidateIndex = firstCandidate; candidateIndex < index - FORECAST_HORIZON; candidateIndex++) {
            int labelIndex = candidateIndex + FORECAST_HORIZON;
            ElliottScenarioSet scenarioSet = scenarioIndicator.getValue(labelIndex);
            ElliottPhase phase = phaseIndicator == null
                    ? scenarioSet.base().map(ElliottScenario::currentPhase).orElse(ElliottPhase.NONE)
                    : phaseIndicator.getValue(labelIndex);
            ElliottScenario scenario = phaseIndicator == null ? scenarioSet.base().orElse(null)
                    : scenarioSet.byPhase(phase).base().orElse(null);
            if (!qualifies(scenario)) {
                continue;
            }
            if (!phase.isImpulse()) {
                continue;
            }
            FeatureVector candidate = features(candidateIndex);
            if (candidate == null) {
                continue;
            }
            double distance = current.distance(candidate);
            if (distance <= settings.maximumAnalogDistance()) {
                analogs.add(new Analog(distance, phase));
            }
        }
        analogs.sort(Comparator.comparingDouble(Analog::distance));
        if (analogs.size() > settings.neighborCount()) {
            analogs = new ArrayList<>(analogs.subList(0, settings.neighborCount()));
        }
        if (analogs.size() < settings.minimumSamples()) {
            return WaveForecast.unstable(index);
        }
        return summarize(index, analogs);
    }

    private boolean qualifies(final ElliottScenario scenario) {
        return scenario != null && scenario.type().isImpulse() && scenario.hasKnownDirection() && scenario.isBullish()
                && scenario.currentPhase().isImpulse() && scenario.confidenceScore()
                        .isGreaterThanOrEqual(getBarSeries().numFactory().numOf(settings.minimumScenarioConfidence()));
    }

    private WaveForecast summarize(final int index, final List<Analog> analogs) {
        NumFactory numFactory = getBarSeries().numFactory();
        EnumMap<ElliottPhase, Integer> counts = new EnumMap<>(ElliottPhase.class);
        List<Num> waveNumbers = new ArrayList<>(analogs.size());
        for (Analog analog : analogs) {
            counts.merge(analog.phase(), 1, Integer::sum);
            waveNumbers.add(numFactory.numOf(analog.phase().impulseIndex()));
        }

        EnumMap<ElliottPhase, Num> probabilities = new EnumMap<>(ElliottPhase.class);
        ElliottPhase mostLikely = ElliottPhase.NONE;
        int highestCount = 0;
        for (ElliottPhase phase : List.of(ElliottPhase.WAVE1, ElliottPhase.WAVE2, ElliottPhase.WAVE3,
                ElliottPhase.WAVE4, ElliottPhase.WAVE5)) {
            int count = counts.getOrDefault(phase, 0);
            probabilities.put(phase, numFactory.numOf(count).dividedBy(numFactory.numOf(analogs.size())));
            if (count > highestCount) {
                mostLikely = phase;
                highestCount = count;
            }
        }
        Forecast waveNumberForecast = Forecast.ofSamples(index, FORECAST_HORIZON, waveNumbers);
        return new WaveForecast(waveNumberForecast, probabilities, mostLikely,
                probabilities.getOrDefault(mostLikely, numFactory.zero()));
    }

    private FeatureVector features(final int index) {
        int beginIndex = getBarSeries().getBeginIndex();
        if (index - 5 < beginIndex || index < atr.getCountOfUnstableBars()) {
            return null;
        }
        Num atrValue = atr.getValue(index);
        if (Num.isNaNOrNull(atrValue) || atrValue.isZero()) {
            return null;
        }
        Bar bar = getBarSeries().getBar(index);
        double atrAmount = atrValue.doubleValue();
        double range = bar.getHighPrice().minus(bar.getLowPrice()).doubleValue() / atrAmount;
        double volumeTotal = 0.0d;
        int volumeCount = 0;
        for (int i = Math.max(beginIndex, index - FEATURE_LOOKBACK); i < index; i++) {
            volumeTotal += getBarSeries().getBar(i).getVolume().doubleValue();
            volumeCount++;
        }
        double averageVolume = volumeCount == 0 ? 0.0d : volumeTotal / volumeCount;
        double volumeRatio = averageVolume > 0.0d ? bar.getVolume().doubleValue() / averageVolume : 1.0d;
        return new FeatureVector(returnInAtr(index, 1, atrAmount), returnInAtr(index, 3, atrAmount),
                returnInAtr(index, 5, atrAmount), range, volumeRatio);
    }

    private double returnInAtr(final int index, final int bars, final double atrAmount) {
        Num current = getBarSeries().getBar(index).getClosePrice();
        Num previous = getBarSeries().getBar(index - bars).getClosePrice();
        return current.minus(previous).doubleValue() / atrAmount;
    }

    @Override
    public int getCountOfUnstableBars() {
        int structuralUnstableBars = scenarioIndicator.getCountOfUnstableBars();
        if (phaseIndicator != null) {
            structuralUnstableBars = Math.max(structuralUnstableBars, phaseIndicator.getCountOfUnstableBars());
        }
        return Math.max(atr.getCountOfUnstableBars(), structuralUnstableBars) + FEATURE_LOOKBACK
                + settings.minimumSamples();
    }

    /**
     * 因果经验阶段匹配的配置
     *
     * @param degree                    使用 Elliott 度来标记历史 K 线
     * @param trainingLookbackBars      最大历史训练窗口
     * @param neighborCount             最近相似案例的最大数量
     * @param minimumSamples            预测所需的最小类似项
     * @param maximumAnalogDistance     最大欧几里得特征距离
     * @param minimumScenarioConfidence 最小历史情景置信度
     * @since 0.23.1
     */
    public record Settings(ElliottDegree degree, int trainingLookbackBars, int neighborCount, int minimumSamples,
            double maximumAnalogDistance, double minimumScenarioConfidence) {

        public Settings {
            Objects.requireNonNull(degree, "degree");
            if (trainingLookbackBars <= 0) {
                throw new IllegalArgumentException("trainingLookbackBars must be > 0");
            }
            if (neighborCount <= 0) {
                throw new IllegalArgumentException("neighborCount must be > 0");
            }
            if (minimumSamples <= 0 || minimumSamples > neighborCount) {
                throw new IllegalArgumentException("minimumSamples must be in [1, neighborCount]");
            }
            if (trainingLookbackBars < minimumSamples) {
                throw new IllegalArgumentException("trainingLookbackBars must be >= minimumSamples");
            }
            if (!Double.isFinite(maximumAnalogDistance) || maximumAnalogDistance <= 0.0d) {
                throw new IllegalArgumentException("maximumAnalogDistance must be finite and > 0");
            }
            if (!Double.isFinite(minimumScenarioConfidence) || minimumScenarioConfidence < 0.0d
                    || minimumScenarioConfidence > 1.0d) {
                throw new IllegalArgumentException("minimumScenarioConfidence must be in [0, 1]");
            }
        }

        /**
         * 该结果适用于一分钟或五分钟的加密货币 K 线分析。
         *
         * @return 日内实证设置
         * @since 0.23.1
         */
        public static Settings intradayDefaults() {
            return new Settings(ElliottDegree.SUB_MINUETTE, 2_880, 48, 12, 5.0d, 0.20d);
        }
    }

    /**
     * 基于一个决策条目的经验性艾略特阶段预测。
     *
     * <p>
     * 稳定的实例需要具有标准化的冲动-相位分布，其模态入口与 {@code mostLikelyPhase} 和 {@code probability}
     * 相匹配。加权波数也必须与 {@link Forecast#mean()} 相匹配。不稳定的实例则没有相位分布。
     *
     * @param waveNumberForecast 采样到的脉冲波数量的数值摘要
     * @param phaseProbabilities 每个上涨阶段的经验概率
     * @param mostLikelyPhase    模态冲动阶段
     * @param probability        模态阶段的概率
     * @since 0.23.1
     */
    public record WaveForecast(Forecast waveNumberForecast, Map<ElliottPhase, Num> phaseProbabilities,
            ElliottPhase mostLikelyPhase, Num probability) {

        public WaveForecast {
            Objects.requireNonNull(waveNumberForecast, "waveNumberForecast");
            phaseProbabilities = Map.copyOf(Objects.requireNonNull(phaseProbabilities, "phaseProbabilities"));
            Objects.requireNonNull(mostLikelyPhase, "mostLikelyPhase");
            Objects.requireNonNull(probability, "probability");
            if (!waveNumberForecast.isStable()) {
                if (!phaseProbabilities.isEmpty() || mostLikelyPhase != ElliottPhase.NONE
                        || !Num.isNaNOrNull(probability)) {
                    throw new IllegalArgumentException(
                            "an unstable wave forecast must have no phase probabilities or most likely phase");
                }
            } else {
                if (!mostLikelyPhase.isImpulse()) {
                    throw new IllegalArgumentException(
                            "mostLikelyPhase must be an impulse phase for a stable forecast");
                }
                Num modalProbability = phaseProbabilities.get(mostLikelyPhase);
                if (!Num.isFinite(modalProbability)) {
                    throw new IllegalArgumentException("mostLikelyPhase must have a finite probability");
                }
                NumFactory numFactory = waveNumberForecast.mean().getNumFactory();
                Num probabilityMass = numFactory.zero();
                Num expectedWaveNumber = numFactory.zero();
                for (Map.Entry<ElliottPhase, Num> entry : phaseProbabilities.entrySet()) {
                    if (!entry.getKey().isImpulse()) {
                        throw new IllegalArgumentException("phaseProbabilities must contain impulse phases only");
                    }
                    Num candidateProbability = entry.getValue();
                    if (!Num.isFinite(candidateProbability) || candidateProbability.isNegative()
                            || candidateProbability.isGreaterThan(candidateProbability.getNumFactory().one())) {
                        throw new IllegalArgumentException("phase probabilities must be finite and in [0, 1]");
                    }
                    if (!numFactory.produces(candidateProbability)) {
                        throw new IllegalArgumentException("phase probabilities must use the forecast NumFactory");
                    }
                    probabilityMass = probabilityMass.plus(candidateProbability);
                    expectedWaveNumber = expectedWaveNumber
                            .plus(candidateProbability.multipliedBy(numFactory.numOf(entry.getKey().impulseIndex())));
                    if (candidateProbability.isGreaterThan(modalProbability)) {
                        throw new IllegalArgumentException("mostLikelyPhase must identify a modal phase");
                    }
                }
                if (!Num.isFinite(probability) || probability.compareTo(modalProbability) != 0) {
                    throw new IllegalArgumentException("probability must match the mostLikelyPhase probability");
                }
                Num tolerance = numFactory.numOf(1.0e-9d);
                if (probabilityMass.minus(numFactory.one()).abs().isGreaterThan(tolerance)) {
                    throw new IllegalArgumentException("phase probabilities must sum to 1");
                }
                if (expectedWaveNumber.minus(waveNumberForecast.mean()).abs().isGreaterThan(tolerance)) {
                    throw new IllegalArgumentException("phase probabilities must match the numeric forecast mean");
                }
            }
        }

        /**
         * 当不存在符合条件的实证结构时，返回不稳定的预测结果。
         *
         * @param index 决策索引
         * @return 不稳定预测
         * @since 0.23.1
         */
        public static WaveForecast unstable(final int index) {
            return new WaveForecast(Forecast.unstable(index, FORECAST_HORIZON), Map.of(), ElliottPhase.NONE,
                    org.ta4j.core.num.NaN.NaN);
        }

        /**
         * 返回某一阶段的经验概率。
         *
         * @param phase 脉冲阶段
         * @return 概率，或在没有且稳定的情况下预测数值为零
         * @since 0.23.1
         */
        public Num probability(final ElliottPhase phase) {
            Objects.requireNonNull(phase, "phase");
            Num value = phaseProbabilities.get(phase);
            if (value != null || !waveNumberForecast.isStable()) {
                return value == null ? org.ta4j.core.num.NaN.NaN : value;
            }
            return waveNumberForecast.mean().getNumFactory().zero();
        }

        /**
         * @return 是否有足够的合格历史结构来支持该预测
         * @since 0.23.1
         */
        public boolean isStable() {
            return waveNumberForecast.isStable();
        }
    }

    private record Analog(double distance, ElliottPhase phase) {
    }

    private record BuiltInSources(Indicator<ElliottScenarioSet> scenarioIndicator,
            Indicator<ElliottPhase> phaseIndicator) {
    }

    private record FeatureVector(double oneBarReturn, double threeBarReturn, double fiveBarReturn, double range,
            double volumeRatio) {

        double distance(final FeatureVector other) {
            double one = oneBarReturn - other.oneBarReturn;
            double three = threeBarReturn - other.threeBarReturn;
            double five = fiveBarReturn - other.fiveBarReturn;
            double barRange = range - other.range;
            double volume = volumeRatio - other.volumeRatio;
            return Math.sqrt(one * one + three * three + five * five + barRange * barRange + volume * volume);
        }
    }
}
