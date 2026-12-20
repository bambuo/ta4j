/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.research;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.research.ParameterResearch.Direction;
import org.ta4j.core.research.ParameterResearch.EvaluatedCandidate;
import org.ta4j.core.research.ParameterResearch.ParameterDomain;
import org.ta4j.core.research.ParameterResearch.ParameterSet;
import org.ta4j.core.research.ParameterResearch.ParameterValue;
import org.ta4j.core.research.ParameterResearch.SwarmSettings;
import org.ta4j.core.research.ParameterResearch.TerminationReason;

class ParticleSwarmEngineTest {

    @Test
    void particleSwarmContinuesThroughTransientCollisions() {
        // 在惯性被禁用且单元吸引力权重的情况下，运动是完全由脚本控制的。第一个观测后投影与……相撞
        // 这两个已经看到的点；引擎必须持续运行，直到一个粒子到达未被看到的中间点，而不是在第一个缓存批次时就宣告收敛。
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 1, 3)));
        Comparator<EvaluatedCandidate> ranking = (a, b) -> b.score().compareTo(a.score());
        ParticleSwarmEngine engine = new ParticleSwarmEngine(specs, new SwarmSettings(2, 0.0, 1.0, 1.0, 1.0),
                new ScriptedRandom(0d, 1d, 0.2, 0.2, 0.5, 0.5, 0.2, 0.2, 0.5, 0.5, 0.2, 0.2, 0.5, 0.5), ranking,
                Direction.MAXIMIZE, -1, -1);

        List<ParameterSet> first = engine.propose(2);
        assertThat(first).hasSize(2);
        for (int i = 0; i < first.size(); i++) {
            ParameterSet set = first.get(i);
            engine.observe(i, set.stableId(),
                    EvaluatedCandidate.valid(set.stableId(), set, i, DecimalNum.valueOf(i + 1), Map.of()));
        }

        List<ParameterSet> second = engine.propose(2);
        assertThat(engine.terminationReason()).isNull();
        assertThat(second).hasSize(2);
        assertThat(second.stream().map(ParameterSet::stableId)).contains("a=2");

        for (int i = 0; i < second.size(); i++) {
            ParameterSet set = second.get(i);
            int score = set.stableId().equals("a=2") ? 3 : 2;
            engine.observe(i, set.stableId(),
                    EvaluatedCandidate.valid(set.stableId(), set, i, DecimalNum.valueOf(score), Map.of()));
        }

        assertThat(engine.propose(2)).isEmpty();
        assertThat(engine.terminationReason()).isEqualTo(TerminationReason.SEARCH_SPACE_EXHAUSTED);
    }

    @Test
    void movedBatchesCountOnceAgainstIterationLimit() {
        // 每次集群更新都会使迭代跟踪器向前推进一次：当启动批次确定后，该批次会被计入；而在每次后续移动时，也会将该批次计入。因此，maxIterations(3)
        // 会显示启动批次加上两个移动批次，而不是在重复计数的更新中提前终止一个批次。
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 1, 6)));
        Comparator<EvaluatedCandidate> ranking = (a, b) -> b.score().compareTo(a.score());
        ParticleSwarmEngine engine = new ParticleSwarmEngine(specs, new SwarmSettings(2, 0.0, 1.0, 1.0, 1.0),
                new ScriptedRandom(0d, 1d, 0d), ranking, Direction.MAXIMIZE, 3, -1);

        List<ParameterSet> first = engine.propose(2);
        assertThat(first).hasSize(2);
        observeFailed(engine, first);

        List<ParameterSet> second = engine.propose(2);
        assertThat(second).hasSize(2);
        observeFailed(engine, second);

        List<ParameterSet> third = engine.propose(2);
        assertThat(third).hasSize(2);
        observeFailed(engine, third);

        assertThat(engine.propose(2)).isEmpty();
        assertThat(engine.terminationReason()).isEqualTo(TerminationReason.ITERATION_LIMIT);
        assertThat(engine.iterationsCompleted()).isEqualTo(3);
    }

    private static void observeFailed(ParticleSwarmEngine engine, List<ParameterSet> batch) {
        for (int i = 0; i < batch.size(); i++) {
            ParameterSet set = batch.get(i);
            engine.observe(i, set.stableId(), EvaluatedCandidate.failed(set.stableId(), set, i, "always", Map.of()));
        }
    }

    @Test
    void finalizeObservedIsIdempotent() {
        // 重复的 finalizeObserved()调用必须是一个无操作：重新运行迭代会重复计算
        // completeIteration()，并且同一批次的停滞时间会翻倍。
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 1, 2)));
        Comparator<EvaluatedCandidate> ranking = (a, b) -> b.score().compareTo(a.score());
        ParticleSwarmEngine engine = new ParticleSwarmEngine(specs, new SwarmSettings(2, 0.0, 1.0, 1.0, 1.0),
                new ScriptedRandom(0d, 1d), ranking, Direction.MAXIMIZE, -1, 1);

        List<ParameterSet> batch = engine.propose(2);
        assertThat(batch).hasSize(2);
        for (int i = 0; i < batch.size(); i++) {
            ParameterSet set = batch.get(i);
            engine.observe(i, set.stableId(),
                    EvaluatedCandidate.valid(set.stableId(), set, i, DecimalNum.valueOf(i + 1), Map.of()));
        }

        assertThat(engine.iterationsCompleted()).isZero();
        engine.finalizeObserved();
        assertThat(engine.iterationsCompleted()).isEqualTo(1);
        assertThat(engine.terminationReason()).isNull();
        engine.finalizeObserved();
        assertThat(engine.iterationsCompleted()).isEqualTo(1);
        assertThat(engine.terminationReason()).isNull();
    }

    @Test
    void finalBatchIsFinalizedBeforeTheIterationCapFires() {
        // 当最后的移动使迭代次数达到上限时，待处理的批次仍必须完成：其评估结果将是运行的最终观测结果，而跳过“finalize”步骤会导致这些结果从
        // pbest/gbest 中移除，并引发停滞现象。因此，如果最终批次未能取得改进，则报告结果为 NO_IMPROVEMENT（而非
        // ITERATION_LIMIT）
        // 当未改善限制被配置时。
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 1, 4)));
        Comparator<EvaluatedCandidate> ranking = (a, b) -> b.score().compareTo(a.score());
        ParticleSwarmEngine engine = new ParticleSwarmEngine(specs, new SwarmSettings(2, 0.0, 1.0, 1.0, 1.0),
                new ScriptedRandom(0d, 1d, 0d, 0d, 0d, 1d / 3d), ranking, Direction.MAXIMIZE, 2, 1);

        List<ParameterSet> first = engine.propose(2);
        assertThat(first.stream().map(ParameterSet::stableId)).containsExactlyInAnyOrder("a=1", "a=4");
        engine.observe(0, "a=1", EvaluatedCandidate.valid("a=1", first.get(0), 0, DecimalNum.valueOf(5), Map.of()));
        engine.observe(1, "a=4", EvaluatedCandidate.valid("a=4", first.get(1), 1, DecimalNum.valueOf(4), Map.of()));

        List<ParameterSet> second = engine.propose(2);
        assertThat(second.stream().map(ParameterSet::stableId)).contains("a=3");
        engine.observe(0, "a=1", EvaluatedCandidate.valid("a=1", second.get(0), 2, DecimalNum.valueOf(5), Map.of()));
        engine.observe(1, "a=3", EvaluatedCandidate.valid("a=3", second.get(1), 3, DecimalNum.valueOf(0), Map.of()));

        assertThat(engine.propose(2)).isEmpty();
        assertThat(engine.terminationReason()).isEqualTo(TerminationReason.NO_IMPROVEMENT);
        assertThat(engine.iterationsCompleted()).isEqualTo(2);
    }

    @Test
    void invalidEvaluationsDoNotAdvanceTheStagnationStreak() {
        // 如果一批候选项全部无效，则没有排名证据：它既不会提升也不会降低最佳有效分数，因此不应推进停滞 streak，也不应在未发现的候选项仍然存在时以
        // NO_IMPROVEMENT 结束运行。扫描过程会持续探索已声明的空间，最终以 SEARCH_SPACE_EXHAUSTED 结束。
        // 仅当每个单元格都被提出时
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 1, 4)));
        Comparator<EvaluatedCandidate> ranking = (a, b) -> b.score().compareTo(a.score());
        ParticleSwarmEngine engine = new ParticleSwarmEngine(specs, new SwarmSettings(2, 0.0, 1.0, 1.0, 1.0),
                new ScriptedRandom(0d, 1d, 0d), ranking, Direction.MAXIMIZE, -1, 1);

        List<ParameterSet> first = engine.propose(2);
        assertThat(first.stream().map(ParameterSet::stableId)).containsExactlyInAnyOrder("a=1", "a=4");
        observeFailed(engine, first);

        List<ParameterSet> second = engine.propose(2);
        assertThat(second).hasSize(2);
        assertThat(engine.terminationReason()).isNull();
        observeFailed(engine, second);
        assertThat(engine.propose(2)).isEmpty();
        assertThat(engine.terminationReason()).isEqualTo(TerminationReason.SEARCH_SPACE_EXHAUSTED);
        // 启动+探索剩余单元格的两个扫描动作；最后那个没有提出任何新意的动作仍然算作一次更新。
        assertThat(engine.iterationsCompleted()).isEqualTo(3);
    }

    @Test
    void zeroCapacityProposeFinalizesButSkipsMoveAndIteration() {
        // 一个耗尽的预算仍然向引擎请求一个零大小的批次：
        // 待处理的观察结果必须得到最终确定，但群体不得移动，且迭代跟踪器不得推进，除非该请求能够提出任何可行的建议。
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 1, 2)));
        Comparator<EvaluatedCandidate> ranking = (a, b) -> b.score().compareTo(a.score());
        ParticleSwarmEngine engine = new ParticleSwarmEngine(specs, new SwarmSettings(2, 0.0, 1.0, 1.0, 1.0),
                new ScriptedRandom(0d, 1d), ranking, Direction.MAXIMIZE, -1, 1);

        List<ParameterSet> batch = engine.propose(2);
        assertThat(batch).hasSize(2);
        for (int i = 0; i < batch.size(); i++) {
            ParameterSet set = batch.get(i);
            engine.observe(i, set.stableId(),
                    EvaluatedCandidate.valid(set.stableId(), set, i, DecimalNum.valueOf(i + 1), Map.of()));
        }

        assertThat(engine.propose(0)).isEmpty();
        assertThat(engine.iterationsCompleted()).isEqualTo(1);
        assertThat(engine.terminationReason()).isNull();
    }

    @Test
    void gbestTracksRankingTieBreakImprovements() {
        // 两个粒子具有相同的初级得分，但其中一个已经进行了修复：
        // 排名更倾向于未修复的候选项，因此即使 scoreIsBetter()单独来看结果会平局，全局最佳结果仍必须移动到该候选项名下。
        // 完全脚本化：粒子 0 落在 3.0 位置（"a=3"，已修复）
        // 粒子 1 在 7.0 位置（"a=7"，未修复，得分较低）。之后
        // 第二批中，粒子 1 的得分与“a=6”相同。
        // 粒子 0，但无需修复，因此 gbest 必须升级到 6.0；
        // 从 6.0 开始，下一步会发现未显示的“a=4”。
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 1, 7)));
        Comparator<EvaluatedCandidate> ranking = (a, b) -> {
            int byScore = b.score().compareTo(a.score());
            if (byScore != 0) {
                return byScore;
            }
            int byRepair = Integer.compare(a.parameters().repairCount(), b.parameters().repairCount());
            if (byRepair != 0) {
                return byRepair;
            }
            return Integer.compare(a.evaluationOrdinal(), b.evaluationOrdinal());
        };
        ParticleSwarmEngine engine = new ParticleSwarmEngine(specs, new SwarmSettings(2, 0.0, 1.0, 1.0, 1.0),
                new ScriptedRandom(1d / 3d, 1d, 0d, 0d, 0d, 0.25, 0d, 1d / 3d, 0d, 1d / 3d), ranking,
                Direction.MAXIMIZE, -1, -1);

        List<ParameterSet> first = engine.propose(2);
        assertThat(first.stream().map(ParameterSet::stableId)).containsExactlyInAnyOrder("a=3", "a=7");
        engine.observe(0, "a=3",
                EvaluatedCandidate.valid("a=3",
                        new ParameterSet(List.of(new ParameterValue("a", "3", true, "clamped"))), 0,
                        DecimalNum.valueOf(5), Map.of()));
        engine.observe(1, "a=7",
                EvaluatedCandidate.valid("a=7", new ParameterSet(List.of(new ParameterValue("a", "7", false, ""))), 1,
                        DecimalNum.valueOf(4), Map.of()));

        List<ParameterSet> second = engine.propose(2);
        assertThat(second.stream().map(ParameterSet::stableId)).containsExactlyInAnyOrder("a=3", "a=6");
        engine.observe(0, "a=3",
                EvaluatedCandidate.valid("a=3",
                        new ParameterSet(List.of(new ParameterValue("a", "3", true, "clamped"))), 2,
                        DecimalNum.valueOf(5), Map.of()));
        engine.observe(1, "a=6",
                EvaluatedCandidate.valid("a=6", new ParameterSet(List.of(new ParameterValue("a", "6", false, ""))), 3,
                        DecimalNum.valueOf(5), Map.of()));

        List<ParameterSet> third = engine.propose(2);
        assertThat(third.stream().map(ParameterSet::stableId)).contains("a=4");
    }

    @Test
    void particleSwarmRejectsOverflowingDomainSpans() {
        // 一个有限边界对，其跨度溢出双精度使用过
        // 将第一个位置转化为无限，并毒害群体；
        // 该计划必须在引擎构建阶段失败
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.decimal("a", -1.7e308, 1.7e308, 1e300)));

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> new ParticleSwarmEngine(specs, new SwarmSettings(2, 0.0, 1.0, 1.0, 1.0), new ScriptedRandom(0d),
                        (a, b) -> 0, Direction.MAXIMIZE, -1, -1));
        assertThat(exception.getMessage()).contains("overflows double precision");
    }

    @Test
    void particleSwarmRejectsOverflowingDerivedScales() {
        // 有限域跨度仍然会超出派生更新项
        // 当权重或限制因子非常大时，引擎必须拒绝该计划，而不是通过限制因子将 NaN 个位置投影到索引零上。
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.decimal("a", 0, 1e154, 1e150)));

        assertThrows(IllegalArgumentException.class,
                () -> new ParticleSwarmEngine(specs, new SwarmSettings(2, 0.5, Double.MAX_VALUE, 0.5, 0.2),
                        new ScriptedRandom(0d), (a, b) -> 0, Direction.MAXIMIZE, -1, -1));
        assertThrows(IllegalArgumentException.class,
                () -> new ParticleSwarmEngine(specs, new SwarmSettings(2, 0.5, 0.5, 0.5, Double.MAX_VALUE),
                        new ScriptedRandom(0d), (a, b) -> 0, Direction.MAXIMIZE, -1, -1));
    }

    @Test
    void particleSwarmAcceptsRepresentableExtremeWeights() {
        // 巨大的重量分布在极小的跨度上：尽管简单的累加会超出范围，但每个 move()的贡献本身都是有限的，因此这种可表示的计划必须被接受。
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.decimal("a", 0, 1e-300, 1e-300)));

        assertDoesNotThrow(
                () -> new ParticleSwarmEngine(specs, new SwarmSettings(2, 0.5, Double.MAX_VALUE, Double.MAX_VALUE, 0.2),
                        new ScriptedRandom(0d), (a, b) -> 0, Direction.MAXIMIZE, -1, -1));
    }

    @Test
    void particleSwarmCountsStallMovesAgainstTheIterationLimit() {
        // 全零脚本的抽卡将粒子固定在索引零位置，因此第一批之后的每一批操作都会在已分配的点位停止。每次重试操作必须消耗一次迭代，而引擎必须在迭代限制处停止，而不是耗尽整个等待预算。
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 0, 1)));
        ParticleSwarmEngine engine = new ParticleSwarmEngine(specs, new SwarmSettings(2, 0.5, 0.5, 0.5, 0.2),
                new ScriptedRandom(0d, 0d, 0d, 0d, 0d, 0d, 0d, 0d, 0d, 0d, 0d, 0d, 0d, 0d), (a, b) -> 0,
                Direction.MAXIMIZE, 3, -1);

        List<ParameterSet> first = engine.propose(2);
        assertThat(first).hasSize(2);
        for (int i = 0; i < first.size(); i++) {
            ParameterSet set = first.get(i);
            engine.observe(i, set.stableId(),
                    EvaluatedCandidate.valid(set.stableId(), set, i, DecimalNum.valueOf(1), Map.of()));
        }

        assertThat(engine.propose(2)).isEmpty();
        assertThat(engine.terminationReason()).isEqualTo(TerminationReason.ITERATION_LIMIT);
        assertThat(engine.iterationsCompleted()).isEqualTo(3);
    }

    @Test
    void particleSwarmSuppressesCognitivePullWithoutValidPersonalBest() {
        // 粒子A 在索引 0 上启动，而目标在那里失败，因此其 pbest
        // 快照仍然保留着无效的启动点，而经过验证的个人最佳值则不在那里。如果没有门控机制，认知项会在每次移动时都将A 拉回到索引 0，而它最终会到达……
        // 索引为 3；与门相连时，只有指向B 的社交影响力在索引 10 处有效，而A 在索引 4 处达到该位置。
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 0, 10)));
        Comparator<EvaluatedCandidate> ranking = (a, b) -> b.score().compareTo(a.score());
        ParticleSwarmEngine engine = new ParticleSwarmEngine(specs, new SwarmSettings(2, 0.0, 0.5, 0.5, 0.2),
                new ScriptedRandom(0d, 1d, 0.5, 0.5, 0.5, 0.5, 0.75, 0.5, 0.5, 0.5), ranking, Direction.MAXIMIZE, -1,
                -1);

        List<ParameterSet> first = engine.propose(2);
        assertThat(first.stream().map(ParameterSet::stableId)).containsExactly("a=0", "a=10");
        engine.observe(0, "a=0", EvaluatedCandidate.failed("a=0", first.get(0), 0, "invalid", Map.of()));
        engine.observe(1, "a=10", EvaluatedCandidate.valid("a=10", first.get(1), 1, DecimalNum.valueOf(10), Map.of()));

        List<ParameterSet> second = engine.propose(2);
        assertThat(second.stream().map(ParameterSet::stableId)).contains("a=2", "a=10");
        engine.observe(0, "a=2", EvaluatedCandidate.failed("a=2", second.get(0), 2, "invalid", Map.of()));
        engine.observe(1, "a=10", EvaluatedCandidate.valid("a=10", second.get(1), 3, DecimalNum.valueOf(10), Map.of()));

        List<ParameterSet> third = engine.propose(2);
        assertThat(third.stream().map(ParameterSet::stableId)).contains("a=4", "a=10");
    }

    @Test
    void collidingParticlesKeepPerOccurrenceOutcomes() {
        // 这两个粒子都投影到单个网格单元上，因此发射批次会携带一个原始 ID 两次。一个以原始 ID
        // 为键的结果映射表会允许第二次观测结果覆盖第一次观测结果，从而泄露粒子 1 的得分。
        // 将 0 粒子的个人最佳成绩与全局最佳成绩进行对比；结果必须以出现次数为依据。
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 0, 0)));
        Comparator<EvaluatedCandidate> ranking = (a, b) -> b.score().compareTo(a.score());
        ParticleSwarmEngine engine = new ParticleSwarmEngine(specs, new SwarmSettings(2, 0.0, 1.0, 1.0, 1.0),
                new ScriptedRandom(0d, 0d), ranking, Direction.MAXIMIZE, -1, -1);

        List<ParameterSet> first = engine.propose(2);
        assertThat(first).hasSize(2);
        assertThat(first.stream().map(ParameterSet::stableId)).containsExactly("a=0", "a=0");
        ParameterSet shared = first.get(0);
        engine.observe(0, "a=0", EvaluatedCandidate.valid("a=0", shared, 0, DecimalNum.valueOf(10), Map.of()));
        engine.observe(1, "a=0", EvaluatedCandidate.valid("a=0", shared, 1, DecimalNum.valueOf(0), Map.of()));
        engine.finalizeObserved();

        assertThat(engine.gbestEvaluated).isNotNull();
        assertThat(engine.gbestEvaluated.score()).isEqualByComparingTo(DecimalNum.valueOf(10));
    }

    /**
     * 确定性 {@link Random} 通过一个脚本化的 {@code nextDouble()}
     * 绘制来驱动。它被明确地初始化，以便任何未脚本化的原始数据仍然能够产生可重复的序列。{@code nextInt(int)}
     * 也被脚本化：粒子群引擎将其用于初始化粒子的起始光标，而无需经过验证的个人最佳值。如果没有初始化，则会导致确定性机制无声地失效。
     */
    private static final class ScriptedRandom extends Random {

        private final double[] script;
        private int cursor;

        private ScriptedRandom(double... script) {
            super(0L);
            this.script = script;
        }

        @Override
        public double nextDouble() {
            if (cursor >= script.length) {
                throw new IllegalStateException("script exhausted at draw " + cursor);
            }
            return script[cursor++];
        }

        @Override
        public int nextInt(int bound) {
            if (bound <= 0) {
                throw new IllegalArgumentException("bound must be positive");
            }
            // 在脚本化的数据中，nextDouble()的绘制值可以精确到 1.0。
            // 限制结果，使其始终保持在 Random 的[0, bound)范围内。
            return Math.min(bound - 1, (int) Math.floor(nextDouble() * bound));
        }
    }
}
