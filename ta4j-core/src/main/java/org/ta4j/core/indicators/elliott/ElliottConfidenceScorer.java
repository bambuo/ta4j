/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.List;
import java.util.Objects;

import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 计算艾略特波浪分析的信心得分。
 *
 * <p>
 * 评分器会评估多个因素，并计算出一个加权的综合置信度：
 * <ul>
 * <li>斐波那契接近度（35%）：波段比率与标准水平之间的接近程度</li>
 * <li>时间比例（20%）：波形持续时间是否遵循预期的关系</li>
 * <li>交替质量（15%）：第 2 波和第 4 波之间模式/深度的交替程度</li>
 * <li>通道遵守情况（15%）：价格是否处于预测的通道范围内</li>
 * <li>结构完整性（15%）：已确认的有多少预期波幅</li>
 * </ul>
 *
 * <p>
 * 当您需要直接控制因子权重或希望为 {@link ElliottScenarioGenerator} 或
 * {@link org.ta4j.core.indicators.elliott.confidence.ConfidenceModel}
 * 实现构建自定义信心配置文件时，请使用此评分器。
 *
 * @since 0.22.0
 */
public final class ElliottConfidenceScorer {

    /** 斐波那契接近因子的默认权重 */
    public static final double DEFAULT_FIBONACCI_WEIGHT = 0.35;

    /** 时间比例因子的默认权重。 */
    public static final double DEFAULT_TIME_WEIGHT = 0.20;

    /** 交替因素的默认权重。 */
    public static final double DEFAULT_ALTERNATION_WEIGHT = 0.15;

    /** 通道遵守因子的默认权重。 */
    public static final double DEFAULT_CHANNEL_WEIGHT = 0.15;

    /** 结构完整性因子的默认权重。 */
    public static final double DEFAULT_COMPLETENESS_WEIGHT = 0.15;

    private final double fibonacciWeight;
    private final double timeWeight;
    private final double alternationWeight;
    private final double channelWeight;
    private final double completenessWeight;
    private final NumFactory numFactory;

    /**
     * 使用默认权重创建一个评分器。
     *
     * @param numFactory 用于生成数值工厂
     * @since 0.22.0
     */
    public ElliottConfidenceScorer(final NumFactory numFactory) {
        this(numFactory, DEFAULT_FIBONACCI_WEIGHT, DEFAULT_TIME_WEIGHT, DEFAULT_ALTERNATION_WEIGHT,
                DEFAULT_CHANNEL_WEIGHT, DEFAULT_COMPLETENESS_WEIGHT);
    }

    /**
     * 使用自定义权重创建评分器
     *
     * @param numFactory         用于生成数值工厂
     * @param fibonacciWeight    斐波那契接近度的权重（0.0 - 1.0）
     * @param timeWeight         时间比例权重（0.0 - 1.0）
     * @param alternationWeight  交替质量权重（0.0 - 1.0）
     * @param channelWeight      通道遵守的权重（0.0 - 1.0）
     * @param completenessWeight 结构完整性的权重（0.0 - 1.0）
     * @since 0.22.0
     */
    public ElliottConfidenceScorer(final NumFactory numFactory, final double fibonacciWeight, final double timeWeight,
            final double alternationWeight, final double channelWeight, final double completenessWeight) {
        this.numFactory = Objects.requireNonNull(numFactory, "numFactory");
        this.fibonacciWeight = fibonacciWeight;
        this.timeWeight = timeWeight;
        this.alternationWeight = alternationWeight;
        this.channelWeight = channelWeight;
        this.completenessWeight = completenessWeight;
    }

    /**
     * 根据波浪的波动和当前阶段，为波浪结构打分。
     *
     * @param swings  要评估的波段序列
     * @param phase   当前波浪阶段
     * @param channel 可选的依从性评分通道（可能为空）
     * @return 结构的置信度指标
     * @since 0.22.0
     */
    public ElliottConfidence score(final List<ElliottSwing> swings, final ElliottPhase phase,
            final ElliottChannel channel) {
        if (swings == null || swings.isEmpty() || phase == ElliottPhase.NONE) {
            return ElliottConfidence.zero(numFactory);
        }

        final Num fibScore = scoreFibonacci(swings, phase);
        final Num timeScore = scoreTimeProportions(swings, phase);
        final Num altScore = scoreAlternation(swings, phase);
        final Num chanScore = scoreChannel(swings, channel);
        final Num compScore = scoreCompleteness(swings, phase);

        final Num overall = fibScore.multipliedBy(numFactory.numOf(fibonacciWeight))
                .plus(timeScore.multipliedBy(numFactory.numOf(timeWeight)))
                .plus(altScore.multipliedBy(numFactory.numOf(alternationWeight)))
                .plus(chanScore.multipliedBy(numFactory.numOf(channelWeight)))
                .plus(compScore.multipliedBy(numFactory.numOf(completenessWeight)));

        final String reason = determinePrimaryReason(fibScore, timeScore, altScore, chanScore, compScore);

        return new ElliottConfidence(overall, fibScore, timeScore, altScore, chanScore, compScore, reason);
    }

    /**
     * 分数符合斐波那契比例（0.0 - 1.0）
     *
     * <p>
     * 当前实现方法会评估用于冲动波（5 波模式）的斐波那契比率。对于修正波（3 波模式），可能适用不同的斐波那契比率规则。
     *
     * @param swings 波段序列
     * @param phase  当前阶段
     * @return 斐波那契接近度评分
     * @since 0.22.0
     */
    public Num scoreFibonacci(final List<ElliottSwing> swings, final ElliottPhase phase) {
        if (swings == null || swings.size() < 2) {
            return numFactory.zero();
        }

        // 当前的斐波那契比例规则特定于脉冲波。
        if (phase != null && !phase.isImpulse()) {
            return numFactory.zero(); // 对于非脉冲模式，返回零
        }

        Num totalScore = numFactory.zero();
        int count = 0;

        // 分数波 2 回弹比例（理想值为 0.382 - 0.786）
        if (swings.size() >= 2) {
            final Num ratio = calculateRatio(swings.get(1), swings.get(0));
            totalScore = totalScore
                    .plus(scoreRetracementRatio(ratio, numFactory.numOf(0.382), numFactory.numOf(0.786)));
            count++;
        }

        // 得分波 3 扩展（理想值为 1.0 - 2.618，优先选择 1.618）
        if (swings.size() >= 3) {
            final Num ratio = calculateRatio(swings.get(2), swings.get(0));
            totalScore = totalScore.plus(
                    scoreExtensionRatio(ratio, numFactory.one(), numFactory.numOf(2.618), numFactory.numOf(1.618)));
            count++;
        }

        // 第 4 浪反弹比例（理想值：0.236 - 0.786）
        if (swings.size() >= 4) {
            final Num ratio = calculateRatio(swings.get(3), swings.get(2));
            totalScore = totalScore
                    .plus(scoreRetracementRatio(ratio, numFactory.numOf(0.236), numFactory.numOf(0.786)));
            count++;
        }

        // 得分波 5 投影（0.618 - 1.618 理想值）
        if (swings.size() >= 5) {
            final Num ratio = calculateRatio(swings.get(4), swings.get(0));
            totalScore = totalScore.plus(
                    scoreExtensionRatio(ratio, numFactory.numOf(0.618), numFactory.numOf(1.618), numFactory.one()));
            count++;
        }

        return count > 0 ? totalScore.dividedBy(numFactory.numOf(count)) : numFactory.zero();
    }

    /**
     * 时间比例一致性评分（0.0 - 1.0）。
     *
     * <p>
     * 第三波通常应该是时间最长的，而第一波和第五波往往具有相似的持续时间。
     *
     * <p>
     * 当前实现方式会评估冲动波（5 波模式）的时间比例。对于修正波（3 波模式），可能适用不同的时间比例规则。
     *
     * @param swings 波段序列
     * @param phase  当前阶段
     * @return 时间比例得分
     * @since 0.22.0
     */
    public Num scoreTimeProportions(final List<ElliottSwing> swings, final ElliottPhase phase) {
        if (swings == null || swings.size() < 3) {
            return numFactory.numOf(0.5); // 数据不足，无法给出中立评分。
        }

        // 当前的时间比例规则特定于脉冲波。
        if (phase != null && !phase.isImpulse()) {
            return numFactory.numOf(0.5); // 对于非脉冲模式，结果为中立
        }

        double score = 0.5; // 从中立开始

        // 第三波的时间长度应至少与第一波的时间长度相同。
        final int wave1Length = swings.get(0).length();
        final int wave3Length = swings.get(2).length();

        if (wave3Length >= wave1Length) {
            score += 0.25;
        }

        // 检查第 5 浪与第 1 浪的相似度（如果可用）
        if (swings.size() >= 5) {
            final int wave5Length = swings.get(4).length();
            final double ratio = wave1Length > 0 ? (double) wave5Length / wave1Length : 0;
            // 如果第 5 波与第 1 波的幅度相差在 0.5 倍到 1.5 倍之间，则得分更高
            if (ratio >= 0.5 && ratio <= 1.5) {
                score += 0.25;
            }
        }

        return numFactory.numOf(Math.min(1.0, score));
    }

    /**
     * 计算第 2 波和第 4 波之间的交替诊断。
     *
     * @param swings 波段序列
     * @param phase  当前阶段
     * @return 带有分数和持续时间比率的交替诊断
     * @since 0.22.2
     */
    public AlternationDiagnostics alternationDiagnostics(final List<ElliottSwing> swings, final ElliottPhase phase) {
        if (swings == null || swings.size() < 4) {
            return AlternationDiagnostics.neutral();
        }

        if (phase != null && !phase.isImpulse()) {
            return AlternationDiagnostics.neutral();
        }

        final ElliottSwing wave2 = swings.get(1);
        final ElliottSwing wave4 = swings.get(3);

        final Num wave1Amp = swings.get(0).amplitude();
        final Num wave3Amp = swings.get(2).amplitude();
        final Num wave2Depth = wave1Amp.isPositive() ? wave2.amplitude().dividedBy(wave1Amp) : numFactory.zero();
        final Num wave4Depth = wave3Amp.isPositive() ? wave4.amplitude().dividedBy(wave3Amp) : numFactory.zero();

        final Num depthDifference = wave2Depth.minus(wave4Depth).abs();

        final int wave2Bars = wave2.length();
        final int wave4Bars = wave4.length();
        Num timeDifference = numFactory.zero();
        if (wave2Bars > 0 || wave4Bars > 0) {
            Num diff = numFactory.numOf(Math.abs(wave2Bars - wave4Bars));
            Num max = numFactory.numOf(Math.max(wave2Bars, wave4Bars));
            timeDifference = diff.dividedBy(max);
        }
        final double durationRatio = wave2Bars > 0
                ? numFactory.numOf(wave4Bars).dividedBy(numFactory.numOf(wave2Bars)).doubleValue()
                : Double.NaN;

        final Num depthScore = depthDifference.multipliedBy(numFactory.two()).min(numFactory.one());
        final Num timeScore = timeDifference.min(numFactory.one());
        final Num score = depthScore.plus(timeScore).dividedBy(numFactory.two());

        return new AlternationDiagnostics(wave2Bars, wave4Bars, durationRatio, depthDifference.doubleValue(),
                timeDifference.doubleValue(), score.doubleValue());
    }

    /**
     * 对第 2/4 浪交替的评分（0.0 - 1.0）。
     *
     * <p>
     * Waves 2 和 4 在形态上应该交替出现：如果 Waves 2 是陡峭的，那么 Waves 4
     * 应该是横向的，反之亦然。这一规则是通过比较它们的回弹深度和持续时间来确定的。
     *
     * <p>
     * 交替现象仅适用于冲浪（5 波模式），而不适用于修正浪（3 波模式）。
     *
     * @param swings 波段序列
     * @param phase  当前阶段
     * @return 交替得分
     * @since 0.22.0
     */
    public Num scoreAlternation(final List<ElliottSwing> swings, final ElliottPhase phase) {
        return numFactory.numOf(alternationDiagnostics(swings, phase).score());
    }

    /**
     * 第 2 波和第 4 波之间的交替诊断。
     *
     * @param barsWave2       第二浪中的 K 线数量
     * @param barsWave4       第四波中的 K 线数量
     * @param durationRatio   第四浪/第二浪K 线比率
     * @param depthDifference 回弹深度比率的绝对差异
     * @param timeDifference  相对持续时间差异（0.0 - 1.0）
     * @param score           交替得分 (0.0 - 1.0)
     * @since 0.22.2
     */
    public record AlternationDiagnostics(int barsWave2, int barsWave4, double durationRatio, double depthDifference,
            double timeDifference, double score) {

        /**
         * @return 中性交替诊断
         * @since 0.22.2
         */
        public static AlternationDiagnostics neutral() {
            return new AlternationDiagnostics(0, 0, Double.NaN, 0.0, 0.0, 0.5);
        }
    }

    /**
     * 对通道的符合程度进行评分（0.0 - 1.0）
     *
     * @param swings  波段序列
     * @param channel 计划中的频道（可能为空）
     * @return 通道遵守评分
     * @since 0.22.0
     */
    public Num scoreChannel(final List<ElliottSwing> swings, final ElliottChannel channel) {
        if (swings == null || swings.isEmpty() || channel == null || !channel.isValid()) {
            return numFactory.numOf(0.5); // 无通道，中立立场
        }

        int withinChannel = 0;
        int totalPoints = 0;

        for (final ElliottSwing swing : swings) {
            // 检查每个波动的两个端点
            if (channel.contains(swing.fromPrice(), numFactory.zero())) {
                withinChannel++;
            }
            totalPoints++;

            if (channel.contains(swing.toPrice(), numFactory.zero())) {
                withinChannel++;
            }
            totalPoints++;
        }

        return totalPoints > 0 ? numFactory.numOf(withinChannel).dividedBy(numFactory.numOf(totalPoints))
                : numFactory.numOf(0.5);
    }

    /**
     * 分数结构完整性（0.0 - 1.0）。
     *
     * @param swings 波段序列
     * @param phase  当前阶段
     * @return 完整性评分
     * @since 0.22.0
     */
    public Num scoreCompleteness(final List<ElliottSwing> swings, final ElliottPhase phase) {
        if (swings == null || swings.isEmpty()) {
            return numFactory.zero();
        }

        final int expectedWaves;
        if (phase.isImpulse()) {
            expectedWaves = 5;
        } else if (phase.isCorrective()) {
            expectedWaves = 3;
        } else {
            return numFactory.zero();
        }

        final int actualWaves = swings.size();
        Num completeness = numFactory.numOf(actualWaves)
                .dividedBy(numFactory.numOf(expectedWaves))
                .min(numFactory.one());

        // 完成结构的额外奖励
        if (phase.completesStructure()) {
            return completeness.plus(numFactory.numOf(0.1)).min(numFactory.one());
        }

        return completeness;
    }

    private Num calculateRatio(final ElliottSwing numerator, final ElliottSwing denominator) {
        if (numerator == null || denominator == null) {
            return numFactory.zero();
        }
        final Num numAmp = numerator.amplitude();
        final Num denAmp = denominator.amplitude();
        return denAmp.isPositive() ? numAmp.dividedBy(denAmp) : numFactory.zero();
    }

    private Num scoreRetracementRatio(final Num ratio, final Num min, final Num max) {
        if (Num.isNaNOrNull(ratio)) {
            return numFactory.zero();
        }
        final Num lowerBound = min.multipliedBy(numFactory.numOf(0.8));
        final Num upperBound = max.multipliedBy(numFactory.numOf(1.2));
        if (ratio.isLessThan(lowerBound) || ratio.isGreaterThan(upperBound)) {
            return numFactory.zero(); // 超出范围
        }
        if (ratio.isGreaterThanOrEqual(min) && ratio.isLessThanOrEqual(max)) {
            return numFactory.one(); // 完美
        }
        // 未平仓合约的局部得分
        if (ratio.isLessThan(min)) {
            Num score = numFactory.one().minus(min.minus(ratio).dividedBy(min));
            return score.max(numFactory.zero());
        }
        Num score = numFactory.one().minus(ratio.minus(max).dividedBy(max));
        return score.max(numFactory.zero());
    }

    private Num scoreExtensionRatio(final Num ratio, final Num min, final Num max, final Num ideal) {
        if (Num.isNaNOrNull(ratio)) {
            return numFactory.zero();
        }
        final Num lowerBound = min.multipliedBy(numFactory.numOf(0.8));
        final Num upperBound = max.multipliedBy(numFactory.numOf(1.2));
        if (ratio.isLessThan(lowerBound) || ratio.isGreaterThan(upperBound)) {
            return numFactory.zero();
        }

        // 当数值略微超出理想范围时，基础得分会降低
        Num score;
        if (ratio.isLessThan(min)) {
            final Num minBound = lowerBound;
            final Num fraction = ratio.minus(minBound).dividedBy(min.minus(minBound)).max(numFactory.zero());
            score = numFactory.numOf(0.7).multipliedBy(fraction);
        } else if (ratio.isGreaterThan(max)) {
            final Num maxBound = upperBound;
            final Num fraction = maxBound.minus(ratio).dividedBy(maxBound.minus(max)).max(numFactory.zero());
            score = numFactory.numOf(0.7).multipliedBy(fraction);
        } else {
            score = numFactory.numOf(0.7);
        }

        // 接近理想状态的额外奖励
        final Num distanceFromIdeal = ratio.minus(ideal).abs();
        final Num bonus = numFactory.numOf(0.3)
                .multipliedBy(numFactory.one().minus(distanceFromIdeal.dividedBy(ideal)).max(numFactory.zero()));
        score = score.plus(bonus);

        return score.min(numFactory.one());
    }

    private String determinePrimaryReason(final Num fibScore, final Num timeScore, final Num altScore,
            final Num chanScore, final Num compScore) {

        // 找出权重最高的贡献者
        final Num fibContrib = fibScore.multipliedBy(numFactory.numOf(fibonacciWeight));
        final Num timeContrib = timeScore.multipliedBy(numFactory.numOf(timeWeight));
        final Num altContrib = altScore.multipliedBy(numFactory.numOf(alternationWeight));
        final Num chanContrib = chanScore.multipliedBy(numFactory.numOf(channelWeight));
        final Num compContrib = compScore.multipliedBy(numFactory.numOf(completenessWeight));

        Num maxContrib = fibContrib;
        String reason = "Strong Fibonacci conformance";

        if (timeContrib.isGreaterThan(maxContrib)) {
            maxContrib = timeContrib;
            reason = "Good time proportions";
        }
        if (altContrib.isGreaterThan(maxContrib)) {
            maxContrib = altContrib;
            reason = "Clear wave alternation";
        }
        if (chanContrib.isGreaterThan(maxContrib)) {
            maxContrib = chanContrib;
            reason = "Strong channel adherence";
        }
        if (compContrib.isGreaterThan(maxContrib)) {
            reason = "Complete structure";
        }

        return reason;
    }
}
