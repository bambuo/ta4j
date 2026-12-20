/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.analysis.elliott.swing.SwingDetector;
import org.ta4j.core.analysis.elliott.swing.SwingDetectorResult;
import org.ta4j.core.analysis.elliott.swing.SwingDetectors;
import org.ta4j.core.analysis.elliott.swing.SwingPivot;
import org.ta4j.core.analysis.elliott.swing.SwingPivotType;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNum;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;

class StudyRunnerTest {

    private static final long SEED = 5_252_026L;

    @Test
    void calibrationCannotTouchForbiddenDate() {
        final StudyRunner.Partitions invalid = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2024, 1, 1), LocalDate.of(2024, 1, 2)),
                        new StudyRunner.Partition("validation", LocalDate.of(2024, 1, 3), LocalDate.of(2024, 1, 4)),
                        new StudyRunner.Partition("holdout", LocalDate.of(2024, 1, 5), LocalDate.of(2024, 1, 6))),
                LocalDate.of(2024, 1, 1));
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory,
                List.of(TopologyGrammar.MOTIVE_5, TopologyGrammar.CYCLE_5_3), List.of(), configuration(invalid, 1));

        assertThrows(IllegalStateException.class, () -> runner.evaluate(buildSeries(20), 0, 19));
    }

    @Test
    void evaluatesAtHighestPossibleBarIndexWithoutWrapping() {
        final int lastIndex = Integer.MAX_VALUE;
        final StudyRunner.Configuration configuration = new StudyRunner.Configuration(
                StudyRunner.Partitions.lockedDefault(), "max-index-test", SEED, List.of(2), 1, List.of(), "test",
                List.of());
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory,
                List.of(TopologyGrammar.MOTIVE_5, TopologyGrammar.CYCLE_5_3), List.of(), configuration);

        final StudyReport report = runner.evaluate("MAX", indexedSeries(buildSeries(1), lastIndex), lastIndex,
                lastIndex);

        assertTrue(report.h1()
                .modes()
                .get(0)
                .partitions()
                .stream()
                .anyMatch(partition -> partition.evaluationCount() == 1L));
    }

    @Test
    void sameSeedProducesIdenticalReport() {
        final StudyRunner.Configuration configuration = configuration(StudyRunner.Partitions.lockedDefault(), 2);
        final StudyRunner firstRunner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration);
        final StudyRunner secondRunner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration);

        final String first = firstRunner.evaluate("BTC", buildSeries(24), 0, 23).toJson();
        final String second = secondRunner.evaluate("BTC", buildSeries(24), 0, 23).toJson();

        assertEquals(first, second);
    }

    @Test
    void futureBarsDoNotChangeEarlierEvaluation() {
        final StudyRunner.Configuration configuration = configuration(StudyRunner.Partitions.lockedDefault(), 2);
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration);

        final String prefix = runner.evaluate("BTC", buildSeries(24), 0, 19).toJson();
        final String appended = runner.evaluate("BTC", buildSeries(40), 0, 19).toJson();

        assertEquals(prefix, appended);
    }

    @Test
    void fractalDetectorDoesNotLeakAppendedBars() {
        final StudyRunner.Partitions partitions = StudyRunner.Partitions.lockedDefault();
        final StudyRunner.Configuration configuration = new StudyRunner.Configuration(partitions, "fingerprint", SEED,
                List.of(2), 1,
                List.of(new DetectorRobustnessMatrix.DetectorSpec("fractal", () -> SwingDetectors.fractal(2))),
                "test-fractal", null);
        final StudyRunner runner = new StudyRunner(() -> SwingDetectors.fractal(2), grammars(), rules(), configuration);

        final String prefix = runner.evaluate("BTC", buildSeries(24), 0, 19).toJson();
        final String appended = runner.evaluate("BTC", buildSeries(40), 0, 19).toJson();

        assertEquals(prefix, appended);
    }

    @Test
    void ablationModesContainExactlyTheirSelectedRule() {
        final StudyRunner.Configuration configuration = configuration(StudyRunner.Partitions.lockedDefault(), 1);
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration);
        final StudyReport report = runner.evaluate("BTC", buildSeries(24), 0, 23);

        final StudyReport.ModeReport first = report.ablations()
                .stream()
                .filter(mode -> "+first".equals(mode.mode()))
                .findFirst()
                .orElseThrow();
        final StudyReport.ModeReport second = report.ablations()
                .stream()
                .filter(mode -> "+second".equals(mode.mode()))
                .findFirst()
                .orElseThrow();
        assertEquals(List.of("first"), first.activeRuleIds());
        assertEquals(List.of("second"), second.activeRuleIds());
        assertFalse(first.activeRuleIds().contains("second"));
        assertFalse(second.activeRuleIds().contains("first"));
    }

    @Test
    void realAndNullModeRowsSerializeActiveRulesUnderOneProperty() {
        final StudyRunner.Configuration configuration = configuration(StudyRunner.Partitions.lockedDefault(), 1);
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration);
        final StudyReport report = runner.evaluate("BTC", buildSeries(24), 0, 23);
        final JsonObject json = JsonParser.parseString(report.toJson()).getAsJsonObject();

        // 回归：null-ablation 模式行用于序列化它们的规则 ID
        // 当相应的真实H2 行使用“activeRules”时，与“activeRuleIds”相比，等效的逻辑数据无法在两个报告形状中合并。
        final List<JsonObject> modeRows = new ArrayList<>();
        for (final JsonElement ablation : json.getAsJsonArray("ablations")) {
            modeRows.add(ablation.getAsJsonObject());
        }
        for (final JsonElement nullReport : json.getAsJsonArray("nulls")) {
            for (final JsonElement nullMode : nullReport.getAsJsonObject().getAsJsonArray("modes")) {
                modeRows.add(nullMode.getAsJsonObject());
            }
        }
        assertFalse(modeRows.isEmpty());
        for (final JsonObject modeRow : modeRows) {
            assertTrue(modeRow.has("activeRules"), () -> "missing activeRules in " + modeRow);
            assertFalse(modeRow.has("activeRuleIds"));
        }

        // 统一的属性保留了每一行中的活跃规则值。
        final StudyReport.ModeReport firstAblation = report.ablations()
                .stream()
                .filter(mode -> "+first".equals(mode.mode()))
                .findFirst()
                .orElseThrow();
        assertEquals(firstAblation.activeRuleIds(),
                activeRulesOf(findModeRow(json.getAsJsonArray("ablations"), "+first")));
        for (int nullIndex = 0; nullIndex < report.nulls().size(); nullIndex++) {
            final JsonArray serializedModes = json.getAsJsonArray("nulls")
                    .get(nullIndex)
                    .getAsJsonObject()
                    .getAsJsonArray("modes");
            for (final StudyReport.NullModeReport nullMode : report.nulls().get(nullIndex).modes()) {
                assertEquals(nullMode.activeRuleIds(), activeRulesOf(findModeRow(serializedModes, nullMode.mode())));
            }
        }
    }

    @Test
    void mismatchedRuleEvidenceIdFailsBeforeAttribution() {
        // 回归：以前使用外部 ID 返回证据的规则
        // 被静默地归因于活跃规则的账本行。
        final StudyRunner.Configuration configuration = configuration(StudyRunner.Partitions.lockedDefault(), 1);
        final RelationshipRule mislabeled = new RelationshipRule() {
            @Override
            public String id() {
                return "foo";
            }

            @Override
            public RuleEvidence evaluate(final TopologyCandidate candidate) {
                return RuleEvidence.pass("bar", List.of("synthetic"), "mislabeled synthetic pass");
            }
        };
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), List.of(mislabeled),
                configuration);

        assertThrows(IllegalArgumentException.class, () -> runner.evaluate("BTC", buildSeries(24), 0, 23));
    }

    @Test
    void identicalRuleScoresKeepTheirMeanInsideTheObservedRange() {
        // 回归分析：将重复的 0.1 分数相加后，结果会偏离 0.1 一个 ulp 以上，而且
        // 因此，得出的平均值未能通过有序分数范围检查。
        final RelationshipRule constantScore = new RelationshipRule() {
            @Override
            public String id() {
                return "constant";
            }

            @Override
            public RuleEvidence evaluate(final TopologyCandidate candidate) {
                return RuleEvidence.scored("constant", 0.1, List.of("synthetic"), "constant score");
            }
        };
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), List.of(constantScore),
                configuration(StudyRunner.Partitions.lockedDefault(), 1));

        final StudyReport report = runner.evaluate("BTC", buildSeries(40), 0, 39);

        final String json = report.toJson();
        assertTrue(json.contains("\"constant\""), json);
        assertFalse(json.contains("0.10000000000000002"), json);
    }

    @Test
    void rejectsBlankAssetIdsBeforeEvaluation() {
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration(StudyRunner.Partitions.lockedDefault(), 1));
        assertThrows(IllegalArgumentException.class, () -> runner.evaluate(" ", buildSeries(24), 0, 23));
        assertThrows(IllegalArgumentException.class, () -> runner.evaluate(null, buildSeries(24), 0, 23));
    }

    @Test
    void rejectsBlankAndDuplicateRuleIds() {
        final StudyRunner.Configuration configuration = configuration(StudyRunner.Partitions.lockedDefault(), 1);
        assertThrows(IllegalArgumentException.class,
                () -> new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), List.of(rule(" ")), configuration));
        assertThrows(IllegalArgumentException.class, () -> new StudyRunner(StudyRunnerTest::detectorFactory, grammars(),
                List.of(rule("duplicate"), rule("duplicate")), configuration));
    }

    @Test
    void syntheticIntegrationProducesAllStudyModesAndSeparatedHypotheses() {
        final StudyRunner.Configuration configuration = configuration(StudyRunner.Partitions.lockedDefault(), 2);
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration);
        final StudyReport report = runner.evaluate("BTC", buildSeries(24), 0, 23);

        // H1 正是预注册的 MOTIVE_5 拓扑声明；其他调用语法属于竞争语法部分。H2 正是删除阶梯法（仅拓扑，每条规则一个阶梯，所有规则）。
        assertEquals(1, report.h1().modes().size());
        assertEquals(List.of("MOTIVE_5"), report.h1().modes().stream().map(StudyReport.ModeReport::grammar).toList());
        assertEquals(4, report.h2().modes().size());
        assertEquals(List.of("topology-only", "+first", "+second", "all-rules"),
                report.h2().modes().stream().map(StudyReport.ModeReport::mode).toList());
        assertEquals("H1", report.h1().id());
        assertEquals("H2", report.h2().id());
        assertEquals(6, report.competingGrammars().size());
        assertTrue(report.competingGrammars()
                .stream()
                .anyMatch(mode -> "competing-change-point-baseline".equals(mode.mode())));
        assertFalse(report.ablations().isEmpty());
        assertEquals(1, report.robustness().detectors().size());
        // 鲁棒性序列化必须包含检测器的结果，而不是一个空数组（回归分析：检测器从 JSON 负载中丢失）。
        assertTrue(report.toJson().contains("\"name\":\"synthetic\""));
        assertEquals(List.of("MOTIVE_5", "CYCLE_5_3"),
                report.nulls().stream().map(StudyReport.NullReport::grammar).toList());
        assertEquals(List.of(2, 2), report.nulls().stream().map(StudyReport.NullReport::blockLength).toList());
        final StudyReport.NullReport motiveNull = report.nulls().get(0);
        assertEquals(2 * motiveNull.partitions().size(), motiveNull.members().size());
        assertTrue(motiveNull.members().stream().allMatch(member -> member.partitions().size() == 1));
        assertTrue(report.toJson().contains("\"members\""));
        assertTrue(report.toJson().contains("protocolFingerprint"));
        assertTrue(report.toJson().contains("evidencePassRate"));
        assertTrue(report.toJson().contains("completeOccupancyRate"));
        assertTrue(report.toJson().contains("unique-topology-only"));
        assertTrue(report.toJson().contains("ambiguousCandidateEvidence"));
        final StudyReport.PartitionMetrics topologyPartition = report.h1()
                .modes()
                .get(0)
                .partitions()
                .stream()
                .filter(partition -> partition.evaluationCount() > 0)
                .findFirst()
                .orElseThrow();
        assertEquals(0L, topologyPartition.evidenceEvaluationCount());
        assertTrue(Double.isNaN(topologyPartition.evidencePassRate()));
        assertTrue(Double.isNaN(topologyPartition.jointPassRate()));
        assertTrue(report.toJson().contains("\"evidencePassRate\":null"));
        assertTrue(report.toJson().contains("\"jointPassRate\":null"));

        final StudyReport.ModeReport allRules = report.ablations()
                .stream()
                .filter(mode -> "all-rules".equals(mode.mode()))
                .findFirst()
                .orElseThrow();
        final StudyReport.PartitionMetrics jointPartition = allRules.partitions()
                .stream()
                .filter(partition -> partition.jointEvaluationCount() > 0)
                .findFirst()
                .orElseThrow();
        assertEquals(allRules.activeRuleIds().size(),
                jointPartition.evidenceEvaluationCount() / jointPartition.jointEvaluationCount());
        assertTrue(report.toJson().contains("\"jointEvaluationCount\""));
    }

    @Test
    void topologyModesRecordPerBarEvaluationsAndFiniteBounds() {
        final StudyRunner.Configuration configuration = configuration(StudyRunner.Partitions.lockedDefault(), 2);
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration);
        final StudyReport report = runner.evaluate("BTC", buildSeries(24), 0, 23);

        // 回归分析：拓扑记录循环一旦计算一次，就不会再重复计算。
        // 通过累积这些数值，使得每个H1/H2 分区在评估次数为零时仍有观测值被记录，而竞争基准则仍然在统计观测值。
        final StudyReport.ModeReport motive = report.h1()
                .modes()
                .stream()
                .filter(mode -> "MOTIVE_5".equals(mode.grammar()))
                .findFirst()
                .orElseThrow();
        assertTrue(motive.partitions().stream().anyMatch(p -> p.evaluationCount() > 0));
        assertTrue(report.h2()
                .modes()
                .stream()
                .flatMap(mode -> mode.partitions().stream())
                .anyMatch(p -> p.evaluationCount() > 0));
        assertFalse(report.toJson().contains("Infinity"));
        // 空基线必须涵盖预注册假设语法。
        assertTrue(report.toJson().contains("\"grammar\":\"MOTIVE_5\""));
        assertTrue(report.toJson().contains("\"grammar\":\"CYCLE_5_3\""));
        assertTrue(report.toJson().contains("\"primaryDetector\":\"synthetic-primary\""));

        final StudyReport.NullReport cycleNulls = report.nulls()
                .stream()
                .filter(nullReport -> "CYCLE_5_3".equals(nullReport.grammar()))
                .findFirst()
                .orElseThrow();
        assertEquals(4, cycleNulls.modes().size());
        final int expectedMemberMetrics = 2 * cycleNulls.partitions().size();
        assertEquals(expectedMemberMetrics, cycleNulls.members().size());
        assertTrue(cycleNulls.members().stream().allMatch(member -> member.partitions().size() == 1));
        assertEquals((long) cycleNulls.partitions().size(),
                cycleNulls.members().stream().map(StudyReport.NullMemberMetrics::partition).distinct().count());
        assertTrue(cycleNulls.modes().stream().allMatch(mode -> mode.members().size() == expectedMemberMetrics));
        assertTrue(cycleNulls.modes().stream().anyMatch(mode -> mode.activeRuleIds().size() == rules().size()));
        assertTrue(report.toJson().contains("\"modes\""));
        assertTrue(report.toJson().contains("\"partition\":\"calibration\""));
    }

    @Test
    void calibrationNullBaselineIgnoresFutureReturns() {
        final StudyRunner.Partitions partitions = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 1, 12)),
                        new StudyRunner.Partition("validation", LocalDate.of(2018, 1, 13), LocalDate.of(2018, 1, 20)),
                        new StudyRunner.Partition("holdout", LocalDate.of(2018, 1, 21), LocalDate.of(2018, 1, 31))),
                LocalDate.of(2024, 1, 1));
        final StudyRunner.Configuration configuration = configuration(partitions, 2);
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration);

        // 在校准窗口期间是相同的；之后则变得截然不同。
        final BarSeries baseSeries = buildSeries(24);
        final BarSeries mutatedTail = buildMutatedSeries(24, 12, 3.0d);

        final StudyReport baseReport = runner.evaluate("BTC", baseSeries, 0, 23);
        final StudyReport mutatedReport = runner.evaluate("BTC", mutatedTail, 0, 23);

        // 回归分析：空集合曾经是从完整的因果数据中提取出来的
        // 窗口按日期拆分，因此校准基线包含了验证和保留样本的结果。
        final StudyReport.NullReport baseNulls = baseReport.nulls()
                .stream()
                .filter(report -> "MOTIVE_5".equals(report.grammar()))
                .findFirst()
                .orElseThrow();
        final StudyReport.NullReport mutatedNulls = mutatedReport.nulls()
                .stream()
                .filter(report -> "MOTIVE_5".equals(report.grammar()))
                .findFirst()
                .orElseThrow();
        final StudyReport.PartitionMetrics baseCalibration = baseNulls.partitions()
                .stream()
                .filter(metrics -> "calibration".equals(metrics.partition()))
                .findFirst()
                .orElseThrow();
        final StudyReport.PartitionMetrics mutatedCalibration = mutatedNulls.partitions()
                .stream()
                .filter(metrics -> "calibration".equals(metrics.partition()))
                .findFirst()
                .orElseThrow();
        assertTrue(baseCalibration.evaluationCount() > 0);
        assertEquals(baseCalibration, mutatedCalibration);
    }

    @Test
    void changePointBaselineStabilityTracksChangePositions() {
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration(StudyRunner.Partitions.lockedDefault(), 1));
        final StudyReport report = runner.evaluate("BTC", alternatingChangeSeries(24), 0, 23);
        final StudyReport.ModeReport baseline = report.competingGrammars()
                .stream()
                .filter(mode -> "competing-change-point-baseline".equals(mode.mode()))
                .findFirst()
                .orElseThrow();

        // 每次温心后的 K 线都是一种信号变化。因此，需要区分不同的持仓标签，而不是将所有变化都视为一个单一的符号。
        assertTrue(baseline.partitions().get(0).labelStabilityJaccard() < 0.1d);
    }

    @Test
    void changePointBaselineRejectsInfiniteCloses() {
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration(StudyRunner.Partitions.lockedDefault(), 1));
        // 回归：收盘窗口 1，+无穷大，1 产生的信号与之前相反
        // 无限的差分，其符号比较结果会识别出一个“幻影变化点”。非无限的闭区间则必须终止分类过程，而不是落入任何分区度量桶中。
        final IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () -> runner
                .evaluate("BTC", nonFiniteCloseSeries("synthetic-infinite-close", Double.POSITIVE_INFINITY), 0, 7));
        assertTrue(exception.getMessage().contains("finite"));
    }

    @Test
    void changePointBaselineRejectsNaNcloses() {
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration(StudyRunner.Partitions.lockedDefault(), 1));
        // 回归：一个 NaN 的收盘价，同时具有 NaN 和 NaN 的 Delta 符号
        // predicates 默默地将其分类为变化或稳定样本。
        final IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> runner.evaluate("BTC", nonFiniteCloseSeries("synthetic-nan-close", Double.NaN), 0, 7));
        assertTrue(exception.getMessage().contains("finite"));
    }

    @Test
    void competingAlternativeGrammarRetainsNoMatchForContradictoryTails() {
        final StudyRunner.Configuration configuration = configuration(StudyRunner.Partitions.lockedDefault(), 1);
        final StudyRunner fallingRunner = new StudyRunner(StudyRunnerTest::scriptedDetector, grammars(), rules(),
                configuration);
        final StudyReport fallingReport = fallingRunner.evaluate("BTC", buildFallingSeries(24), 0, 23);

        // 回归分析：一个双枢轴后缀满足一种方向性
        // 每个非水平尾部都有一个主导腿，这使得 noMatchRate
        // 无法到达，并且膨胀形成的计数也不准确。现在出现的下降之字形与“5+5”不符，因为这与可观察窗口内的任何方向性主导部分相矛盾。
        final StudyReport.ModeReport fivePlusFive = fallingReport.competingGrammars()
                .stream()
                .filter(mode -> "competing-5+5".equals(mode.mode()))
                .findFirst()
                .orElseThrow();
        assertEquals(0, fivePlusFive.partitions().get(0).completeCount());
        assertEquals(0, fivePlusFive.partitions().get(0).formingCount());
        assertTrue(fivePlusFive.partitions().get(0).noMatchCount() > 0);

    }

    @Test
    void defaultFingerprintIsAnHonestUnpinnedToken() {
        assertEquals("in-kernel-default-unpinned", StudyRunner.Configuration.lockedDefault().protocolFingerprint());
    }

    @Test
    void robustnessDefaultsMatchTheFrozenProtocolMatrix() {
        assertEquals(List.of("fractal-w3", "fractal-w5", "prominence-default", "slope-change-w5"),
                DetectorRobustnessMatrix.defaults().stream().map(DetectorRobustnessMatrix.DetectorSpec::name).toList());
    }

    @Test
    public void competingGrammarRequiresAnExtremeAtTheSegmentJunction() {
        final List<ConfirmedPivot> laterExtension = alternatingWindow(
                new double[] { 10, 12, 11, 14, 12, 13, 11, 15, 13, 16, 14 });

        assertTrue(StudyRunner.AlternativeGrammar.of("5+5").matches(laterExtension).isEmpty());
        final List<ConfirmedPivot> impossiblePrefix = alternatingWindow(new double[] { 10, 12, 11, 14, 12, 13 });
        assertTrue(StudyRunner.AlternativeGrammar.of("5+5").partialMatches(impossiblePrefix).isEmpty());
    }

    @Test
    void duplicateTenLegCompetitorIsNotAccepted() {
        assertThrows(IllegalArgumentException.class, () -> StudyRunner.AlternativeGrammar.of("7+3"));
    }

    @Test
    void alternativeGrammarsRetainPlacementAtExactHorizon() {
        // 十三个枢轴点使得第一个完整的“3+3”窗口结束时间非常精确
        // 在最新的转折点之后有一个模式长度（终点==
        // pivots.size() - 必需。文档中描述的包容性范围使该元素能够与最新的窗口一起显示。
        final List<ConfirmedPivot> pivots = alternatingWindow(
                new double[] { 0, 10, 5, 20, 8, 15, 10, 18, 12, 25, 14, 22, 16 });

        assertTrue(StudyRunner.AlternativeGrammar.of("3+3").matches(pivots).contains("0-6"));
        assertTrue(StudyRunner.AlternativeGrammar.of("3+3").matches(pivots).contains("6-12"));
    }

    @Test
    public void alternativeGrammarRejectsNonExtremePartialJunctions() {
        final List<ConfirmedPivot> pivots = alternatingWindow(new double[] { 0, 10, 5, 20, 8, 20 });

        assertEquals(Set.of("BULLISH:0-5"), StudyRunner.AlternativeGrammar.of("3+3").partialMatches(pivots));
    }

    @Test
    void alternativeGrammarsRejectTheWrongOriginPivotType() {
        final List<ConfirmedPivot> bearish = alternatingWindow(
                new double[] { 14, 12, 13, 10, 12, 8, 11, 9, 10, 8.5d, 9 });
        bearish.set(0, new ConfirmedPivot(0, 1, DoubleNum.valueOf(14), SwingPivotType.LOW));

        assertTrue(StudyRunner.AlternativeGrammar.of("5+5").matches(bearish).isEmpty());
    }

    private static List<ConfirmedPivot> alternatingWindow(final double[] prices) {
        final List<ConfirmedPivot> pivots = new ArrayList<>();
        for (int i = 0; i < prices.length; i++) {
            pivots.add(new ConfirmedPivot(i, i + 1, DoubleNum.valueOf(prices[i]),
                    i % 2 == 0 ? SwingPivotType.LOW : SwingPivotType.HIGH));
        }
        return pivots;
    }

    private static List<TopologyGrammar> grammars() {
        return List.of(TopologyGrammar.MOTIVE_5, TopologyGrammar.CORRECTIVE_3, TopologyGrammar.CYCLE_5_3);
    }

    private static List<RelationshipRule> rules() {
        return List.of(rule("first"), rule("second"));
    }

    private static RelationshipRule rule(final String id) {
        return new RelationshipRule() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public RuleEvidence evaluate(final TopologyCandidate candidate) {
                return RuleEvidence.pass(id, List.of("synthetic"), "synthetic pass");
            }
        };
    }

    private static StudyRunner.Configuration configuration(final StudyRunner.Partitions partitions,
            final int ensembleSize) {
        return new StudyRunner.Configuration(partitions,
                "b92d667cdbf951aac8d0519006a31e097bc88d26e399b04dd9a89e6353729100", SEED, List.of(2), ensembleSize,
                List.of(new DetectorRobustnessMatrix.DetectorSpec("synthetic", StudyRunnerTest::detectorFactory)),
                "synthetic-primary", null);
    }

    private static SwingDetector detectorFactory() {
        return (series, index, degree) -> {
            final int[] pivotIndices = { 1, 3, 5, 7, 9, 11, 13, 15, 17 };
            final List<SwingPivot> pivots = new ArrayList<>();
            for (int pivotIndex : pivotIndices) {
                if (pivotIndex >= series.getBeginIndex() && pivotIndex <= index && pivotIndex <= series.getEndIndex()) {
                    final SwingPivotType type = pivotIndex % 4 == 1 ? SwingPivotType.LOW : SwingPivotType.HIGH;
                    pivots.add(new SwingPivot(pivotIndex, series.getBar(pivotIndex).getClosePrice(), type));
                }
            }
            return new SwingDetectorResult(pivots, List.of());
        };
    }

    /**
     * 类似于 {@link #buildSeries(int)}，但是将 {@code fromIndex} 的每个收盘价按照 {@code factor}
     * 的比例进行缩放。
     */
    private static BarSeries buildMutatedSeries(final int count, final int fromIndex, final double factor) {
        final BarSeries series = new BaseBarSeriesBuilder().withName("synthetic-mutated").build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        for (int index = 0; index < count; index++) {
            final double close = syntheticClose(index) * (index >= fromIndex ? factor : 1.0d);
            series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(close)
                    .highPrice(close + 1)
                    .lowPrice(Math.max(0.01d, close - 1))
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }
        return series;
    }

    private static BarSeries buildSeries(final int count) {
        final BarSeries series = new BaseBarSeriesBuilder().withName("synthetic").build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        for (int index = 0; index < count; index++) {
            final double close = syntheticClose(index);
            series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(close)
                    .highPrice(close + 1)
                    .lowPrice(close - 1)
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }
        return series;
    }

    private static BarSeries alternatingChangeSeries(final int count) {
        final BarSeries series = new BaseBarSeriesBuilder().withName("synthetic-alternating-changes").build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        for (int index = 0; index < count; index++) {
            final double close = index % 2 == 0 ? 100.0d : 101.0d;
            series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(close)
                    .highPrice(close + 1)
                    .lowPrice(close - 1)
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }
        return series;
    }

    /**
     * 最后一个收盘点不是有限值的八根 K 线组合； 每个脚本检测器 pivottrend 指标都会保持一个有限的闭合区间，因此只有变化点基线会触及被损坏的 K
     * 线。
     */
    private static BarSeries nonFiniteCloseSeries(final String name, final double nonFiniteClose) {
        final BarSeries series = new BaseBarSeriesBuilder().withName(name)
                .withNumFactory(DoubleNumFactory.getInstance())
                .build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        final double[] closes = { 1, 2, 1, 2, 1, 1, nonFiniteClose, 1 };
        for (int index = 0; index < closes.length; index++) {
            final double close = closes[index];
            series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(close)
                    .highPrice(Double.isFinite(close) ? close + 1 : close)
                    .lowPrice(Double.isFinite(close) ? close - 1 : close)
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }
        return series;
    }

    private static double syntheticClose(final int index) {
        return switch (index) {
        case 1 -> 100;
        case 3 -> 120;
        case 5 -> 110;
        case 7 -> 140;
        case 9 -> 130;
        case 11 -> 160;
        case 13 -> 150;
        case 15 -> 180;
        case 17 -> 170;
        default -> 100 + index;
        };
    }

    @Test
    void alternativeGrammarRetiresHistoricalMatches() {
        final StudyRunner.Partitions partitions = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 2, 15))),
                LocalDate.of(2024, 1, 1));
        final StudyRunner.Configuration configuration = configuration(partitions, 1);
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::scriptedDetector, grammars(), rules(),
                configuration);

        // 两个连续的“3+3”窗口：位于最新枢轴点后一个模式长度之外的位置将被移除，因此晚期的 K 线将根据实时假设进行评判，而不是停留在“不确定”状态。
        final StudyReport report = runner.evaluate("BTC", buildDoublePatternSeries(42), 0, 41);
        final StudyReport.ModeReport threePlusThree = report.competingGrammars()
                .stream()
                .filter(mode -> "competing-3+3".equals(mode.mode()))
                .findFirst()
                .orElseThrow();
        final StudyReport.PartitionMetrics calibration = threePlusThree.partitions().get(0);
        assertTrue(calibration.completeCount() > 0);
        // 重叠的实时定位仍然存在竞争（存在歧义），过时的历史记录会回归（在重叠后完全返回），而定位之间的间隙则显示无匹配结果。
        assertTrue(calibration.ambiguousCount() > 0);
        assertTrue(calibration.noMatchCount() > 0);
        // 在相邻的、具有模糊性的 K 线中切换位置身份时，必须将其视为不稳定性，而不是常量的 Jaccard 系数 1。
        assertTrue(calibration.labelStabilityJaccard() < 1.0d);
    }

    /**
     * 检测器脚本在每奇数索引的 K 线中交替进行 LOW/HIGH pivots，并以该 K 线的收盘价作为基准；仅通过系列数据就能形成该模式。
     */
    private static SwingDetector scriptedDetector() {
        return (series, index, degree) -> {
            final List<SwingPivot> pivots = new ArrayList<>();
            for (int pivotIndex = 1; pivotIndex <= index && pivotIndex <= series.getEndIndex(); pivotIndex += 2) {
                if (pivotIndex >= series.getBeginIndex()) {
                    final SwingPivotType type = pivotIndex % 4 == 1 ? SwingPivotType.LOW : SwingPivotType.HIGH;
                    pivots.add(new SwingPivot(pivotIndex, series.getBar(pivotIndex).getClosePrice(), type));
                }
            }
            return new SwingDetectorResult(pivots, List.of());
        };
    }

    @Test
    void nullBaselineRestrictsToRequestedRange() {
        final StudyRunner.Partitions partitions = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 1, 12)),
                        new StudyRunner.Partition("validation", LocalDate.of(2018, 1, 13), LocalDate.of(2018, 1, 20)),
                        new StudyRunner.Partition("holdout", LocalDate.of(2018, 1, 21), LocalDate.of(2018, 1, 31))),
                LocalDate.of(2024, 1, 1));
        final StudyRunner.Configuration configuration = configuration(partitions, 1);
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration);

        // 请求 6 到 11 根 K 线时，同一记录中的空成员必须保持不变
        // 窗口以真实模式显示；他们习惯于从第一根 K 线开始记录，填充分区以呈现从未观察到的真实报告。
        final BarSeries series = buildWickSeries();
        final StudyReport report = runner.evaluate("BTC", series, 6, 11);
        final StudyReport.NullReport nulls = report.nulls()
                .stream()
                .filter(nullReport -> "MOTIVE_5".equals(nullReport.grammar()))
                .findFirst()
                .orElseThrow();
        final long calibrationBars = nulls.partitions()
                .stream()
                .mapToLong(StudyReport.PartitionMetrics::evaluationCount)
                .sum();
        assertEquals(6L, calibrationBars);
    }

    @Test
    void movingWindowNullBaselineTranslatesRequestedStart() {
        final StudyRunner.Partitions partitions = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 1, 12)),
                        new StudyRunner.Partition("validation", LocalDate.of(2018, 1, 13), LocalDate.of(2018, 1, 20)),
                        new StudyRunner.Partition("holdout", LocalDate.of(2018, 1, 21), LocalDate.of(2018, 1, 31))),
                LocalDate.of(2024, 1, 1));
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration(partitions, 1));

        // 一个滚动窗口，其前八根 K 线被丢弃：beginIndex=8，因此请求中的源 K 线 10..15 必须映射到成员坐标
        // 2..7。在它们的原始索引位置记录这些 K 线，这样就不会落后于任何成员 K 线，也不会产生任何影响。
        final BarSeries series = buildRollingWindowSeries(20, 12);
        assertEquals(8, series.getBeginIndex());
        final StudyReport report = runner.evaluate("BTC", series, 10, 15);
        final StudyReport.NullReport nulls = report.nulls()
                .stream()
                .filter(nullReport -> "MOTIVE_5".equals(nullReport.grammar()))
                .findFirst()
                .orElseThrow();
        long calibrationBars = 0;
        long validationBars = 0;
        StudyReport.PartitionMetrics calibrationMetrics = null;
        StudyReport.PartitionMetrics validationMetrics = null;
        for (final StudyReport.PartitionMetrics metrics : nulls.partitions()) {
            if ("calibration".equals(metrics.partition())) {
                calibrationBars += metrics.evaluationCount();
                calibrationMetrics = metrics;
            } else if ("validation".equals(metrics.partition())) {
                validationBars += metrics.evaluationCount();
                validationMetrics = metrics;
            }
        }
        assertEquals(2L, calibrationBars);
        assertEquals(4L, validationBars);
        // 空成员是重新分等级的子系列；记录的边界必须转换回源坐标，因此空值和真实度量值
        // 边界是可比的（成员 2..3 == 源 10..11，成员）
        // 4..7 == 源 12..15)
        assertNotNull(calibrationMetrics);
        assertEquals(10, calibrationMetrics.fromIndex());
        assertEquals(11, calibrationMetrics.toIndex());
        assertNotNull(validationMetrics);
        assertEquals(12, validationMetrics.fromIndex());
        assertEquals(15, validationMetrics.toIndex());
    }

    @Test
    void scriptedDetectorsExcludeTrimmedPivots() {
        final BarSeries series = buildRollingWindowSeries(20, 12);

        assertEquals(List.of(9, 11, 13, 15, 17),
                detectorFactory().detectPivots(series, series.getEndIndex()).stream().map(SwingPivot::index).toList());
        assertEquals(List.of(9, 11, 13, 15, 17, 19),
                scriptedDetector().detectPivots(series, series.getEndIndex()).stream().map(SwingPivot::index).toList());
    }

    @Test
    void rejectsDuplicateNullBlockLengths() {
        final StudyRunner.Partitions partitions = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 1, 31))),
                LocalDate.of(2024, 1, 1));
        // 重复的数据块长度会导致相同的数据集被重复计算两次，从而在每个汇总结果中造成重复计数。
        assertThrows(IllegalArgumentException.class, () -> new StudyRunner.Configuration(partitions,
                "b92d667cdbf951aac8d0519006a31e097bc88d26e399b04dd9a89e6353729100", SEED, List.of(2, 2), 1,
                List.of(new DetectorRobustnessMatrix.DetectorSpec("synthetic", StudyRunnerTest::detectorFactory)),
                "synthetic-primary", null));
    }

    @Test
    void rejectsDuplicateRobustnessDetectorNames() {
        final StudyRunner.Partitions partitions = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 1, 31))),
                LocalDate.of(2024, 1, 1));
        final List<DetectorRobustnessMatrix.DetectorSpec> detectors = List.of(
                new DetectorRobustnessMatrix.DetectorSpec("duplicate", StudyRunnerTest::detectorFactory),
                new DetectorRobustnessMatrix.DetectorSpec("duplicate", StudyRunnerTest::detectorFactory));

        assertThrows(IllegalArgumentException.class,
                () -> new StudyRunner.Configuration(partitions,
                        "b92d667cdbf951aac8d0519006a31e097bc88d26e399b04dd9a89e6353729100", SEED, List.of(2), 1,
                        detectors, "synthetic-primary", null));
    }

    @Test
    void rejectsUnknownCompetingMode() {
        final StudyRunner.Partitions partitions = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 1, 31))),
                LocalDate.of(2024, 1, 1));
        // 一个冻结的协议绝不能默默地扩大其声明的竞争集合。
        assertThrows(IllegalArgumentException.class,
                () -> new StudyRunner.Configuration(partitions,
                        "b92d667cdbf951aac8d0519006a31e097bc88d26e399b04dd9a89e6353729100", SEED, List.of(2), 1,
                        List.of(), "synthetic-primary", List.of("undeclared-mode")));
    }

    @Test
    void rejectsDuplicateCompetingModes() {
        final StudyRunner.Partitions partitions = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 1, 31))),
                LocalDate.of(2024, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new StudyRunner.Configuration(partitions,
                        "b92d667cdbf951aac8d0519006a31e097bc88d26e399b04dd9a89e6353729100", SEED, List.of(2), 1,
                        List.of(), "synthetic-primary", List.of("3+3", "3+3")));
    }

    @Test
    void declaredCompetingModesRunExactly() {
        final StudyRunner.Partitions partitions = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 1, 31))),
                LocalDate.of(2024, 1, 1));
        final StudyRunner.Configuration configuration = new StudyRunner.Configuration(partitions,
                "b92d667cdbf951aac8d0519006a31e097bc88d26e399b04dd9a89e6353729100", SEED, List.of(2), 1, List.of(),
                "synthetic-primary", List.of("3+3"));
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration);
        final StudyReport report = runner.evaluate("BTC", buildSeries(24), 0, 23);

        assertEquals(List.of("3+3"), report.competingGrammars().stream().map(StudyReport.ModeReport::grammar).toList());
    }

    @Test
    void rejectsDuplicateGrammarEntries() {
        final StudyRunner.Partitions partitions = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 1, 31))),
                LocalDate.of(2024, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new StudyRunner(StudyRunnerTest::detectorFactory,
                        List.of(TopologyGrammar.MOTIVE_5, TopologyGrammar.CYCLE_5_3, TopologyGrammar.MOTIVE_5), rules(),
                        configuration(partitions, 1)));
    }

    @Test
    void nullsRecordNothingWhenEvaluationWindowPrecedesSeries() {
        // toIndex 在序列开始处被限制在一个空的评估窗口中；
        // 真实模式不记录任何数据，因此空分区也必须是空的，而不是与完整序列成员观测值进行比较。
        final StudyRunner.Configuration configuration = configuration(StudyRunner.Partitions.lockedDefault(), 2);
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration);
        final StudyReport report = runner.evaluate("BTC", buildSeries(24), -4, -1);

        assertFalse(report.nulls().isEmpty());
        for (final StudyReport.NullReport nullReport : report.nulls()) {
            for (final StudyReport.PartitionMetrics partition : nullReport.partitions()) {
                assertEquals(0L, partition.evaluationCount(), () -> "non-empty null partition " + partition);
            }
        }
    }

    @Test
    void singleBarPartitionRecordsConfiguredNullMembers() {
        // 回归：一个分区，其因果前缀恰好只包含一根 K 线
        // 跳过所有空成员（冻结的引导阶段需要两根 K 线），将其空指标在零次评估中保持不变，而实际模式仍会记录唯一的 K 线，表示为
        // INSUFFICIENT_HISTORY。
        final StudyRunner.Partitions partitions = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 1, 1)),
                        new StudyRunner.Partition("validation", LocalDate.of(2018, 1, 2), LocalDate.of(2018, 1, 12)),
                        new StudyRunner.Partition("holdout", LocalDate.of(2018, 2, 1), LocalDate.of(2018, 2, 28))),
                LocalDate.of(2024, 1, 1));
        final int ensembleSize = 2;
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration(partitions, ensembleSize));

        final StudyReport report = runner.evaluate("BTC", buildSeries(24), 0, 23);

        // 对称锚点：真实的H1 模式会观察到唯一的校准条，并记为 INSUFFICIENT_HISTORY。
        final StudyReport.PartitionMetrics realCalibration = report.h1()
                .modes()
                .stream()
                .filter(mode -> "MOTIVE_5".equals(mode.grammar()))
                .findFirst()
                .orElseThrow()
                .partitions()
                .stream()
                .filter(partition -> "calibration".equals(partition.partition()))
                .findFirst()
                .orElseThrow();
        assertEquals(1L, realCalibration.evaluationCount());
        assertEquals(1L, realCalibration.insufficientHistoryCount());

        assertFalse(report.nulls().isEmpty());
        for (final StudyReport.NullReport nullReport : report.nulls()) {
            final StudyReport.PartitionMetrics calibration = partitionMetrics(nullReport.partitions(), "calibration");
            assertEquals((long) ensembleSize, calibration.evaluationCount(),
                    () -> "calibration evaluations for " + nullReport.grammar());
            assertEquals((long) ensembleSize, calibration.insufficientHistoryCount(),
                    () -> "calibration state for " + nullReport.grammar());
            for (final StudyReport.NullMemberMetrics member : nullReport.members()) {
                if (!"calibration".equals(member.partition())) {
                    continue;
                }
                assertEquals(1L, member.partitions().get(0).evaluationCount(),
                        () -> "member " + member.memberIndex() + " of " + nullReport.grammar());
                assertEquals(1L, member.partitions().get(0).insufficientHistoryCount(),
                        () -> "member state " + member.memberIndex() + " of " + nullReport.grammar());
            }
            // 普通的多 K 线分区会保留其生成的集合，而无 K 线分区则保持为空。
            assertTrue(partitionMetrics(nullReport.partitions(), "validation").evaluationCount() > 0);
            assertEquals(0L, partitionMetrics(nullReport.partitions(), "holdout").evaluationCount());
            assertTrue(Double.isNaN(partitionMetrics(nullReport.partitions(), "calibration").labelStabilityJaccard()),
                    "one observation per member must not create cross-member stability");
            if ("CYCLE_5_3".equals(nullReport.grammar())) {
                for (final StudyReport.NullModeReport mode : nullReport.modes()) {
                    final long calibrationMembers = mode.members()
                            .stream()
                            .filter(member -> "calibration".equals(member.partition()))
                            .count();
                    assertEquals((long) ensembleSize, calibrationMembers);
                    assertTrue(mode.members()
                            .stream()
                            .filter(member -> "calibration".equals(member.partition()))
                            .allMatch(member -> member.partitions().get(0).evaluationCount() == 1L
                                    && member.partitions().get(0).insufficientHistoryCount() == 1L));
                }
            }
        }
    }

    @Test
    void observerLeavesReportUnchangedAndSeesOnlyRealDataSections() {
        final StudyRunner.Configuration configuration = configuration(StudyRunner.Partitions.lockedDefault(), 2);
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration);
        final RecordingObserver observer = new RecordingObserver();

        final String withoutObserver = runner.evaluate("BTC", buildSeries(24), 0, 23).toJson();
        final String withObserver = runner.evaluate("BTC", buildSeries(24), 0, 23, observer).toJson();

        assertEquals(withoutObserver, withObserver);
        assertEquals(Set.of("h1", "h2", "competing", "robustness"), Set.copyOf(observer.sections));
        assertTrue(observer.scopes.stream()
                .allMatch(scope -> scope.nullBlockLength() == -1 && scope.nullMemberIndex() == -1));
        assertTrue(observer.recordedIndices.stream().allMatch(index -> index >= 0 && index <= 23));
    }

    @Test
    public void observerSharesImmutableRuleEvidenceWithMetricsWithoutReevaluation() {
        final int[] evaluations = { 0 };
        final RelationshipRule counted = new RelationshipRule() {
            @Override
            public String id() {
                return "counted";
            }

            @Override
            public RuleEvidence evaluate(final TopologyCandidate candidate) {
                evaluations[0]++;
                return RuleEvidence.pass(id(), List.of("synthetic"), "counted pass");
            }
        };
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), List.of(counted),
                configuration(StudyRunner.Partitions.lockedDefault(), 1));
        final BarSeries series = buildSeries(24);
        final String withoutObserver = runner.evaluate("BTC", series, 0, 23).toJson();
        final int withoutObserverEvaluations = evaluations[0];
        evaluations[0] = 0;
        final int[] observedEvidence = { 0, 0 };
        final StudyObserver observer = new StudyObserver() {
            @Override
            public void topology(final Scope scope, final String partition, final int recordedIndex,
                    final Instant asOfEnd, final List<ConfirmedPivot> visiblePivots, final TopologyAnalysis analysis,
                    final List<List<RuleEvidence>> candidateEvidence) {
                if (candidateEvidence.isEmpty()) {
                    return;
                }
                assertThrows(UnsupportedOperationException.class, candidateEvidence::clear);
                for (final List<RuleEvidence> evidence : candidateEvidence) {
                    if (!evidence.isEmpty()) {
                        assertThrows(UnsupportedOperationException.class, evidence::clear);
                        observedEvidence[analysis.status() == TopologyStatus.COMPLETE ? 0 : 1] += evidence.size();
                    }
                }
            }

            @Override
            public void alternative(final Scope scope, final String partition, final int recordedIndex,
                    final Instant asOfEnd, final List<ConfirmedPivot> visiblePivots, final String outcome,
                    final Set<String> labels) {
                // 此回归仅计算关系规则评估。
            }
        };
        final String withObserver = runner.evaluate("BTC", series, 0, 23, observer).toJson();

        assertEquals(withoutObserver, withObserver);
        assertTrue(observedEvidence[0] > 0, "fixture must include complete candidates with active rules");
        assertEquals(withoutObserverEvaluations + observedEvidence[1], evaluations[0],
                "complete-candidate evidence is consumed once by both observer and metrics");
    }

    @Test
    void replayedNullMemberMatchesItsFullEnsembleEntries() {
        // 单根 K 线校准练习了与普通的多根 K 线前缀一起使用的简化单根 K 线零路径。
        final StudyRunner.Partitions partitions = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 1, 1)),
                        new StudyRunner.Partition("validation", LocalDate.of(2018, 1, 2), LocalDate.of(2018, 1, 12)),
                        new StudyRunner.Partition("holdout", LocalDate.of(2018, 1, 13), LocalDate.of(2018, 2, 28))),
                LocalDate.of(2024, 1, 1));
        final int ensembleSize = 3;
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration(partitions, ensembleSize));
        final BarSeries series = buildSeries(24);
        final StudyReport report = runner.evaluate("BTC", series, 0, 23);

        for (int memberIndex = 0; memberIndex < ensembleSize; memberIndex++) {
            final RecordingObserver observer = new RecordingObserver();
            final List<StudyRunner.NullMemberReplay> replays = runner.replayNullMember(series, 0, 23, 2, memberIndex,
                    observer);

            assertFalse(replays.isEmpty());
            for (final StudyRunner.NullMemberReplay replay : replays) {
                final String label = replay.grammar() + "/" + replay.mode() + " member " + memberIndex;
                assertEquals(expectedNullMembers(report, replay, memberIndex), replay.partitions(), label);
                assertTrue(replay.partitions()
                        .stream()
                        .anyMatch(member -> "calibration".equals(member.partition())
                                && member.partitions().get(0).evaluationCount() == 1L),
                        label);
                for (final StudyReport.NullMemberMetrics member : replay.partitions()) {
                    final long observed = observer.countFor(replay.grammar(), replay.mode(), member.partition());
                    assertEquals(member.partitions().get(0).evaluationCount(), observed,
                            label + " partition " + member.partition() + " trace records");
                }
            }
            final int member = memberIndex;
            assertFalse(observer.scopes.isEmpty());
            assertTrue(observer.scopes.stream()
                    .allMatch(scope -> "null".equals(scope.section()) && scope.nullBlockLength() == 2
                            && scope.nullMemberIndex() == member));
        }
        assertThrows(IllegalArgumentException.class, () -> runner.replayNullMember(series, 0, 23, 3, 0, null));
        assertThrows(IllegalArgumentException.class,
                () -> runner.replayNullMember(series, 0, 23, 2, ensembleSize, null));
    }

    @Test
    void replayedNullMemberReportsPivotsInSourceCoordinatesOnRollingSeries() {
        // 一个滚动序列从索引 0 之后开始，而空成员则被重新定位
        // 直至 0；每个被观察到的枢轴点必须共享相同索引的坐标。
        final StudyRunner.Partitions partitions = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 3, 31))),
                LocalDate.of(2024, 1, 1));
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration(partitions, 1));
        final BarSeries series = buildRollingWindowSeries(40, 24);
        final RecordingObserver observer = new RecordingObserver();

        runner.replayNullMember(series, series.getBeginIndex(), series.getEndIndex(), 2, 0, observer);

        assertTrue(series.getBeginIndex() > 0);
        assertFalse(observer.pivots.isEmpty());
        for (int i = 0; i < observer.pivots.size(); i++) {
            final ConfirmedPivot pivot = observer.pivots.get(i);
            final int asOf = observer.pivotAsOf.get(i);
            assertTrue(pivot.pivotIndex() >= series.getBeginIndex() && pivot.confirmationIndex() <= asOf,
                    pivot + " as of " + asOf);
        }
    }

    private static List<StudyReport.NullMemberMetrics> expectedNullMembers(final StudyReport report,
            final StudyRunner.NullMemberReplay replay, final int memberIndex) {
        final StudyReport.NullReport nullReport = report.nulls()
                .stream()
                .filter(candidate -> candidate.grammar().equals(replay.grammar()) && candidate.blockLength() == 2)
                .findFirst()
                .orElseThrow();
        final List<StudyReport.NullMemberMetrics> members = replay.mode() == null ? nullReport.members()
                : nullReport.modes()
                        .stream()
                        .filter(mode -> mode.mode().equals(replay.mode()))
                        .findFirst()
                        .orElseThrow()
                        .members();
        return members.stream().filter(member -> member.memberIndex() == memberIndex).toList();
    }

    private static final class RecordingObserver implements StudyObserver {
        private final List<String> sections = new ArrayList<>();
        private final List<StudyObserver.Scope> scopes = new ArrayList<>();
        private final List<Integer> recordedIndices = new ArrayList<>();
        private final List<String> partitions = new ArrayList<>();
        private final List<ConfirmedPivot> pivots = new ArrayList<>();
        private final List<Integer> pivotAsOf = new ArrayList<>();

        long countFor(final String grammar, final String mode, final String partition) {
            long count = 0L;
            for (int i = 0; i < scopes.size(); i++) {
                final StudyObserver.Scope scope = scopes.get(i);
                final String expectedMode = mode == null ? grammar : mode;
                if (scope.grammar().equals(grammar) && scope.mode().equals(expectedMode)
                        && partitions.get(i).equals(partition)) {
                    count++;
                }
            }
            return count;
        }

        @Override
        public void topology(final Scope scope, final String partition, final int recordedIndex, final Instant asOfEnd,
                final List<ConfirmedPivot> visiblePivots, final TopologyAnalysis analysis,
                final List<List<RuleEvidence>> candidateEvidence) {
            record(scope, partition, recordedIndex);
            final List<ConfirmedPivot> observed = new ArrayList<>(visiblePivots);
            analysis.candidates().forEach(candidate -> observed.addAll(candidate.pivots()));
            pivots.addAll(observed);
            observed.forEach(ignored -> pivotAsOf.add(recordedIndex));
        }

        @Override
        public void alternative(final Scope scope, final String partition, final int recordedIndex,
                final Instant asOfEnd, final List<ConfirmedPivot> visiblePivots, final String outcome,
                final Set<String> labels) {
            record(scope, partition, recordedIndex);
        }

        private void record(final Scope scope, final String partition, final int recordedIndex) {
            sections.add(scope.section());
            scopes.add(scope);
            partitions.add(partition);
            recordedIndices.add(recordedIndex);
        }
    }

    private static StudyReport.PartitionMetrics partitionMetrics(final List<StudyReport.PartitionMetrics> partitions,
            final String name) {
        return partitions.stream().filter(partition -> name.equals(partition.partition())).findFirst().orElseThrow();
    }

    @Test
    void rejectsGrammarsOmittingDeclaredH1Grammar() {
        // H1 在 MOTIVE_5 中被声明；没有H1 的配置必须被拒绝，而不是输出一个从未测量过H1 的H1 部分。
        final StudyRunner.Partitions partitions = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 1, 31))),
                LocalDate.of(2024, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new StudyRunner(StudyRunnerTest::detectorFactory,
                List.of(TopologyGrammar.CORRECTIVE_3), rules(), configuration(partitions, 1)));
    }

    @Test
    void rejectsGrammarsOmittingDeclaredH2Grammar() {
        // H2 在 CYCLE_5_3 处被声明；必须拒绝 MOTIVE_5 以外的配置，而不是发出标记为 CYCLE_5_3 的H2
        // 删除阶梯，因为该阶梯从未测量过该语法。
        final StudyRunner.Partitions partitions = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 1, 31))),
                LocalDate.of(2024, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new StudyRunner(StudyRunnerTest::detectorFactory,
                List.of(TopologyGrammar.MOTIVE_5), rules(), configuration(partitions, 1)));
    }

    @Test
    void prefixEvaluationIgnoresContradictionsBeyondRequestedEnd() {
        // 累积奇数根 K 线，其中第 3 个索引处的内部枢轴点
        // 从 asOf=9 开始，价格被静默地重新定价。
        final SwingDetector contradicting = (series, index, degree) -> {
            final List<SwingPivot> pivots = new ArrayList<>();
            for (int pivotIndex = 1; pivotIndex <= index && pivotIndex < series.getBarCount(); pivotIndex += 2) {
                final SwingPivotType type = pivotIndex % 4 == 1 ? SwingPivotType.LOW : SwingPivotType.HIGH;
                double price = series.getBar(pivotIndex).getClosePrice().doubleValue();
                if (index >= 9 && pivotIndex == 3) {
                    price += 100;
                }
                pivots.add(new SwingPivot(pivotIndex, DoubleNum.valueOf(price), type));
            }
            return new SwingDetectorResult(pivots, List.of());
        };
        final StudyRunner.Partitions partitions = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 1, 31))),
                LocalDate.of(2024, 1, 1));
        final BarSeries series = buildWickSeries();

        final StudyReport prefix = new StudyRunner(() -> contradicting, grammars(), rules(),
                configuration(partitions, 1)).evaluate("BTC", series, 0, 8);
        assertFalse(prefix.competingGrammars().isEmpty());

        // 在请求范围内仍然存在同样的矛盾
        assertThrows(IllegalStateException.class,
                () -> new StudyRunner(() -> contradicting, grammars(), rules(), configuration(partitions, 1))
                        .evaluate("BTC", series, 0, 9));
    }

    @Test
    void partialGrammarRequiresDirectionOnInternalLegs() {
        // 转折点[100, 110, 110, 120]：中间的主导腿是平的，所以没有
        // 诚实的诉求仍然有效；只有那些未决定的后续行为才能保持未决状态。
        final StudyRunner.Partitions partitions = new StudyRunner.Partitions(
                List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 1, 31))),
                LocalDate.of(2024, 1, 1));
        final StudyRunner runner = new StudyRunner(StudyRunnerTest::detectorFactory, grammars(), rules(),
                configuration(partitions, 1));
        final BarSeries series = buildOddPivotSeries(new double[] { 100, 110, 110, 120 }, 10);

        final StudyReport report = runner.evaluate("BTC", series, 0, 9);
        final StudyReport.ModeReport threePlusThree = report.competingGrammars()
                .stream()
                .filter(mode -> "competing-3+3".equals(mode.mode()))
                .findFirst()
                .orElseThrow();
        final StudyReport.PartitionMetrics calibration = threePlusThree.partitions().get(0);
        assertEquals(0, calibration.formingCount());
        assertTrue(calibration.noMatchCount() > 0);
    }

    private static BarSeries buildRollingWindowSeries(final int total, final int retained) {
        final BarSeries series = new BaseBarSeriesBuilder().withName("rolling-window").build();
        series.setMaximumBarCount(retained);
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        for (int index = 0; index < total; index++) {
            series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(100 + index)
                    .highPrice(101 + index)
                    .lowPrice(99 + index)
                    .closePrice(100 + index)
                    .volume(1)
                    .amount(100 + index)
                    .trades(1)
                    .add();
        }
        return series;
    }

    private static BarSeries buildOddPivotSeries(final double[] pivotCloses, final int count) {
        final BarSeries series = new BaseBarSeriesBuilder().withName("odd-pivots").build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        int nextPivot = 0;
        for (int index = 0; index < count; index++) {
            final boolean isPivot = index % 2 == 1 && nextPivot < pivotCloses.length;
            final double close = isPivot ? pivotCloses[nextPivot++] : 90 + index;
            series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(Math.max(0.01d, close - 2))
                    .highPrice(close + 1)
                    .lowPrice(Math.max(0.01d, close - 2))
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }
        return series;
    }

    /**
     * 两个连续的上升之锯齿形走势，其每个窗口的转折点都位于极端位置，因此两个部分以“3+3”的布局方式完成，形成不连续的形态。
     */
    private static BarSeries buildDoublePatternSeries(final int count) {
        // 三个阶段：首先是初始的看涨趋势“3+3”，接着是重叠的看涨和看跌趋势，这两个趋势都符合起源/极端规则；最后是一个新的看涨趋势，在之前的趋势离开单一模式长度区间后形成。
        final double[] pivotCloses = { 100, 106, 102, 112, 98, 118, 110, 116, 108, 96, 118, 110, 111, 105, 90, 96, 92,
                102, 94, 100, 92 };
        final double[] prices = new double[count];
        int pivotCursor = 0;
        for (int index = 0; index < count; index++) {
            prices[index] = index % 2 == 1 && pivotCursor < pivotCloses.length ? pivotCloses[pivotCursor++]
                    : 90 + index;
        }
        final BarSeries series = new BaseBarSeriesBuilder().withName("synthetic-double").build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        for (int index = 0; index < count; index++) {
            final double close = prices[index];
            series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(close)
                    .highPrice(close + 1)
                    .lowPrice(Math.max(0.01d, close - 1))
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }
        return series;
    }

    /**
     * 每根 K 线的 Wick 比率和接近收盘的收益率都各不相同。
     */
    private static BarSeries buildWickSeries() {
        final double[] closes = { 100, 101.5, 99.2, 104.1, 102.3, 107.8, 105.2, 110.9, 108.4, 113.6, 111.1, 116.9 };
        final BarSeries series = new BaseBarSeriesBuilder().withName("synthetic-wicks").build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        for (int index = 0; index < closes.length; index++) {
            final double close = closes[index];
            final double high = close * (1 + (index % 5 + 1) / 50.0);
            final double low = close * (1 - (index % 3 + 1) / 60.0);
            series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(low + (high - low) / 3)
                    .highPrice(high)
                    .lowPrice(low)
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }
        return series;
    }

    private static BarSeries buildFallingSeries(final int count) {
        final double[] prices = { 130, 100, 128, 90, 126, 85, 124, 75, 122, 70, 120, 60, 118, 58, 116, 56, 114, 54, 112,
                52, 110, 50, 108, 48 };
        final BarSeries series = new BaseBarSeriesBuilder().withName("synthetic-falling").build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        for (int index = 0; index < count; index++) {
            final double close = prices[index];
            series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(close)
                    .highPrice(close + 1)
                    .lowPrice(Math.max(0.01d, close - 1))
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }
        return series;
    }

    private static BarSeries buildTrendingSeries(final int count) {
        final double[] prices = { 90, 100, 95, 108, 98, 102, 96, 115, 104, 110, 101, 112, 106, 118, 109, 121, 112, 124,
                115, 127, 118, 130, 121, 133 };
        final BarSeries series = new BaseBarSeriesBuilder().withName("synthetic-trending").build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        for (int index = 0; index < count; index++) {
            final double close = prices[index];
            series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(close)
                    .highPrice(close + 1)
                    .lowPrice(Math.max(0.01d, close - 1))
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }
        return series;
    }

    private static BarSeries indexedSeries(final BarSeries delegate, final int index) {
        return (BarSeries) Proxy.newProxyInstance(BarSeries.class.getClassLoader(), new Class<?>[] { BarSeries.class },
                (proxy, method, args) -> {
                    return switch (method.getName()) {
                    case "getBeginIndex", "getEndIndex" -> index;
                    case "getBar" -> delegate.getBar(0);
                    default -> method.invoke(delegate, args);
                    };
                });
    }

    private static JsonObject findModeRow(final JsonArray modes, final String name) {
        for (final JsonElement mode : modes) {
            if (name.equals(mode.getAsJsonObject().get("mode").getAsString())) {
                return mode.getAsJsonObject();
            }
        }
        throw new AssertionError("no mode row named " + name);
    }

    private static List<String> activeRulesOf(final JsonObject modeRow) {
        final List<String> rules = new ArrayList<>();
        for (final JsonElement rule : modeRow.getAsJsonArray("activeRules")) {
            rules.add(rule.getAsString());
        }
        return rules;
    }
}
