/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott.swing;

/**
 * 自适应 ZigZag 波段检测的配置
 *
 * <p>
 * 当您希望 ZigZag 反转阈值能够随着波动率（ATR）进行调整，同时仍保持最小/最大限制时，请使用此配置。该配置由
 * {@link AdaptiveZigZagSwingDetector} 使用。
 *
 * @param atrPeriod       ATR 回溯期
 * @param atrMultiplier   应用于 ATR 值的乘数
 * @param minThreshold    最小反转阈值（价格单位，0 表示禁用）
 * @param maxThreshold    最大反转阈值（价格单位，0 表示不启用）
 * @param smoothingPeriod ATR 值的平滑窗口（1 表示无平滑窗口）。
 * @since 0.22.2
 */
public record AdaptiveZigZagConfig(int atrPeriod, double atrMultiplier, double minThreshold, double maxThreshold,
        int smoothingPeriod) {

    private static final int DEFAULT_ATR_PERIOD = 14;
    private static final double DEFAULT_ATR_MULTIPLIER = 1.0;
    private static final int DEFAULT_SMOOTHING_PERIOD = 3;

    public AdaptiveZigZagConfig {
        if (atrPeriod < 1) {
            throw new IllegalArgumentException("atrPeriod must be positive");
        }
        if (atrMultiplier <= 0.0) {
            throw new IllegalArgumentException("atrMultiplier must be positive");
        }
        if (minThreshold < 0.0) {
            throw new IllegalArgumentException("minThreshold must be non-negative");
        }
        if (maxThreshold < 0.0) {
            throw new IllegalArgumentException("maxThreshold must be non-negative");
        }
        if (maxThreshold > 0.0 && minThreshold > maxThreshold) {
            throw new IllegalArgumentException("minThreshold cannot exceed maxThreshold");
        }
        if (smoothingPeriod < 1) {
            throw new IllegalArgumentException("smoothingPeriod must be at least 1");
        }
    }

    /**
     * @return 当最小限制启用时，值为 true。
     * @since 0.22.2
     */
    public boolean hasMinClamp() {
        return minThreshold > 0.0;
    }

    /**
     * @return 当最大限制启用时，值为 true。
     * @since 0.22.2
     */
    public boolean hasMaxClamp() {
        return maxThreshold > 0.0;
    }

    /**
     * 返回标准波段分析所使用的平衡无限制自适应曲线。
     *
     * @return ATR(14)、一个 ATR 反转距离，以及三根 K 线的 ATR 平滑处理
     * @since 0.23.1
     */
    public static AdaptiveZigZagConfig defaults() {
        return new AdaptiveZigZagConfig(DEFAULT_ATR_PERIOD, DEFAULT_ATR_MULTIPLIER, 0.0, 0.0, DEFAULT_SMOOTHING_PERIOD);
    }
}
