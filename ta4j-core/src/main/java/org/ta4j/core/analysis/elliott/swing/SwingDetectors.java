/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott.swing;

import java.util.Arrays;
import java.util.List;

/**
 * 适用于常见波段检测器配置的工厂辅助工具。
 *
 * <p>
 * 使用这些工厂可以快速连接波段检测功能，而无需手动实例化每个检测器或配置类。
 *
 * @since 0.22.2
 */
public final class SwingDetectors {

    private SwingDetectors() {
    }

    /**
     * 构建具有对称回顾/回顾功能的分形波动探测器。
     *
     * @param window 回顾/前瞻窗口
     * @return 分形波段检测器
     * @since 0.22.2
     */
    public static SwingDetector fractal(final int window) {
        return new FractalSwingDetector(window);
    }

    /**
     * 通过明确的时间窗口长度，构建分形波动检测器。
     *
     * @param lookbackLength    回溯窗口
     * @param lookforwardLength 展望窗口
     * @param allowedEqualBars  允许等值 K 线
     * @return 分形波段检测器
     * @since 0.22.2
     */
    public static SwingDetector fractal(final int lookbackLength, final int lookforwardLength,
            final int allowedEqualBars) {
        return new FractalSwingDetector(lookbackLength, lookforwardLength, allowedEqualBars);
    }

    /**
     * 构建自适应 ZigZag 波段检测器。
     *
     * @param config 自适应配置
     * @return 自适应 ZigZag 检测器
     * @since 0.22.2
     */
    public static SwingDetector adaptiveZigZag(final AdaptiveZigZagConfig config) {
        return new AdaptiveZigZagSwingDetector(config);
    }

    /**
     * 构建一个具有平衡默认设置的因果滚动斜率检测器。
     *
     * @param window 每个回归窗口中的 K 线。
     * @return 斜率变化检测器
     * @since 0.22.9
     */
    public static SwingDetector slopeChange(final int window) {
        return new SlopeChangeSwingDetector(window);
    }

    /**
     * 构建一种因果性滚动趋势波动检测器
     *
     * @param config 斜率变化配置
     * @return 斜率变化检测器
     * @since 0.22.9
     */
    public static SwingDetector slopeChange(final SlopeChangeConfig config) {
        return new SlopeChangeSwingDetector(config);
    }

    /**
     * 构建一个具有平衡默认设置的有限价格差异检测器。
     *
     * @return 显著性检测器
     * @since 0.23.1
     */
    public static SwingDetector prominence() {
        return new ProminenceSwingDetector();
    }

    /**
     * 构建一个有界的价格-突出度检测器。
     *
     * @param config 突出度配置
     * @return 显著性检测器
     * @since 0.23.1
     */
    public static SwingDetector prominence(final ProminenceSwingConfig config) {
        return new ProminenceSwingDetector(config);
    }

    /**
     * 构建一个具有给定策略的复合检测器。
     *
     * @param policy    综合政策
     * @param detectors 检测器组合使用
     * @return 复合波段检测器
     * @since 0.22.2
     */
    public static SwingDetector composite(final CompositeSwingDetector.Policy policy,
            final SwingDetector... detectors) {
        return new CompositeSwingDetector(policy, toList(detectors));
    }

    /**
     * 构建一个容忍性的多检测器共识。
     *
     * @param indexTolerance 枢轴集群内的最大 K 线距离
     * @param requiredVotes  检测器仲裁组
     * @param detectors      检测器组合使用
     * @return 可容忍的复合检测器
     * @since 0.22.9
     */
    public static SwingDetector consensus(final int indexTolerance, final int requiredVotes,
            final SwingDetector... detectors) {
        return new CompositeSwingDetector(toList(detectors), indexTolerance, requiredVotes);
    }

    private static List<SwingDetector> toList(final SwingDetector... detectors) {
        if (detectors == null || detectors.length == 0) {
            throw new IllegalArgumentException("detectors cannot be null or empty");
        }
        return List.copyOf(Arrays.asList(detectors));
    }
}
