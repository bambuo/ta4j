/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott.confidence;

import java.util.Map;
import java.util.Objects;

import org.ta4j.core.num.Num;

/**
 * 对置信度因子的评分结果
 *
 * <p>
 * 使用此记录来记录单个因素的诊断细节。加权结果被汇总到 {@link ElliottConfidenceBreakdown} 中，用于报告或分析。
 *
 * @param name        因素名称
 * @param category    因素类别
 * @param score       因素得分（0.0 - 1.0）
 * @param weight      应用权重。
 * @param diagnostics 诊断键值对
 * @param summary     简短摘要文本
 * @since 0.22.2
 */
public record ConfidenceFactorResult(String name, ConfidenceFactorCategory category, Num score, Num weight,
        Map<String, Number> diagnostics, String summary) {

    public ConfidenceFactorResult {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(score, "score");
        Objects.requireNonNull(weight, "weight");
        diagnostics = diagnostics == null ? Map.of() : Map.copyOf(diagnostics);
        if (Num.isNaNOrNull(weight) || Double.isNaN(weight.doubleValue()) || Double.isInfinite(weight.doubleValue())
                || weight.isNegative()) {
            throw new IllegalArgumentException("weight must be finite and >= 0");
        }
    }

    public Map<String, Number> diagnostics() {
        return Map.copyOf(diagnostics);
    }

    /**
     * 创建无权重结果。
     *
     * @param name        因素名称
     * @param category    因素类别
     * @param score       因素得分
     * @param diagnostics 诊断图
     * @param summary     摘要文本
     * @return 权重为零的结果
     * @since 0.22.2
     */
    public static ConfidenceFactorResult of(final String name, final ConfidenceFactorCategory category, final Num score,
            final Map<String, Number> diagnostics, final String summary) {
        return new ConfidenceFactorResult(name, category, score, score.getNumFactory().zero(), diagnostics, summary);
    }

    /**
     * 返回一个经过给定权重调整的副本。
     *
     * @param weight 要应用的权重
     * @return 加权结果
     * @since 0.22.2
     */
    public ConfidenceFactorResult withWeight(final Num weight) {
        return new ConfidenceFactorResult(name, category, score, weight, diagnostics, summary);
    }

    /**
     * 返回一个经过给定权重调整的副本。
     *
     * @param weight 要应用的权重
     * @return 加权结果
     * @since 0.22.4
     */
    public ConfidenceFactorResult withWeight(final double weight) {
        return withWeight(score.getNumFactory().numOf(weight));
    }
}
