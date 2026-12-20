/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast;

import java.util.List;
import java.util.Objects;

import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.analysis.montecarlo.MonteCarloMethod;
import org.ta4j.core.analysis.montecarlo.ShockPathMonteCarloMethod;
import org.ta4j.core.indicators.forecast.projection.Forecast;
import org.ta4j.core.indicators.forecast.projection.ReturnForecastProjectionIndicator;
import org.ta4j.core.indicators.forecast.state.ReturnForecastStateIndicator;
import org.ta4j.core.indicators.forecast.state.ReturnMomentState;

/**
 * 蒙特卡洛累积对数收益率预测指标。
 *
 * @since 0.22.9
 */
public final class MonteCarloReturnProjectionIndicator extends CachedIndicator<Forecast>
        implements ReturnForecastProjectionIndicator {

    private final MonteCarloSimulation simulation;

    /**
     * 以默认设置创建一个单 K 线。
     *
     * @param stateIndicator 对数收益率统计矩的状态源
     * @since 0.22.9
     */
    public MonteCarloReturnProjectionIndicator(
            ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator) {
        this(stateIndicator, 1);
    }

    /**
     * 为所要求的期限创建具有默认设置的预测。
     *
     * @param stateIndicator 对数收益率统计矩的状态源
     * @param horizon        在 K 线中的正面预测范围
     * @since 0.22.9
     */
    public MonteCarloReturnProjectionIndicator(ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator,
            int horizon) {
        this(builder(stateIndicator).horizon(horizon));
    }

    private MonteCarloReturnProjectionIndicator(Builder builder) {
        super(builder.stateIndicator);
        this.simulation = new MonteCarloSimulation(builder.stateIndicator, builder.settings(),
                builder.methodOrDefault());
    }

    /**
     * 返回一个高级设置构建器。
     *
     * @param stateIndicator 返回-时刻状态源
     * @return 蒙特卡洛构建器
     * @since 0.23.1
     */
    public static Builder builder(ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator) {
        return new Builder(stateIndicator);
    }

    @Override
    protected Forecast calculate(int index) {
        return simulation.project(index, value -> value);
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
        return simulation.getCountOfUnstableBars();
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
        return simulation.stateRestartsAfterHeadAdvance();
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    public int getHorizon() {
        return simulation.getHorizon();
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.9
     */
    @Override
    public ReturnRepresentation getReturnRepresentation() {
        return ReturnRepresentation.LOG;
    }

    /**
     * 模拟路径的震源。
     *
     * @since 0.22.9
     */
    public enum ShockModel {
        /** 采样原始历史收益率数据。 */
        HISTORICAL_BOOTSTRAP,
        /** 样本标准化后的经验残差。 */
        STANDARDIZED_EMPIRICAL,
        /**
         * 使用加性高斯核平滑技术（参考 Silverman 带宽）对样本标准化经验残差进行平滑处理，使样本支持范围超出观测到的残差极端值。
         *
         * @since 0.24.2
         */
        SMOOTHED_EMPIRICAL,
        /** 采样标准正态冲击值。 */
        NORMAL
    }

    /**
     * 模拟路径中的波动率行为。
     *
     * @since 0.22.9
     */
    public enum VolatilityUpdateMode {
        /** 保持波动率固定。 */
        CONSTANT,
        /** 在每次模拟步骤后，使用 EWMA 方法更新方差。 */
        EWMA
    }

    /**
     * 用于高级蒙特卡洛设置的构建器
     *
     * @since 0.22.9
     */
    public static final class Builder {

        private final ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator;
        private int horizon = 1;
        private int iterationCount = 1_000;
        private int lookbackBarCount = 252;
        private long seed = 42L;
        private ShockModel shockModel = ShockModel.STANDARDIZED_EMPIRICAL;
        private VolatilityUpdateMode volatilityUpdateMode = VolatilityUpdateMode.CONSTANT;
        private double volatilityDecayFactor = 0.94d;
        private List<Double> quantileProbabilities = Forecast.DEFAULT_QUANTILE_PROBABILITIES;
        private MonteCarloMethod monteCarloMethod;

        private Builder(ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator) {
            this.stateIndicator = Objects.requireNonNull(stateIndicator, "stateIndicator must not be null");
        }

        /**
         * 在 K 线中设置正向预测范围。
         *
         * @param value K 线中的范围，最多为 10,000
         * @return 当前构建器
         * @since 0.22.9
         */
        public Builder horizon(int value) {
            horizon = value;
            return this;
        }

        /**
         * 设置模拟的终端路径的正数数量。
         *
         * @param value 路径数量，最多为 1,000,000，且路径步骤数（时间跨度乘以路径数）最多为 1,000,000,000
         * @return 当前构建器
         * @since 0.22.9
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
         * @since 0.22.9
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
         * @since 0.22.9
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
         * @since 0.22.9
         */
        public Builder shockModel(ShockModel value) {
            shockModel = value;
            return this;
        }

        /**
         * 设定在路径中的波动率行为。
         *
         * @param value 波动率更新模式
         * @return 当前构建器
         * @since 0.22.9
         */
        public Builder volatilityUpdateMode(VolatilityUpdateMode value) {
            volatilityUpdateMode = value;
            return this;
        }

        /**
         * 设置用于路径内波动率更新的 EWMA 衰减。
         *
         * @param value {@code (0, 1)} 中的衰减因子
         * @return 当前构建器
         * @since 0.22.9
         */
        public Builder volatilityDecayFactor(double value) {
            volatilityDecayFactor = value;
            return this;
        }

        /**
         * 设置从终端路径中总结出的分位数概率。
         *
         * @param probabilities {@code [0, 1]} 中的概率
         * @return 当前构建器
         * @since 0.22.9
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
         * 用自定义实现替代了蒙特卡洛技术，替换了配置的冲击模型、波动率更新模式和衰减因子。
         *
         * @param value 技术生成终端样本
         * @return 当前构建器
         * @since 0.24.2
         */
        public Builder monteCarloMethod(MonteCarloMethod value) {
            monteCarloMethod = Objects.requireNonNull(value, "monteCarloMethod must not be null");
            return this;
        }

        /**
         * 构建经过验证的预测指标。
         *
         * @return 配置好的预测
         * @since 0.22.9
         */
        public MonteCarloReturnProjectionIndicator build() {
            return new MonteCarloReturnProjectionIndicator(this);
        }

        private MonteCarloSettings settings() {
            return new MonteCarloSettings(horizon, iterationCount, lookbackBarCount, seed, quantileProbabilities);
        }

        private MonteCarloMethod methodOrDefault() {
            return monteCarloMethod != null ? monteCarloMethod
                    : new ShockPathMonteCarloMethod(shockModel, volatilityUpdateMode, volatilityDecayFactor);
        }
    }
}
