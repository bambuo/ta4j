/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.state;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 对数收益率状态，通过贝叶斯运行长度不确定性进行增强。
 *
 * <p>
 * {@link #recentChangeProbability()} 是分配给从零到 {@link #recentChangeWindow()}
 * 的所有运行长度的完整后验质量，包括这些运行长度。 排序后的 {@link #topRunLengths()}
 * 列表保留了完全后验概率，并且不会作为子集进行重新归一化。 常见的时刻与第一个、最有可能的相关因素相匹配。 后质量不变量考虑了拥有
 * {@link NumFactory} 的十进制量化，而不接受超出该表示法所能解释范围的差异。
 *
 * <p>
 * 一种不稳定的状态保留了已知的连续观测来源，使用 {@link NaN#NaN} 表示其概率，使用 {@code -1} 表示其运行长度，并且后验列表为空。
 *
 * @param moments                 针对最可能的成分，已验证的对数收益率统计矩
 * @param recentChangeWindow      由最近变更概率表示的包含性运行长度边界。
 * @param recentChangeProbability 最近变化窗口内的后验质量
 * @param mostLikelyRunLength     最大后验长度
 * @param topRunLengths           概率递减的后验总结
 * @since 0.23.1
 */
public record OnlineChangePointForecastState(ReturnMoments moments, int recentChangeWindow, Num recentChangeProbability,
        int mostLikelyRunLength, List<RunLengthPosterior> topRunLengths) implements ReturnMomentState {

    /**
     * 采用防御性数值标准化方法，创建经过验证的变点状态。
     *
     * @since 0.23.1
     */
    public OnlineChangePointForecastState {
        moments = Objects.requireNonNull(moments, "moments must not be null");
        if (moments.representation() != ReturnRepresentation.LOG) {
            throw new IllegalArgumentException("change-point moments must use ReturnRepresentation.LOG");
        }
        if (recentChangeWindow < 1) {
            throw new IllegalArgumentException("recentChangeWindow must be >= 1");
        }
        recentChangeProbability = Objects.requireNonNull(recentChangeProbability,
                "recentChangeProbability must not be null");
        topRunLengths = List.copyOf(Objects.requireNonNull(topRunLengths, "topRunLengths must not be null"));

        if (!moments.isStable()) {
            if (!recentChangeProbability.isNaN() || mostLikelyRunLength != -1 || !topRunLengths.isEmpty()) {
                throw new IllegalArgumentException(
                        "unstable change-point state must use NaN probability, run length -1, and no posteriors");
            }
        } else {
            if (mostLikelyRunLength < 0) {
                throw new IllegalArgumentException("mostLikelyRunLength must be >= 0");
            }
            if (!moments.drift().isEqual(moments.mean())) {
                throw new IllegalArgumentException("change-point drift must equal the most likely component mean");
            }
            NumFactory numFactory = moments.variance().getNumFactory();
            recentChangeProbability = normalize(recentChangeProbability, numFactory, "recentChangeProbability");
            if (recentChangeProbability.isNegative() || recentChangeProbability.isGreaterThan(numFactory.one())) {
                throw new IllegalArgumentException("recentChangeProbability must be in [0, 1]");
            }
            if (topRunLengths.isEmpty()) {
                throw new IllegalArgumentException("stable change-point state must include posterior summaries");
            }

            List<RunLengthPosterior> normalizedPosteriors = new ArrayList<>(topRunLengths.size());
            Set<Integer> seenRunLengths = new HashSet<>();
            Num probabilityTotal = numFactory.zero();
            Num listedRecentProbability = numFactory.zero();
            Num listedOlderProbability = numFactory.zero();
            Num baseTolerance = numFactory.numOf(1e-12d);
            Num probabilityTotalTolerance = baseTolerance;
            Num listedRecentTolerance = baseTolerance.plus(quantizationTolerance(recentChangeProbability, numFactory));
            Num listedOlderTolerance = listedRecentTolerance;
            RunLengthPosterior previous = null;
            for (RunLengthPosterior posterior : topRunLengths) {
                RunLengthPosterior input = Objects.requireNonNull(posterior, "posterior must not be null");
                if (input.runLength() > moments.observationCount()) {
                    throw new IllegalArgumentException("posterior run length must not exceed observation count");
                }
                RunLengthPosterior normalized = new RunLengthPosterior(input.runLength(),
                        normalize(input.probability(), numFactory, "posterior probability"),
                        normalize(input.mean(), numFactory, "posterior mean"),
                        normalize(input.variance(), numFactory, "posterior variance"));
                if (!seenRunLengths.add(normalized.runLength())) {
                    throw new IllegalArgumentException("posterior run lengths must be unique");
                }
                if (previous != null && !orderedAfter(previous, normalized)) {
                    throw new IllegalArgumentException(
                            "posteriors must be ordered by probability descending and run length ascending");
                }
                normalizedPosteriors.add(normalized);
                probabilityTotal = probabilityTotal.plus(normalized.probability());
                Num componentTolerance = quantizationTolerance(normalized.probability(), numFactory);
                probabilityTotalTolerance = probabilityTotalTolerance.plus(componentTolerance)
                        .plus(quantizationTolerance(probabilityTotal, numFactory));
                if (normalized.runLength() <= recentChangeWindow) {
                    listedRecentProbability = listedRecentProbability.plus(normalized.probability());
                    listedRecentTolerance = listedRecentTolerance.plus(componentTolerance)
                            .plus(quantizationTolerance(listedRecentProbability, numFactory));
                } else {
                    listedOlderProbability = listedOlderProbability.plus(normalized.probability());
                    listedOlderTolerance = listedOlderTolerance.plus(componentTolerance)
                            .plus(quantizationTolerance(listedOlderProbability, numFactory));
                }
                previous = normalized;
            }
            Num completeSupportTolerance = baseTolerance
                    .plus(quantizationTolerance(recentChangeProbability, numFactory));
            if (recentChangeWindow >= moments.observationCount()
                    && recentChangeProbability.isLessThan(numFactory.one().minus(completeSupportTolerance))) {
                throw new IllegalArgumentException(
                        "recentChangeProbability must be one when the window contains every possible run length");
            }
            if (probabilityTotal.isGreaterThan(numFactory.one().plus(probabilityTotalTolerance))) {
                throw new IllegalArgumentException("posterior summary probabilities must not exceed one");
            }
            if (listedRecentProbability.isGreaterThan(recentChangeProbability.plus(listedRecentTolerance))) {
                throw new IllegalArgumentException(
                        "listed recent posterior mass must not exceed recentChangeProbability");
            }
            Num olderProbability = numFactory.one().minus(recentChangeProbability);
            if (listedOlderProbability.isGreaterThan(olderProbability.plus(listedOlderTolerance))) {
                throw new IllegalArgumentException(
                        "listed older posterior mass must not exceed one minus recentChangeProbability");
            }
            boolean completePosteriorListed = moments.observationCount() < Integer.MAX_VALUE
                    && normalizedPosteriors.size() == moments.observationCount() + 1;
            if (completePosteriorListed) {
                if (probabilityTotal.isLessThan(numFactory.one().minus(probabilityTotalTolerance))) {
                    throw new IllegalArgumentException("complete posterior summary probabilities must equal one");
                }
                if (listedRecentProbability.isLessThan(recentChangeProbability.minus(listedRecentTolerance))) {
                    throw new IllegalArgumentException(
                            "complete listed recent posterior mass must equal recentChangeProbability");
                }
                if (listedOlderProbability.isLessThan(olderProbability.minus(listedOlderTolerance))) {
                    throw new IllegalArgumentException(
                            "complete listed older posterior mass must equal one minus recentChangeProbability");
                }
            }
            RunLengthPosterior mostLikely = normalizedPosteriors.get(0);
            if (mostLikely.runLength() != mostLikelyRunLength) {
                throw new IllegalArgumentException("mostLikelyRunLength must match the first posterior");
            }
            if (!mostLikely.mean().isEqual(moments.mean()) || !mostLikely.variance().isEqual(moments.variance())) {
                throw new IllegalArgumentException("common moments must match the first posterior");
            }
            topRunLengths = List.copyOf(normalizedPosteriors);
        }
    }

    /**
     * 创建稳定的在线变点状态
     *
     * @param moments                 稳定的 MAP 组件矩
     * @param recentChangeWindow      包含最近更改的运行长度边界
     * @param recentChangeProbability 最近变化窗口中的后验质量
     * @param mostLikelyRunLength     MAP 运行长度
     * @param topRunLengths           有序的后验总结
     * @return 稳定状态
     * @since 0.23.1
     */
    public static OnlineChangePointForecastState stable(ReturnMoments moments, int recentChangeWindow,
            Num recentChangeProbability, int mostLikelyRunLength, List<RunLengthPosterior> topRunLengths) {
        ReturnMoments validated = Objects.requireNonNull(moments, "moments must not be null");
        if (!validated.isStable()) {
            throw new IllegalArgumentException("moments must be stable");
        }
        return new OnlineChangePointForecastState(validated, recentChangeWindow, recentChangeProbability,
                mostLikelyRunLength, topRunLengths);
    }

    /**
     * 在保留有效运行来源的同时，创建不可用状态。
     *
     * @param index              来源索引
     * @param observationCount   自上次重置以来连续有效的观测值
     * @param recentChangeWindow 包含最近更改的运行长度边界
     * @return 不稳定的对数收益率变化点状态
     * @since 0.23.1
     */
    public static OnlineChangePointForecastState unstable(int index, int observationCount, int recentChangeWindow) {
        return new OnlineChangePointForecastState(
                ReturnMoments.unstable(index, observationCount, ReturnRepresentation.LOG), recentChangeWindow, NaN.NaN,
                -1, List.of());
    }

    private static boolean orderedAfter(RunLengthPosterior previous, RunLengthPosterior current) {
        if (current.probability().isLessThan(previous.probability())) {
            return true;
        }
        return current.probability().isEqual(previous.probability()) && current.runLength() > previous.runLength();
    }

    private static Num normalize(Num value, NumFactory numFactory, String fieldName) {
        Num input = Objects.requireNonNull(value, fieldName + " must not be null");
        if (!Num.isFinite(input)) {
            throw new IllegalArgumentException(fieldName + " must be finite");
        }
        Num normalized = numFactory.numOf(input.bigDecimalValue());
        if (!Num.isFinite(normalized)) {
            throw new IllegalArgumentException(fieldName + " must be finite in the moments factory");
        }
        if (normalized.isZero() && !input.isZero()) {
            throw new IllegalArgumentException(fieldName + " underflows the moments factory");
        }
        return normalized;
    }

    private static Num quantizationTolerance(Num value, NumFactory numFactory) {
        if (!(value instanceof DecimalNum decimal) || value.isZero()) {
            return numFactory.zero();
        }
        BigDecimal magnitude = decimal.bigDecimalValue().abs();
        int unitExponent = magnitude.precision() - magnitude.scale() - decimal.getMathContext().getPrecision();
        return numFactory.numOf(BigDecimal.ONE.scaleByPowerOfTen(unitExponent));
    }
}
