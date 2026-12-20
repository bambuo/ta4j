/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.research;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import java.util.ConcurrentModificationException;
import java.math.MathContext;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBar;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.bars.TimeBarBuilder;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.DoubleNum;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.NumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.research.ParameterResearch.CandidateValidator;
import org.ta4j.core.research.ParameterResearch.Direction;
import org.ta4j.core.research.ParameterResearch.EvaluatedCandidate;
import org.ta4j.core.research.ParameterResearch.GeneticSettings;
import org.ta4j.core.research.ParameterResearch.ParameterDomain;
import org.ta4j.core.research.ParameterResearch.ParameterNormalizer;
import org.ta4j.core.research.ParameterResearch.ParameterResearchReport;
import org.ta4j.core.research.ParameterResearch.ParameterSet;
import org.ta4j.core.research.ParameterResearch.ParameterValue;
import org.ta4j.core.research.ParameterResearch.RankedCandidate;
import org.ta4j.core.research.ParameterResearch.ResearchWindow;
import org.ta4j.core.research.ParameterResearch.RunCounts;
import org.ta4j.core.research.ParameterResearch.SearchPlan;
import org.ta4j.core.research.ParameterResearch.SwarmSettings;
import org.ta4j.core.research.ParameterResearch.TerminationReason;

class ParameterResearchTest {

    private static BarSeries series(double... closes) {
        return new MockBarSeriesBuilder().withData(closes).build();
    }

    private static ParameterResearch.CandidateStage<Integer> sumGridBuilder(BarSeries series, int budget) {
        return ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .integer("b", 3, 4)
                .candidate((window, parameters) -> parameters.intValue("a") + parameters.intValue("b"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.grid(budget));
    }

    private static ParameterResearch.CandidateStage<Integer> holdoutConfigBuilder(BarSeries series) {
        return ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate((window, parameters) -> 1)
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(series.numFactory().numOf(candidate)))
                .search(SearchPlan.grid(2));
    }

    @Test
    void builderRequiresDomainsCandidateObjectiveAndPlan() {
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearch.CandidateStage<Integer> noDomains = ParameterResearch.<Integer>builder(series)
                .candidate((window, parameters) -> 1)
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(series.numFactory().numOf(candidate)))
                .search(SearchPlan.grid(4));
        assertThrows(IllegalStateException.class, noDomains::run);
        ParameterResearch.CandidateStage<Integer> noObjective = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate((window, parameters) -> 1)
                .search(SearchPlan.grid(4));
        assertThrows(IllegalStateException.class, noObjective::run);

        ParameterResearch.CandidateStage<Integer> noPlan = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate((window, parameters) -> 1)
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(series.numFactory().numOf(candidate)));
        assertThrows(IllegalStateException.class, noPlan::run);
    }

    @Test
    void builderRejectsEmptySeries() {
        BarSeries empty = series();
        assertThrows(IllegalStateException.class, () -> sumGridBuilder(empty, 4).run());
    }

    @Test
    void builderRejectsDuplicateDomainNames() {
        ParameterResearch.Builder<Integer> builder = ParameterResearch.<Integer>builder(series(1d, 2d))
                .integer("a", 1, 2);
        assertThrows(IllegalArgumentException.class, () -> builder.integer("a", 3, 4));
    }

    @Test
    void domainsRejectInvalidDefinitions() {
        assertThrows(IllegalArgumentException.class, () -> ParameterDomain.integer("", 1, 2));
        assertThrows(IllegalArgumentException.class, () -> ParameterDomain.integer("a", 1, 2, 0));
        assertThrows(IllegalArgumentException.class, () -> ParameterDomain.integer("a", 3, 2));
        assertThrows(IllegalArgumentException.class, () -> ParameterDomain.decimal("a", 1d, 2d, 0d));
        assertThrows(IllegalArgumentException.class, () -> ParameterDomain.decimal("a", Double.NaN, 2d, 1d));
        assertThrows(IllegalArgumentException.class, () -> ParameterDomain.categorical("a"));
        assertThrows(IllegalArgumentException.class, () -> ParameterDomain.categorical("a", "x", " "));
        assertThrows(IllegalArgumentException.class, () -> ParameterDomain.categorical("a", "x", "x", "y"));
    }

    @Test
    void searchPlanRejectsNonPositiveBudgets() {
        assertThrows(IllegalArgumentException.class, () -> SearchPlan.grid(0));
        assertThrows(IllegalArgumentException.class, () -> SearchPlan.genetic(-1, 42L));
        assertThrows(IllegalArgumentException.class, () -> SearchPlan.particleSwarm(0, 42L));
    }

    @Test
    void searchPlanRejectsSettingsItsEngineNeverReads() {
        GeneticSettings genetic = GeneticSettings.defaults();
        SwarmSettings swarm = SwarmSettings.defaults();
        assertThrows(IllegalArgumentException.class, () -> new SearchPlan(SearchPlan.Kind.GRID, 4, 7L, null, null));
        assertThrows(IllegalArgumentException.class, () -> new SearchPlan(SearchPlan.Kind.GRID, 4, 0L, genetic, null));
        assertThrows(IllegalArgumentException.class, () -> new SearchPlan(SearchPlan.Kind.GRID, 4, 0L, null, swarm));
        assertThrows(IllegalArgumentException.class,
                () -> new SearchPlan(SearchPlan.Kind.GENETIC, 4, 1L, genetic, swarm));
        assertThrows(IllegalArgumentException.class,
                () -> new SearchPlan(SearchPlan.Kind.PARTICLE_SWARM, 4, 1L, genetic, swarm));
    }

    @Test
    void runCountsRejectNegativeAccounting() {
        assertThrows(IllegalArgumentException.class, () -> new RunCounts(-1L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new RunCounts(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new RunCounts(1L, 1L, 1L, 1L, 1L, 1L, 1L, 1L, 1L, 1, -1));
    }

    @Test
    void rankedCandidateRejectsImpossibleStates() {
        ParameterSet set = new ParameterSet(List.of(new ParameterValue("x", "5", false, "")));
        Num score = DecimalNum.valueOf(1);
        assertThat(
                new RankedCandidate(set.stableId(), set, 1, null, score, null, null, Map.of(), Map.of()).trainingRank())
                .isEqualTo(1);
        assertThrows(IllegalArgumentException.class,
                () -> new RankedCandidate("other", set, 1, null, score, null, null, Map.of(), Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new RankedCandidate(set.stableId(), set, 0, null, score, null, null, Map.of(), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new RankedCandidate(set.stableId(), set, 1, 0, score, score,
                score.minus(score), Map.of(), Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new RankedCandidate(set.stableId(), set, 1, 1, score, null, null, Map.of(), Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new RankedCandidate(set.stableId(), set, 1, 1, score, score, null, Map.of(), Map.of()));
    }

    private static RankedCandidate rankedRow(int trainingRank) {
        ParameterSet set = new ParameterSet(List.of(new ParameterValue("x", "5", false, "")));
        return new RankedCandidate(set.stableId(), set, trainingRank, null, DecimalNum.valueOf(1), null, null, Map.of(),
                Map.of());
    }

    @Test
    void reportRejectsFactuallyInconsistentCarriers() {
        BarSeries series = series(1d, 2d, 3d);
        ResearchWindow window = new ResearchWindow(series, 0, 2, ResearchWindow.WindowPhase.TRAINING, "train");
        assertThrows(IllegalArgumentException.class, () -> report(window, Optional.empty(), 0, List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> report(window, Optional.empty(), 1, List.of(rankedRow(1), rankedRow(2))));
        assertThrows(IllegalArgumentException.class,
                () -> report(window, Optional.empty(), 2, List.of(rankedRow(2), rankedRow(1))));
        RankedCandidate holdoutRow = new RankedCandidate(
                new ParameterSet(List.of(new ParameterValue("x", "5", false, ""))).stableId(),
                new ParameterSet(List.of(new ParameterValue("x", "5", false, ""))), 1, 1, DecimalNum.valueOf(1),
                DecimalNum.valueOf(2), DecimalNum.valueOf(1), Map.of(), Map.of());
        ResearchWindow holdout = new ResearchWindow(series(1d), 0, 0, ResearchWindow.WindowPhase.HOLDOUT, "holdout");
        assertThrows(IllegalArgumentException.class,
                () -> report(window, Optional.empty(), 1, List.of(rankedRow(1)), List.of(holdoutRow)));
        assertThrows(IllegalArgumentException.class,
                () -> report(window, Optional.of(holdout), 1, List.of(rankedRow(1)), List.of(rankedRow(1))));
        assertThrows(IllegalArgumentException.class,
                () -> report(window, Optional.of(holdout), 1, List.of(rankedRow(1)), List.of(holdoutRow), -1L));
    }

    private static ParameterResearchReport report(ResearchWindow window, Optional<ResearchWindow> holdout, int topK,
            List<RankedCandidate> trainingLeaderboard) {
        return report(window, holdout, topK, trainingLeaderboard, List.of());
    }

    private static ParameterResearchReport report(ResearchWindow window, Optional<ResearchWindow> holdout, int topK,
            List<RankedCandidate> trainingLeaderboard, List<RankedCandidate> holdoutLeaderboard) {
        return report(window, holdout, topK, trainingLeaderboard, holdoutLeaderboard, 1L);
    }

    private static ParameterResearchReport report(ResearchWindow window, Optional<ResearchWindow> holdout, int topK,
            List<RankedCandidate> trainingLeaderboard, List<RankedCandidate> holdoutLeaderboard,
            long elapsedEvaluationNanos) {
        return new ParameterResearchReport("dataset", SearchPlan.grid(topK == 0 ? 1 : topK), "objective", window,
                holdout, topK, trainingLeaderboard, holdoutLeaderboard, TerminationReason.SEARCH_SPACE_EXHAUSTED,
                new RunCounts(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0, 0), List.of(), elapsedEvaluationNanos, 0L,
                List.of());
    }

    @Test
    void gridIteratesDeclarationOrderAndExhausts() {
        BarSeries series = series(1d, 2d, 3d);
        List<int[]> evaluated = new ArrayList<>();
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .bool("flag")
                .candidate(
                        (window, parameters) -> parameters.intValue("a") + (parameters.booleanValue("flag") ? 10 : 0))
                .maximize((candidate, window) -> {
                    evaluated.add(
                            new int[] { window.series().numFactory().numOf(candidate).intValue(), window.barCount() });
                    return ParameterResearch.ObjectiveEvaluation.of(window.series().numFactory().numOf(candidate));
                })
                .search(SearchPlan.grid(4))
                .run();

        assertThat(report.terminationReason()).isEqualTo(TerminationReason.SEARCH_SPACE_EXHAUSTED);
        assertThat(report.counts().attempted()).isEqualTo(4);
        assertThat(report.counts().budgetRemaining()).isEqualTo(0);
        assertThat(evaluated).hasSize(4);
        assertThat(evaluated.stream().map(pair -> pair[0])).containsExactly(1, 11, 2, 12);
    }

    @Test
    void gridBudgetTruncationReportsBudgetExhaustion() {
        ParameterResearchReport report = sumGridBuilder(series(1d, 2d, 3d), 3).run();
        assertThat(report.terminationReason()).isEqualTo(TerminationReason.EVALUATION_BUDGET_EXHAUSTED);
        assertThat(report.counts().attempted()).isEqualTo(3);
        assertThat(report.counts().budgetRemaining()).isEqualTo(0);
        assertThat(report.trainingLeaderboard()).hasSize(3);
    }

    @Test
    void failedObjectiveEvaluationsRankBelowValidAndAreReported() {
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 3)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> candidate == 2 ? ParameterResearch.ObjectiveEvaluation.failed("skip")
                        : ParameterResearch.ObjectiveEvaluation.of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.grid(3))
                .run();

        assertThat(report.counts().attempted()).isEqualTo(3);
        assertThat(report.counts().failed()).isEqualTo(1);
        assertThat(report.counts().successful()).isEqualTo(2);
        assertThat(report.failedEvaluations()).hasSize(1);
        assertThat(report.failedEvaluations().get(0).reason()).isEqualTo("skip");
        assertThat(report.trainingLeaderboard()).hasSize(2);
        assertThat(report.trainingLeaderboard().get(0).parameters().intValue("a")).isEqualTo(3);
    }

    @Test
    void allFailedEvaluationsReportNoValidCandidates() {
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation.failed("always"))
                .search(SearchPlan.grid(2))
                .run();

        assertThat(report.terminationReason()).isEqualTo(TerminationReason.NO_VALID_CANDIDATES);
        assertThat(report.trainingLeaderboard()).isEmpty();
        assertThat(report.counts().successful()).isEqualTo(0);
    }

    @Test
    void nonFiniteObjectiveScoreKeepsReportedMetrics() {
        // 一个有效状态的结果，其得分不是有限的，将被转换为
        // 失败的评估；目标报告中提到的指标必须保持关联，以便进行诊断，而不是在转换过程中被丢弃。
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation.of(NaN.NaN,
                        Map.of("acc", series.numFactory().numOf(0.5))))
                .search(SearchPlan.grid(2))
                .run();

        assertThat(report.failedEvaluations()).hasSize(2);
        assertThat(report.failedEvaluations().get(0).metrics()).containsEntry("acc", series.numFactory().numOf(0.5));
    }

    @Test
    void validatorRejectionsDoNotConsumeBudget() {
        BarSeries series = series(1d, 2d, 3d);
        CandidateValidator validator = parameters -> {
            if (parameters.intValue("a") == 2) {
                throw new IllegalArgumentException("value 2 is forbidden");
            }
        };
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 4)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .validate(validator)
                .search(SearchPlan.grid(4))
                .run();

        assertThat(report.counts().rejected()).isEqualTo(1);
        assertThat(report.counts().attempted()).isEqualTo(3);
        assertThat(report.terminationReason()).isEqualTo(TerminationReason.SEARCH_SPACE_EXHAUSTED);
    }

    @Test
    void repairedCandidatesRankBelowUnrepairedWithEqualScores() {
        // 在规范化（后归一化）身份的情况下，一个提案与另一个候选项的数值发生冲突。
        // 而不是将其加倍；在得分相同的不同候选项中，已修复的候选项仍然排名低于未修复的候选项。
        BarSeries series = series(1d, 2d, 3d);
        ParameterNormalizer normalizer = (data, name, value) -> {
            if ("1".equals(value)) {
                return new ParameterValue(name, "5", true, "clamped");
            }
            return new ParameterValue(name, value, false, "");
        };
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 5)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().one()))
                .normalize(normalizer)
                .search(SearchPlan.grid(5))
                .run();

        assertThat(report.counts().repaired()).isEqualTo(1);
        assertThat(report.trainingLeaderboard()).hasSize(4);
        RankedCandidate top = report.trainingLeaderboard().get(0);
        RankedCandidate bottom = report.trainingLeaderboard().get(3);
        assertThat(top.parameters().repairCount()).isEqualTo(0);
        assertThat(bottom.parameters().intValue("a")).isEqualTo(5);
        assertThat(bottom.parameters().repairCount()).isEqualTo(1);
        assertThat(bottom.parameters().repairs()).containsEntry("a", "clamped");
    }

    @Test
    void nonCanonicalNormalizerOutputCollapsesOntoDeclaredCandidate() {
        // 规范化器可能会以非规范化的字符串形式输出声明的值（例如用“05”而不是“5”表示）。运行身份操作必须输出声明的规范值，因此修复过程会针对相同的逻辑候选项进行去重处理，而不是在两个键下重复计算。
        BarSeries series = series(1d, 2d, 3d);
        ParameterNormalizer normalizer = (data, name, value) -> "1".equals(value)
                ? new ParameterValue(name, "05", true, "padded")
                : new ParameterValue(name, value, false, "");
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 5)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .normalize(normalizer)
                .search(SearchPlan.grid(5))
                .run();

        assertThat(report.counts().attempted()).isEqualTo(4);
        assertThat(report.counts().repaired()).isEqualTo(1);
        assertThat(report.counts().duplicate()).isEqualTo(1);
        assertThat(report.trainingLeaderboard()).hasSize(4);
        RankedCandidate top = report.trainingLeaderboard().get(0);
        assertThat(top.parameters().value("a")).isEqualTo("5");
        assertThat(top.parameters().repairCount()).isEqualTo(1);
    }

    @Test
    void normalizerRenamingValueRejectsProposal() {
        BarSeries series = series(1d, 2d, 3d);
        ParameterNormalizer normalizer = (data, name, value) -> new ParameterValue("other", value, false, "");
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 3)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .normalize(normalizer)
                .search(SearchPlan.grid(3))
                .run();

        assertThat(report.counts().rejected()).isEqualTo(3);
        assertThat(report.counts().attempted()).isEqualTo(0);
        assertThat(report.terminationReason()).isEqualTo(TerminationReason.NO_VALID_CANDIDATES);
    }

    @Test
    void equalScoresBreakTiesByEvaluationOrder() {
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 3)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(1)))
                .search(SearchPlan.grid(3))
                .run();

        assertThat(report.trainingLeaderboard().get(0).parameters().intValue("a")).isEqualTo(1);
        assertThat(report.trainingLeaderboard().get(1).parameters().intValue("a")).isEqualTo(2);
        assertThat(report.trainingLeaderboard().get(2).parameters().intValue("a")).isEqualTo(3);
    }

    @Test
    void geneticSearchIsSeededAndDeterministic() {
        BarSeries series = series(1d, 2d, 3d, 4d);
        ParameterResearchReport first = runGenetic(series, 42L);
        ParameterResearchReport second = runGenetic(series, 42L);
        List<String> firstIds = first.trainingLeaderboard().stream().map(RankedCandidate::candidateId).toList();
        List<String> secondIds = second.trainingLeaderboard().stream().map(RankedCandidate::candidateId).toList();
        assertThat(secondIds).isEqualTo(firstIds);
        assertThat(
                second.trainingLeaderboard().stream().map(RankedCandidate::trainingScore).map(Num::toString).toList())
                .isEqualTo(first.trainingLeaderboard()
                        .stream()
                        .map(RankedCandidate::trainingScore)
                        .map(Num::toString)
                        .toList());
    }

    @Test
    void geneticSearchRespectsExactBudget() {
        ParameterResearchReport report = runGenetic(series(1d, 2d, 3d, 4d), 7L);
        assertThat(report.counts().attempted()).isEqualTo(10);
        assertThat(report.counts().budgetRemaining()).isEqualTo(0);
        assertThat(report.terminationReason()).isEqualTo(TerminationReason.EVALUATION_BUDGET_EXHAUSTED);
    }

    @Test
    void geneticSearchHonorsIterationLimit() {
        BarSeries series = series(1d, 2d, 3d, 4d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 10)
                .integer("b", 1, 10)
                .candidate((window, parameters) -> parameters.intValue("a") + parameters.intValue("b"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.genetic(200, 3L))
                .maxIterations(2)
                .run();

        assertThat(report.terminationReason()).isEqualTo(TerminationReason.ITERATION_LIMIT);
        assertThat(report.counts().iterationsCompleted()).isEqualTo(2);
        assertThat(report.counts().attempted()).isGreaterThanOrEqualTo(50).isLessThanOrEqualTo(100);
    }

    @Test
    void geneticSearchHonorsNoImprovementLimit() {
        BarSeries series = series(1d, 2d, 3d, 4d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 100)
                .integer("b", 1, 100)
                .candidate((window, parameters) -> parameters.intValue("a") + parameters.intValue("b"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.genetic(1000, 5L, new ParameterResearch.GeneticSettings(10, 1, 2, 0.9, 0.1)))
                .noImprovementIterations(1)
                .run();

        assertThat(report.terminationReason()).isEqualTo(TerminationReason.NO_IMPROVEMENT);
        assertThat(report.counts().iterationsCompleted()).isGreaterThanOrEqualTo(2);
        assertThat(report.counts().attempted()).isGreaterThanOrEqualTo(10)
                .isLessThanOrEqualTo(10L * report.counts().iterationsCompleted());
    }

    @Test
    void particleSwarmRejectsNonNumericDomainsBeforeEvaluation() {
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearch.CandidateStage<Integer> builder = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 5)
                .bool("flag")
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.particleSwarm(10, 1L));
        assertThrows(IllegalArgumentException.class, builder::run);
    }

    @Test
    void particleSwarmRespectsExactBudget() {
        BarSeries series = series(1d, 2d, 3d, 4d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .decimal("a", 0d, 1d, 0.25d)
                .decimal("b", 0d, 1d, 0.25d)
                .candidate((window, parameters) -> (int) Math.round(parameters.decimalValue("a") * 10))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.particleSwarm(12, 9L))
                .run();

        assertThat(report.counts().attempted()).isEqualTo(12);
        assertThat(report.counts().budgetRemaining()).isEqualTo(0);
    }

    @Test
    void particleSwarmCollisionsProduceDuplicateCounts() {
        BarSeries series = series(1d, 2d, 3d, 4d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .integer("b", 1, 2)
                .candidate((window, parameters) -> parameters.intValue("a") + parameters.intValue("b"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.particleSwarm(100, 11L))
                .run();

        assertThat(report.counts().duplicate()).isGreaterThan(0);
        assertThat(report.counts().cached()).isEqualTo(report.counts().duplicate());
        assertThat(report.counts().attempted()).isLessThanOrEqualTo(100);
    }

    @Test
    void targetScoreTerminatesGridSearch() {
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 5)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.grid(5))
                .targetScore(series.numFactory().numOf(2))
                .run();

        assertThat(report.terminationReason()).isEqualTo(TerminationReason.TARGET_SCORE_REACHED);
        assertThat(report.counts().attempted()).isEqualTo(2);
    }

    @Test
    void targetScoreTerminatesGeneticSearch() {
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 5)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.genetic(100, 11L))
                .targetScore(series.numFactory().numOf(3))
                .run();

        assertThat(report.terminationReason()).isEqualTo(TerminationReason.TARGET_SCORE_REACHED);
        assertThat(report.counts().attempted()).isLessThanOrEqualTo(5);
    }

    @Test
    void targetScoreTerminatesParticleSwarmSearch() {
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 5)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.particleSwarm(100, 11L))
                .targetScore(series.numFactory().numOf(3))
                .run();

        assertThat(report.terminationReason()).isEqualTo(TerminationReason.TARGET_SCORE_REACHED);
        assertThat(report.counts().attempted()).isLessThanOrEqualTo(50);
    }

    @Test
    void targetScoreRejectsNonFiniteValues() {
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearch.CandidateStage<Integer> builder = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 5)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)));

        assertThrows(IllegalArgumentException.class, () -> builder.targetScore(NaN.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> builder.targetScore(DoubleNum.valueOf(Double.POSITIVE_INFINITY)));
        assertThrows(IllegalArgumentException.class,
                () -> builder.targetScore(DoubleNum.valueOf(Double.NEGATIVE_INFINITY)));
    }

    @Test
    void holdoutSplitsWindowsAndRebuildsIndependently() {
        BarSeries series = series(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 3)
                .integer("b", 1, 2)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> window.phase() == ResearchWindow.WindowPhase.TRAINING
                        ? ParameterResearch.ObjectiveEvaluation.of(window.series().numFactory().numOf(1))
                        : ParameterResearch.ObjectiveEvaluation.of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.grid(10))
                .holdoutBarCount(5)
                .topK(3)
                .run();

        assertThat(report.trainingWindow().barCount()).isEqualTo(15);
        assertThat(report.holdoutWindow()).isPresent();
        assertThat(report.holdoutWindow().get().barCount()).isEqualTo(5);
        assertThat(report.holdoutWindow().get().phase()).isEqualTo(ResearchWindow.WindowPhase.HOLDOUT);

        List<RankedCandidate> training = report.trainingLeaderboard();
        assertThat(training).hasSize(3);
        assertThat(training.stream().map(RankedCandidate::holdoutRank)).containsExactlyInAnyOrder(1, 2, 3);

        RankedCandidate holdoutWinner = report.holdoutLeaderboard().get(0);
        assertThat(holdoutWinner.holdoutRank()).isEqualTo(1);
        assertThat(holdoutWinner.trainingScore().intValue()).isEqualTo(1);

        RankedCandidate rebuilt = training.stream()
                .filter(row -> row.candidateId().equals(holdoutWinner.candidateId()))
                .findFirst()
                .orElseThrow();
        assertThat(rebuilt.holdoutScore().intValue()).isEqualTo(2);
        assertThat(rebuilt.scoreDelta().intValue()).isEqualTo(1);
        assertThat(report.counts().attempted()).isEqualTo(6);
        assertThat(report.counts().holdoutAttempted()).isEqualTo(3);
        assertThat(report.counts().budgetRemaining()).isEqualTo(1);
    }

    @Test
    void holdoutConfigurationValidation() {
        BarSeries series = series(1d, 2d, 3d, 4d, 5d);
        assertThrows(IllegalArgumentException.class, () -> holdoutConfigBuilder(series).holdoutFraction(0d));
        assertThrows(IllegalArgumentException.class, () -> holdoutConfigBuilder(series).holdoutFraction(1d));
        assertThrows(IllegalArgumentException.class, () -> holdoutConfigBuilder(series).holdoutFraction(Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> holdoutConfigBuilder(series).holdoutFraction(0.5d).holdoutBarCount(2));
        assertThrows(IllegalArgumentException.class, () -> holdoutConfigBuilder(series).holdoutBarCount(0));
        assertThrows(IllegalArgumentException.class, () -> holdoutConfigBuilder(series).holdoutBarCount(5).run());
    }

    @Test
    void holdoutReservationFailsFastWhenBudgetCannotCoverTopK() {
        // 默认 topK（10）超出网格预算：该预订没有进行训练评估，因此在搜索之前必须失败。
        BarSeries series = series(1d, 2d, 3d, 4d, 5d);
        assertThrows(IllegalArgumentException.class,
                () -> holdoutConfigBuilder(series).holdoutBarCount(2).search(SearchPlan.grid(3)).run());
        // 精确相等也不适合用于训练评估。
        assertThrows(IllegalArgumentException.class,
                () -> holdoutConfigBuilder(series).holdoutBarCount(2).search(SearchPlan.grid(3)).topK(3).run());
    }

    @Test
    void holdoutRebuildConsumesReservedBudgetAndReportsIt() {
        // 预算 3 = 2 次训练尝试（1 到 2 次中的一次）+ 1 个保留的待处理案例
        // 评估：总目标调用数正好等于预算，并且
        // 报告将训练尝试与保留样本尝试分开显示。
        BarSeries series = series(1d, 2d, 3d, 4d, 5d);
        ParameterResearchReport report = holdoutConfigBuilder(series).holdoutBarCount(2)
                .search(SearchPlan.grid(3))
                .topK(1)
                .run();

        assertThat(report.terminationReason()).isEqualTo(TerminationReason.SEARCH_SPACE_EXHAUSTED);
        assertThat(report.counts().attempted()).isEqualTo(2);
        assertThat(report.counts().holdoutAttempted()).isEqualTo(1);
        assertThat(report.counts().budgetRemaining()).isEqualTo(0);
        assertThat(report.holdoutLeaderboard()).hasSize(1);
    }

    @Test
    void holdoutRebuildTimeCountsTowardElapsedEvaluationNanos() {
        // 目标只有在 2 分钟的时间窗口内才会停滞不前；在 3
        // 分钟的时间窗口内进行训练则毫无意义。如果重建路径不再增加候选/目标时间，elapsedEvaluationNanos
        // 将保持在仅训练的水平，此时该断言将不成立。
        BarSeries series = series(1d, 2d, 3d, 4d, 5d);
        ParameterResearchReport report = holdoutConfigBuilder(series).maximize((candidate, window) -> {
            if (window.series().getBarCount() == 2) {
                try {
                    Thread.sleep(20);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            return ParameterResearch.ObjectiveEvaluation.of(series.numFactory().numOf(candidate));
        }).holdoutBarCount(2).search(SearchPlan.grid(3)).topK(1).run();

        assertThat(report.counts().holdoutAttempted()).isEqualTo(1);
        assertThat(report.elapsedEvaluationNanos()).isGreaterThanOrEqualTo(10_000_000L);
    }

    @Test
    void objectiveMetricsPropagateToLeaderboard() {
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> {
                    Num score = window.series().numFactory().numOf(candidate);
                    Map<String, Num> metrics = new LinkedHashMap<>();
                    metrics.put("double", score.multipliedBy(window.series().numFactory().numOf(2)));
                    return ParameterResearch.ObjectiveEvaluation.of(score, metrics);
                })
                .search(SearchPlan.grid(2))
                .run();

        assertThat(report.trainingLeaderboard().get(0).trainingMetrics()).containsKey("double");
        assertThat(report.trainingLeaderboard().get(0).trainingMetrics().get("double").intValue()).isEqualTo(4);
    }

    @Test
    void callbackMutationOfObjectiveDoesNotAlterRunningSearch() {
        // 一个回调会保留构建器并对其进行修改，但不得改变已进行的运行的目标：第一次评估（候选项 0）将构建器替换为不同的目标和方向，但正在运行的搜索过程仍然保留在
        // run() 开始时的快照，因此排行榜仍然反映原始状态。
        // 以候选 4 为最高目标，最大化目标。
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearch.CandidateStage<Integer> builder = ParameterResearch.<Integer>builder(series)
                .integer("a", 0, 4)
                .candidate((window, parameters) -> parameters.intValue("a"));
        builder.maximize((candidate, window) -> {
            if (candidate == 0) {
                builder.minimize((c, w) -> ParameterResearch.ObjectiveEvaluation.of(series.numFactory().numOf(c)));
            }
            return ParameterResearch.ObjectiveEvaluation.of(series.numFactory().numOf(candidate));
        }).search(SearchPlan.grid(5));

        ParameterResearchReport report = builder.run();

        assertThat(report.trainingLeaderboard().get(0).parameters().intValue("a")).isEqualTo(4);
        assertThat(report.counts().attempted()).isEqualTo(5);
    }

    @Test
    void candidateRebindingIsRejected() {
        // 在绑定第二个工厂时保留第一个 CandidateStage，可以让两个阶段修改相同的目标字段，并能在 run()内部连接一个
        // ClassCastException。构建器必须拒绝第二次绑定，这样工厂（以及每个阶段的候选类型）就能在工作流中保持固定不变。
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearch.Builder<Integer> builder = ParameterResearch.<Integer>builder(series).integer("a", 1, 2);
        builder.candidate((window, parameters) -> parameters.intValue("a"));

        assertThrows(IllegalStateException.class,
                () -> builder.candidate((window, parameters) -> parameters.intValue("a") + 1));
    }

    @Test
    void topKWarningWhenFewerValidCandidatesThanRequested() {
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = sumGridBuilder(series, 2).topK(5).run();
        assertThat(report.trainingLeaderboard()).hasSize(2);
        assertThat(report.warnings()).anyMatch(warning -> warning.contains("topK"));
    }

    @Test
    void trainingWindowIsolationLeakageControl() {
        double[] data = new double[20];
        for (int i = 0; i < data.length; i++) {
            data[i] = i;
        }
        BarSeries series = series(data);
        List<Double> observedCloses = new ArrayList<>();
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> {
                    assertThat(window.series().getBarCount()).isEqualTo(window.barCount());
                    if (window.phase() == ParameterResearch.ResearchWindow.WindowPhase.TRAINING) {
                        observedCloses.add(window.series().getBar(window.barCount() - 1).getClosePrice().doubleValue());
                    }
                    return ParameterResearch.ObjectiveEvaluation.of(window.series().numFactory().numOf(candidate));
                })
                .search(SearchPlan.grid(4))
                .holdoutBarCount(5)
                .topK(2)
                .run();

        assertThat(report.trainingWindow().barCount()).isEqualTo(15);
        assertThat(observedCloses).isNotEmpty();
        assertThat(observedCloses).allMatch(value -> value <= 14d);
        assertThat(observedCloses).contains(14d);
    }

    @Test
    void datasetRevisionFailsTheRun() {
        BarSeries series = series(1d, 2d, 3d, 4d);
        ParameterResearch.CandidateStage<Integer> builder = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 4)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> {
                    series.addBar(new BaseBar(Duration.ofDays(1), Instant.EPOCH, Instant.EPOCH.plus(Duration.ofDays(1)),
                            series.numFactory().numOf(1), series.numFactory().numOf(1), series.numFactory().numOf(1),
                            series.numFactory().numOf(1), series.numFactory().numOf(1), series.numFactory().numOf(1),
                            0L));
                    return ParameterResearch.ObjectiveEvaluation.of(window.series().numFactory().numOf(candidate));
                })
                .search(SearchPlan.grid(3));
        assertThrows(ConcurrentModificationException.class, builder::run);
    }

    @Test
    void parameterSetCanonicalAccessorsAndStableId() {
        ParameterSet set = new ParameterSet(
                List.of(new ParameterValue("x", "5", false, ""), new ParameterValue("flag", "true", false, "")));
        assertThat(set.intValue("x")).isEqualTo(5);
        assertThat(set.booleanValue("flag")).isTrue();
        assertThat(set.value("x")).isEqualTo("5");
        assertThat(set.stableId()).isEqualTo("x=5|flag=true");
        assertThrows(IllegalArgumentException.class, () -> set.intValue("missing"));
        assertThrows(IllegalArgumentException.class, () -> set.booleanValue("x"));
    }

    @Test
    void decimalDomainRejectsCardinalityOverflow() {
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearch.CandidateStage<Integer> builder = ParameterResearch.<Integer>builder(series)
                .decimal("a", 0d, 1d, 1e-20)
                .candidate((window, parameters) -> (int) Math.round(parameters.decimalValue("a") * 10))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.grid(2));
        assertThrows(IllegalArgumentException.class, builder::run);
    }

    @Test
    void geneticSearchCarriesElitesIntoLaterGenerations() {
        BarSeries series = series(1d, 2d, 3d, 4d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 10)
                .integer("b", 1, 10)
                .candidate((window, parameters) -> parameters.intValue("a") + parameters.intValue("b"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.genetic(12, 3L, new ParameterResearch.GeneticSettings(10, 1, 2, 0.9, 0.1)))
                .run();

        assertThat(report.counts().duplicate()).isGreaterThan(0);
        assertThat(report.counts().attempted()).isEqualTo(12);
        assertThat(report.terminationReason()).isEqualTo(TerminationReason.EVALUATION_BUDGET_EXHAUSTED);
    }

    @Test
    void geneticSearchFillsInitialPopulationFromRemainingSpace() {
        BarSeries series = series(1d, 2d, 3d, 4d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.genetic(4, 0L, new ParameterResearch.GeneticSettings(2, 1, 2, 0.9, 0.0)))
                .run();

        assertThat(report.counts().attempted()).isEqualTo(2);
        assertThat(report.terminationReason()).isEqualTo(TerminationReason.SEARCH_SPACE_EXHAUSTED);
    }

    @Test
    void datasetRevisionChangeOnFinalEvaluationIsRejected() {
        BarSeries series = series(1d, 2d, 3d, 4d);
        AtomicInteger evaluations = new AtomicInteger();
        ParameterResearch.CandidateStage<Integer> builder = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 3)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> {
                    if (evaluations.incrementAndGet() == 3) {
                        series.addPrice(5d);
                    }
                    return ParameterResearch.ObjectiveEvaluation.of(window.series().numFactory().numOf(candidate));
                })
                .search(SearchPlan.grid(3));
        assertThrows(ConcurrentModificationException.class, builder::run);
    }

    @Test
    void trainingWindowMutationByObjectiveIsRejected() {
        BarSeries series = series(1d, 2d, 3d, 4d);
        AtomicInteger evaluations = new AtomicInteger();
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 3)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> {
                    if (evaluations.incrementAndGet() == 2) {
                        window.series().addPrice(5d);
                    }
                    return ParameterResearch.ObjectiveEvaluation.of(window.series().numFactory().numOf(candidate));
                })
                .search(SearchPlan.grid(3))
                .run();

        assertThat(report.counts().successful()).isEqualTo(2);
        assertThat(report.counts().failed()).isEqualTo(1);
        assertThat(series.getBar(3).getClosePrice().doubleValue()).isEqualTo(4d);
    }

    @Test
    void objectiveIdCoversTerminationConfiguration() {
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearch.CandidateStage<Integer> withTarget = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 3)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.grid(3))
                .targetScore(series.numFactory().numOf(2));
        ParameterResearch.CandidateStage<Integer> withoutTarget = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 3)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.grid(3));
        assertThat(withTarget.run().objectiveId()).isNotEqualTo(withoutTarget.run().objectiveId());
    }

    @Test
    void objectiveIdSeparatesAmbiguousCategoricalLiterals() {
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport first = ParameterResearch.<String>builder(series)
                .categorical("label", "a,b", "c")
                .candidate((window, parameters) -> parameters.value("label"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(1)))
                .search(SearchPlan.grid(2))
                .run();
        ParameterResearchReport second = ParameterResearch.<String>builder(series)
                .categorical("label", "a", "b,c")
                .candidate((window, parameters) -> parameters.value("label"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(1)))
                .search(SearchPlan.grid(2))
                .run();

        assertThat(first.objectiveId()).isNotEqualTo(second.objectiveId());
    }

    @Test
    void decimalDomainConsolidatesCollapsedPositions() {
        // 1e16 的 ULP 2：位置 1e16、1e16+1、1e16+2，这些数值可以合并为两个不同的双精度数，因此该域必须明确列出这两个数值。
        BarSeries series = series(1d, 2d, 3d);
        List<String> evaluated = new ArrayList<>();
        ParameterResearchReport report = ParameterResearch.<String>builder(series)
                .decimal("a", 1e16, 1e16 + 2d, 1d)
                .candidate((window, parameters) -> parameters.value("a"))
                .maximize((candidate, window) -> {
                    evaluated.add(candidate);
                    return ParameterResearch.ObjectiveEvaluation.of(window.series().numFactory().numOf(1));
                })
                .search(SearchPlan.grid(3))
                .run();

        assertThat(report.terminationReason()).isEqualTo(TerminationReason.SEARCH_SPACE_EXHAUSTED);
        assertThat(report.counts().attempted()).isEqualTo(2);
        assertThat(report.counts().proposed()).isEqualTo(2);
        assertThat(report.counts().duplicate()).isZero();
        assertThat(evaluated).containsExactly("10000000000000000", "10000000000000002");
    }

    @Test
    void decimalDomainConsolidatesAboveHalfUlpCollisions() {
        // 步骤 1.1 超过了 ULP 的一半，即 1e16（1.0），但仍然低于完整的 ULP（2.0）。因此，四个已声明的持仓应规范为 1e16、1e16 +
        // 2、1e16 + 2 和 1e16 + 4。因此，系统必须合并重复的中间持仓，而不是声明四个独立的持仓。
        BarSeries series = series(1d, 2d, 3d);
        List<String> evaluated = new ArrayList<>();
        ParameterResearchReport report = ParameterResearch.<String>builder(series)
                .decimal("a", 1e16, 1e16 + 4d, 1.1d)
                .candidate((window, parameters) -> parameters.value("a"))
                .maximize((candidate, window) -> {
                    evaluated.add(candidate);
                    return ParameterResearch.ObjectiveEvaluation.of(window.series().numFactory().numOf(1));
                })
                .search(SearchPlan.grid(4))
                .run();

        assertThat(report.terminationReason()).isEqualTo(TerminationReason.SEARCH_SPACE_EXHAUSTED);
        assertThat(report.counts().attempted()).isEqualTo(3);
        assertThat(report.counts().proposed()).isEqualTo(3);
        assertThat(report.counts().duplicate()).isZero();
        assertThat(evaluated).containsExactly("10000000000000000", "10000000000000002", "10000000000000004");
    }

    @Test
    void decimalDomainProjectsSwarmPositionsOntoConsolidatedGrid() {
        // 1e16 的 ULP 为 2：声明的步长为 0.1，会将 1,001 个位置合并为 51
        // 个不同的双倍单位。蜂群投影必须落在最近的不同双倍单位上，而不是未压缩步长网格的索引位置，其中低于下限的每个位置都会强制转换为最后一个值。
        DomainSpec spec = DomainSpec.of(ParameterDomain.decimal("a", 1e16, 1e16 + 100d, 0.1d));
        assertThat(spec.cardinality()).isEqualTo(51);
        assertThat(spec.valueAt(spec.projectIndex(1e16 + 5d))).isEqualTo("10000000000000004");
        assertThat(spec.valueAt(spec.projectIndex(1e16 + 50d))).isEqualTo("10000000000000050");
        assertThat(spec.valueAt(spec.projectIndex(1e16 - 1d))).isEqualTo("10000000000000000");
        assertThat(spec.valueAt(spec.projectIndex(1e16 + 101d))).isEqualTo("10000000000000100");
    }

    @Test
    void decimalDomainRejectsUnverifiableCollapse() {
        // 超过 100_000 个已申报的持仓在低于半 ULP 的步骤中崩溃
        // 精度；拒绝进行高效的独立值验证，而不是生成庞大的列表。
        double huge = Math.scalb(1d, 53);
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearch.CandidateStage<Integer> builder = ParameterResearch.<Integer>builder(series)
                .decimal("a", huge, huge + 100_000d, 1d)
                .candidate((window, parameters) -> 1)
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.grid(1));
        assertThrows(IllegalArgumentException.class, builder::run);
    }

    @Test
    void objectiveIdSeparatesAmbiguousDomainNames() {
        // 一个名为“x|bool:y”的单一布尔域不得像两个布尔域“x”和“y”那样使用指纹标识。
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport aliased = ParameterResearch.<Integer>builder(series)
                .bool("x|bool:y")
                .candidate((window, parameters) -> 1)
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.grid(1))
                .run();
        ParameterResearchReport separated = ParameterResearch.<Integer>builder(series)
                .bool("x")
                .bool("y")
                .candidate((window, parameters) -> 1)
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.grid(1))
                .run();

        assertThat(aliased.objectiveId()).isNotEqualTo(separated.objectiveId());
    }

    @Test
    void barMutationByObjectiveFailsEvaluationAndPreservesSource() {
        BarSeries series = series(1d, 2d, 3d, 4d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> {
                    window.series().getBar(0).addPrice(window.series().numFactory().numOf(99));
                    return ParameterResearch.ObjectiveEvaluation.of(window.series().numFactory().numOf(candidate));
                })
                .search(SearchPlan.grid(2))
                .run();

        assertThat(report.counts().successful()).isZero();
        assertThat(report.counts().failed()).isEqualTo(2);
        assertThat(report.failedEvaluations())
                .allSatisfy(failure -> assertThat(failure.reason()).contains("UnsupportedOperationException"));
        assertThat(series.getBar(0).getClosePrice().doubleValue()).isEqualTo(1d);
    }

    @Test
    void windowBarsAreFrozenCopiesAndSourceMutationsAreRejected() {
        // 在调用者原始系列进行中修改时，不得将更改泄露到已构建的研究窗口中：其 K 线是副本，而非原始数据。
        BarSeries series = series(1d, 2d, 3d, 4d);
        AtomicInteger evaluations = new AtomicInteger();
        AtomicInteger observedWindowClose = new AtomicInteger();
        ParameterResearch.CandidateStage<Integer> builder = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> {
                    if (evaluations.incrementAndGet() == 1) {
                        series.getBar(1).addPrice(DecimalNum.valueOf(999));
                    }
                    observedWindowClose.set(window.series().getBar(1).getClosePrice().intValue());
                    return ParameterResearch.ObjectiveEvaluation.of(window.series().getBar(1).getClosePrice());
                })
                .search(SearchPlan.grid(2));

        assertThrows(ConcurrentModificationException.class, builder::run);
        assertThat(observedWindowClose).hasValue(2);
        assertThat(series.getBar(1).getClosePrice().doubleValue()).isEqualTo(999d);
    }

    @Test
    void targetScoreCoercesCrossFactoryNums() {
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 3)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.grid(3))
                .targetScore(DecimalNum.valueOf(2))
                .run();

        assertThat(report.terminationReason()).isEqualTo(TerminationReason.TARGET_SCORE_REACHED);
    }

    @Test
    void rankingSortAcceptsMixedNumFactories() {
        // DecimalNum、compareTo 和 DoubleNum.compareTo
        // 各自将参数传递给自己的实现方式，因此由不同工厂生成的排名分数在比较时会产生冲突，导致 ClassCastException
        // 问题。在比较不同工厂生成的分数时，必须避免强制转换——因为在评估过程中进行强制转换会破坏小数的精度。
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(candidate == 1 ? DecimalNum.valueOf(10) : DoubleNum.valueOf(5)))
                .search(SearchPlan.grid(2))
                .run();

        assertThat(report.counts().failed()).isZero();
        assertThat(report.trainingLeaderboard()).hasSize(2);
        assertThat(report.trainingLeaderboard().getFirst().parameters().intValue("a")).isEqualTo(1);
        assertThat(report.trainingLeaderboard().getFirst().trainingScore().doubleValue()).isEqualTo(10d);
    }

    @Test
    void compareScoresIsSymmetricAcrossFactories() {
        // 0.1 作为双精度数略大于十进制小数 0.1，因此下面的十进制字面量严格大于 0.1。强制将右侧的操作数转换为
        // 左侧工厂过去只报告单向平等性；
        // 比较必须在两个方向上达成一致。
        Num decimal = DecimalNum.valueOf("0.100000000000000001");
        Num floating = DoubleNum.valueOf(0.1);

        assertThat(ParameterResearch.compareScores(decimal, floating)).isPositive();
        assertThat(ParameterResearch.compareScores(floating, decimal)).isNegative();
        assertThat(ParameterResearch.compareScores(decimal, floating))
                .isEqualTo(-ParameterResearch.compareScores(floating, decimal));
    }

    @Test
    void compareScoresNormalizesSignedZeroAcrossFactories() {
        // DoubleNum 用于区分-0.0 和
        // 0.0，因此旧的跨类别路径可以将一个带符号的零与一个无符号的零进行比较，这会破坏与十进制零的传递性。所有的零必须具有相同的排名。
        Num negativeZero = DoubleNum.valueOf(-0.0);
        Num positiveZero = DoubleNum.valueOf(0.0);
        Num decimalZero = DecimalNum.valueOf(0);

        assertThat(ParameterResearch.compareScores(negativeZero, positiveZero)).isZero();
        assertThat(ParameterResearch.compareScores(positiveZero, negativeZero)).isZero();
        assertThat(ParameterResearch.compareScores(negativeZero, decimalZero)).isZero();
        assertThat(ParameterResearch.compareScores(decimalZero, positiveZero)).isZero();
        assertThat(ParameterResearch.compareScores(decimalZero, DoubleNum.valueOf(1))).isNegative();
        assertThat(ParameterResearch.compareScores(DoubleNum.valueOf(1), negativeZero)).isPositive();
    }

    @Test
    void subtractScoresPreservesDecimalPrecisionAcrossFactories() {
        // 通过 DoubleNum 被减数值工厂强制进行十进制减法运算，原本会将 0.100000000000000001 舍入到 0.1，并报告结果。
        // 零增量；超出双倍范围的十进制分数，用于强制转换为无穷大。跨工厂减法必须保持精确性。
        Num delta = ParameterResearch.subtractScores(DoubleNum.valueOf(0.1),
                DecimalNum.valueOf("0.100000000000000001"));
        assertThat(delta.bigDecimalValue()).isEqualByComparingTo(new BigDecimal("-0.000000000000000001"));

        Num huge = ParameterResearch.subtractScores(DoubleNum.valueOf(1), DecimalNum.valueOf("1e1000"));
        assertThat(huge.bigDecimalValue()).isEqualByComparingTo(BigDecimal.ONE.subtract(new BigDecimal("1e1000")));
    }

    @Test
    void subtractScoresKeepsSameFactoryOverflowFinite() {
        // 双 MAX_VALUE - (-双 MAX_VALUE)在原生 DoubleNum 算术中会发生溢出，尽管两个操作数都是正数
        // 是有限的；delta 必须回落到确切的十进制路径，而不是输出一个非有限报告值。
        Num delta = ParameterResearch.subtractScores(DoubleNum.valueOf(Double.MAX_VALUE),
                DoubleNum.valueOf(-Double.MAX_VALUE));
        assertThat(Num.isFinite(delta)).isTrue();
        assertThat(delta.bigDecimalValue())
                .isEqualByComparingTo(BigDecimal.valueOf(Double.MAX_VALUE).multiply(BigDecimal.valueOf(2)));
    }

    @Test
    void sameClassScoresFromForeignFactoriesSubtractDecimally() {
        // 两个同类的 Num 实例仍然可以拒绝彼此的原生算术运算：NonDecimalDelegateNum 减去
        // DecimalNum，后者会执行减法操作，因此旧的类相等性快速路径会抛出
        // ClassCastException。得分差异绝不能采用原生路径，而必须在任何工厂中保持精确的小数位数。
        Num minuend = new NonDecimalDelegateNum(DecimalNum.valueOf("2.5"));
        Num subtrahend = new NonDecimalDelegateNum(DecimalNum.valueOf(2));

        Num delta = ParameterResearch.subtractScores(minuend, subtrahend);

        assertThat(delta.bigDecimalValue()).isEqualByComparingTo(new BigDecimal("0.5"));
    }

    @Test
    void holdoutDeltaToleratesMixedNumFactories() {
        // 在训练过程中，一个有效的目标可能会返回 DecimalNum
        // DoubleNum 在等待期间；报告构建的得分差异在跨工厂进行减法运算时不应产生 ClassCastException。
        BarSeries series = series(1d, 2d, 3d, 4d, 5d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 1)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.phase() == ResearchWindow.WindowPhase.TRAINING ? DecimalNum.valueOf(2)
                                : DoubleNum.valueOf(1)))
                .search(SearchPlan.grid(3))
                .holdoutBarCount(2)
                .topK(1)
                .run();

        assertThat(report.counts().failed()).isZero();
        assertThat(report.trainingLeaderboard()).isNotEmpty();
        assertThat(report.trainingLeaderboard().getFirst().scoreDelta().doubleValue()).isEqualTo(-1d);
        assertThat(report.holdoutLeaderboard()).isNotEmpty();
        assertThat(report.holdoutLeaderboard().getFirst().scoreDelta().doubleValue()).isEqualTo(-1d);
    }

    @Test
    void failedEvaluationsRetainMetrics() {
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 1)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation.failed("boom",
                        Map.of("detail", DecimalNum.valueOf(7))))
                .search(SearchPlan.grid(1))
                .run();

        assertThat(report.terminationReason()).isEqualTo(TerminationReason.NO_VALID_CANDIDATES);
        assertThat(report.failedEvaluations()).hasSize(1);
        assertThat(report.failedEvaluations().getFirst().metrics()).containsEntry("detail", DecimalNum.valueOf(7));
    }

    @Test
    void decimalDomainCountsExactGridPositions() {
        // (0.9999999995 - 0) / 0.5 等于 1.999999999，旧的双精度算术将其舍入到 2.0，并采用 1e-9
        // 的微调方法，从而创造了一个第三个“声明位置”。精确的十进制算术则保留了这两个实数。
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<String>builder(series)
                .decimal("x", 0d, 0.9999999995, 0.5)
                .candidate((window, parameters) -> parameters.value("x"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(1)))
                .search(SearchPlan.grid(3))
                .run();

        assertThat(report.terminationReason()).isEqualTo(TerminationReason.SEARCH_SPACE_EXHAUSTED);
        assertThat(report.counts().proposed()).isEqualTo(2);
        assertThat(report.counts().attempted()).isEqualTo(2);
    }

    @Test
    void targetScoreComparisonPreservesDecimalPrecision() {
        // 通过 doubleValue()强制目标值，将 1.0000000000000000001 缩小为
        // 1.0，并在略低的第一个得分后停止。完全相同的工厂比较必须要求真正更高的得分。
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(candidate == 1 ? DecimalNum.valueOf("1.0000000000000000000")
                                : DecimalNum.valueOf("1.0000000000000000002")))
                .search(SearchPlan.grid(2))
                .targetScore(DecimalNum.valueOf("1.0000000000000000001"))
                .run();

        assertThat(report.terminationReason()).isEqualTo(TerminationReason.TARGET_SCORE_REACHED);
        assertThat(report.counts().attempted()).isEqualTo(2);
    }

    @Test
    void targetScoreRejectsCrossFactoryUnderflow() {
        // 将微小的 DecimalNum 目标通过得分的 DoubleNum 工厂的下溢过程，从 1e-1000 到
        // 0.0，因此，在第一次评估后，一个全零的最大化运行被用来声明 TARGET_SCORE_REACHED。
        // 与工厂无关的对比必须保持搜索的活跃性。
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 3)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation.of(DoubleNum.valueOf(0)))
                .search(SearchPlan.grid(3))
                .targetScore(DecimalNum.valueOf("1e-1000"))
                .run();

        assertThat(report.terminationReason()).isEqualTo(TerminationReason.SEARCH_SPACE_EXHAUSTED);
        assertThat(report.counts().attempted()).isEqualTo(3);
    }

    @Test
    void normalizerSeesReadOnlyTrainingWindow() {
        // 即使没有保持验证，归一化器也会接收只读窗口序列，因此，变异型归一化器会被拒绝，而不是破坏源序列。
        BarSeries series = series(1d, 2d, 3d, 4d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .normalize((data, name, value) -> {
                    data.getBar(data.getEndIndex()).addPrice(data.numFactory().numOf(99));
                    return new ParameterValue(name, value, false, "");
                })
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.grid(2))
                .run();

        assertThat(report.counts().rejected()).isEqualTo(2);
        assertThat(report.terminationReason()).isEqualTo(TerminationReason.NO_VALID_CANDIDATES);
        assertThat(series.getBar(3).getClosePrice().doubleValue()).isEqualTo(4d);
    }

    @Test
    void cohortSettingsRejectOversizedSwarmsAndPopulations() {
        // 超出引擎范围设置的更改，在计划构建时会导致失败，而不是在第一个提案之前预分配一个无限制列表。
        assertThrows(IllegalArgumentException.class,
                () -> new ParameterResearch.SwarmSettings(Integer.MAX_VALUE, 0.5, 0.5, 0.5, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new ParameterResearch.GeneticSettings(Integer.MAX_VALUE, 0, 2, 0.9, 0.1));
    }

    @Test
    void researchWindowSupportsTerminalMaximumIndex() {
        // 保留的序列可以合法地以整数 MAX_VALUE
        // 结束；窗口构建器必须直接复制包含在内的源范围，而不是超出独占的结束索引。测试夹具本身必须落在终端索引上，并且目标必须读取复制的 K
        // 线，以防止缺失或空的窗口出现。
        final Bar first = new TimeBarBuilder(DoubleNumFactory.getInstance()).timePeriod(Duration.ofMinutes(1))
                .endTime(Instant.parse("2026-01-01T00:01:00Z"))
                .closePrice(1)
                .build();
        BarSeries series = new BaseBarSeriesBuilder().withBars(List.of(first))
                .withBeginIndex(Integer.MAX_VALUE)
                .build();
        assertThat(series.getEndIndex()).isEqualTo(Integer.MAX_VALUE);

        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().getBar(0).getClosePrice()))
                .search(SearchPlan.grid(2))
                .run();

        assertThat(report.counts().attempted()).isEqualTo(2);
        assertThat(report.terminationReason()).isEqualTo(TerminationReason.SEARCH_SPACE_EXHAUSTED);
        assertThat(report.trainingWindow().barCount()).isEqualTo(1);
        assertThat(report.trainingWindow().series().getEndIndex()).isEqualTo(0);
        assertThat(report.trainingWindow().series().getBar(0).getClosePrice().doubleValue()).isEqualTo(1.0);
    }

    @Test
    void searchPlansRejectBudgetsBeyondRetentionLimit() {
        // 每个被评估的候选方案都会被保留在报告中，因此，如果某个预算无法被保留，那么在计划构建过程中就会立即失败，而不是在运行过程中耗尽内存。
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> SearchPlan.grid(ParameterResearch.MAX_RETAINED_EVALUATIONS + 1));
        assertThat(exception.getMessage()).contains("retained-evaluation limit");
    }

    @Test
    void searchPlansRejectMissingGeneticSettings() {
        // 特定于种类的设置必须在计划构建过程中快速失败，而不是在引擎运行过程中出现研究窗口，并引用空设置。
        NullPointerException exception = assertThrows(NullPointerException.class,
                () -> new SearchPlan(SearchPlan.Kind.GENETIC, 10, 0L, null, null));
        assertThat(exception.getMessage()).contains("geneticSettings");
    }

    @Test
    void searchPlansRejectMissingSwarmSettings() {
        NullPointerException exception = assertThrows(NullPointerException.class,
                () -> new SearchPlan(SearchPlan.Kind.PARTICLE_SWARM, 10, 0L, null, null));
        assertThat(exception.getMessage()).contains("swarmSettings");
    }

    @Test
    void gridRejectsEveryProposalAndStillTerminates() {
        // 一个拒绝归一化器不会缩小预算，因此网格会不断提出方案，直到空间用尽。引擎必须以空出的空间结束，而不保留每一个提出的标识符。
        BarSeries series = series(1d, 2d, 3d);

        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 3)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .normalize((data, name, value) -> null)
                .search(SearchPlan.grid(1))
                .run();
        assertThat(report.counts().attempted()).isZero();
        assertThat(report.counts().proposed()).isEqualTo(3);
        // 零次成功的评估会覆盖引擎级别的耗尽原因，这与所有评估被拒绝的其他情况相符。
        assertThat(report.terminationReason()).isEqualTo(TerminationReason.NO_VALID_CANDIDATES);
    }

    @Test
    void rawReproposalsReinvokeCallbacksAndCountAgainstTheProposalCap() {
        // 遗传精英主义重新提供了已见过的原始集合：每一代后续的 8 个精英位置都携带着第 1 代的原始集合。
        // 规范化和验证功能并不要求必须是纯函数或幂等函数，因此每个提案事件都必须重新调用这两个回调函数。而原始重新提出的提案则必须计入整个运行中的提案上限，这样由精英主导的回调工作就能得到控制。
        int originalLimit = ParameterResearch.MAX_PROPOSALS_PER_RUN;
        ParameterResearch.MAX_PROPOSALS_PER_RUN = 40;
        try {
            BarSeries series = series(1d, 2d, 3d, 4d, 5d);
            AtomicInteger normalizerCalls = new AtomicInteger();
            AtomicInteger validatorCalls = new AtomicInteger();
            Set<String> validatedRawIds = Collections.synchronizedSet(new HashSet<>());

            ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                    .integer("a", 1, 100)
                    .candidate((window, parameters) -> parameters.intValue("a"))
                    .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                            .of(window.series().numFactory().numOf(candidate)))
                    .normalize((data, name, value) -> {
                        normalizerCalls.incrementAndGet();
                        return new ParameterValue(name, value, true, "");
                    })
                    .validate(parameters -> {
                        validatorCalls.incrementAndGet();
                        validatedRawIds.add(parameters.stableId());
                    })
                    .search(SearchPlan.genetic(1000, 7L, new ParameterResearch.GeneticSettings(10, 8, 2, 0.9, 0.1)))
                    .run();

            // 精英槽位确实会重新提出第一代原始方案，每次提出方案时都会重新调用这两个回调，并增加已修复次数。当已提出的方案次数达到限制时，该流程就会结束。
            assertThat(report.counts().proposed()).isGreaterThan(validatedRawIds.size());
            assertThat(report.terminationReason()).isEqualTo(TerminationReason.PROPOSAL_LIMIT_EXCEEDED);
            assertThat(normalizerCalls.get()).isEqualTo(report.counts().proposed());
            assertThat(validatorCalls.get()).isEqualTo(report.counts().proposed());
            assertThat(report.counts().repaired()).isEqualTo(report.counts().proposed());
            assertThat(report.counts().proposed()).isEqualTo(40);
        } finally {
            ParameterResearch.MAX_PROPOSALS_PER_RUN = originalLimit;
        }
    }

    @Test
    void decimalNormalizationBeyondLastDeclaredIndexKeepsRawIdentity() {
        // Domain 0..1 step 0.6 仅声明了 0 和
        // 0.6；将规范化映射“0”映射到“1.0”（超出最后一个声明索引的范围）时，必须将“1.0”保留为自身的原始值，而不是将其限制在最后一个声明的位置上：这两种网格方案仍然可以区分开来。
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .decimal("a", 0d, 1d, 0.6d)
                .candidate((window, parameters) -> 1)
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(1)))
                .normalize((data, name, value) -> "0".equals(value) ? new ParameterValue(name, "1.0", true, "swapped")
                        : new ParameterValue(name, "1", true, "swapped"))
                .search(SearchPlan.grid(2))
                .run();

        assertThat(report.counts().attempted()).isEqualTo(2);
        assertThat(report.counts().duplicate()).isZero();
    }

    @Test
    void rejectionHeavyRunsTerminateAtTheProposalLimit() {
        // 被拒绝的提案不会消耗评估预算，因此，在评估空间过大且无法完全消耗的情况下，如果持续提交大量被拒绝的提案，则提案编号会无限增加。整个搜索过程中的提案数量上限必须确保搜索过程不受已完成的评估结果影响。
        int originalLimit = ParameterResearch.MAX_PROPOSALS_PER_RUN;
        ParameterResearch.MAX_PROPOSALS_PER_RUN = 500;
        try {
            BarSeries series = series(1d, 2d, 3d);

            ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                    .decimal("a", 0, 1_000_000_000, 1)
                    .candidate((window, parameters) -> parameters.intValue("a"))
                    .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                            .of(window.series().numFactory().numOf(candidate)))
                    .normalize((data, name, value) -> null)
                    .search(SearchPlan.genetic(1, 7L, ParameterResearch.GeneticSettings.defaults()))
                    .run();
            assertThat(report.counts().attempted()).isZero();
            assertThat(report.counts().proposed()).isLessThanOrEqualTo(500L);
            assertThat(report.terminationReason()).isEqualTo(TerminationReason.NO_VALID_CANDIDATES);
        } finally {
            ParameterResearch.MAX_PROPOSALS_PER_RUN = originalLimit;
        }
    }

    @Test
    void proposalCapBoundsBatchGranularityOvershoot() {
        // 一个比剩余提案额度更大的遗传种群不得推动运行超过
        // MAX_PROPOSALS_PER_RUN：该提案请求受到额度限制，因此仅允许拒绝运行的流程不会处理或保留超过配置上限的提案。
        int originalLimit = ParameterResearch.MAX_PROPOSALS_PER_RUN;
        ParameterResearch.MAX_PROPOSALS_PER_RUN = 500;
        try {
            BarSeries series = series(1d, 2d, 3d);

            ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                    .decimal("a", 0, 1_000_000_000, 1)
                    .candidate((window, parameters) -> parameters.intValue("a"))
                    .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                            .of(window.series().numFactory().numOf(candidate)))
                    .normalize((data, name, value) -> null)
                    .search(SearchPlan.genetic(1_000_000, 7L,
                            new ParameterResearch.GeneticSettings(1000, 2, 5, 0.9, 0.1)))
                    .run();
            assertThat(report.counts().attempted()).isZero();
            assertThat(report.counts().proposed()).isEqualTo(500L);
            assertThat(report.terminationReason()).isEqualTo(TerminationReason.NO_VALID_CANDIDATES);
        } finally {
            ParameterResearch.MAX_PROPOSALS_PER_RUN = originalLimit;
        }
    }

    @Test
    void normalizedAliasCollisionsCountTowardTheProposalCap() {
        // 一个规范化器可以将每个声明的值映射到一个规范值，这样每次新的原始提案都会转化为一次缓存命中。缓存命中不会消耗评估预算，因此将其从提案限制中豁免，可以让网格遍历整个空间——为每个被映射的原始
        // ID 提供完整的规范化处理和验证工作——而
        // 提案的提交数量应该受到限制。每一个提案事件，无论是新的原始 ID 还是新的重新提出的提案，都会消耗该限额。
        int originalLimit = ParameterResearch.MAX_PROPOSALS_PER_RUN;
        ParameterResearch.MAX_PROPOSALS_PER_RUN = 50;
        try {
            BarSeries series = series(1d, 2d, 3d);
            ParameterNormalizer normalizer = (data, name, value) -> new ParameterValue(name, "1", true, "aliased");
            ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                    .integer("a", 1, 100)
                    .candidate((window, parameters) -> parameters.intValue("a"))
                    .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                            .of(window.series().numFactory().numOf(candidate)))
                    .normalize(normalizer)
                    .search(SearchPlan.grid(100))
                    .run();
            assertThat(report.terminationReason()).isEqualTo(TerminationReason.PROPOSAL_LIMIT_EXCEEDED);
            assertThat(report.counts().proposed()).isEqualTo(50);
            assertThat(report.counts().attempted()).isEqualTo(1);
            assertThat(report.counts().duplicate()).isEqualTo(49);
        } finally {
            ParameterResearch.MAX_PROPOSALS_PER_RUN = originalLimit;
        }
    }

    @Test
    void wideDecimalDomainCanonicalizesScientificAndExactStringForms() {
        // 规范化器可以将相同的声明值以科学计数法表示一次，以精确的纯字符串形式表示一次。在足够大的域范围内，当进行双精度数的减法运算时（[-DoubleMAX_VALUE,
        // DoubleMAX_VALUE] 除以 DoubleMAX_VALUE），位置查找仍需要将该两种形式都解析为同一个规范的 ID：索引算术运算会溢出……
        // 长格式 MAX_VALUE 会包裹持仓窗口，并原封不动地保留原始字符串，导致两次都计算相同的已声明持仓。
        BarSeries series = series(1d, 2d, 3d);
        String exactMax = BigDecimal.valueOf(Double.MAX_VALUE).toPlainString();
        ParameterNormalizer normalizer = (data, name, value) -> value.startsWith("-")
                ? new ParameterValue(name, "1.7976931348623157E308", true, "scientific")
                : new ParameterValue(name, exactMax, true, "exact");
        ParameterResearchReport report = ParameterResearch.<Double>builder(series)
                .decimal("a", -Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE)
                .candidate((window, parameters) -> parameters.decimalValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .normalize(normalizer)
                .search(SearchPlan.grid(3))
                .run();
        assertThat(report.counts().attempted()).isEqualTo(1);
        assertThat(report.counts().duplicate()).isEqualTo(2);
        assertThat(report.terminationReason()).isEqualTo(TerminationReason.SEARCH_SPACE_EXHAUSTED);
    }

    @Test
    void doubleParseableDecimalFormsShareOneCanonicalIdentity() {
        // 一个规范化器可能会以两种不同的方式表示相同的声明值，这两种方式都是 DoubleparseDouble 可以接受的，但
        // BigDecimal（字符串类型）会拒绝——这里指的是十六进制浮点数表示形式及其纯十进制表示形式。这两种表示方式都必须规范化为 1.0 的声明
        // ID，因此第二个提议实际上是一个缓存命中，而不是同一个数值的第二个身份。
        BarSeries series = series(1d, 2d, 3d);
        AtomicInteger proposals = new AtomicInteger();
        ParameterNormalizer normalizer = (data, name, value) -> proposals.getAndIncrement() == 0
                ? new ParameterValue(name, "0x1.0p0", true, "hex-float")
                : new ParameterValue(name, "1.0", true, "plain");
        ParameterResearchReport report = ParameterResearch.<Double>builder(series)
                .decimal("a", 0, 1, 1)
                .candidate((window, parameters) -> parameters.decimalValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .normalize(normalizer)
                .search(SearchPlan.grid(2))
                .run();
        assertThat(report.counts().attempted()).isEqualTo(1);
        assertThat(report.counts().duplicate()).isEqualTo(1);
        assertThat(report.terminationReason()).isEqualTo(TerminationReason.SEARCH_SPACE_EXHAUSTED);
    }

    @Test
    void objectiveIdIgnoresTargetScoreNumFactory() {
        // 目标指纹是基于价值的：目标得分为 1 时，无论其是作为 DoubleNum 构建的（其 toString 为“1.0”），还是作为 DecimalNum
        // 构建的（“1”），其目标得分的 num 工厂共享同一个目标 ID。
        BarSeries series = series(1d, 2d, 3d);
        String doubleNumId = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .targetScore(DoubleNum.valueOf(1))
                .search(SearchPlan.grid(2))
                .run()
                .objectiveId();
        String decimalNumId = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .targetScore(DecimalNum.valueOf(1))
                .search(SearchPlan.grid(2))
                .run()
                .objectiveId();
        assertThat(decimalNumId).isEqualTo(doubleNumId);
    }

    @Test
    void normalizerMutationOfWindowCapacityAbortsTheRun() {
        // SeriesSnapshot 所跟踪的结构性变更必须终止运行，包括最大 K
        // 线计数变更：规范化器可以修改窗口并拒绝该提案，否则该提案会在后续的所有评估中默默地破坏窗口。
        BarSeries series = series(1d, 2d, 3d);
        final boolean[] mutated = { false };

        assertThrows(ConcurrentModificationException.class,
                () -> ParameterResearch.<Integer>builder(series)
                        .integer("a", 1, 2)
                        .candidate((window, parameters) -> parameters.intValue("a"))
                        .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                                .of(window.series().numFactory().numOf(candidate)))
                        .normalize((data, name, value) -> {
                            if (!mutated[0]) {
                                mutated[0] = true;
                                data.setMaximumBarCount(100);
                            }
                            return new ParameterValue(name, value, false, "");
                        })
                        .search(SearchPlan.grid(2))
                        .run());
    }

    @Test
    void validatorMutationOfWindowCapacityAbortsTheRun() {
        // 验证器可以通过共享的回调状态来捕获窗口序列，对其进行结构性的修改，然后拒绝该提案。当该提案最终提交时，不会进行后续的后期验证检查，因此拒绝路径必须验证窗口本身，否则整个流程将因窗口的损坏而失败。
        BarSeries series = series(1d, 2d, 3d);
        final BarSeries[] stash = { null };
        final int[] calls = { 0 };

        assertThrows(ConcurrentModificationException.class,
                () -> ParameterResearch.<Integer>builder(series)
                        .integer("a", 1, 2)
                        .candidate((window, parameters) -> parameters.intValue("a"))
                        .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                                .of(window.series().numFactory().numOf(candidate)))
                        .normalize((data, name, value) -> {
                            stash[0] = data;
                            return new ParameterValue(name, value, false, "");
                        })
                        .validate(parameters -> {
                            calls[0]++;
                            if (calls[0] == 2) {
                                stash[0].setMaximumBarCount(100);
                                throw new IllegalArgumentException("rejected after mutating the window");
                            }
                        })
                        .search(SearchPlan.grid(2))
                        .run());
    }

    @Test
    void validatorMutationOnCachedDuplicateAbortsTheRun() {
        // 一个验证器可以通过共享的回调状态来修改窗口，并正常返回。当从标准化候选项那里获得标准化后的结果时，
        // 缓存中，没有进行客观方面的检查；在最终提交时，如果进行此类检查，则会导致窗口被无意识地破坏，从而导致提交失败。
        BarSeries series = series(1d, 2d, 3d);
        final BarSeries[] stash = { null };
        final int[] calls = { 0 };

        assertThrows(ConcurrentModificationException.class,
                () -> ParameterResearch.<Integer>builder(series)
                        .integer("a", 1, 2)
                        .candidate((window, parameters) -> parameters.intValue("a"))
                        .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                                .of(window.series().numFactory().numOf(candidate)))
                        .normalize((data, name, value) -> {
                            stash[0] = data;
                            return new ParameterValue(name, "1", true, "canonical");
                        })
                        .validate(parameters -> {
                            calls[0]++;
                            if (calls[0] == 2) {
                                stash[0].setMaximumBarCount(100);
                            }
                        })
                        .search(SearchPlan.grid(2))
                        .run());
    }

    @Test
    void allInvalidInitialBatchStillExploresTheSpace() {
        // 当初始批次中的每个粒子都未能通过评估时，就不存在经过验证的个人最优解或全局最优解。群体必须继续通过均匀抽取网格点进行重新采样来探索，直到每个网格点都被尝试过，而不是停留在初始位置（或被任意的回退点所吸引）。
        // gbestPosition).
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .decimal("a", 0d, 2d, 1d)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> {
                    throw new RuntimeException("fail every evaluation");
                })
                .search(SearchPlan.particleSwarm(20, 23L, new SwarmSettings(2, 0.5, 0.5, 1.49618, 0.2)))
                .run();

        assertThat(report.counts().attempted()).isEqualTo(3);
    }

    @Test
    void noBestResamplingEscapesClampedLaunchCells() {
        // 无最佳探索范围的计算速率不得随速度缩放而增长：在每次速度缩放步长 velocityClampFactor 为 1e-6
        // 的情况下，每次缩放后的计算速率最多为 1e-4，因此群体在 16
        // 次移动的限制内绝不可能跨越投影边界，并且最终会存在未遍历的网格点。将结果重新采样到均匀分布的网格点上即可。
        // 无需依赖阻尼旋钮进行探索，因此每个声明点都会被考虑。
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 0, 100)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> {
                    throw new RuntimeException("fail every evaluation");
                })
                .search(SearchPlan.particleSwarm(1000, 23L, new SwarmSettings(2, 0.5, 0.5, 1.49618, 1e-6)))
                .run();

        assertThat(report.counts().attempted()).isEqualTo(101);
    }

    @Test
    void collidingSwarmCountsEveryUpdateAgainstIterationTracker() {
        // 每次群体更新时，速度限制非常小，粒子的移动距离小于一个网格步长。因此，在启动阶段，每一批粒子都会与已经存在的网格点完全碰撞，而停滞循环会使群体在“穿透”阶段前移动
        // 16 次。每次更新都是一次迭代：1 次启动过程 + 1 次主要移动 + 16 次额外的移动
        // 所有停滞的移动都必须出现在 iterationsCompleted 中，否则被固定的群体将低估了其在对抗迭代限制方面所完成的工作。
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 0, 2)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.particleSwarm(100, 23L, new SwarmSettings(2, 0.5, 0.5, 1.49618, 1e-6)))
                .maxIterations(100)
                .run();

        assertThat(report.terminationReason()).isEqualTo(TerminationReason.NO_IMPROVEMENT);
        assertThat(report.counts().iterationsCompleted()).isEqualTo(18);
    }

    @Test
    void holdoutCallbackMutationOfTrainingWindowAbortsTheRun() {
        // 一个具有状态功能的候选生成器，能够在训练调用过程中捕获训练窗口中的序列，并在保持期调用过程中对其进行修改。保持期的重建必须在每个保持期回调时验证训练窗口，否则运行将无声地返回结构损坏的训练窗口，尽管存在稳定窗口。
        // 合同。
        BarSeries series = series(1d, 2d, 3d, 4d, 5d);
        BarSeries[] captured = new BarSeries[1];
        ParameterResearch.CandidateStage<Integer> builder = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate(new ParameterResearch.CandidateFactory<Integer>() {
                    @Override
                    public Integer build(ResearchWindow window, ParameterSet parameters) {
                        if (window.phase() == ResearchWindow.WindowPhase.TRAINING) {
                            captured[0] = window.series();
                        } else if (captured[0] != null) {
                            captured[0].setMaximumBarCount(100);
                        }
                        return parameters.intValue("a");
                    }
                })
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .holdoutBarCount(2)
                .search(SearchPlan.grid(2))
                .topK(1);

        assertThrows(ConcurrentModificationException.class, builder::run);
    }

    @Test
    void callbackMutationOfTopKDoesNotAlterHoldoutReservation() {
        // 在训练过程中，保留构建器的候选项可以提升
        // topK。当运行开始时，保留量已经确定，因此运行过程只能保留最初预留的候选项，并且必须控制在精确的评估预算范围内，而不是将保留评估值膨胀到超过
        // maxEvaluations。
        BarSeries series = series(1d, 2d, 3d, 4d, 5d, 6d);
        ParameterResearch.CandidateStage<?>[] captured = new ParameterResearch.CandidateStage<?>[1];
        ParameterResearch.CandidateStage<Integer> builder = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 12)
                .candidate((window, parameters) -> {
                    captured[0].topK(9);
                    return parameters.intValue("a");
                })
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .holdoutBarCount(2)
                .topK(1)
                .search(SearchPlan.grid(10));
        captured[0] = builder;

        ParameterResearchReport report = builder.run();

        assertThat(report.counts().attempted()).isEqualTo(9);
        assertThat(report.counts().holdoutAttempted()).isEqualTo(1);
        assertThat(report.counts().budgetRemaining()).isZero();
        assertThat(report.topK()).isEqualTo(1);
        assertThat(report.holdoutLeaderboard()).hasSize(1);
    }

    @Test
    void crossFactoryScoresWithNonDecimalDelegateToStringsCompareExactly() {
        // 自定义的 Num 实现可以免费地暴露一个 Number 委托，其
        // toString() 与 BigDecimal 不兼容；跨工厂排序必须通过 bigDecimalValue()进行比较，而不是解析委托文本。
        Num custom = new NonDecimalDelegateNum(DecimalNum.valueOf("2.5"));
        assertThat(ParameterResearch.compareScores(custom, DecimalNum.valueOf(2))).isPositive();
        assertThat(ParameterResearch.compareScores(custom, DecimalNum.valueOf(3))).isNegative();
        assertThat(ParameterResearch.compareScores(custom, DecimalNum.valueOf("2.50"))).isZero();
    }

    @Test
    void sameClassScoresFromForeignFactoriesCompareDecimally() {
        // 将 NonDecimalDelegateNum.compareTo 委托给 DecimalNum.compareTo，并将其参数转换为
        // DecimalNum——两个相同的自定义类的实例因此会由于 ClassCastException 而相互排斥。
        // 排名必须通过 bigDecimalValue()进行比较，因此同类别的跨工厂评分不会中断运行。
        Num left = new NonDecimalDelegateNum(DecimalNum.valueOf("2.5"));
        Num right = new NonDecimalDelegateNum(DecimalNum.valueOf(2));
        assertThat(ParameterResearch.compareScores(left, right)).isPositive();
        assertThat(ParameterResearch.compareScores(right, left)).isNegative();
        assertThat(ParameterResearch.compareScores(left, new NonDecimalDelegateNum(DecimalNum.valueOf("2.50"))))
                .isZero();
    }

    @Test
    void interruptedRunFinalizesObservedBatch() {
        // 取消操作必须完成所有待处理的引擎观测，否则即使整个批次已经结束，且中断发生在下一个循环之前，报告中的完成次数仍会不足。
        BarSeries series = series(1d, 2d, 3d);
        try {
            ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                    .decimal("a", 0, 100, 1)
                    .candidate((window, parameters) -> parameters.intValue("a"))
                    .maximize((candidate, window) -> {
                        Thread.currentThread().interrupt();
                        return ParameterResearch.ObjectiveEvaluation.of(window.series().numFactory().numOf(candidate));
                    })
                    .search(SearchPlan.genetic(1000, 7L, new ParameterResearch.GeneticSettings(4, 1, 2, 0.9, 0.1)))
                    .run();
            assertThat(report.terminationReason()).isEqualTo(TerminationReason.CANCELED);
            assertThat(report.counts().iterationsCompleted()).isEqualTo(1);
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void canceledRunCountsOnlyProcessedProposals() {
        // 在计数下一个提案之前，必须检查中断标志，否则被取消的批次可能会计算出从未经过标准化、验证或评估的提案数量。
        BarSeries series = series(1d, 2d, 3d);
        try {
            ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                    .decimal("a", 0, 100, 1)
                    .candidate((window, parameters) -> parameters.intValue("a"))
                    .maximize((candidate, window) -> {
                        Thread.currentThread().interrupt();
                        return ParameterResearch.ObjectiveEvaluation.of(window.series().numFactory().numOf(candidate));
                    })
                    .search(SearchPlan.grid(100))
                    .run();
            assertThat(report.terminationReason()).isEqualTo(TerminationReason.CANCELED);
            assertThat(report.counts().attempted()).isEqualTo(1);
            assertThat(report.counts().proposed()).isEqualTo(1);
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void researchWindowRejectsRangeThatOverflowsIntBarCount() {
        // 涵盖所有整数索引的包含范围会包裹整数
        // 减去零；验证过程必须使用长算术方式，并拒绝接受空序列，而应选择非空范围。
        BarSeries empty = new MockBarSeriesBuilder().build();
        assertThrows(IllegalArgumentException.class, () -> new ParameterResearch.ResearchWindow(empty,
                Integer.MIN_VALUE, Integer.MAX_VALUE, ParameterResearch.ResearchWindow.WindowPhase.TRAINING, "w"));
    }

    @Test
    void repairedCandidatesShareCanonicalIdentity() {
        // 两个修正后达到相同规范值的提案必须通过运行缓存进行去重：身份来自规范化集合，而非原始提案；否则，修正后的重复项会被重复计数。
        BarSeries series = series(1d, 2d, 3d);
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 2)
                .candidate((window, parameters) -> parameters.intValue("a"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .normalize((data, name, value) -> new ParameterValue(name, "2", true, "clamped"))
                .search(SearchPlan.grid(2))
                .run();
        assertThat(report.counts().proposed()).isEqualTo(2);
        assertThat(report.counts().repaired()).isEqualTo(2);
        assertThat(report.counts().attempted()).isEqualTo(1);
        assertThat(report.counts().duplicate()).isEqualTo(1);
        assertThat(report.counts().successful()).isEqualTo(1);
        assertThat(report.trainingLeaderboard()).hasSize(1);
    }

    @Test
    void geneticCrossoverAtFullRateStillExploresBeyondParents() {
        // crossoverRate=1.0
        // 必须通过统一的亲本等位基因选择来重新组合，而不是克隆第一个亲本：在禁用突变的情况下，全速率搜索仍然会评估基因组，而不是在第一代之后就停止。
        ParameterResearchReport report = ParameterResearch.<Integer>builder(series(1d, 2d, 3d))
                .integer("a", 1, 10)
                .integer("b", 1, 10)
                .candidate((window, parameters) -> parameters.intValue("a") + parameters.intValue("b"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.genetic(40, 13L, new ParameterResearch.GeneticSettings(4, 0, 2, 1.0, 0.0)))
                .run();

        assertThat(report.counts().attempted()).isGreaterThan(4);
    }

    private static ParameterResearchReport runGenetic(BarSeries series, long seed) {
        return ParameterResearch.<Integer>builder(series)
                .integer("a", 1, 10)
                .integer("b", 1, 10)
                .candidate((window, parameters) -> parameters.intValue("a") + parameters.intValue("b"))
                .maximize((candidate, window) -> ParameterResearch.ObjectiveEvaluation
                        .of(window.series().numFactory().numOf(candidate)))
                .search(SearchPlan.genetic(10, seed, new ParameterResearch.GeneticSettings(4, 1, 2, 0.9, 0.1)))
                .run();
    }

    /**
     * 测试编号，其算术和精确的小数值来源于一个封装的 {@link DecimalNum}，但 {@link #getDelegate()}
     * 的格式显示为非十进制标记，以证明排名永远不会解析代理文本。
     */
    private static final class NonDecimalDelegateNum implements Num {

        private static final long serialVersionUID = 1L;

        private final DecimalNum value;

        private NonDecimalDelegateNum(DecimalNum value) {
            this.value = value;
        }

        @Override
        public Number getDelegate() {
            BigDecimal delegate = value.getDelegate();
            return new Number() {
                private static final long serialVersionUID = 1L;

                @Override
                public int intValue() {
                    return delegate.intValue();
                }

                @Override
                public long longValue() {
                    return delegate.longValue();
                }

                @Override
                public float floatValue() {
                    return delegate.floatValue();
                }

                @Override
                public double doubleValue() {
                    return delegate.doubleValue();
                }

                @Override
                public String toString() {
                    return delegate.toPlainString() + "/delegate";
                }
            };
        }

        @Override
        public BigDecimal bigDecimalValue() {
            return value.bigDecimalValue();
        }

        @Override
        public String getName() {
            return "NonDecimalDelegateNum";
        }

        @Override
        public NumFactory getNumFactory() {
            return value.getNumFactory();
        }

        @Override
        public Num plus(Num augend) {
            return value.plus(augend);
        }

        @Override
        public Num minus(Num subtrahend) {
            return value.minus(subtrahend);
        }

        @Override
        public Num multipliedBy(Num multiplicand) {
            return value.multipliedBy(multiplicand);
        }

        @Override
        public Num dividedBy(Num divisor) {
            return value.dividedBy(divisor);
        }

        @Override
        public Num remainder(Num divisor) {
            return value.remainder(divisor);
        }

        @Override
        public Num floor() {
            return value.floor();
        }

        @Override
        public Num ceil() {
            return value.ceil();
        }

        @Override
        public Num pow(int n) {
            return value.pow(n);
        }

        @Override
        public Num pow(Num n) {
            return value.pow(n);
        }

        @Override
        public Num log() {
            return value.log();
        }

        @Override
        public Num exp() {
            return value.exp();
        }

        @Override
        public Num sqrt() {
            return value.sqrt();
        }

        @Override
        public Num sqrt(MathContext mathContext) {
            return value.sqrt(mathContext);
        }

        @Override
        public Num abs() {
            return value.abs();
        }

        @Override
        public Num negate() {
            return value.negate();
        }

        @Override
        public boolean isZero() {
            return value.isZero();
        }

        @Override
        public boolean isPositive() {
            return value.isPositive();
        }

        @Override
        public boolean isPositiveOrZero() {
            return value.isPositiveOrZero();
        }

        @Override
        public boolean isNegative() {
            return value.isNegative();
        }

        @Override
        public boolean isNegativeOrZero() {
            return value.isNegativeOrZero();
        }

        @Override
        public boolean isEqual(Num other) {
            return value.isEqual(other);
        }

        @Override
        public boolean isGreaterThan(Num other) {
            return value.isGreaterThan(other);
        }

        @Override
        public boolean isGreaterThanOrEqual(Num other) {
            return value.isGreaterThanOrEqual(other);
        }

        @Override
        public boolean isLessThan(Num other) {
            return value.isLessThan(other);
        }

        @Override
        public boolean isLessThanOrEqual(Num other) {
            return value.isLessThanOrEqual(other);
        }

        @Override
        public Num min(Num other) {
            return value.min(other);
        }

        @Override
        public Num max(Num other) {
            return value.max(other);
        }

        @Override
        public int compareTo(Num other) {
            return value.compareTo(other);
        }
    }
}
