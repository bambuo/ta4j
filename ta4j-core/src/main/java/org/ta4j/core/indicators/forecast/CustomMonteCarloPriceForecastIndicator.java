/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast;

import java.util.List;
import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.analysis.montecarlo.MonteCarloMethod;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.forecast.projection.Forecast;
import org.ta4j.core.indicators.forecast.projection.ForecastProjectionIndicator;
import org.ta4j.core.indicators.forecast.state.ReturnForecastStateIndicator;
import org.ta4j.core.indicators.forecast.state.ReturnMomentState;
import org.ta4j.core.num.Num;

/**
 * 由自定义 {@link MonteCarloMethod} 驱动的蒙特卡洛终端价格预测。
 *
 * <p>
 * 该方法生成了序列中 {@code Num} 类型的累积对数收益率； 每个数值都对应其最终价格，指数与
 * {@link MonteCarloPriceForecastIndicator} 相同，并且在分布总结之前保持不变。通过
 * {@link MonteCarloPriceForecastIndicator.Builder#monteCarloMethod(MonteCarloMethod)}
 * 构建。 自定义方法始终在 CPU 上运行。
 *
 * @since 0.27.1
 */
public final class CustomMonteCarloPriceForecastIndicator extends CachedIndicator<Forecast>
        implements ForecastProjectionIndicator {

    private final Indicator<Num> priceIndicator;
    private final MonteCarloSimulation simulation;

    private CustomMonteCarloPriceForecastIndicator(Builder builder) {
        super(builder.priceIndicator, builder.stateIndicator);
        this.priceIndicator = builder.priceIndicator;
        this.simulation = new MonteCarloSimulation(
                builder.stateIndicator, new MonteCarloSettings(builder.horizon, builder.iterationCount,
                        builder.lookbackBarCount, builder.seed, builder.quantileProbabilities),
                builder.monteCarloMethod);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
     */
    @Override
    protected Forecast calculate(int index) {
        Num price = priceIndicator.getValue(index);
        if (!Num.isFinite(price) || !price.isPositive()) {
            return Forecast.unstable(index, getHorizon());
        }
        Num exponentLimit = price.getNumFactory().numOf(MonteCarloKernel.MAX_EXPONENT);
        return simulation.project(index, cumulativeReturn -> MonteCarloPriceForecastIndicator.terminalPrice(price,
                cumulativeReturn, exponentLimit));
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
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
     * @since 0.27.1
     */
    @Override
    public int getCountOfUnstableBars() {
        return Math.max(priceIndicator.getCountOfUnstableBars(), simulation.getCountOfUnstableBars());
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * 在线变点状态在窗口起点前移后重新开始他们的估计，因此所有缓存的预测都必须被丢弃，并从重新启动的后验中重新计算。
     *
     * @since 0.27.1
     */
    @Override
    protected boolean requiresFullCacheInvalidationAfterHeadAdvance() {
        return simulation.stateRestartsAfterHeadAdvance();
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
     */
    @Override
    public int getHorizon() {
        return simulation.getHorizon();
    }

    /**
     * 从
     * {@link MonteCarloPriceForecastIndicator.Builder#monteCarloMethod(MonteCarloMethod)}
     * 中获取的自定义方法价格预测的构建者。
     *
     * @since 0.27.1
     */
    public static final class Builder {

        private final Indicator<Num> priceIndicator;
        private final ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator;
        private final MonteCarloMethod monteCarloMethod;
        private int horizon;
        private int iterationCount;
        private int lookbackBarCount;
        private long seed;
        private List<Double> quantileProbabilities;

        Builder(Indicator<Num> priceIndicator, ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator,
                MonteCarloMethod monteCarloMethod) {
            this.priceIndicator = priceIndicator;
            this.stateIndicator = stateIndicator;
            this.monteCarloMethod = Objects.requireNonNull(monteCarloMethod, "monteCarloMethod must not be null");
        }

        /**
         * 在 K 线中设置正向预测范围。
         *
         * @param value K 线中的范围，最多为 10,000
         * @return 当前构建器
         * @since 0.27.1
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
         * @since 0.27.1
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
         * @since 0.27.1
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
         * @since 0.27.1
         */
        public Builder seed(long value) {
            seed = value;
            return this;
        }

        /**
         * 设置从终端价格中总结出的分位数概率。
         *
         * @param probabilities {@code [0, 1]} 中的概率
         * @return 当前构建器
         * @since 0.27.1
         */
        public Builder quantiles(double... probabilities) {
            Objects.requireNonNull(probabilities, "probabilities must not be null");
            Double[] boxed = new Double[probabilities.length];
            for (int i = 0; i < probabilities.length; i++) {
                boxed[i] = probabilities[i];
            }
            return quantileProbabilities(List.of(boxed));
        }

        Builder quantileProbabilities(List<Double> probabilities) {
            quantileProbabilities = probabilities;
            return this;
        }

        /**
         * 构建经过验证的自定义方法价格预测。
         *
         * @return 配置的价格预测
         * @since 0.27.1
         */
        public CustomMonteCarloPriceForecastIndicator build() {
            return new CustomMonteCarloPriceForecastIndicator(this);
        }
    }
}
