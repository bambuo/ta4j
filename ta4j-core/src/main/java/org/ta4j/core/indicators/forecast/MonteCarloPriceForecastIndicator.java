/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.acceleration.AccelerationRuntime;
import org.ta4j.core.acceleration.KernelIndicator;
import org.ta4j.core.analysis.montecarlo.MonteCarloMethod;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.indicators.ReturnIndicator;
import org.ta4j.core.indicators.forecast.projection.Forecast;
import org.ta4j.core.indicators.forecast.projection.ForecastProjectionIndicator;
import org.ta4j.core.indicators.forecast.state.ReturnForecastStateIndicator;
import org.ta4j.core.indicators.forecast.state.ReturnMomentState;
import org.ta4j.core.indicators.forecast.state.ReturnMoments;
import org.ta4j.core.indicators.helpers.LogReturnIndicator;
import org.ta4j.core.num.DoubleNum;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 精确的蒙特卡洛终端价格预测指标。
 *
 * <p>
 * 在总结经验分布之前，每个累积对数收益率路径都会被转换为其最终价格，因此每个返回的时刻和分位数都描述了相同的转换后的路径。这些路径通过
 * {@link MonteCarloKernel} 在 IEEE-754 双精度格式中模拟，无论系列 {@code Num} 的类型如何。
 * 终端价格被映射到价格自身的 {@code Num} 类型中。
 *
 * <p>
 * 安装的加速提供者（例如 GPU）可以在 {@link AccelerationRuntime} 范围内计算该指标，其结果与 CPU
 * 的计算结果完全相同。有关如何启用加速的详细信息，请参见 {@link AccelerationRuntime}。自定义的
 * {@link MonteCarloMethod} 则构建 {@link CustomMonteCarloPriceForecastIndicator}。
 *
 * @since 0.22.9
 */
public final class MonteCarloPriceForecastIndicator extends KernelIndicator<Forecast>
        implements ForecastProjectionIndicator {

    private final Indicator<Num> priceIndicator;
    private final ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator;
    private final ReturnIndicator returnIndicator;
    private final MonteCarloSettings settings;
    private final int simulationUnstableBars;

    /**
     * 创建一条单根 K 线的预测，并从 {@link LogReturnIndicator} 中推断价格。
     *
     * @param stateIndicator 对数收益率统计矩的状态源
     * @since 0.22.9
     */
    public MonteCarloPriceForecastIndicator(ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator) {
        this(stateIndicator, 1);
    }

    /**
     * 从 {@link LogReturnIndicator} 中创建预测并推断价格。
     *
     * @param stateIndicator 对数收益率统计矩的状态源
     * @param horizon        在 K 线中的正面预测范围
     * @since 0.22.9
     */
    public MonteCarloPriceForecastIndicator(ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator,
            int horizon) {
        this(builder(stateIndicator).horizon(horizon));
    }

    /**
     * 创建一个具有明确价格来源的单一 K 线预测。
     *
     * @param priceIndicator 价格来源
     * @param stateIndicator 对数收益率统计矩的状态源
     * @since 0.23.1
     */
    public MonteCarloPriceForecastIndicator(Indicator<Num> priceIndicator,
            ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator) {
        this(priceIndicator, stateIndicator, 1);
    }

    /**
     * 以明确的价格来源和期限创建预测。
     *
     * @param priceIndicator 价格来源
     * @param stateIndicator 对数收益率统计矩的状态源
     * @param horizon        在 K 线中的正面预测范围
     * @since 0.23.1
     */
    public MonteCarloPriceForecastIndicator(Indicator<Num> priceIndicator,
            ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator, int horizon) {
        this(builder(priceIndicator, stateIndicator).horizon(horizon));
    }

    private MonteCarloPriceForecastIndicator(Builder builder) {
        super(builder.kernel(), builder.priceIndicator, builder.stateIndicator);
        this.priceIndicator = builder.priceIndicator;
        this.stateIndicator = builder.stateIndicator;
        this.returnIndicator = MonteCarloSimulation.validatedReturnIndicator(builder.stateIndicator);
        this.settings = ((MonteCarloKernel) kernel()).settings();
        this.simulationUnstableBars = MonteCarloSimulation.countOfUnstableBars(stateIndicator, returnIndicator,
                settings);
    }

    /**
     * 返回一个用于推断价格来源的构建器。
     *
     * @param stateIndicator 对数收益率统计矩的状态源
     * @return 精确的价格预测构建器
     * @since 0.23.1
     */
    public static Builder builder(ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator) {
        return new Builder(sourceIndicator(stateIndicator), stateIndicator);
    }

    /**
     * 返回一个具有明确价格来源的构建器。
     *
     * @param priceIndicator 价格来源
     * @param stateIndicator 对数收益率统计矩的状态源
     * @return 精确的价格预测构建器
     * @since 0.23.1
     */
    public static Builder builder(Indicator<Num> priceIndicator,
            ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator) {
        return new Builder(priceIndicator, stateIndicator);
    }

    /**
     * 快照显示决策指数的现货价格和稳定对数收益率统计矩，并进行了双精度归一化处理。
     *
     * @since 0.27.1
     */
    @Override
    protected boolean snapshot(int index, double[] rowInputs) {
        if (index < simulationUnstableBars) {
            return false;
        }
        Num price = priceIndicator.getValue(index);
        if (!Num.isFinite(price) || !price.isPositive()) {
            return false;
        }
        ReturnMomentState rawState = stateIndicator.getValue(index);
        if (rawState == null) {
            return false;
        }
        ReturnMoments moments = rawState.moments();
        if (moments == null || moments.index() != index || !moments.isStable()
                || moments.representation() != ReturnRepresentation.LOG || moments.observationCount() <= 0) {
            return false;
        }
        double mean = toDouble(moments.mean());
        double drift = toDouble(moments.drift());
        double variance = toDouble(moments.variance());
        if (Double.isNaN(mean) || Double.isNaN(drift) || Double.isNaN(variance)) {
            return false;
        }
        rowInputs[MonteCarloKernel.INPUT_PRICES] = price.doubleValue();
        rowInputs[MonteCarloKernel.INPUT_MEANS] = mean;
        rowInputs[MonteCarloKernel.INPUT_DRIFTS] = drift;
        rowInputs[MonteCarloKernel.INPUT_VARIANCES] = variance;
        return true;
    }

    /**
     * 返回单根 K 线的历史对数收益率，并转换为双精度浮点数。
     *
     * @since 0.27.1
     */
    @Override
    protected double windowValue(int barIndex) {
        return toDouble(returnIndicator.getValue(barIndex));
    }

    /**
     * 将模拟的累计对数收益率映射到终端价格，并对其进行总结； 任何非有限性的收益率或终止价格都会使预测变得不稳定。
     *
     * @since 0.27.1
     */
    @Override
    protected Forecast decode(int index, double[] outputs) {
        Num price = priceIndicator.getValue(index);
        Num exponentLimit = price.getNumFactory().numOf(MonteCarloKernel.MAX_EXPONENT);
        List<Num> samples = new ArrayList<>(outputs.length);
        for (double raw : outputs) {
            if (!Double.isFinite(raw)) {
                return unavailable(index);
            }
            Num terminal;
            try {
                terminal = terminalPrice(price, DoubleNum.valueOf(raw), exponentLimit);
            } catch (ArithmeticException exception) {
                return unavailable(index);
            }
            if (terminal == null || !Num.isFinite(terminal)) {
                return unavailable(index);
            }
            samples.add(terminal);
        }
        return Forecast.ofSamples(index, settings.horizon(), samples, settings.quantileProbabilities());
    }

    /**
     * 返回一个不稳定的预测结果。
     *
     * @since 0.27.1
     */
    @Override
    protected Forecast unavailable(int index) {
        return Forecast.unstable(index, settings.horizon());
    }

    /**
     * 将模拟的累积对数收益率与其最终价格进行映射，该最终价格由每个蒙特卡洛价格预测共享，因此所有预测都应用相同的指数和保障措施。
     *
     * @return 当收益率超过指数限制时，终端价格或 {@code null} 在标准化后无法持续存在，或者价格会出现下跌
     */
    static Num terminalPrice(Num price, Num cumulativeReturn, Num exponentLimit) {
        NumFactory numFactory = price.getNumFactory();
        // 双数小数的往返过程与恒等关系相同，只是-0.0 会变成
        // +0.0，加上 0.0 后，可以再现没有每个样本 BigDecimal 的情况。
        Num normalizedReturn = cumulativeReturn instanceof DoubleNum && numFactory instanceof DoubleNumFactory
                ? DoubleNum.valueOf(cumulativeReturn.doubleValue() + 0.0d)
                : numFactory.numOf(cumulativeReturn.bigDecimalValue());
        if (!Num.isFinite(normalizedReturn) || normalizedReturn.isZero() && !cumulativeReturn.isZero()
                || normalizedReturn.abs().isGreaterThan(exponentLimit)) {
            return null;
        }
        Num growth = normalizedReturn.exp();
        Num terminalPrice = price.multipliedBy(growth);
        return terminalPrice.isZero() && !growth.isZero() ? null : terminalPrice;
    }

    /**
     * 将序列值转换为双精度数，如果值不是有限值或低于零，则返回 NaN。对于 {@link DoubleNum}，十进制舍入过程本质上是恒等操作，只是
     * {@code -0.0} 变为 {@code +0.0}，再加上 {@code 0.0}，就可以在不进行每值十进制转换的情况下得到结果。
     */
    private static double toDouble(Num value) {
        if (value instanceof DoubleNum) {
            double raw = value.doubleValue();
            return Double.isFinite(raw) ? raw + 0.0d : Double.NaN;
        }
        if (!Num.isFinite(value)) {
            return Double.NaN;
        }
        Num normalized = DoubleNumFactory.getInstance().numOf(value.bigDecimalValue());
        return Num.isFinite(normalized) && (!normalized.isZero() || value.isZero()) ? normalized.doubleValue()
                : Double.NaN;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    public Forecast getValue(int index) {
        if (index >= 0 && index < getBarSeries().getRemovedBarsCount()) {
            return Forecast.unstable(index, getHorizon());
        }
        return super.getValue(index);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.9
     */
    @Override
    public int getCountOfUnstableBars() {
        return Math.max(priceIndicator.getCountOfUnstableBars(), simulationUnstableBars);
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * 在线变点状态在窗口起点前移后重新开始他们的估计，因此所有缓存的预测都必须被丢弃，并从重新启动的后验中重新计算。
     *
     * @since 0.24.2
     */
    @Override
    protected boolean requiresFullCacheInvalidationAfterHeadAdvance() {
        return stateIndicator.restartsAfterHeadAdvance();
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    public int getHorizon() {
        return settings.horizon();
    }

    private static Indicator<Num> sourceIndicator(
            ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator) {
        ReturnForecastStateIndicator<? extends ReturnMomentState> validated = validateStateIndicator(stateIndicator);
        ReturnIndicator returnIndicator = validated.getReturnIndicator();
        if (returnIndicator instanceof LogReturnIndicator logReturns) {
            return logReturns.getSourceIndicator();
        }
        throw new IllegalArgumentException("stateIndicator must use a LogReturnIndicator to infer the price source");
    }

    private static ReturnForecastStateIndicator<? extends ReturnMomentState> validateStateIndicator(
            ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator) {
        ReturnForecastStateIndicator<? extends ReturnMomentState> validated = Objects.requireNonNull(stateIndicator,
                "stateIndicator must not be null");
        if (validated.getReturnRepresentation() != ReturnRepresentation.LOG) {
            throw new IllegalArgumentException("stateIndicator must use ReturnRepresentation.LOG");
        }
        return validated;
    }

    /**
     * 用于高级精确价格模拟的构建器。
     *
     * @since 0.23.1
     */
    public static final class Builder {

        private final Indicator<Num> priceIndicator;
        private final ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator;
        private int horizon = 1;
        private int iterationCount = 1_000;
        private int lookbackBarCount = 252;
        private long seed = 42L;
        private MonteCarloReturnProjectionIndicator.ShockModel shockModel = MonteCarloReturnProjectionIndicator.ShockModel.STANDARDIZED_EMPIRICAL;
        private MonteCarloReturnProjectionIndicator.VolatilityUpdateMode volatilityUpdateMode = MonteCarloReturnProjectionIndicator.VolatilityUpdateMode.CONSTANT;
        private double volatilityDecayFactor = 0.94d;
        private List<Double> quantileProbabilities = Forecast.DEFAULT_QUANTILE_PROBABILITIES;

        private Builder(Indicator<Num> priceIndicator,
                ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator) {
            this.priceIndicator = Objects.requireNonNull(priceIndicator, "priceIndicator must not be null");
            this.stateIndicator = validateStateIndicator(stateIndicator);
        }

        /**
         * 在 K 线中设置正向预测范围。
         *
         * @param value K 线中的范围，最多为 10,000
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder horizon(int value) {
            horizon = value;
            return this;
        }

        /**
         * 设置模拟终端价格的正整数值。
         *
         * @param value 路径数量，最多为 1,000,000，且路径步骤数（时间跨度乘以路径数）最多为 1,000,000,000
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder iterationCount(int value) {
            iterationCount = value;
            return this;
        }

        /**
         * 设置历史收益率的回溯期，必须为正数。
         *
         * @param value K 线中的回溯时间
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder lookbackBarCount(int value) {
            lookbackBarCount = value;
            return this;
        }

        /**
         * 设置确定性的基础种子。
         *
         * @param value 基础随机种子
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder seed(long value) {
            seed = value;
            return this;
        }

        /**
         * 设置模拟的冲击源。
         *
         * @param value 冲击模型
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder shockModel(MonteCarloReturnProjectionIndicator.ShockModel value) {
            shockModel = value;
            return this;
        }

        /**
         * 设定在路径中的波动率行为。
         *
         * @param value 波动率更新模式
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder volatilityUpdateMode(MonteCarloReturnProjectionIndicator.VolatilityUpdateMode value) {
            volatilityUpdateMode = value;
            return this;
        }

        /**
         * 设置用于路径内波动率更新的 EWMA 衰减。
         *
         * @param value {@code (0, 1)} 中的衰减因子
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder volatilityDecayFactor(double value) {
            volatilityDecayFactor = value;
            return this;
        }

        /**
         * 设置从终端价格中总结出的分位数概率。
         *
         * @param probabilities {@code [0, 1]} 中的概率
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder quantiles(double... probabilities) {
            Objects.requireNonNull(probabilities, "probabilities must not be null");
            Double[] boxed = new Double[probabilities.length];
            for (int i = 0; i < probabilities.length; i++) {
                boxed[i] = probabilities[i];
            }
            quantileProbabilities = List.of(boxed);
            return this;
        }

        /**
         * 将冲击路径模拟替换为自定义的蒙特卡洛技术。返回的构建器保留了该构建器的源代码、时间范围、迭代次数、回溯期、种子值以及分位数；冲击模型、波动率更新方式以及衰减因子不适用于自定义技术。
         *
         * @param value 技术生成终端样本
         * @return {@link CustomMonteCarloPriceForecastIndicator} 的构建者
         * @since 0.24.2
         */
        public CustomMonteCarloPriceForecastIndicator.Builder monteCarloMethod(MonteCarloMethod value) {
            return new CustomMonteCarloPriceForecastIndicator.Builder(priceIndicator, stateIndicator, value)
                    .horizon(horizon)
                    .iterationCount(iterationCount)
                    .lookbackBarCount(lookbackBarCount)
                    .seed(seed)
                    .quantileProbabilities(quantileProbabilities);
        }

        /**
         * 构建已验证的精确价格预测。
         *
         * @return 配置的价格预测
         * @since 0.23.1
         */
        public MonteCarloPriceForecastIndicator build() {
            return new MonteCarloPriceForecastIndicator(this);
        }

        private MonteCarloKernel kernel() {
            return new MonteCarloKernel(
                    new MonteCarloSettings(horizon, iterationCount, lookbackBarCount, seed, quantileProbabilities),
                    shockModel, volatilityUpdateMode, volatilityDecayFactor);
        }
    }
}
