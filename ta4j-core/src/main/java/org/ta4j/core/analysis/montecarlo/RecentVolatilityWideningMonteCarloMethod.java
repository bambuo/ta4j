/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.montecarlo;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.indicators.forecast.state.ReturnMoments;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * {@link MonteCarloMethod#widenedByRecentVolatility(int, double)} 之后的近期波动率明显扩大。
 *
 * <p>
 * 状态 {@link ReturnMoments#volatility()} 是一个平滑估计值，它会滞后于波动的峰值。当最近
 * {@code recentBarCount} 个历史对数收益率的均方根超过该值时，内部样本会围绕其自身均值向外缩放：
 *
 * <pre>
 * factor = min(maxWiden, max(1, recentRealizedVol / stateVol))
 * path   = mean(samples) + factor * (sample - mean(samples))
 * </pre>
 *
 * 围绕样本均值的变化位置不会发生变化，因此重新定位内部技术（其中心不位于
 * {@code h * drift}）能够保持无偏见。当内部技术打破接缝合约时，预测结果不稳定，矩不稳定，最近的时间窗口内的有效收益率次数少于两次，或者状态波动率为零或非有限时，预测结果也不稳定。
 */
final class RecentVolatilityWideningMonteCarloMethod implements MonteCarloMethod {

    /** 以 K 线表示的 trailing realized-volatility 窗口的默认宽度。 */
    static final int DEFAULT_RECENT_BAR_COUNT = 10;

    /** 扩大因子的默认上限。 */
    static final double DEFAULT_MAX_WIDEN = 4d;

    private final MonteCarloMethod inner;
    private final int recentBarCount;
    private final double maxWiden;

    RecentVolatilityWideningMonteCarloMethod(MonteCarloMethod inner) {
        this(inner, DEFAULT_RECENT_BAR_COUNT, DEFAULT_MAX_WIDEN);
    }

    RecentVolatilityWideningMonteCarloMethod(MonteCarloMethod inner, int recentBarCount, double maxWiden) {
        if (recentBarCount < 2) {
            throw new IllegalArgumentException("recentBarCount must be >= 2");
        }
        if (maxWiden < 1d || !Double.isFinite(maxWiden)) {
            throw new IllegalArgumentException("maxWiden must be a finite value >= 1");
        }
        this.inner = Objects.requireNonNull(inner, "inner");
        this.recentBarCount = recentBarCount;
        this.maxWiden = maxWiden;
    }

    @Override
    public List<Num> terminalReturns(MonteCarloContext context) {
        List<Num> samples = MonteCarloArithmetic.normalizeSamples(inner.terminalReturns(context), context);
        if (samples == null) {
            return null;
        }
        ReturnMoments moments = context.moments();
        if (moments == null || !moments.isStable()) {
            return null;
        }
        NumFactory numFactory = context.numFactory();
        Num stateVolatility = MonteCarloArithmetic.normalize(moments.volatility(), numFactory);
        if (stateVolatility == null || stateVolatility.isNegative() || stateVolatility.isZero()) {
            return null;
        }
        Num recentRealized = recentVolatilityRms(context.historicalLogReturns(), numFactory);
        if (recentRealized == null || !Num.isFinite(recentRealized)) {
            return null;
        }
        Num ratio = recentRealized.dividedBy(stateVolatility);
        Num one = numFactory.one();
        Num cap = numFactory.numOf(maxWiden);
        Num factor = ratio.compareTo(one) < 0 ? one : ratio.compareTo(cap) > 0 ? cap : ratio;
        // 一个因子可以使每个样本保持不变，因此不需要经验中心（或者可以安全地不积累）。
        if (factor.compareTo(one) == 0) {
            return samples;
        }
        Num center = numFactory.zero();
        int count = 0;
        for (Num sample : samples) {
            Num divisor = numFactory.numOf(++count);
            // 同符号的减法不会溢出。相反符号则需要进行加权求和，因为它们的差值可能会超出 Num 的范围。
            center = sample.isNegative() == center.isNegative() ? center.plus(sample.minus(center).dividedBy(divisor))
                    : center.minus(center.dividedBy(divisor)).plus(sample.dividedBy(divisor));
        }
        if (!Num.isFinite(center)) {
            return null;
        }

        List<Num> widened = new ArrayList<>(samples.size());
        for (Num sample : samples) {
            Num scaled = MonteCarloArithmetic.affine(center, sample, factor, numFactory);
            if (scaled == null) {
                return null;
            }
            widened.add(scaled);
        }
        return widened;
    }

    /**
     * 在活跃的 {@code Num} 领域内，累计的后续实现收益的 RMS，其数值超出原始 {@code double}
     * 范围，既不会达到无穷大（无限大的平方值），也不会达到零（微小的平方值），然后取根号。当窗口中至少包含两个有限收益时，则产生 {@code null}
     * 收益。
     */
    private Num recentVolatilityRms(List<Num> window, NumFactory numFactory) {
        int from = Math.max(0, window.size() - recentBarCount);
        int count = 0;
        Num maximum = numFactory.zero();
        for (int i = from; i < window.size(); i++) {
            Num value = window.get(i);
            if (!Num.isFinite(value)) {
                return null;
            }
            Num magnitude = value.abs();
            if (magnitude.compareTo(maximum) > 0) {
                maximum = magnitude;
            }
            count++;
        }
        if (count < 2) {
            return null;
        }
        if (maximum.isZero()) {
            return maximum;
        }

        // 在平方之前进行归一化处理。这样可以确保所有平方值在[0, 1]区间内，因此当有限大小的 DoubleNum 窗口值大于
        // sqrt(MAX_VALUE)时，这些窗口仍然可以使用；而 DecimalNum 以下的子正态窗口则能保持高精度的值。
        Num sumSquares = numFactory.zero();
        for (int i = from; i < window.size(); i++) {
            Num normalized = window.get(i).dividedBy(maximum);
            sumSquares = sumSquares.plus(normalized.multipliedBy(normalized));
        }
        Num normalizedRms = sumSquares.dividedBy(numFactory.numOf(count)).sqrt();
        return maximum.multipliedBy(normalizedRms);
    }

    @Override
    public String toString() {
        return "RecentVolatilityWideningMonteCarloMethod[recentBarCount=" + recentBarCount + ", maxWiden=" + maxWiden
                + ", inner=" + inner + "]";
    }
}
