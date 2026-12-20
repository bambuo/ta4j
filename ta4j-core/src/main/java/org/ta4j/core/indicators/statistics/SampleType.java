/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

/**
 * 定义滚动统计指标应使用样本公式还是总体公式。
 *
 * @since 0.22.4
 */
public enum SampleType {

    /** 使用样本公式，例如方差除数 {@code n - 1}。 */
    SAMPLE,
    /** 使用总体公式，例如方差除数 {@code n}。 */
    POPULATION;

    /**
     * @return {@code true} 当此类型为 {@link #SAMPLE} 时
     * @since 0.22.4
     */
    public boolean isSample() {
        return this == SAMPLE;
    }
}
