/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import static org.ta4j.core.num.NaN.NaN;

import java.util.Collection;
import java.util.Objects;

import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 用于比较和分析艾略特波型场景的工具。
 *
 * <p>
 * 在您需要量化不同情景之间的差异、计算共享的无效等级，或在一组情景中推导出用于报告或策略逻辑的共识指标时，可以使用这个辅助工具。
 *
 * @since 0.22.0
 */
public final class ElliottScenarioComparator {

    private final NumFactory numFactory;

    /**
     * 使用指定的工厂方法创建比较器。
     *
     * @param numFactory 数值运算工厂
     * @since 0.22.0
     */
    public ElliottScenarioComparator(final NumFactory numFactory) {
        this.numFactory = Objects.requireNonNull(numFactory, "numFactory");
    }

    /**
     * 计算两种情景之间的 divergence 分数（0.0 - 1.0）。
     *
     * <p>
     * 更高的分数表示不同的解释更为多样化。评分考虑因素包括：
     * <ul>
     * <li>阶段差异（冲动型与修正型）</li>
     * <li>方向（看涨 vs 看跌）</li>
     * <li>结构类型。</li>
     * </ul>
     *
     * @param scenario1 第一种情景
     * @param scenario2 第二种情景
     * @return divergence 得分（0.0 = 相同，1.0 = 完全不同）
     * @since 0.22.0
     */
    public Num divergenceScore(final ElliottScenario scenario1, final ElliottScenario scenario2) {
        if (scenario1 == null || scenario2 == null) {
            return numFactory.one();
        }

        double score = 0.0;

        // 阶段 divergence（0.0 - 0.4）
        if (scenario1.currentPhase() != scenario2.currentPhase()) {
            score += 0.2;
            // 对于冲动型与修正型市场的不匹配，将额外施加惩罚
            if (scenario1.currentPhase().isImpulse() != scenario2.currentPhase().isImpulse()) {
                score += 0.2;
            }
        }

        // 方向发散（0.0 - 0.3） 只有当两种情景的方向都已知时，才比较方向
        if (scenario1.hasKnownDirection() && scenario2.hasKnownDirection()) {
            if (scenario1.isBullish() != scenario2.isBullish()) {
                score += 0.3;
            }
        } else {
            // 未知方向被视为部分背离
            score += 0.15;
        }

        // 类型差异（0.0 - 0.3）
        if (scenario1.type() != scenario2.type()) {
            score += 0.15;
            if (scenario1.type().isImpulse() != scenario2.type().isImpulse()) {
                score += 0.15;
            }
        }

        return numFactory.numOf(Math.min(1.0, score));
    }

    /**
     * 在具有一致方向的多种情况下，找到共同的无效价格。
     *
     * <p>
     * 对于看涨情景，返回最低（最保守的）无效值。 在熊市情景中，返回最高（最保守的）无效值。 如果情景具有相反的方向（看涨和看跌），则自无效水平以来的收益
     * NaN 无法进行比较。
     *
     * @param scenarios 一系列用于分析的情景。
     * @return 如果没有有效的无效值或方向混合，则使用 NaN 表示共同的无效价格
     * @since 0.22.0
     */
    public Num sharedInvalidation(final Collection<ElliottScenario> scenarios) {
        if (scenarios == null || scenarios.isEmpty()) {
            return NaN;
        }

        Num sharedInvalidation = null;
        Boolean sharedDirection = null; // true 表示看涨，false 表示看跌

        for (final ElliottScenario scenario : scenarios) {
            final Num invalidation = scenario.invalidationPrice();
            if (Num.isNaNOrNull(invalidation)) {
                continue;
            }

            // 跳过没有已知方向的场景
            if (!scenario.hasKnownDirection()) {
                continue;
            }

            final boolean bullish = scenario.isBullish();

            if (sharedDirection == null) {
                // 第一个有效的场景确定了方向
                sharedDirection = bullish;
                sharedInvalidation = invalidation;
            } else if (sharedDirection != bullish) {
                // 混合方向——无效价格无法比较
                return NaN;
            } else {
                // 同向——计算共同无效区间。对于看涨行情：采用较低的（更保守的止损点）；对于看跌行情：采用较高的（更保守的止损点）。
                if (bullish) {
                    sharedInvalidation = sharedInvalidation.min(invalidation);
                } else {
                    sharedInvalidation = sharedInvalidation.max(invalidation);
                }
            }
        }

        return sharedInvalidation != null ? sharedInvalidation : NaN;
    }

    /**
     * 确定高置信度情景之间的共识阶段。
     *
     * @param scenarios 场景集
     * @return 已达成共识的阶段，或如果没有共识则设为 NONE
     * @since 0.22.0
     */
    public ElliottPhase consensusPhase(final Collection<ElliottScenario> scenarios) {
        if (scenarios == null || scenarios.isEmpty()) {
            return ElliottPhase.NONE;
        }

        ElliottPhase consensus = null;

        for (final ElliottScenario scenario : scenarios) {
            if (!scenario.isHighConfidence()) {
                continue;
            }

            if (consensus == null) {
                consensus = scenario.currentPhase();
            } else if (consensus != scenario.currentPhase()) {
                return ElliottPhase.NONE; // 没有共识
            }
        }

        return consensus != null ? consensus : ElliottPhase.NONE;
    }

    /**
     * 计算所有情景中的平均置信度。
     *
     * @param scenarios 场景集
     * @return 平均置信度（0.0 - 1.0）
     * @since 0.22.0
     */
    public Num averageConfidence(final Collection<ElliottScenario> scenarios) {
        if (scenarios == null || scenarios.isEmpty()) {
            return numFactory.zero();
        }

        Num total = numFactory.zero();
        int count = 0;

        for (final ElliottScenario scenario : scenarios) {
            final Num confidence = scenario.confidenceScore();
            if (Num.isValid(confidence)) {
                total = total.plus(confidence);
                count++;
            }
        }

        return count > 0 ? total.dividedBy(numFactory.numOf(count)) : numFactory.zero();
    }

    /**
     * 检查所有高置信度情景在方向上是否一致。
     *
     * @param scenarios 场景集
     * @return 如果所有高置信度情景的方向一致，则输出 {@code true}。
     * @since 0.22.0
     */
    public boolean hasDirectionalConsensus(final Collection<ElliottScenario> scenarios) {
        if (scenarios == null || scenarios.isEmpty()) {
            return false;
        }

        Boolean consensus = null;

        for (final ElliottScenario scenario : scenarios) {
            if (!scenario.isHighConfidence()) {
                continue;
            }

            // 跳过没有已知方向的场景
            if (!scenario.hasKnownDirection()) {
                continue;
            }

            final boolean bullish = scenario.isBullish();

            if (consensus == null) {
                consensus = bullish;
            } else if (consensus != bullish) {
                return false;
            }
        }

        return consensus != null;
    }

    /**
     * 计算所有主要目标在各种情景下的范围（最小值、最大值）。
     *
     * <p>
     * 这返回了主要目标价格的范围，有助于了解潜在目标的范围。注意：这是全局最小值/最大值，而不是每个情景目标范围的交集。
     *
     * @param scenarios 场景集
     * @return 目标范围的数组，格式为[最小值, 最大值]，如果没有有效目标，则数组为空。
     * @since 0.22.0
     */
    public Num[] commonTargetRange(final Collection<ElliottScenario> scenarios) {
        if (scenarios == null || scenarios.isEmpty()) {
            return new Num[0];
        }

        Num minTarget = null;
        Num maxTarget = null;

        for (final ElliottScenario scenario : scenarios) {
            final Num target = scenario.primaryTarget();
            if (Num.isNaNOrNull(target)) {
                continue;
            }

            if (minTarget == null) {
                minTarget = target;
                maxTarget = target;
            } else {
                minTarget = minTarget.min(target);
                maxTarget = maxTarget.max(target);
            }
        }

        if (minTarget == null) {
            return new Num[0];
        }

        return new Num[] { minTarget, maxTarget };
    }

    /**
     * 生成易于理解的比较摘要
     *
     * @param scenario1 第一种情景
     * @param scenario2 第二种情景
     * @return 比较摘要字符串
     * @since 0.22.0
     */
    public String compareSummary(final ElliottScenario scenario1, final ElliottScenario scenario2) {
        if (scenario1 == null || scenario2 == null) {
            return "Cannot compare null scenarios";
        }

        final StringBuilder sb = new StringBuilder();
        sb.append("Scenario comparison:\n");

        sb.append("  ")
                .append(scenario1.id())
                .append(": ")
                .append(scenario1.currentPhase())
                .append(" (")
                .append(String.format("%.1f%%", scenario1.confidence().asPercentage()))
                .append(")\n");

        sb.append("  ")
                .append(scenario2.id())
                .append(": ")
                .append(scenario2.currentPhase())
                .append(" (")
                .append(String.format("%.1f%%", scenario2.confidence().asPercentage()))
                .append(")\n");

        final Num divergence = divergenceScore(scenario1, scenario2);
        sb.append("  Divergence: ").append(String.format("%.1f%%", divergence.doubleValue() * 100)).append("\n");

        if (scenario1.currentPhase() == scenario2.currentPhase()) {
            sb.append("  Phase: AGREE\n");
        } else {
            sb.append("  Phase: DIFFER\n");
        }

        if (scenario1.hasKnownDirection() && scenario2.hasKnownDirection()) {
            if (scenario1.isBullish() == scenario2.isBullish()) {
                sb.append("  Direction: AGREE (").append(scenario1.isBullish() ? "bullish" : "bearish").append(")\n");
            } else {
                sb.append("  Direction: DIFFER\n");
            }
        } else {
            sb.append("  Direction: UNKNOWN (one or both scenarios lack direction info)\n");
        }

        return sb.toString();
    }
}
