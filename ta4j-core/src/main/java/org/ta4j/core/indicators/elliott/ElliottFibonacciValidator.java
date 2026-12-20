/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.Objects;

import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 验证艾略特波浪幅度与常见的斐波那契回调和延伸范围之间的相关性。
 *
 * <p>
 * 在需要评估波段关系与标准艾略特比率的吻合程度时，可以使用此验证器。该验证器由 {@link ElliottPhaseIndicator} 和
 * {@link ElliottScenarioGenerator} 内部使用，可以根据市场和时间周期的要求，调整容忍度，使结果更紧密或更宽松。
 *
 * @since 0.22.0
 */
public class ElliottFibonacciValidator {

    private final Num tolerance;

    private final Num waveTwoMinRetracement;
    private final Num waveTwoMaxRetracement;
    private final Num waveThreeMinExtension;
    private final Num waveThreeMaxExtension;
    private final Num waveFourMinRetracement;
    private final Num waveFourMaxRetracement;
    private final Num waveFiveMinProjection;
    private final Num waveFiveMaxProjection;
    private final Num waveBMinRetracement;
    private final Num waveBMaxRetracement;
    private final Num waveBFlatMinRetracement;
    private final Num waveCMinExtension;
    private final Num waveCMaxExtension;

    /**
     * 构建一个具有默认 {@code 0.05} 容忍度的验证器。
     *
     * @param numFactory 用于所有比率计算的系列工厂
     * @since 0.22.0
     */
    public ElliottFibonacciValidator(final NumFactory numFactory) {
        this(numFactory, numFactory.numOf(0.05));
    }

    /**
     * 构建一个具有调用者提供的容差值的验证器。
     *
     * @param numFactory 用于所有比率计算的系列工厂
     * @param tolerance  对每个斐波那契波段应用对称容忍度
     * @since 0.22.0
     */
    public ElliottFibonacciValidator(final NumFactory numFactory, final Num tolerance) {
        Objects.requireNonNull(numFactory, "numFactory");
        this.tolerance = Objects.requireNonNull(tolerance, "tolerance");
        this.waveTwoMinRetracement = numFactory.numOf(0.382);
        this.waveTwoMaxRetracement = numFactory.numOf(0.786);
        this.waveThreeMinExtension = numFactory.numOf(1.0);
        this.waveThreeMaxExtension = numFactory.numOf(2.618);
        this.waveFourMinRetracement = numFactory.numOf(0.236);
        this.waveFourMaxRetracement = numFactory.numOf(0.786);
        this.waveFiveMinProjection = numFactory.numOf(0.618);
        this.waveFiveMaxProjection = numFactory.numOf(1.618);
        this.waveBMinRetracement = numFactory.numOf(0.382);
        this.waveBMaxRetracement = numFactory.numOf(0.886);
        this.waveBFlatMinRetracement = numFactory.numOf(0.786);
        this.waveCMinExtension = numFactory.numOf(1.0);
        this.waveCMaxExtension = numFactory.numOf(1.618);
    }

    /**
     * @return 应用于每个斐波那契通道的对称公差
     * @since 0.22.7
     */
    public Num getTolerance() {
        return tolerance;
    }

    /**
     * @param wave1 第一脉冲波段
     * @param wave2 第二次脉冲回弹
     * @return 当第二波行情在规范的斐波那契区间内回抽时，使用 {@code true}。
     * @since 0.22.0
     */
    public boolean isWaveTwoRetracementValid(final ElliottSwing wave1, final ElliottSwing wave2) {
        return ratioBetween(wave2.amplitude(), wave1.amplitude(), waveTwoMinRetracement, waveTwoMaxRetracement);
    }

    /**
     * @param wave1 第一脉冲波段
     * @param wave3 第三脉冲波段
     * @return {@code true} 当第三波浪将第一波浪的延伸幅度至少增加一个完整单位，并且保持在常见的突破极端值以下时
     * @since 0.22.0
     */
    public boolean isWaveThreeExtensionValid(final ElliottSwing wave1, final ElliottSwing wave3) {
        return ratioBetween(wave3.amplitude(), wave1.amplitude(), waveThreeMinExtension, waveThreeMaxExtension);
    }

    /**
     * @param wave3 第三脉冲波段
     * @param wave4 第四次脉冲波动
     * @return {@code true} 当第四波在允许范围内回抽第三浪时
     * @since 0.22.0
     */
    public boolean isWaveFourRetracementValid(final ElliottSwing wave3, final ElliottSwing wave4) {
        return ratioBetween(wave4.amplitude(), wave3.amplitude(), waveFourMinRetracement, waveFourMaxRetracement);
    }

    /**
     * @param wave1 第一脉冲波段
     * @param wave5 最终上升通道
     * @return {@code true} 时，第五波呈现与第一个波的典型的斐波那契扩张形态
     * @since 0.22.0
     */
    public boolean isWaveFiveProjectionValid(final ElliottSwing wave1, final ElliottSwing wave5) {
        return ratioBetween(wave5.amplitude(), wave1.amplitude(), waveFiveMinProjection, waveFiveMaxProjection);
    }

    /**
     * @param waveA 第一次修正波动
     * @param waveB 第二次修正波动
     * @return {@code true} 当B 浪在A 浪的常用范围内回弹时
     * @since 0.22.0
     */
    public boolean isWaveBRetracementValid(final ElliottSwing waveA, final ElliottSwing waveB) {
        return ratioBetween(waveB.amplitude(), waveA.amplitude(), waveBMinRetracement, waveBMaxRetracement);
    }

    /**
     * 验证B 浪的回调对于平坦的修正模式的有效性。
     *
     * <p>
     * 平态形态要求B 浪至少回弹至A 浪的 78.6%，这一要求比一般的B 浪回弹要求更为严格。
     *
     * @param waveA 第一次修正波动
     * @param waveB 第二次修正波动
     * @return {@code true} 当B 浪至少回弹了A 浪的 78.6%，并且保持在最大回弹限制范围内时
     * @since 0.22.0
     */
    public boolean isWaveBFlatRetracementValid(final ElliottSwing waveA, final ElliottSwing waveB) {
        return ratioBetween(waveB.amplitude(), waveA.amplitude(), waveBFlatMinRetracement, waveBMaxRetracement);
    }

    /**
     * @param waveA 第一次修正波动
     * @param waveC 第三次修正波动
     * @return {@code true} 当C 浪超出A 浪一个常见的斐波那契倍数时
     * @since 0.22.0
     */
    public boolean isWaveCExtensionValid(final ElliottSwing waveA, final ElliottSwing waveC) {
        return ratioBetween(waveC.amplitude(), waveA.amplitude(), waveCMinExtension, waveCMaxExtension);
    }

    /**
     * 计算第二浪的回弹部分的连续接近分数（0.0 - 1.0）。
     *
     * <p>
     * 当比率恰好达到理想水平（0.618）时，返回值为 1.0；当比率偏离理想水平且仍在有效范围内时，分数会随之降低。
     *
     * @param wave1 第一脉冲波段
     * @param wave2 第二次脉冲回弹
     * @return 接近度评分（0.0 - 1.0），如果超出有效范围则评分为 0.0
     * @since 0.22.0
     */
    public Num waveTwoProximityScore(final ElliottSwing wave1, final ElliottSwing wave2) {
        return ratioProximityScore(wave2.amplitude(), wave1.amplitude(), waveTwoMinRetracement, waveTwoMaxRetracement,
                waveTwoMinRetracement.getNumFactory().numOf(0.618));
    }

    /**
     * 计算第三浪的延伸部分的连续接近分数（0.0 - 1.0）。
     *
     * @param wave1 第一脉冲波段
     * @param wave3 第三脉冲波段
     * @return 接近度评分（0.0 - 1.0），如果超出有效范围则评分为 0.0
     * @since 0.22.0
     */
    public Num waveThreeProximityScore(final ElliottSwing wave1, final ElliottSwing wave3) {
        return ratioProximityScore(wave3.amplitude(), wave1.amplitude(), waveThreeMinExtension, waveThreeMaxExtension,
                waveThreeMinExtension.getNumFactory().numOf(1.618));
    }

    /**
     * 计算第四浪回调的连续接近度评分（0.0 - 1.0）。
     *
     * @param wave3 第三脉冲波段
     * @param wave4 第四次脉冲波动
     * @return 接近度评分（0.0 - 1.0），如果超出有效范围则评分为 0.0
     * @since 0.22.0
     */
    public Num waveFourProximityScore(final ElliottSwing wave3, final ElliottSwing wave4) {
        return ratioProximityScore(wave4.amplitude(), wave3.amplitude(), waveFourMinRetracement, waveFourMaxRetracement,
                waveFourMinRetracement.getNumFactory().numOf(0.382));
    }

    /**
     * 计算第五浪的预测部分的连续接近分数（0.0 - 1.0）。
     *
     * @param wave1 第一脉冲波段
     * @param wave5 最终上升通道
     * @return 接近度评分（0.0 - 1.0），如果超出有效范围则评分为 0.0
     * @since 0.22.0
     */
    public Num waveFiveProximityScore(final ElliottSwing wave1, final ElliottSwing wave5) {
        return ratioProximityScore(wave5.amplitude(), wave1.amplitude(), waveFiveMinProjection, waveFiveMaxProjection,
                waveFiveMinProjection.getNumFactory().numOf(1.0));
    }

    /**
     * 计算波浪B 的回弹的连续接近度评分（0.0 - 1.0）。
     *
     * @param waveA 第一次修正波动
     * @param waveB 第二次修正波动
     * @return 接近度评分（0.0 - 1.0），如果超出有效范围则评分为 0.0
     * @since 0.22.0
     */
    public Num waveBProximityScore(final ElliottSwing waveA, final ElliottSwing waveB) {
        return ratioProximityScore(waveB.amplitude(), waveA.amplitude(), waveBMinRetracement, waveBMaxRetracement,
                waveBMinRetracement.getNumFactory().numOf(0.618));
    }

    /**
     * 为C 波延伸计算连续的接近度评分（0.0 - 1.0）。
     *
     * @param waveA 第一次修正波动
     * @param waveC 第三次修正波动
     * @return 接近度评分（0.0 - 1.0），如果超出有效范围则评分为 0.0
     * @since 0.22.0
     */
    public Num waveCProximityScore(final ElliottSwing waveA, final ElliottSwing waveC) {
        return ratioProximityScore(waveC.amplitude(), waveA.amplitude(), waveCMinExtension, waveCMaxExtension,
                waveCMinExtension.getNumFactory().numOf(1.0));
    }

    /**
     * 计算任意波段比率的通用接近度（0.0 - 1.0）
     *
     * <p>
     * 当比率等于理想值时，得分为 1.0，比率向边界线性递减。超出扩展容忍范围的比率得分为 0.0。
     *
     * @param numerator   分子波段幅度
     * @param denominator 分母波段幅度
     * @param lower       有效范围的下限
     * @param upper       有效范围的上限
     * @param ideal       理想的比例值（以获得最高得分）
     * @return 接近度评分（0.0 - 1.0）
     * @since 0.22.0
     */
    public Num ratioProximityScore(final Num numerator, final Num denominator, final Num lower, final Num upper,
            final Num ideal) {
        final NumFactory factory = lower.getNumFactory();

        if (!Num.isValid(numerator) || !Num.isValid(denominator)) {
            return factory.zero();
        }
        if (denominator.isZero()) {
            return factory.zero();
        }

        final Num ratio = numerator.dividedBy(denominator).abs();
        final Num lowerBound = lower.minus(tolerance);
        final Num upperBound = upper.plus(tolerance);

        // 超出扩展范围 = 0.0
        if (ratio.isLessThan(lowerBound) || ratio.isGreaterThan(upperBound)) {
            return factory.zero();
        }

        // 在范围内：基于与理想状态的差距来评分
        final Num distanceFromIdeal = ratio.minus(ideal).abs();
        final Num rangeHalf = upper.minus(lower).dividedBy(factory.numOf(2));

        if (rangeHalf.isZero()) {
            return factory.one();
        }

        // 得分 = 1.0 - (与理想值的差距 / 范围的一半) * 0.5，取值范围在[0.0, 1.0]之间
        final Num normalizedDistance = distanceFromIdeal.dividedBy(rangeHalf);
        final Num baseScore = factory.one().minus(normalizedDistance.multipliedBy(factory.numOf(0.5)));
        // 限制在[0.0, 1.0]范围内
        if (baseScore.isLessThan(factory.zero())) {
            return factory.zero();
        }
        if (baseScore.isGreaterThan(factory.one())) {
            return factory.one();
        }

        return baseScore;
    }

    private boolean ratioBetween(final Num numerator, final Num denominator, final Num lower, final Num upper) {
        if (!Num.isValid(numerator) || !Num.isValid(denominator)) {
            return false;
        }
        if (denominator.isZero()) {
            return false;
        }
        final Num ratio = numerator.dividedBy(denominator).abs();
        final Num lowerBound = lower.minus(tolerance);
        final Num upperBound = upper.plus(tolerance);
        return !ratio.isLessThan(lowerBound) && !ratio.isGreaterThan(upperBound);
    }
}
