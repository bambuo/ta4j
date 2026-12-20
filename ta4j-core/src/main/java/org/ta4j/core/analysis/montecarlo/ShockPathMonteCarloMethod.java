/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.montecarlo;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.random.RandomGenerator;

import org.ta4j.core.indicators.forecast.MonteCarloKernel;
import org.ta4j.core.indicators.forecast.MonteCarloReturnProjectionIndicator.ShockModel;
import org.ta4j.core.indicators.forecast.MonteCarloReturnProjectionIndicator.VolatilityUpdateMode;
import org.ta4j.core.indicators.forecast.state.ReturnMoments;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 基于时刻驱动的递归路径模拟，股票蒙特卡洛技术。
 *
 * <p>
 * 每条模拟路径会遍历 {@code horizon} 根 K 线，其中每一步的返回值等于
 * {@code drift + volatility * shock}（在 {@link ShockModel#HISTORICAL_BOOTSTRAP}
 * 下的原始采样返回值），并在每一步之后通过 EWMA 递归方法更新方差。
 *
 * <p>
 * 这个类别完全复制了 0.24.2 版本之前的内置行为，仍然是蒙特卡洛预测指标中的默认技术。
 *
 * @since 0.24.2
 */
public final class ShockPathMonteCarloMethod implements MonteCarloMethod {

    private final ShockModel shockModel;
    private final VolatilityUpdateMode volatilityUpdateMode;
    private final double volatilityDecayFactor;

    /**
     * 创建一种冲击路径模拟配置。
     *
     * @param shockModel            模拟路径的震源
     * @param volatilityUpdateMode  在每次模拟步骤后应用方差更新策略
     * @param volatilityDecayFactor EWMA 衰减因子，在更新模式为
     *                              {@link VolatilityUpdateMode#EWMA}
     *                              时，{@code (0, 1)} 中必须包含此参数；否则会被忽略，但仍会进行验证
     * @since 0.24.2
     */
    public ShockPathMonteCarloMethod(ShockModel shockModel, VolatilityUpdateMode volatilityUpdateMode,
            double volatilityDecayFactor) {
        this.shockModel = Objects.requireNonNull(shockModel, "shockModel must not be null");
        this.volatilityUpdateMode = Objects.requireNonNull(volatilityUpdateMode,
                "volatilityUpdateMode must not be null");
        if (Double.isNaN(volatilityDecayFactor) || volatilityDecayFactor <= 0d || volatilityDecayFactor >= 1d) {
            throw new IllegalArgumentException("volatilityDecayFactor must be in (0, 1)");
        }
        this.volatilityDecayFactor = volatilityDecayFactor;
    }

    /**
     * 从配置的 {@link ShockModel} 样本中获取冲击数据，并利用窗口的波动率状态将这些冲击数据转化为时间范围内的累计对数收益率。
     *
     * @param context 已验证的模拟输入，包括种子随机生成器
     * @return 当累计对数收益率样本数量恰好为 {@code context.iterationCount()} 个，或者当波动率状态不稳定时，样本数量为
     *         {@code null} 个
     * @since 0.24.2
     */
    @Override
    public List<Num> terminalReturns(MonteCarloContext context) {
        ProjectionState state = ProjectionState.from(context.moments(), context.numFactory());
        if (state == null) {
            return null;
        }
        ShockSampler sampler = ShockSampler.create(shockModel, context.historicalLogReturns(), state,
                context.numFactory());
        boolean ewmaUpdate = volatilityUpdateMode == VolatilityUpdateMode.EWMA;
        NumFactory numFactory = context.numFactory();
        Num decay = ewmaUpdate ? numFactory.numOf(volatilityDecayFactor) : null;
        Num oneMinusDecay = ewmaUpdate ? numFactory.one().minus(decay) : null;

        List<Num> terminalReturns = new ArrayList<>(context.iterationCount());
        for (int iteration = 0; iteration < context.iterationCount(); iteration++) {
            Num cumulativeReturn = simulatePath(context, context.randomForPath(iteration), sampler, state, ewmaUpdate,
                    decay, oneMinusDecay);
            if (!Num.isFinite(cumulativeReturn)) {
                return null;
            }
            terminalReturns.add(cumulativeReturn);
        }
        return terminalReturns;
    }

    private Num simulatePath(MonteCarloContext context, RandomGenerator random, ShockSampler sampler,
            ProjectionState startingState, boolean ewmaUpdate, Num decay, Num oneMinusDecay) {
        NumFactory numFactory = context.numFactory();
        Num cumulativeReturn = numFactory.zero();
        Num drift = startingState.drift();
        Num mean = startingState.mean();
        Num variance = startingState.variance();
        Num volatility = startingState.volatility();
        for (int step = 0; step < context.horizon(); step++) {
            Num shock = sampler.sample(random);
            Num stepReturn = shockModel == ShockModel.HISTORICAL_BOOTSTRAP ? shock
                    : drift.plus(volatility.multipliedBy(shock));
            cumulativeReturn = cumulativeReturn.plus(stepReturn);
            if (ewmaUpdate) {
                Num deviation = stepReturn.minus(mean);
                mean = mean.multipliedBy(decay).plus(stepReturn.multipliedBy(oneMinusDecay));
                variance = variance.multipliedBy(decay)
                        .plus(deviation.multipliedBy(deviation).multipliedBy(oneMinusDecay));
                volatility = variance.isZero() ? numFactory.zero() : variance.sqrt();
            }
        }
        return cumulativeReturn;
    }

    /**
     * 描述了冲击和波动率配置。
     *
     * @return 配置好的冲击模型、更新模式以及衰减因子
     * @since 0.26.1
     */
    @Override
    public String toString() {
        return "ShockPathMonteCarloMethod[shockModel=" + shockModel + ", volatilityUpdateMode=" + volatilityUpdateMode
                + ", volatilityDecayFactor=" + volatilityDecayFactor + "]";
    }

    private record ProjectionState(Num mean, Num drift, Num variance, Num volatility) {

        private static ProjectionState from(ReturnMoments moments, NumFactory numFactory) {
            if (moments == null || !moments.isStable() || moments.observationCount() <= 0) {
                return null;
            }
            Num mean = normalize(moments.mean(), numFactory);
            Num drift = normalize(moments.drift(), numFactory);
            Num variance = normalize(moments.variance(), numFactory);
            if (!Num.isFinite(mean) || !Num.isFinite(drift) || !Num.isFinite(variance) || variance.isNegative()) {
                return null;
            }
            Num volatility = variance.isZero() ? numFactory.zero() : variance.sqrt();
            return Num.isFinite(volatility) ? new ProjectionState(mean, drift, variance, volatility) : null;
        }

        private static Num normalize(Num value, NumFactory numFactory) {
            if (!Num.isFinite(value)) {
                return null;
            }
            Num normalized = numFactory.numOf(value.bigDecimalValue());
            return Num.isFinite(normalized) && (!normalized.isZero() || value.isZero()) ? normalized : null;
        }
    }

    @FunctionalInterface
    private interface ShockSampler {

        Num sample(RandomGenerator random);

        static ShockSampler create(ShockModel model, List<Num> historicalReturns, ProjectionState state,
                NumFactory numFactory) {
            return switch (model) {
            case HISTORICAL_BOOTSTRAP -> historicalBootstrap(historicalReturns);
            case STANDARDIZED_EMPIRICAL -> standardizedEmpirical(historicalReturns, state, numFactory);
            case SMOOTHED_EMPIRICAL -> smoothedEmpirical(historicalReturns, state, numFactory);
            case NORMAL -> random -> numFactory.numOf(random.nextGaussian());
            };
        }

        private static ShockSampler historicalBootstrap(List<Num> historicalReturns) {
            List<Num> samples = List.copyOf(historicalReturns);
            return random -> samples.get(random.nextInt(samples.size()));
        }

        private static ShockSampler standardizedEmpirical(List<Num> historicalReturns, ProjectionState state,
                NumFactory numFactory) {
            List<Num> shocks = standardize(historicalReturns, state);
            if (shocks == null) {
                return random -> numFactory.zero();
            }
            return random -> shocks.get(random.nextInt(shocks.size()));
        }

        private static ShockSampler smoothedEmpirical(List<Num> historicalReturns, ProjectionState state,
                NumFactory numFactory) {
            List<Num> shocks = standardize(historicalReturns, state);
            if (shocks == null) {
                return random -> numFactory.zero();
            }
            Num bandwidth = silvermanBandwidth(shocks, numFactory);
            if (bandwidth.isZero()) {
                return random -> shocks.get(random.nextInt(shocks.size()));
            }
            return random -> shocks.get(random.nextInt(shocks.size()))
                    .plus(numFactory.numOf(random.nextGaussian()).multipliedBy(bandwidth));
        }

        /**
         * 通过当前估计的矩来标准化历史窗口。
         *
         * @return 标准化残差，或者当当前波动率估计值降为零时的 {@code null} 值
         */
        private static List<Num> standardize(List<Num> historicalReturns, ProjectionState state) {
            if (state.volatility().isZero()) {
                return null;
            }
            return historicalReturns.stream()
                    .map(value -> value.minus(state.mean()).dividedBy(state.volatility()))
                    .toList();
        }

        /**
         * 标准化残差样本的高斯核参考带宽 {@code 1.06 * sd * n^(-1/5)}。
         *
         * @return 当残差波动为零或接近零时，即残差波动退化（观测值少于两个或样本方差为零），此时平滑处理等同于简单的重采样。
         */
        private static Num silvermanBandwidth(List<Num> shocks, NumFactory numFactory) {
            int count = shocks.size();
            if (count < 2) {
                return numFactory.zero();
            }
            Num sum = numFactory.zero();
            for (Num shock : shocks) {
                sum = sum.plus(shock);
            }
            Num mean = sum.dividedBy(numFactory.numOf(count));
            Num squaredDeviationSum = numFactory.zero();
            for (Num shock : shocks) {
                Num deviation = shock.minus(mean);
                squaredDeviationSum = squaredDeviationSum.plus(deviation.multipliedBy(deviation));
            }
            Num variance = squaredDeviationSum.dividedBy(numFactory.numOf(count - 1L));
            if (!Num.isFinite(variance) || variance.isZero() || variance.isNegative()) {
                return numFactory.zero();
            }
            Num standardDeviation = variance.sqrt();
            if (!Num.isFinite(standardDeviation)) {
                return numFactory.zero();
            }
            return standardDeviation.multipliedBy(numFactory.numOf(MonteCarloKernel.smoothingBandwidthFactor(count)));
        }
    }
}
