/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.ReturnIndicator;
import org.ta4j.core.indicators.forecast.state.ReturnForecastState;
import org.ta4j.core.indicators.forecast.state.ReturnForecastStateIndicator;
import org.ta4j.core.indicators.forecast.state.ReturnMoments;
import org.ta4j.core.indicators.forecast.state.RoughVolatilityForecastState;
import org.ta4j.core.indicators.statistics.HurstExponentIndicator;
import org.ta4j.core.indicators.statistics.VarianceIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 估计对数收益率的矩、粗糙度、对数波动率变化性，以及累积分数水平方差的时变结构。
 *
 * <p>
 * 最短的操作路径使用了 60 个观测点的 EWMA 汇总、120 根 K 线的粗糙度窗口、60 根 K 线的成交量记录窗口，以及五个预测周期：
 *
 * <pre>{@code
 * RoughVolatilityForecastStateIndicator states = new RoughVolatilityForecastStateIndicator(logReturns);
 * }</pre>
 *
 * <p>
 * 高级构建方式改变了模型的假设，但并未重复原有的语义返回源。
 *
 * <pre>{@code
 * RoughVolatilityForecastStateIndicator states = RoughVolatilityForecastStateIndicator.builder(logReturns)
 *         .initializationBarCount(90)
 *         .decayFactor(0.97)
 *         .roughnessWindow(180)
 *         .volOfVolWindow(90)
 *         .horizon(10)
 *         .build();
 * }</pre>
 *
 * <p>
 * 对 {@code log(abs(return) + 1e-8)} 在滞后 1 至 10 期时的对数变异函数值做回归，估算粗糙度。 有界 Hurst
 * 估计会产生累积时间范围方差 {@code currentVariance * horizon^(2 * H)}。 原始转换仅限于回归和分数指数边界。
 * 在所有配置好的窗口完成且有限之前，该状态将保持不稳定。 非有限收益率会导致每个受影响的滚动窗口无法使用；后续的干净窗口会自动恢复。
 * 输出的时间差结构在每个状态上限制为 100,000 个步骤。
 *
 * @since 0.23.1
 */
public final class RoughVolatilityForecastStateIndicator extends CachedIndicator<RoughVolatilityForecastState>
        implements ReturnForecastStateIndicator<RoughVolatilityForecastState> {

    private static final double PROXY_EPSILON = 1e-8d;
    private static final double MIN_HURST = 0.01d;
    private static final double MAX_HURST = 0.49d;
    /**
     * 针对每个状态的时间序列方差结构，设置了内存感知的边界。每个条目都是堆分配的数值类型，因此，如果边界没有限制，那么在任何预测工作验证运行之前，每个步骤将分配一个条目。
     */
    static final int MAX_HORIZON_VARIANCE_STEPS = 100_000;

    private final ReturnIndicator returnIndicator;
    private final int initializationBarCount;
    private final double decayFactor;
    private final EwmaReturnForecastStateIndicator.DriftMode driftMode;
    private final int roughnessWindow;
    private final int volOfVolWindow;
    private final int horizon;
    private final transient EwmaReturnForecastStateIndicator momentIndicator;
    private final transient LogVolatilityProxyIndicator proxyIndicator;
    private final transient HurstExponentIndicator hurstExponentIndicator;
    private final transient VarianceIndicator proxyVarianceIndicator;

    /**
     * 使用默认操作符创建粗略的波动率状态。
     *
     * @param returnIndicator 对数收益率数据源
     * @since 0.23.1
     */
    public RoughVolatilityForecastStateIndicator(ReturnIndicator returnIndicator) {
        this(builder(returnIndicator));
    }

    RoughVolatilityForecastStateIndicator(ReturnIndicator returnIndicator, int initializationBarCount,
            double decayFactor, EwmaReturnForecastStateIndicator.DriftMode driftMode, int roughnessWindow,
            int volOfVolWindow, int horizon) {
        this(builder(returnIndicator).initializationBarCount(initializationBarCount)
                .decayFactor(decayFactor)
                .driftMode(driftMode)
                .roughnessWindow(roughnessWindow)
                .volOfVolWindow(volOfVolWindow)
                .horizon(horizon));
    }

    private RoughVolatilityForecastStateIndicator(Builder builder) {
        super(validatedReturnIndicator(builder));
        this.returnIndicator = builder.returnIndicator;
        this.initializationBarCount = builder.initializationBarCount;
        this.decayFactor = builder.decayFactor;
        this.driftMode = builder.driftMode;
        this.roughnessWindow = builder.roughnessWindow;
        this.volOfVolWindow = builder.volOfVolWindow;
        this.horizon = builder.horizon;
        this.momentIndicator = new EwmaReturnForecastStateIndicator(returnIndicator, builder.initializationBarCount,
                builder.decayFactor, builder.driftMode);
        this.proxyIndicator = new LogVolatilityProxyIndicator(returnIndicator);
        this.hurstExponentIndicator = new HurstExponentIndicator(proxyIndicator, builder.roughnessWindow);
        this.proxyVarianceIndicator = VarianceIndicator.ofPopulation(proxyIndicator, builder.volOfVolWindow);
    }

    /**
     * 启动高级波动预测工具。
     *
     * @param returnIndicator 对数收益率数据源
     * @return 具有操作符默认值的构建器
     * @since 0.23.1
     */
    public static Builder builder(ReturnIndicator returnIndicator) {
        return new Builder(returnIndicator);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    public ReturnIndicator getReturnIndicator() {
        return returnIndicator;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    public ReturnRepresentation getReturnRepresentation() {
        return ReturnRepresentation.LOG;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    public RoughVolatilityForecastState getValue(int index) {
        if (index >= 0 && index < getBarSeries().getRemovedBarsCount()) {
            return RoughVolatilityForecastState.unstable(index, 0);
        }
        return super.getValue(index);
    }

    @Override
    protected RoughVolatilityForecastState calculate(int index) {
        ReturnForecastState baseState = momentIndicator.getValue(index);
        int observationCount = baseState.observationCount();
        if (index < getCountOfUnstableBars() || !baseState.isStable()) {
            return RoughVolatilityForecastState.unstable(index, observationCount);
        }

        double hurst = estimateHurst(index);
        Num proxyVariance = proxyVarianceIndicator.getValue(index);
        if (!Double.isFinite(hurst) || !Num.isFinite(proxyVariance) || proxyVariance.isNegative()) {
            return RoughVolatilityForecastState.unstable(index, observationCount);
        }

        NumFactory numFactory = getBarSeries().numFactory();
        Num roughnessHurst = normalizedHurst(hurst, numFactory);
        Num volOfVol = proxyVariance.isZero() ? numFactory.zero() : proxyVariance.sqrt();
        double normalizedHurst = finitePrimitive(roughnessHurst);
        List<Num> horizonVariances = horizonVariances(baseState.variance(), normalizedHurst, numFactory);
        if (!Num.isFinite(roughnessHurst) || !Double.isFinite(normalizedHurst) || !Num.isFinite(volOfVol)
                || horizonVariances.isEmpty()) {
            return RoughVolatilityForecastState.unstable(index, observationCount);
        }

        try {
            ReturnMoments moments = ReturnMoments.stable(index, observationCount, ReturnRepresentation.LOG,
                    baseState.mean(), baseState.drift(), baseState.variance());
            return RoughVolatilityForecastState.stable(moments, roughnessHurst, volOfVol, horizonVariances);
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return RoughVolatilityForecastState.unstable(index, observationCount);
        }
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    public int getCountOfUnstableBars() {
        return Math.max(momentIndicator.getCountOfUnstableBars(), Math
                .max(hurstExponentIndicator.getCountOfUnstableBars(), proxyVarianceIndicator.getCountOfUnstableBars()));
    }

    private double estimateHurst(int index) {
        double hurst = finitePrimitive(hurstExponentIndicator.getValue(index));
        return Double.isFinite(hurst) ? Math.max(MIN_HURST, Math.min(MAX_HURST, hurst)) : Double.NaN;
    }

    private List<Num> horizonVariances(Num currentVariance, double hurst, NumFactory numFactory) {
        if (!Num.isFinite(currentVariance) || currentVariance.isNegative()) {
            return List.of();
        }
        List<Num> result = new ArrayList<>(horizon);
        result.add(currentVariance);
        for (int step = 2; step <= horizon; step++) {
            double factor = Math.pow(step, 2d * hurst);
            if (!Double.isFinite(factor)) {
                return List.of();
            }
            Num variance = currentVariance.multipliedBy(numFactory.numOf(factor));
            if (!Num.isFinite(variance) || variance.isNegative() || (variance.isZero() && !currentVariance.isZero())) {
                return List.of();
            }
            result.add(variance);
        }
        return List.copyOf(result);
    }

    private static Num normalizedHurst(double hurst, NumFactory numFactory) {
        Num upperBound = numFactory.numOf(0.5d);
        for (int decrement = 0; decrement <= 48; decrement++) {
            double candidate = Math.max(MIN_HURST, hurst - decrement * MIN_HURST);
            Num normalized = numFactory.numOf(candidate);
            if (Num.isFinite(normalized) && normalized.isPositive() && normalized.isLessThan(upperBound)) {
                return normalized;
            }
        }
        return NaN.NaN;
    }

    private static double finitePrimitive(Num value) {
        if (!Num.isFinite(value)) {
            return Double.NaN;
        }
        double primitive = value.doubleValue();
        return Double.isFinite(primitive) && (primitive != 0d || value.isZero()) ? primitive : Double.NaN;
    }

    private static ReturnIndicator validatedReturnIndicator(Builder builder) {
        builder.validate();
        return builder.returnIndicator;
    }

    /**
     * 高级波动率设置构建器。
     *
     * @since 0.23.1
     */
    public static final class Builder {

        private final ReturnIndicator returnIndicator;
        private int initializationBarCount = 60;
        private double decayFactor = 0.94d;
        private EwmaReturnForecastStateIndicator.DriftMode driftMode = EwmaReturnForecastStateIndicator.DriftMode.ZERO;
        private int roughnessWindow = 120;
        private int volOfVolWindow = 60;
        private int horizon = 5;

        private Builder(ReturnIndicator returnIndicator) {
            this.returnIndicator = Objects.requireNonNull(returnIndicator, "returnIndicator must not be null");
        }

        /**
         * 设置 EWMA 初始化观察计数。
         *
         * @param value 正向初始化计数
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder initializationBarCount(int value) {
            initializationBarCount = value;
            return this;
        }

        /**
         * 设置 EWMA 衰减因子
         *
         * @param value 因素 {@code (0, 1)}
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder decayFactor(double value) {
            decayFactor = value;
            return this;
        }

        /**
         * 通过常见矩揭示了前向漂移假设。
         *
         * @param value 现有的 EWMA 漂移模式
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder driftMode(EwmaReturnForecastStateIndicator.DriftMode value) {
            driftMode = value;
            return this;
        }

        /**
         * 设置滚动对数变异函数窗口。
         *
         * @param value 至少包含三个观测值的窗口。
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder roughnessWindow(int value) {
            roughnessWindow = value;
            return this;
        }

        /**
         * 设置总体波动率窗口。
         *
         * @param value 至少包含两个观测值的窗口
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder volOfVolWindow(int value) {
            volOfVolWindow = value;
            return this;
        }

        /**
         * 设置每个状态发出的累积方差范围的数量。
         *
         * @param value 最多为 100,000 的正向视野计数
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder horizon(int value) {
            horizon = value;
            return this;
        }

        /**
         * 构建已验证的状态估计器。
         *
         * @return 配置了粗略波动率估计器。
         * @since 0.23.1
         */
        public RoughVolatilityForecastStateIndicator build() {
            return new RoughVolatilityForecastStateIndicator(this);
        }

        private void validate() {
            if (returnIndicator.getReturnRepresentation() != ReturnRepresentation.LOG) {
                throw new IllegalArgumentException("returnIndicator must use ReturnRepresentation.LOG");
            }
            if (initializationBarCount < 1) {
                throw new IllegalArgumentException("initializationBarCount must be >= 1");
            }
            if (!Double.isFinite(decayFactor) || decayFactor <= 0d || decayFactor >= 1d) {
                throw new IllegalArgumentException("decayFactor must be in (0, 1)");
            }
            driftMode = Objects.requireNonNull(driftMode, "driftMode must not be null");
            if (roughnessWindow < 3) {
                throw new IllegalArgumentException("roughnessWindow must be >= 3");
            }
            if (volOfVolWindow < 2) {
                throw new IllegalArgumentException("volOfVolWindow must be >= 2");
            }
            if (horizon < 1) {
                throw new IllegalArgumentException("horizon must be >= 1");
            }
            if (horizon > MAX_HORIZON_VARIANCE_STEPS) {
                throw new IllegalArgumentException("horizon must be <= " + MAX_HORIZON_VARIANCE_STEPS);
            }
        }
    }

    private static final class LogVolatilityProxyIndicator extends CachedIndicator<Num> {

        private final ReturnIndicator returnIndicator;
        private final Num epsilon;

        private LogVolatilityProxyIndicator(ReturnIndicator returnIndicator) {
            super(returnIndicator);
            this.returnIndicator = returnIndicator;
            this.epsilon = returnIndicator.getBarSeries().numFactory().numOf(PROXY_EPSILON);
        }

        @Override
        protected Num calculate(int index) {
            Num value = returnIndicator.getValue(index);
            if (!Num.isFinite(value)) {
                return NaN.NaN;
            }
            try {
                Num proxy = value.abs().plus(epsilon).log();
                return Num.isFinite(proxy) ? proxy : NaN.NaN;
            } catch (ArithmeticException exception) {
                return NaN.NaN;
            }
        }

        @Override
        public int getCountOfUnstableBars() {
            return returnIndicator.getCountOfUnstableBars();
        }
    }
}
