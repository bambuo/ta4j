/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.projection;

import java.util.Objects;
import java.util.function.Function;

import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 将预测摘要指标转换为点预测指标。
 *
 * @since 0.22.9
 */
public class ForwardForecastIndicator extends CachedIndicator<Num> {

    private final ForecastProjectionIndicator forecastIndicator;
    private final Function<Forecast, Num> valueResolver;

    /**
     * 构造方法。
     *
     * @param forecastIndicator 来源预测预测指标。
     * @param valueResolver     解析器用于从稳定的预测中得出一个点值
     * @since 0.22.9
     */
    public ForwardForecastIndicator(ForecastProjectionIndicator forecastIndicator,
            Function<Forecast, Num> valueResolver) {
        super(Objects.requireNonNull(forecastIndicator, "forecastIndicator must not be null"));
        this.forecastIndicator = forecastIndicator;
        this.valueResolver = Objects.requireNonNull(valueResolver, "valueResolver must not be null");
    }

    @Override
    protected Num calculate(int index) {
        Forecast forecast = forecastIndicator.getValue(index);
        if (forecast == null || forecast.decisionIndex() != index
                || forecast.horizon() != forecastIndicator.getHorizon() || !forecast.isStable()) {
            return NaN.NaN;
        }
        Num value = valueResolver.apply(forecast);
        if (!Num.isFinite(value)) {
            return NaN.NaN;
        }
        return value;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.9
     */
    @Override
    public int getCountOfUnstableBars() {
        return forecastIndicator.getCountOfUnstableBars();
    }
}
