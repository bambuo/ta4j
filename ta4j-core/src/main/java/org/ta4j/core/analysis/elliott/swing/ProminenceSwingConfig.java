/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott.swing;

/**
 * 因果价格突出性波段检测的配置。
 *
 * <p>
 * 显著性衡量候选峰值或谷底相对于周围局部基线的高度，即高于或低于该基线。 搜索范围被限制在 {@code lookbackBars} 以内；
 * {@code confirmationBars} 控制在报告候选项之前需要多少右侧证据。 在系列分析的初始阶段，检测会在候选对象的两侧各出现至少一根 K
 * 线时，使用现有的部分基线进行识别； {@code lookbackBars} 是一个上限，而不是必需的预热窗口。
 *
 * @param lookbackBars     在两侧的最大 K 线中寻找局部基线。
 * @param confirmationBars 候选者之后所需的 K 线
 * @param allowedEqualBars 高原区的最大额外 K 线
 * @param atrPeriod        默认的重要性阈值所使用的 ATR 周期
 * @param minAtrProminence 作为 ATR 倍数的最小突出度
 * @since 0.23.1
 */
public record ProminenceSwingConfig(int lookbackBars, int confirmationBars, int allowedEqualBars, int atrPeriod,
        double minAtrProminence) {

    private static final int DEFAULT_LOOKBACK_BARS = 20;
    private static final int DEFAULT_CONFIRMATION_BARS = 3;
    private static final int DEFAULT_ALLOWED_EQUAL_BARS = 0;
    private static final int DEFAULT_ATR_PERIOD = 14;
    private static final double DEFAULT_MIN_ATR_PROMINENCE = 1.0;

    public ProminenceSwingConfig {
        if (lookbackBars < 1) {
            throw new IllegalArgumentException("lookbackBars must be positive");
        }
        if (confirmationBars < 1) {
            throw new IllegalArgumentException("confirmationBars must be positive");
        }
        if (allowedEqualBars < 0) {
            throw new IllegalArgumentException("allowedEqualBars must be non-negative");
        }
        if (atrPeriod < 1) {
            throw new IllegalArgumentException("atrPeriod must be positive");
        }
        if (!Double.isFinite(minAtrProminence) || minAtrProminence < 0.0) {
            throw new IllegalArgumentException("minAtrProminence must be finite and non-negative");
        }
    }

    /**
     * 返回平衡默认配置。
     *
     * @return 20 根 K 线限制区间搜索，三个确认 K 线，以及一个 ATR 最小 prominence
     * @since 0.23.1
     */
    public static ProminenceSwingConfig defaults() {
        return new ProminenceSwingConfig(DEFAULT_LOOKBACK_BARS, DEFAULT_CONFIRMATION_BARS, DEFAULT_ALLOWED_EQUAL_BARS,
                DEFAULT_ATR_PERIOD, DEFAULT_MIN_ATR_PROMINENCE);
    }
}
