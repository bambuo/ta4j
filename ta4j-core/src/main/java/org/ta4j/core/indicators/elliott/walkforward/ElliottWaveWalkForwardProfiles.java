/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott.walkforward;

import java.util.List;
import java.util.Map;

import org.ta4j.core.indicators.elliott.ElliottDegree;
import org.ta4j.core.indicators.elliott.ElliottWaveAnalysisRunner;
import org.ta4j.core.analysis.elliott.swing.SwingDetectors;
import org.ta4j.core.walkforward.WalkForwardConfig;

/**
 * 用于艾略特分析的基线滚动前推剖面。
 *
 * @since 0.22.4
 */
public final class ElliottWaveWalkForwardProfiles {

    /**
     * 从交叉数据集的滚动前推调优中选取基线 EW 等级。
     */
    public static final ElliottDegree BASELINE_DEGREE = ElliottDegree.MINUTE;

    /**
     * 从跨数据集的滚动前推调优中选取了基线分割几何结构和地平线策略。
     */
    public static final WalkForwardConfig BASELINE_CONFIG = new WalkForwardConfig(252, 200, 65, 5, 5, 320, 60,
            List.of(30, 150), 3, List.of(1, 5), 42L);

    private static final int BASELINE_HIGHER_DEGREES = 2;
    private static final int BASELINE_LOWER_DEGREES = 2;
    private static final int BASELINE_MAX_SCENARIOS = 25;
    private static final double BASELINE_MIN_CONFIDENCE = 0.0;
    private static final int BASELINE_SCENARIO_SWING_WINDOW = 0;
    private static final int BASELINE_FRACTAL_WINDOW = 2;
    private static final int BASELINE_MAX_PREDICTIONS = 5;
    private static final String BASELINE_PROFILE_ID = "baseline-minute-f2-h2l2-max25-sw0";

    private ElliottWaveWalkForwardProfiles() {
    }

    /**
     * 创建经过调整的 EW 基线滚动前推上下文。
     *
     * <p>
     * 这个基准值是为跨运行比较而设定的，采用了 EW 滚动前推校准研究中所确定的调整程度/检测器/滚动策略。
     *
     * @return 调整过的基线环境
     * @since 0.22.4
     */
    public static ElliottWaveWalkForwardContext baseline() {
        return baseline(BASELINE_DEGREE);
    }

    /**
     * 创建用于调优运行的基线 EW 滚动前推上下文。
     *
     * @param degree 跑者的基础艾略特级数
     * @return 基础背景
     * @since 0.22.4
     */
    public static ElliottWaveWalkForwardContext baseline(ElliottDegree degree) {
        ElliottWaveAnalysisRunner runner = ElliottWaveAnalysisRunner.builder()
                .degree(degree)
                .higherDegrees(BASELINE_HIGHER_DEGREES)
                .lowerDegrees(BASELINE_LOWER_DEGREES)
                .maxScenarios(BASELINE_MAX_SCENARIOS)
                .minConfidence(BASELINE_MIN_CONFIDENCE)
                .scenarioSwingWindow(BASELINE_SCENARIO_SWING_WINDOW)
                .swingDetector(SwingDetectors.fractal(BASELINE_FRACTAL_WINDOW))
                .swingFilter(swings -> swings == null ? List.of() : List.copyOf(swings))
                .build();
        return new ElliottWaveWalkForwardContext(runner, null, BASELINE_MAX_PREDICTIONS,
                Map.of("profile", BASELINE_PROFILE_ID, "degree", degree.name()));
    }

    /**
     * 返回调整后的基线分割几何形状和视野策略。
     *
     * <p>
     * 将此配置作为 EW 滚动前推比较的锁定基准。
     *
     * @return 调整过的基线滚动前推配置
     * @since 0.22.4
     */
    public static WalkForwardConfig baselineConfig() {
        return BASELINE_CONFIG;
    }
}
