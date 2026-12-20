/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.macd;

import java.util.Objects;

import org.ta4j.core.num.Num;

/**
 * MACD-V 动量状态分类的阈值曲线
 *
 * <p>
 * 阈值必须满足：
 * <ul>
 * <li>{@code positiveRiskThreshold > positiveRangeThreshold >= 0}</li>
 * <li>{@code negativeRiskThreshold < negativeRangeThreshold <= 0}</li>
 * </ul>
 *
 * @param positiveRangeThreshold 正向趋势范围的下限
 * @param positiveRiskThreshold  正风险范围的下限
 * @param negativeRangeThreshold 负动量范围的上下限
 * @param negativeRiskThreshold  负风险范围的上限
 * @since 0.22.3
 */
public record MACDVMomentumProfile(Number positiveRangeThreshold, Number positiveRiskThreshold,
        Number negativeRangeThreshold, Number negativeRiskThreshold) {

    private static final double DEFAULT_POSITIVE_RANGE_THRESHOLD = 50D;
    private static final double DEFAULT_POSITIVE_RISK_THRESHOLD = 150D;
    private static final double DEFAULT_NEGATIVE_RANGE_THRESHOLD = -50D;
    private static final double DEFAULT_NEGATIVE_RISK_THRESHOLD = -150D;

    /**
     * 创建具有默认阈值的动量图表。
     *
     * @return 默认动量曲线（{@code +50/+150/-50/-150}）
     * @since 0.22.3
     */
    public static MACDVMomentumProfile defaultProfile() {
        return new MACDVMomentumProfile(DEFAULT_POSITIVE_RANGE_THRESHOLD, DEFAULT_POSITIVE_RISK_THRESHOLD,
                DEFAULT_NEGATIVE_RANGE_THRESHOLD, DEFAULT_NEGATIVE_RISK_THRESHOLD);
    }

    /**
     * 规范构造方法
     *
     * @param positiveRangeThreshold 正向趋势范围的下限
     * @param positiveRiskThreshold  正风险范围的下限
     * @param negativeRangeThreshold 负动量范围的上下限
     * @param negativeRiskThreshold  负风险范围的上限
     * @since 0.22.3
     */
    public MACDVMomentumProfile {
        Objects.requireNonNull(positiveRangeThreshold, "positiveRangeThreshold");
        Objects.requireNonNull(positiveRiskThreshold, "positiveRiskThreshold");
        Objects.requireNonNull(negativeRangeThreshold, "negativeRangeThreshold");
        Objects.requireNonNull(negativeRiskThreshold, "negativeRiskThreshold");

        double positiveRange = positiveRangeThreshold.doubleValue();
        double positiveRisk = positiveRiskThreshold.doubleValue();
        double negativeRange = negativeRangeThreshold.doubleValue();
        double negativeRisk = negativeRiskThreshold.doubleValue();

        if (Double.isNaN(positiveRange) || Double.isInfinite(positiveRange)) {
            throw new IllegalArgumentException("positiveRangeThreshold must be a finite number");
        }
        if (Double.isNaN(positiveRisk) || Double.isInfinite(positiveRisk)) {
            throw new IllegalArgumentException("positiveRiskThreshold must be a finite number");
        }
        if (Double.isNaN(negativeRange) || Double.isInfinite(negativeRange)) {
            throw new IllegalArgumentException("negativeRangeThreshold must be a finite number");
        }
        if (Double.isNaN(negativeRisk) || Double.isInfinite(negativeRisk)) {
            throw new IllegalArgumentException("negativeRiskThreshold must be a finite number");
        }
        if (positiveRange < 0D) {
            throw new IllegalArgumentException("positiveRangeThreshold must be greater than or equal to 0");
        }
        if (positiveRisk <= positiveRange) {
            throw new IllegalArgumentException("positiveRiskThreshold must be greater than positiveRangeThreshold");
        }
        if (negativeRange > 0D) {
            throw new IllegalArgumentException("negativeRangeThreshold must be less than or equal to 0");
        }
        if (negativeRisk >= negativeRange) {
            throw new IllegalArgumentException("negativeRiskThreshold must be less than negativeRangeThreshold");
        }
    }

    /**
     * 使用此配置文件对提供的 MACD-V 值进行分类。
     *
     * @param macdV MACD-V 值
     * @return 动量状态
     * @since 0.22.3
     */
    public MACDVMomentumState classify(Num macdV) {
        if (Num.isNaNOrNull(macdV)) {
            return MACDVMomentumState.UNDEFINED;
        }
        Num positiveRange = macdV.getNumFactory().numOf(positiveRangeThreshold);
        Num positiveRisk = macdV.getNumFactory().numOf(positiveRiskThreshold);
        Num negativeRange = macdV.getNumFactory().numOf(negativeRangeThreshold);
        Num negativeRisk = macdV.getNumFactory().numOf(negativeRiskThreshold);

        if (macdV.isGreaterThan(positiveRisk)) {
            return MACDVMomentumState.HIGH_RISK;
        }
        if (macdV.isGreaterThanOrEqual(positiveRange)) {
            return MACDVMomentumState.RALLYING_OR_RETRACING;
        }
        if (macdV.isGreaterThanOrEqual(negativeRange)) {
            return MACDVMomentumState.RANGING;
        }
        if (macdV.isGreaterThanOrEqual(negativeRisk)) {
            return MACDVMomentumState.REBOUNDING_OR_REVERSING;
        }
        return MACDVMomentumState.LOW_RISK;
    }
}
