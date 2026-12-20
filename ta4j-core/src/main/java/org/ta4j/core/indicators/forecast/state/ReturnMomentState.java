/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.state;

import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.num.Num;

/**
 * 预测状态揭示了其中一个经过验证的收益率统计矩组件。
 *
 * <p>
 * 丰富的估计器可以组合 {@link ReturnMoments} 与特定于模型的字段，而无需重复生命周期、表示和分散性验证。
 *
 * @since 0.23.1
 */
public interface ReturnMomentState extends ForecastState {

    /**
     * @return 验证后的收益率统计矩
     * @since 0.23.1
     */
    ReturnMoments moments();

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    default int index() {
        return moments().index();
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    default boolean isStable() {
        return moments().isStable();
    }

    /**
     * @return 被估计器纳入的观测值。
     * @since 0.23.1
     */
    default int observationCount() {
        return moments().observationCount();
    }

    /**
     * @return 收益率表示方式
     * @since 0.23.1
     */
    default ReturnRepresentation representation() {
        return moments().representation();
    }

    /**
     * @return 平均收益率
     * @since 0.23.1
     */
    default Num mean() {
        return moments().mean();
    }

    /**
     * @return 前向漂移假设
     * @since 0.23.1
     */
    default Num drift() {
        return moments().drift();
    }

    /**
     * @return 规范收益率方差
     * @since 0.23.1
     */
    default Num variance() {
        return moments().variance();
    }

    /**
     * @return 波动率由方差得出
     * @since 0.23.1
     */
    default Num volatility() {
        return moments().volatility();
    }
}
