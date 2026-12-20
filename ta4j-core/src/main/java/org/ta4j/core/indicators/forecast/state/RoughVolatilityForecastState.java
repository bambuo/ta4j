/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.state;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 返回状态包含粗波动诊断信息以及累积的视野方差结构。
 *
 * <p>
 * 常见的收益率字段位于 {@link #moments()} 中。 为了保持稳定状态，{@link #roughnessHurst()} 处于
 * {@code (0, 0.5)} 状态，{@link #volOfVol()} 为非负值，而 {@code h - 1} 的开仓点为
 * {@link #horizonVarianceForecasts()}，{@code h} 为时间范围内的累计收益率方差预测。
 * 一种不稳定的状态在其存在时保留了已知的观测来源，使用 {@link NaN#NaN} 作为专用标量，并呈现一个空白的术语结构。
 *
 * @param moments                  通过校验的对数收益率统计矩
 * @param roughnessHurst           有界粗糙度指数
 * @param volOfVol                 滚动对数波动率代理的标准差
 * @param horizonVarianceForecasts {@code 1..n} 时间范围内的累积方差预测
 * @since 0.23.1
 */
public record RoughVolatilityForecastState(ReturnMoments moments, Num roughnessHurst, Num volOfVol,
        List<Num> horizonVarianceForecasts) implements ReturnMomentState {

    /**
     * 创建具有防御性数值标准化的验证过的粗波动状态。
     *
     * @since 0.23.1
     */
    public RoughVolatilityForecastState {
        moments = Objects.requireNonNull(moments, "moments must not be null");
        if (moments.representation() != ReturnRepresentation.LOG) {
            throw new IllegalArgumentException("rough-volatility moments must use ReturnRepresentation.LOG");
        }
        roughnessHurst = Objects.requireNonNull(roughnessHurst, "roughnessHurst must not be null");
        volOfVol = Objects.requireNonNull(volOfVol, "volOfVol must not be null");
        horizonVarianceForecasts = List
                .copyOf(Objects.requireNonNull(horizonVarianceForecasts, "horizonVarianceForecasts must not be null"));

        if (!moments.isStable()) {
            if (!roughnessHurst.isNaN() || !volOfVol.isNaN() || !horizonVarianceForecasts.isEmpty()) {
                throw new IllegalArgumentException(
                        "unstable rough-volatility state must use NaN scalars and an empty term structure");
            }
        } else {
            NumFactory numFactory = moments.variance().getNumFactory();
            roughnessHurst = normalize(roughnessHurst, numFactory, "roughnessHurst");
            volOfVol = normalize(volOfVol, numFactory, "volOfVol");
            Num upperHurstBound = numFactory.numOf(0.5d);
            if (!roughnessHurst.isPositive() || !roughnessHurst.isLessThan(upperHurstBound)) {
                throw new IllegalArgumentException("roughnessHurst must be in (0, 0.5)");
            }
            if (volOfVol.isNegative()) {
                throw new IllegalArgumentException("volOfVol must be >= 0");
            }
            if (horizonVarianceForecasts.isEmpty()) {
                throw new IllegalArgumentException("stable rough-volatility state must include horizon variances");
            }
            List<Num> normalizedForecasts = new ArrayList<>(horizonVarianceForecasts.size());
            Num previous = null;
            for (Num forecast : horizonVarianceForecasts) {
                Num normalized = normalize(forecast, numFactory, "horizon variance");
                if (normalized.isNegative()) {
                    throw new IllegalArgumentException("horizon variances must be >= 0");
                }
                if (previous != null && normalized.isLessThan(previous)) {
                    throw new IllegalArgumentException("cumulative horizon variances must be non-decreasing");
                }
                normalizedForecasts.add(normalized);
                previous = normalized;
            }
            if (!normalizedForecasts.get(0).isEqual(moments.variance())) {
                throw new IllegalArgumentException("first horizon variance must equal current variance");
            }
            horizonVarianceForecasts = List.copyOf(normalizedForecasts);
        }
    }

    /**
     * 创建稳定的高波动率状态。
     *
     * @param moments                  稳定的对数收益率统计矩
     * @param roughnessHurst           {@code (0, 0.5)} 中的粗糙度指数
     * @param volOfVol                 有限的非负对数波动代理离散度。
     * @param horizonVarianceForecasts 非空的累积方差结构
     * @return 稳定的高波动率状态
     * @since 0.23.1
     */
    public static RoughVolatilityForecastState stable(ReturnMoments moments, Num roughnessHurst, Num volOfVol,
            List<Num> horizonVarianceForecasts) {
        ReturnMoments validated = Objects.requireNonNull(moments, "moments must not be null");
        if (!validated.isStable()) {
            throw new IllegalArgumentException("moments must be stable");
        }
        return new RoughVolatilityForecastState(validated, roughnessHurst, volOfVol, horizonVarianceForecasts);
    }

    /**
     * 在保留观察来源的同时，创建不可用的粗波动状态。
     *
     * @param index            来源索引
     * @param observationCount 被估计器纳入的观测值。
     * @return 不稳定的对数收益率与粗波动率状态
     * @since 0.23.1
     */
    public static RoughVolatilityForecastState unstable(int index, int observationCount) {
        return new RoughVolatilityForecastState(
                ReturnMoments.unstable(index, observationCount, ReturnRepresentation.LOG), NaN.NaN, NaN.NaN, List.of());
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
}
