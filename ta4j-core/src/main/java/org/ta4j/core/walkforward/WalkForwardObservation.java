/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import java.util.Objects;

/**
 * 为某个时间范围将预测结果与观测结果相结合。
 *
 * @param <P>             预测结果载荷类型
 * @param <O>             实现的结果类型
 * @param snapshot        预测快照元数据
 * @param prediction      在此阶段评估的排名预测
 * @param realizedOutcome 预测的已实现结果
 * @param horizonBars     用于标记的视野
 * @since 0.22.4
 */
public record WalkForwardObservation<P, O>(PredictionSnapshot<P> snapshot, RankedPrediction<P> prediction,
        O realizedOutcome, int horizonBars) {

    /**
     * 创建已验证的观测值。
     */
    public WalkForwardObservation {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(prediction, "prediction");
        if (horizonBars <= 0) {
            throw new IllegalArgumentException("horizonBars must be > 0");
        }
    }

    /**
     * @return 来自原始快照的折 ID
     * @since 0.22.4
     */
    public String foldId() {
        return snapshot.foldId();
    }
}
