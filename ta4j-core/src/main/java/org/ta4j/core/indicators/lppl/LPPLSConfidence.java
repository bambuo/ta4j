/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.lppl;

import java.util.Objects;

/**
 * 由 {@link LPPLSConfidenceScanIndicator} 生成的、在一根 K 线上显示的多窗口 LPPLS 置信度结果。
 *
 * <p>
 * 置信度是指，在扫描的窗口中，以 K 线为基准，通过 Filter 1 过滤后，与请求的气泡符号最为匹配的部分所占的比例。 临界时间接近度是指
 * {@code 1 - clip(median((tc - t2) / dt), 0, 1)} 在那些符合条件的拟合中：{@code 1}
 * 表示拟合的奇点位于当前 K 线或之前，{@code 0} 表示奇点至少位于一个窗口长度之外。 将其视为一种邻近特征，而非日期。
 *
 * @param windowCount         已扫描的窗口数量，当结果为未定义时，{@code 0}
 * @param positiveQualified   符合正气泡条件的窗口
 * @param negativeQualified   符合负气泡条件的窗口
 * @param positiveTcProximity 正拟合的临界时间接近性，{@link Double#NaN} 表示不符合条件的情况。
 * @param negativeTcProximity 负值的临界时间接近度，{@link Double#NaN} 表示无符合条件的情形
 * @since 0.30.2
 */
public record LPPLSConfidence(int windowCount, int positiveQualified, int negativeQualified, double positiveTcProximity,
        double negativeTcProximity) {

    private static final LPPLSConfidence UNDEFINED = new LPPLSConfidence(0, 0, 0, Double.NaN, Double.NaN);

    /**
     * 生成经过验证的结果
     *
     * @since 0.30.2
     */
    public LPPLSConfidence {
        if (windowCount < 0 || positiveQualified < 0 || negativeQualified < 0
                || (long) positiveQualified + negativeQualified > windowCount) {
            throw new IllegalArgumentException("qualified counts must be non-negative and at most windowCount");
        }
        validateProximity(positiveQualified, positiveTcProximity);
        validateProximity(negativeQualified, negativeTcProximity);
    }

    /**
     * @return 用于预热 K 线和无效价格窗口的结果
     * @since 0.30.2
     */
    public static LPPLSConfidence undefined() {
        return UNDEFINED;
    }

    /**
     * @return {@code true} 当至少扫描到一个窗口时
     * @since 0.30.2
     */
    public boolean isDefined() {
        return windowCount > 0;
    }

    /**
     * @param bubble 泡沫趋势
     * @return 符合 {@code bubble} 标准的窗口
     * @since 0.30.2
     */
    public int qualifiedCount(LPPLSBubble bubble) {
        return Objects.requireNonNull(bubble, "bubble") == LPPLSBubble.POSITIVE ? positiveQualified : negativeQualified;
    }

    /**
     * @param bubble 泡沫趋势
     * @return {@code [0, 1]} 中的合格部分，或当未定义时 {@link Double#NaN} 中的合格部分
     * @since 0.30.2
     */
    public double confidence(LPPLSBubble bubble) {
        int qualified = qualifiedCount(bubble);
        return isDefined() ? (double) qualified / windowCount : Double.NaN;
    }

    /**
     * @param bubble 泡沫趋势
     * @return 在 {@code [0, 1]} 或 {@link Double#NaN} 中，当模型不符合 {@code bubble}
     *         的标准时，会出现临界时间接近的情况。
     * @since 0.30.2
     */
    public double criticalTimeProximity(LPPLSBubble bubble) {
        return Objects.requireNonNull(bubble, "bubble") == LPPLSBubble.POSITIVE ? positiveTcProximity
                : negativeTcProximity;
    }

    private static void validateProximity(int qualified, double proximity) {
        if (qualified == 0) {
            if (!Double.isNaN(proximity)) {
                throw new IllegalArgumentException("proximity must be NaN when no fit qualified");
            }
        } else if (!(proximity >= 0.0 && proximity <= 1.0)) {
            throw new IllegalArgumentException("proximity must be within [0, 1]");
        }
    }
}
