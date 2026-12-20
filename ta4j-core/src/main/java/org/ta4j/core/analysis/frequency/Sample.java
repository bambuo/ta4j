/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.frequency;

import java.util.Objects;
import org.ta4j.core.num.Num;

/**
 * 针对频率感知统计的单个观测值。
 *
 * <p>
 * 每个样本都包含观测到的 {@code value}
 * 以及自上次观测以来的时间差，以年为单位表示（{@code deltaYears}）。这个时间差用于在计算时推导出年化因子，以处理不均匀间隔的数据序列。
 * </p>
 *
 * @param value      观测到的数值
 * @param deltaYears 自上次观测以来的时间跨度（以年为单位）
 * @since 0.22.2
 */
public record Sample(Num value, Num deltaYears) {
    /**
     * 根据提供的数值和经过的年数，创建一个样本。
     *
     * @param value      观测到的数值
     * @param deltaYears 自上次观测以来的时间跨度（以年为单位）
     * @throws NullPointerException 如果 {@code value} 或 {@code deltaYears} 等于
     *                              {@code null}
     */
    public Sample {
        Objects.requireNonNull(value, "value must not be null");
        Objects.requireNonNull(deltaYears, "deltaYears must not be null");
    }
}
