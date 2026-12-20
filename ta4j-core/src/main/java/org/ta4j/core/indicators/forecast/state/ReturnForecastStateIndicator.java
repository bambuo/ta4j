/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.state;

import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.indicators.ReturnIndicator;

/**
 * 从返回流中派生出的类型化隐藏状态。
 *
 * <p>
 * 当状态估计器由 {@link ReturnIndicator} 驱动时，实现此接口。基于返回值的预测可以推断出源流及其
 * {@link ReturnRepresentation}，而无需调用者两次传递相同的指标。
 *
 * @param <S> 基于收益率的预测状态类型
 * @since 0.22.9
 */
public interface ReturnForecastStateIndicator<S extends ReturnMomentState> extends ForecastStateIndicator<S> {

    /**
     * 返回用于构建此状态的原始返回指标。
     *
     * @return 收益率指标
     * @since 0.22.9
     */
    ReturnIndicator getReturnIndicator();

    /**
     * 返回源返回流所使用的表示形式。
     *
     * @return 收益率表示方式
     * @since 0.22.9
     */
    default ReturnRepresentation getReturnRepresentation() {
        return getReturnIndicator().getReturnRepresentation();
    }
}
