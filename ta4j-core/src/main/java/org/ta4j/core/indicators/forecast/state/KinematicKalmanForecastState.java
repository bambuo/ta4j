/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.state;

import java.math.BigDecimal;
import java.util.Objects;

import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 采用不可变恒定速度卡尔曼状态进行价格级别预测。
 *
 * <p>
 * 协方差是对称的，因此只发布其位置方差、共享位置/速度协方差以及速度方差。稳定状态还保留了在决策索引处观察到的过程和测量噪声，因此因果N-bar
 * 投影可以保持这些数值不变，而无需读取未来的指标。
 *
 * @param index                      来源决策索引
 * @param observationCount           已整合有效测量值
 * @param isStable                   状态是否可用
 * @param position                   修正后的位置估计
 * @param velocity                   每根 K 线的正确速度估计
 * @param positionVariance           修正后的位置方差
 * @param positionVelocityCovariance 修正的位置/速度协方差
 * @param velocityVariance           修正后的速度方差
 * @param processNoise               决策索引-噪声方差
 * @param measurementNoise           决策指数测量噪声方差
 * @since 0.23.1
 */
public record KinematicKalmanForecastState(int index, int observationCount, boolean isStable, Num position,
        Num velocity, Num positionVariance, Num positionVelocityCovariance, Num velocityVariance, Num processNoise,
        Num measurementNoise) implements ForecastState {

    /**
     * 创建并验证一个运动学状态。
     *
     * @since 0.23.1
     */
    public KinematicKalmanForecastState {
        if (index < 0) {
            throw new IllegalArgumentException("index must be >= 0");
        }
        if (observationCount < 0) {
            throw new IllegalArgumentException("observationCount must be >= 0");
        }
        position = Objects.requireNonNull(position, "position must not be null");
        velocity = Objects.requireNonNull(velocity, "velocity must not be null");
        positionVariance = Objects.requireNonNull(positionVariance, "positionVariance must not be null");
        positionVelocityCovariance = Objects.requireNonNull(positionVelocityCovariance,
                "positionVelocityCovariance must not be null");
        velocityVariance = Objects.requireNonNull(velocityVariance, "velocityVariance must not be null");
        processNoise = Objects.requireNonNull(processNoise, "processNoise must not be null");
        measurementNoise = Objects.requireNonNull(measurementNoise, "measurementNoise must not be null");
        if (isStable) {
            if (observationCount == 0) {
                throw new IllegalArgumentException("stable state must include at least one observation");
            }
            NumFactory numFactory = position.getNumFactory();
            position = normalize(position, numFactory, "position");
            velocity = normalize(velocity, numFactory, "velocity");
            positionVariance = requireNonNegative(normalize(positionVariance, numFactory, "positionVariance"),
                    "positionVariance");
            positionVelocityCovariance = normalize(positionVelocityCovariance, numFactory,
                    "positionVelocityCovariance");
            velocityVariance = requireNonNegative(normalize(velocityVariance, numFactory, "velocityVariance"),
                    "velocityVariance");
            BigDecimal varianceProduct = positionVariance.bigDecimalValue()
                    .multiply(velocityVariance.bigDecimalValue());
            BigDecimal covarianceSquare = positionVelocityCovariance.bigDecimalValue()
                    .multiply(positionVelocityCovariance.bigDecimalValue());
            if (varianceProduct.compareTo(covarianceSquare) < 0) {
                throw new IllegalArgumentException("covariance must be positive semidefinite");
            }
            processNoise = requirePositive(normalize(processNoise, numFactory, "processNoise"), "processNoise");
            measurementNoise = requirePositive(normalize(measurementNoise, numFactory, "measurementNoise"),
                    "measurementNoise");
        } else if (!position.isNaN() || !velocity.isNaN() || !positionVariance.isNaN()
                || !positionVelocityCovariance.isNaN() || !velocityVariance.isNaN() || !processNoise.isNaN()
                || !measurementNoise.isNaN()) {
            throw new IllegalArgumentException("unstable state must use NaN numeric values");
        }
    }

    /**
     * 创建稳定的运动状态。
     *
     * @return 验证过的稳定状态
     * @since 0.23.1
     */
    public static KinematicKalmanForecastState stable(int index, int observationCount, Num position, Num velocity,
            Num positionVariance, Num positionVelocityCovariance, Num velocityVariance, Num processNoise,
            Num measurementNoise) {
        return new KinematicKalmanForecastState(index, observationCount, true, position, velocity, positionVariance,
                positionVelocityCovariance, velocityVariance, processNoise, measurementNoise);
    }

    /**
     * 在保留观测源的情况下，创建一种不可用状态。
     *
     * @param index            来源决策索引
     * @param observationCount 已整合有效测量值
     * @return 不可用状态
     * @since 0.23.1
     */
    public static KinematicKalmanForecastState unstable(int index, int observationCount) {
        return new KinematicKalmanForecastState(index, observationCount, false, NaN.NaN, NaN.NaN, NaN.NaN, NaN.NaN,
                NaN.NaN, NaN.NaN, NaN.NaN);
    }

    private static Num normalize(Num value, NumFactory numFactory, String fieldName) {
        if (!Num.isFinite(value)) {
            throw new IllegalArgumentException(fieldName + " must be finite");
        }
        Num normalized = numFactory.numOf(value.bigDecimalValue());
        if (!Num.isFinite(normalized) || normalized.isZero() && !value.isZero()) {
            throw new IllegalArgumentException(fieldName + " cannot be represented by the position NumFactory");
        }
        return normalized;
    }

    private static Num requirePositive(Num value, String fieldName) {
        if (!value.isPositive()) {
            throw new IllegalArgumentException(fieldName + " must be > 0");
        }
        return value;
    }

    private static Num requireNonNegative(Num value, String fieldName) {
        if (value.isNegative()) {
            throw new IllegalArgumentException(fieldName + " must be >= 0");
        }
        return value;
    }
}
