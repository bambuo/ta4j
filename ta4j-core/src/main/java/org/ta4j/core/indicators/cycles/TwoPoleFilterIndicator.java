/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.cycles;

import static org.ta4j.core.num.NaN.NaN;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 因果二阶（双极点）递归滤波器的原始状态
 *
 * <p>
 * 从第一个保留的 K 线开始计算
 * {@code y[i] = b0*x[i] + b1*x[i-1] + b2*x[i-2] + a1*y[i-1] + a2*y[i-2]}，不隐藏预热期；该包中的公共指标在数值稳定后会发布这些结果。
 *
 * <p>
 * 递归需要两个早期的 K 线。链中的前两根 K 线，以及任何两个早期输入或输出不是有限值的 K 线，将被替代为种子 K 线：
 * 以当前源值（{@link Seed#SOURCE}）或零值（{@link Seed#ZERO}）进行播种。在非有限值之后进行播种，可以让过滤器恢复，而不是永远传播
 * {@code NaN}。早期输入仅从保留的 K 线中读取，因此一个有界序列不会读取已删除的历史数据：一个到达保留头部的序列将在那里被播种。
 *
 * <p>
 * 该递归函数在代数上相同的差分形式
 * {@code y[i] = y[i-1] + b0*(x[i]-x[i-1]) + (b0+b1)*(x[i-1]-x[i-2]) + (b0+b1+b2)*x[i-2] + (a1-1)*(y[i-1]-y[i-2]) + (a1-1+a2)*y[i-2]}
 * 中进行评估，其各项在较大的有限输入下保持较小：对于常数输入，即使接近
 * {@link Double#MAX_VALUE}，也能在不发生溢出的情况下达到稳定状态。 如果一个算术结果无法得到（例如一个严格的
 * {@link java.math.MathContext} 无法四舍五入），或者其结果不是有限的，那么就会产生 {@code NaN}；接下来的 K
 * 线图则按照上述方式进行处理。
 *
 * <p>
 * {@link SuperSmootherIndicator} 和 {@link RoofingFilterIndicator}
 * 的包级私有支持类型；它不会被序列化，而是由它们的构造方法重新构建。
 */
final class TwoPoleFilterIndicator extends RecursiveCachedIndicator<Num> {

    /** 当两个先前的数值无法使用时，链条如何开始。 */
    enum Seed {
        /** 从当前的源值开始（使用低通滤波器）。 */
        SOURCE,
        /** 从零开始（高通滤波器，其输出在 0 附近波动）。 */
        ZERO
    }

    private final Indicator<Num> source;
    private final Seed seed;
    // 差异系数表（参见 Javadoc 类文档）。
    private final Num inputStep;
    private final Num inputCurve;
    private final Num inputLevel;
    private final Num outputStep;
    private final Num outputLevel;

    private TwoPoleFilterIndicator(Indicator<Num> source, Seed seed, double b0, double b1, double b2, double a1,
            double a2) {
        super(Objects.requireNonNull(source, "source must not be null"));
        this.source = source;
        this.seed = seed;
        NumFactory numFactory = getBarSeries().numFactory();
        // 合并后，就像系数本身一样，这种构造方式在严格的 MathContext 条件下不需要四舍五入。
        this.inputStep = numFactory.numOf(b0);
        this.inputCurve = numFactory.numOf(b0 + b1);
        this.inputLevel = numFactory.numOf(b0 + b1 + b2);
        this.outputStep = numFactory.numOf(a1 - 1d);
        this.outputLevel = numFactory.numOf(a1 - 1d + a2);
    }

    /**
     * Ehlers 的双极超平滑滤波器。
     *
     * <p>
     * {@code a = exp(-sqrt(2)*pi/period)}、{@code c2 = 2*a*cos(sqrt(2)*pi/period)}、{@code c3 = -a*a}、{@code c1 = 1 - c2 - c3}
     * 和 {@code y = c1*(x + x[1])/2 + c2*y[1] + c3*y[2]}。
     *
     * @param source 来源数据
     * @param period K 线中的关键时期
     * @return 过滤器状态
     */
    static TwoPoleFilterIndicator superSmoother(Indicator<Num> source, int period) {
        double angle = Math.sqrt(2d) * Math.PI / period;
        double a = Math.exp(-angle);
        double c2 = 2d * a * Math.cos(angle);
        double c3 = -a * a;
        double c1 = 1d - c2 - c3;
        return new TwoPoleFilterIndicator(source, Seed.SOURCE, c1 / 2d, c1 / 2d, 0d, c2, c3);
    }

    /**
     * 埃勒斯的双极点高通滤波器。
     *
     * <p>
     * {@code alpha = (cos(t) + sin(t) - 1)/cos(t)} 搭配
     * {@code t = 2*pi*(sqrt(2)/2)/period} 和
     * {@code y = (1 - alpha/2)^2*(x - 2*x[1] + x[2]) + 2*(1 - alpha)*y[1] - (1 - alpha)^2*y[2]}。
     *
     * @param source 来源数据
     * @param period K 线中的关键时期；必须保持 {@code cos(t)} 为正值
     * @return 过滤器状态
     */
    static TwoPoleFilterIndicator highPass(Indicator<Num> source, int period) {
        double angle = 2d * Math.PI * (Math.sqrt(2d) / 2d) / period;
        double cos = Math.cos(angle);
        double alpha = (cos + Math.sin(angle) - 1d) / cos;
        double gain = (1d - alpha / 2d) * (1d - alpha / 2d);
        double decay = 1d - alpha;
        return new TwoPoleFilterIndicator(source, Seed.ZERO, gain, -2d * gain, gain, 2d * decay, -decay * decay);
    }

    @Override
    protected Num calculate(int index) {
        for (int attempt = 0;; attempt++) {
            if (seriesChangeRetriesExhausted(attempt)) {
                return NaN;
            }
            int beginIndex = getBarSeries().getBeginIndex();
            if (beginIndex < 0) {
                return NaN;
            }
            Num value = index < beginIndex ? NaN : filter(index, beginIndex);
            if (getBarSeries().getBeginIndex() == beginIndex) {
                return value;
            }
            // 在计算过程中，头部会发生变化，因此较早的输入信息可能会从现在被移除的 K 线中读取。请重新计算以使用新的头部数据。
        }
    }

    private Num filter(int index, int beginIndex) {
        Num current = source.getValue(index);
        if (!Num.isFinite(current)) {
            return NaN;
        }
        if (index - 2 < beginIndex) {
            return seedValue(current);
        }
        Num previousOutput = getValue(index - 1);
        Num olderOutput = getValue(index - 2);
        Num previousInput = source.getValue(index - 1);
        Num olderInput = source.getValue(index - 2);
        if (!Num.isFinite(previousOutput) || !Num.isFinite(olderOutput) || !Num.isFinite(previousInput)
                || !Num.isFinite(olderInput)) {
            return seedValue(current);
        }
        try {
            Num change = inputStep.multipliedBy(current.minus(previousInput))
                    .plus(inputCurve.multipliedBy(previousInput.minus(olderInput)))
                    .plus(inputLevel.multipliedBy(olderInput))
                    .plus(outputStep.multipliedBy(previousOutput.minus(olderOutput)))
                    .plus(outputLevel.multipliedBy(olderOutput));
            Num value = previousOutput.plus(change);
            return Num.isFinite(value) ? value : NaN;
        } catch (ArithmeticException e) {
            // 基于数据的故障，例如在严格的 MathContext 要求下对 DecimalNum 进行四舍五入：该值是不确定的，并非调用者错误。
            return NaN;
        }
    }

    private Num seedValue(Num current) {
        return seed == Seed.SOURCE ? current : getBarSeries().numFactory().zero();
    }

    @Override
    public int getCountOfUnstableBars() {
        // 数值由公共指标发布，这些指标会声明预热状态。
        return source.getCountOfUnstableBars();
    }
}
