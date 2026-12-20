/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.lppl;

/**
 * 合格的 LPPLS 泡沫拟合的方向，由幂律负载的符号 {@code B} 分隔。
 *
 * @since 0.30.2
 */
public enum LPPLSBubble {

    /**
     * 向爆炸式增长顶部（{@code B < 0}）发展。与长期持仓相关。
     */
    POSITIVE,

    /**
     * 向崩溃底部呈超指数性下跌（{@code B > 0}）。 与空头持仓相关。
     */
    NEGATIVE
}
