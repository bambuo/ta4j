/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott.confidence;

import org.ta4j.core.analysis.NamedScoreFunction;

/**
 * 艾略特波浪评分的置信度因子。
 *
 * <p>
 * 实现此接口以引入一个新的评分维度（例如，基于自定义波动率或成交量的检查）。这些因素被组装到 {@link ConfidenceProfile}
 * 实例中，并通过 {@link ConfidenceModel} 实现进行加权。
 *
 * @since 0.22.2
 */
public interface ConfidenceFactor extends NamedScoreFunction<ElliottConfidenceContext, ConfidenceFactorResult> {

    /**
     * @return 人类可读的因子名称
     * @since 0.22.2
     */
    String name();

    /**
     * @return 因素类别
     * @since 0.22.2
     */
    ConfidenceFactorCategory category();

    /**
     * 根据给定上下文对因素进行评分
     *
     * @param context 置信度评分上下文
     * @return 因子结果（未应用权重）
     * @since 0.22.2
     */
    ConfidenceFactorResult score(ElliottConfidenceContext context);
}
