/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.projection;

import java.math.BigDecimal;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import org.ta4j.core.analysis.frequency.SampleSummary;
import org.ta4j.core.num.DoubleNum;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 在某一决策索引处捕捉到的不可变数值预测分布。
 *
 * <p>
 * 使用 {@link #ofSamples(int, int, List)}
 * 表示经验分布，{@link #builder(int, int, NumFactory, ForecastSupport)}
 * 表示模型生成的摘要。所有稳定值都属于一个 {@link NumFactory}，而 {@link #support()} 则明确区分了经验性与分析性来源。
 *
 * @since 0.22.9
 */
public final class Forecast {

    /** 基于样本的工厂所包含的默认分位数。 */
    public static final List<Double> DEFAULT_QUANTILE_PROBABILITIES = List.of(0.05, 0.25, 0.5, 0.75, 0.95);

    private final int decisionIndex;
    private final int horizon;
    private final ForecastSupport support;
    private final Num mean;
    private final Num median;
    private final Num standardDeviation;
    private final Map<Double, Num> quantiles;

    private Forecast(int decisionIndex, int horizon, ForecastSupport support, Num mean, Num median,
            Num standardDeviation, Map<Double, Num> quantiles) {
        validateMetadata(decisionIndex, horizon);
        this.decisionIndex = decisionIndex;
        this.horizon = horizon;
        this.support = Objects.requireNonNull(support, "support must not be null");
        this.mean = Objects.requireNonNull(mean, "mean must not be null");
        this.median = Objects.requireNonNull(median, "median must not be null");
        this.standardDeviation = Objects.requireNonNull(standardDeviation, "standardDeviation must not be null");
        this.quantiles = immutableQuantiles(quantiles);
    }

    /** @return 做出预测的决策索引 */
    public int decisionIndex() {
        return decisionIndex;
    }

    /** @return 以 K 线数量表示的预测期 */
    public int horizon() {
        return horizon;
    }

    /**
     * 返回来源分布。
     *
     * @return 不可用、经验性或分析性支持
     * @since 0.23.1
     */
    public ForecastSupport support() {
        return support;
    }

    /**
     * 提供与经验支持大小相关的兼容性访问器。
     *
     * @return 经验性表示值计数，或对于分析和无法获得的预测为 0
     * @since 0.23.1
     */
    public int sampleCount() {
        return support instanceof ForecastSupport.Empirical empirical ? empirical.count() : 0;
    }

    /** @return 该预测是否稳定且可用 */
    public boolean isStable() {
        return !(support instanceof ForecastSupport.Unavailable);
    }

    /**
     * @return 预测平均值
     * @since 0.23.1
     */
    public Num mean() {
        return mean;
    }

    /**
     * @return 预测中位数
     * @since 0.23.1
     */
    public Num median() {
        return median;
    }

    /**
     * @return 总体标准差
     * @since 0.23.1
     */
    public Num standardDeviation() {
        return standardDeviation;
    }

    /**
     * @return 不可变的概率-比例映射。
     * @since 0.23.1
     */
    public Map<Double, Num> quantiles() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(quantiles));
    }

    /** @return {@link #decisionIndex()} 的别名 */
    public int index() {
        return decisionIndex;
    }

    /**
     * 创建一个不稳定的预测结果。
     *
     * @param decisionIndex 决策索引
     * @param horizon       以 K 线数量表示的预测期
     * @return 不稳定预测
     * @since 0.23.1
     */
    public static Forecast unstable(int decisionIndex, int horizon) {
        return new Forecast(decisionIndex, horizon, ForecastSupport.unavailable(), NaN.NaN, NaN.NaN, NaN.NaN, Map.of());
    }

    /**
     * 启动一个经过验证的稳定摘要构建器。
     *
     * @param decisionIndex 决策索引
     * @param horizon       以 K 线数量表示的预测期
     * @param numFactory    数值工厂的拥有权
     * @param support       经验性或分析性支撑
     * @return 摘要构建器
     * @since 0.23.1
     */
    public static Builder builder(int decisionIndex, int horizon, NumFactory numFactory, ForecastSupport support) {
        return new Builder(decisionIndex, horizon, numFactory, support);
    }

    /**
     * 使用 {@link #DEFAULT_QUANTILE_PROBABILITIES} 对样本进行总结。
     *
     * @param decisionIndex 决策索引
     * @param horizon       以 K 线数量表示的预测期
     * @param samples       候选经验值
     * @return 经验性预测，或者在没有有限样本时采用不稳定的预测方法。
     * @since 0.23.1
     */
    public static Forecast ofSamples(int decisionIndex, int horizon, List<Num> samples) {
        return ofSamples(decisionIndex, horizon, samples, DEFAULT_QUANTILE_PROBABILITIES);
    }

    /**
     * 使用要求的分位数对有限样本进行总结。
     *
     * <p>
     * 每个保留的样本都会通过第一个有限样本的处理器进行转换。 当没有有限的样本数据时，返回不稳定的预测结果。
     *
     * @param decisionIndex         决策索引
     * @param horizon               以 K 线数量表示的预测期
     * @param samples               候选经验值
     * @param quantileProbabilities 请求的分位数概率
     * @return 经验性预测，或者在没有有限样本时采用不稳定的预测方法。
     * @since 0.23.1
     */
    public static Forecast ofSamples(int decisionIndex, int horizon, List<Num> samples,
            List<Double> quantileProbabilities) {
        List<Num> input = Objects.requireNonNull(samples, "samples must not be null");
        NumFactory numFactory = null;
        List<Num> normalized = new ArrayList<>(input.size());
        for (Num sample : input) {
            if (!Num.isFinite(sample)) {
                continue;
            }
            if (numFactory == null) {
                numFactory = sample.getNumFactory();
            }
            Num value = numFactory instanceof DoubleNumFactory && sample instanceof DoubleNum
                    ? normalizeDouble(sample, numFactory)
                    : coerce(sample, numFactory, "sample");
            normalized.add(value);
        }
        if (normalized.isEmpty()) {
            return unstable(decisionIndex, horizon);
        }

        List<Num> sortedSamples = numFactory instanceof DoubleNumFactory ? sortedDoubles(normalized)
                : sortedNums(normalized);
        SampleMoments moments = sampleMoments(normalized, numFactory);
        if (moments == null) {
            return unstable(decisionIndex, horizon);
        }
        Map<Double, Num> quantiles = new LinkedHashMap<>();
        for (Double probability : validateProbabilities(quantileProbabilities)) {
            quantiles.put(probability, percentile(numFactory, sortedSamples, probability));
        }
        return builder(decisionIndex, horizon, numFactory, ForecastSupport.empirical(normalized.size()))
                .mean(moments.mean())
                .median(percentile(numFactory, sortedSamples, 0.5))
                .standardDeviation(moments.standardDeviation())
                .quantiles(quantiles)
                .build();
    }

    /**
     * 相当于 {@link #coerce}，对于有限的 {@link DoubleNum} 进入
     * {@link DoubleNumFactory}：十进制循环过程是恒等操作，只是它将 {@code -0.0} 转换为 {@code +0.0}。
     */
    private static Num normalizeDouble(Num sample, NumFactory numFactory) {
        return sample.isZero() ? numFactory.zero() : sample;
    }

    private static List<Num> sortedNums(List<Num> samples) {
        List<Num> sorted = new ArrayList<>(samples);
        sorted.sort(Num::compareTo);
        return sorted;
    }

    /**
     * 将标准化的 {@link DoubleNum} 样本分类为原始样本，这样就能像 {@link DoubleNum#compareTo}
     * 那样准确地对有限值进行排序，而无需考虑带符号的零值。
     */
    private static List<Num> sortedDoubles(List<Num> samples) {
        double[] values = new double[samples.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = samples.get(i).doubleValue();
        }
        Arrays.sort(values);
        return new AbstractList<>() {
            /**
             * {@inheritDoc}
             *
             * @since 0.27.1
             */
            @Override
            public Num get(int index) {
                return DoubleNum.valueOf(values[index]);
            }

            /**
             * {@inheritDoc}
             *
             * @since 0.27.1
             */
            @Override
            public int size() {
                return values.length;
            }
        };
    }

    private static SampleMoments sampleMoments(List<Num> samples, NumFactory numFactory) {
        Num mean;
        Num sumOfSquaredDeviations;
        if (numFactory instanceof DoubleNumFactory) {
            // 与 SampleSummary 相同的 Welford 递归，没有未使用的m3/m4。
            Num runningMean = numFactory.zero();
            Num runningM2 = numFactory.zero();
            int count = 0;
            for (Num sample : samples) {
                if (count == 0) {
                    runningMean = sample;
                } else {
                    Num delta = sample.minus(runningMean);
                    Num deltaN = delta.dividedBy(numFactory.numOf(count + 1));
                    runningM2 = runningM2.plus(delta.multipliedBy(deltaN).multipliedBy(numFactory.numOf(count)));
                    runningMean = runningMean.plus(deltaN);
                }
                count++;
            }
            mean = runningMean;
            sumOfSquaredDeviations = runningM2;
        } else {
            SampleSummary summary = SampleSummary.fromValues(samples.stream(), numFactory);
            mean = summary.mean();
            sumOfSquaredDeviations = summary.m2();
        }
        if (!Num.isFinite(mean)) {
            return null;
        }
        Num count = numFactory.numOf(samples.size());
        Num variance = sumOfSquaredDeviations.dividedBy(count);
        if (Num.isFinite(variance) && variance.isPositive()) {
            Num standardDeviation = variance.sqrt();
            return Num.isFinite(standardDeviation) && !standardDeviation.isZero()
                    ? new SampleMoments(mean, standardDeviation)
                    : null;
        }
        if (samples.stream().allMatch(sample -> sample.isEqual(mean))) {
            return new SampleMoments(mean, numFactory.zero());
        }

        Num scale = numFactory.zero();
        for (Num sample : samples) {
            Num magnitude = sample.abs();
            if (magnitude.isGreaterThan(scale)) {
                scale = magnitude;
            }
        }
        if (scale.isZero()) {
            return new SampleMoments(numFactory.zero(), numFactory.zero());
        }

        Num scaledSquaredDeviations = numFactory.zero();
        for (Num sample : samples) {
            Num deviation = sample.minus(mean).dividedBy(scale);
            scaledSquaredDeviations = scaledSquaredDeviations.plus(deviation.multipliedBy(deviation));
        }
        Num scaledVariance = scaledSquaredDeviations.dividedBy(count);
        Num scaledStandardDeviation = scaledVariance.isZero() ? numFactory.zero() : scaledVariance.sqrt();
        Num standardDeviation = scale.multipliedBy(scaledStandardDeviation);
        if (!Num.isFinite(standardDeviation) || standardDeviation.isZero() && !scaledStandardDeviation.isZero()) {
            return null;
        }
        return new SampleMoments(mean, standardDeviation);
    }

    /** @return 请求的有效分位数是否可用 */
    public boolean hasQuantile(double probability) {
        validateProbability(probability);
        return quantiles.containsKey(probability);
    }

    /**
     * 返回可用的分位数或 {@link NaN#NaN}。
     *
     * @param probability {@code [0, 1]} 中的概率
     * @return 分位数值，或当缺失时为 {@code NaN.NaN}
     * @since 0.23.1
     */
    public Num quantile(double probability) {
        validateProbability(probability);
        return quantiles.getOrDefault(probability, NaN.NaN);
    }

    /**
     * 通过原点缩放分布。
     *
     * @param factor 比例因子
     * @return 缩放分布
     * @since 0.23.1
     */
    public Forecast scale(Num factor) {
        return affine(factor, mean.getNumFactory().zero());
    }

    /**
     * 应用 {@code scale * value + offset}，并采用正确的离散度和分位数语义。
     *
     * @param scale  固定比例
     * @param offset 有限偏移
     * @return 转换后的分布
     * @since 0.23.1
     */
    public Forecast affine(Num scale, Num offset) {
        if (!isStable()) {
            return unstable(decisionIndex, horizon);
        }
        NumFactory numFactory = mean.getNumFactory();
        Num normalizedScale = coerce(scale, numFactory, "scale");
        Num normalizedOffset = coerce(offset, numFactory, "offset");
        Map<Double, Num> transformedQuantiles = new LinkedHashMap<>();
        for (Map.Entry<Double, Num> entry : quantiles.entrySet()) {
            double probability = normalizedScale.isNegative() ? complement(entry.getKey()) : entry.getKey();
            transformedQuantiles.put(probability,
                    entry.getValue().multipliedBy(normalizedScale).plus(normalizedOffset));
        }
        return builder(decisionIndex, horizon, numFactory, support)
                .mean(mean.multipliedBy(normalizedScale).plus(normalizedOffset))
                .median(median.multipliedBy(normalizedScale).plus(normalizedOffset))
                .standardDeviation(standardDeviation.multipliedBy(normalizedScale.abs()))
                .quantiles(transformedQuantiles)
                .build();
    }

    private static void validateMetadata(int decisionIndex, int horizon) {
        if (decisionIndex < 0) {
            throw new IllegalArgumentException("decisionIndex must be >= 0");
        }
        if (horizon <= 0) {
            throw new IllegalArgumentException("horizon must be > 0");
        }
    }

    private static Num coerce(Num value, NumFactory numFactory, String fieldName) {
        Num input = Objects.requireNonNull(value, fieldName + " must not be null");
        if (!Num.isFinite(input)) {
            throw new IllegalArgumentException(fieldName + " must be finite");
        }
        Num normalized = numFactory.numOf(input.bigDecimalValue());
        if (!Num.isFinite(normalized)) {
            throw new IllegalArgumentException(fieldName + " cannot be represented by the target NumFactory");
        }
        if (normalized.isZero() && !input.isZero()) {
            throw new IllegalArgumentException(fieldName + " underflows the target NumFactory");
        }
        return normalized;
    }

    private static Map<Double, Num> immutableQuantiles(Map<Double, Num> quantiles) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(quantiles));
    }

    private static List<Double> validateProbabilities(List<Double> probabilities) {
        List<Double> input = Objects.requireNonNull(probabilities, "quantileProbabilities must not be null");
        if (input.isEmpty()) {
            throw new IllegalArgumentException("quantileProbabilities must not be empty");
        }
        TreeMap<Double, Double> sorted = new TreeMap<>();
        for (Double probability : input) {
            Double value = Objects.requireNonNull(probability, "quantile probability must not be null");
            validateProbability(value);
            sorted.put(value, value);
        }
        return List.copyOf(sorted.values());
    }

    private static void validateProbability(double probability) {
        if (Double.isNaN(probability) || probability < 0d || probability > 1d) {
            throw new IllegalArgumentException("quantile probability must be in [0, 1]");
        }
    }

    private static double complement(double probability) {
        return BigDecimal.ONE.subtract(BigDecimal.valueOf(probability)).doubleValue();
    }

    private static Num percentile(NumFactory numFactory, List<Num> sortedSamples, double probability) {
        if (sortedSamples.size() == 1) {
            return sortedSamples.get(0);
        }
        double position = probability * (sortedSamples.size() - 1);
        int lowerIndex = (int) Math.floor(position);
        int upperIndex = (int) Math.ceil(position);
        Num lower = sortedSamples.get(lowerIndex);
        Num upper = sortedSamples.get(upperIndex);
        if (lowerIndex == upperIndex) {
            return lower;
        }
        return lower.plus(upper.minus(lower).multipliedBy(numFactory.numOf(position - lowerIndex)));
    }

    private record SampleMoments(Num mean, Num standardDeviation) {
    }

    /**
     * 用于验证的稳定摘要的构建器。
     *
     * @since 0.23.1
     */
    public static final class Builder {

        private final int decisionIndex;
        private final int horizon;
        private final NumFactory numFactory;
        private final ForecastSupport support;
        private Num mean;
        private Num median;
        private Num standardDeviation;
        private Map<Double, Num> quantiles = Map.of();

        private Builder(int decisionIndex, int horizon, NumFactory numFactory, ForecastSupport support) {
            validateMetadata(decisionIndex, horizon);
            this.decisionIndex = decisionIndex;
            this.horizon = horizon;
            this.numFactory = Objects.requireNonNull(numFactory, "numFactory must not be null");
            this.support = Objects.requireNonNull(support, "support must not be null");
            if (support instanceof ForecastSupport.Unavailable) {
                throw new IllegalArgumentException("stable summaries cannot use unavailable support");
            }
        }

        /**
         * 设置所需的分布均值。
         *
         * @param mean 有限均值
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder mean(Num mean) {
            this.mean = mean;
            return this;
        }

        /**
         * 设置所需的分布中位数。
         *
         * @param median 有限中位数
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder median(Num median) {
            this.median = median;
            return this;
        }

        /**
         * 设置所需的非负总体标准差。
         *
         * @param standardDeviation 有限、非负总体标准差
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder standardDeviation(Num standardDeviation) {
            this.standardDeviation = standardDeviation;
            return this;
        }

        /**
         * 设置可选的概率-价值分位数；地图在构建时会被复制。
         *
         * @param quantiles 概率值分位数
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder quantiles(Map<Double, Num> quantiles) {
            this.quantiles = Objects.requireNonNull(quantiles, "quantiles must not be null");
            return this;
        }

        /**
         * 构建标准化的、经过验证的预测结果。
         *
         * @return 稳定预测摘要
         * @since 0.23.1
         */
        public Forecast build() {
            Num normalizedMean = coerce(mean, numFactory, "mean");
            Num normalizedMedian = coerce(median, numFactory, "median");
            Num normalizedStandardDeviation = coerce(standardDeviation, numFactory, "standardDeviation");
            if (normalizedStandardDeviation.isNegative()) {
                throw new IllegalArgumentException("standardDeviation must be >= 0");
            }
            TreeMap<Double, Num> sorted = new TreeMap<>();
            for (Map.Entry<Double, Num> entry : quantiles.entrySet()) {
                Double probability = Objects.requireNonNull(entry.getKey(), "quantile probability must not be null");
                validateProbability(probability);
                sorted.put(probability, coerce(entry.getValue(), numFactory, "quantile value"));
            }
            validateCoherence(normalizedMean, normalizedMedian, normalizedStandardDeviation, sorted);
            return new Forecast(decisionIndex, horizon, support, normalizedMean, normalizedMedian,
                    normalizedStandardDeviation, sorted);
        }

        private void validateCoherence(Num normalizedMean, Num normalizedMedian, Num normalizedStandardDeviation,
                TreeMap<Double, Num> sortedQuantiles) {
            Num previous = null;
            for (Num quantile : sortedQuantiles.values()) {
                if (previous != null && quantile.isLessThan(previous)) {
                    throw new IllegalArgumentException("quantile values must be nondecreasing");
                }
                previous = quantile;
            }
            Num p50 = sortedQuantiles.get(0.5d);
            if (p50 != null && !p50.isEqual(normalizedMedian)) {
                throw new IllegalArgumentException("median must equal the 0.5 quantile");
            }
            for (Map.Entry<Double, Num> entry : sortedQuantiles.entrySet()) {
                if (entry.getKey() < 0.5d && entry.getValue().isGreaterThan(normalizedMedian)) {
                    throw new IllegalArgumentException("lower quantiles must not exceed the median");
                }
                if (entry.getKey() > 0.5d && entry.getValue().isLessThan(normalizedMedian)) {
                    throw new IllegalArgumentException("upper quantiles must not be below the median");
                }
            }
            boolean singleValueSupport = support instanceof ForecastSupport.Empirical empirical
                    && empirical.count() == 1;
            if (normalizedStandardDeviation.isZero() || singleValueSupport) {
                if (!normalizedMean.isEqual(normalizedMedian)
                        || sortedQuantiles.values().stream().anyMatch(value -> !value.isEqual(normalizedMean))) {
                    throw new IllegalArgumentException("zero-dispersion summaries must contain one location value");
                }
                if (singleValueSupport && !normalizedStandardDeviation.isZero()) {
                    throw new IllegalArgumentException("one-value empirical support must have zero dispersion");
                }
            }
        }
    }
}
