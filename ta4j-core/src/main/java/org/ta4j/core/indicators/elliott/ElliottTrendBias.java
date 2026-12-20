/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.List;
import java.util.Objects;

import org.ta4j.core.num.Num;

/**
 * 捕捉了艾略特波浪情景中的整体趋势偏好。
 *
 * <p>
 * 在需要单独列出看涨、看跌或中性情景结果时，可以使用此记录，例如用于筛选交易或编写报告。它由
 * {@link ElliottScenarioSet#trendBias()} 和 {@link ElliottTrendBiasIndicator}
 * 生成。
 *
 * @param direction     方向性偏差分类
 * @param score         符号偏差评分（-1.0 至 1.0）。正值表示看涨占优，负值表示看跌占优，接近零的值表示中立。
 * @param bullishWeight 牛市情景下的信心权重总和
 * @param bearishWeight 熊市情景的信心权重总和
 * @param bullishCount  对趋势有正面影响的看涨情景数量
 * @param bearishCount  对趋势有负面影响的看跌情景数量
 * @param unknownCount  无已知方向的情景数量
 * @param consensus     {@code true} 当高置信度场景在方向上一致时
 * @since 0.22.2
 */
public record ElliottTrendBias(Direction direction, double score, double bullishWeight, double bearishWeight,
        int bullishCount, int bearishCount, int unknownCount, boolean consensus) {

    /** 将偏差视为中立的默认阈值。 */
    public static final double DEFAULT_NEUTRAL_THRESHOLD = 0.15;

    public ElliottTrendBias {
        Objects.requireNonNull(direction, "direction");
    }

    /**
     * @return 当偏差为看涨时，{@code true}
     * @since 0.22.2
     */
    public boolean isBullish() {
        return direction == Direction.BULLISH;
    }

    /**
     * @return {@code true} 表示方向偏向看跌
     * @since 0.22.2
     */
    public boolean isBearish() {
        return direction == Direction.BEARISH;
    }

    /**
     * @return {@code true} 当偏差为中性时
     * @since 0.22.2
     */
    public boolean isNeutral() {
        return direction == Direction.NEUTRAL;
    }

    /**
     * @return 当无法计算方向偏差时，{@code true} 表示
     * @since 0.22.2
     */
    public boolean isUnknown() {
        return direction == Direction.UNKNOWN;
    }

    /**
     * @return 偏差的绝对强度（0.0-1.0），或 NaN 在未知情况下
     * @since 0.22.2
     */
    public double strength() {
        if (Double.isNaN(score)) {
            return Double.NaN;
        }
        return Math.abs(score);
    }

    /**
     * @return 已考虑的情景总数
     * @since 0.22.2
     */
    public int totalScenarios() {
        return bullishCount + bearishCount + unknownCount;
    }

    /**
     * @return 具有已知方向的场景数量
     * @since 0.22.2
     */
    public int knownDirectionCount() {
        return bullishCount + bearishCount;
    }

    /**
     * 使用默认的中性阈值，从给定的情景中创建一个 {@link ElliottTrendBias}。
     *
     * @param scenarios 需要评估的场景
     * @return 计算出的趋势偏差
     * @since 0.22.2
     */
    public static ElliottTrendBias fromScenarios(final List<ElliottScenario> scenarios) {
        return fromScenarios(scenarios, DEFAULT_NEUTRAL_THRESHOLD);
    }

    /**
     * 从给定的场景中创建一个 {@link ElliottTrendBias}。
     *
     * @param scenarios        需要评估的场景
     * @param neutralThreshold 绝对得分低于此值时，偏差为中性
     * @return 计算出的趋势偏差
     * @since 0.22.2
     */
    public static ElliottTrendBias fromScenarios(final List<ElliottScenario> scenarios, final double neutralThreshold) {
        Objects.requireNonNull(scenarios, "scenarios");
        if (scenarios.isEmpty()) {
            return unknown();
        }

        double bullishWeight = 0.0;
        double bearishWeight = 0.0;
        int bullishCount = 0;
        int bearishCount = 0;
        int unknownCount = 0;

        Boolean consensusDirection = null;
        boolean consensusBroken = false;

        for (ElliottScenario scenario : scenarios) {
            if (scenario == null) {
                unknownCount++;
                continue;
            }

            if (scenario.isHighConfidence() && scenario.hasKnownDirection() && !consensusBroken) {
                boolean bullish = scenario.isBullish();
                if (consensusDirection == null) {
                    consensusDirection = bullish;
                } else if (consensusDirection != bullish) {
                    consensusBroken = true;
                    consensusDirection = null;
                }
            }

            if (!scenario.hasKnownDirection()) {
                unknownCount++;
                continue;
            }

            Num confidence = scenario.confidenceScore();
            if (!Num.isValid(confidence)) {
                unknownCount++;
                continue;
            }

            double weight = confidence.doubleValue();
            if (Double.isNaN(weight) || Double.isInfinite(weight)) {
                unknownCount++;
                continue;
            }

            if (scenario.isBullish()) {
                bullishWeight += weight;
                bullishCount++;
            } else {
                bearishWeight += weight;
                bearishCount++;
            }
        }

        double totalWeight = bullishWeight + bearishWeight;
        if (totalWeight <= 0.0) {
            return unknown();
        }

        double score = (bullishWeight - bearishWeight) / totalWeight;
        Direction direction;
        if (Double.isNaN(score) || Double.isInfinite(score)) {
            direction = Direction.UNKNOWN;
        } else if (Math.abs(score) < neutralThreshold) {
            direction = Direction.NEUTRAL;
        } else if (score > 0.0) {
            direction = Direction.BULLISH;
        } else {
            direction = Direction.BEARISH;
        }

        boolean consensus = consensusDirection != null && !consensusBroken;
        return new ElliottTrendBias(direction, score, bullishWeight, bearishWeight, bullishCount, bearishCount,
                unknownCount, consensus);
    }

    /**
     * @return 一个代表未知方向的偏差实例
     * @since 0.22.2
     */
    public static ElliottTrendBias unknown() {
        return new ElliottTrendBias(Direction.UNKNOWN, Double.NaN, 0.0, 0.0, 0, 0, 0, false);
    }

    /**
     * 方向偏差分类。
     *
     * @since 0.22.2
     */
    public enum Direction {
        BULLISH, BEARISH, NEUTRAL, UNKNOWN
    }
}
