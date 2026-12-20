/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.macd;

import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * MACD-V 值的动量生命周期分类。
 *
 * <p>
 * 默认阈值如下：
 * <ul>
 * <li>{@code macdV > +150}: {@link #HIGH_RISK}</li>
 * <li>{@code +50 <= macdV <= +150}: {@link #RALLYING_OR_RETRACING}</li>
 * <li>{@code -50 <= macdV <= +50}: {@link #RANGING}</li>
 * <li>{@code -150 <= macdV < -50}: {@link #REBOUNDING_OR_REVERSING}</li>
 * <li>{@code macdV < -150}: {@link #LOW_RISK}</li>
 * </ul>
 *
 * <p>
 * 未定义的值（例如 {@code NaN}）被归类为 {@link #UNDEFINED}。
 *
 * @since 0.22.3
 */
public enum MACDVMomentumState {

    /** 未定义的动量状态（例如预热或 NaN 值）。 */
    UNDEFINED,
    /** 正向极端动量区间。 */
    HIGH_RISK,
    /** 正动量区间位于范围之上，但低于极端风险。 */
    RALLYING_OR_RETRACING,
    /** 以零为中心的中性动量区间。 */
    RANGING,
    /** 负动量区间位于范围之下，但高于极端风险。 */
    REBOUNDING_OR_REVERSING,
    /** 负向极端动量区间。 */
    LOW_RISK;

    /**
     * 使用默认的生命周期阈值对 MACD-V 值进行分类。
     *
     * @param macdV      MACD-V 值
     * @param numFactory 用于创建阈值的数制工厂
     * @return 提供值对应的动量状态
     *
     *         当 {@code macdV} 或 {@code numFactory} 为 null/NaN 时，返回
     *         {@link #UNDEFINED}。
     * @since 0.22.3
     */
    public static MACDVMomentumState fromMacdV(Num macdV, NumFactory numFactory) {
        if (Num.isNaNOrNull(macdV) || numFactory == null) {
            return UNDEFINED;
        }
        MACDVMomentumProfile defaultProfile = MACDVMomentumProfile.defaultProfile();
        Num positiveRangeThreshold = numFactory.numOf(defaultProfile.positiveRangeThreshold());
        Num positiveRiskThreshold = numFactory.numOf(defaultProfile.positiveRiskThreshold());
        Num negativeRangeThreshold = numFactory.numOf(defaultProfile.negativeRangeThreshold());
        Num negativeRiskThreshold = numFactory.numOf(defaultProfile.negativeRiskThreshold());

        if (macdV.isGreaterThan(positiveRiskThreshold)) {
            return HIGH_RISK;
        }
        if (macdV.isGreaterThanOrEqual(positiveRangeThreshold)) {
            return RALLYING_OR_RETRACING;
        }
        if (macdV.isGreaterThanOrEqual(negativeRangeThreshold)) {
            return RANGING;
        }
        if (macdV.isGreaterThanOrEqual(negativeRiskThreshold)) {
            return REBOUNDING_OR_REVERSING;
        }
        return LOW_RISK;
    }

    /**
     * 使用自定义动量曲线对 MACD-V 值进行分类。
     *
     * @param macdV           MACD-V 值
     * @param momentumProfile 动量阈值配置文件
     * @return 提供值对应的动量状态
     * @since 0.22.3
     */
    public static MACDVMomentumState fromMacdV(Num macdV, MACDVMomentumProfile momentumProfile) {
        if (momentumProfile == null) {
            return UNDEFINED;
        }
        return momentumProfile.classify(macdV);
    }
}
