/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast;

import java.math.BigDecimal;
import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.KalmanNoiseIndicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.indicators.forecast.state.ForecastStateIndicator;
import org.ta4j.core.indicators.forecast.state.KinematicKalmanForecastState;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 从数值源估计一个不可变的恒定速度卡尔曼状态。
 *
 * <p>
 * 状态向量为 {@code [position, velocity]}，有一根 K 线转换到
 * {@code position' = position + velocity}。仅观察到位置信息。过程噪声在位置和速度上呈对角线分布，而测量噪声则适用于已观测到的位置。无效的源值或噪声值只会使该索引不可用；最后一个可用的状态仍可用于后续恢复。
 * 在第一个可用的观测结果之前，状态保持未初始化状态。第一个可用的观测结果将位置初始化为测量值，速度初始化为零，并采用正常的初始协方差更新方式，即使在没有可用的前缀情况下也是如此。
 *
 * <p>
 * 状态按索引进行缓存，因此晚于、反向和随机的历史数据读取不会修改或重新加载任何一个共享的过滤器实例。
 *
 * @since 0.23.1
 */
public final class KinematicKalmanForecastStateIndicator extends CachedIndicator<KinematicKalmanForecastState>
        implements ForecastStateIndicator<KinematicKalmanForecastState> {

    private final Indicator<Num> indicator;
    private final Indicator<Num> processNoiseIndicator;
    private final Indicator<Num> measurementNoiseIndicator;
    private transient volatile StateIndicator stateIndicator;

    /**
     * 使用标量卡尔曼算法创建状态估计器。
     *
     * @param indicator 观测到的数值来源
     * @since 0.23.1
     */
    public KinematicKalmanForecastStateIndicator(Indicator<Num> indicator) {
        this(indicator, 1e-4, 1e-3);
    }

    /**
     * 使用恒定的噪声方差来创建状态估计器。
     *
     * @param indicator        观测到的数值来源
     * @param processNoise     有限的、正的流程-噪声方差
     * @param measurementNoise 有限的、正的测量-噪声方差
     * @since 0.23.1
     */
    public KinematicKalmanForecastStateIndicator(Indicator<Num> indicator, double processNoise,
            double measurementNoise) {
        this(indicator,
                KalmanNoiseIndicator.constant(
                        Objects.requireNonNull(indicator, "indicator must not be null").getBarSeries(), processNoise),
                KalmanNoiseIndicator.constant(indicator.getBarSeries(), measurementNoise));
    }

    /**
     * 利用动态噪声方差创建状态估计器。
     *
     * @param indicator                 观测到的数值来源
     * @param processNoiseIndicator     动态过程-噪声方差
     * @param measurementNoiseIndicator 动态测量-噪声方差
     * @since 0.23.1
     */
    public KinematicKalmanForecastStateIndicator(Indicator<Num> indicator, KalmanNoiseIndicator processNoiseIndicator,
            KalmanNoiseIndicator measurementNoiseIndicator) {
        super(indicator, processNoiseIndicator, measurementNoiseIndicator);
        this.indicator = indicator;
        this.processNoiseIndicator = processNoiseIndicator;
        this.measurementNoiseIndicator = measurementNoiseIndicator;
    }

    @Override
    protected KinematicKalmanForecastState calculate(int index) {
        State state = stateIndicator().getValue(index);
        if (!state.currentValuesValid()) {
            return KinematicKalmanForecastState.unstable(index, state.observationCount());
        }
        try {
            return KinematicKalmanForecastState.stable(index, state.observationCount(), state.position(),
                    state.velocity(), state.positionVariance(), state.positionVelocityCovariance(),
                    state.velocityVariance(), state.processNoise(), state.measurementNoise());
        } catch (IllegalArgumentException | ArithmeticException unrepresentable) {
            return KinematicKalmanForecastState.unstable(index, state.observationCount());
        }
    }

    @Override
    public KinematicKalmanForecastState getValue(int index) {
        if (index >= 0 && index < getBarSeries().getRemovedBarsCount()) {
            return KinematicKalmanForecastState.unstable(index, 0);
        }
        return super.getValue(index);
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(indicator.getCountOfUnstableBars(), Math.max(processNoiseIndicator.getCountOfUnstableBars(),
                measurementNoiseIndicator.getCountOfUnstableBars()));
    }

    private StateIndicator stateIndicator() {
        StateIndicator current = stateIndicator;
        if (current == null) {
            synchronized (this) {
                current = stateIndicator;
                if (current == null) {
                    current = new StateIndicator();
                    stateIndicator = current;
                }
            }
        }
        return current;
    }

    private State initialState(Num measurement, Num processNoise, Num measurementNoise) {
        NumFactory numFactory = getBarSeries().numFactory();
        Num one = numFactory.one();
        Num priorVariance = one.plus(processNoise);
        Num innovationVariance = priorVariance.plus(measurementNoise);
        Num positionGain = priorVariance.dividedBy(innovationVariance);
        Num positionVariance = one.minus(positionGain).multipliedBy(priorVariance);
        boolean stateValid = isUsableState(measurement, numFactory.zero(), positionVariance, numFactory.zero(),
                priorVariance);
        return new State(measurement, numFactory.zero(), positionVariance, numFactory.zero(), priorVariance,
                processNoise, measurementNoise, 1, stateValid, stateValid);
    }

    private State update(State previous, Num measurement, Num processNoise, Num measurementNoise) {
        NumFactory numFactory = getBarSeries().numFactory();
        Num one = numFactory.one();
        Num two = numFactory.two();

        Num predictedPosition = previous.position().plus(previous.velocity());
        Num predictedPositionVariance = previous.positionVariance()
                .plus(previous.positionVelocityCovariance().multipliedBy(two))
                .plus(previous.velocityVariance())
                .plus(processNoise);
        Num predictedCovariance = previous.positionVelocityCovariance().plus(previous.velocityVariance());
        Num predictedVelocityVariance = previous.velocityVariance().plus(processNoise);

        Num innovationVariance = predictedPositionVariance.plus(measurementNoise);
        Num positionGain = predictedPositionVariance.dividedBy(innovationVariance);
        Num velocityGain = predictedCovariance.dividedBy(innovationVariance);
        Num innovation = measurement.minus(predictedPosition);
        Num position = predictedPosition.plus(positionGain.multipliedBy(innovation));
        Num velocity = previous.velocity().plus(velocityGain.multipliedBy(innovation));

        Num oneMinusPositionGain = one.minus(positionGain);
        Num positionVariance = oneMinusPositionGain.multipliedBy(oneMinusPositionGain)
                .multipliedBy(predictedPositionVariance)
                .plus(positionGain.multipliedBy(positionGain).multipliedBy(measurementNoise));
        Num covariance = oneMinusPositionGain
                .multipliedBy(predictedCovariance.minus(velocityGain.multipliedBy(predictedPositionVariance)))
                .plus(positionGain.multipliedBy(velocityGain).multipliedBy(measurementNoise));
        Num velocityVariance = velocityGain.multipliedBy(velocityGain)
                .multipliedBy(predictedPositionVariance)
                .minus(velocityGain.multipliedBy(predictedCovariance).multipliedBy(two))
                .plus(predictedVelocityVariance)
                .plus(velocityGain.multipliedBy(velocityGain).multipliedBy(measurementNoise));
        boolean stateValid = isUsableState(position, velocity, positionVariance, covariance, velocityVariance);
        return new State(position, velocity, positionVariance, covariance, velocityVariance, processNoise,
                measurementNoise, previous.observationCount() + 1, stateValid, stateValid);
    }

    private static boolean isUsableState(Num position, Num velocity, Num positionVariance, Num covariance,
            Num velocityVariance) {
        if (!Num.isFinite(position) || !Num.isFinite(velocity) || !Num.isFinite(positionVariance)
                || positionVariance.isNegative() || !Num.isFinite(covariance) || !Num.isFinite(velocityVariance)
                || velocityVariance.isNegative()) {
            return false;
        }
        BigDecimal varianceProduct = positionVariance.bigDecimalValue().multiply(velocityVariance.bigDecimalValue());
        BigDecimal covarianceSquare = covariance.bigDecimalValue().multiply(covariance.bigDecimalValue());
        return varianceProduct.compareTo(covarianceSquare) >= 0;
    }

    private final class StateIndicator extends RecursiveCachedIndicator<State> {

        private StateIndicator() {
            super(KinematicKalmanForecastStateIndicator.this.indicator,
                    KinematicKalmanForecastStateIndicator.this.processNoiseIndicator,
                    KinematicKalmanForecastStateIndicator.this.measurementNoiseIndicator);
        }

        @Override
        protected State calculate(int index) {
            Num measurement = indicator.getValue(index);
            Num processNoise = processNoiseIndicator.getValue(index);
            Num measurementNoise = measurementNoiseIndicator.getValue(index);
            boolean valid = Num.isFinite(measurement) && Num.isFinite(processNoise) && processNoise.isPositive()
                    && Num.isFinite(measurementNoise) && measurementNoise.isPositive();
            int beginIndex = getBarSeries().getBeginIndex();
            if (index <= beginIndex) {
                if (valid) {
                    return initialState(measurement, processNoise, measurementNoise);
                }
                NumFactory numFactory = getBarSeries().numFactory();
                // 目前还没有任何观测数据初始化此占位符。
                return new State(numFactory.zero(), numFactory.zero(), numFactory.one(), numFactory.zero(),
                        numFactory.one(), processNoise, measurementNoise, 0, false, false);
            }

            State previous = super.getValue(index - 1);
            if (!valid) {
                return new State(previous.position(), previous.velocity(), previous.positionVariance(),
                        previous.positionVelocityCovariance(), previous.velocityVariance(), processNoise,
                        measurementNoise, previous.observationCount(), previous.stateValid(), false);
            }
            if (!previous.stateValid()) {
                return initialState(measurement, processNoise, measurementNoise);
            }
            return update(previous, measurement, processNoise, measurementNoise);
        }

        @Override
        public int getCountOfUnstableBars() {
            return KinematicKalmanForecastStateIndicator.this.getCountOfUnstableBars();
        }

    }

    private record State(Num position, Num velocity, Num positionVariance, Num positionVelocityCovariance,
            Num velocityVariance, Num processNoise, Num measurementNoise, int observationCount, boolean stateValid,
            boolean currentValuesValid) {
    }
}
