/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.ta4j.core.num.Num;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

/**
 * 从“滚动前推”引擎运行中得到完整的输出包。
 *
 * @param <P>                    预测结果载荷类型
 * @param <O>                    实现的结果类型
 * @param config                 运行配置
 * @param splits                 折定义
 * @param snapshots              捕获预测快照
 * @param observationsByHorizon  按时间范围分组的观察结果
 * @param globalMetricsByHorizon 按时间范围分组的度量图，然后是度量名称
 * @param foldMetricsByHorizon   按时间范围、折 ID 和指标名称进行分组的指标映射
 * @param leakageAudit           泄漏审计痕迹
 * @param runtimeReport          运行摘要
 * @param manifest               可重复性声明
 * @param foldFailures           在运行过程中遇到的每折执行失败情况；健康的折痕在其他组件中仍然得到完整体现。
 * @since 0.22.4
 */
public record WalkForwardRunResult<P, O>(WalkForwardConfig config, List<WalkForwardSplit> splits,
        List<PredictionSnapshot<P>> snapshots, Map<Integer, List<WalkForwardObservation<P, O>>> observationsByHorizon,
        Map<Integer, Map<String, Num>> globalMetricsByHorizon,
        Map<Integer, Map<String, Map<String, Num>>> foldMetricsByHorizon, List<LeakageAudit> leakageAudit,
        WalkForwardRuntimeReport runtimeReport, WalkForwardExperimentManifest manifest,
        List<FoldFailure> foldFailures) {

    /**
     * 创建一个经过验证的运行结果，没有记录到失败次数。
     *
     * @param config                 运行配置
     * @param splits                 折定义
     * @param snapshots              捕获预测快照
     * @param observationsByHorizon  按时间范围分组的观察结果
     * @param globalMetricsByHorizon 按时间范围分组的度量图，然后是度量名称
     * @param foldMetricsByHorizon   按时间范围、折 ID 和指标名称进行分组的指标映射
     * @param leakageAudit           泄漏审计痕迹
     * @param runtimeReport          运行摘要
     * @param manifest               可重复性声明
     * @since 0.22.4
     */
    public WalkForwardRunResult(WalkForwardConfig config, List<WalkForwardSplit> splits,
            List<PredictionSnapshot<P>> snapshots,
            Map<Integer, List<WalkForwardObservation<P, O>>> observationsByHorizon,
            Map<Integer, Map<String, Num>> globalMetricsByHorizon,
            Map<Integer, Map<String, Map<String, Num>>> foldMetricsByHorizon, List<LeakageAudit> leakageAudit,
            WalkForwardRuntimeReport runtimeReport, WalkForwardExperimentManifest manifest) {
        this(config, splits, snapshots, observationsByHorizon, globalMetricsByHorizon, foldMetricsByHorizon,
                leakageAudit, runtimeReport, manifest, List.of());
    }

    /**
     * 创建经过验证的运行结果。
     */
    public WalkForwardRunResult {
        Objects.requireNonNull(config, "config");
        splits = splits == null ? List.of() : List.copyOf(splits);
        snapshots = snapshots == null ? List.of() : List.copyOf(snapshots);
        observationsByHorizon = observationsByHorizon == null ? Map.of() : Map.copyOf(observationsByHorizon);
        globalMetricsByHorizon = globalMetricsByHorizon == null ? Map.of() : Map.copyOf(globalMetricsByHorizon);
        foldMetricsByHorizon = foldMetricsByHorizon == null ? Map.of() : Map.copyOf(foldMetricsByHorizon);
        leakageAudit = leakageAudit == null ? List.of() : List.copyOf(leakageAudit);
        foldFailures = foldFailures == null ? List.of() : List.copyOf(foldFailures);
        Set<Integer> failureOrders = new HashSet<>();
        for (FoldFailure failure : foldFailures) {
            if (failure.foldOrder() >= splits.size()
                    || !splits.get(failure.foldOrder()).foldId().equals(failure.foldId())
                    || !failureOrders.add(failure.foldOrder())) {
                throw new IllegalArgumentException("foldFailure must identify a unique split by foldOrder and foldId");
            }
        }
        Objects.requireNonNull(runtimeReport, "runtimeReport");
        Objects.requireNonNull(manifest, "manifest");
    }

    /**
     * 获取单个时域的全局指标
     *
     * @param horizonBars 以 K 线数量表示的预测期
     * @return 指标映射
     * @since 0.22.4
     */
    public Map<String, Num> globalMetricsForHorizon(int horizonBars) {
        return globalMetricsByHorizon.getOrDefault(horizonBars, Map.of());
    }

    /**
     * 获取单个时域的折指标。
     *
     * @param horizonBars 以 K 线数量表示的预测期
     * @return 各折的指标映射
     * @since 0.22.4
     */
    public Map<String, Map<String, Num>> foldMetricsForHorizon(int horizonBars) {
        return foldMetricsByHorizon.getOrDefault(horizonBars, Map.of());
    }

    /**
     * @return 持有股份拆分，如存在
     * @since 0.22.4
     */
    public Optional<WalkForwardSplit> holdoutSplit() {
        return splits.stream().filter(WalkForwardSplit::holdout).findFirst();
    }

    /**
     * 审计记录，记录决策和评估窗口的边界，以便进行泄漏检查。
     *
     * @param foldId            折 ID。
     * @param decisionIndex     预测决策索引
     * @param visibleStartIndex 用于预测的可见序列的下限。
     * @param visibleEndIndex   用于预测的可见序列的上限。
     * @param labelStartIndex   实现标签窗口的起始索引
     * @param labelEndIndex     实现标签窗口的结束索引。
     * @param horizonBars       以 K 线数量表示的预测期
     * @param withinFoldBounds  标签窗口是否完全位于折测试范围内。
     * @param holdout           该快照是否属于持有期
     * @param note              诊断说明
     * @since 0.22.4
     */
    public record LeakageAudit(String foldId, int decisionIndex, int visibleStartIndex, int visibleEndIndex,
            int labelStartIndex, int labelEndIndex, int horizonBars, boolean withinFoldBounds, boolean holdout,
            String note) {
    }

    /**
     * 记录了一组执行失败的折，而其他独立的折则成功完成。失败的折被隔离：它们的缺失并不会影响同一结果中携带的健康折的快照、观察结果、指标或运行细节。
     *
     * @param foldId    折标识符
     * @param foldOrder 零基拆分订单，按迭代顺序执行
     * @param message   易于理解的错误描述。
     * @param cause     潜在的故障原因
     * @since 0.24.2
     */
    public record FoldFailure(String foldId, int foldOrder, String message, Throwable cause) {

        /**
         * 创建一个经过验证的失败记录。
         *
         * @since 0.24.2
         */
        @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "FoldFailure intentionally captures the original exception for fail-loud "
                + "walk-forward diagnostics; exceptions are never mutated after capture")
        public FoldFailure {
            Objects.requireNonNull(foldId, "foldId");
            if (foldOrder < 0) {
                throw new IllegalArgumentException("foldOrder must be >= 0");
            }
            Objects.requireNonNull(message, "message");
            Objects.requireNonNull(cause, "cause");
        }

        /**
         * 为诊断提供捕获的失败原因。
         *
         * @return 捕获的失败原因
         * @since 0.24.2
         */
        @Override
        @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "FoldFailure intentionally exposes the original exception for fail-loud "
                + "walk-forward diagnostics; exceptions are never mutated after capture")
        public Throwable cause() {
            return cause;
        }
    }

}
