/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott.confidence;

/**
 * 用于确定置信度的因素类别
 *
 * <p>
 * 类别用于分组诊断信息，并总结哪些维度对整体信心贡献最大。
 *
 * @since 0.22.2
 */
public enum ConfidenceFactorCategory {
    FIBONACCI, TIME, ALTERNATION, CHANNEL, COMPLETENESS, OTHER
}
