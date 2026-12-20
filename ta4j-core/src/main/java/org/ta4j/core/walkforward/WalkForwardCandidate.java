/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import java.util.Objects;

/**
 * 用于滚动前推调整的候选配置/上下文。
 *
 * @param <C>     传递给预测提供程序的上下文类型
 * @param id      稳定候选者标识符
 * @param context 候选上下文
 * @since 0.22.4
 */
public record WalkForwardCandidate<C>(String id, C context) {

    /**
     * 创建经过验证的候选者
     */
    public WalkForwardCandidate {
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
    }
}
