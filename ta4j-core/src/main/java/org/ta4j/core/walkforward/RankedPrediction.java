/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import java.util.Objects;

import org.ta4j.core.num.Num;

/**
 * 为排名后的预测候选者分配概率和置信度值。
 *
 * @param <P>          有效载荷类型
 * @param predictionId 稳定预测标识符
 * @param rank         基于 1 的排名位置（数值越低越好）
 * @param probability  校准后的或原始的概率得分，在 {@code [0,1]} 中
 * @param confidence   {@code [0,1]} 中的置信度评分
 * @param payload      域名负载
 * @since 0.22.4
 */
public record RankedPrediction<P>(String predictionId, int rank, Num probability, Num confidence, P payload) {

    /**
     * 创建经过验证的排名预测
     */
    public RankedPrediction {
        Objects.requireNonNull(predictionId, "predictionId");
        if (predictionId.isBlank()) {
            throw new IllegalArgumentException("predictionId must not be blank");
        }
        if (rank <= 0) {
            throw new IllegalArgumentException("rank must be > 0");
        }
        Objects.requireNonNull(probability, "probability");
        Objects.requireNonNull(confidence, "confidence");
        validateUnitInterval("probability", probability);
        validateUnitInterval("confidence", confidence);
    }

    /**
     * 返回一份被替换了概率的副本。
     *
     * @param calibratedProbability 校准后的概率
     * @return 复制预测
     * @since 0.22.4
     */
    public RankedPrediction<P> withProbability(Num calibratedProbability) {
        return new RankedPrediction<>(predictionId, rank, calibratedProbability, confidence, payload);
    }

    private static void validateUnitInterval(String field, Num value) {
        if (Num.isNaNOrNull(value)) {
            throw new IllegalArgumentException(field + " must be finite and in [0.0, 1.0]");
        }
        Num zero = value.getNumFactory().zero();
        Num one = value.getNumFactory().one();
        if (value.isLessThan(zero) || value.isGreaterThan(one)) {
            throw new IllegalArgumentException(field + " must be in [0.0, 1.0]");
        }
    }
}
