/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.List;
import java.util.Objects;

import org.ta4j.core.num.Num;

/**
 * 表示单个艾略特波的解析结果，以及相关的置信度指标和预测。
 *
 * <p>
 * 该情景描述了当前价格走势可能的波数分布，包括：
 * <ul>
 * <li>当前阶段（我们认为我们处于哪个波段）</li>
 * <li>这种解释的信心评分</li>
 * <li>无效水平（能够推翻此计数的价格）</li>
 * <li>基于斐波那契的时间点</li>
 * </ul>
 *
 * <p>
 * 在您需要推理或比较各个情景解释时，可以使用此记录。这些情景由 {@link ElliottScenarioGenerator} 生成，并归类于
 * {@link ElliottScenarioSet} 中。
 *
 * @param id                独特情景标识符
 * @param currentPhase      该情景为当前价格走势分配的阶段
 * @param swings            支持这种解释的交易序列
 * @param confidence        该情景的置信度指标
 * @param degree            此波動結構的時間框架程度
 * @param invalidationPrice 会使此计数无效的价格水平
 * @param primaryTarget     主要的斐波那契投影目标
 * @param fibonacciTargets  所有基于斐波那契的价格目标列表
 * @param type              模式类型分类
 * @param startIndex        这一波结构开始的 K 线索引
 * @param bullishDirection  明确的方向标志：{@code true} 表示看涨，{@code false}
 *                          表示看跌，如果方向未知则使用 {@code null}。
 * @since 0.22.0
 */
public record ElliottScenario(String id, ElliottPhase currentPhase, List<ElliottSwing> swings,
        ElliottConfidence confidence, ElliottDegree degree, Num invalidationPrice, Num primaryTarget,
        List<Num> fibonacciTargets, ScenarioType type, int startIndex, Boolean bullishDirection) {

    public ElliottScenario {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(currentPhase, "currentPhase");
        Objects.requireNonNull(confidence, "confidence");
        Objects.requireNonNull(degree, "degree");
        Objects.requireNonNull(type, "type");
        swings = swings == null ? List.of() : List.copyOf(swings);
        fibonacciTargets = fibonacciTargets == null ? List.of() : List.copyOf(fibonacciTargets);
        // 当存在波动时，从波动中提取 bullishDirection（波动是数据的来源）
        // 仅在使用明确的方向时，在空仓期间才使用该方向
        if (!swings.isEmpty()) {
            bullishDirection = swings.get(0).isRising();
        }
    }

    public List<ElliottSwing> swings() {
        return List.copyOf(swings);
    }

    public List<Num> fibonacciTargets() {
        return List.copyOf(fibonacciTargets);
    }

    /**
     * @return {@code true} 如果此场景具有高置信度
     * @since 0.22.0
     */
    public boolean isHighConfidence() {
        return confidence.isHighConfidence();
    }

    /**
     * @return {@code true} 如果此场景的置信度较低
     * @since 0.22.0
     */
    public boolean isLowConfidence() {
        return confidence.isLowConfidence();
    }

    /**
     * @return 整体置信度得分（0.0 - 1.0）
     * @since 0.22.0
     */
    public Num confidenceScore() {
        return confidence.overall();
    }

    /**
     * 检查此情景是否代表看涨结构（牛市中的上升突破或修正走势）。
     *
     * @return 如果这种情况是看涨的，则使用 {@code true}
     * @throws IllegalStateException 如果无法确定方向（没有波动，也没有明确的方向设定）
     * @since 0.22.0
     */
    public boolean isBullish() {
        if (bullishDirection == null) {
            throw new IllegalStateException(
                    "Cannot determine direction: scenario '" + id + "' has no swings and no explicit direction set");
        }
        return bullishDirection;
    }

    /**
     * 检查此情景是否代表熊市结构。
     *
     * @return {@code true} 表示此情景看跌
     * @throws IllegalStateException 如果无法确定方向（没有波动，也没有明确的方向设定）
     * @since 0.22.0
     */
    public boolean isBearish() {
        if (bullishDirection == null) {
            throw new IllegalStateException(
                    "Cannot determine direction: scenario '" + id + "' has no swings and no explicit direction set");
        }
        return !bullishDirection;
    }

    /**
     * 检查该情景是否有已知的方向（看涨或看跌）。
     *
     * @return 如果已知方向（无论是从波动中得知还是明确设定），则输出 {@code true}。
     * @since 0.22.0
     */
    public boolean hasKnownDirection() {
        return bullishDirection != null;
    }

    /**
     * @return 在此情景中完成的波数
     * @since 0.22.0
     */
    public int waveCount() {
        return swings.size();
    }

    /**
     * 检查给定价格是否会使该情景无效。
     *
     * @param price 当前价格需要测试的点位
     * @return 如果价格突破无效区间，则触发 {@code true}
     * @throws IllegalStateException 如果无法确定方向（没有波动，也没有明确的方向设定）
     * @since 0.22.0
     */
    public boolean isInvalidatedBy(final Num price) {
        if (Num.isNaNOrNull(invalidationPrice) || Num.isNaNOrNull(price)) {
            return false;
        }
        if (bullishDirection == null) {
            throw new IllegalStateException(
                    "Cannot evaluate invalidation: scenario '" + id + "' has no swings and no explicit direction set. "
                            + "Set bullishDirection explicitly or provide swings to determine direction.");
        }
        // 对于看涨的情景，无效化水平低于该水平；对于看跌的情景，无效化水平高于该水平。
        if (bullishDirection) {
            return price.isLessThan(invalidationPrice);
        } else {
            return price.isGreaterThan(invalidationPrice);
        }
    }

    /**
     * @return {@code true} 如果此场景预期该结构完成（第 5 阶段或C 阶段）
     * @since 0.22.0
     */
    public boolean expectsCompletion() {
        return currentPhase == ElliottPhase.WAVE5 || currentPhase == ElliottPhase.CORRECTIVE_C;
    }

    /**
     * 创建用于构建情景的构建器
     *
     * @return 新情景构建器
     * @since 0.22.0
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * 用于创建 {@link ElliottScenario} 实例的构建器。
     *
     * @since 0.22.0
     */
    public static final class Builder {

        private String id;
        private ElliottPhase currentPhase = ElliottPhase.NONE;
        private List<ElliottSwing> swings = List.of();
        private ElliottConfidence confidence;
        private ElliottDegree degree = ElliottDegree.MINOR;
        private Num invalidationPrice;
        private Num primaryTarget;
        private List<Num> fibonacciTargets = List.of();
        private ScenarioType type = ScenarioType.UNKNOWN;
        private int startIndex;
        private Boolean bullishDirection;

        private Builder() {
        }

        public Builder id(final String id) {
            this.id = id;
            return this;
        }

        public Builder currentPhase(final ElliottPhase phase) {
            this.currentPhase = phase;
            return this;
        }

        public Builder swings(final List<ElliottSwing> swings) {
            this.swings = swings == null ? List.of() : List.copyOf(swings);
            return this;
        }

        public Builder confidence(final ElliottConfidence confidence) {
            this.confidence = confidence;
            return this;
        }

        public Builder degree(final ElliottDegree degree) {
            this.degree = degree;
            return this;
        }

        public Builder invalidationPrice(final Num price) {
            this.invalidationPrice = price;
            return this;
        }

        public Builder primaryTarget(final Num target) {
            this.primaryTarget = target;
            return this;
        }

        public Builder fibonacciTargets(final List<Num> targets) {
            this.fibonacciTargets = targets == null ? List.of() : List.copyOf(targets);
            return this;
        }

        public Builder type(final ScenarioType type) {
            this.type = type;
            return this;
        }

        public Builder startIndex(final int index) {
            this.startIndex = index;
            return this;
        }

        /**
         * 为这一情景设定明确的方向。
         *
         * <p>
         * 当方向已知但波动尚未形成时，请使用此选项。<strong>重要提示：</strong>
         * 如果存在波动，则方向将始终由这些波动决定（第一个波动决定方向），此明确设置将被忽略。此明确设置仅在波段列表为空时使用。
         *
         * @param bullish {@code true} 表示看涨，{@code false} 表示看跌，{@code null} 表示方向未知。
         * @return 当前构建器
         * @since 0.22.0
         */
        public Builder bullishDirection(final Boolean bullish) {
            this.bullishDirection = bullish;
            return this;
        }

        public ElliottScenario build() {
            return new ElliottScenario(id, currentPhase, swings, confidence, degree, invalidationPrice, primaryTarget,
                    fibonacciTargets, type, startIndex, bullishDirection);
        }
    }
}
