/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.projection;

import org.ta4j.core.Indicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 返回一个返回数字预测预测摘要的指标。
 *
 * @since 0.22.9
 */
public interface ForecastProjectionIndicator extends Indicator<Forecast> {

    /**
     * 返回配置的预测范围。
     *
     * @return K 线中的正值范围
     * @since 0.23.1
     */
    int getHorizon();

    /**
     * 返回预测均值的点指标。
     *
     * @return 平均点预测指标
     * @since 0.22.9
     */
    default Indicator<Num> mean() {
        return new ForwardForecastIndicator(this, Forecast::mean);
    }

    /**
     * 返回预测中位数的点指标。
     *
     * @return 中位数点预测指标
     * @since 0.22.9
     */
    default Indicator<Num> median() {
        return new ForwardForecastIndicator(this, Forecast::median);
    }

    /**
     * 返回用于预测标准差的点指标。
     *
     * @return 标准差点预测指标
     * @since 0.22.9
     */
    default Indicator<Num> standardDeviation() {
        return new ForwardForecastIndicator(this, Forecast::standardDeviation);
    }

    /**
     * 返回预测分位数的点指标。
     *
     * <p>
     * 当预测不稳定或预测源未配置有效概率时，返回的指标会发出 {@link NaN#NaN} 信号。
     *
     * @param probability {@code [0, 1]} 中的分位数概率
     * @return 分位数点预测指标
     * @since 0.22.9
     */
    default Indicator<Num> quantile(double probability) {
        validateProbability(probability);
        return new ForwardForecastIndicator(this, forecast -> {
            if (!forecast.hasQuantile(probability)) {
                return NaN.NaN;
            }
            return forecast.quantile(probability);
        });
    }

    private static void validateProbability(double probability) {
        if (Double.isNaN(probability) || probability < 0d || probability > 1d) {
            throw new IllegalArgumentException("probability must be in [0, 1]");
        }
    }
}
