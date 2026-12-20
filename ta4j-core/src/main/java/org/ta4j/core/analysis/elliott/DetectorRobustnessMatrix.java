/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import org.ta4j.core.BarSeries;
import org.ta4j.core.analysis.elliott.swing.SwingDetector;
import org.ta4j.core.analysis.elliott.swing.SwingDetectors;

/**
 * 在预注册的检测器矩阵上运行仅拓扑识别。
 *
 * @since 0.25.1
 */
final class DetectorRobustnessMatrix {

    private DetectorRobustnessMatrix() {
    }

    /**
     * 返回用于研究的廉价检测器配置。
     *
     * @return 以确定性顺序配置检测器。
     */
    static List<DetectorSpec> defaults() {
        // 必须与冻结的 CF-525
        // 协议已注册的检测矩阵保持一致（fractal-w3、fractal-w5、prominence-default、slope-change-w5）。
        return List.of(new DetectorSpec("fractal-w3", () -> SwingDetectors.fractal(3)),
                new DetectorSpec("fractal-w5", () -> SwingDetectors.fractal(5)),
                new DetectorSpec("prominence-default", SwingDetectors::prominence),
                new DetectorSpec("slope-change-w5", () -> SwingDetectors.slopeChange(5)));
    }

    /**
     * 根据探测器配置，评估仅一个拓扑结构的 MOTIVE_5 模式。
     *
     * @param series     源系列
     * @param fromIndex  首先评估 K 线
     * @param toIndex    最后一个评估的 K 线（包括在内）
     * @param partitions 锁定研究分区
     * @param detectors  检测器配置
     * @param observer   可选的观测 sink，或 {@code null}
     * @param replays    重放缓存中检测器的因果重放数据来源于
     * @return 确定性检测器矩阵报告
     */
    static StudyReport.RobustnessReport evaluate(final BarSeries series, final int fromIndex, final int toIndex,
            final StudyRunner.Partitions partitions, final List<DetectorSpec> detectors, final StudyObserver observer,
            final DetectorReplays replays) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(partitions, "partitions");
        Objects.requireNonNull(detectors, "detectors");
        final List<StudyReport.DetectorResult> results = new ArrayList<>(detectors.size());
        for (final DetectorSpec detector : detectors) {
            final StudyReport.ModeReport mode = StudyRunner
                    .evaluateTopologyMode(series, fromIndex, toIndex, partitions, detector.factory(),
                            TopologyGrammar.MOTIVE_5, "topology-only", observer, StudyObserver.Scope.real("robustness",
                                    "topology-only", TopologyGrammar.MOTIVE_5.name(), List.of(), detector.name()),
                            replays);
            results.add(new StudyReport.DetectorResult(detector.name(), mode));
        }
        return new StudyReport.RobustnessReport(results);
    }

    /**
     * 名为不可变检测器的供应商，用于矩阵。
     *
     * @since 0.25.1
     */
    record DetectorSpec(String name, Supplier<SwingDetector> factory) {
        DetectorSpec {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("detector name must not be blank");
            }
            factory = Objects.requireNonNull(factory, "factory");
        }
    }
}
