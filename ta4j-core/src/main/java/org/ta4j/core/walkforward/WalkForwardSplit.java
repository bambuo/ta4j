/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import java.util.Objects;

/**
 * 描述滚动前推测试中的一折，明确指定训练和测试的索引边界。
 *
 * @param foldId      稳定折标识符
 * @param trainStart  训练起始索引（包含）
 * @param trainEnd    训练结束索引（包含）
 * @param testStart   测试开始索引（包含）
 * @param testEnd     测试结束索引（包括在内）
 * @param purgeBars   在测试边界之前被清除的 K 线
 * @param embargoBars 训练与测试边界之间的 K 线
 * @param holdout     此分割是否为仅保留持仓的情况。
 * @since 0.22.4
 */
public record WalkForwardSplit(String foldId, int trainStart, int trainEnd, int testStart, int testEnd, int purgeBars,
        int embargoBars, boolean holdout) {

    /**
     * 创建经过验证的滚动前推分割方式。
     */
    public WalkForwardSplit {
        Objects.requireNonNull(foldId, "foldId");
        if (foldId.isBlank()) {
            throw new IllegalArgumentException("foldId must not be blank");
        }
        if (trainStart < 0) {
            throw new IllegalArgumentException("trainStart must be >= 0");
        }
        if (trainEnd < trainStart) {
            throw new IllegalArgumentException("trainEnd must be >= trainStart");
        }
        if (testStart <= trainEnd) {
            throw new IllegalArgumentException("testStart must be > trainEnd");
        }
        if (testEnd < testStart) {
            throw new IllegalArgumentException("testEnd must be >= testStart");
        }
        if (purgeBars < 0) {
            throw new IllegalArgumentException("purgeBars must be >= 0");
        }
        if (embargoBars < 0) {
            throw new IllegalArgumentException("embargoBars must be >= 0");
        }
    }

    /**
     * @return 训练区间中的 K 线数量
     * @since 0.22.4
     */
    public int trainBarCount() {
        return trainEnd - trainStart + 1;
    }

    /**
     * @return 测试区间中的 K 线数量
     * @since 0.22.4
     */
    public int testBarCount() {
        return testEnd - testStart + 1;
    }
}
