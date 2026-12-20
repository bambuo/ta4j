/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott.swing;

/**
 * 因果滚动斜率波段检测的配置。
 *
 * @param window           每个回归窗口中的 K 线。
 * @param confirmationBars 连续的转后窗口必须保持新的趋势方向
 * @param atrPeriod        用于幅度过滤的 ATR 周期
 * @param minSlopeChange   每根 K 线中，价格单位前/后斜率之间的最小绝对变化。
 * @param minAtrReversal   最小转折点位移，以 ATR 的倍数表示
 * @since 0.22.9
 */
public record SlopeChangeConfig(int window, int confirmationBars, int atrPeriod, double minSlopeChange,
        double minAtrReversal) {

    private static final int DEFAULT_CONFIRMATION_BARS = 2;
    private static final int DEFAULT_ATR_PERIOD = 14;
    private static final double DEFAULT_MIN_SLOPE_CHANGE = 0.0;
    private static final double DEFAULT_MIN_ATR_REVERSAL = 0.5;

    public SlopeChangeConfig {
        if (window < 2) {
            throw new IllegalArgumentException("window must be at least 2");
        }
        if (confirmationBars < 1) {
            throw new IllegalArgumentException("confirmationBars must be positive");
        }
        if (atrPeriod < 1) {
            throw new IllegalArgumentException("atrPeriod must be positive");
        }
        if (!Double.isFinite(minSlopeChange) || minSlopeChange < 0.0) {
            throw new IllegalArgumentException("minSlopeChange must be finite and non-negative");
        }
        if (!Double.isFinite(minAtrReversal) || minAtrReversal < 0.0) {
            throw new IllegalArgumentException("minAtrReversal must be finite and non-negative");
        }
    }

    /**
     * 为提供的回归窗口创建默认的均衡配置。该配置需要两个确认窗口和一个半 ATR 枢轴反转，同时禁用绝对斜率变化过滤器。
     *
     * @param window 每个回归窗口中的 K 线。
     * @return 平衡斜率变化配置
     * @since 0.22.9
     */
    public static SlopeChangeConfig defaults(final int window) {
        return new SlopeChangeConfig(window, DEFAULT_CONFIRMATION_BARS, DEFAULT_ATR_PERIOD, DEFAULT_MIN_SLOPE_CHANGE,
                DEFAULT_MIN_ATR_REVERSAL);
    }
}
