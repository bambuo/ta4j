/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast;

import java.util.Objects;

import org.ta4j.core.acceleration.AccelerationRuntime.KernelRequest;
import org.ta4j.core.acceleration.AccelerationRuntime.Operation;
import org.ta4j.core.acceleration.Kernel;
import org.ta4j.core.indicators.forecast.MonteCarloReturnProjectionIndicator.ShockModel;
import org.ta4j.core.indicators.forecast.MonteCarloReturnProjectionIndicator.VolatilityUpdateMode;

/**
 * {@link Kernel} 的
 * {@link MonteCarloPriceForecastIndicator}：{@link Operation#MONTE_CARLO_SHOCK_PATHS_V1}
 * 的版本化合约及其 CPU 实现。
 *
 * <p>
 * 该指标将每个核心输入转换为基本数值；核心会模拟这些路径，并返回原始的累积对数收益率。该指标通过自身的保护和指数关系，将这些数值映射到终端价格上，因此没有任何提供者需要评估
 * {@code exp}、{@code pow} 或终端保护。提供者必须逐位重现
 * {@link #run(KernelRequest, int, double[])}。
 *
 * <p>
 * 输入缓冲区，由 {@code INPUT_*} 常量索引：
 * <ol>
 * <li>{@code prices} — 每决策点的现货价格索引（{@code [n]}）；核心部分忽略此数据。</li>
 * <li>{@code means} — 每次决策开始时的对数收益率平均值（{@code [n]}）。</li>
 * <li>{@code drifts} — 根据决策索引的前向漂移假设（{@code [n]}）。</li>
 * <li>{@code variances} — 每笔决策的初始收益率方差指数（{@code [n]}）。</li>
 * <li>{@code returns} — 连续的历史对数收益率（{@code [n + lookback - 1]}）；决策行 {@code r}
 * 使用窗口 {@code returns[r .. r + lookback - 1]}。</li>
 * </ol>
 *
 * <p>
 * 请求参数由 {@code PARAM_*} 常量索引表示。 基础种子在请求种子字段中移动。
 * 输出是行式的累积对数收益率（{@code [n][iterationCount]}）。
 * 一个非有限值意味着决策指标被报告为不稳定；运行时无法区分其与有故障的提供者，因此包含该值的批次被拒绝，该提供者在此操作中被隔离，而指标则在 CPU
 * 上重新计算。
 *
 * <p>
 * 决策路径算法用于决策行 {@code r}，决策索引为 {@code i}，路径为 {@code p}。其中，每个算术运算都是一种单独的、经过四舍五入的
 * IEEE-754 二进制 64 运算，按照以下顺序进行评估：融合乘法-加法、收缩、重新关联以及扩展精度，不允许使用这些操作。
 * <ol>
 * <li>{@code vol = variance == 0 ? 0 : sqrt(variance)}.</li>
 * <li>冲击表：{@link #SHOCK_HISTORICAL_BOOTSTRAP} 采用原窗口形式。 标准化模型在
 * {@code (w - mean) / vol} 时，每个窗口值使用 {@code vol != 0}；当 {@code vol == 0}
 * 时，每个冲击都转换为 {@code 0}，并且没有 draw 被消耗。 {@link #SHOCK_SMOOTHED_EMPIRICAL} 增加了一个带宽
 * {@code sd * PARAM_SMOOTHING_FACTOR}，其中 {@code sd} 是标准化冲击的标准差（均值作为从左到右的求和除以
 * {@code lookback}，从左到右的偏差平方和除以 {@code lookback - 1}）；当 {@code lookback < 2}
 * 或方差不是无穷大且为正时，该带宽即为 {@code 0}。</li>
 * <li>每个 {@code horizon} 步骤都会产生一次冲击：自举模型选择
 * {@code table[nextInt(lookback)]}；然后，具有非零带宽的平滑模型会添加
 * {@code gaussian * bandwidth}，首先选择索引； {@link #SHOCK_NORMAL} 绘制
 * {@code gaussian}。{@code step} 是自助法的冲击本身，否则为 {@code drift + vol * shock}，以及
 * {@code cumulative += step}。</li>
 * <li>在 {@link #VOLATILITY_EWMA} 中，每一步之后：
 * {@code dev = step - mean; mean = mean * decay + step * (1 - decay);
 * variance = variance * decay + (dev * dev) * (1 - decay);} 随后按步骤 1 重新计算
 * {@code vol}。</li>
 * </ol>
 *
 * <p>
 * 每条路径流：决策索引 {@code p} 的路径 {@code i} 源自由
 * {@link #initialPathState(long, int, int, int)} 启动的 SplitMix 风格流。
 * 每次读取都会使状态前进一个 {@code state = advanceState(state)}，并获取带有 {@code mix64(state)}
 * 的输出位。 制服使用 {@link #toUnitDouble(long)}；标准正态分布是按照参数顺序抽取的两次制服的
 * {@link #gaussian(double, double)}； {@code nextInt(bound)} 取
 * {@code bits >>> 1}，返回 {@code bits % bound}，并在 {@code bits - rem + bound - 1}
 * 溢出时重新绘制。 {@code gaussian} 使用 {@code log} 和 {@code cos}，并采用 {@link StrictMath}
 * 的语义，因此原生内核必须对这些函数进行位级移植； {@code sqrt} 在每一处都被正确四舍五入。
 *
 * @since 0.27.1
 */
public final class MonteCarloKernel implements Kernel {

    /**
     * 运算缓冲区顺序：现货价格。
     *
     * @since 0.27.1
     */
    public static final int INPUT_PRICES = 0;

    /**
     * 运算缓冲区顺序：初始均值。
     *
     * @since 0.27.1
     */
    public static final int INPUT_MEANS = 1;

    /**
     * 运算缓冲区顺序：前向漂移量。
     *
     * @since 0.27.1
     */
    public static final int INPUT_DRIFTS = 2;

    /**
     * 运算缓冲区顺序：初始方差。
     *
     * @since 0.27.1
     */
    public static final int INPUT_VARIANCES = 3;

    /**
     * 运算缓冲区顺序：连续存放的历史对数收益率。
     *
     * @since 0.27.1
     */
    public static final int INPUT_RETURNS = 4;

    /**
     * 输入缓冲区数量。
     *
     * @since 0.27.1
     */
    public static final int INPUT_COUNT = 5;

    /**
     * 冲击模型代码：对历史对数收益率进行自助重采样。
     *
     * @since 0.27.1
     */
    public static final int SHOCK_HISTORICAL_BOOTSTRAP = 0;

    /**
     * 冲击模型代码：对标准化历史收益率进行自助重采样。
     *
     * @since 0.27.1
     */
    public static final int SHOCK_STANDARDIZED_EMPIRICAL = 1;

    /**
     * 冲击模型代码：对标准化历史收益率进行核平滑。
     *
     * @since 0.27.1
     */
    public static final int SHOCK_SMOOTHED_EMPIRICAL = 2;

    /**
     * 冲击模型代码：标准正态冲击。
     *
     * @since 0.27.1
     */
    public static final int SHOCK_NORMAL = 3;

    /**
     * 波动率模式代码：每条路径上的波动率保持不变。
     *
     * @since 0.27.1
     */
    public static final int VOLATILITY_CONSTANT = 0;

    /**
     * 波动率模式代码：沿各条路径使用 EWMA 更新波动率。
     *
     * @since 0.27.1
     */
    public static final int VOLATILITY_EWMA = 1;

    /**
     * 参数索引：冲击模型代码。
     *
     * @since 0.27.1
     */
    public static final int PARAM_SHOCK_MODEL = 0;

    /**
     * 参数索引：波动率模式代码。
     *
     * @since 0.27.1
     */
    public static final int PARAM_VOLATILITY_MODE = 1;

    /**
     * 参数索引：以 K 线数量表示的预测期。
     *
     * @since 0.27.1
     */
    public static final int PARAM_HORIZON = 2;

    /**
     * 参数索引：每个决策索引对应的模拟路径数量。
     *
     * @since 0.27.1
     */
    public static final int PARAM_ITERATIONS = 3;

    /**
     * 参数索引：历史回顾 K 线计数。
     *
     * @since 0.27.1
     */
    public static final int PARAM_LOOKBACK = 4;

    /**
     * 参数索引：EWMA 衰减因子。
     *
     * @since 0.27.1
     */
    public static final int PARAM_DECAY = 5;

    /**
     * 参数索引：平滑后的经验性带宽因子 {@link #smoothingBandwidthFactor(int)}，表示回溯期长度。
     *
     * @since 0.27.1
     */
    public static final int PARAM_SMOOTHING_FACTOR = 6;

    /**
     * 请求参数的数量。
     *
     * @since 0.27.1
     */
    public static final int PARAM_COUNT = 7;

    /**
     * 累积对数收益率幅度超过该水平后，核心解码器和标量通道将报告一个不稳定的预测，而非最终价格。
     *
     * @since 0.27.1
     */
    public static final double MAX_EXPONENT = 700d;

    /**
     * Silverman 参考带宽因子 {@code 1.06 * count^(-1/5)} 被标量平滑经验采样器和内核请求共享，因此与平台相关的
     * {@code pow} 在 JVM 上会一次性计算出来。
     *
     * @param observationCount 标准化残差的数量
     * @return 带宽因子乘以残差标准差
     * @since 0.27.1
     */
    public static double smoothingBandwidthFactor(int observationCount) {
        return 1.06d * Math.pow(observationCount, -0.2d);
    }

    private static final long GOLDEN_GAMMA = 0x9E3779B97F4A7C15L;

    static final double DOUBLE_UNIT = 0x1.0p-53;

    /** 每个模拟路径步骤的 CPU 成本，以纳秒为单位表示。 */
    private static final long NANOS_PER_PATH_STEP = 50L;

    /** 每行输入：价格、均值、漂移和方差。 */
    private static final int INPUTS_PER_ROW = 4;

    private final MonteCarloSettings settings;
    private final int shockModel;
    private final int volatilityUpdateMode;
    private final double volatilityDecayFactor;

    MonteCarloKernel(MonteCarloSettings settings, ShockModel shockModel, VolatilityUpdateMode volatilityUpdateMode,
            double volatilityDecayFactor) {
        this.settings = Objects.requireNonNull(settings, "settings must not be null");
        this.shockModel = switch (Objects.requireNonNull(shockModel, "shockModel must not be null")) {
        case HISTORICAL_BOOTSTRAP -> SHOCK_HISTORICAL_BOOTSTRAP;
        case STANDARDIZED_EMPIRICAL -> SHOCK_STANDARDIZED_EMPIRICAL;
        case SMOOTHED_EMPIRICAL -> SHOCK_SMOOTHED_EMPIRICAL;
        case NORMAL -> SHOCK_NORMAL;
        };
        this.volatilityUpdateMode = switch (Objects.requireNonNull(volatilityUpdateMode,
                "volatilityUpdateMode must not be null")) {
        case CONSTANT -> VOLATILITY_CONSTANT;
        case EWMA -> VOLATILITY_EWMA;
        };
        if (Double.isNaN(volatilityDecayFactor) || volatilityDecayFactor <= 0d || volatilityDecayFactor >= 1d) {
            throw new IllegalArgumentException("volatilityDecayFactor must be in (0, 1)");
        }
        this.volatilityDecayFactor = volatilityDecayFactor;
    }

    MonteCarloSettings settings() {
        return settings;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
     */
    @Override
    public Operation operation() {
        return Operation.MONTE_CARLO_SHOCK_PATHS_V1;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
     */
    @Override
    public long seed() {
        return settings.seed();
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
     */
    @Override
    public double[] params() {
        double[] params = new double[PARAM_COUNT];
        params[PARAM_SHOCK_MODEL] = shockModel;
        params[PARAM_VOLATILITY_MODE] = volatilityUpdateMode;
        params[PARAM_HORIZON] = settings.horizon();
        params[PARAM_ITERATIONS] = settings.iterationCount();
        params[PARAM_LOOKBACK] = settings.lookbackBarCount();
        params[PARAM_DECAY] = volatilityDecayFactor;
        params[PARAM_SMOOTHING_FACTOR] = smoothingBandwidthFactor(settings.lookbackBarCount());
        return params;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
     */
    @Override
    public int inputsPerRow() {
        return INPUTS_PER_ROW;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
     */
    @Override
    public int windowLength() {
        return settings.lookbackBarCount();
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
     */
    @Override
    public int outputsPerRow() {
        return settings.iterationCount();
    }

    /**
     * 四个标量输入和一个新的窗口返回值，输出路径，以及每个路径上的一个每步骤工作空间值。
     *
     * @since 0.27.1
     */
    @Override
    public long deviceBytesPerRow() {
        try {
            long outputBytes = Math.multiplyExact((long) settings.iterationCount(), Double.BYTES);
            return Math.addExact((INPUTS_PER_ROW + 1L) * Double.BYTES,
                    Math.addExact(outputBytes, Math.multiplyExact(outputBytes, settings.horizon())));
        } catch (ArithmeticException exception) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
     */
    @Override
    public long scalarNanosPerRow() {
        long steps = (long) settings.iterationCount() * settings.horizon();
        return steps > Long.MAX_VALUE / NANOS_PER_PATH_STEP ? Long.MAX_VALUE : steps * NANOS_PER_PATH_STEP;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
     */
    @Override
    public void run(KernelRequest request, int row, double[] outputs) {
        int model = (int) request.param(PARAM_SHOCK_MODEL);
        boolean ewma = (int) request.param(PARAM_VOLATILITY_MODE) == VOLATILITY_EWMA;
        int horizon = (int) request.param(PARAM_HORIZON);
        int iterations = (int) request.param(PARAM_ITERATIONS);
        int lookback = (int) request.param(PARAM_LOOKBACK);
        double decay = request.param(PARAM_DECAY);
        double oneMinusDecay = 1d - decay;
        int decisionIndex = request.fromInclusive() + row;
        double startMean = request.input(INPUT_MEANS, row);
        double drift = request.input(INPUT_DRIFTS, row);
        double startVariance = request.input(INPUT_VARIANCES, row);
        boolean bootstrap = model == SHOCK_HISTORICAL_BOOTSTRAP;
        boolean normal = model == SHOCK_NORMAL;
        double startVolatility = startVariance == 0d ? 0d : Math.sqrt(startVariance);
        boolean zeroShocks = !bootstrap && !normal && startVolatility == 0d;
        double[] table = null;
        double bandwidth = 0d;
        if (!normal && !zeroShocks) {
            table = new double[lookback];
            for (int offset = 0; offset < lookback; offset++) {
                double value = request.input(INPUT_RETURNS, row + offset);
                table[offset] = bootstrap ? value : (value - startMean) / startVolatility;
            }
            if (model == SHOCK_SMOOTHED_EMPIRICAL) {
                bandwidth = bandwidth(table, request.param(PARAM_SMOOTHING_FACTOR));
            }
        }
        MonteCarloSimulation.DeterministicRandom random = MonteCarloSimulation.DeterministicRandom
                .forPath(request.seed(), decisionIndex, horizon, 0);
        for (int path = 0; path < iterations; path++) {
            random.resetToPath(request.seed(), decisionIndex, horizon, path);
            double cumulative = 0d;
            double mean = startMean;
            double variance = startVariance;
            double volatility = startVolatility;
            for (int step = 0; step < horizon; step++) {
                double shock;
                if (normal) {
                    shock = random.nextGaussian();
                } else if (zeroShocks) {
                    shock = 0d;
                } else {
                    shock = table[random.nextInt(lookback)];
                    if (bandwidth != 0d) {
                        shock = shock + random.nextGaussian() * bandwidth;
                    }
                }
                double stepReturn = bootstrap ? shock : drift + volatility * shock;
                cumulative = cumulative + stepReturn;
                if (ewma) {
                    double deviation = stepReturn - mean;
                    mean = mean * decay + stepReturn * oneMinusDecay;
                    variance = variance * decay + deviation * deviation * oneMinusDecay;
                    volatility = variance == 0d ? 0d : Math.sqrt(variance);
                }
            }
            outputs[path] = cumulative;
        }
    }

    /**
     * 标准化冲击的 Silverman 带宽，{@code 0} 时其样本方差为退化状态。
     */
    private static double bandwidth(double[] shocks, double factor) {
        if (shocks.length < 2) {
            return 0d;
        }
        double sum = 0d;
        for (double shock : shocks) {
            sum = sum + shock;
        }
        double mean = sum / shocks.length;
        double squaredDeviationSum = 0d;
        for (double shock : shocks) {
            double deviation = shock - mean;
            squaredDeviationSum = squaredDeviationSum + deviation * deviation;
        }
        double variance = squaredDeviationSum / (shocks.length - 1L);
        if (!Double.isFinite(variance) || variance <= 0d) {
            return 0d;
        }
        return Math.sqrt(variance) * factor;
    }

    /**
     * 为一条模拟路径生成初始流状态。
     *
     * @param seed          基础随机种子
     * @param decisionIndex 决策索引
     * @param horizon       以 K 线数量表示的预测期
     * @param pathIndex     当前决策索引内的路径序号
     * @return 随机数流的初始状态
     * @since 0.27.1
     */
    public static long initialPathState(long seed, int decisionIndex, int horizon, int pathIndex) {
        if (decisionIndex < 0) {
            throw new IllegalArgumentException("decisionIndex must be >= 0");
        }
        if (horizon < 1) {
            throw new IllegalArgumentException("horizon must be >= 1");
        }
        if (pathIndex < 0) {
            throw new IllegalArgumentException("pathIndex must be >= 0");
        }
        long value = seed;
        value = mix64(value ^ (Integer.toUnsignedLong(decisionIndex) * 0xD1B54A32D192ED03L));
        value = mix64(value ^ (Integer.toUnsignedLong(horizon) * 0x94D049BB133111EBL));
        value = mix64(value ^ (Integer.toUnsignedLong(pathIndex) * 0xDB4F0B9175AE2165L));
        return value;
    }

    /**
     * 将原始路径-流状态向前推进 SplitMix64 个增量。将这一返回的状态保留到下一次绘制中；使用 {@link #mix64(long)}
     * 来分别获取输出位，而不改变原始状态。
     *
     * @param state 随机数流当前的原始状态
     * @return 随机数流下一步的原始状态
     * @since 0.27.1
     */
    public static long advanceState(long state) {
        return state + GOLDEN_GAMMA;
    }

    /**
     * 将混合输出位映射到 {@code [0, 1)} 统一格式。
     *
     * @param mixed 混合后的输出位
     * @return 服从均匀分布的 double 值
     * @since 0.27.1
     */
    public static double toUnitDouble(long mixed) {
        return (mixed >>> 11) * DOUBLE_UNIT;
    }

    /**
     * Box-Muller 变换与标量通道完全匹配（StrictMath，余弦形式，{@code 1 - u1} 半径）。
     *
     * @param first  第一个均匀分布样本
     * @param second 第二个均匀分布样本
     * @return 标准正态分布样本
     * @since 0.27.1
     */
    public static double gaussian(double first, double second) {
        double radius = StrictMath.sqrt(-2d * StrictMath.log(1d - first));
        return radius * StrictMath.cos(2d * StrictMath.PI * second);
    }

    /**
     * 将 SplitMix64 雪崩算法应用于原始数据流状态，但不对其进行推进。
     *
     * @param value 原始数据流状态
     * @return 混合输出位，而非下一轮绘制的状态。
     * @since 0.27.1
     */
    public static long mix64(long value) {
        value = (value ^ value >>> 30) * 0xBF58476D1CE4E5B9L;
        value = (value ^ value >>> 27) * 0x94D049BB133111EBL;
        return value ^ value >>> 31;
    }
}
