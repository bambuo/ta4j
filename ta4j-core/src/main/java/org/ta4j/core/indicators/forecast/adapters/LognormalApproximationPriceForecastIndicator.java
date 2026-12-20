/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.adapters;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

import org.apache.commons.math3.distribution.NormalDistribution;
import org.ta4j.core.Indicator;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.forecast.projection.Forecast;
import org.ta4j.core.indicators.forecast.projection.ForecastProjectionIndicator;
import org.ta4j.core.indicators.forecast.projection.ForecastSupport;
import org.ta4j.core.indicators.forecast.projection.ReturnForecastProjectionIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 根据累计对数收益率统计矩，拟合出一个一致的对数正态分布价格近似模型。
 *
 * <p>
 * 这是一份仅包含摘要的近似结果，而非经验性路径转换。均值、中位数、标准差以及所有保留的分位数都来自一个拟合的对数正态分布。当蒙特卡洛终端路径可用时，请使用
 * {@link org.ta4j.core.indicators.forecast.MonteCarloPriceForecastIndicator}。
 *
 * @since 0.23.1
 */
public final class LognormalApproximationPriceForecastIndicator extends CachedIndicator<Forecast>
        implements ForecastProjectionIndicator {

    /**
     * 此适配器发出的分析支持标识符。
     *
     * @since 0.23.1
     */
    public static final String SUPPORT_ASSUMPTION = "lognormal-moment-match";

    private static final int MAX_EXPONENT = 700;
    private static final double EXPM1_SERIES_THRESHOLD = 1e-5d;
    private static final NormalDistribution STANDARD_NORMAL = new NormalDistribution();

    private final Indicator<Num> priceIndicator;
    private final ReturnForecastProjectionIndicator logReturnForecastProjection;
    private final List<Double> quantileProbabilities;

    /**
     * 使用源预测的分位数概率来创建近似结果。
     *
     * @param priceIndicator              价格来源
     * @param logReturnForecastProjection 累计对数收益率预测源
     * @since 0.23.1
     */
    public LognormalApproximationPriceForecastIndicator(Indicator<Num> priceIndicator,
            ReturnForecastProjectionIndicator logReturnForecastProjection) {
        this(builder(priceIndicator, logReturnForecastProjection));
    }

    private LognormalApproximationPriceForecastIndicator(Builder builder) {
        super(builder.priceIndicator, builder.logReturnForecastProjection);
        this.priceIndicator = builder.priceIndicator;
        this.logReturnForecastProjection = builder.logReturnForecastProjection;
        this.quantileProbabilities = builder.quantileProbabilities;
    }

    /**
     * 返回一个具有明确可选分位数的高级构建器。
     *
     * @param priceIndicator              价格来源
     * @param logReturnForecastProjection 累计对数收益率预测源
     * @return 近似值构建器
     * @since 0.23.1
     */
    public static Builder builder(Indicator<Num> priceIndicator,
            ReturnForecastProjectionIndicator logReturnForecastProjection) {
        return new Builder(priceIndicator, logReturnForecastProjection);
    }

    @Override
    protected Forecast calculate(int index) {
        Forecast source = logReturnForecastProjection.getValue(index);
        if (source == null || source.decisionIndex() != index || source.horizon() != getHorizon()
                || !source.isStable()) {
            return Forecast.unstable(index, getHorizon());
        }
        Num price = priceIndicator.getValue(index);
        if (!Num.isFinite(price) || !price.isPositive()) {
            return Forecast.unstable(index, getHorizon());
        }
        NumFactory numFactory = price.getNumFactory();
        Num meanLogReturn = normalize(source.mean(), numFactory);
        Num standardDeviationLogReturn = normalize(source.standardDeviation(), numFactory);
        if (!Num.isFinite(meanLogReturn) || !Num.isFinite(standardDeviationLogReturn)
                || standardDeviationLogReturn.isNegative()) {
            return Forecast.unstable(index, getHorizon());
        }
        Num variance = standardDeviationLogReturn.multipliedBy(standardDeviationLogReturn);
        boolean varianceUnderflow = variance.isZero() && !standardDeviationLogReturn.isZero();
        Num meanExponent = meanLogReturn.plus(variance.dividedBy(numFactory.two()));
        if (!isSafeExponent(meanExponent, numFactory) || !isSafeExponent(meanLogReturn, numFactory)
                || !isSafeExponent(variance, numFactory)) {
            return Forecast.unstable(index, getHorizon());
        }

        Num mean = checkedProduct(price, meanExponent.exp());
        Num median = checkedProduct(price, meanLogReturn.exp());
        Num standardDeviation;
        if (standardDeviationLogReturn.isZero()) {
            standardDeviation = numFactory.zero();
        } else if (varianceUnderflow) {
            standardDeviation = checkedProduct(mean, standardDeviationLogReturn);
        } else {
            standardDeviation = checkedProduct(mean, expm1(variance, numFactory).sqrt());
        }
        if (!Num.isFinite(mean) || !Num.isFinite(median) || !Num.isFinite(standardDeviation)) {
            return Forecast.unstable(index, getHorizon());
        }

        List<Double> probabilities = quantileProbabilities == null ? new ArrayList<>(source.quantiles().keySet())
                : quantileProbabilities;
        Map<Double, Num> quantiles = new LinkedHashMap<>();
        for (Double probability : probabilities) {
            if (probability <= 0d || probability >= 1d) {
                continue;
            }
            double zScore = STANDARD_NORMAL.inverseCumulativeProbability(probability);
            Num exponent = meanLogReturn.plus(standardDeviationLogReturn.multipliedBy(numFactory.numOf(zScore)));
            if (!isSafeExponent(exponent, numFactory)) {
                continue;
            }
            Num quantile = checkedProduct(price, exponent.exp());
            if (Num.isFinite(quantile)) {
                quantiles.put(probability, quantile);
            }
        }
        try {
            return Forecast.builder(index, getHorizon(), numFactory, ForecastSupport.analytic(SUPPORT_ASSUMPTION))
                    .mean(mean)
                    .median(median)
                    .standardDeviation(standardDeviation)
                    .quantiles(quantiles)
                    .build();
        } catch (IllegalArgumentException | ArithmeticException unrepresentable) {
            return Forecast.unstable(index, getHorizon());
        }
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    public int getCountOfUnstableBars() {
        return Math.max(priceIndicator.getCountOfUnstableBars(), logReturnForecastProjection.getCountOfUnstableBars());
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    public int getHorizon() {
        return logReturnForecastProjection.getHorizon();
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

    private static Num expm1(Num value, NumFactory numFactory) {
        if (value.doubleValue() < EXPM1_SERIES_THRESHOLD) {
            Num square = value.multipliedBy(value);
            Num cube = square.multipliedBy(value);
            return value.plus(square.dividedBy(numFactory.two())).plus(cube.dividedBy(numFactory.numOf(6)));
        }
        return value.exp().minus(numFactory.one());
    }

    private static boolean isSafeExponent(Num value, NumFactory numFactory) {
        return Num.isFinite(value) && !value.abs().isGreaterThan(numFactory.numOf(MAX_EXPONENT));
    }

    private static Num checkedProduct(Num left, Num right) {
        if (!Num.isFinite(left) || !Num.isFinite(right)) {
            return null;
        }
        Num result = left.multipliedBy(right);
        return Num.isFinite(result) && (!result.isZero() || left.isZero() || right.isZero()) ? result : null;
    }

    private static Num normalize(Num value, NumFactory numFactory) {
        if (!Num.isFinite(value)) {
            return null;
        }
        Num normalized = numFactory.numOf(value.bigDecimalValue());
        return Num.isFinite(normalized) && (!normalized.isZero() || value.isZero()) ? normalized : null;
    }

    private static ReturnForecastProjectionIndicator validateProjection(ReturnForecastProjectionIndicator projection) {
        ReturnForecastProjectionIndicator validated = Objects.requireNonNull(projection,
                "logReturnForecastProjection must not be null");
        if (validated.getReturnRepresentation() != ReturnRepresentation.LOG) {
            throw new IllegalArgumentException("logReturnForecastProjection must use ReturnRepresentation.LOG");
        }
        return validated;
    }

    /**
     * 用于显式近似分位点的构建器。
     *
     * @since 0.23.1
     */
    public static final class Builder {

        private final Indicator<Num> priceIndicator;
        private final ReturnForecastProjectionIndicator logReturnForecastProjection;
        private List<Double> quantileProbabilities;

        private Builder(Indicator<Num> priceIndicator, ReturnForecastProjectionIndicator logReturnForecastProjection) {
            this.priceIndicator = Objects.requireNonNull(priceIndicator, "priceIndicator must not be null");
            this.logReturnForecastProjection = validateProjection(logReturnForecastProjection);
        }

        /**
         * 设置可选的分位数概率。端点概率是可以接受的，但由于对数正态分布具有无界尾部，因此省略了这些概率。
         *
         * @param probabilities {@code [0, 1]} 中的概率
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder quantiles(double... probabilities) {
            Objects.requireNonNull(probabilities, "probabilities must not be null");
            TreeSet<Double> sorted = new TreeSet<>();
            for (double probability : probabilities) {
                if (Double.isNaN(probability) || probability < 0d || probability > 1d) {
                    throw new IllegalArgumentException("quantile probability must be in [0, 1]");
                }
                sorted.add(probability);
            }
            this.quantileProbabilities = List.copyOf(sorted);
            return this;
        }

        /**
         * 构建分析近似。
         *
         * @return 配置好的近似值
         * @since 0.23.1
         */
        public LognormalApproximationPriceForecastIndicator build() {
            return new LognormalApproximationPriceForecastIndicator(this);
        }
    }
}
