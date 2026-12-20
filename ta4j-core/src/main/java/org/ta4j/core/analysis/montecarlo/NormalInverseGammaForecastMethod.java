/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.montecarlo;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

import org.ta4j.core.indicators.forecast.MonteCarloReturnProjectionIndicator.ShockModel;
import org.ta4j.core.indicators.forecast.MonteCarloReturnProjectionIndicator.VolatilityUpdateMode;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 基于贝叶斯后验预测蒙特卡洛方法，在正态逆伽马共轭条件下进行计算。
 *
 * <p>
 * 历史对数收益率窗口被建模为来自正态分布的独立抽样，其未知均值为 {@code mu}，方差为 {@code sigmaSquared}。
 * 与将估计的矩视为已知常数的插件方案不同，每个模拟路径首先从其共轭后验中抽取
 * {@code (sigmaSquared, mu)}，因此预测的分位数能够随着参数估计的不确定性而协调地扩大。 这对于短期有效的样本非常重要，例如每周的
 * K 线或政权转变后不久的窗口期。
 *
 * <p>
 * 根据窗口统计数据 {@code n} 进行后验更新，平均值 {@code rBar}，以及均值的平方 {@code ssDev}：
 *
 * <pre>
 * kn = k0 + n
 * mn = (k0 * m0 + n * rBar) / kn
 * an = a0 + n / 2
 * bn = b0 + ssDev / 2 + k0 * n * (rBar - m0)^2 / (2 * kn)
 * </pre>
 *
 * 其中 {@code (m0, k0, a0, b0)} 是之前的超参数。每条路径随后会绘制
 * {@code sigmaSquared ~ InvGamma(an, bn)}、{@code mu | sigmaSquared ~ N(mn, sigmaSquared / kn)}，并累积
 * {@code horizon} 步长的 {@code mu + sigma * z}。
 *
 * <p>
 * {@link #overResiduals(MonteCarloMethod)}
 * 通过重复使用相同的后验分布，在另一种技术的标准化残差路径上增加参数不确定性，而不是采用独立同分布的高斯步骤。
 *
 * @see MonteCarloMethod
 * @since 0.24.2
 */
public final class NormalInverseGammaForecastMethod implements MonteCarloMethod {

    /**
     * 具有活动域和原始采样视图的后验超参数。
     */
    record Posterior(Num mean, double strength, double shape, Num scale, double samplingMean, double samplingScale) {
    }

    /** 后验参数取 {@code (sigmaSquared, mu)}。 */
    record ParameterDraw(double sigmaSquared, double mu) {
    }

    private final double priorMean;
    private final double priorStrength;
    private final double priorShape;
    private final double priorScale;
    private final boolean empiricalPriors;

    /**
     * 创建一个方法，该方法具有明确的共轭先验超参数。
     *
     * @param priorMean     收益率均值的先验均值 {@code m0}
     * @param priorStrength 收益率均值的先验伪观测数 {@code k0 > 0}
     * @param priorShape    逆伽马方差的先前形态 {@code a0 > 0}
     * @param priorScale    逆伽马方差的优先级 {@code b0 >= 0}
     * @since 0.24.2
     */
    public NormalInverseGammaForecastMethod(double priorMean, double priorStrength, double priorShape,
            double priorScale) {
        requireFinite(priorMean, "priorMean");
        requireFinite(priorStrength, "priorStrength");
        requireFinite(priorShape, "priorShape");
        requireFinite(priorScale, "priorScale");
        if (priorStrength <= 0d) {
            throw new IllegalArgumentException("priorStrength must be > 0");
        }
        if (priorShape <= 0d) {
            throw new IllegalArgumentException("priorShape must be > 0");
        }
        if (priorScale < 0d) {
            throw new IllegalArgumentException("priorScale must be >= 0");
        }
        this.priorMean = priorMean;
        this.priorStrength = priorStrength;
        this.priorShape = priorShape;
        this.priorScale = priorScale;
        this.empiricalPriors = false;
    }

    private NormalInverseGammaForecastMethod() {
        this.priorMean = 0d;
        this.priorStrength = 0d;
        this.priorShape = 0d;
        this.priorScale = 0d;
        this.empiricalPriors = true;
    }

    /**
     * 该方法采用弱信息性的数据驱动先验：先验均值以窗口均值为中心，并包含一个伪观测值（{@code k0 = 1}）；方差先验则在样本方差处包含两个伪观测值（{@code a0 = 2, b0 = s^2}）。这些先验在真实窗口中占主导地位，同时它们确保每个后验的合理性。
     *
     * @return 基于经验先验的方法
     * @since 0.24.2
     */
    public static NormalInverseGammaForecastMethod withEmpiricalPriors() {
        return new NormalInverseGammaForecastMethod();
    }

    /**
     * 返回一种技术，它将此后验与核平滑化的标准化经验残差形状相结合：{@code overResiduals} 由
     * {@link ShockPathMonteCarloMethod} 组成，其中包含
     * {@link ShockModel#SMOOTHED_EMPIRICAL SMOOTHED_EMPIRICAL}冲击和
     * {@link VolatilityUpdateMode#CONSTANT CONSTANT} 波动率。
     *
     * @return 后验概率基于平滑后的残差
     * @see #overResiduals(MonteCarloMethod)
     * @since 0.26.1
     */
    public MonteCarloMethod overSmoothedResiduals() {
        // 在恒定波动率条件下，衰减因子已被验证，但被忽略。
        return overResiduals(
                new ShockPathMonteCarloMethod(ShockModel.SMOOTHED_EMPIRICAL, VolatilityUpdateMode.CONSTANT, 0.5d));
    }

    /**
     * 返回一个技术，该技术从这一后验中提取位置和尺度，并从 {@code residualMethod} 中提取残差形状。
     *
     * <p>
     * 这种残差技术预计能够产生来自上下文状态的恒定波动率路径
     * {@code h * drift + volatility * shocks}。其每个样本都会被标准化回
     * {@code shocks}，并在每次迭代中重新组合一个后验参数。
     *
     * <pre>
     * path = h * mu + sigma * (sample - h * drift) / volatility
     * </pre>
     *
     * 因此，预测保留了残差技术的特点（例如肥尾的经验性冲击），同时增强了该方法参数不确定性。当后验尺度为零时，每条路径都是确定性后验均值收益率；而当状态波动率为零且后验尺度非零时，结果则不稳定。
     *
     * @param residualMethod 生成残差路径形状的技术方法。
     * @return 残差技术下的后验估计
     * @since 0.26.1
     */
    public MonteCarloMethod overResiduals(MonteCarloMethod residualMethod) {
        return new PosteriorSmoothedResidualMonteCarloMethod(this, residualMethod);
    }

    /**
     * 计算上下文窗口的 Normal-Inverse-Gamma 后验超参数，该超参数作为本方法与
     * {@link #overResiduals(MonteCarloMethod)} 之间后验抽样的单一来源。
     *
     * @param context 验证过的模拟输入
     * @return 后验超参数，或者当窗口为空或非有限时为 {@code null}，后验尺度无效，或者非零的随机后验参数无法达到原始采样精度
     * @since 0.26.1
     */
    Posterior posterior(MonteCarloContext context) {
        List<Num> window = context.historicalLogReturns();
        int observationCount = window.size();
        if (observationCount == 0) {
            return null;
        }
        NumFactory numFactory = context.numFactory();
        Num observationCountValue = numFactory.numOf(observationCount);
        Num sum = numFactory.zero();
        for (Num value : window) {
            if (!Num.isFinite(value)) {
                return null;
            }
            sum = sum.plus(value);
        }
        Num meanValue = sum.dividedBy(observationCountValue);
        Num squaredDeviations = numFactory.zero();
        for (Num value : window) {
            Num deviation = value.minus(meanValue);
            squaredDeviations = squaredDeviations.plus(deviation.multipliedBy(deviation));
        }
        Num sampleVariance = observationCount > 1 ? squaredDeviations.dividedBy(numFactory.numOf(observationCount - 1))
                : numFactory.zero();

        double strength = empiricalPriors ? 1d : priorStrength;
        double shape = empiricalPriors ? 2d : priorShape;
        double posteriorStrength = strength + observationCount;
        double posteriorShape = shape + observationCount / 2.0;
        if (!Double.isFinite(posteriorStrength) || !Double.isFinite(posteriorShape)) {
            return null;
        }
        Num meanPrior = empiricalPriors ? meanValue : numFactory.numOf(priorMean);
        Num scale = empiricalPriors ? sampleVariance : numFactory.numOf(priorScale);
        Num strengthValue = numFactory.numOf(strength);
        Num posteriorStrengthValue = numFactory.numOf(posteriorStrength);
        Num posteriorMean = strengthValue.multipliedBy(meanPrior)
                .plus(observationCountValue.multipliedBy(meanValue))
                .dividedBy(posteriorStrengthValue);
        Num meanDifference = meanValue.minus(meanPrior);
        Num posteriorScale = scale.plus(squaredDeviations.dividedBy(numFactory.two()))
                .plus(strengthValue.multipliedBy(observationCountValue)
                        .multipliedBy(meanDifference)
                        .multipliedBy(meanDifference)
                        .dividedBy(numFactory.two().multipliedBy(posteriorStrengthValue)));
        if (!Num.isFinite(posteriorMean) || !Num.isFinite(posteriorScale) || posteriorScale.isNegative()) {
            return null;
        }
        double samplingMean = samplingDouble(posteriorMean);
        double samplingScale = samplingDouble(posteriorScale);
        // Gamma 和高斯分布需要 primitive doubles 类型的数据。在活动的 Num 域中保留精确的零刻度路径。
        if (!posteriorScale.isZero() && (!Double.isFinite(samplingMean) || !Double.isFinite(samplingScale))) {
            return null;
        }
        return new Posterior(posteriorMean, posteriorStrength, posteriorShape, posteriorScale, samplingMean,
                samplingScale);
    }

    /**
     * 从拟合到 lookback 窗口的 Normal-Inverse-Gamma 后验分布中抽取后验预测参数，并将 Normal 增量合并到 horizon
     * 累计对数收益率中。零刻度的后验分布完全位于活跃的 {@link Num} 域内。无法达到采样精度的非零后验参数会导致不稳定结果。
     *
     * @param context 已验证的模拟输入，包括种子随机生成器
     * @return 确切地是 {@code context.iterationCount()} 个有限的累积对数收益率样本，或者当无法产生稳定的后验时，为
     *         {@code null}
     * @since 0.24.2
     */
    @Override
    public List<Num> terminalReturns(MonteCarloContext context) {
        Posterior posterior = posterior(context);
        if (posterior == null) {
            return null;
        }
        if (posterior.scale().isZero()) {
            return deterministicCumulativeReturns(posterior.mean(), context);
        }
        RandomGenerator random = context.random();
        List<Num> terminalReturns = new ArrayList<>(context.iterationCount());
        for (int iteration = 0; iteration < context.iterationCount(); iteration++) {
            double cumulativeReturn = drawCumulativeReturn(posterior, context, random);
            if (!Double.isFinite(cumulativeReturn)) {
                return null;
            }
            Num converted = context.numFactory().numOf(BigDecimal.valueOf(cumulativeReturn));
            if (!Num.isFinite(converted)) {
                return null;
            }
            terminalReturns.add(converted);
        }
        return terminalReturns;
    }

    private static List<Num> deterministicCumulativeReturns(Num mean, MonteCarloContext context) {
        NumFactory numFactory = context.numFactory();
        Num normalizedMean = MonteCarloArithmetic.normalize(mean, numFactory);
        if (normalizedMean == null) {
            return null;
        }
        Num cumulativeReturn = normalizedMean.multipliedBy(numFactory.numOf(context.horizon()));
        if (!Num.isFinite(cumulativeReturn)) {
            return null;
        }
        List<Num> terminalReturns = new ArrayList<>(context.iterationCount());
        for (int iteration = 0; iteration < context.iterationCount(); iteration++) {
            terminalReturns.add(cumulativeReturn);
        }
        return terminalReturns;
    }

    private static double drawCumulativeReturn(Posterior posterior, MonteCarloContext context, RandomGenerator random) {
        ParameterDraw draw = drawParameters(posterior, random);
        if (draw == null) {
            return Double.NaN;
        }
        double sigma = Math.sqrt(draw.sigmaSquared());
        double cumulativeReturn = 0d;
        for (int step = 0; step < context.horizon(); step++) {
            cumulativeReturn += draw.mu() + sigma * random.nextGaussian();
        }
        return cumulativeReturn;
    }

    /**
     * 从后验预测条件中抽取 {@code (sigmaSquared, mu)}，作为本方法与
     * {@link #overResiduals(MonteCarloMethod)} 之间在相同种子和窗口条件下参数抽取的单一来源。
     *
     * @param posterior 拟合的后验超参数
     * @param random    确定性种子随机生成器
     * @return 当后验概率无法达到原始采样精度时，使用参数 draw，或者 {@code null}。
     * @since 0.26.1
     */
    static ParameterDraw drawParameters(Posterior posterior, RandomGenerator random) {
        double mean = posterior.samplingMean();
        double scale = posterior.samplingScale();
        if (!Double.isFinite(mean) || !Double.isFinite(scale)) {
            return null;
        }
        double sigmaSquared = scale == 0d ? 0d : nextInverseGamma(random, posterior.shape(), scale);
        if (!Double.isFinite(sigmaSquared)) {
            return null;
        }
        double muDraw = mean + Math.sqrt(sigmaSquared / posterior.strength()) * random.nextGaussian();
        return Double.isFinite(muDraw) ? new ParameterDraw(sigmaSquared, muDraw) : null;
    }

    private static double nextInverseGamma(RandomGenerator random, double shape, double rate) {
        return rate / RandomSamplers.nextGamma(random, shape);
    }

    // 原始伽马/高斯采样不得清除有限的非零数值。
    private static double samplingDouble(Num value) {
        double primitive = value.doubleValue();
        return Double.isFinite(primitive) && (primitive != 0d || value.isZero()) ? primitive : Double.NaN;
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }

    /**
     * 描述了之前的配置。
     *
     * @return 经验性先验标记或明确的超参数
     * @since 0.26.1
     */
    @Override
    public String toString() {
        if (empiricalPriors) {
            return "NormalInverseGammaForecastMethod[empiricalPriors]";
        }
        return "NormalInverseGammaForecastMethod[priorMean=" + priorMean + ", priorStrength=" + priorStrength
                + ", priorShape=" + priorShape + ", priorScale=" + priorScale + "]";
    }

}
