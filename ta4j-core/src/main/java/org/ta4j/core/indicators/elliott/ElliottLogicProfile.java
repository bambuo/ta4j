/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.Objects;

/**
 * 核心艾略特分析逻辑描述
 *
 * <p>
 * 这些配置文件将宏观研究的学习成果封装为可复用的核心运行设置，而不会在 {@code ta4j-core} 中硬编码与 BTC
 * 相关的锚点或真实值集。该配置文件调整了四个通用分析参数：
 * <ul>
 * <li>波段检测器和后处理灵敏度</li>
 * <li>支持度确认深度</li>
 * <li>启用的场景类型</li>
 * <li>在排名过程中使用的置信度模型风格</li>
 * </ul>
 *
 * <p>
 * 使用
 * {@link org.ta4j.core.indicators.elliott.ElliottWaveAnalysisRunner.Builder#logicProfile(ElliottLogicProfile)}
 * 来应用其中一个预设选项，同时仍然保留之后覆盖单个构建器设置的能力。
 *
 * @since 0.22.7
 */
public enum ElliottLogicProfile {

    /**
     * 经典艾略特约束条件，结合轻量级层次性波段检测器。
     */
    ORTHODOX_CLASSICAL("orthodox-classical", "Classical Elliott constraints", 2, 1, 1, PatternSet.all(), false, 0.70,
            25, 0, 0.74, false),

    /**
     * 更广泛的宏观转折点保留，采用更宽的层次结构检测器。
     */
    HIERARCHICAL_SWING("h1-hierarchical-swing", "Hierarchical swing extraction", 4, 1, 1, PatternSet.all(), false, 0.78,
            25, 0, 0.72, false),

    /**
     * 以脉冲为导向的图表，能够缩小修正区间，并采用模式感知的置信度模型。
     */
    BTC_RELAXED_IMPULSE("h2-pattern-aware-impulse", "Pattern-aware impulse emphasis", 4, 1, 1,
            PatternSet.of(ScenarioType.IMPULSE, ScenarioType.CORRECTIVE_ZIGZAG, ScenarioType.CORRECTIVE_FLAT), true,
            0.82, 35, 0, 0.70, false),

    /**
     * 具有更广泛模式覆盖的修正型图表。
     */
    BTC_RELAXED_CORRECTIVE("h3-pattern-aware-corrective", "Pattern-aware corrective breadth", 5, 1, 1, PatternSet.all(),
            true, 0.64, 35, 0, 0.68, false),

    /**
     * 在起始/结束条件与原始置信度同样重要的场景下，使用具有感知跨度的混合配置文件。
     */
    ANCHOR_FIRST_HYBRID("h4-span-aware-hybrid", "Span-aware hybrid scoring", 5, 2, 2, PatternSet.all(), true, 0.58, 40,
            0, 0.66, false),

    /**
     * 因果性、基于波动率标定的波段提取，适用于分钟级及其他日内 K 线。该工具使用自适应 ATR ZigZag，不采用基于历史百分比或价格后滤器的方法。
     *
     * @since 0.23.1
     */
    INTRADAY_LIVE("intraday-live", "Causal volatility-scaled intraday analysis", 2, 0, 0, PatternSet.all(), false, 1.0,
            25, 0, 0.70, true);

    private final String id;
    private final String title;
    private final int baseFractalWindow;
    private final int higherDegrees;
    private final int lowerDegrees;
    private final PatternSet patternSet;
    private final boolean patternAwareConfidence;
    private final double baseConfidenceWeight;
    private final int maxScenarios;
    private final int scenarioSwingWindow;
    private final double acceptanceThreshold;
    private final boolean volatilityScaledSwingProcessing;

    ElliottLogicProfile(final String id, final String title, final int baseFractalWindow, final int higherDegrees,
            final int lowerDegrees, final PatternSet patternSet, final boolean patternAwareConfidence,
            final double baseConfidenceWeight, final int maxScenarios, final int scenarioSwingWindow,
            final double acceptanceThreshold, final boolean volatilityScaledSwingProcessing) {
        this.id = Objects.requireNonNull(id, "id");
        this.title = Objects.requireNonNull(title, "title");
        this.baseFractalWindow = baseFractalWindow;
        this.higherDegrees = higherDegrees;
        this.lowerDegrees = lowerDegrees;
        this.patternSet = Objects.requireNonNull(patternSet, "patternSet");
        this.patternAwareConfidence = patternAwareConfidence;
        this.baseConfidenceWeight = baseConfidenceWeight;
        this.maxScenarios = maxScenarios;
        this.scenarioSwingWindow = scenarioSwingWindow;
        this.acceptanceThreshold = acceptanceThreshold;
        this.volatilityScaledSwingProcessing = volatilityScaledSwingProcessing;
    }

    /**
     * @return 在报告和演示中使用的稳定轮廓标识符
     * @since 0.22.7
     */
    public String id() {
        return id;
    }

    /**
     * @return 易于理解的图表标题
     * @since 0.22.7
     */
    public String title() {
        return title;
    }

    /**
     * @return 默认分层波段检测器使用的基分形窗口。
     * @since 0.22.7
     */
    public int baseFractalWindow() {
        return baseFractalWindow;
    }

    /**
     * @return 默认包含更高阶确认度的数量
     * @since 0.22.7
     */
    public int higherDegrees() {
        return higherDegrees;
    }

    /**
     * @return 默认包含一定数量的最低级别确认信号。
     * @since 0.22.7
     */
    public int lowerDegrees() {
        return lowerDegrees;
    }

    /**
     * @return 启用的场景族，用于该配置文件
     * @since 0.22.7
     */
    public PatternSet patternSet() {
        return patternSet;
    }

    /**
     * @return 当需要使用模式感知的置信度模型时，使用 {@code true}。
     * @since 0.22.7
     */
    public boolean patternAwareConfidence() {
        return patternAwareConfidence;
    }

    /**
     * @return 在交叉度排名中使用的默认基础信心权重
     * @since 0.22.7
     */
    public double baseConfidenceWeight() {
        return baseConfidenceWeight;
    }

    /**
     * @return 默认情况下，系统保留的排名最高的情景数量有限。
     * @since 0.22.7
     */
    public int maxScenarios() {
        return maxScenarios;
    }

    /**
     * @return 默认的波段窗口被转发到场景生成环节。
     * @since 0.22.7
     */
    public int scenarioSwingWindow() {
        return scenarioSwingWindow;
    }

    /**
     * @return 宏观轮廓研究中的默认锚定拟合接受阈值。
     * @since 0.22.7
     */
    public double acceptanceThreshold() {
        return acceptanceThreshold;
    }

    /**
     * 该指标会指示运行器是否应使用因果 ATR 缩放的波段提取，并跳过宏后处理阈值。
     *
     * @return 适用于实时波动率缩放波段处理的 {@code true}
     * @since 0.23.1
     */
    public boolean volatilityScaledSwingProcessing() {
        return volatilityScaledSwingProcessing;
    }
}
