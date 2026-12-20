/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.Objects;

import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 捕获用于艾略特波分析的信心指标
 *
 * <p>
 * 信心度是根据多个因素的加权组合计算得出的：
 * <ul>
 * <li>斐波那契接近度（35%）：波段比率与标准水平之间的接近程度</li>
 * <li>时间比例（20%）：波形持续时间是否遵循预期的关系</li>
 * <li>交替质量（15%）：第 2 波和第 4 波之间模式/深度的交替程度</li>
 * <li>通道遵守情况（15%）：价格是否处于预测的通道范围内</li>
 * <li>结构完整性（15%）：已确认的有多少预期波幅</li>
 * </ul>
 *
 * <p>
 * 在您希望展示人类可读的置信度指标以及相关场景时，或者当您构建过滤掉低置信度解读的规则时，可以使用此记录。
 *
 * @param overall             综合信心评分（0.0 - 1.0）
 * @param fibonacciScore      这些比率与标准斐波那契水平之间的吻合程度如何（0.0） - 1.0)
 * @param timeProportionScore 波形持续时间比率一致性（0.0 - 1.0）
 * @param alternationScore    波形 2/4 交替质量（0.0 - 1.0）
 * @param channelScore        价格与预测通道的吻合度（0.0 - 1.0）
 * @param completenessScore   结构完整性 (0.0 - 1.0)
 * @param primaryReason       对主要因素的描述易于理解。
 * @since 0.22.0
 */
public record ElliottConfidence(Num overall, Num fibonacciScore, Num timeProportionScore, Num alternationScore,
        Num channelScore, Num completenessScore, String primaryReason) {

    /** 默认阈值，即认为置信度较高的水平。 */
    public static final double HIGH_CONFIDENCE_THRESHOLD = 0.7;

    /** 低于此阈值的信心水平被视为较低。 */
    public static final double LOW_CONFIDENCE_THRESHOLD = 0.3;

    public ElliottConfidence {
        Objects.requireNonNull(overall, "overall");
        Objects.requireNonNull(fibonacciScore, "fibonacciScore");
        Objects.requireNonNull(timeProportionScore, "timeProportionScore");
        Objects.requireNonNull(alternationScore, "alternationScore");
        Objects.requireNonNull(channelScore, "channelScore");
        Objects.requireNonNull(completenessScore, "completenessScore");
    }

    /**
     * 创建一个零置信度实例，代表无效或无法计算的情况。
     *
     * @param numFactory 用于生成数值工厂
     * @return 所有评分都设置为零的信心值
     * @since 0.22.0
     */
    public static ElliottConfidence zero(final NumFactory numFactory) {
        Objects.requireNonNull(numFactory, "numFactory");
        final Num zero = numFactory.zero();
        return new ElliottConfidence(zero, zero, zero, zero, zero, zero, "No valid structure");
    }

    /**
     * @return 当整体置信度达到或超过高置信度阈值（0.7）时，输出 {@code true}。
     * @since 0.22.0
     */
    public boolean isHighConfidence() {
        return isAboveThreshold(HIGH_CONFIDENCE_THRESHOLD);
    }

    /**
     * @return {@code true} 当整体置信度低于低置信度阈值（0.3）时
     * @since 0.22.0
     */
    public boolean isLowConfidence() {
        return !isAboveThreshold(LOW_CONFIDENCE_THRESHOLD);
    }

    /**
     * 检查整体置信度是否达到或超过自定义阈值。
     *
     * @param threshold 阈值（0.0 - 1.0）
     * @return {@code true} 当整体值 >= 阈值时
     * @since 0.22.0
     */
    public boolean isAboveThreshold(final double threshold) {
        if (Num.isNaNOrNull(overall)) {
            return false;
        }
        Num thresholdNum = overall.getNumFactory().numOf(threshold);
        return overall.isGreaterThanOrEqual(thresholdNum);
    }

    /**
     * @return {@code true} 当整体得分有效时（不为空且不为 NaN）
     * @since 0.22.0
     */
    public boolean isValid() {
        return Num.isValid(overall);
    }

    /**
     * 以百分比形式返回整体置信度（0-100）。
     *
     * @return 置信度百分比，或如果无效则表示为 NaN
     * @since 0.22.0
     */
    public double asPercentage() {
        if (!isValid()) {
            return Double.NaN;
        }
        return overall.multipliedBy(overall.getNumFactory().hundred()).doubleValue();
    }

    /**
     * 识别对整体信心最具有限制性的最低评分因素。
     *
     * @return 最弱因素的描述
     * @since 0.22.0
     */
    public String weakestFactor() {
        if (!isValid()) {
            return "Invalid confidence";
        }

        Num weakest = fibonacciScore;
        String factor = "Fibonacci proximity";

        if (safeCompare(timeProportionScore, weakest) < 0) {
            weakest = timeProportionScore;
            factor = "Time proportions";
        }
        if (safeCompare(alternationScore, weakest) < 0) {
            weakest = alternationScore;
            factor = "Wave alternation";
        }
        if (safeCompare(channelScore, weakest) < 0) {
            weakest = channelScore;
            factor = "Channel adherence";
        }
        if (safeCompare(completenessScore, weakest) < 0) {
            factor = "Structure completeness";
        }

        return factor;
    }

    private int safeCompare(final Num a, final Num b) {
        if (Num.isNaNOrNull(a)) {
            return -1;
        }
        if (Num.isNaNOrNull(b)) {
            return 1;
        }
        return a.compareTo(b);
    }
}
