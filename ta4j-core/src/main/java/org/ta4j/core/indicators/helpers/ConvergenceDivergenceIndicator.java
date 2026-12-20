/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.Indicator;
import org.ta4j.core.Rule;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.statistics.CorrelationCoefficientIndicator;
import org.ta4j.core.indicators.statistics.SimpleLinearRegressionIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.rules.IsFallingRule;
import org.ta4j.core.rules.IsRisingRule;

/**
 * 收敛-发散指标。
 */
public class ConvergenceDivergenceIndicator extends CachedIndicator<Boolean> {

    /**
     * 选择收敛或发散的类型。
     */
    public enum ConvergenceDivergenceType {
        /**
         * 当 ref-{@link Indicator indicator} 的值和其他-{@link Indicator indicator} 的值在
         * barCount 范围内上升时，返回 true，即<b>"positiveConvergent"</b>。简而言之："其他"和"ref"会形成更高的高点。
         */
        positiveConvergent,

        /**
         * 当 ref-{@link Indicator indicator} 的值和 other-{@link Indicator indicator} 的值在
         * barCount 的范围内下降时，返回<b>"negativeConvergent"</b>。简而言之："other"和"ref"会导致较低的最低点。
         */
        negativeConvergent,

        /**
         * 当引用值 {@link Indicator indicator} 增加，而其他值 {@link Indicator indicator} 在
         * barCount 范围内减少时，返回<b>"positiveDivergent"</b>。简而言之：
         * “其他”会生成较低的最低点，而“参考”则生成较高的高点。
         */
        positiveDivergent,

        /**
         * 当 ref-{@link Indicator indicator} 的值下降，而其他-{@link Indicator
         * indicator}的值上升时，如果<b>"negativeDivergent"</b>的值也满足 barCount 的条件，则返回 true。简而言之：
         * “other”表示更高的高点，而“ref”表示更低的点位。
         */
        negativeDivergent
    }

    /**
     * 选择严格的收敛或发散类型。
     */
    public enum ConvergenceDivergenceStrictType {

        /**
         * 当 ref-{@link Indicator indicator} 的值和其他-{@link Indicator indicator} 的值在
         * barCount 内连续增加时，返回
         * true，即<b>"positiveConvergentStrict"</b>。简而言之："其他"和"ref"会形成严格的高点。
         */
        positiveConvergentStrict,

        /**
         * 当 ref-{@link Indicator indicator} 的值和其他-{@link Indicator indicator} 的值在
         * barCount 内连续下降时，返回
         * true，即<b>"negativeConvergentStrict"</b>。简而言之："其他"和"ref"形成严格的低点。
         */
        negativeConvergentStrict,

        /**
         * 当参考值 {@link Indicator indicator} 的值连续增加，而其他值 {@link Indicator indicator} 的値在
         * barCount 内连续减少时，返回<b>"positiveDivergentStrict"</b>，此时结果为真。
         * 简而言之：“other”表示严格的高点，而“ref”表示严格的最低点。
         */
        positiveDivergentStrict,

        /**
         * 当 ref-{@link Indicator indicator} 的值连续下降，而其他-{@link Indicator
         * indicator}的值连续上升时，如果<b>"negativeDivergentStrict"</b>的值满足以下条件，则返回
         * true：barCount。 简而言之：“other”表示形成严格的低点，“ref”表示形成严格的高点。
         */
        negativeDivergentStrict
    }

    /** 实际指标 */
    private final Indicator<Num> ref;

    /** 其他指标 */
    private final Indicator<Num> other;

    /** 回溯的 K 线数量。 */
    private final int barCount;

    /** 收敛或发散的类型 **/
    private final ConvergenceDivergenceType type;

    /** 严格收敛或严格发散的类型 **/
    private final ConvergenceDivergenceStrictType strictType;

    /** 收敛或发散所需的最小强度。 */
    private final Num minStrength;

    /** 收敛或发散的最小斜率。 **/
    private final Num minSlope;
    private final int unstableBars;

    /**
     * 建筑商。<br/>
     * <br/>
     *
     * <b>"minStrength"</b>是收敛或发散所需的最小强度，数值必须在"0.1"到"1.0"之间：<br/>
     * <br/>
     * 0.1：非常弱 <br/>
     * 0.8：较强（推荐） <br/>
     * 1.0：非常强 <br/>
     *
     * <br/>
     *
     * <b>"minSlope"</b>是收敛或发散所需的最小斜率，数值必须在"0.1"到"1.0"之间：<br/>
     * <br/>
     * 0.1：非常不严格<br/>
     * 0.3：严格（推荐）<br/>
     * 1.0：非常严格<br/>
     *
     * @param ref         指标
     * @param other       另一个指标
     * @param barCount    计算周期
     * @param type        收敛或发散的临界值
     * @param minStrength 收敛或发散所需的最小强度。
     * @param minSlope    收敛或发散所需的最小斜率
     */
    public ConvergenceDivergenceIndicator(Indicator<Num> ref, Indicator<Num> other, int barCount,
            ConvergenceDivergenceType type, double minStrength, double minSlope) {
        super(ref, other);
        this.ref = ref;
        this.other = other;
        this.barCount = barCount;
        this.type = type;
        this.strictType = null;
        this.minStrength = getBarSeries().numFactory().numOf(Math.min(1, Math.abs(minStrength)));
        this.minSlope = getBarSeries().numFactory().numOf(minSlope);
        this.unstableBars = computeUnstableBars(ref, other, barCount);
    }

    /**
     * 构造方法用于实现强收敛或发散效果。
     *
     * @param ref      指标
     * @param other    另一个指标
     * @param barCount 计算周期
     * @param type     收敛或发散的临界值
     */
    public ConvergenceDivergenceIndicator(Indicator<Num> ref, Indicator<Num> other, int barCount,
            ConvergenceDivergenceType type) {
        this(ref, other, barCount, type, 0.8, 0.3);
    }

    /**
     * 构建严格收敛或发散的构造方法。
     *
     * @param ref        指标
     * @param other      另一个指标
     * @param barCount   计算周期
     * @param strictType 严格收敛或发散的情况
     */
    public ConvergenceDivergenceIndicator(Indicator<Num> ref, Indicator<Num> other, int barCount,
            ConvergenceDivergenceStrictType strictType) {
        super(ref, other);
        this.ref = ref;
        this.other = other;
        this.barCount = barCount;
        this.type = null;
        this.strictType = strictType;
        this.minStrength = null;
        this.minSlope = null;
        this.unstableBars = computeUnstableBars(ref, other, barCount);
    }

    @Override
    protected Boolean calculate(int index) {

        if (minStrength != null && minStrength.isZero()) {
            return false;
        }

        if (type != null) {
            switch (type) {
            case positiveConvergent:
                return calculatePositiveConvergence(index);
            case negativeConvergent:
                return calculateNegativeConvergence(index);
            case positiveDivergent:
                return calculatePositiveDivergence(index);
            case negativeDivergent:
                return calculateNegativeDivergence(index);
            default:
                return false;
            }
        }

        else if (strictType != null) {
            switch (strictType) {
            case positiveConvergentStrict:
                return calculatePositiveConvergenceStrict(index);
            case negativeConvergentStrict:
                return calculateNegativeConvergenceStrict(index);
            case positiveDivergentStrict:
                return calculatePositiveDivergenceStrict(index);
            case negativeDivergentStrict:
                return calculateNegativeDivergenceStrict(index);
            default:
                return false;
            }
        }

        return false;
    }

    /** @return {@link #barCount} */
    @Override
    public int getCountOfUnstableBars() {
        return unstableBars;
    }

    private static int computeUnstableBars(Indicator<Num> ref, Indicator<Num> other, int barCount) {
        int baseUnstable = Math.max(ref.getCountOfUnstableBars(), other.getCountOfUnstableBars());
        int correlationUnstable = new CorrelationCoefficientIndicator(ref, other, barCount).getCountOfUnstableBars();
        int slopeUnstable = new SimpleLinearRegressionIndicator(ref, barCount).getCountOfUnstableBars();
        return Math.max(baseUnstable, Math.max(correlationUnstable, slopeUnstable));
    }

    /**
     * @param index 实际指数
     * @return 如果是严格正向收敛，则返回 true
     */
    private Boolean calculatePositiveConvergenceStrict(int index) {
        Rule refIsRising = new IsRisingRule(ref, barCount);
        Rule otherIsRising = new IsRisingRule(other, barCount);

        return (refIsRising.and(otherIsRising)).isSatisfied(index);
    }

    /**
     * @param index 实际指数
     * @return 如果是严格负向收敛，则返回 true
     */
    private Boolean calculateNegativeConvergenceStrict(int index) {
        Rule refIsFalling = new IsFallingRule(ref, barCount);
        Rule otherIsFalling = new IsFallingRule(other, barCount);

        return (refIsFalling.and(otherIsFalling)).isSatisfied(index);
    }

    /**
     * @param index 实际指数
     * @return 如果为正值差异，则结果为“true”
     */
    private Boolean calculatePositiveDivergenceStrict(int index) {
        Rule refIsRising = new IsRisingRule(ref, barCount);
        Rule otherIsFalling = new IsFallingRule(other, barCount);

        return (refIsRising.and(otherIsFalling)).isSatisfied(index);
    }

    /**
     * @param index 实际指数
     * @return 如果为负值差异，则结果为“true”
     */
    private Boolean calculateNegativeDivergenceStrict(int index) {
        Rule refIsFalling = new IsFallingRule(ref, barCount);
        Rule otherIsRising = new IsRisingRule(other, barCount);

        return (refIsFalling.and(otherIsRising)).isSatisfied(index);
    }

    /**
     * @param index 实际指数
     * @return 如果收敛，则为 true
     */
    private Boolean calculatePositiveConvergence(int index) {
        CorrelationCoefficientIndicator cc = new CorrelationCoefficientIndicator(ref, other, barCount);
        boolean isConvergent = cc.getValue(index).isGreaterThanOrEqual(minStrength);

        Num slope = calculateSlopeRel(index);
        boolean isPositive = slope.isGreaterThanOrEqual(minSlope.abs());

        return isConvergent && isPositive;
    }

    /**
     * @param index 实际指数
     * @return 如果结果为负，则求收敛
     */
    private Boolean calculateNegativeConvergence(int index) {
        CorrelationCoefficientIndicator cc = new CorrelationCoefficientIndicator(ref, other, barCount);
        boolean isConvergent = cc.getValue(index).isGreaterThanOrEqual(minStrength);

        Num slope = calculateSlopeRel(index);
        boolean isNegative = slope
                .isLessThanOrEqual(minSlope.abs().multipliedBy(getBarSeries().numFactory().minusOne()));

        return isConvergent && isNegative;
    }

    /**
     * @param index 实际指数
     * @return 如果为正值差异，则结果为“true”
     */
    private Boolean calculatePositiveDivergence(int index) {

        CorrelationCoefficientIndicator cc = new CorrelationCoefficientIndicator(ref, other, barCount);
        boolean isDivergent = cc.getValue(index)
                .isLessThanOrEqual(minStrength.multipliedBy(getBarSeries().numFactory().minusOne()));

        if (isDivergent) {
            // 如果“isDivergent”和“ref”为正，那么“other”必须为负。
            Num slope = calculateSlopeRel(index);
            return slope.isGreaterThanOrEqual(minSlope.abs());
        }

        return false;
    }

    /**
     * @param index 实际指数
     * @return 如果为负值差异，则结果为“true”
     */
    private Boolean calculateNegativeDivergence(int index) {

        Num minusOne = getBarSeries().numFactory().minusOne();
        CorrelationCoefficientIndicator cc = new CorrelationCoefficientIndicator(ref, other, barCount);
        boolean isDivergent = cc.getValue(index).isLessThanOrEqual(minStrength.multipliedBy(minusOne));

        if (isDivergent) {
            // 如果“isDivergent”和“ref”为正，那么“other”必须为负。
            Num slope = calculateSlopeRel(index);
            return slope.isLessThanOrEqual(minSlope.abs().multipliedBy(minusOne));
        }

        return false;
    }

    /**
     * @param index 实际指数
     * @return 相对斜率
     */
    private Num calculateSlopeRel(int index) {
        SimpleLinearRegressionIndicator slrRef = new SimpleLinearRegressionIndicator(ref, barCount);
        int firstIndex = Math.max(0, index - barCount + 1);
        return (slrRef.getValue(index).minus(slrRef.getValue(firstIndex))).dividedBy(slrRef.getValue(index));
    }

}
