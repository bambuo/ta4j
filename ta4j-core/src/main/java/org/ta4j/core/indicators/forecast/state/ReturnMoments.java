/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.state;

import java.util.Objects;

import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 验证了与收益率状态估计器共享的常用矩。
 *
 * <p>
 * 方差是标准的离散度值；{@link #volatility()} 总是从中衍生出来的。一个不稳定的状态可能会保持一个正的观测计数，但其矩值会使用
 * {@link NaN#NaN}。
 *
 * @param index            来源索引
 * @param observationCount 被估计器纳入的观测值。
 * @param isStable         这些时刻是否可用
 * @param representation   收益率表示方式
 * @param mean             平均收益率
 * @param drift            前向漂移假设
 * @param variance         返回方差
 * @since 0.23.1
 */
public record ReturnMoments(int index, int observationCount, boolean isStable, ReturnRepresentation representation,
        Num mean, Num drift, Num variance) {

    /**
     * 创建经过验证的收益率统计矩。
     *
     * @since 0.23.1
     */
    public ReturnMoments {
        if (index < 0) {
            throw new IllegalArgumentException("index must be >= 0");
        }
        if (observationCount < 0) {
            throw new IllegalArgumentException("observationCount must be >= 0");
        }
        if (isStable && observationCount == 0) {
            throw new IllegalArgumentException("stable moments must include at least one observation");
        }
        representation = Objects.requireNonNull(representation, "representation must not be null");
        mean = Objects.requireNonNull(mean, "mean must not be null");
        drift = Objects.requireNonNull(drift, "drift must not be null");
        variance = Objects.requireNonNull(variance, "variance must not be null");
        if (isStable) {
            requireFinite(mean, "mean");
            requireFinite(drift, "drift");
            requireFinite(variance, "variance");
            if (variance.isNegative()) {
                throw new IllegalArgumentException("variance must be >= 0");
            }
        } else if (!mean.isNaN() || !drift.isNaN() || !variance.isNaN()) {
            throw new IllegalArgumentException("unstable moments must use NaN values");
        }
    }

    /**
     * 创建稳定时刻
     *
     * @param index            来源索引
     * @param observationCount 被估计器纳入的观测值。
     * @param representation   收益率表示方式
     * @param mean             有限的平均收益率
     * @param drift            有限的前向漂移假设
     * @param variance         有限的、非负的收益率方差
     * @return 稳定的收益率统计矩
     * @since 0.23.1
     */
    public static ReturnMoments stable(int index, int observationCount, ReturnRepresentation representation, Num mean,
            Num drift, Num variance) {
        return new ReturnMoments(index, observationCount, true, representation, mean, drift, variance);
    }

    /**
     * 在保留已知观测来源的同时，创建不可用的时刻。
     *
     * @param index            来源索引
     * @param observationCount 被估计器纳入的观测值。
     * @param representation   收益率表示方式
     * @return 不稳定收益率统计矩
     * @since 0.23.1
     */
    public static ReturnMoments unstable(int index, int observationCount, ReturnRepresentation representation) {
        return new ReturnMoments(index, observationCount, false, representation, NaN.NaN, NaN.NaN, NaN.NaN);
    }

    /**
     * 返回由规范方差推导出的波动率。
     *
     * @return 波动率，或不稳定时的 {@code NaN.NaN}
     * @since 0.23.1
     */
    public Num volatility() {
        if (!isStable) {
            return NaN.NaN;
        }
        return variance.isZero() ? variance.getNumFactory().zero() : variance.sqrt();
    }

    private static void requireFinite(Num value, String fieldName) {
        if (!Num.isFinite(value)) {
            throw new IllegalArgumentException(fieldName + " must be finite for stable moments");
        }
    }
}
