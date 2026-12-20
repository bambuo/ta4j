/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.function.IntFunction;
import java.util.random.RandomGenerator;

import org.ta4j.core.analysis.montecarlo.MonteCarloContext;
import org.ta4j.core.analysis.montecarlo.MonteCarloMethod;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.indicators.ReturnIndicator;
import org.ta4j.core.indicators.forecast.projection.Forecast;
import org.ta4j.core.indicators.forecast.state.ReturnForecastStateIndicator;
import org.ta4j.core.indicators.forecast.state.ReturnMomentState;
import org.ta4j.core.indicators.forecast.state.ReturnMoments;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 所有蒙特卡洛预测指标共享的模拟引擎。
 *
 * <p>
 * 拥有所有与技术无关的功能：稳定性门控、历史窗口组装、确定性种子导出、终端值映射以及预测组装。可更换的 {@link MonteCarloMethod}
 * 接收准备好的 {@link MonteCarloContext} 并生成终端样本。
 *
 * <p>
 * 每条模拟路径都源自其自身的确定性流（{@link MonteCarloContext#randomForPath(int)}），因此无论路径执行顺序如何，预测结果都是可重复的——这一特性使得加速评估能够逐位匹配
 * CPU 处理速度。
 */
final class MonteCarloSimulation {

    private final ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator;
    private final ReturnIndicator returnIndicator;
    private final MonteCarloSettings settings;
    private final MonteCarloMethod method;

    MonteCarloSimulation(ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator,
            MonteCarloSettings settings, MonteCarloMethod method) {
        this.stateIndicator = stateIndicator;
        this.returnIndicator = validatedReturnIndicator(stateIndicator);
        this.settings = Objects.requireNonNull(settings, "settings must not be null");
        this.method = Objects.requireNonNull(method, "method must not be null");
    }

    /**
     * 在窗口起点前移之后，标的资产是否会重新开始其估值过程，这迫使相关预测者丢弃他们所有的缓存数据。
     *
     * @return 当状态在窗口起点前移后重新开始时，{@code true}
     * @since 0.24.2
     */
    boolean stateRestartsAfterHeadAdvance() {
        return stateIndicator.restartsAfterHeadAdvance();
    }

    Forecast project(int index, TerminalValueMapper mapper) {
        if (index < getCountOfUnstableBars()) {
            return Forecast.unstable(index, settings.horizon());
        }
        ReturnMomentState rawState = stateIndicator.getValue(index);
        if (rawState == null) {
            return Forecast.unstable(index, settings.horizon());
        }
        ReturnMoments moments = rawState.moments();
        if (moments == null || moments.index() != index || !moments.isStable()
                || moments.representation() != ReturnRepresentation.LOG) {
            return Forecast.unstable(index, settings.horizon());
        }
        NumFactory numFactory = returnIndicator.getBarSeries().numFactory();
        List<Num> historicalReturns = historicalReturns(index, numFactory);
        if (historicalReturns.size() != settings.lookbackBarCount()) {
            return Forecast.unstable(index, settings.horizon());
        }

        RandomGenerator random = new SplittableRandom(mixSeed(settings.seed(), index, settings.horizon()));
        IntFunction<RandomGenerator> perPathRandoms = path -> DeterministicRandom.forPath(settings.seed(), index,
                settings.horizon(), path);
        List<Num> terminalSamples = method.terminalReturns(new MonteCarloContext(index, settings.horizon(),
                settings.iterationCount(), historicalReturns, moments, random, numFactory, perPathRandoms));
        if (terminalSamples == null || terminalSamples.size() != settings.iterationCount()) {
            return Forecast.unstable(index, settings.horizon());
        }
        List<Num> terminalValues = new ArrayList<>(terminalSamples.size());
        for (Num cumulativeReturn : terminalSamples) {
            if (!Num.isFinite(cumulativeReturn)) {
                return Forecast.unstable(index, settings.horizon());
            }
            if (cumulativeReturn.getNumFactory() != numFactory) {
                cumulativeReturn = numFactory.numOf(cumulativeReturn.getDelegate());
            }
            Num terminalValue;
            try {
                terminalValue = mapper.map(cumulativeReturn);
            } catch (ArithmeticException exception) {
                return Forecast.unstable(index, settings.horizon());
            }
            if (!Num.isFinite(terminalValue)) {
                return Forecast.unstable(index, settings.horizon());
            }
            terminalValues.add(terminalValue);
        }
        try {
            return Forecast.ofSamples(index, settings.horizon(), terminalValues, settings.quantileProbabilities());
        } catch (IllegalArgumentException | ArithmeticException unrepresentable) {
            return Forecast.unstable(index, settings.horizon());
        }
    }

    int getCountOfUnstableBars() {
        return countOfUnstableBars(stateIndicator, returnIndicator, settings);
    }

    /**
     * 返回状态稳定且完整收益率窗口稳定的第一个索引。
     */
    static int countOfUnstableBars(ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator,
            ReturnIndicator returnIndicator, MonteCarloSettings settings) {
        return Math.max(stateIndicator.getCountOfUnstableBars(),
                returnIndicator.getCountOfUnstableBars() + settings.lookbackBarCount() - 1);
    }

    int getHorizon() {
        return settings.horizon();
    }

    private List<Num> historicalReturns(int index, NumFactory numFactory) {
        List<Num> historicalReturns = new ArrayList<>(settings.lookbackBarCount());
        for (int barIndex = index - settings.lookbackBarCount() + 1; barIndex <= index; barIndex++) {
            Num value = normalize(returnIndicator.getValue(barIndex), numFactory);
            if (value == null) {
                return List.of();
            }
            historicalReturns.add(value);
        }
        return historicalReturns;
    }

    /**
     * 校验对数收益率状态源并返回其收益率指标。该指标必须与状态使用同一序列。
     */
    static ReturnIndicator validatedReturnIndicator(
            ReturnForecastStateIndicator<? extends ReturnMomentState> stateIndicator) {
        ReturnForecastStateIndicator<? extends ReturnMomentState> validated = Objects.requireNonNull(stateIndicator,
                "stateIndicator must not be null");
        ReturnIndicator source = Objects.requireNonNull(validated.getReturnIndicator(),
                "stateIndicator returnIndicator must not be null");
        if (source.getReturnRepresentation() != ReturnRepresentation.LOG
                || validated.getReturnRepresentation() != ReturnRepresentation.LOG) {
            throw new IllegalArgumentException("stateIndicator must use ReturnRepresentation.LOG");
        }
        IndicatorUtils.requireSameSeries(source, validated);
        return source;
    }

    private static Num normalize(Num value, NumFactory numFactory) {
        if (!Num.isFinite(value)) {
            return null;
        }
        Num normalized = numFactory.numOf(value.bigDecimalValue());
        return Num.isFinite(normalized) && (!normalized.isZero() || value.isZero()) ? normalized : null;
    }

    private static long mixSeed(long seed, int index, int horizon) {
        long value = seed;
        value ^= 0x9E3779B97F4A7C15L + ((long) index << 32) + index;
        value = Long.rotateLeft(value, 27) * 0x3C79AC492BA7B653L;
        value ^= 0x1C69B3F74AC4AE35L + horizon;
        value = Long.rotateLeft(value, 31) * 0x1C69B3F74AC4AE35L;
        return value ^ value >>> 33;
    }

    @FunctionalInterface
    interface TerminalValueMapper {
        Num map(Num cumulativeReturn);
    }

    /**
     * 基于计数器确定的随机生成器，其用于一个模拟路径的流仅依赖于种子衍生输入，而从不依赖于执行顺序。
     */
    static final class DeterministicRandom implements RandomGenerator {

        private long state;

        private DeterministicRandom(long state) {
            this.state = state;
        }

        static DeterministicRandom forPath(long seed, int decisionIndex, int horizon, int pathIndex) {
            return new DeterministicRandom(MonteCarloKernel.initialPathState(seed, decisionIndex, horizon, pathIndex));
        }

        /** 在另一个路径的流首次出现时重新启动此生成器。 */
        void resetToPath(long seed, int decisionIndex, int horizon, int pathIndex) {
            state = MonteCarloKernel.initialPathState(seed, decisionIndex, horizon, pathIndex);
        }

        /**
         * {@inheritDoc}
         *
         * @since 0.27.1
         */
        @Override
        public int nextInt(int bound) {
            if (bound <= 0) {
                throw new IllegalArgumentException("bound must be > 0");
            }
            long candidate = nextLong() >>> 1;
            long remainder = candidate % bound;
            while (candidate - remainder + bound - 1 < 0L) {
                candidate = nextLong() >>> 1;
                remainder = candidate % bound;
            }
            return (int) remainder;
        }

        /**
         * {@inheritDoc}
         *
         * @since 0.27.1
         */
        @Override
        public double nextGaussian() {
            return MonteCarloKernel.gaussian(nextDouble(), nextDouble());
        }

        /**
         * {@inheritDoc}
         *
         * @since 0.27.1
         */
        @Override
        public int nextInt() {
            return (int) nextLong();
        }

        /**
         * {@inheritDoc}
         *
         * @since 0.27.1
         */
        @Override
        public long nextLong() {
            state = MonteCarloKernel.advanceState(state);
            return MonteCarloKernel.mix64(state);
        }

        /**
         * {@inheritDoc}
         *
         * @since 0.27.1
         */
        @Override
        public double nextDouble() {
            return MonteCarloKernel.toUnitDouble(nextLong());
        }

        /**
         * {@inheritDoc}
         *
         * @since 0.27.1
         */
        @Override
        public float nextFloat() {
            // 24 个随机的尾数位可以确保结果严格低于 1.0f；缩小 nextDouble()的值会将接近 1 的结果四舍五入到正好为 1.0f。
            return (nextLong() >>> 40) * 0x1.0p-24f;
        }

        /**
         * {@inheritDoc}
         *
         * @since 0.27.1
         */
        @Override
        public boolean nextBoolean() {
            return nextLong() < 0L;
        }
    }
}
