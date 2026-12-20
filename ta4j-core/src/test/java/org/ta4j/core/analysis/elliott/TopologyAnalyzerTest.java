/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.analysis.elliott.swing.SwingPivotType;
import org.ta4j.core.num.DoubleNum;

class TopologyAnalyzerTest {

    @Test
    void reportsInsufficientHistoryForASinglePivot() {
        final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(TopologyGrammar.MOTIVE_5, pivots(10));

        assertThat(analysis.status()).isEqualTo(TopologyStatus.INSUFFICIENT_HISTORY);
        assertThat(analysis.candidates()).isEmpty();
    }

    @Test
    void matchesCompleteBullishMotive() {
        final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(TopologyGrammar.MOTIVE_5,
                pivots(10, 20, 14, 26, 18, 32));

        assertThat(analysis.status()).isEqualTo(TopologyStatus.COMPLETE);
        assertThat(analysis.direction()).isEqualTo(WaveDirection.BULLISH);
        assertThat(analysis.candidates()).hasSize(1);
        assertThat(analysis.candidates().get(0).startBarIndex()).isEqualTo(0);
        assertThat(analysis.candidates().get(0).endBarIndex()).isEqualTo(5);
    }

    @Test
    void mirrorsCompleteBearishMotive() {
        final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(TopologyGrammar.MOTIVE_5,
                pivots(SwingPivotType.HIGH, 32, 20, 26, 14, 24, 8));

        assertThat(analysis.status()).isEqualTo(TopologyStatus.COMPLETE);
        assertThat(analysis.direction()).isEqualTo(WaveDirection.BEARISH);
    }

    @Test
    void rejectsBullishWindowThatStartsWithHigh() {
        final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(TopologyGrammar.MOTIVE_5,
                pivots(SwingPivotType.HIGH, 10, 20, 14, 26, 18, 32));

        assertThat(analysis.status()).isEqualTo(TopologyStatus.NO_MATCH);
        assertThat(analysis.candidates()).isEmpty();
    }

    @Test
    void matchesCorrectiveThreeAgainstTheDeclaredTrend() {
        final TopologyAnalysis bullishTrendCorrection = new TopologyAnalyzer().analyze(TopologyGrammar.CORRECTIVE_3,
                pivots(SwingPivotType.HIGH, 20, 12, 16, 10));
        final TopologyAnalysis bearishTrendCorrection = new TopologyAnalyzer().analyze(TopologyGrammar.CORRECTIVE_3,
                pivots(SwingPivotType.LOW, 10, 18, 14, 22));

        assertThat(bullishTrendCorrection.status()).isEqualTo(TopologyStatus.COMPLETE);
        assertThat(bullishTrendCorrection.direction()).isEqualTo(WaveDirection.BULLISH);
        assertThat(bearishTrendCorrection.status()).isEqualTo(TopologyStatus.COMPLETE);
        assertThat(bearishTrendCorrection.direction()).isEqualTo(WaveDirection.BEARISH);
    }

    @Test
    void retainsBullishCorrectiveCompletionWhenPriceStaysBelowHighOrigin() {
        final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(TopologyGrammar.CORRECTIVE_3,
                pivots(SwingPivotType.HIGH, 20, 12, 16, 10, 5));

        assertThat(analysis.status()).isEqualTo(TopologyStatus.COMPLETE);
        assertThat(analysis.direction()).isEqualTo(WaveDirection.BULLISH);
        assertThat(analysis.candidates()).extracting(TopologyCandidate::startBarIndex).containsExactly(0);
    }

    @Test
    void retainsBearishCorrectiveCompletionWhenPriceStaysAboveLowOrigin() {
        final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(TopologyGrammar.CORRECTIVE_3,
                pivots(SwingPivotType.LOW, 10, 18, 14, 22, 25));

        assertThat(analysis.status()).isEqualTo(TopologyStatus.COMPLETE);
        assertThat(analysis.direction()).isEqualTo(WaveDirection.BEARISH);
        assertThat(analysis.candidates()).extracting(TopologyCandidate::startBarIndex).containsExactly(0);
    }

    @Test
    void rejectsCorrectiveWindowUsingTheTrendDirectionOrigin() {
        final TopologyAnalyzer analyzer = new TopologyAnalyzer();

        assertThat(analyzer.analyze(TopologyGrammar.CORRECTIVE_3, pivots(SwingPivotType.LOW, 20, 12, 16, 10)).status())
                .isEqualTo(TopologyStatus.NO_MATCH);
        assertThat(analyzer.analyze(TopologyGrammar.CORRECTIVE_3, pivots(SwingPivotType.HIGH, 10, 18, 14, 22)).status())
                .isEqualTo(TopologyStatus.NO_MATCH);
    }

    @Test
    void refusesFormingClaimsFromASingleDecisiveLeg() {
        final TopologyAnalyzer analyzer = new TopologyAnalyzer();

        // 一个单独的上升趋势线符合某些市场趋势方向
        // 语法上，因此一个以“pivot”结尾的词缀不应被报告为“形成中”；
        // 否则，几乎每一个真正的非匹配项都会融入到形成过程中。
        assertThat(analyzer.analyze(TopologyGrammar.MOTIVE_5, pivots(10, 20, 15, 16, 17, 18)).status())
                .isEqualTo(TopologyStatus.NO_MATCH);
        // 一个修正性的双 ivot 窗口只有一个无意义的趋势线；
        // 它的三枢状态既稳定又可能形成合理的形态。
        assertThat(analyzer.analyze(TopologyGrammar.CORRECTIVE_3, pivots(SwingPivotType.HIGH, 20, 10, 15)).status())
                .isEqualTo(TopologyStatus.FORMING);
    }

    @Test
    void reportsFormingPrefixWhileTheStructureIsIncomplete() {
        final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(TopologyGrammar.MOTIVE_5,
                pivots(10, 20, 14, 25));

        assertThat(analysis.status()).isEqualTo(TopologyStatus.FORMING);
        assertThat(analysis.direction()).isEqualTo(WaveDirection.BULLISH);
        assertThat(analysis.formingStartBarIndex()).isEqualTo(0);
        assertThat(analysis.formingEndBarIndex()).isEqualTo(3);
        assertThat(analysis.candidates()).isEmpty();

    }

    @Test
    void rejectsFormingPrefixWithNonAlternatingPivotTypes() {
        final List<ConfirmedPivot> pivots = List.of(new ConfirmedPivot(0, 0, DoubleNum.valueOf(10), SwingPivotType.LOW),
                new ConfirmedPivot(1, 1, DoubleNum.valueOf(20), SwingPivotType.HIGH),
                new ConfirmedPivot(2, 2, DoubleNum.valueOf(14), SwingPivotType.HIGH),
                new ConfirmedPivot(3, 3, DoubleNum.valueOf(25), SwingPivotType.LOW));

        assertThat(new TopologyAnalyzer().analyze(TopologyGrammar.MOTIVE_5, pivots).status())
                .isEqualTo(TopologyStatus.NO_MATCH);
    }

    @Test
    void prefersLongestFormingSuffixBeforeChoosingDirection() {
        // “五枢轴点后缀”是一个看跌型推动浪前缀；其最后四个枢轴点也构成了一个看涨型前缀。更强的、更长的后缀会胜出。
        final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(TopologyGrammar.MOTIVE_5,
                pivots(SwingPivotType.HIGH, 30, 20, 25, 15, 22));

        assertThat(analysis.status()).isEqualTo(TopologyStatus.FORMING);
        assertThat(analysis.direction()).isEqualTo(WaveDirection.BEARISH);
    }

    @Test
    void keepsMateriallyTiedCandidatesAmbiguous() {
        final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(TopologyGrammar.MOTIVE_5,
                pivots(10, 20, 14, 26, 18, 32, 24, 40, 30, 48, 36, 19));

        assertThat(analysis.status()).isEqualTo(TopologyStatus.AMBIGUOUS);
        assertThat(analysis.candidates()).hasSize(3);
        assertThat(analysis.candidates().stream().map(TopologyCandidate::startBarIndex).sorted().toList())
                .containsExactly(2, 4, 5);
        assertThat(analysis.candidates()).extracting(TopologyCandidate::endBarIndex).doesNotContain(5);
    }

    @Test
    void prefersDisjointFormingSuffixOverAmbiguousCurrentCandidates() {
        final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(TopologyGrammar.MOTIVE_5,
                pivots(10, 20, 14, 26, 18, 32, 24, 40, 30, 48, 36, 19, 24, 30, 26, 31));

        assertThat(analysis.status()).isEqualTo(TopologyStatus.FORMING);
        assertThat(analysis.direction()).isEqualTo(WaveDirection.BULLISH);
        assertThat(analysis.formingStartBarIndex()).isEqualTo(12);
        assertThat(analysis.formingEndBarIndex()).isEqualTo(15);
        assertThat(analysis.candidates()).isEmpty();
    }

    @Test
    void skipsOverlappingLongerSuffixBeforeSelectingDisjointSuffix() {
        final List<ConfirmedPivot> history = pivots(10, 20, 14, 26, 18, 32, 24, 40, 30, 48, 20, 50, 42, 52);
        final TopologyAnalysis analysis = new TopologyAnalyzer().detectForming(TopologyGrammar.MOTIVE_5, history, 9);

        assertThat(analysis.status()).isEqualTo(TopologyStatus.FORMING);
        assertThat(analysis.direction()).isEqualTo(WaveDirection.BULLISH);
        assertThat(analysis.formingStartBarIndex()).isEqualTo(10);
        assertThat(analysis.formingEndBarIndex()).isEqualTo(13);
        assertThat(analysis.candidates()).isEmpty();
    }

    @Test
    void retiresHistoricalCandidatesBeforeDeclaringAmbiguity() {
        final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(TopologyGrammar.MOTIVE_5,
                pivots(10, 20, 14, 26, 18, 32, 40, 50, 44, 56, 48, 62));

        assertThat(analysis.status()).isEqualTo(TopologyStatus.COMPLETE);
        assertThat(analysis.direction()).isEqualTo(WaveDirection.BULLISH);
        assertThat(analysis.candidates()).extracting(TopologyCandidate::startBarIndex).containsExactly(6);
    }

    @Test
    void completesCycleFiveThreeWithMotiveAndCorrection() {
        final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(TopologyGrammar.CYCLE_5_3,
                pivots(10, 20, 14, 26, 18, 32, 22, 27, 19));

        assertThat(analysis.status()).isEqualTo(TopologyStatus.COMPLETE);
        assertThat(analysis.direction()).isEqualTo(WaveDirection.BULLISH);
        assertThat(analysis.candidates().get(0).endBarIndex()).isEqualTo(8);
    }

    @Test
    void prefersNewerReversalOverStaleInvalidation() {
        // 看跌推动浪 10 -> 32 在枢轴点 0..5 处完成，并且已被突破
        // 在枢轴点 6 处；同时，从 1 到 6 的枢轴点都完成了其下跌反转。
        final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(TopologyGrammar.MOTIVE_5,
                pivots(10, 20, 14, 26, 18, 32, 9));

        assertThat(analysis.status()).isEqualTo(TopologyStatus.COMPLETE);

        assertThat(analysis.direction()).isEqualTo(WaveDirection.BEARISH);
        assertThat(analysis.candidates()).extracting(TopologyCandidate::startBarIndex).containsExactly(1);
    }

    @Test
    void retiresStaleLoneCompletionWhenADisjointSuffixForms() {
        // 看跌推动浪 10 -> 32 在关键点 0..5 处完成上涨，并保持在高位
        // 其起源；每个重叠窗口在枢轴点 6 处因错误定价 LOW 而变得不完整，因此“完成”是唯一的存活候选。之后不连续的后缀 6..9
        // 仍然形成了一个新的看涨前缀，必须取代过时的“完成”。
        final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(TopologyGrammar.MOTIVE_5,
                pivots(10, 20, 14, 26, 18, 32, 40, 44, 38, 46));

        assertThat(analysis.status()).isEqualTo(TopologyStatus.FORMING);
        assertThat(analysis.direction()).isEqualTo(WaveDirection.BULLISH);
        assertThat(analysis.formingStartBarIndex()).isEqualTo(6);
        assertThat(analysis.formingEndBarIndex()).isEqualTo(9);
        assertThat(analysis.candidates()).isEmpty();
    }

    @Test
    void prefersDisjointFormingSuffixOverRetainedCurrentCompletion() {
        final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(TopologyGrammar.MOTIVE_5,
                pivots(10, 20, 14, 26, 18, 32, 40, 50, 44, 56, 48, 62, 70, 80, 74, 86));

        assertThat(analysis.status()).isEqualTo(TopologyStatus.FORMING);
        assertThat(analysis.direction()).isEqualTo(WaveDirection.BULLISH);
        assertThat(analysis.formingStartBarIndex()).isEqualTo(12);
        assertThat(analysis.formingEndBarIndex()).isEqualTo(15);
        assertThat(analysis.candidates()).isEmpty();
    }

    @Test
    void invalidatesWhenALaterPivotBreachesTheOrigin() {
        // 看跌推动浪 10 -> 32 在拐点 0..5 处完成；之后
        // 7 点的支撑位突破了原位置，但并未完成反转。
        final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(TopologyGrammar.MOTIVE_5,
                pivots(10, 20, 14, 26, 18, 32, 35, 9));

        assertThat(analysis.status()).isEqualTo(TopologyStatus.INVALIDATED);
    }

    @Test
    void invalidatesWhenALaterHighCrossesBelowTheBullishOrigin() {
        // 看跌推动浪 10 -> 32 在枢轴点 0..5 上完成；之后的高点
        // 尽管不是低枢轴点，9 这个数字仍然在原点以下。
        final TopologyAnalysis analysis = new TopologyAnalyzer().analyze(TopologyGrammar.MOTIVE_5,
                pivots(10, 20, 14, 26, 18, 32, 35, 30, 35, 9));

        assertThat(analysis.status()).isNotEqualTo(TopologyStatus.COMPLETE);
        assertThat(analysis.status()).isEqualTo(TopologyStatus.INVALIDATED);
        assertThat(analysis.candidates()).isEmpty();
        assertThat(analysis.explanation()).contains("BULLISH", "spanning bars 0-5");
    }

    @Test
    void emitsInvalidationOnlyWhenTheBreachPivotBecomesConfirmed() {
        final PivotHistory history = PivotHistory.of(pivots(10, 20, 14, 26, 18, 32, 35, 9));
        final TopologyAnalyzer analyzer = new TopologyAnalyzer();

        assertThat(analyzer.analyze(TopologyGrammar.MOTIVE_5, history, 5).status()).isEqualTo(TopologyStatus.COMPLETE);
        assertThat(analyzer.analyze(TopologyGrammar.MOTIVE_5, history, 6).status()).isEqualTo(TopologyStatus.COMPLETE);
        assertThat(analyzer.analyze(TopologyGrammar.MOTIVE_5, history, 7).status())
                .isEqualTo(TopologyStatus.INVALIDATED);
        assertThat(analyzer.analyze(TopologyGrammar.MOTIVE_5, history, 8).status())
                .isNotEqualTo(TopologyStatus.INVALIDATED);
    }

    @Test
    void isDeterministicAcrossRepeatedEvaluations() {
        final List<ConfirmedPivot> history = pivots(10, 20, 14, 26, 18, 32, 24, 40, 30, 48, 36, 19);
        final TopologyAnalysis first = new TopologyAnalyzer().analyze(TopologyGrammar.MOTIVE_5, history);
        final TopologyAnalysis second = new TopologyAnalyzer().analyze(TopologyGrammar.MOTIVE_5, history);

        assertThat(second).isEqualTo(first);
    }

    @Test
    void respectsAsOfViewsSoUnconfirmedPivotsAreInvisible() {
        final PivotHistory history = PivotHistory
                .of(List.of(new ConfirmedPivot(0, 0, DoubleNum.valueOf(10), SwingPivotType.LOW),
                        new ConfirmedPivot(1, 1, DoubleNum.valueOf(20), SwingPivotType.HIGH),
                        new ConfirmedPivot(2, 7, DoubleNum.valueOf(14), SwingPivotType.LOW)));
        final TopologyAnalyzer analyzer = new TopologyAnalyzer();

        final TopologyAnalysis beforeAnySecondPivot = analyzer.analyze(TopologyGrammar.MOTIVE_5, history, 0);
        final TopologyAnalysis midFormation = analyzer.analyze(TopologyGrammar.MOTIVE_5, history, 6);
        final TopologyAnalysis afterConfirmation = analyzer.analyze(TopologyGrammar.MOTIVE_5, history, 7);

        assertThat(beforeAnySecondPivot.status()).isEqualTo(TopologyStatus.INSUFFICIENT_HISTORY);
        // 两个可见的枢轴固定着一条腿，这条腿符合某种语法规则——但不足以称为“形成”。
        assertThat(midFormation.status()).isEqualTo(TopologyStatus.NO_MATCH);
        assertThat(afterConfirmation.status()).isEqualTo(TopologyStatus.FORMING);
        assertThat(afterConfirmation.direction()).isEqualTo(WaveDirection.BULLISH);
    }

    @Test
    void rejectsDegenerateHistoryBounds() {
        assertThrows(IllegalArgumentException.class, () -> new TopologyAnalyzer(1));
    }

    private static List<ConfirmedPivot> pivots(final double... prices) {
        return pivots(SwingPivotType.LOW, prices);
    }

    private static List<ConfirmedPivot> pivots(final SwingPivotType firstType, final double... prices) {
        final List<ConfirmedPivot> result = new ArrayList<>(prices.length);
        final SwingPivotType alternateType = firstType == SwingPivotType.LOW ? SwingPivotType.HIGH : SwingPivotType.LOW;
        for (int i = 0; i < prices.length; i++) {
            final SwingPivotType type = i % 2 == 0 ? firstType : alternateType;
            result.add(new ConfirmedPivot(i, i, DoubleNum.valueOf(prices[i]), type));
        }
        return result;
    }
}
