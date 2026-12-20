/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.montecarlo;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.random.RandomGenerator;

import org.ta4j.core.indicators.forecast.state.ReturnMoments;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * {@link MonteCarloMethod#withStudentTScaleMixing} 之后的 Student-t 比例混合
 *
 * <p>
 * 每个内部样本都通过一个独立的均值因子
 * {@code f = sqrt(df / chiSq(df)) / E[sqrt(df / chiSq(df))]}，围绕漂移路径进行重新缩放：
 *
 * <pre>
 * path = h * drift + f * (sample - h * drift)
 * </pre>
 *
 * 卡方分母来自 {@link RandomSamplers#nextChiSquared(RandomGenerator, int)}，其预期成本在每个
 * {@code degreesOfFreedom}
 * 时都保持有限。当内部技术破坏接缝合同，或者矩不稳定或带有漂移时，预测结果就不稳定，而上下文工厂无法表示这种情况。
 */
final class StudentTScaleMixingMonteCarloMethod implements MonteCarloMethod {

    /** 混合刻度的默认自由度。 */
    static final int DEFAULT_DEGREES_OF_FREEDOM = 5;

    private final MonteCarloMethod inner;
    private final int degreesOfFreedom;
    private final double scaleMean;

    StudentTScaleMixingMonteCarloMethod(MonteCarloMethod inner) {
        this(inner, DEFAULT_DEGREES_OF_FREEDOM);
    }

    StudentTScaleMixingMonteCarloMethod(MonteCarloMethod inner, int degreesOfFreedom) {
        if (degreesOfFreedom < 2) {
            throw new IllegalArgumentException("degreesOfFreedom must be >= 2");
        }
        this.inner = Objects.requireNonNull(inner, "inner");
        this.degreesOfFreedom = degreesOfFreedom;
        this.scaleMean = tScaleMean(degreesOfFreedom);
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
        Num drift = MonteCarloArithmetic.normalize(moments.drift(), numFactory);
        if (drift == null) {
            return null;
        }
        Num driftPath = drift.multipliedBy(numFactory.numOf(context.horizon()));
        // 当其仿射贡献能够匹配时，漂移路径本身并不需要匹配。
        // 保持该中心宽度，直到进行加权和之后。
        BigDecimal extendedDriftPath = Num.isFinite(driftPath) ? null
                : drift.bigDecimalValue().multiply(BigDecimal.valueOf(context.horizon()));
        RandomGenerator random = context.random();
        List<Num> mixed = new ArrayList<>(samples.size());
        for (Num sample : samples) {
            Num scale = numFactory.numOf(tScaleDraw(random) / scaleMean);
            if (!Num.isFinite(scale)) {
                return null;
            }
            Num scaled;
            if (extendedDriftPath == null) {
                scaled = MonteCarloArithmetic.affine(driftPath, sample, scale, numFactory);
            } else {
                BigDecimal weight = scale.bigDecimalValue();
                scaled = numFactory.numOf(extendedDriftPath.multiply(BigDecimal.ONE.subtract(weight))
                        .add(sample.bigDecimalValue().multiply(weight)));
            }
            if (!Num.isFinite(scaled)) {
                return null;
            }
            mixed.add(scaled);
        }
        return mixed;
    }

    /** {@code sqrt(df / chiSq(df))} 从学生t 分布中抽取数据。 */
    private double tScaleDraw(RandomGenerator random) {
        return Math.sqrt(degreesOfFreedom / RandomSamplers.nextChiSquared(random, degreesOfFreedom));
    }

    /**
     * 需要封闭形式的
     * {@code sqrt(df / chiSq(df))}、{@code sqrt(df/2) * Gamma((df-1)/2) / Gamma(df/2)}
     * 期望，以便混合因子的均值为 1。在对数空间中进行计算，因此即使自由度很大（其中各个 Gamma 项会溢出），当 df 增加时，仍能得到一个接近 1
     * 的有限比值。
     *
     * @param degreesOfFreedom 混合自由度，&gt;=2
     * @return 有限尺度期望
     */
    private static double tScaleMean(int degreesOfFreedom) {
        return Math.sqrt(degreesOfFreedom / 2d)
                * Math.exp(logGamma((degreesOfFreedom - 1d) / 2d) - logGamma(degreesOfFreedom / 2d));
    }

    /**
     * 通过 Lanczos 近似法计算伽马函数的自然对数，在对数空间中进行计算，这样即使参数非常大，也不会导致中间结果溢出。
     *
     * @param x 一个正参数
     * @return {@code ln Gamma(x)}
     */
    private static double logGamma(double x) {
        final double[] coefficients = { 0.99999999999980993, 676.5203681218851, -1259.1392167224028, 771.32342877765313,
                -176.61502916214059, 12.507343278686905, -0.13857109526572012, 9.9843695780195716e-6,
                1.5056327351493116e-7 };
        if (x < 0.5) {
            return Math.log(Math.PI) - Math.log(Math.sin(Math.PI * x)) - logGamma(1d - x);
        }
        x -= 1d;
        double a = coefficients[0];
        double t = x + 7.5;
        for (int i = 1; i < coefficients.length; i++) {
            a += coefficients[i] / (x + i);
        }
        return 0.5 * Math.log(2d * Math.PI) + (x + 0.5) * Math.log(t) - t + Math.log(a);
    }

    @Override
    public String toString() {
        return "StudentTScaleMixingMonteCarloMethod[degreesOfFreedom=" + degreesOfFreedom + ", inner=" + inner + "]";
    }
}
