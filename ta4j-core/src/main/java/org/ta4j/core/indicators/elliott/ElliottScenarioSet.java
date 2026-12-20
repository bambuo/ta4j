/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.ta4j.core.num.Num;

/**
 * 存储按排名排序的替代艾略特波情景的不可变容器。
 *
 * <p>
 * 这些场景按照置信度从高到低的顺序进行排列。{@link #base()} 方法返回最可信的解释（基本情况），而
 * {@link #alternatives()} 则提供所有其他有效的场景。
 *
 * <p>
 * 当您需要汇总或筛选多个解释结果、得出共识信号，或计算不同情景下的趋势偏差时，可以使用此容器。
 *
 * @since 0.22.0
 */
public final class ElliottScenarioSet {

    private final List<ElliottScenario> scenarios;
    private final int barIndex;

    private ElliottScenarioSet(final List<ElliottScenario> scenarios, final int barIndex) {
        this.scenarios = List.copyOf(scenarios);
        this.barIndex = barIndex;
    }

    /**
     * 创建空场景集
     *
     * @param barIndex 该集合所代表的 K 线索引
     * @return 空情景集
     * @since 0.22.0
     */
    public static ElliottScenarioSet empty(final int barIndex) {
        return new ElliottScenarioSet(List.of(), barIndex);
    }

    /**
     * 根据提供的情景，按置信度排序，创建一组情景。
     *
     * @param scenarios 情景列表（按置信度降序排列）
     * @param barIndex  该集合所代表的 K 线索引
     * @return 使用排序后的场景设置新场景
     * @since 0.22.0
     */
    public static ElliottScenarioSet of(final List<ElliottScenario> scenarios, final int barIndex) {
        Objects.requireNonNull(scenarios, "scenarios");
        if (scenarios.isEmpty()) {
            return empty(barIndex);
        }

        final List<ElliottScenario> sorted = scenarios.stream()
                .filter(Objects::nonNull)
                .sorted(byConfidenceDescending())
                .toList();

        return new ElliottScenarioSet(sorted, barIndex);
    }

    /**
     * @return 比较器根据置信度得分对场景进行排序，按降序排列。
     * @since 0.22.0
     */
    public static Comparator<ElliottScenario> byConfidenceDescending() {
        return (a, b) -> {
            final Num aScore = a.confidenceScore();
            final Num bScore = b.confidenceScore();
            final boolean aMissing = Num.isNaNOrNull(aScore);
            final boolean bMissing = Num.isNaNOrNull(bScore);
            // NaN 和缺失的分数排名最后，且彼此并列，这使得排序算法保持完全的顺序。
            if (aMissing || bMissing) {
                return Boolean.compare(aMissing, bMissing);
            }
            return bScore.compareTo(aScore);
        };
    }

    /**
     * @return 此情景所设定的 K 线索引
     * @since 0.22.0
     */
    public int barIndex() {
        return barIndex;
    }

    /**
     * 返回最可信的基础情景。
     *
     * @return 最可信的情景，如果不存在情景则返回空
     * @since 0.22.0
     */
    public Optional<ElliottScenario> base() {
        return scenarios.isEmpty() ? Optional.empty() : Optional.of(scenarios.get(0));
    }

    /**
     * @return 除了基础情况之外的所有情景，按置信度降序排列
     * @since 0.22.0
     */
    public List<ElliottScenario> alternatives() {
        if (scenarios.size() <= 1) {
            return List.of();
        }
        return scenarios.subList(1, scenarios.size());
    }

    /**
     * @return 包括基础情况在内的所有情景，按置信度降序排列
     * @since 0.22.0
     */
    public List<ElliottScenario> all() {
        return scenarios;
    }

    /**
     * @return 此集合中的情景数量
     * @since 0.22.0
     */
    public int size() {
        return scenarios.size();
    }

    /**
     * @return {@code true} 如果不存在情景
     * @since 0.22.0
     */
    public boolean isEmpty() {
        return scenarios.isEmpty();
    }

    /**
     * 将情景过滤为仅预测特定阶段的情景。
     *
     * @param phase 要过滤的阶段
     * @return 仅包含匹配场景的新场景集
     * @since 0.22.0
     */
    public ElliottScenarioSet byPhase(final ElliottPhase phase) {
        Objects.requireNonNull(phase, "phase");
        final List<ElliottScenario> filtered = scenarios.stream().filter(s -> s.currentPhase() == phase).toList();
        return new ElliottScenarioSet(filtered, barIndex);
    }

    /**
     * 筛选出符合特定模式类型的行情。
     *
     * @param type 用于过滤的场景类型
     * @return 仅包含匹配场景的新场景集
     * @since 0.22.0
     */
    public ElliottScenarioSet byType(final ScenarioType type) {
        Objects.requireNonNull(type, "type");
        final List<ElliottScenario> filtered = scenarios.stream().filter(s -> s.type() == type).toList();
        return new ElliottScenarioSet(filtered, barIndex);
    }

    /**
     * @return 置信度高的场景数量（>= 0.7）
     * @since 0.22.0
     */
    public int highConfidenceCount() {
        return (int) scenarios.stream().filter(ElliottScenario::isHighConfidence).count();
    }

    /**
     * @return 置信度较低的场景数量（{@code < 0.3}）。
     * @since 0.22.0
     */
    public int lowConfidenceCount() {
        return (int) scenarios.stream().filter(ElliottScenario::isLowConfidence).count();
    }

    /**
     * 确定所有高置信度场景中的共识阶段。
     *
     * @return 如果所有高置信度情景都匹配，则进入约定的阶段；否则为 {@link ElliottPhase#NONE}
     * @since 0.22.0
     */
    public ElliottPhase consensus() {
        final List<ElliottScenario> highConfidence = scenarios.stream()
                .filter(ElliottScenario::isHighConfidence)
                .toList();

        if (highConfidence.isEmpty()) {
            return ElliottPhase.NONE;
        }

        final ElliottPhase first = highConfidence.get(0).currentPhase();
        final boolean allMatch = highConfidence.stream().allMatch(s -> s.currentPhase() == first);

        return allMatch ? first : ElliottPhase.NONE;
    }

    /**
     * 计算所有情景下的整体趋势偏好。
     *
     * @return 趋势偏好快照
     * @since 0.22.2
     */
    public ElliottTrendBias trendBias() {
        return trendBias(ElliottTrendBias.DEFAULT_NEUTRAL_THRESHOLD);
    }

    /**
     * 使用自定义的中性阈值，计算所有情景下的整体方向偏好。
     *
     * @param neutralThreshold 绝对得分低于此值时，偏差为中性
     * @return 趋势偏好快照
     * @since 0.22.2
     */
    public ElliottTrendBias trendBias(final double neutralThreshold) {
        return ElliottTrendBias.fromScenarios(scenarios, neutralThreshold);
    }

    /**
     * 计算基础情况与次优情景之间的置信度差异。
     *
     * @return 置信度差异，如果少于 2 个情景，则显示为 0
     * @since 0.22.0
     */
    public double confidenceSpread() {
        if (scenarios.size() < 2) {
            return 0.0;
        }
        final Num baseCase = scenarios.get(0).confidenceScore();
        final Num secondary = scenarios.get(1).confidenceScore();
        if (Num.isNaNOrNull(baseCase) || Num.isNaNOrNull(secondary)) {
            return 0.0;
        }
        return baseCase.minus(secondary).abs().doubleValue();
    }

    /**
     * 检查是否存在强烈的共识（单一高置信度情景或较大的价差）。
     *
     * @return {@code true}：如果置信度差异超过 0.3，或者只有一种高置信度情景
     * @since 0.22.0
     */
    public boolean hasStrongConsensus() {
        final int highCount = highConfidenceCount();
        if (highCount == 0) {
            return false;
        }
        if (highCount == 1) {
            return true;
        }
        return confidenceSpread() >= 0.3;
    }

    /**
     * 返回因给定价格而无效的情景。
     *
     * <p>
     * 排除了没有已知方向的情景（这些情景无法被评估以判断其无效性）。
     *
     * @param price 需要测试的价格水平
     * @return 因此价格而被无效的情景列表。
     * @since 0.22.0
     */
    public List<ElliottScenario> invalidatedBy(final Num price) {
        if (Num.isNaNOrNull(price)) {
            return List.of();
        }
        return scenarios.stream()
                .filter(ElliottScenario::hasKnownDirection)
                .filter(s -> s.isInvalidatedBy(price))
                .toList();
    }

    /**
     * 返回在给定价格下仍然有效的情景。
     *
     * <p>
     * 没有已知方向的情景被保留下来（这些情景无法被评估以判断其无效性，因此被保守地保留）。
     *
     * @param price 需要测试的价格水平
     * @return 仅包含有效场景的新场景设置
     * @since 0.22.0
     */
    public ElliottScenarioSet validAt(final Num price) {
        if (Num.isNaNOrNull(price)) {
            return this;
        }
        final List<ElliottScenario> valid = scenarios.stream()
                .filter(s -> !s.hasKnownDirection() || !s.isInvalidatedBy(price))
                .toList();
        return new ElliottScenarioSet(valid, barIndex);
    }

    /**
     * 返回一个描述场景分布的摘要字符串。
     *
     * @return 人类可读的摘要
     * @since 0.22.0
     */
    public String summary() {
        if (isEmpty()) {
            return "No scenarios";
        }

        final StringBuilder sb = new StringBuilder();
        sb.append(scenarios.size()).append(" scenario(s): ");

        final Optional<ElliottScenario> baseCaseOpt = base();
        if (baseCaseOpt.isPresent()) {
            final ElliottScenario bc = baseCaseOpt.get();
            sb.append("Base case=")
                    .append(bc.currentPhase())
                    .append(" (")
                    .append(String.format("%.1f%%", bc.confidence().asPercentage()))
                    .append(")");
        }

        if (scenarios.size() > 1) {
            sb.append(", ").append(scenarios.size() - 1).append(" alternative(s)");
        }

        final ElliottPhase consensusPhase = consensus();
        if (consensusPhase != ElliottPhase.NONE) {
            sb.append(", consensus=").append(consensusPhase);
        }

        return sb.toString();
    }
}
