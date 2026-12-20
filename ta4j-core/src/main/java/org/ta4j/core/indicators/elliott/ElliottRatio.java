/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import org.ta4j.core.num.Num;

/**
 * 记录两个连续艾略特波浪之间的比例。
 *
 * <p>
 * 由 {@link ElliottRatioIndicator} 生成，并通过汇聚和验证逻辑来分类回调与延伸走势。
 *
 * @param value 测量比率（最新波段的绝对值除以前一个波段的绝对值）
 * @param type  比率的分类（回抽或延伸）
 * @since 0.22.0
 */
public record ElliottRatio(Num value, RatioType type) {

    /**
     * @return {@code true} 当比率具有可操作的类型和有效的数值时。
     * @since 0.22.0
     */
    public boolean isValid() {
        return type != null && type != RatioType.NONE && Num.isValid(value);
    }

    /**
     * 连续波动之间的比率关系类型。
     *
     * @since 0.22.0
     */
    public enum RatioType {
        /**
         * 表示价格相对于之前的波动方向发生了逆转（即回抽了之前移动的一部分）。
         */
        RETRACEMENT,
        /**
         * 表明价格继续沿相同方向运行（预计将超出之前的波动范围）。
         */
        EXTENSION,
        /**
         * 当无法计算出可操作的比率时，该条件返回
         */
        NONE
    }
}
