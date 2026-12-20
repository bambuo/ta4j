/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * 一次滚动前推执行的运行时统计数据。
 *
 * @param overallRuntime     总运行时间
 * @param minFoldRuntime     单折最短运行时间
 * @param maxFoldRuntime     单折最长运行时间
 * @param averageFoldRuntime 单折平均运行时间
 * @param medianFoldRuntime  中位数运行时间
 * @param foldRuntimes       每折运行时间详情
 * @since 0.22.4
 */
public record WalkForwardRuntimeReport(Duration overallRuntime, Duration minFoldRuntime, Duration maxFoldRuntime,
        Duration averageFoldRuntime, Duration medianFoldRuntime, List<FoldRuntime> foldRuntimes) {

    /**
     * 创建一份经过验证的运行时报告。
     */
    public WalkForwardRuntimeReport {
        Objects.requireNonNull(overallRuntime, "overallRuntime");
        Objects.requireNonNull(minFoldRuntime, "minFoldRuntime");
        Objects.requireNonNull(maxFoldRuntime, "maxFoldRuntime");
        Objects.requireNonNull(averageFoldRuntime, "averageFoldRuntime");
        Objects.requireNonNull(medianFoldRuntime, "medianFoldRuntime");
        validateNonNegative("overallRuntime", overallRuntime);
        validateNonNegative("minFoldRuntime", minFoldRuntime);
        validateNonNegative("maxFoldRuntime", maxFoldRuntime);
        validateNonNegative("averageFoldRuntime", averageFoldRuntime);
        validateNonNegative("medianFoldRuntime", medianFoldRuntime);
        foldRuntimes = foldRuntimes == null ? List.of() : List.copyOf(foldRuntimes);
    }

    /**
     * @return 空运行时间报告
     * @since 0.22.4
     */
    public static WalkForwardRuntimeReport empty() {
        return new WalkForwardRuntimeReport(Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ZERO,
                List.of());
    }

    /**
     * 每个快照运行时间细节。
     *
     * @param decisionIndex   针对快照处理过的决策索引
     * @param runtime         快照运行时间。
     * @param predictionCount 保留的排名预测数量
     * @since 0.22.4
     */
    public record SnapshotRuntime(int decisionIndex, Duration runtime, int predictionCount) {

        /**
         * 创建已验证的快照运行环境。
         */
        public SnapshotRuntime {
            Objects.requireNonNull(runtime, "runtime");
            if (decisionIndex < 0) {
                throw new IllegalArgumentException("decisionIndex must be >= 0");
            }
            validateNonNegative("runtime", runtime);
            if (predictionCount < 0) {
                throw new IllegalArgumentException("predictionCount must be >= 0");
            }
        }
    }

    /**
     * 每折运行时间详情。
     *
     * @param foldId                 折 ID。
     * @param runtime                单折运行时间
     * @param snapshotCount          该折中处理的决策快照数量
     * @param minSnapshotRuntime     该折内单个快照的最短处理时间
     * @param maxSnapshotRuntime     该折内单个快照的最长处理时间
     * @param averageSnapshotRuntime 该折内单个快照的平均处理时间
     * @param medianSnapshotRuntime  文件夹中的中位数快照运行时间
     * @param snapshotRuntimes       每个快照的运行时详细信息，按决策顺序排列
     * @since 0.22.4
     */
    public record FoldRuntime(String foldId, Duration runtime, int snapshotCount, Duration minSnapshotRuntime,
            Duration maxSnapshotRuntime, Duration averageSnapshotRuntime, Duration medianSnapshotRuntime,
            List<SnapshotRuntime> snapshotRuntimes) {

        /**
         * 创建单折运行时间记录，快照耗时明细为空。
         *
         * @since 0.22.4
         */
        public FoldRuntime(String foldId, Duration runtime, int snapshotCount) {
            this(foldId, runtime, snapshotCount, Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ZERO, List.of());
        }

        /**
         * 创建经过校验的单折运行时间记录。
         */
        public FoldRuntime {
            Objects.requireNonNull(foldId, "foldId");
            Objects.requireNonNull(runtime, "runtime");
            Objects.requireNonNull(minSnapshotRuntime, "minSnapshotRuntime");
            Objects.requireNonNull(maxSnapshotRuntime, "maxSnapshotRuntime");
            Objects.requireNonNull(averageSnapshotRuntime, "averageSnapshotRuntime");
            Objects.requireNonNull(medianSnapshotRuntime, "medianSnapshotRuntime");
            validateNonNegative("runtime", runtime);
            validateNonNegative("minSnapshotRuntime", minSnapshotRuntime);
            validateNonNegative("maxSnapshotRuntime", maxSnapshotRuntime);
            validateNonNegative("averageSnapshotRuntime", averageSnapshotRuntime);
            validateNonNegative("medianSnapshotRuntime", medianSnapshotRuntime);
            if (snapshotCount < 0) {
                throw new IllegalArgumentException("snapshotCount must be >= 0");
            }
            snapshotRuntimes = snapshotRuntimes == null ? List.of() : List.copyOf(snapshotRuntimes);
            if (!snapshotRuntimes.isEmpty() && snapshotRuntimes.size() != snapshotCount) {
                throw new IllegalArgumentException("snapshotRuntimes size must match snapshotCount");
            }
            if (minSnapshotRuntime.compareTo(maxSnapshotRuntime) > 0) {
                throw new IllegalArgumentException("minSnapshotRuntime must be <= maxSnapshotRuntime");
            }
            if (snapshotCount > 0) {
                validateWithinBounds("averageSnapshotRuntime", averageSnapshotRuntime, minSnapshotRuntime,
                        maxSnapshotRuntime);
                validateWithinBounds("medianSnapshotRuntime", medianSnapshotRuntime, minSnapshotRuntime,
                        maxSnapshotRuntime);
            }
        }
    }

    private static void validateNonNegative(String name, Duration duration) {
        if (duration.isNegative()) {
            throw new IllegalArgumentException(name + " must be >= 0");
        }
    }

    private static void validateWithinBounds(String name, Duration duration, Duration min, Duration max) {
        if (duration.compareTo(min) < 0 || duration.compareTo(max) > 0) {
            throw new IllegalArgumentException(name + " must stay within min/max snapshot runtime bounds");
        }
    }
}
