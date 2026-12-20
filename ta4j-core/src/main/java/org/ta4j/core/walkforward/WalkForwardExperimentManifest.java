/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * 用于可重复执行的滚动前推的稳定实验说明。
 *
 * @param datasetId   数据集标识符
 * @param candidateId 候选项标识符
 * @param configHash  确定性配置哈希
 * @param seed        确定性种子
 * @param metadata    可选的元数据值
 * @since 0.22.4
 */
public record WalkForwardExperimentManifest(String datasetId, String candidateId, String configHash, long seed,
        Map<String, String> metadata) {

    /**
     * 创建一个经过验证的实验清单。
     */
    public WalkForwardExperimentManifest {
        Objects.requireNonNull(datasetId, "datasetId");
        Objects.requireNonNull(candidateId, "candidateId");
        Objects.requireNonNull(configHash, "configHash");
        if (datasetId.isBlank()) {
            throw new IllegalArgumentException("datasetId must not be blank");
        }
        if (candidateId.isBlank()) {
            throw new IllegalArgumentException("candidateId must not be blank");
        }
        if (configHash.isBlank()) {
            throw new IllegalArgumentException("configHash must not be blank");
        }
        metadata = metadata == null || metadata.isEmpty() ? Map.of()
                : Collections.unmodifiableMap(new TreeMap<>(metadata));
    }

    public Map<String, String> metadata() {
        return Collections.unmodifiableMap(new TreeMap<>(metadata));
    }
}
