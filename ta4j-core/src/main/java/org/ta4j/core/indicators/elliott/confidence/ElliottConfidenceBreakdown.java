/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott.confidence;

import java.util.List;

import org.ta4j.core.indicators.elliott.ElliottConfidence;

/**
 * 置信度评分及因素级别分解。
 *
 * <p>
 * 在需要解释某个情景为何得分高或低的原因时，可以使用此记录。它将对总 {@link ElliottConfidence} 与各个因素的诊断结果进行配对。
 *
 * @param confidence 聚合的置信度指标
 * @param factors    加权因子结果
 * @since 0.22.2
 */
public record ElliottConfidenceBreakdown(ElliottConfidence confidence, List<ConfidenceFactorResult> factors) {

    public ElliottConfidenceBreakdown {
        factors = factors == null ? List.of() : List.copyOf(factors);
    }
}
