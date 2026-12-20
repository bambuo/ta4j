/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.research;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.research.ParameterResearch.Direction;
import org.ta4j.core.research.ParameterResearch.EvaluatedCandidate;
import org.ta4j.core.research.ParameterResearch.GeneticSettings;
import org.ta4j.core.research.ParameterResearch.ParameterDomain;
import org.ta4j.core.research.ParameterResearch.ParameterSet;
import org.ta4j.core.research.ParameterResearch.ParameterValue;
import org.ta4j.core.research.ParameterResearch.TerminationReason;

class GeneticSearchEngineTest {

    @Test
    void zeroCapacityProposeDoesNotWipeThePopulation() {
        // 一个零容量的提议请求（在评估预算完全用尽时，管道会发送这样的请求）不应产生零大小的候选项群：之后再次发起的提议调用必须继续生成候选项，而不是永远返回空结果。
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 1, 10)),
                DomainSpec.of(ParameterDomain.integer("b", 1, 10)));
        Comparator<EvaluatedCandidate> ranking = (a, b) -> b.score().compareTo(a.score());
        GeneticSearchEngine engine = new GeneticSearchEngine(specs, new GeneticSettings(5, 1, 2, 0.9, 0.1),
                new Random(0), ranking, Direction.MAXIMIZE, -1, -1);

        List<ParameterSet> first = engine.propose(5);
        assertThat(first).hasSize(5);
        for (int i = 0; i < first.size(); i++) {
            ParameterSet set = first.get(i);
            engine.observe(0, set.stableId(),
                    EvaluatedCandidate.valid(set.stableId(), set, i, DecimalNum.valueOf(1), Map.of()));
        }

        assertThat(engine.propose(0)).isEmpty();
        assertThat(engine.propose(5)).hasSize(5);
    }

    @Test
    void geneticStagnationIgnoresTieBreakerImprovements() {
        // 无改进 streak 必须仅跟踪主要得分：修复次数决胜局使一代比一代更优，不得重置它。
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 1, 10)),
                DomainSpec.of(ParameterDomain.integer("b", 1, 10)));
        Comparator<EvaluatedCandidate> ranking = (a, b) -> {
            int byScore = b.score().compareTo(a.score());
            return byScore != 0 ? byScore : Integer.compare(a.parameters().repairCount(), b.parameters().repairCount());
        };
        GeneticSearchEngine engine = new GeneticSearchEngine(specs, new GeneticSettings(4, 1, 2, 0.9, 0.1),
                new Random(0), ranking, Direction.MAXIMIZE, -1, 2);

        List<List<Integer>> repairScript = List.of(List.of(4, 3, 2, 1), List.of(1, 0, 0, 0), List.of(0, 0, 0, 0));
        for (List<Integer> repairs : repairScript) {
            List<ParameterSet> batch = engine.propose(10);
            assertThat(batch).isNotEmpty();
            for (int i = 0; i < batch.size(); i++) {
                ParameterSet set = batch.get(i);
                int count = repairs.get(Math.min(i, repairs.size() - 1));
                engine.observe(0, set.stableId(), EvaluatedCandidate.valid(set.stableId(), withRepairs(set, count), i,
                        DecimalNum.valueOf(5), Map.of()));
            }
        }

        assertThat(engine.propose(10)).isEmpty();
        assertThat(engine.terminationReason()).isEqualTo(TerminationReason.NO_IMPROVEMENT);
    }

    @Test
    void allInvalidGenerationsDoNotAdvanceTheStagnationStreak() {
        // 一个候选项全部无效的世代无法提供排名证据，因此不应推进停滞阶段，并以 NO_IMPROVEMENT
        // 结束搜索，同时允许未发现的基因组继续存在：随机探索将继续进行，直至遇到无效世代为止。
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 1, 100)));
        Comparator<EvaluatedCandidate> ranking = (a, b) -> b.score().compareTo(a.score());
        GeneticSearchEngine engine = new GeneticSearchEngine(specs, new GeneticSettings(2, 1, 2, 0.9, 0.1),
                new Random(0), ranking, Direction.MAXIMIZE, -1, 1);

        List<ParameterSet> first = engine.propose(2);
        assertThat(first).hasSize(2);
        Set<String> firstIds = new HashSet<>();
        for (ParameterSet set : first) {
            firstIds.add(set.stableId());
        }
        for (int i = 0; i < first.size(); i++) {
            ParameterSet set = first.get(i);
            engine.observe(0, set.stableId(), EvaluatedCandidate.failed(set.stableId(), set, i, "invalid", Map.of()));
        }

        List<ParameterSet> second = engine.propose(2);
        assertThat(second).hasSize(2);
        assertThat(second.stream().map(ParameterSet::stableId).anyMatch(id -> !firstIds.contains(id))).isTrue();
        assertThat(engine.terminationReason()).isNull();
    }

    @Test
    void finalizedObservationCountsFinalGeneration() {
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 1, 4)));
        Comparator<EvaluatedCandidate> ranking = (a, b) -> b.score().compareTo(a.score());
        GeneticSearchEngine engine = new GeneticSearchEngine(specs, new GeneticSettings(2, 1, 2, 0.0, 0.0),
                new Random(0), ranking, Direction.MAXIMIZE, -1, -1);

        List<ParameterSet> batch = engine.propose(4);
        assertThat(batch).isNotEmpty();
        for (int i = 0; i < batch.size(); i++) {
            ParameterSet set = batch.get(i);
            engine.observe(0, set.stableId(),
                    EvaluatedCandidate.valid(set.stableId(), set, i, DecimalNum.valueOf(1), Map.of()));
        }

        assertThat(engine.iterationsCompleted()).isZero();
        engine.finalizeObserved();
        assertThat(engine.iterationsCompleted()).isEqualTo(1);
        engine.finalizeObserved();
        assertThat(engine.iterationsCompleted()).isEqualTo(1);
    }

    @Test
    void repairedCandidatesObservedUnderRawProposalIdBecomeParents() {
        // 一个已修复的提案会拥有一个与引擎最初提出的原始 ID 不同的标准化 ID。使用原始 ID 来查看这个修复后的提案是必要的。
        // 将结果附加到基因组中；在标准化的 ID 上进行匹配会降低评估的精度，使生成过程陷入僵局，并触发“无改进终止”机制，而不是保留精英个体。
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 1, 4)));
        Comparator<EvaluatedCandidate> ranking = (a, b) -> b.score().compareTo(a.score());
        GeneticSearchEngine engine = new GeneticSearchEngine(specs, new GeneticSettings(2, 1, 2, 0.5, 0.5),
                new Random(0), ranking, Direction.MAXIMIZE, -1, 1);

        List<ParameterSet> first = engine.propose(4);
        assertThat(first).hasSize(2);
        ParameterSet highScorer = first.get(0);
        ParameterSet lowScorer = first.get(1);
        String canonical = canonicalDistinctFrom(highScorer, lowScorer);
        ParameterSet normalizedHigh = repairedOnto(highScorer, canonical);
        ParameterSet normalizedLow = repairedOnto(lowScorer, canonical);
        assertThat(normalizedHigh.stableId()).isNotEqualTo(highScorer.stableId());
        assertThat(normalizedLow.stableId()).isNotEqualTo(lowScorer.stableId());
        engine.observe(0, highScorer.stableId(), EvaluatedCandidate.valid(normalizedHigh.stableId(), normalizedHigh, 0,
                DecimalNum.valueOf(5), Map.of()));
        engine.observe(0, lowScorer.stableId(),
                EvaluatedCandidate.valid(normalizedLow.stableId(), normalizedLow, 1, DecimalNum.valueOf(1), Map.of()));

        List<ParameterSet> second = engine.propose(4);
        assertThat(second.stream().map(ParameterSet::stableId)).contains(highScorer.stableId());
        assertThat(engine.terminationReason()).isNull();
        assertThat(engine.iterationsCompleted()).isEqualTo(1);
    }

    private static ParameterSet withRepairs(ParameterSet set, int repairs) {
        List<ParameterValue> values = new ArrayList<>();
        for (int i = 0; i < set.values().size(); i++) {
            ParameterValue value = set.values().get(i);
            values.add(i < repairs ? new ParameterValue(value.name(), value.value(), true, "repaired") : value);
        }
        return new ParameterSet(values);
    }

    private static ParameterSet repairedOnto(ParameterSet set, String canonical) {
        List<ParameterValue> values = new ArrayList<>();
        for (ParameterValue value : set.values()) {
            values.add(new ParameterValue(value.name(), canonical, true, "clamped"));
        }
        return new ParameterSet(values);
    }

    @Test
    void zeroMutationStallKeepsExploringUntilSpaceIsExhausted() {
        // mutationRate 0
        // 是合法的，并且使繁殖无法达到一个未知的基因组：每个孩子都相当于一个父母。引擎必须继续尝试随机探索，直到声明的空间用尽为止，而不是以
        // NO_IMPROVEMENT 结束，后者是专为配置为不改进的情况保留的。
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 1, 5)),
                DomainSpec.of(ParameterDomain.integer("b", 1, 5)));
        Comparator<EvaluatedCandidate> ranking = (a, b) -> b.score().compareTo(a.score());
        GeneticSearchEngine engine = new GeneticSearchEngine(specs, new GeneticSettings(4, 1, 2, 0.0, 0.0),
                new Random(0), ranking, Direction.MAXIMIZE, -1, -1);

        Set<String> seen = new HashSet<>();
        int guard = 0;
        while (engine.terminationReason() == null && guard++ < 40) {
            List<ParameterSet> batch = engine.propose(25);
            if (batch.isEmpty()) {
                break;
            }
            for (int i = 0; i < batch.size(); i++) {
                ParameterSet set = batch.get(i);
                engine.observe(0, set.stableId(),
                        EvaluatedCandidate.valid(set.stableId(), set, i, DecimalNum.valueOf(1), Map.of()));
                seen.add(set.stableId());
            }
        }

        assertThat(engine.terminationReason()).isEqualTo(TerminationReason.SEARCH_SPACE_EXHAUSTED);
        assertThat(seen).hasSize(25);
    }

    private static String canonicalDistinctFrom(ParameterSet a, ParameterSet b) {
        // 回归测试需要修复，其规范值既不与原始候选值冲突，否则归一化 ID 将等于原始 ID，即使没有对原始 ID 的修复，引擎查找也能成功。
        // 测试域为 integer("a", 1, 4)，因此两个原始候选值总是存在不同的结果。
        for (int value = 1; value <= 4; value++) {
            String canonical = String.valueOf(value);
            if (!a.values().get(0).value().equals(canonical) && !b.values().get(0).value().equals(canonical)) {
                return canonical;
            }
        }
        throw new IllegalStateException("no canonical value distinct from both raw candidates");
    }
}
