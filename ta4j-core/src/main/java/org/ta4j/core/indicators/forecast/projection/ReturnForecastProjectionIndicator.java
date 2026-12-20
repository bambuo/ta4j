/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.projection;

import org.ta4j.core.criteria.ReturnRepresentation;

/**
 * 将收益率状态指标投影到前向收益率预测中。
 *
 * @since 0.22.9
 */
public interface ReturnForecastProjectionIndicator extends ForecastProjectionIndicator {

    /**
     * 返回由预测累积收益率所使用的表示形式。
     *
     * @return 收益率表示方式
     * @since 0.22.9
     */
    ReturnRepresentation getReturnRepresentation();
}
