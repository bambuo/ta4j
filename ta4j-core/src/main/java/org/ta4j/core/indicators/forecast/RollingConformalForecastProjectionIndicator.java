/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.indicators.ReturnIndicator;
import org.ta4j.core.indicators.forecast.projection.Forecast;
import org.ta4j.core.indicators.forecast.projection.ForecastProjectionIndicator;
import org.ta4j.core.indicators.forecast.projection.ReturnForecastProjectionIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 应用滚动、有限样本一致性校准来预测尾部风险。
 *
 * <p>
 * 校准仅使用那些在查询索引时其配置的时间范围已完全成熟的预测决策。 不符合度评分是历史预测中位数的绝对误差。
 * 选定的有限样本得分从下尾部分的分位数中减去，然后加到上尾部分的分位数上，而均值、中位数、标准差和 {@link Forecast#support()
 * support}保持不变。 一个稳定的结果至少需要有一个已配置的非中位数分位数来进行校准。
 *
 * <p>
 * 通用值预测使用在 {@code decisionIndex + horizon} 时实现的指标值；
 *
 * <pre>{@code
 * var calibrated = new RollingConformalForecastProjectionIndicator(baseForecast, closePrice);
 * }</pre>
 *
 * 累积对数收益率预测使用
 * {@link #cumulativeLogReturnBuilder(ReturnForecastProjectionIndicator, ReturnIndicator)}。
 * 该路径保留了 {@link ReturnForecastProjectionIndicator} 合约。 该预测在 30 个有效的校准行成熟之前无法使用。
 *
 * @since 0.23.1
 */
public final class RollingConformalForecastProjectionIndicator extends CachedIndicator<Forecast>
        implements ForecastProjectionIndicator {

    private final ForecastProjectionIndicator baseForecast;
    private final RealizedValue realizedValue;
    private final int horizon;
    private final int calibrationWindow;
    private final int minimumFiniteSampleCount;
    private final double targetCoverage;
    private final int realizationDecisionWarmup;

    /**
     * 使用操作符默认值创建滚动共形包装器。
     *
     * @param baseForecast           预测以校准
     * @param realizedValueIndicator 在预测到期时观察到的实现价值
     * @since 0.23.1
     */
    public RollingConformalForecastProjectionIndicator(ForecastProjectionIndicator baseForecast,
            Indicator<Num> realizedValueIndicator) {
        this(builder(baseForecast, realizedValueIndicator));
    }

    private RollingConformalForecastProjectionIndicator(Builder builder) {
        super(validatedAnchor(builder));
        this.baseForecast = builder.baseForecast;
        this.realizedValue = builder.realizedValue;
        this.horizon = builder.baseForecast.getHorizon();
        this.calibrationWindow = builder.calibrationWindow;
        this.targetCoverage = builder.targetCoverage;
        this.minimumFiniteSampleCount = minimumFiniteSampleCount(builder.minimumCalibrationCount,
                builder.calibrationWindow, builder.targetCoverage);
        this.realizationDecisionWarmup = builder.realizationDecisionWarmup;
    }

    /**
     * 启动一个高级构建器，用于预测到期时观察到的数值。
     *
     * @param baseForecast           预测以校准
     * @param realizedValueIndicator 从同一系列中提取实现价值来源。
     * @return 滚动一致性构建器
     * @since 0.23.1
     */
    public static Builder builder(ForecastProjectionIndicator baseForecast, Indicator<Num> realizedValueIndicator) {
        ForecastProjectionIndicator validatedBase = Objects.requireNonNull(baseForecast,
                "baseForecast must not be null");
        Indicator<Num> validatedRealized = Objects.requireNonNull(realizedValueIndicator,
                "realizedValueIndicator must not be null");
        IndicatorUtils.requireSameSeries(validatedBase, validatedRealized);
        int decisionWarmup = Math.max(0, validatedRealized.getCountOfUnstableBars() - validatedBase.getHorizon());
        return new Builder(validatedBase, validatedRealized, decisionWarmup,
                decisionIndex -> validatedRealized.getValue(decisionIndex + validatedBase.getHorizon()));
    }

    /**
     * 启动一个高级构建器，其实现结果是在每个预测时间范围内累计的对数收益率。
     *
     * @param baseForecast 基础累计对数收益率预测
     * @param logReturns   来自同一序列的对数收益率序列。
     * @return 语义型滚动符合性收益率构建器
     * @since 0.23.1
     */
    public static ReturnBuilder cumulativeLogReturnBuilder(ReturnForecastProjectionIndicator baseForecast,
            ReturnIndicator logReturns) {
        ReturnForecastProjectionIndicator validatedBase = Objects.requireNonNull(baseForecast,
                "baseForecast must not be null");
        ReturnIndicator validatedReturns = Objects.requireNonNull(logReturns, "logReturns must not be null");
        if (validatedBase.getReturnRepresentation() != ReturnRepresentation.LOG
                || validatedReturns.getReturnRepresentation() != ReturnRepresentation.LOG) {
            throw new IllegalArgumentException("baseForecast and logReturns must use ReturnRepresentation.LOG");
        }
        IndicatorUtils.requireSameSeries(validatedBase, validatedReturns);
        int decisionWarmup = Math.max(0, validatedReturns.getCountOfUnstableBars() - 1);
        Builder delegate = new Builder(validatedBase, validatedReturns, decisionWarmup,
                decisionIndex -> cumulativeLogReturn(validatedReturns, decisionIndex, validatedBase.getHorizon()));
        return new ReturnBuilder(delegate);
    }

    @Override
    protected Forecast calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return Forecast.unstable(index, horizon);
        }
        Forecast current = exactForecast(baseForecast.getValue(index), index);
        if (current == null || !current.isStable()) {
            return Forecast.unstable(index, horizon);
        }
        if (current.quantiles().keySet().stream().noneMatch(probability -> Double.compare(probability, 0.5d) != 0)) {
            return Forecast.unstable(index, horizon);
        }
        NumFactory numFactory = current.mean().getNumFactory();
        int lastMaturedDecision = index - horizon;
        int firstUsableDecision = Math.max(baseForecast.getCountOfUnstableBars(), realizationDecisionWarmup);
        int firstDecision = Math.max(Math.max(getBarSeries().getBeginIndex(), firstUsableDecision),
                lastMaturedDecision - calibrationWindow + 1);
        List<Num> scores = new ArrayList<>(calibrationWindow);
        for (int decisionIndex = firstDecision; decisionIndex <= lastMaturedDecision; decisionIndex++) {
            Forecast historical = exactForecast(baseForecast.getValue(decisionIndex), decisionIndex);
            if (historical == null || !historical.isStable()) {
                continue;
            }
            Num predictedMedian = normalize(historical.median(), numFactory);
            Num realized = normalize(realizedValue.valueAtMaturity(decisionIndex), numFactory);
            if (predictedMedian == null || realized == null) {
                continue;
            }
            Num score = realized.minus(predictedMedian).abs();
            if (Num.isFinite(score)) {
                scores.add(score);
            }
        }
        if (scores.size() < minimumFiniteSampleCount) {
            return Forecast.unstable(index, horizon);
        }

        scores.sort(Num::compareTo);
        int rank = (int) Math.ceil((scores.size() + 1d) * targetCoverage);
        Num adjustment = scores.get(rank - 1);
        if (adjustment.isPositive() && current.standardDeviation().isZero()) {
            return Forecast.unstable(index, horizon);
        }
        return widen(current, adjustment, numFactory);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    public Forecast getValue(int index) {
        if (index >= 0 && index < getBarSeries().getRemovedBarsCount()) {
            return Forecast.unstable(index, horizon);
        }
        return super.getValue(index);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    public int getCountOfUnstableBars() {
        return Math.max(baseForecast.getCountOfUnstableBars(), realizationDecisionWarmup) + horizon
                + minimumFiniteSampleCount - 1;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    public int getHorizon() {
        return horizon;
    }

    private Forecast exactForecast(Forecast forecast, int expectedIndex) {
        return forecast != null && forecast.decisionIndex() == expectedIndex && forecast.horizon() == horizon ? forecast
                : null;
    }

    private Forecast widen(Forecast base, Num adjustment, NumFactory numFactory) {
        Map<Double, Num> widened = new LinkedHashMap<>();
        for (Map.Entry<Double, Num> entry : base.quantiles().entrySet()) {
            Num value = normalize(entry.getValue(), numFactory);
            if (value == null) {
                return Forecast.unstable(base.decisionIndex(), horizon);
            }
            if (entry.getKey() < 0.5d) {
                value = value.minus(adjustment);
            } else if (entry.getKey() > 0.5d) {
                value = value.plus(adjustment);
            }
            if (!Num.isFinite(value)) {
                return Forecast.unstable(base.decisionIndex(), horizon);
            }
            widened.put(entry.getKey(), value);
        }
        try {
            return Forecast.builder(base.decisionIndex(), horizon, numFactory, base.support())
                    .mean(base.mean())
                    .median(base.median())
                    .standardDeviation(base.standardDeviation())
                    .quantiles(widened)
                    .build();
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return Forecast.unstable(base.decisionIndex(), horizon);
        }
    }

    private static Num cumulativeLogReturn(ReturnIndicator logReturns, int decisionIndex, int horizon) {
        NumFactory numFactory = logReturns.getBarSeries().numFactory();
        Num result = numFactory.zero();
        for (int offset = 1; offset <= horizon; offset++) {
            Num value = normalize(logReturns.getValue(decisionIndex + offset), numFactory);
            if (value == null) {
                return null;
            }
            result = result.plus(value);
            if (!Num.isFinite(result)) {
                return null;
            }
        }
        return result;
    }

    private static Num normalize(Num value, NumFactory numFactory) {
        if (!Num.isFinite(value)) {
            return null;
        }
        Num normalized = numFactory.numOf(value.bigDecimalValue());
        return Num.isFinite(normalized) && (!normalized.isZero() || value.isZero()) ? normalized : null;
    }

    private static int minimumFiniteSampleCount(int configuredMinimum, int calibrationWindow, double coverage) {
        if (!supportsCoverage(calibrationWindow, coverage)) {
            throw new IllegalArgumentException("calibrationWindow is too small for targetCoverage");
        }
        int low = configuredMinimum;
        int high = calibrationWindow;
        while (low < high) {
            int middle = low + (high - low) / 2;
            if (supportsCoverage(middle, coverage)) {
                high = middle;
            } else {
                low = middle + 1;
            }
        }
        return low;
    }

    private static boolean supportsCoverage(int scoreCount, double coverage) {
        return Math.ceil((scoreCount + 1d) * coverage) <= scoreCount;
    }

    private static Indicator<?> validatedAnchor(Builder builder) {
        builder.validate();
        return builder.seriesAnchor;
    }

    @FunctionalInterface
    private interface RealizedValue {
        Num valueAtMaturity(int decisionIndex);
    }

    private record ReturnProjection(
            RollingConformalForecastProjectionIndicator delegate) implements ReturnForecastProjectionIndicator {

        @Override
        public Forecast getValue(int index) {
            return delegate.getValue(index);
        }

        @Override
        public BarSeries getBarSeries() {
            return delegate.getBarSeries();
        }

        @Override
        public int getCountOfUnstableBars() {
            return delegate.getCountOfUnstableBars();
        }

        @Override
        public int getHorizon() {
            return delegate.getHorizon();
        }

        @Override
        public ReturnRepresentation getReturnRepresentation() {
            return ReturnRepresentation.LOG;
        }
    }

    /**
     * 用于累计对数收益率一致性校准的构建器。
     *
     * <p>
     * 该构建的投影保留了语义 {@link ReturnForecastProjectionIndicator} 合约，并报告了
     * {@link ReturnRepresentation#LOG}。
     *
     * @since 0.23.1
     */
    public static final class ReturnBuilder {

        private final Builder delegate;

        private ReturnBuilder(Builder delegate) {
            this.delegate = delegate;
        }

        /**
         * 设置用于有限样本得分排名的目标边际覆盖率。
         *
         * @param value {@code (0, 1)} 中的覆盖情况
         * @return 当前构建器
         * @since 0.23.1
         */
        public ReturnBuilder targetCoverage(double value) {
            delegate.targetCoverage(value);
            return this;
        }

        /**
         * 设置最近已到期决策行的最大检查数量。
         *
         * @param value 正向滚动窗口大小
         * @return 当前构建器
         * @since 0.23.1
         */
        public ReturnBuilder calibrationWindow(int value) {
            delegate.calibrationWindow(value);
            return this;
        }

        /**
         * 设定了输出之前所需的有效校准分数下限。 有限样本覆盖等级可能需要更多的分数。
         *
         * @param value 正值最小值不大于校准窗口
         * @return 当前构建器
         * @since 0.23.1
         */
        public ReturnBuilder minimumCalibrationCount(int value) {
            delegate.minimumCalibrationCount(value);
            return this;
        }

        /**
         * 构建经过验证的、具有语义类型化的返回投影。
         *
         * @return 已配置的累计对数收益率预测
         * @since 0.23.1
         */
        public ReturnForecastProjectionIndicator build() {
            return new ReturnProjection(delegate.build());
        }
    }

    /**
     * 适用于高级滚动对应设置的构建器。
     *
     * @since 0.23.1
     */
    public static final class Builder {

        private final ForecastProjectionIndicator baseForecast;
        private final Indicator<?> seriesAnchor;
        private final int realizationDecisionWarmup;
        private final RealizedValue realizedValue;
        private double targetCoverage = 0.90d;
        private int calibrationWindow = 252;
        private int minimumCalibrationCount = 30;

        private Builder(ForecastProjectionIndicator baseForecast, Indicator<?> seriesAnchor,
                int realizationDecisionWarmup, RealizedValue realizedValue) {
            this.baseForecast = baseForecast;
            this.seriesAnchor = seriesAnchor;
            this.realizationDecisionWarmup = realizationDecisionWarmup;
            this.realizedValue = realizedValue;
        }

        /**
         * 设置用于有限样本得分排名的目标边际覆盖率。
         *
         * @param value {@code (0, 1)} 中的覆盖情况
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder targetCoverage(double value) {
            targetCoverage = value;
            return this;
        }

        /**
         * 设置最近已到期决策行的最大检查数量。
         *
         * @param value 正向滚动窗口大小
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder calibrationWindow(int value) {
            calibrationWindow = value;
            return this;
        }

        /**
         * 设定了输出之前所需的有效校准分数下限。 有限样本覆盖等级可能需要更多的分数。
         *
         * @param value 正值最小值不大于校准窗口
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder minimumCalibrationCount(int value) {
            minimumCalibrationCount = value;
            return this;
        }

        /**
         * 构建经过验证的滚动共形投影。
         *
         * @return 配置好的预测
         * @since 0.23.1
         */
        public RollingConformalForecastProjectionIndicator build() {
            validate();
            return new RollingConformalForecastProjectionIndicator(this);
        }

        private void validate() {
            if (baseForecast.getHorizon() < 1) {
                throw new IllegalArgumentException("baseForecast horizon must be >= 1");
            }
            if (!Double.isFinite(targetCoverage) || targetCoverage <= 0d || targetCoverage >= 1d) {
                throw new IllegalArgumentException("targetCoverage must be in (0, 1)");
            }
            if (calibrationWindow < 1 || minimumCalibrationCount < 1 || minimumCalibrationCount > calibrationWindow) {
                throw new IllegalArgumentException(
                        "calibrationWindow must be >= minimumCalibrationCount and both must be >= 1");
            }
            if (!supportsCoverage(calibrationWindow, targetCoverage)) {
                throw new IllegalArgumentException("calibrationWindow is too small for targetCoverage");
            }
        }
    }
}
