/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.Indicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * KalmanFilterIndicator
 * 是一个技术分析指标，它使用卡尔曼滤波器来平滑某个基础指标的值。卡尔曼滤波器是一种递归算法，可以从一系列带有噪声的测量数据中估计动态系统的状态。
 * <p>
 * 该指标特别有助于减少噪声，提高指标的信噪比，这对各种交易策略和分析都很有帮助。
 * <p>
 * 过滤器在第一个索引处初始化，具有有限的测量值和可用的处理及测量噪声。之前无法使用的输入不会产生零值的观测结果。初始化后，无法使用的输入会保持最后的可用状态，以便后续恢复。
 * <p>
 * 标量协方差更新避免了减去接近 1 的增益，并通过较大的方差进行归一化处理，以防其求和结果溢出。
 * 因此，只要预测协方差是有限值的，就可以保留正后验协方差，即使存在非常小的测量噪声，该协方差仍然可以用数值类型表示。
 * 如果预测结果超出范围，或者修正计算无法在数值序列中表示，当前结果将无法获得，过滤器将在下一个可用的观测数据中重新初始化。
 *
 * @since 0.17
 */
public class KalmanFilterIndicator extends CachedIndicator<Num> {
    private static final KalmanState INVALID_STATE = new KalmanState(NaN.NaN, NaN.NaN, false, false);

    private final Indicator<Num> indicator;
    private final Indicator<Num> processNoiseIndicator;
    private final Indicator<Num> measurementNoiseIndicator;
    private transient volatile StateIndicator stateIndicator;

    /**
     * 构建一个具有给定指标和默认噪声参数的 KalmanFilterIndicator。
     *
     * @param indicator 该指标的值将通过卡尔曼滤波器进行平滑处理
     */
    public KalmanFilterIndicator(Indicator<Num> indicator) {
        this(indicator, 1e-4, 1e-3);
    }

    /**
     * 构建一个 KalmanFilterIndicator，使用给定的指标和自定义噪声参数。这些参数控制过滤器对模型的信任程度与观测值之间的比例。
     *
     * @param indicator        该指标的值将通过卡尔曼滤波器进行平滑处理
     * @param processNoise     处理噪声参数
     * @param measurementNoise 测量噪声参数
     */
    public KalmanFilterIndicator(Indicator<Num> indicator, double processNoise, double measurementNoise) {
        this(indicator, KalmanNoiseIndicator.constant(indicator.getBarSeries(), processNoise),
                KalmanNoiseIndicator.constant(indicator.getBarSeries(), measurementNoise));
    }

    /**
     * 构建一个具有动态过程和测量噪声的 KalmanFilterIndicator。
     *
     * <p>
     * 两个噪声指标的值都取自确切的源索引。如果某个噪声值无法获取，那么该索引将无法使用，也不会污染后续有效的状态。
     *
     * @param indicator                 该指标的值将被平滑处理。
     * @param processNoiseIndicator     动态过程-噪声方差
     * @param measurementNoiseIndicator 动态测量-噪声方差
     * @since 0.23.1
     */
    public KalmanFilterIndicator(Indicator<Num> indicator, KalmanNoiseIndicator processNoiseIndicator,
            KalmanNoiseIndicator measurementNoiseIndicator) {
        super(indicator, processNoiseIndicator, measurementNoiseIndicator);
        this.indicator = indicator;
        this.processNoiseIndicator = processNoiseIndicator;
        this.measurementNoiseIndicator = measurementNoiseIndicator;
    }

    /**
     * 计算给定索引下基础指标的卡尔曼滤波值。
     *
     * @param index 用于计算卡尔曼滤波值的指数
     * @return 在给定指数时，基差指标的卡尔曼滤波值
     */
    @Override
    protected Num calculate(int index) {
        if (this.indicator.getBarSeries().getBarCount() == 0) {
            return NaN.NaN;
        }

        KalmanState state = stateIndicator().getValue(index);
        if (!state.currentValuesValid()) {
            return NaN.NaN;
        }

        return state.estimate();
    }

    /**
     * 返回该指标计算出不稳定值的 K 线数量。这通常对应于基础指标能够产生可靠结果所需的 K 线数量。
     *
     * @return 不稳定期的 K 线数量
     */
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

    private KalmanState initialState(Num measurement, boolean validMeasurement) {
        Num estimate = validMeasurement ? measurement : getBarSeries().numFactory().zero();
        // 一个占位符并不是初始化的估计值；在第一个可用的 K 线中设置种子值。
        return new KalmanState(estimate, getBarSeries().numFactory().one(), validMeasurement, validMeasurement);
    }

    private KalmanState correct(KalmanState previous, Num measurement, Num processNoise, Num measurementNoise) {
        try {
            Num predictedErrorCovariance = previous.errorCovariance().plus(processNoise);
            if (!Num.isFinite(predictedErrorCovariance)) {
                return INVALID_STATE;
            }
            boolean predictionLarger = predictedErrorCovariance.isGreaterThan(measurementNoise);
            Num innovationCovariance = predictedErrorCovariance.plus(measurementNoise);
            Num kalmanGain;
            Num errorCovariance;
            if (Num.isFinite(innovationCovariance)) {
                // 在精确的小数上下文中保留终止分割。进行减法运算
                // 只有当收益小于等于 1/2 时，R*K 才会避免取消。
                kalmanGain = predictedErrorCovariance.dividedBy(innovationCovariance);
                errorCovariance = predictionLarger ? measurementNoise.multipliedBy(kalmanGain)
                        : getBarSeries().numFactory().one().minus(kalmanGain).multipliedBy(predictedErrorCovariance);
            } else {
                Num smaller = predictionLarger ? measurementNoise : predictedErrorCovariance;
                Num larger = predictionLarger ? predictedErrorCovariance : measurementNoise;
                Num ratio = smaller.dividedBy(larger);
                Num denominator = getBarSeries().numFactory().one().plus(ratio);
                kalmanGain = (predictionLarger ? getBarSeries().numFactory().one() : ratio).dividedBy(denominator);
                // P*R/(P+R) 的计算结果不会超过总和或乘积的限制。
                errorCovariance = smaller.dividedBy(denominator);
            }
            Num estimate = previous.estimate().plus(kalmanGain.multipliedBy(measurement.minus(previous.estimate())));
            boolean stateValid = Num.isFinite(estimate) && Num.isFinite(errorCovariance)
                    && !errorCovariance.isNegative();
            return new KalmanState(estimate, errorCovariance, stateValid, stateValid);
        } catch (ArithmeticException unrepresentableCorrection) {
            return INVALID_STATE;
        }
    }

    private final class StateIndicator extends RecursiveCachedIndicator<KalmanState> {

        private StateIndicator() {
            super(KalmanFilterIndicator.this.indicator, KalmanFilterIndicator.this.processNoiseIndicator,
                    KalmanFilterIndicator.this.measurementNoiseIndicator);
        }

        @Override
        protected KalmanState calculate(int index) {
            Num current = KalmanFilterIndicator.this.indicator.getValue(index);
            Num processNoise = processNoiseIndicator.getValue(index);
            Num measurementNoise = measurementNoiseIndicator.getValue(index);
            boolean validMeasurement = Num.isFinite(current) && Num.isFinite(processNoise) && processNoise.isPositive()
                    && Num.isFinite(measurementNoise) && measurementNoise.isPositive();
            int beginIndex = getBarSeries().getBeginIndex();
            if (index <= beginIndex) {
                KalmanState initial = initialState(current, validMeasurement);
                return validMeasurement ? correct(initial, current, processNoise, measurementNoise) : initial;
            }

            KalmanState previous = getValue(index - 1);
            if (!validMeasurement) {
                return new KalmanState(previous.estimate(), previous.errorCovariance(), previous.stateValid(), false);
            }
            if (!previous.stateValid()) {
                return correct(initialState(current, true), current, processNoise, measurementNoise);
            }
            return correct(previous, current, processNoise, measurementNoise);
        }

        @Override
        public int getCountOfUnstableBars() {
            return KalmanFilterIndicator.this.getCountOfUnstableBars();
        }

    }

    private record KalmanState(Num estimate, Num errorCovariance, boolean stateValid, boolean currentValuesValid) {
    }
}
