/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.state;

import java.util.Objects;

import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.num.Num;

/**
 * 标准收益率预测状态由经过验证的 {@link ReturnMoments} 支持。
 *
 * @param moments 共同回归时刻
 * @since 0.22.9
 */
public record ReturnForecastState(ReturnMoments moments) implements ReturnMomentState {

    /**
     * 创建返回预测状态。
     *
     * @since 0.23.1
     */
    public ReturnForecastState {
        moments = Objects.requireNonNull(moments, "moments must not be null");
    }

    /**
     * 在不接受冗余波动的情况下，创建稳定的收益率状态。
     *
     * @param index            来源索引
     * @param observationCount 被估计器纳入的观测值。
     * @param representation   收益率表示方式
     * @param mean             有限的平均收益率
     * @param drift            有限的前向漂移假设
     * @param variance         有限的、非负的收益率方差
     * @return 稳定的收益率状态
     * @since 0.23.1
     */
    public static ReturnForecastState stable(int index, int observationCount, ReturnRepresentation representation,
            Num mean, Num drift, Num variance) {
        return new ReturnForecastState(
                ReturnMoments.stable(index, observationCount, representation, mean, drift, variance));
    }

    /**
     * 创建不稳定的收益率状态。
     *
     * @param index            来源索引
     * @param observationCount 被估计器纳入的观测值。
     * @param representation   收益率表示方式
     * @return 不稳定收益率状态
     * @since 0.23.1
     */
    public static ReturnForecastState unstable(int index, int observationCount, ReturnRepresentation representation) {
        return new ReturnForecastState(ReturnMoments.unstable(index, observationCount, representation));
    }
}
