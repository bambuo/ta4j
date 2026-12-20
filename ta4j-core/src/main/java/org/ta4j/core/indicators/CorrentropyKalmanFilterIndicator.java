/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 基于最大相关熵分析指标（MCC）的关联熵卡尔曼滤波器指标。
 * <p>
 * 该指标采用了 Chen 等人（2017 年，arXiv:1509.04580）提出的协方差白化有界定点最大相关熵卡尔曼滤波器，该滤波器专为 ta4j
 * 的标量随机游走状态模型而设计。
 *
 * <pre>
 * x_t = x_{t-1} + q_t
 * y_t = x_t + r_t
 * </pre>
 *
 * 其中，{@code Q_t} 表示过程噪声方差，{@code R_t} 表示测量噪声方差，{@code y_t} 表示源指标值。
 * 相关性熵核以降权方式对重大创新进行加权处理，因此单个异常值或一系列异常值都无法使估计值偏离其基础水平。 源代码中生成的Q 和R
 * 指标值在验证和算术运算之前会通过 {@link NumFactory} 序列进行归一化处理，因此兼容的输入可以使用不同的 {@link Num}
 * 实现方式。 对于动态Q 和R 指标，这是一种适用于噪声或异常值较多的源指标的实用且稳健的替代方案，优于
 * {@link KalmanFilterIndicator}。
 * <p>
 * 在每个索引处，更新解决了定点方程
 *
 * <pre>
 * x* = x_t^- + K(x*) * (y_t - x_t^-)
 * </pre>
 *
 * 使用协方差-白化核权重
 *
 * <pre>
 * e_x = (x_t^- - x) / sqrt(P_t^-)   e_y = (y_t - x) / sqrt(R_t)
 * c_x = exp(-e_x^2 / (2 * sigma^2)) c_y = exp(-e_y^2 / (2 * sigma^2))
 * K   = P_t^- * c_y / (P_t^- * c_y + R_t * c_x)
 * </pre>
 *
 * 采用有界定点迭代法（容差 {@code 1e-6} 相对于 {@code max(1, |x|)}，最多进行 20 次迭代）。后验协方差采用 Joseph
 * 形式，并带有鲁棒增益。因此，该核函数作用于无量纲误差上，而 {@code kernelBandwidth} 是一个无量纲的核尺度，并非原始价格距离。
 * <p>
 * 当测量噪声远小于预测的协方差时，相关性的目标可能是双峰的，而有限定点的迭代可能会稳定在预测侧的稳定点，而不是测量侧的最大值。
 * 基于预言机的测试框架会在其每个索引的诊断信息中记录这种行为（最大/local 最大值计数），因此下游的消费者可以区分一致接受的决策与预测性饱和的决策。
 * <p>
 * 超过固定界限的核函数指数会被舍入为零权重，而不是用 {@link Num#exp()} 进行评估。 这确保了每个 {@code Num.exp()}
 * 调用都位于每个活跃 {@code NumFactory} 的数值可靠范围内（已针对 {@code DoubleNum} 和
 * {@code DecimalNum} 进行了验证），并且使各个工厂的核权重保持一致。
 * 一个饱和的零测量权重是一种有效的下降拒绝：它产生零收益，孤立的测量结果被忽略，而估计值则保持在前一状态。 超出 {@link Num}
 * 实现范围的有限端点差异在减法之前会被处理，相应的状态更新则采用端点加权形式。 这可以防止可表示的极端观察结果仅仅因为原始创新过多而变得不可用。
 * <p>
 * 不可用的输入（非有限源或非有限/非正值的Q/R）、未收敛的定点迭代或无效的数值状态会导致该索引的公开估计、权重和残差
 * {@code NaN.NaN}；最后一个初始化的有效状态会在内部保留，之后有效的索引将恢复。
 *
 * <p>
 * 当源值保持在极端水平或持续产生饱和拒绝时，被接受的候选者仍停留在最后一个可信级别（零收益持续性）；一旦源值恢复到与预测状态一致的水平，过滤器就会重新开始跟踪。这种锁定是下降核的一个
 * documented 属性，而非错误状况。
 *
 * @see CorrentropyKalmanWeightIndicator
 * @see KalmanFilterIndicator
 * @since 0.24.2
 */
public class CorrentropyKalmanFilterIndicator extends CachedIndicator<Num> {

    private static final double DEFAULT_KERNEL_BANDWIDTH = 2.0;

    private static final int DEFAULT_MAX_ITERATIONS = 20;
    /**
     * 该工具包专用的构造方法接受最大的固定点迭代预算。
     */
    static final int MAX_ITERATIONS = 1_000;

    private static final double CONVERGENCE_TOLERANCE = 1e-6;

    /**
     * {@link Num#exp()} 可评估的最大平方核指数。 超过此阈值的平方指数会衰减至零的核权重。
     */
    private static final double KERNEL_EXPONENT_BOUND = 15.0;

    private final Indicator<Num> indicator;
    private final Indicator<Num> processNoiseIndicator;
    private final Indicator<Num> measurementNoiseIndicator;
    private final Num kernelBandwidth;

    private transient volatile StateIndicator stateIndicator;
    private transient volatile CorrentropyKalmanWeightIndicator measurementWeightIndicator;
    private transient volatile Indicator<Num> residualIndicator;
    private final transient int maxIterations;
    private final transient Num kernelErrorBound;
    private final transient Num sqrtTwo;
    private final transient Num convergenceTolerance;

    /**
     * 构建一个具有给定源指标、动态过程、测量噪声方差以及核带宽的关联度卡尔曼滤波器指标。
     *
     * @param indicator                该指标的值将被稳健地平滑处理
     * @param processNoiseVariance     动态过程-噪声方差指标
     * @param measurementNoiseVariance 动态测量-噪声方差指标
     * @param kernelBandwidth          无量纲的关联度核带宽（sigma）
     * @throws NullPointerException     如果 {@code kernelBandwidth} 等于 {@code null}
     * @throws IllegalArgumentException 如果当在序列 {@link NumFactory}
     *                                  中转换时，{@code kernelBandwidth} 不再是一个有限且为正的数
     */
    public CorrentropyKalmanFilterIndicator(Indicator<Num> indicator, Indicator<Num> processNoiseVariance,
            Indicator<Num> measurementNoiseVariance, Num kernelBandwidth) {
        this(validateBandwidth(indicator, kernelBandwidth), DEFAULT_MAX_ITERATIONS, indicator, processNoiseVariance,
                measurementNoiseVariance);
    }

    /**
     * 一个包级私有的构造方法，用于限制浮点迭代。被拥有测试用来强制并证明非收敛路径；生产环境中的调用者始终使用默认的 20 次迭代。
     *
     * @param indicator                该指标的值将被稳健地平滑处理
     * @param processNoiseVariance     动态过程-噪声方差指标
     * @param measurementNoiseVariance 动态测量-噪声方差指标
     * @param kernelBandwidth          无量纲的关联度核带宽（sigma）
     * @param maxIterations            固定点迭代的最大次数
     * @throws NullPointerException     如果 {@code kernelBandwidth} 等于 {@code null}
     * @throws IllegalArgumentException 如果当在序列 {@link NumFactory}
     *                                  中转换时，{@code kernelBandwidth} 不再是一个有限且为正的数
     */
    CorrentropyKalmanFilterIndicator(Indicator<Num> indicator, Indicator<Num> processNoiseVariance,
            Indicator<Num> measurementNoiseVariance, Num kernelBandwidth, int maxIterations) {
        this(validateBandwidth(indicator, kernelBandwidth), validateMaxIterations(maxIterations), indicator,
                processNoiseVariance, measurementNoiseVariance);
    }

    /**
     * 描述符重构可以访问包私有构造方法，因此其迭代预算像公共默认构造方法一样是有界的。
     */
    private static int validateMaxIterations(int maxIterations) {
        if (maxIterations < 1 || maxIterations > MAX_ITERATIONS) {
            throw new IllegalArgumentException("maxIterations must be in [1, " + MAX_ITERATIONS + "]");
        }
        return maxIterations;
    }

    private CorrentropyKalmanFilterIndicator(Num kernelBandwidth, int maxIterations, Indicator<Num> indicator,
            Indicator<Num> processNoiseVariance, Indicator<Num> measurementNoiseVariance) {
        super(indicator, processNoiseVariance, measurementNoiseVariance);
        this.indicator = indicator;
        this.processNoiseIndicator = processNoiseVariance;
        this.measurementNoiseIndicator = measurementNoiseVariance;
        this.kernelBandwidth = kernelBandwidth;
        this.maxIterations = maxIterations;
        NumFactory numFactory = getBarSeries().numFactory();
        this.sqrtTwo = numFactory.numOf(2.0).sqrt();
        this.convergenceTolerance = numFactory.numOf(CONVERGENCE_TOLERANCE);
        this.kernelErrorBound = numFactory.numOf(KERNEL_EXPONENT_BOUND).sqrt();
    }

    /**
     * 计算给定索引处基础指标的 correntropy 过滤后的值。
     *
     * @param index 用于计算相关性的过滤值的索引。
     * @return 在给定索引处的基础指标的相关性的过滤后的值，如果该索引不可用，则返回 {@link NaN NaN}。
     */
    @Override
    protected Num calculate(int index) {
        if (indicator.getBarSeries().getBarCount() == 0) {
            return NaN.NaN;
        }

        KalmanState state = stateIndicator().getValue(index);
        if (!state.currentValuesValid()) {
            return NaN.NaN;
        }
        return state.estimate();
    }

    /**
     * 返回该指标计算出不稳定值的最大条数。这是源指标和两个噪声指标中不稳定期的 K 线数量的最大值。
     *
     * @return 不稳定期的 K 线数量
     */
    @Override
    public int getCountOfUnstableBars() {
        return Math.max(indicator.getCountOfUnstableBars(), Math.max(processNoiseIndicator.getCountOfUnstableBars(),
                measurementNoiseIndicator.getCountOfUnstableBars()));
    }

    /**
     * 返回一个指标值，表示源指标值与此过滤值之间的差值，即残差
     * {@code y_t - x_t}。当序列为空、在请求的索引处无法获取测量值或过滤值估计值，或者它们的差值在序列
     * {@link org.ta4j.core.num.NumFactory} 中无法表示时，该视图会报告 {@link NaN NaN}。
     *
     * @return 剩余指标
     * @since 0.24.2
     */
    public Indicator<Num> residual() {
        Indicator<Num> current = residualIndicator;
        if (current == null) {
            synchronized (this) {
                current = residualIndicator;
                if (current == null) {
                    current = new CorrentropyKalmanResidualIndicator(this);
                    residualIndicator = current;
                }
            }
        }
        return current;
    }

    /**
     * 返回在选定的固定精度候选值处对应的测量侧核权重 {@code c_y}。当第一个有效观测值为时，该权重为 1；否则为 {@code [0, 1]}
     * 中给出的有限值，该值描述了该测量对估计结果的影响程度；0 表示该测量被拒绝。
     * <p>
     * 该视图共享过滤器的私有递归状态，并会被缓存以用于重复使用；它不会重新执行固定点迭代。
     *
     * @return 测量-权重指标
     * @since 0.24.2
     */
    public CorrentropyKalmanWeightIndicator measurementWeight() {
        CorrentropyKalmanWeightIndicator current = measurementWeightIndicator;
        if (current == null) {
            synchronized (this) {
                current = measurementWeightIndicator;
                if (current == null) {
                    current = new CorrentropyKalmanWeightIndicator(this);
                    measurementWeightIndicator = current;
                }
            }
        }
        return current;
    }

    /**
     * 由共享的度量-权重视图使用的包级标量访问器。
     *
     * @param index 索引
     * @return 在给定索引处的测量权重，或者当过滤器的当前索引不可用时，为 {@link NaN NaN}
     */
    Num measurementWeightAt(int index) {
        if (indicator.getBarSeries().getBarCount() == 0) {
            return NaN.NaN;
        }
        KalmanState state = stateIndicator().getValue(index);
        if (!state.currentValuesValid()) {
            return NaN.NaN;
        }
        return state.weight();
    }

    /**
     * 包级私有的标量访问器，由共享的残差视图使用。
     *
     * @param index 索引
     * @return 在给定索引处的测量残差，或者当测量或过滤器的当前估计不可用时，为 {@link NaN NaN}，或者当它们的差异不可表示时
     */
    Num residualAt(int index) {
        Num measurement = normalizeInput(indicator.getValue(index), getBarSeries().numFactory());
        Num estimate = getValue(index);
        if (!Num.isFinite(measurement) || !Num.isFinite(estimate)) {
            return NaN.NaN;
        }
        Num residual = measurement.minus(estimate);
        return Num.isFinite(residual) ? residual : NaN.NaN;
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

    /**
     * 首次有效初始化：估计值即为测量值，协方差从工厂提供的单值先验开始，并在零创新条件下根据当前的Q/R 值进行修正，而测量权重为 1。
     */
    private KalmanState initialize(Num measurement, Num processNoise, Num measurementNoise) {
        Num predictedCovariance = getBarSeries().numFactory().one().plus(processNoise);
        Num gain = predictedCovariance.dividedBy(predictedCovariance.plus(measurementNoise));
        Num gainError = getBarSeries().numFactory().one().minus(gain);
        Num covariance = gainError.multipliedBy(gainError)
                .multipliedBy(predictedCovariance)
                .plus(gain.multipliedBy(gain).multipliedBy(measurementNoise));
        if (!Num.isFinite(covariance) || covariance.isNegative()) {
            return KalmanState.UNINITIALIZED;
        }
        return new KalmanState(measurement, covariance, getBarSeries().numFactory().one(), true, true);
    }

    /**
     * 具有 Joseph 形式后验协方差的有限精度 MCC 更新。
     * 如果当前索引无法收敛，或者增益分母为非有限值或非正值，或者后验状态无效，则当前索引将无法使用，同时会保留之前初始化的状态。
     */
    private KalmanState update(KalmanState previous, Num measurement, Num processNoise, Num measurementNoise) {
        Num predicted = previous.estimate();
        Num predictedCovariance = previous.covariance().plus(processNoise);
        Num innovation = measurement.minus(predicted);
        Num candidate = predicted;
        Num gain = getBarSeries().numFactory().zero();
        boolean converged = false;
        for (int iteration = 0; iteration < maxIterations; iteration++) {
            Num previousCandidate = candidate;
            Num cX = kernelWeight(predicted, previousCandidate, predictedCovariance);
            Num cY = kernelWeight(measurement, previousCandidate, measurementNoise);
            Num numerator = predictedCovariance.multipliedBy(cY);
            Num denominator = numerator.plus(measurementNoise.multipliedBy(cX));
            if (!Num.isFinite(numerator) || !Num.isFinite(denominator)
                    || denominator.isLessThanOrEqual(getBarSeries().numFactory().zero())) {
                return previous.preserved();
            }
            gain = numerator.dividedBy(denominator);
            if (Num.isFinite(innovation)) {
                candidate = predicted.plus(gain.multipliedBy(innovation));
            } else {
                Num gainError = getBarSeries().numFactory().one().minus(gain);
                candidate = predicted.multipliedBy(gainError).plus(measurement.multipliedBy(gain));
            }
            if (candidate.minus(previousCandidate)
                    .abs()
                    .isLessThanOrEqual(convergenceTolerance
                            .multipliedBy(getBarSeries().numFactory().one().max(candidate.abs())))) {
                converged = true;
                break;
            }
        }
        if (!converged) {
            return previous.preserved();
        }
        Num gainError = getBarSeries().numFactory().one().minus(gain);
        Num covariance = gainError.multipliedBy(gainError)
                .multipliedBy(predictedCovariance)
                .plus(gain.multipliedBy(gain).multipliedBy(measurementNoise));
        Num weight = kernelWeight(measurement, candidate, measurementNoise);
        if (!Num.isFinite(candidate) || !Num.isFinite(covariance) || !Num.isFinite(weight) || covariance.isNegative()) {
            return new KalmanState(candidate, covariance, weight, false, false);
        }
        return new KalmanState(candidate, covariance, weight, true, true);
    }

    /**
     * 协方差滤波相关熵核权重： {@code exp(-(left - right)^2 / (2 * sigma^2 * scaleVariance))}.
     * 将绝对误差除以 {@code sqrt(scaleVariance)} 和 {@code sigma} 中较大的数值，再除以
     * {@code sqrt(2)}；将 {@code sigma} 和 {@code sqrt(2)}
     * 视为独立的因素，这样可以确保在任何有限的接受带宽下，中间的计算结果不会引发算术溢出。 将有限端点之间的直接差异溢出值除以两个比例，然后再进行减法运算。
     * {@link #KERNEL_EXPONENT_BOUND} 以上的平方指数衰减至零权重。
     */
    private Num kernelWeight(Num left, Num right, Num scaleVariance) {
        Num error = left.minus(right);
        Num varianceScale = scaleVariance.sqrt();
        Num largerScale = varianceScale.max(kernelBandwidth);
        Num smallerScale = varianceScale.min(kernelBandwidth);
        Num normalizedError;
        if (Num.isFinite(error)) {
            normalizedError = error.abs().dividedBy(largerScale).dividedBy(smallerScale);
        } else if (Num.isFinite(left) && Num.isFinite(right)) {
            Num scaledLeft = left.dividedBy(largerScale).dividedBy(smallerScale);
            Num scaledRight = right.dividedBy(largerScale).dividedBy(smallerScale);
            normalizedError = scaledLeft.minus(scaledRight).abs();
        } else {
            return NaN.NaN;
        }
        if (normalizedError.isNaN()) {
            return NaN.NaN;
        }
        normalizedError = normalizedError.dividedBy(sqrtTwo);
        if (!Num.isFinite(normalizedError) || normalizedError.isGreaterThan(kernelErrorBound)) {
            return getBarSeries().numFactory().zero();
        }
        Num exponent = normalizedError.multipliedBy(normalizedError);
        return exponent.negate().exp();
    }

    /**
     * 私有递归状态。估计值和协方差是最后一个处理过的指数的后验分布；{@code weight}
     * 是最后一个处理过的指数的测量侧核权重；{@code usable}
     * 表示下一个有效指数是否可以从该状态继续；{@code currentValuesValid} 表示该指数的公开视图是否有效。
     */
    private record KalmanState(Num estimate, Num covariance, Num weight, boolean usable, boolean currentValuesValid) {

        private static final KalmanState UNINITIALIZED = new KalmanState(NaN.NaN, NaN.NaN, NaN.NaN, false, false);

        private KalmanState preserved() {
            return new KalmanState(estimate, covariance, weight, usable, false);
        }
    }

    private final class StateIndicator extends RecursiveCachedIndicator<KalmanState> {

        private StateIndicator() {
            super(CorrentropyKalmanFilterIndicator.this.indicator);
        }

        @Override
        protected KalmanState calculate(int index) {
            // 修剪请求时，会保留第一个可用的 K 线（CachedIndicator 将其映射为计算(0)）：针对开始索引进行计算，以确保保留的状态得以保持。
            int effectiveIndex = Math.max(index, getBarSeries().getBeginIndex());
            if (effectiveIndex != index) {
                // 一个带有别名请求的响应必须使用开始索引对应的缓存状态，而不是从开始索引的测量值重新初始化，这样就能保证修剪后的数据与实时数据一致。
                return getValue(effectiveIndex);
            }
            NumFactory numFactory = getBarSeries().numFactory();
            Num measurement = normalizeInput(indicator.getValue(effectiveIndex), numFactory);
            Num processNoise = normalizeInput(processNoiseIndicator.getValue(effectiveIndex), numFactory);
            Num measurementNoise = normalizeInput(measurementNoiseIndicator.getValue(effectiveIndex), numFactory);
            if (effectiveIndex < getCountOfUnstableBars()) {
                return KalmanState.UNINITIALIZED;
            }
            if (effectiveIndex == getBarSeries().getBeginIndex()) {
                if (isValidJointObservation(measurement, processNoise, measurementNoise)) {
                    return initialize(measurement, processNoise, measurementNoise);
                }
                return KalmanState.UNINITIALIZED;
            }

            KalmanState previous = getValue(effectiveIndex - 1);
            if (!isValidJointObservation(measurement, processNoise, measurementNoise)) {
                return previous.preserved();
            }
            if (!previous.usable()) {
                return initialize(measurement, processNoise, measurementNoise);
            }
            return update(previous, measurement, processNoise, measurementNoise);
        }

        @Override
        public int getCountOfUnstableBars() {
            return CorrentropyKalmanFilterIndicator.this.getCountOfUnstableBars();
        }
    }

    private static Num normalizeInput(Num value, NumFactory numFactory) {
        if (!Num.isFinite(value)) {
            return NaN.NaN;
        }
        return numFactory.numOf(value.bigDecimalValue());
    }

    private static boolean isValidJointObservation(Num measurement, Num processNoise, Num measurementNoise) {
        return Num.isFinite(measurement) && Num.isFinite(processNoise) && processNoise.isPositive()
                && Num.isFinite(measurementNoise) && measurementNoise.isPositive();
    }

    private static Num validateBandwidth(Indicator<Num> indicator, Num bandwidth) {
        Num supplied = Objects.requireNonNull(bandwidth, "kernelBandwidth must not be null");
        if (!Num.isFinite(supplied) || !supplied.isPositive()) {
            throw new IllegalArgumentException("kernelBandwidth must be a finite positive Num, but was " + supplied);
        }

        NumFactory numFactory = Objects.requireNonNull(indicator, "indicator must not be null")
                .getBarSeries()
                .numFactory();
        Num normalized = numFactory.numOf(supplied.bigDecimalValue());
        if (!Num.isFinite(normalized) || !normalized.isPositive()) {
            throw new IllegalArgumentException(
                    "kernelBandwidth must remain finite and positive in the series NumFactory, but was " + supplied);
        }
        return normalized;
    }
}
