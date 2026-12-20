/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.apache.commons.math3.distribution.NormalDistribution;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.forecast.projection.Forecast;
import org.ta4j.core.indicators.forecast.projection.ForecastProjectionIndicator;
import org.ta4j.core.indicators.forecast.projection.ForecastSupport;
import org.ta4j.core.indicators.forecast.state.ForecastStateIndicator;
import org.ta4j.core.indicators.forecast.state.KinematicKalmanForecastState;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 将恒定速度卡尔曼状态转换为N 条柱状价格分布。
 *
 * <p>
 * 每个实例都有一个固定的正视野，与 {@link ForecastProjectionIndicator#getHorizon()}
 * 相匹配。多个视野可以共享一个缓存的
 * {@link KinematicKalmanForecastStateIndicator}。该投影不显示任何未来的源值：在决策索引处观察到的处理和测量噪声在配置的视野范围内保持不变。
 *
 * <p>
 * 返回的解析高斯分布描述了未来观测到的数值。其方差包括传播后的修正状态协方差、累积的对角过程噪声，以及到期时的一个测量噪声项。
 *
 * @since 0.23.1
 */
public final class KinematicKalmanPriceForecastIndicator extends CachedIndicator<Forecast>
        implements ForecastProjectionIndicator {

    private static final String SUPPORT_ASSUMPTION = "linear-gaussian-kalman-observation";
    private static final double[] DEFAULT_QUANTILE_Z_SCORES = Forecast.DEFAULT_QUANTILE_PROBABILITIES.stream()
            .mapToDouble(new NormalDistribution(0d, 1d)::inverseCumulativeProbability)
            .toArray();

    private final ForecastStateIndicator<KinematicKalmanForecastState> stateIndicator;
    private final int horizon;

    /**
     * 创建单根 K 线的价格预测
     *
     * @param stateIndicator 动态状态源
     * @since 0.23.1
     */
    public KinematicKalmanPriceForecastIndicator(ForecastStateIndicator<KinematicKalmanForecastState> stateIndicator) {
        this(stateIndicator, 1);
    }

    /**
     * 创建N 型 K 线价格预测。
     *
     * @param stateIndicator 动态状态源
     * @param horizon        K 线中的正值范围
     * @since 0.23.1
     */
    public KinematicKalmanPriceForecastIndicator(ForecastStateIndicator<KinematicKalmanForecastState> stateIndicator,
            int horizon) {
        super(requireKinematicStates(stateIndicator));
        if (horizon < 1) {
            throw new IllegalArgumentException("horizon must be > 0");
        }
        this.stateIndicator = stateIndicator;
        this.horizon = horizon;
    }

    /**
     * 通用擦除功能允许描述符重建通过任何预测状态指标；拒绝那些声明状态类型不是运动学类型的指标，而不是在之后以
     * {@link ClassCastException} 失败。
     */
    private static ForecastStateIndicator<KinematicKalmanForecastState> requireKinematicStates(
            ForecastStateIndicator<KinematicKalmanForecastState> stateIndicator) {
        Objects.requireNonNull(stateIndicator, "stateIndicator must not be null");
        Class<?> stateType = declaredStateType(stateIndicator.getClass());
        if (stateType != null && !KinematicKalmanForecastState.class.isAssignableFrom(stateType)) {
            throw new IllegalArgumentException(
                    "stateIndicator must produce KinematicKalmanForecastState but produces " + stateType.getName());
        }
        return stateIndicator;
    }

    /**
     * @return 具体状态类类型与 {@link ForecastStateIndicator} 的类型参数绑定，或者当它未绑定到具体类时，则与
     *         {@code null} 绑定。
     */
    static Class<?> declaredStateType(Class<?> type) {
        Type stateType = boundStateType(type, Map.of());
        if (stateType instanceof ParameterizedType parameterized) {
            stateType = parameterized.getRawType();
        }
        return stateType instanceof Class<?> stateClass ? stateClass : null;
    }

    private static Type boundStateType(Type type, Map<TypeVariable<?>, Type> outerBindings) {
        Class<?> raw;
        Map<TypeVariable<?>, Type> bindings = new HashMap<>();
        if (type instanceof Class<?> clazz) {
            raw = clazz;
        } else if (type instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> clazz) {
            raw = clazz;
            TypeVariable<?>[] parameters = clazz.getTypeParameters();
            Type[] arguments = parameterized.getActualTypeArguments();
            for (int i = 0; i < parameters.length; i++) {
                Type argument = arguments[i];
                bindings.put(parameters[i],
                        argument instanceof TypeVariable<?> variable ? outerBindings.getOrDefault(variable, variable)
                                : argument);
            }
        } else {
            return null;
        }
        if (raw == ForecastStateIndicator.class) {
            return bindings.get(raw.getTypeParameters()[0]);
        }
        if (!ForecastStateIndicator.class.isAssignableFrom(raw)) {
            return null;
        }
        for (Type supertype : raw.getGenericInterfaces()) {
            Type stateType = boundStateType(supertype, bindings);
            if (stateType != null) {
                return stateType;
            }
        }
        return boundStateType(raw.getGenericSuperclass(), bindings);
    }

    @Override
    protected Forecast calculate(int index) {
        KinematicKalmanForecastState state = stateIndicator.getValue(index);
        if (state == null || !state.isStable() || state.index() != index) {
            return Forecast.unstable(index, horizon);
        }
        NumFactory numFactory = getBarSeries().numFactory();
        Num horizonValue = numFactory.numOf(horizon);
        Num mean = state.position().plus(state.velocity().multipliedBy(horizonValue));
        Num variance = projectedObservationVariance(state, horizonValue, numFactory);
        if (!Num.isFinite(mean) || !Num.isFinite(variance) || variance.isNegative()) {
            return Forecast.unstable(index, horizon);
        }
        Num standardDeviation = variance.isZero() ? numFactory.zero() : variance.sqrt();
        if (!Num.isFinite(standardDeviation)) {
            return Forecast.unstable(index, horizon);
        }

        Map<Double, Num> quantiles = new LinkedHashMap<>();
        for (int quantileIndex = 0; quantileIndex < Forecast.DEFAULT_QUANTILE_PROBABILITIES.size(); quantileIndex++) {
            double probability = Forecast.DEFAULT_QUANTILE_PROBABILITIES.get(quantileIndex);
            Num zScore = numFactory.numOf(DEFAULT_QUANTILE_Z_SCORES[quantileIndex]);
            Num quantile = mean.plus(standardDeviation.multipliedBy(zScore));
            if (Num.isFinite(quantile)) {
                quantiles.put(probability, quantile);
            }
        }
        try {
            return Forecast.builder(index, horizon, numFactory, ForecastSupport.analytic(SUPPORT_ASSUMPTION))
                    .mean(mean)
                    .median(mean)
                    .standardDeviation(standardDeviation)
                    .quantiles(quantiles)
                    .build();
        } catch (IllegalArgumentException | ArithmeticException unrepresentable) {
            return Forecast.unstable(index, horizon);
        }
    }

    @Override
    public Forecast getValue(int index) {
        if (index >= 0 && index < getBarSeries().getRemovedBarsCount()) {
            return Forecast.unstable(index, horizon);
        }
        return super.getValue(index);
    }

    @Override
    public int getCountOfUnstableBars() {
        return stateIndicator.getCountOfUnstableBars();
    }

    @Override
    public int getHorizon() {
        return horizon;
    }

    private Num projectedObservationVariance(KinematicKalmanForecastState state, Num horizonValue,
            NumFactory numFactory) {
        Num twoHorizon = horizonValue.multipliedBy(numFactory.two());
        Num propagatedStateVariance = state.positionVariance()
                .plus(state.positionVelocityCovariance().multipliedBy(twoHorizon))
                .plus(state.velocityVariance().multipliedBy(horizonValue.multipliedBy(horizonValue)));

        Num horizonMinusOne = horizonValue.minus(numFactory.one());
        Num twoHorizonMinusOne = twoHorizon.minus(numFactory.one());
        Num squareSum = horizonMinusOne.multipliedBy(horizonValue)
                .multipliedBy(twoHorizonMinusOne)
                .dividedBy(numFactory.numOf(6));
        Num processMultiplier = horizonValue.plus(squareSum);
        return propagatedStateVariance.plus(state.processNoise().multipliedBy(processMultiplier))
                .plus(state.measurementNoise());
    }
}
