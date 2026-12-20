/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

class ElliottConfidenceScorerTest {

    private NumFactory numFactory;
    private ElliottConfidenceScorer scorer;

    @BeforeEach
    void setUp() {
        numFactory = DecimalNumFactory.getInstance();
        scorer = new ElliottConfidenceScorer(numFactory);
    }

    @Test
    void emptySwingsReturnsZeroConfidence() {
        ElliottConfidence confidence = scorer.score(List.of(), ElliottPhase.WAVE1, null);

        assertThat(confidence.overall().doubleValue()).isZero();
        assertThat(confidence.primaryReason()).isEqualTo("No valid structure");
    }

    @Test
    void nonePhaseReturnsZeroConfidence() {
        List<ElliottSwing> swings = createIdealImpulseSwings();
        ElliottConfidence confidence = scorer.score(swings, ElliottPhase.NONE, null);

        assertThat(confidence.overall().doubleValue()).isZero();
    }

    @Test
    void idealImpulseStructureScoresWell() {
        List<ElliottSwing> swings = createIdealImpulseSwings();
        ElliottConfidence confidence = scorer.score(swings, ElliottPhase.WAVE5, null);

        assertThat(confidence.overall().doubleValue()).isGreaterThan(0.5);
        assertThat(confidence.isValid()).isTrue();
    }

    @Test
    void fibonacciScoreForIdealRatios() {
        // 第 1 阶段：100 -> 120（电流=20）
        // 第二阶段：120 -> 108（振幅=12，比例=0.6 - 适用于回弹计算）
        List<ElliottSwing> swings = List.of(
                new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(120), ElliottDegree.MINOR),
                new ElliottSwing(5, 10, numFactory.numOf(120), numFactory.numOf(108), ElliottDegree.MINOR));

        Num fibScore = scorer.scoreFibonacci(swings, ElliottPhase.WAVE2);

        // 0.6 的回弹在 0.382 到 0.786 的范围内
        assertThat(fibScore.doubleValue()).isGreaterThan(0.5);
    }

    @Test
    void fibonacciScoreUsesNumPrecisionNearRetracementBoundary() {
        NumFactory highPrecision = DecimalNumFactory.getInstance(32);
        ElliottConfidenceScorer preciseScorer = new ElliottConfidenceScorer(highPrecision);
        Num wave1Start = highPrecision.zero();
        Num wave1End = highPrecision.one();
        Num wave2End = highPrecision.numOf("0.61800000000000000001");
        List<ElliottSwing> swings = List.of(new ElliottSwing(0, 5, wave1Start, wave1End, ElliottDegree.MINOR),
                new ElliottSwing(5, 10, wave1End, wave2End, ElliottDegree.MINOR));

        Num fibScore = preciseScorer.scoreFibonacci(swings, ElliottPhase.WAVE2);

        assertThat(fibScore).isGreaterThan(highPrecision.zero());
        assertThat(fibScore).isLessThan(highPrecision.one());
    }

    @Test
    void fibonacciScoreReturnsZeroForCorrectivePhase() {
        // 斐波那契比例规则是专门针对脉冲波的。能够创造出在评估脉冲波时表现优异的波动。
        List<ElliottSwing> swings = List.of(
                new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(120), ElliottDegree.MINOR),
                new ElliottSwing(5, 10, numFactory.numOf(120), numFactory.numOf(108), ElliottDegree.MINOR));

        // 测试所有纠正阶段。
        Num fibScoreA = scorer.scoreFibonacci(swings, ElliottPhase.CORRECTIVE_A);
        Num fibScoreB = scorer.scoreFibonacci(swings, ElliottPhase.CORRECTIVE_B);
        Num fibScoreC = scorer.scoreFibonacci(swings, ElliottPhase.CORRECTIVE_C);

        // 所有修正阶段的值应为零
        assertThat(fibScoreA.doubleValue()).isZero();
        assertThat(fibScoreB.doubleValue()).isZero();
        assertThat(fibScoreC.doubleValue()).isZero();
    }

    @Test
    void fibonacciScoreWorksForAllImpulsePhases() {
        // 斐波那契比率应对所有上涨阶段进行评估
        List<ElliottSwing> swings = List.of(
                new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(120), ElliottDegree.MINOR),
                new ElliottSwing(5, 10, numFactory.numOf(120), numFactory.numOf(108), ElliottDegree.MINOR));

        // 测试所有上涨阶段——应评估斐波那契比率，而不是返回零值
        Num fibScore1 = scorer.scoreFibonacci(swings, ElliottPhase.WAVE1);
        Num fibScore2 = scorer.scoreFibonacci(swings, ElliottPhase.WAVE2);
        Num fibScore3 = scorer.scoreFibonacci(swings, ElliottPhase.WAVE3);
        Num fibScore4 = scorer.scoreFibonacci(swings, ElliottPhase.WAVE4);
        Num fibScore5 = scorer.scoreFibonacci(swings, ElliottPhase.WAVE5);

        // 所有数值都应计算斐波那契比率（不为零），理想的比率下，得分应大于 0.5。
        assertThat(fibScore1.doubleValue()).isGreaterThan(0.0);
        assertThat(fibScore2.doubleValue()).isGreaterThan(0.5);
        assertThat(fibScore3.doubleValue()).isGreaterThan(0.0);
        assertThat(fibScore4.doubleValue()).isGreaterThan(0.0);
        assertThat(fibScore5.doubleValue()).isGreaterThan(0.0);
    }

    @Test
    void fibonacciScorePenalizesUnderExtendedWaveThree() {
        // 理想的三浪延伸与浅层（过度延伸）的三浪相比。
        List<ElliottSwing> ideal = List.of(
                new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(120), ElliottDegree.MINOR),
                new ElliottSwing(5, 10, numFactory.numOf(120), numFactory.numOf(108), ElliottDegree.MINOR),
                new ElliottSwing(10, 15, numFactory.numOf(108), numFactory.numOf(140.36), ElliottDegree.MINOR));

        List<ElliottSwing> underExtended = List.of(
                new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(120), ElliottDegree.MINOR),
                new ElliottSwing(5, 10, numFactory.numOf(120), numFactory.numOf(108), ElliottDegree.MINOR),
                new ElliottSwing(10, 15, numFactory.numOf(108), numFactory.numOf(125), ElliottDegree.MINOR));

        Num idealScore = scorer.scoreFibonacci(ideal, ElliottPhase.WAVE3);
        Num underScore = scorer.scoreFibonacci(underExtended, ElliottPhase.WAVE3);

        assertThat(idealScore.doubleValue()).isGreaterThan(underScore.doubleValue());
        assertThat(underScore.doubleValue()).isLessThan(0.7);
    }

    @Test
    void fibonacciScoreReturnsZeroForNonePhase() {
        // NONE 阶段应返回零
        List<ElliottSwing> swings = List.of(
                new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(120), ElliottDegree.MINOR),
                new ElliottSwing(5, 10, numFactory.numOf(120), numFactory.numOf(108), ElliottDegree.MINOR));

        Num fibScore = scorer.scoreFibonacci(swings, ElliottPhase.NONE);

        // NONE 不属于冲力阶段，因此应返回零
        assertThat(fibScore.doubleValue()).isZero();
    }

    @Test
    void timeProportionScoreForBalancedWaves() {
        // 第一浪：5 个K 线，第三浪：7 个K 线（第三浪大于等于第一浪）
        List<ElliottSwing> swings = List.of(
                new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(120), ElliottDegree.MINOR),
                new ElliottSwing(5, 8, numFactory.numOf(120), numFactory.numOf(110), ElliottDegree.MINOR),
                new ElliottSwing(8, 15, numFactory.numOf(110), numFactory.numOf(150), ElliottDegree.MINOR));

        Num timeScore = scorer.scoreTimeProportions(swings, ElliottPhase.WAVE3);

        assertThat(timeScore.doubleValue()).isGreaterThan(0.5);
    }

    @Test
    void timeProportionScoreReturnsNeutralForCorrectivePhase() {
        // 时间比例规则是针对冲击波的。要创建在评估冲击波时能够取得好分数的波段。
        List<ElliottSwing> swings = List.of(
                new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(120), ElliottDegree.MINOR), // 第 1 阶段：5
                                                                                                           // K 线
                new ElliottSwing(5, 8, numFactory.numOf(120), numFactory.numOf(110), ElliottDegree.MINOR),
                new ElliottSwing(8, 15, numFactory.numOf(110), numFactory.numOf(150), ElliottDegree.MINOR)); // 第三阶段：
                                                                                                             // 7 根 K 线

        // 测试所有纠正阶段。
        Num timeScoreA = scorer.scoreTimeProportions(swings, ElliottPhase.CORRECTIVE_A);
        Num timeScoreB = scorer.scoreTimeProportions(swings, ElliottPhase.CORRECTIVE_B);
        Num timeScoreC = scorer.scoreTimeProportions(swings, ElliottPhase.CORRECTIVE_C);

        // 对于所有纠正阶段，应返回中性评分（0.5）
        assertThat(timeScoreA.doubleValue()).isCloseTo(0.5, org.assertj.core.api.Assertions.within(0.01));
        assertThat(timeScoreB.doubleValue()).isCloseTo(0.5, org.assertj.core.api.Assertions.within(0.01));
        assertThat(timeScoreC.doubleValue()).isCloseTo(0.5, org.assertj.core.api.Assertions.within(0.01));
    }

    @Test
    void timeProportionScoreWorksForAllImpulsePhases() {
        // 时间比例也应针对所有上涨阶段进行评估
        List<ElliottSwing> swings = List.of(
                new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(120), ElliottDegree.MINOR), // 第 1 阶段：5
                                                                                                           // K 线
                new ElliottSwing(5, 8, numFactory.numOf(120), numFactory.numOf(110), ElliottDegree.MINOR),
                new ElliottSwing(8, 15, numFactory.numOf(110), numFactory.numOf(150), ElliottDegree.MINOR)); // 第三阶段：
                                                                                                             // 7 根 K 线

        // 测试所有冲动阶段——应评估时间比例，而不是返回中性结果
        Num timeScore1 = scorer.scoreTimeProportions(swings, ElliottPhase.WAVE1);
        Num timeScore2 = scorer.scoreTimeProportions(swings, ElliottPhase.WAVE2);
        Num timeScore3 = scorer.scoreTimeProportions(swings, ElliottPhase.WAVE3);
        Num timeScore4 = scorer.scoreTimeProportions(swings, ElliottPhase.WAVE4);
        Num timeScore5 = scorer.scoreTimeProportions(swings, ElliottPhase.WAVE5);

        // 所有数值都应评估时间比例（而非中立的 0.5）
        // 第三波的高度大于等于第一波的高度，那么得分应该大于 0.5
        assertThat(timeScore1.doubleValue()).isGreaterThan(0.5);
        assertThat(timeScore2.doubleValue()).isGreaterThan(0.5);
        assertThat(timeScore3.doubleValue()).isGreaterThan(0.5);
        assertThat(timeScore4.doubleValue()).isGreaterThan(0.5);
        assertThat(timeScore5.doubleValue()).isGreaterThan(0.5);
    }

    @Test
    void timeProportionScoreReturnsNeutralForNonePhase() {
        // NONE 阶段应返回中性评分
        List<ElliottSwing> swings = List.of(
                new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(120), ElliottDegree.MINOR),
                new ElliottSwing(5, 8, numFactory.numOf(120), numFactory.numOf(110), ElliottDegree.MINOR),
                new ElliottSwing(8, 15, numFactory.numOf(110), numFactory.numOf(150), ElliottDegree.MINOR));

        Num timeScore = scorer.scoreTimeProportions(swings, ElliottPhase.NONE);

        // NONE 不属于冲动阶段，因此应返回中性结果
        assertThat(timeScore.doubleValue()).isCloseTo(0.5, org.assertj.core.api.Assertions.within(0.01));
    }

    @Test
    void alternationScoreForContrastingWaves() {
        // 第二波较浅（比例 0.3），第四波较深（比例 0.7）——很好的交替效果
        List<ElliottSwing> swings = List.of(
                new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(130), ElliottDegree.MINOR), // amp 30
                new ElliottSwing(5, 8, numFactory.numOf(130), numFactory.numOf(121), ElliottDegree.MINOR), // amp 9,
                                                                                                           // 0.3
                new ElliottSwing(8, 15, numFactory.numOf(121), numFactory.numOf(180), ElliottDegree.MINOR), // amp 59
                new ElliottSwing(15, 20, numFactory.numOf(180), numFactory.numOf(139), ElliottDegree.MINOR)); // amp 41,
                                                                                                              // 0.7

        Num altScore = scorer.scoreAlternation(swings, ElliottPhase.WAVE4);

        // 回弹比例之间的较大差异表明市场走势良好。
        assertThat(altScore.doubleValue()).isGreaterThan(0.3);
    }

    @Test
    void alternationScoreReturnsNeutralForCorrectivePhase() {
        // 交替现象仅适用于冲击波，而不适用于修正波。如果进行评估，可以创建显示出良好交替现象的波形。
        List<ElliottSwing> swings = List.of(
                new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(130), ElliottDegree.MINOR), // amp 30
                new ElliottSwing(5, 8, numFactory.numOf(130), numFactory.numOf(121), ElliottDegree.MINOR), // amp 9,
                                                                                                           // 0.3
                new ElliottSwing(8, 15, numFactory.numOf(121), numFactory.numOf(180), ElliottDegree.MINOR), // amp 59
                new ElliottSwing(15, 20, numFactory.numOf(180), numFactory.numOf(139), ElliottDegree.MINOR)); // amp 41,
                                                                                                              // 0.7

        // 测试所有纠正阶段。
        Num altScoreA = scorer.scoreAlternation(swings, ElliottPhase.CORRECTIVE_A);
        Num altScoreB = scorer.scoreAlternation(swings, ElliottPhase.CORRECTIVE_B);
        Num altScoreC = scorer.scoreAlternation(swings, ElliottPhase.CORRECTIVE_C);

        // 对于所有纠正阶段，应返回中性评分（0.5）
        assertThat(altScoreA.doubleValue()).isCloseTo(0.5, org.assertj.core.api.Assertions.within(0.01));
        assertThat(altScoreB.doubleValue()).isCloseTo(0.5, org.assertj.core.api.Assertions.within(0.01));
        assertThat(altScoreC.doubleValue()).isCloseTo(0.5, org.assertj.core.api.Assertions.within(0.01));
    }

    @Test
    void alternationScoreWorksForAllImpulsePhases() {
        // 应针对所有脉冲阶段（WAVE1 至 WAVE5）评估交替性
        List<ElliottSwing> swings = List.of(
                new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(130), ElliottDegree.MINOR), // amp 30
                new ElliottSwing(5, 8, numFactory.numOf(130), numFactory.numOf(121), ElliottDegree.MINOR), // amp 9,
                                                                                                           // 0.3
                new ElliottSwing(8, 15, numFactory.numOf(121), numFactory.numOf(180), ElliottDegree.MINOR), // amp 59
                new ElliottSwing(15, 20, numFactory.numOf(180), numFactory.numOf(139), ElliottDegree.MINOR)); // amp 41,
                                                                                                              // 0.7

        // 测试所有冲力阶段——应评估交替现象，而非仅返回中性结果
        Num altScore1 = scorer.scoreAlternation(swings, ElliottPhase.WAVE1);
        Num altScore2 = scorer.scoreAlternation(swings, ElliottPhase.WAVE2);
        Num altScore3 = scorer.scoreAlternation(swings, ElliottPhase.WAVE3);
        Num altScore4 = scorer.scoreAlternation(swings, ElliottPhase.WAVE4);
        Num altScore5 = scorer.scoreAlternation(swings, ElliottPhase.WAVE5);

        // 所有评估参数都应考虑交替性（而非中性的 0.5）。在对比波的情况下，得分应大于 0.3。
        assertThat(altScore1.doubleValue()).isGreaterThan(0.3);
        assertThat(altScore2.doubleValue()).isGreaterThan(0.3);
        assertThat(altScore3.doubleValue()).isGreaterThan(0.3);
        assertThat(altScore4.doubleValue()).isGreaterThan(0.3);
        assertThat(altScore5.doubleValue()).isGreaterThan(0.3);
    }

    @Test
    void alternationScoreReturnsNeutralForNonePhase() {
        // NONE 阶段应返回中性评分
        List<ElliottSwing> swings = List.of(
                new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(130), ElliottDegree.MINOR),
                new ElliottSwing(5, 8, numFactory.numOf(130), numFactory.numOf(121), ElliottDegree.MINOR),
                new ElliottSwing(8, 15, numFactory.numOf(121), numFactory.numOf(180), ElliottDegree.MINOR),
                new ElliottSwing(15, 20, numFactory.numOf(180), numFactory.numOf(139), ElliottDegree.MINOR));

        Num altScore = scorer.scoreAlternation(swings, ElliottPhase.NONE);

        // NONE 不属于冲动阶段，因此应返回中性结果
        assertThat(altScore.doubleValue()).isCloseTo(0.5, org.assertj.core.api.Assertions.within(0.01));
    }

    @Test
    void completenessScoreForFullStructure() {
        List<ElliottSwing> swings = createIdealImpulseSwings();

        Num compScore = scorer.scoreCompleteness(swings, ElliottPhase.WAVE5);

        // 5 个波中有 5 个预期正确 = 1.0 + 奖励
        assertThat(compScore.doubleValue()).isGreaterThan(0.99);
    }

    @Test
    void completenessScoreForPartialStructure() {
        List<ElliottSwing> swings = List.of(
                new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(120), ElliottDegree.MINOR),
                new ElliottSwing(5, 10, numFactory.numOf(120), numFactory.numOf(110), ElliottDegree.MINOR),
                new ElliottSwing(10, 15, numFactory.numOf(110), numFactory.numOf(140), ElliottDegree.MINOR));

        Num compScore = scorer.scoreCompleteness(swings, ElliottPhase.WAVE3);

        // 5 个预期中实际实现的为 3 个，即 0.6
        assertThat(compScore.doubleValue()).isCloseTo(0.6, org.assertj.core.api.Assertions.within(0.01));
    }

    @Test
    void customWeightsAffectOverallScore() {
        // 创建一个评分器，所有权重都基于斐波那契数列
        ElliottConfidenceScorer customScorer = new ElliottConfidenceScorer(numFactory, 1.0, 0.0, 0.0, 0.0, 0.0);

        List<ElliottSwing> swings = createIdealImpulseSwings();
        ElliottConfidence confidence = customScorer.score(swings, ElliottPhase.WAVE5, null);

        // 整体情况应与斐波那契比率相符，且权重为 100%。
        assertThat(confidence.overall().doubleValue()).isCloseTo(confidence.fibonacciScore().doubleValue(),
                org.assertj.core.api.Assertions.within(0.01));
    }

    private List<ElliottSwing> createIdealImpulseSwings() {
        // 创建一个合理的 5 波冲动结构
        return List.of(new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(120), ElliottDegree.MINOR), // 波浪
                                                                                                                  // 1
                new ElliottSwing(5, 10, numFactory.numOf(120), numFactory.numOf(108), ElliottDegree.MINOR), // 第二阶段
                new ElliottSwing(10, 20, numFactory.numOf(108), numFactory.numOf(155), ElliottDegree.MINOR), // 第三阶段
                new ElliottSwing(20, 25, numFactory.numOf(155), numFactory.numOf(140), ElliottDegree.MINOR), // 第四波
                new ElliottSwing(25, 30, numFactory.numOf(140), numFactory.numOf(170), ElliottDegree.MINOR)); // 第五波
    }
}
