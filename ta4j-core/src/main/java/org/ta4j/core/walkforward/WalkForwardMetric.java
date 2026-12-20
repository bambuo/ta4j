/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;

import org.ta4j.core.analysis.NamedScoreFunction;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 在一系列滚动前推的观测数据上进行评估。
 *
 * @param <P> 预测结果载荷类型
 * @param <O> 实现的结果类型
 * @since 0.22.4
 */
public interface WalkForwardMetric<P, O> extends NamedScoreFunction<List<WalkForwardObservation<P, O>>, Num> {

    /**
     * @return 唯一的指标名称
     * @since 0.22.4
     */
    @Override
    String name();

    /**
     * 为提供的观测值计算度量值。
     *
     * @param observations 需要评估的观测结果
     * @return 度量值，或当不可用时为 {@link NaN#NaN}
     * @since 0.22.4
     */
    Num compute(List<WalkForwardObservation<P, O>> observations);

    @Override
    default Num score(List<WalkForwardObservation<P, O>> observations) {
        return compute(observations);
    }

    /**
     * 根据原始快照键对观测数据进行分组，同时保留相遇顺序。
     *
     * @param observations 分组观察结果
     * @param <P>          预测结果载荷类型
     * @param <O>          实现的结果类型
     * @return 快照-键分组观测值
     * @since 0.22.4
     */
    static <P, O> Map<String, List<WalkForwardObservation<P, O>>> groupBySnapshot(
            List<WalkForwardObservation<P, O>> observations) {
        Map<String, List<WalkForwardObservation<P, O>>> grouped = new LinkedHashMap<>();
        for (WalkForwardObservation<P, O> observation : observations) {
            String key = observation.snapshot().snapshotKey();
            grouped.computeIfAbsent(key, unused -> new ArrayList<>()).add(observation);
        }
        return grouped;
    }

    /**
     * 将提供的值限制为 {@code [0,1]}
     *
     * <p>
     * NaN 和 {@code null} 的值被保持不变作为 {@link NaN#NaN}
     * 返回（符合滚动前推系列的规则，即未定义的值永远不能被强制转换为看似有效的零）。若希望将 NaN/空值转换为 {@code 0}，请使用
     * {@link #normalizeAndClamp01(Num, NumFactory)}。
     *
     * @param value 输入值
     * @return 固定值，或 {@link NaN#NaN}，当 {@code value} 为 NaN 或为空时
     * @since 0.22.4
     */
    static Num clamp01(Num value) {
        if (Num.isNaNOrNull(value)) {
            return NaN.NaN;
        }
        Num zero = value.getNumFactory().zero();
        Num one = value.getNumFactory().one();
        if (value.isLessThan(zero)) {
            return zero;
        }
        if (value.isGreaterThan(one)) {
            return one;
        }
        return value;
    }

    /**
     * 将提供的值规范化到要求的工厂值，然后限制为 {@code [0,1]}。
     *
     * @param value   需要规范化和限制的数值
     * @param factory 目标工厂
     * @return 标准化并限制的值
     * @since 0.22.4
     */
    static Num normalizeAndClamp01(Num value, NumFactory factory) {
        Objects.requireNonNull(factory, "factory");
        if (Num.isNaNOrNull(value)) {
            return factory.zero();
        }
        Num normalized = normalize(value, factory);
        return clamp01(normalized);
    }

    /**
     * 将 {@link Number} 转换为以 {@code [0,1]} 为单位的标准化且受限的概率。
     *
     * @param value   数值类型
     * @param factory 目标工厂
     * @return 标准化并限制的值
     * @since 0.22.4
     */
    static Num normalizeAndClamp01(Number value, NumFactory factory) {
        Objects.requireNonNull(factory, "factory");
        if (value == null) {
            return factory.zero();
        }
        double primitive = value.doubleValue();
        if (Double.isNaN(primitive) || Double.isInfinite(primitive)) {
            return factory.zero();
        }
        return normalizeAndClamp01(factory.numOf(primitive), factory);
    }

    /**
     * 将概率限制在区间 {@code (0,1)} 内。
     *
     * @param value 概率值
     * @return 数值限制为 {@code [epsilon, 1-epsilon]}
     * @since 0.22.4
     */
    static Num clampOpen01(Num value) {
        if (Num.isNaNOrNull(value)) {
            return NaN.NaN;
        }
        Num clamped = clamp01(value);
        NumFactory factory = clamped.getNumFactory();
        Num epsilon = factory.epsilon();
        Num upper = factory.one().minus(epsilon);
        if (clamped.isLessThan(epsilon)) {
            return epsilon;
        }
        if (clamped.isGreaterThan(upper)) {
            return upper;
        }
        return clamped;
    }

    /**
     * 将数值标准化到要求的工厂标准。
     *
     * @param value   源值
     * @param factory 目标工厂
     * @return 标准化值
     * @since 0.22.4
     */
    static Num normalize(Num value, NumFactory factory) {
        Objects.requireNonNull(factory, "factory");
        if (Num.isNaNOrNull(value)) {
            return NaN.NaN;
        }
        if (factory.produces(value)) {
            return value;
        }
        return factory.numOf(value.doubleValue());
    }

    /**
     * 从观测数据中解析出度量工厂
     *
     * @param observations 观测结果
     * @param <P>          预测结果载荷类型
     * @param <O>          结果类型
     * @return 已解决的工厂问题，或 {@link NaN#NaN} 工厂备用方案
     * @since 0.22.4
     */
    static <P, O> NumFactory resolveFactory(List<WalkForwardObservation<P, O>> observations) {
        if (observations != null && !observations.isEmpty()) {
            Num probability = observations.getFirst().prediction().probability();
            if (!Num.isNaNOrNull(probability)) {
                return probability.getNumFactory();
            }
        }
        return DoubleNumFactory.getInstance();
    }

    /**
     * 在选定的等级创建一个通用的协议比率指标。
     *
     * @param name               指标名称
     * @param rank               用于评估的预测等级
     * @param agreementPredicate 预测/结果对中的一致性谓词
     * @param <P>                预测结果载荷类型
     * @param <O>                实现的结果类型
     * @return 度量衡实现方式
     * @since 0.22.4
     */
    static <P, O> WalkForwardMetric<P, O> agreement(String name, int rank,
            BiPredicate<RankedPrediction<P>, O> agreementPredicate) {
        String validatedName = validateName(name);
        int validatedRank = validateRank(rank);
        Objects.requireNonNull(agreementPredicate, "agreementPredicate");
        return new WalkForwardMetric<>() {
            @Override
            public String name() {
                return validatedName;
            }

            @Override
            public Num compute(List<WalkForwardObservation<P, O>> observations) {
                NumFactory factory = resolveFactory(observations);
                int matches = 0;
                int count = 0;
                for (WalkForwardObservation<P, O> observation : observations) {
                    if (observation.prediction().rank() != validatedRank) {
                        continue;
                    }
                    if (agreementPredicate.test(observation.prediction(), observation.realizedOutcome())) {
                        matches++;
                    }
                    count++;
                }
                if (count == 0) {
                    return NaN.NaN;
                }
                return ratio(factory, matches, count);
            }
        };
    }

    /**
     * 为某一等级创建二进制 F1 评分指标。
     *
     * @param name                       指标名称
     * @param rank                       用于评估的预测等级
     * @param predictedPositivePredicate 预测侧为阳性谓词。
     * @param actualPositivePredicate    结果侧正向谓词
     * @param <P>                        预测结果载荷类型
     * @param <O>                        实现的结果类型
     * @return 度量衡实现方式
     * @since 0.22.4
     */
    static <P, O> WalkForwardMetric<P, O> binaryF1(String name, int rank,
            BiPredicate<RankedPrediction<P>, O> predictedPositivePredicate, Predicate<O> actualPositivePredicate) {
        String validatedName = validateName(name);
        int validatedRank = validateRank(rank);
        Objects.requireNonNull(predictedPositivePredicate, "predictedPositivePredicate");
        Objects.requireNonNull(actualPositivePredicate, "actualPositivePredicate");
        return new WalkForwardMetric<>() {
            @Override
            public String name() {
                return validatedName;
            }

            @Override
            public Num compute(List<WalkForwardObservation<P, O>> observations) {
                NumFactory factory = resolveFactory(observations);
                int truePositive = 0;
                int falsePositive = 0;
                int falseNegative = 0;

                for (WalkForwardObservation<P, O> observation : observations) {
                    if (observation.prediction().rank() != validatedRank) {
                        continue;
                    }
                    boolean predicted = predictedPositivePredicate.test(observation.prediction(),
                            observation.realizedOutcome());
                    boolean actual = actualPositivePredicate.test(observation.realizedOutcome());

                    if (predicted && actual) {
                        truePositive++;
                    } else if (predicted) {
                        falsePositive++;
                    } else if (actual) {
                        falseNegative++;
                    }
                }

                Num precisionDenominator = factory.numOf(truePositive + falsePositive);
                Num recallDenominator = factory.numOf(truePositive + falseNegative);
                if (precisionDenominator.isZero() || recallDenominator.isZero()) {
                    return NaN.NaN;
                }
                Num precision = factory.numOf(truePositive).dividedBy(precisionDenominator);
                Num recall = factory.numOf(truePositive).dividedBy(recallDenominator);
                Num denominator = precision.plus(recall);
                if (denominator.isZero()) {
                    // 当精确度和召回率都有明确的定义时，真正的阳性结果数为零，而F1 值则是一个明确的值，而不是一个未定义的指标。
                    return factory.zero();
                }
                return factory.two().multipliedBy(precision).multipliedBy(recall).dividedBy(denominator);
            }
        };
    }

    /**
     * 为选定的等级创建一个 Brier 评分指标。
     *
     * @param name                       指标名称
     * @param rank                       用于评估的预测等级
     * @param actualProbabilityExtractor {@code [0,1]} 中通往概率映射器的结果
     * @param <P>                        预测结果载荷类型
     * @param <O>                        实现的结果类型
     * @return 度量衡实现方式
     * @since 0.22.4
     */
    static <P, O> WalkForwardMetric<P, O> brierScore(String name, int rank,
            Function<O, Num> actualProbabilityExtractor) {
        String validatedName = validateName(name);
        int validatedRank = validateRank(rank);
        Objects.requireNonNull(actualProbabilityExtractor, "actualProbabilityExtractor");
        return new WalkForwardMetric<>() {
            @Override
            public String name() {
                return validatedName;
            }

            @Override
            public Num compute(List<WalkForwardObservation<P, O>> observations) {
                NumFactory factory = resolveFactory(observations);
                Num sum = factory.zero();
                int count = 0;
                for (WalkForwardObservation<P, O> observation : observations) {
                    if (observation.prediction().rank() != validatedRank) {
                        continue;
                    }
                    Num predicted = normalizeAndClamp01(observation.prediction().probability(), factory);
                    Num actual = normalizeAndClamp01(actualProbabilityExtractor.apply(observation.realizedOutcome()),
                            factory);
                    Num error = predicted.minus(actual);
                    sum = sum.plus(error.multipliedBy(error));
                    count++;
                }
                if (count == 0) {
                    return NaN.NaN;
                }
                return sum.dividedBy(factory.numOf(count));
            }
        };
    }

    /**
     * 创建预期校准误差指标
     *
     * @param name                       指标名称
     * @param rank                       用于评估的预测等级
     * @param bins                       等宽概率区间的数量
     * @param actualProbabilityExtractor {@code [0,1]} 中通往概率映射器的结果
     * @param <P>                        预测结果载荷类型
     * @param <O>                        实现的结果类型
     * @return 度量衡实现方式
     * @since 0.22.4
     */
    static <P, O> WalkForwardMetric<P, O> expectedCalibrationError(String name, int rank, int bins,
            Function<O, Num> actualProbabilityExtractor) {
        String validatedName = validateName(name);
        int validatedRank = validateRank(rank);
        if (bins <= 0) {
            throw new IllegalArgumentException("bins must be > 0");
        }
        Objects.requireNonNull(actualProbabilityExtractor, "actualProbabilityExtractor");
        return new WalkForwardMetric<>() {
            @Override
            public String name() {
                return validatedName;
            }

            @Override
            public Num compute(List<WalkForwardObservation<P, O>> observations) {
                NumFactory factory = resolveFactory(observations);
                double[] predictedSums = new double[bins];
                double[] actualSums = new double[bins];
                int[] counts = new int[bins];
                int total = 0;

                for (WalkForwardObservation<P, O> observation : observations) {
                    if (observation.prediction().rank() != validatedRank) {
                        continue;
                    }
                    Num predicted = normalizeAndClamp01(observation.prediction().probability(), factory);
                    Num actual = normalizeAndClamp01(actualProbabilityExtractor.apply(observation.realizedOutcome()),
                            factory);

                    double predictedValue = predicted.doubleValue();
                    int index = Math.min(bins - 1, (int) Math.floor(predictedValue * bins));
                    predictedSums[index] += predictedValue;
                    actualSums[index] += actual.doubleValue();
                    counts[index]++;
                    total++;
                }

                if (total == 0) {
                    return NaN.NaN;
                }

                double ece = 0.0;
                for (int i = 0; i < bins; i++) {
                    if (counts[i] == 0) {
                        continue;
                    }
                    double meanPredicted = predictedSums[i] / counts[i];
                    double meanActual = actualSums[i] / counts[i];
                    ece += (Math.abs(meanPredicted - meanActual) * counts[i]) / total;
                }
                return factory.numOf(ece);
            }
        };
    }

    /**
     * 为某一排名创建日志损失指标。
     *
     * @param name                       指标名称
     * @param rank                       用于评估的预测等级
     * @param actualProbabilityExtractor {@code [0,1]} 中通往概率映射器的结果
     * @param <P>                        预测结果载荷类型
     * @param <O>                        实现的结果类型
     * @return 度量衡实现方式
     * @since 0.22.4
     */
    static <P, O> WalkForwardMetric<P, O> logLoss(String name, int rank, Function<O, Num> actualProbabilityExtractor) {
        String validatedName = validateName(name);
        int validatedRank = validateRank(rank);
        Objects.requireNonNull(actualProbabilityExtractor, "actualProbabilityExtractor");
        return new WalkForwardMetric<>() {
            @Override
            public String name() {
                return validatedName;
            }

            @Override
            public Num compute(List<WalkForwardObservation<P, O>> observations) {
                NumFactory factory = resolveFactory(observations);
                Num sum = factory.zero();
                int count = 0;
                for (WalkForwardObservation<P, O> observation : observations) {
                    if (observation.prediction().rank() != validatedRank) {
                        continue;
                    }
                    Num predicted = clampOpen01(normalizeAndClamp01(observation.prediction().probability(), factory));
                    Num actual = normalizeAndClamp01(actualProbabilityExtractor.apply(observation.realizedOutcome()),
                            factory);
                    Num one = factory.one();
                    Num loss = actual.multipliedBy(predicted.log())
                            .plus(one.minus(actual).multipliedBy(one.minus(predicted).log()))
                            .negate();
                    sum = sum.plus(loss);
                    count++;
                }
                if (count == 0) {
                    return NaN.NaN;
                }
                return sum.dividedBy(factory.numOf(count));
            }
        };
    }

    /**
     * 在深度 {@code k} 处创建 NDCG 指标
     *
     * @param name              指标名称
     * @param k                 排名深度
     * @param relevanceFunction 相关性评分函数
     * @param <P>               预测结果载荷类型
     * @param <O>               实现的结果类型
     * @return 度量衡实现方式
     * @since 0.22.4
     */
    static <P, O> WalkForwardMetric<P, O> ndcg(String name, int k,
            BiFunction<RankedPrediction<P>, O, Num> relevanceFunction) {
        String validatedName = validateName(name);
        if (k <= 0) {
            throw new IllegalArgumentException("k must be > 0");
        }
        Objects.requireNonNull(relevanceFunction, "relevanceFunction");
        return new WalkForwardMetric<>() {
            @Override
            public String name() {
                return validatedName;
            }

            @Override
            public Num compute(List<WalkForwardObservation<P, O>> observations) {
                NumFactory factory = resolveFactory(observations);
                Map<String, List<WalkForwardObservation<P, O>>> grouped = groupBySnapshot(observations);
                if (grouped.isEmpty()) {
                    return NaN.NaN;
                }

                double ndcgSum = 0.0;
                int count = 0;
                for (List<WalkForwardObservation<P, O>> snapshotRows : grouped.values()) {
                    List<WalkForwardObservation<P, O>> ranked = snapshotRows.stream()
                            .filter(row -> row.prediction().rank() <= k)
                            .sorted(Comparator.comparingInt(row -> row.prediction().rank()))
                            .toList();
                    if (ranked.isEmpty()) {
                        continue;
                    }

                    List<Double> relevance = new ArrayList<>(ranked.size());
                    for (WalkForwardObservation<P, O> row : ranked) {
                        Num raw = relevanceFunction.apply(row.prediction(), row.realizedOutcome());
                        Num normalized = Num.isNaNOrNull(raw) ? factory.zero() : normalize(raw, factory);
                        relevance.add(Math.max(0.0, normalized.doubleValue()));
                    }

                    double dcg = discountedGain(relevance);
                    List<Double> ideal = relevance.stream().sorted(Comparator.reverseOrder()).toList();
                    double idcg = discountedGain(ideal);
                    ndcgSum += idcg == 0.0 ? 0.0 : dcg / idcg;
                    count++;
                }

                if (count == 0) {
                    return NaN.NaN;
                }
                return factory.numOf(ndcgSum / count);
            }
        };
    }

    /**
     * 创建 top-k 命中率指标。
     *
     * @param name         指标名称
     * @param k            top-k 深度
     * @param hitPredicate 预测/结果对的相关谓词
     * @param <P>          预测结果载荷类型
     * @param <O>          实现的结果类型
     * @return 度量衡实现方式
     * @since 0.22.4
     */
    static <P, O> WalkForwardMetric<P, O> topKHitRate(String name, int k,
            BiPredicate<RankedPrediction<P>, O> hitPredicate) {
        String validatedName = validateName(name);
        if (k <= 0) {
            throw new IllegalArgumentException("k must be > 0");
        }
        Objects.requireNonNull(hitPredicate, "hitPredicate");
        return new WalkForwardMetric<>() {
            @Override
            public String name() {
                return validatedName;
            }

            @Override
            public Num compute(List<WalkForwardObservation<P, O>> observations) {
                NumFactory factory = resolveFactory(observations);
                Map<String, List<WalkForwardObservation<P, O>>> grouped = groupBySnapshot(observations);
                if (grouped.isEmpty()) {
                    return NaN.NaN;
                }

                int hits = 0;
                for (List<WalkForwardObservation<P, O>> snapshotRows : grouped.values()) {
                    boolean hit = false;
                    for (WalkForwardObservation<P, O> row : snapshotRows) {
                        if (row.prediction().rank() <= k
                                && hitPredicate.test(row.prediction(), row.realizedOutcome())) {
                            hit = true;
                            break;
                        }
                    }
                    if (hit) {
                        hits++;
                    }
                }
                return ratio(factory, hits, grouped.size());
            }
        };
    }

    private static Num ratio(NumFactory factory, int numerator, int denominator) {
        return factory.numOf(numerator).dividedBy(factory.numOf(denominator));
    }

    private static String validateName(String name) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        return name;
    }

    private static int validateRank(int rank) {
        if (rank <= 0) {
            throw new IllegalArgumentException("rank must be > 0");
        }
        return rank;
    }

    private static double discountedGain(List<Double> relevance) {
        double dcg = 0.0;
        for (int i = 0; i < relevance.size(); i++) {
            double gain = Math.pow(2.0, relevance.get(i)) - 1.0;
            dcg += gain / (Math.log(i + 2.0) / Math.log(2.0));
        }
        return dcg;
    }

    /**
     * 计算以 2 为底的对数。
     *
     * @param value 输入值
     * @return 以 2 为底的对数。
     * @since 0.22.4
     */
    static Num log2(Num value) {
        if (Num.isNaNOrNull(value)) {
            return NaN.NaN;
        }
        NumFactory factory = value.getNumFactory();
        Num denominator = factory.two().log();
        if (Num.isNaNOrNull(denominator) || denominator.isZero()) {
            return NaN.NaN;
        }
        return value.log().dividedBy(denominator);
    }
}
