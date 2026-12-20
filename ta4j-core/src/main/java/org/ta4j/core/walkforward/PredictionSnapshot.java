/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 在某一决策索引处进行预测捕捉。
 *
 * @param <P>            预测结果载荷类型
 * @param foldId         决策折 ID。
 * @param decisionIndex  根系列中的决策索引
 * @param topPredictions 为此次决策而捕获的排名预测
 * @param metadata       可选的元数据与审计标签
 * @since 0.22.4
 */
public record PredictionSnapshot<P>(String foldId, int decisionIndex, List<RankedPrediction<P>> topPredictions,
        Map<String, String> metadata) {

    /**
     * 创建已验证的预测快照
     */
    public PredictionSnapshot {
        Objects.requireNonNull(foldId, "foldId");
        if (foldId.isBlank()) {
            throw new IllegalArgumentException("foldId must not be blank");
        }
        if (decisionIndex < 0) {
            throw new IllegalArgumentException("decisionIndex must be >= 0");
        }
        topPredictions = topPredictions == null ? List.of() : List.copyOf(topPredictions);
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    /**
     * @return 用于分组观测数据的稳定快照键
     * @since 0.22.4
     */
    public String snapshotKey() {
        return foldId + "@" + decisionIndex;
    }
}
