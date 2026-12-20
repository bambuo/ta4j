/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/**
 * 用于实时交易系统的通用执行意图元数据。
 *
 * <p>
 * 这是故意保持简洁的，以便适配器能够映射其决策对象，而不会将特定于平台的细节泄露到 ta4j 核心中。
 * </p>
 *
 * @param intentId      唯一的意图标识符。
 * @param side          执行方
 * @param createdAt     创建时间戳（UTC）
 * @param correlationId 外部系统的可选关联 ID
 * @since 0.22.2
 */
public record ExecutionIntent(String intentId, ExecutionSide side, Instant createdAt,
        String correlationId) implements Serializable {

    @Serial
    private static final long serialVersionUID = 8030047863134194008L;

    public ExecutionIntent {
        if (intentId == null || intentId.isBlank()) {
            throw new IllegalArgumentException("intentId must be non-blank");
        }
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(createdAt, "createdAt");
        if (correlationId != null && correlationId.isBlank()) {
            throw new IllegalArgumentException("correlationId must be non-blank when provided");
        }
    }
}
