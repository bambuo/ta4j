/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.ta4j.core.num.Num;

/**
 * 从滚动前推中得到的候选者排名结果。
 *
 * @param <C>                候选上下文类型
 * @param entries            排名顺序（从最好到最差）
 * @param evaluatedCount     成功评估的总候选者数量。
 * @param keptCount          排名输出中保留的条目数量
 * @param primaryHorizonBars 用于排名的优化范围
 * @param failedCount        在全部或任何一次评估中，未能通过评估的候选项数量，这些候选项被排除在排名之外
 * @since 0.22.4
 */
public record WalkForwardLeaderboard<C>(List<Entry<C>> entries, int evaluatedCount, int keptCount,
        int primaryHorizonBars, int failedCount) {

    /**
     * 创建一个无失败候选项的有效排行榜。
     *
     * @param entries            排名条目
     * @param evaluatedCount     已评估的候选总数
     * @param keptCount          排名输出中保留的条目数量
     * @param primaryHorizonBars 用于排名的优化范围
     * @since 0.22.4
     */
    public WalkForwardLeaderboard(List<Entry<C>> entries, int evaluatedCount, int keptCount, int primaryHorizonBars) {
        this(entries, evaluatedCount, keptCount, primaryHorizonBars, 0);
    }

    /**
     * 创建已验证的排行榜。
     */
    public WalkForwardLeaderboard {
        entries = entries == null ? List.of() : List.copyOf(entries);
        if (evaluatedCount < 0) {
            throw new IllegalArgumentException("evaluatedCount must be >= 0");
        }
        if (keptCount < 0) {
            throw new IllegalArgumentException("keptCount must be >= 0");
        }
        if (failedCount < 0) {
            throw new IllegalArgumentException("failedCount must be >= 0");
        }
        if (primaryHorizonBars <= 0) {
            throw new IllegalArgumentException("primaryHorizonBars must be > 0");
        }
    }

    /**
     * 排名榜位条目。
     *
     * @param <C>                  候选上下文类型
     * @param candidate            候选项描述符
     * @param objectiveScore       目标得分输出
     * @param globalMetrics        用于评分的主要前景全球指标
     * @param calibrationSelection 校准选择摘要。
     * @param runResult            完整运行结果
     * @since 0.22.4
     */
    public record Entry<C>(WalkForwardCandidate<C> candidate, WalkForwardObjective.Score objectiveScore,
            Map<String, Num> globalMetrics, WalkForwardTuner.CalibrationSelection calibrationSelection,
            WalkForwardRunResult<?, ?> runResult) {

        /**
         * 创建一个已验证的排行榜条目。
         */
        public Entry {
            Objects.requireNonNull(candidate, "candidate");
            Objects.requireNonNull(objectiveScore, "objectiveScore");
            globalMetrics = globalMetrics == null ? Map.of() : Map.copyOf(globalMetrics);
            Objects.requireNonNull(calibrationSelection, "calibrationSelection");
            Objects.requireNonNull(runResult, "runResult");
        }
    }
}
