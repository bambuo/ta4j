/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.analysis.elliott.swing.SwingPivotType;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.num.DoubleNum;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

class Wave5MomentumDivergenceRuleTest {

    @Test
    void scoresBullishDivergenceAtTheWave5Endpoint() {
        // 动量指数 5 是第五波的终点（枢轴点 5），而不是枢轴点 4。
        final Indicator<Num> momentum = momentum(0, 0, 0, 10, 8, 0);
        final Wave5MomentumDivergenceRule rule = new Wave5MomentumDivergenceRule(momentum);
        final RuleEvidence evidence = rule.evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130),
                momentum.getBarSeries());

        assertThat(evidence.state()).isEqualTo(EvidenceState.PASS);
        assertThat(evidence.score()).hasValue(1.0d);
        assertThat(evidence.observations()).contains("wave 3 momentum=10.0", "wave 5 momentum=0.0",
                "wave 3 end price=120.0", "wave 5 end price=130.0");
    }

    @Test
    void scoresBearishDivergenceWithTheSameStrength() {
        final Indicator<Num> momentum = momentum(0, 0, 0, 10, 8, 14);
        final Wave5MomentumDivergenceRule rule = new Wave5MomentumDivergenceRule(momentum);
        final RuleEvidence evidence = rule.evaluate(candidate(WaveDirection.BEARISH, 100, 90, 95, 80, 75, 70),
                momentum.getBarSeries());

        assertThat(evidence.state()).isEqualTo(EvidenceState.PASS);
        assertThat(evidence.score()).hasValue(0.4d);
    }

    @Test
    void failsWhenPriceAndMomentumAreAligned() {
        // 规则的前提是“分离度”。对齐是一个失败的前提（永远不可能通过），因此+wave5-分离度评估指标是衡量五个波长的候选者实际分离度的频率，而不是报告一个恒定的
        // 100%通过率。
        final Indicator<Num> momentum = momentum(0, 0, 0, 10, 0, 11);
        final Wave5MomentumDivergenceRule rule = new Wave5MomentumDivergenceRule(momentum);
        final RuleEvidence evidence = rule.evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130),
                momentum.getBarSeries());

        assertThat(evidence.state()).isEqualTo(EvidenceState.FAIL);
        assertThat(evidence.score()).isEmpty();
        assertThat(evidence.explanation()).contains("aligned");
        assertThat(evidence.observations()).contains("aligned");
    }

    @Test
    void readsMomentumAtPivotFiveNotPivotFour() {
        // 如果在转折点 4（数值为 0）处读取动量，那么看涨的情况将会是
        // 在真正的波 5 终点（枢轴点 5）处，它们保持对齐状态。
        final Indicator<Num> momentum = momentum(0, 0, 0, 10, 0, 10);
        final Wave5MomentumDivergenceRule rule = new Wave5MomentumDivergenceRule(momentum);
        final RuleEvidence evidence = rule.evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130),
                momentum.getBarSeries());

        assertThat(evidence.observations()).contains("wave 5 momentum=10.0");
        assertThat(evidence.observations()).contains("aligned");
    }

    @Test
    void returnsUnavailableForMissingMomentum() {
        final Indicator<Num> momentum = momentum(DoubleNum.valueOf(0), DoubleNum.valueOf(0), DoubleNum.valueOf(0),
                DoubleNum.valueOf(10), DoubleNum.valueOf(9), NaN.NaN);
        final Wave5MomentumDivergenceRule rule = new Wave5MomentumDivergenceRule(momentum);
        final RuleEvidence evidence = rule.evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130),
                momentum.getBarSeries());

        assertThat(evidence.state()).isEqualTo(EvidenceState.UNAVAILABLE);
        assertThat(evidence.score()).isEmpty();
    }

    @Test
    void returnsUnavailableForInfiniteEndpointMomentum() {
        // 一个无限的 DoubleNum 端点既不是 NaN，也不是 null：如果没有明确的有限检查，发散算术运算也会产生结果
        // 一次成功的传球或传球无效时，NaN，并终止操作
        // 研究。在这两个端点处，两个标志都必须保持不被评分的状态。
        final Indicator<Num> positiveInfinityAtWave5 = momentum(DoubleNum.valueOf(0), DoubleNum.valueOf(0),
                DoubleNum.valueOf(0), DoubleNum.valueOf(10), DoubleNum.valueOf(8),
                DoubleNum.valueOf(Double.POSITIVE_INFINITY));
        final Wave5MomentumDivergenceRule positiveRule = new Wave5MomentumDivergenceRule(positiveInfinityAtWave5);
        final RuleEvidence positiveEvidence = positiveRule.evaluate(
                candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130), positiveInfinityAtWave5.getBarSeries());

        assertThat(positiveEvidence.state()).isEqualTo(EvidenceState.UNAVAILABLE);
        assertThat(positiveEvidence.score()).isEmpty();

        final Indicator<Num> negativeInfinityAtWave3 = momentum(DoubleNum.valueOf(0), DoubleNum.valueOf(0),
                DoubleNum.valueOf(0), DoubleNum.valueOf(Double.NEGATIVE_INFINITY), DoubleNum.valueOf(8),
                DoubleNum.valueOf(0));
        final Wave5MomentumDivergenceRule negativeRule = new Wave5MomentumDivergenceRule(negativeInfinityAtWave3);
        final RuleEvidence negativeEvidence = negativeRule.evaluate(
                candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130), negativeInfinityAtWave3.getBarSeries());

        assertThat(negativeEvidence.state()).isEqualTo(EvidenceState.UNAVAILABLE);
        assertThat(negativeEvidence.score()).isEmpty();
    }

    @Test
    void returnsUnavailableBelowMomentumUnstableRange() {
        final BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3, 4, 5, 6).build();
        final Indicator<Num> momentum = new SMAIndicator(new ClosePriceIndicator(series), 5);
        final Wave5MomentumDivergenceRule rule = new Wave5MomentumDivergenceRule(momentum);

        final RuleEvidence evidence = rule.evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130),
                momentum.getBarSeries());

        assertThat(momentum.getCountOfUnstableBars()).isGreaterThan(3);
        assertThat(evidence.state()).isEqualTo(EvidenceState.UNAVAILABLE);
    }

    @Test
    void bindsMomentumPerEvaluatedSeries() {
        final Indicator<Num> diverging = momentum(0, 0, 0, 10, 8, 0);
        final Indicator<Num> aligned = momentum(0, 0, 0, 10, 0, 11);
        final BarSeries divergingSeries = diverging.getBarSeries();
        final BarSeries alignedSeries = aligned.getBarSeries();
        final Wave5MomentumDivergenceRule rule = new Wave5MomentumDivergenceRule(
                series -> series == divergingSeries ? diverging : aligned);

        // 一个运行实例会研究多个序列：每个被评估的系列都必须遵循其自身的限制动量，而不能使用其他系列的值。
        final RuleEvidence divergingEvidence = rule
                .evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130), divergingSeries);
        final RuleEvidence alignedEvidence = rule
                .evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130), alignedSeries);

        assertThat(divergingEvidence.state()).isEqualTo(EvidenceState.PASS);
        assertThat(divergingEvidence.score()).hasValue(1.0d);
        assertThat(divergingEvidence.observations()).contains("wave 5 momentum=0.0");
        assertThat(alignedEvidence.state()).isEqualTo(EvidenceState.FAIL);
        assertThat(alignedEvidence.score()).isEmpty();
        assertThat(alignedEvidence.observations()).contains("aligned");
    }

    @Test
    void distinguishesEqualButDistinctSeriesInBoundedCache() {
        final BarSeries firstSeries = equalSeries();
        final BarSeries secondSeries = equalSeries();
        final Indicator<Num> firstMomentum = momentum(firstSeries, 0, 0, 0, 10, 8, 0);
        final Indicator<Num> secondMomentum = momentum(secondSeries, 0, 0, 0, 10, 0, 11);
        final Wave5MomentumDivergenceRule rule = new Wave5MomentumDivergenceRule(
                series -> series == firstSeries ? firstMomentum : secondMomentum);

        final RuleEvidence firstEvidence = rule.evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130),
                firstSeries);
        final RuleEvidence secondEvidence = rule
                .evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130), secondSeries);

        assertThat(firstEvidence.state()).isEqualTo(EvidenceState.PASS);
        assertThat(secondEvidence.state()).isEqualTo(EvidenceState.FAIL);
    }

    @Test
    void rejectsFactoryBoundToAnotherSeries() {
        final Indicator<Num> foreign = momentum(0, 0, 0, 10, 8, 0);
        final BarSeries studied = new MockBarSeriesBuilder().withData(1, 2, 3, 4, 5, 6).build();

        final Wave5MomentumDivergenceRule rule = new Wave5MomentumDivergenceRule(series -> foreign);
        final IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> rule.evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130), studied));
        assertThat(exception).hasMessageContaining("different series");
    }

    @Test
    void boundedCacheEvictsOldSeriesButKeepsResultsCorrect() {
        // 比 MAX_CACHED_SERIES 更明确的序列通过同一个规则实例：淘汰机制不得破坏或交叉任何绑定。
        final List<Indicator<Num>> momenta = new ArrayList<>();
        final List<BarSeries> series = new ArrayList<>();
        for (int index = 0; index < 12; index++) {
            final Indicator<Num> bound = momentum(0, 0, 0, 10, 8, index % 2 == 0 ? 0 : 20);
            momenta.add(bound);
            series.add(bound.getBarSeries());
        }
        final Wave5MomentumDivergenceRule rule = new Wave5MomentumDivergenceRule(
                bound -> momenta.stream().filter(m -> m.getBarSeries() == bound).findFirst().orElseThrow());

        for (int round = 0; round < 2; round++) {
            for (int index = 0; index < series.size(); index++) {
                final RuleEvidence evidence = rule
                        .evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130), series.get(index));
                if (index % 2 == 0) {
                    assertThat(evidence.state()).isEqualTo(EvidenceState.PASS);
                    assertThat(evidence.score()).hasValue(1.0d);
                } else {
                    assertThat(evidence.state()).isEqualTo(EvidenceState.FAIL);
                    assertThat(evidence.observations()).contains("aligned");
                }
            }
        }
    }

    @Test
    void doesNotApplyToCorrectiveGrammar() {
        final Indicator<Num> momentum = momentum(0, 0, 0, 10, 8, 0);
        final Wave5MomentumDivergenceRule rule = new Wave5MomentumDivergenceRule(momentum);
        final RuleEvidence evidence = rule.evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 115),
                momentum.getBarSeries());

        assertThat(evidence.state()).isEqualTo(EvidenceState.NOT_APPLICABLE);
    }

    @Test
    void requiresCallerProvidedMomentum() {
        assertThrows(NullPointerException.class, () -> new Wave5MomentumDivergenceRule((Indicator<Num>) null));
    }

    @Test
    void keepsDivergenceArithmeticInNumDomainBeyondDoubleRange() {
        // Wave-3 的动量 1e400 溢出为双精度类型：在 Num 域中必须计算幅度差异和比率，否则两者都会变为无穷大，其比率 NaN，并且证据构建操作终止。
        final Indicator<Num> momentum = momentum(DecimalNum.valueOf("0"), DecimalNum.valueOf("0"),
                DecimalNum.valueOf("0"), DecimalNum.valueOf("1e400"), DecimalNum.valueOf("8e399"),
                DecimalNum.valueOf("0"));
        final Wave5MomentumDivergenceRule rule = new Wave5MomentumDivergenceRule(momentum);
        final RuleEvidence evidence = rule.evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130),
                momentum.getBarSeries());

        assertThat(evidence.state()).isEqualTo(EvidenceState.PASS);
        assertThat(evidence.score()).hasValue(1.0d);
    }

    @Test
    void rejectsForeignSeriesForFixedMomentumIndicator() {
        final Indicator<Num> momentum = momentum(0, 0, 0, 10, 8, 0);
        final Wave5MomentumDivergenceRule rule = new Wave5MomentumDivergenceRule(momentum);
        final BarSeries other = new MockBarSeriesBuilder().withData(1, 2, 3, 4, 5, 6).build();

        assertThrows(IllegalArgumentException.class,
                () -> rule.evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130), other));

        // 受约束的序列本身仍然正常运作。
        assertThat(
                rule.evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130), momentum.getBarSeries())
                        .state())
                .isEqualTo(EvidenceState.PASS);
    }

    @Test
    void acceptsIndicatorBackedByReadOnlyViewOfEvaluatedSeries() {
        // AbstractIndicator.getBarSeries()提供了一个对底层序列的只读视图，因此即使其显示的序列与评估后的序列不完全相同，基于该序列构建的标准
        // RSI 指标仍然可以被接受。
        final BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3, 4, 5, 6).build();
        final Indicator<Num> momentum = new RSIIndicator(new ClosePriceIndicator(series), 3);
        assertThat(momentum.getBarSeries()).isNotSameAs(series);

        final Wave5MomentumDivergenceRule rule = new Wave5MomentumDivergenceRule(momentum);
        final RuleEvidence evidence = rule.evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130),
                series);

        assertThat(evidence.state()).isNotEqualTo(EvidenceState.NOT_APPLICABLE);

        // 与真正不同的序列绑定的指标会被拒绝。
        final Wave5MomentumDivergenceRule foreignRule = new Wave5MomentumDivergenceRule(momentum(0, 0, 0, 10, 8, 0));
        assertThrows(IllegalArgumentException.class,
                () -> foreignRule.evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 120, 125, 130), series));
    }

    @Test
    void inapplicableGrammarSkipsForeignSeriesBinding() {
        // 根据此规则，CORRECTIVE_3 永远不会被评分，因此评估必须在不参考（或无法获取）与另一个系列相关的动量指标的情况下返回
        // NOT_APPLICABLE。
        final Indicator<Num> momentum = momentum(0, 0, 0, 10, 8, 0);
        final Wave5MomentumDivergenceRule rule = new Wave5MomentumDivergenceRule(momentum);
        final BarSeries other = new MockBarSeriesBuilder().withData(1, 2, 3, 4, 5, 6).build();

        final RuleEvidence evidence = rule.evaluate(candidate(WaveDirection.BULLISH, 100, 110, 105, 120), other);
        assertThat(evidence.state()).isEqualTo(EvidenceState.NOT_APPLICABLE);
    }

    @Test
    void returnsUnavailableWhenUnstableFloorOverflowsInt() {
        // 在整数运算中，beginIndex + unstableBars 会超过负数范围。
        // 保留的窗口位于整数 MAX_VALUE 附近；包裹的底部不得出现预热后的动量，因为这会成为稳定的波 5 证据。候选点位于保留窗口内（在
        // beginIndex 或更高位置），但低于真正的不稳定底部，因此只有溢出的底部计算结果会使其无法被使用。
        final BarSeries huge = new HighIndexSeries(Integer.MAX_VALUE - 10, Integer.MAX_VALUE - 1);
        final Indicator<Num> momentum = new Indicator<>() {
            @Override
            public Num getValue(final int index) {
                return DoubleNum.valueOf(0);
            }

            @Override
            public BarSeries getBarSeries() {
                return huge;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 20;
            }
        };
        final Wave5MomentumDivergenceRule rule = new Wave5MomentumDivergenceRule(momentum);

        final RuleEvidence evidence = rule.evaluate(
                candidateAt(WaveDirection.BULLISH, Integer.MAX_VALUE - 10, 100, 110, 105, 120, 125, 130), huge);

        assertThat(momentum.getBarSeries().getBeginIndex() + momentum.getCountOfUnstableBars()).isNegative();
        assertThat(huge.getBeginIndex()).isEqualTo(2147483637);
        assertThat(2147483640).isGreaterThanOrEqualTo(huge.getBeginIndex());
        assertThat(2147483642).isLessThanOrEqualTo(huge.getEndIndex());
        assertThat(evidence.state()).isEqualTo(EvidenceState.UNAVAILABLE);
    }

    /** 保留窗口接近 {@link Integer#MAX_VALUE} 的序列。 */
    private static final class HighIndexSeries extends BaseBarSeries {

        private final int begin;
        private final int end;

        private HighIndexSeries(final int begin, final int end) {
            super("high-index", new MockBarSeriesBuilder().withData(new double[6]).build().getBarData());
            this.begin = begin;
            this.end = end;
        }

        @Override
        public int getBeginIndex() {
            return begin;
        }

        @Override
        public int getEndIndex() {
            return end;
        }
    }

    private static Indicator<Num> momentum(final BarSeries series, final double... values) {
        final List<Num> momentumValues = new ArrayList<>(values.length);
        for (double value : values) {
            momentumValues.add(DoubleNum.valueOf(value));
        }
        return new MockIndicator(series, momentumValues);
    }

    private static Indicator<Num> momentum(final double... values) {
        final double[] seriesValues = new double[values.length];
        final BarSeries series = new MockBarSeriesBuilder().withData(seriesValues).build();
        final List<Num> momentumValues = new ArrayList<>(values.length);
        for (double value : values) {
            momentumValues.add(DoubleNum.valueOf(value));
        }
        return new MockIndicator(series, momentumValues);
    }

    private static Indicator<Num> momentum(final Num... values) {
        final double[] seriesValues = new double[values.length];
        final BarSeries series = new MockBarSeriesBuilder().withData(seriesValues).build();
        return new MockIndicator(series, List.of(values));
    }

    private static BarSeries equalSeries() {
        final BarSeries template = new MockBarSeriesBuilder().withData(new double[6]).build();
        return new EqualBarSeries(template.getBarData());
    }

    private static final class EqualBarSeries extends BaseBarSeries {

        private EqualBarSeries(final List<Bar> bars) {
            super("equal-series", bars);
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof EqualBarSeries;
        }

        @Override
        public int hashCode() {
            return 1;
        }
    }

    private static TopologyCandidate candidate(final WaveDirection direction, final double... prices) {
        return candidateAt(direction, 0, prices);
    }

    private static TopologyCandidate candidateAt(final WaveDirection direction, final int firstPivotIndex,
            final double... prices) {
        final TopologyGrammar grammar = grammarFor(prices.length);
        final List<ConfirmedPivot> pivots = new ArrayList<>(prices.length);
        final SwingPivotType firstType = direction == WaveDirection.BULLISH ? SwingPivotType.LOW : SwingPivotType.HIGH;
        for (int index = 0; index < prices.length; index++) {
            final SwingPivotType type = index % 2 == 0 ? firstType
                    : firstType == SwingPivotType.HIGH ? SwingPivotType.LOW : SwingPivotType.HIGH;
            pivots.add(new ConfirmedPivot(index + firstPivotIndex, index + firstPivotIndex,
                    DoubleNum.valueOf(prices[index]), type));
        }
        return new TopologyCandidate(grammar, direction, pivots);
    }

    private static TopologyGrammar grammarFor(final int priceCount) {
        return switch (priceCount) {
        case 4 -> TopologyGrammar.CORRECTIVE_3;
        case 6 -> TopologyGrammar.MOTIVE_5;
        case 9 -> TopologyGrammar.CYCLE_5_3;
        default -> throw new IllegalArgumentException("unexpected price count: " + priceCount);
        };
    }
}
