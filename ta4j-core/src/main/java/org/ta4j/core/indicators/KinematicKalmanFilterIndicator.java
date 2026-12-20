/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.forecast.KinematicKalmanForecastStateIndicator;
import org.ta4j.core.indicators.forecast.KinematicKalmanPriceForecastIndicator;
import org.ta4j.core.indicators.forecast.state.ForecastStateIndicator;
import org.ta4j.core.indicators.forecast.state.KinematicKalmanForecastState;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 修正后的恒定速度卡尔曼状态估计器的视图。
 *
 * <p>
 * {@link #getValue(int)} 与 {@link KalmanFilterIndicator} 具有相同的 K
 * 线语义：在观察该索引的源值后，返回位置估计值。对于参与 ta4j 预测框架的因果N 根 K 线价格分布，应使用
 * {@link #forecast(int)}。
 *
 * @since 0.23.1
 */
public final class KinematicKalmanFilterIndicator extends CachedIndicator<Num> {

    private final ForecastStateIndicator<KinematicKalmanForecastState> stateIndicator;

    /**
     * 使用标量卡尔曼滤波算法生成过滤器。
     *
     * @param indicator 观测到的数值来源
     * @since 0.23.1
     */
    public KinematicKalmanFilterIndicator(Indicator<Num> indicator) {
        this(new KinematicKalmanForecastStateIndicator(indicator));
    }

    /**
     * 使用恒定噪声方差创建过滤器。
     *
     * @param indicator        观测到的数值来源
     * @param processNoise     有限的、正的流程-噪声方差
     * @param measurementNoise 有限的、正的测量-噪声方差
     * @since 0.23.1
     */
    public KinematicKalmanFilterIndicator(Indicator<Num> indicator, double processNoise, double measurementNoise) {
        this(new KinematicKalmanForecastStateIndicator(indicator, processNoise, measurementNoise));
    }

    /**
     * 利用动态噪声方差创建过滤器。
     *
     * @param indicator                 观测到的数值来源
     * @param processNoiseIndicator     动态过程-噪声方差
     * @param measurementNoiseIndicator 动态测量-噪声方差
     * @since 0.23.1
     */
    public KinematicKalmanFilterIndicator(Indicator<Num> indicator, KalmanNoiseIndicator processNoiseIndicator,
            KalmanNoiseIndicator measurementNoiseIndicator) {
        this(new KinematicKalmanForecastStateIndicator(indicator, processNoiseIndicator, measurementNoiseIndicator));
    }

    /**
     * 在可重复使用的状态源上创建一个修正后的位置视图。
     *
     * @param stateIndicator 动态状态源
     * @since 0.23.1
     */
    public KinematicKalmanFilterIndicator(ForecastStateIndicator<KinematicKalmanForecastState> stateIndicator) {
        super(Objects.requireNonNull(stateIndicator, "stateIndicator must not be null"));
        this.stateIndicator = stateIndicator;
    }

    @Override
    protected Num calculate(int index) {
        KinematicKalmanForecastState state = stateIndicator.getValue(index);
        return state != null && state.isStable() && state.index() == index ? state.position() : NaN.NaN;
    }

    @Override
    public int getCountOfUnstableBars() {
        return stateIndicator.getCountOfUnstableBars();
    }

    /**
     * 创建一个单 K 线价格预测，重用该过滤器的缓存状态。
     *
     * @return 单根 K 线价格预测
     * @since 0.23.1
     */
    public KinematicKalmanPriceForecastIndicator forecast() {
        return forecast(1);
    }

    /**
     * 复用当前滤波器的缓存状态，预测未来 N 根 K 线后的价格。
     *
     * @param horizon K 线中的正值范围
     * @return 配置的价格预测
     * @since 0.23.1
     */
    public KinematicKalmanPriceForecastIndicator forecast(int horizon) {
        return new KinematicKalmanPriceForecastIndicator(stateIndicator, horizon);
    }
}
