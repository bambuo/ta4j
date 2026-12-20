/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.research;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * 在有序的数字维度上进行粒子群搜索。
 *
 * <p>
 * 仅支持整数和小数类型的数据域；在构建计划之前，布尔值和分类类型的数据域在评估过程中会很快失败。 粒子在连续的位置上移动，这些位置被投影到指定的网格上，通过
 * {@link DomainSpec#projectIndex(double)} 进行评估。
 * 个人和全球最佳表现是通过评估结果来追踪的；超出某个维度的持仓会被锁定，并且速度成分会被吸收（设为零）。 速度被限制在
 * {@code velocityClampFactor}
 * 倍于维度范围的范围内；在存在经过验证的全球最优解之前，粒子会采用混合基数网格扫描中的下一个未显示的细胞，而不是以速度缩放的步骤进行移动，因此较小的限制因子无法将群体冻结在其启动的单元格内。
 * 所有随机性都来自 run-local seeded {@link Random}。
 * </p>
 */
final class ParticleSwarmEngine extends SearchEngine {

    private static final int STALL_MOVE_LIMIT = 16;

    private final ParameterResearch.Direction direction;

    private final ParameterResearch.SwarmSettings settings;
    private final Random random;
    private final Comparator<ParameterResearch.EvaluatedCandidate> ranking;
    private final int maxIterations;
    private final int noImprovementIterations;

    private boolean initialized;
    private List<Particle> particles;
    private Map<String, List<Integer>> pendingBatch = new LinkedHashMap<>();
    /**
     * 根据发生索引而非原始 ID
     * 来标识观测结果：两个粒子可以在同一批次中投射到同一个网格点上，而一个状态正常的归一化器或验证器可以独立地产生（或拒绝）每个观测结果。因此，使用原始 ID
     * 作为键会导致最后一个观测结果覆盖其兄弟观测结果，并将一个观测结果的结果泄漏到另一个粒子的 pbest 中。
     */
    private Map<Integer, ParameterResearch.EvaluatedCandidate> batchEvaluations = new LinkedHashMap<>();
    /**
     * 是否此次更新已经使 {@link #pendingBatch}
     * 的迭代跟踪器提前：每个群体移动都会立即生效（因此，完全冲突的移动无法超出迭代限制），而启动批次在最终确定时才会被计算在内。
     */
    private boolean pendingMoveCounted;
    ParameterResearch.EvaluatedCandidate gbestEvaluated;
    private double[] gbestPosition;
    /**
     * 在最佳移动不可行的阶段，混合基数光标在已声明的网格中扫描；每次移动都会将下一个未可见的单元格分配给一个粒子，因此探索会覆盖整个空间，而不考虑速度限制。{@code null}
     * 直到第一次出现最佳移动为止。
     */
    private int[] noBestCursor;
    private int noImprovementStreak;

    ParticleSwarmEngine(List<DomainSpec> specs, ParameterResearch.SwarmSettings settings, Random random,
            Comparator<ParameterResearch.EvaluatedCandidate> ranking, ParameterResearch.Direction direction,
            int maxIterations, int noImprovementIterations) {
        super(specs);
        double maxSpan = 0d;
        for (DomainSpec spec : specs) {
            if (!spec.numeric()) {
                throw new IllegalArgumentException("PARTICLE_SWARM requires ordered numeric domains "
                        + "(integer or decimal), but parameter '" + spec.name() + "' is not numeric");
            }
            double span = spec.upperBound() - spec.lowerBound();
            if (!Double.isFinite(span)) {
                throw new IllegalArgumentException("PARTICLE_SWARM cannot scale position updates for parameter '"
                        + spec.name() + "': the domain span " + spec.lowerBound() + ".." + spec.upperBound()
                        + " overflows double precision");
            }
            maxSpan = Math.max(maxSpan, span);
        }
        // 当权重或限制因子非常大时，有限域的跨度仍然会超出派生更新项。move()函数会分别缩放每个贡献项（惯性项按 clampFactor
        // 倍的跨度缩放，吸引项则按认知/社会权重乘以跨度缩放），因此每个项的缩放比例必须有限：如果结果出现溢出，则……
        // 被限制在有限的 maxVelocity 范围内，但某个术语本身会产生无限或 NaN
        // 的速度，这些速度会映射到边界索引上。验证每个术语的缩放比例（而不是简单求和）也能确保可表示的计划得到认可。
        double velocityScale = settings.velocityClampFactor() * maxSpan;
        double cognitiveScale = settings.cognitiveWeight() * maxSpan;
        double socialScale = settings.socialWeight() * maxSpan;
        if (!Double.isFinite(velocityScale) || !Double.isFinite(cognitiveScale) || !Double.isFinite(socialScale)) {
            throw new IllegalArgumentException("PARTICLE_SWARM cannot scale position updates for this plan: the "
                    + "derived velocity scale overflows double precision for the largest domain span " + maxSpan);
        }
        this.direction = direction;
        this.settings = settings;

        this.random = random;
        this.ranking = ranking;
        this.maxIterations = maxIterations;
        this.noImprovementIterations = noImprovementIterations;
    }

    @Override
    List<ParameterResearch.ParameterSet> propose(int maxNew) {
        if (!initialized) {
            initialized = true;
            int size = Math.min(settings.swarmSize(), maxNew);
            particles = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                double[] position = new double[specs().size()];
                for (int d = 0; d < position.length; d++) {
                    DomainSpec spec = specs().get(d);
                    position[d] = spec.lowerBound() + random.nextDouble() * (spec.upperBound() - spec.lowerBound());
                }
                particles.add(new Particle(position, new double[specs().size()], position.clone()));
            }
            // 启动批次没有先前的群移动：其更新在批次最终确定时计算。
            pendingMoveCounted = false;
            return proposeBatch(particles.size());
        }
        // 在检查迭代限制之前进行最终处理：当之前的移动耗尽了限制时，待处理的批次会保留运行的最终观测结果，这些结果仍需被整合到 pbest/gbest
        // 中，并且要处理停滞期（与遗传引擎的“先完成再处理”原则一致）。对于每一个请求，限制检查仍然会进行。
        // 在达到或超过限制后，会遵循已确定的迭代。
        finalizeIteration();
        if (terminationReason() != null) {
            return List.of();
        }
        if (maxIterations > 0 && iterationsCompleted() >= maxIterations) {
            terminate(ParameterResearch.TerminationReason.ITERATION_LIMIT);
            return List.of();
        }
        if (maxNew <= 0) {
            // 零容量请求，例如来自已完全用尽的评估预算的请求，永远无法产生评估后的提案。上述待处理的观察结果已最终确定，因此对于无法带来任何贡献的请求，请不要移动
            // swarm 或推进迭代跟踪器。
            return List.of();
        }
        move();
        // 每次 swarm 更新都会使迭代跟踪器前进一次，因此，如果一个领先的移动其批次完全重叠，那么第二次更新就无法超过配置的迭代上限，或者无法打破停滞
        // streak，而 finalizeIteration() 不得再次计算这次更新。
        completeIteration();
        pendingMoveCounted = true;
        int count = Math.min(particles.size(), maxNew);
        return proposeBatch(count);
    }

    @Override
    void observe(int occurrence, String rawId, ParameterResearch.EvaluatedCandidate evaluated) {
        batchEvaluations.put(occurrence, evaluated);
    }

    @Override
    void finalizeObserved() {
        if (!pendingBatch.isEmpty()) {
            finalizeIteration();
        }
    }

    private List<ParameterResearch.ParameterSet> proposeBatch(int count) {
        // 如果一批粒子的所有粒子都落在已规划的网格点上，那么这些粒子将完全从缓存中提供，无需进行任何观察。而不断重新规划这批粒子则会导致整个流程停滞。在预算允许的情况下，必须避免瞬态碰撞结束运行：继续移动粒子群，直到至少有一个粒子到达一个未被发现的网格点。
        // 已覆盖指定空间，或移动预算已用尽。
        for (int attempt = 0; attempt < STALL_MOVE_LIMIT; attempt++) {
            pendingBatch = new LinkedHashMap<>();
            batchEvaluations = new LinkedHashMap<>();
            List<ParameterResearch.ParameterSet> batch = new ArrayList<>(count);
            int newIds = 0;
            for (int p = 0; p < count; p++) {
                Particle particle = particles.get(p);
                int[] indices = new int[specs().size()];
                for (int d = 0; d < indices.length; d++) {
                    indices[d] = specs().get(d).projectIndex(particle.position[d]);
                }
                if (!proposed(canonicalId(indices))) {
                    newIds++;
                }
                ParameterResearch.ParameterSet set = parameterSet(indices);
                pendingBatch.computeIfAbsent(set.stableId(), key -> new ArrayList<>()).add(p);
                batch.add(set);
            }
            if (count == 0 || newIds > 0) {
                return batch;
            }
            if (exhausted()) {
                terminate(ParameterResearch.TerminationReason.SEARCH_SPACE_EXHAUSTED);
                return List.of();
            }
            if (gbestPosition == null) {
                gbestPosition = particles.get(0).position.clone();
            }
            // 每次重试操作都是一次新的群体更新；在执行之前，请检查迭代限制，以防止被固定的群体超过限制。
            if (maxIterations > 0 && iterationsCompleted() >= maxIterations) {
                terminate(ParameterResearch.TerminationReason.ITERATION_LIMIT);
                return List.of();
            }
            // 此次更新并没有提出任何新的内容：
            // 一个空世代的停滞现象，就像观察到的不进步的一次迭代一样，因此配置的 noImprovementIterations 限制必须能够克服停滞动作。
            noImprovementStreak++;
            if (noImprovementIterations > 0 && noImprovementStreak >= noImprovementIterations) {
                terminate(ParameterResearch.TerminationReason.NO_IMPROVEMENT);
                return List.of();
            }
            move();
            completeIteration();

        }
        // STALL_MOVE_LIMIT
        // 整个群体在不触及任何一个未被发现的网格点的情况下移动：群体实际上已经收敛。当停滞限制被禁用时，这种无限制的移动会终止运行。
        terminate(ParameterResearch.TerminationReason.NO_IMPROVEMENT);
        return List.of();
    }

    private void finalizeIteration() {
        if (pendingBatch.isEmpty()) {
            // 无需最终确定：在群体移动时，将生成下一批更新的内容。
            return;
        }
        // 此次启动批次没有之前的移动操作，因此在此被计算在内；在移动操作执行时，已计算过该批次的移动情况，因此每次更新都会使跟踪器向前推进一次。
        if (!pendingMoveCounted) {
            completeIteration();
        }
        boolean batchHadValidEvaluation = false;
        for (Map.Entry<String, List<Integer>> entry : pendingBatch.entrySet()) {
            for (Integer particleIndex : entry.getValue()) {
                // 结果以发生顺序为键：粒子p 会提出批次中的第p 个条目，因此其自身的结果——可能不存在（被拒绝），或者与同一原始 ID 的兄弟粒子的结果不同——将是更新p
                // 的个人最佳值。
                ParameterResearch.EvaluatedCandidate evaluated = batchEvaluations.get(particleIndex);
                if (evaluated == null || !evaluated.valid()) {
                    continue;
                }
                batchHadValidEvaluation = true;
                Particle particle = particles.get(particleIndex);
                if (particle.pbestEvaluated == null || ranking.compare(evaluated, particle.pbestEvaluated) < 0) {
                    particle.pbestEvaluated = evaluated;
                    particle.pbestPosition = particle.position.clone();
                }
            }
        }
        ParameterResearch.EvaluatedCandidate newGbest = null;
        Particle gbestParticle = null;
        for (Particle particle : particles) {
            if (particle.pbestEvaluated != null
                    && (newGbest == null || ranking.compare(particle.pbestEvaluated, newGbest) < 0)) {
                newGbest = particle.pbestEvaluated;
                gbestParticle = particle;
            }
        }
        boolean improved;
        if (newGbest == null) {
            improved = false;
            if (gbestPosition == null) {
                gbestPosition = particles.get(0).position.clone();
            }
        } else if (gbestEvaluated == null) {
            improved = true;
            gbestEvaluated = newGbest;
            gbestPosition = gbestParticle.pbestPosition.clone();
        } else {
            improved = ParameterResearch.scoreIsBetter(direction, newGbest.score(), gbestEvaluated.score());
            if (ranking.compare(newGbest, gbestEvaluated) < 0) {
                gbestEvaluated = newGbest;
                gbestPosition = gbestParticle.pbestPosition.clone();
            }
        }
        // 一个完全无效的批次不会带来任何排名证据：最佳有效分数既没有上升也没有下降，因此停滞趋势会持续，而 NO_IMPROVEMENT 在未见候选项时无法触发。
        if (batchHadValidEvaluation) {
            noImprovementStreak = improved ? 0 : noImprovementStreak + 1;
            if (noImprovementIterations > 0 && noImprovementStreak >= noImprovementIterations) {
                terminate(ParameterResearch.TerminationReason.NO_IMPROVEMENT);
            }
        }

        // 清空批次，使重复的 finalizeObserved()调用变为无操作：
        // 重新执行该迭代过程会使某一批次的停滞期延长两次。
        pendingBatch = new LinkedHashMap<>();
        batchEvaluations = new LinkedHashMap<>();
        pendingMoveCounted = false;
    }

    private void move() {
        // 在此同一动作中早先分配到的单元格尚未被提交到所提议的集中（这批数据只会在之后处理），因此在此处需要跟踪这些单元格：如果没有这个限制，扫描光标可能会在一次动作中循环遍历，从而将同一个未被看到的单元格分配给两个粒子。
        Set<String> moveAssigned = new HashSet<>();
        for (Particle particle : particles) {
            int[] resampled = gbestEvaluated == null ? nextUnexploredCell(moveAssigned) : null;
            // Sweep exhaustion
            // 是一种单调的过程：一旦混合基数光标没有可分配的未查看单元格，此动作中的后续粒子也无法获得这样的单元格，而吸引项则保持无效状态，因为没有有效的最佳解。剩余的粒子会保持其位置——这与今天所谓的无单元格路径所做的事情完全相同——因此
            // 仅跳过那些无法改变位置的死循环工作（随机抽取和吸引算法）。
            if (gbestEvaluated == null && resampled == null) {
                break;
            }
            for (int d = 0; d < particle.position.length; d++) {
                DomainSpec spec = specs().get(d);
                if (gbestEvaluated == null) {
                    // 尚未验证出任何有效的个人或全球最佳方案：这些吸引条款并不具有信号价值，因此应将该粒子转移到混合基数扫描的下一个未显示的细胞中，而不是采取速度限制步骤。速度限制是一种……
                    // 用于吸引力的阻尼旋钮；通过缩放探索，可以将群体限制在其启动单元（velocityClampFactor 1e-6 caps）内，每一步都位于范围的
                    // 1e-4 处，直到停滞限制到期，同时仍有未显示的网格点存在。一旦扫描过程结束，粒子将保持其位置，批次层将进行报告。
                    // SEARCH_SPACE_EXHAUSTED.
                    if (resampled != null) {
                        particle.position[d] = spec.gridPointAt(resampled[d]);
                        particle.velocity[d] = 0d;
                    }
                    continue;
                }
                double maxVelocity = settings.velocityClampFactor() * (spec.upperBound() - spec.lowerBound());
                double velocity;
                double r1 = random.nextDouble();
                double r2 = random.nextDouble();
                // 一个在初次评估中未能成功的粒子，其启动位置会被记录为 pbest
                // 快照，但不会有已验证的个人最佳成绩：将粒子重新吸引到该失败点会导致该粒子处于无效区域，因此直到进行有效的评估并确立个人最佳成绩之前，认知牵引力都保持为零。
                double cognitivePull = particle.pbestEvaluated == null ? 0d
                        : particle.pbestPosition[d] - particle.position[d];
                // 全球最佳存在并得到了验证（无最佳情况已在上述部分处理过），因此社会影响力可能会吸引群体向其聚集。
                double socialPull = gbestPosition[d] - particle.position[d];
                velocity = settings.inertiaWeight() * particle.velocity[d]
                        + settings.cognitiveWeight() * r1 * cognitivePull + settings.socialWeight() * r2 * socialPull;
                velocity = clamp(velocity, -maxVelocity, maxVelocity);
                double position = particle.position[d] + velocity;
                if (position < spec.lowerBound() || position > spec.upperBound()) {
                    position = clamp(position, spec.lowerBound(), spec.upperBound());
                    velocity = 0d;
                }
                particle.position[d] = position;
                particle.velocity[d] = velocity;
            }
        }
    }

    /**
     * 返回在当前移动中尚未被提出或分配到的下一个混合基数扫描单元格，并将光标移动到该单元格之后； {@code null}
     * 表示每个已申报的单元格都被提出或分配。光标从某个已绘制的单元格开始移动，因此扫描顺序在各个种子之间会有所不同。
     *
     * @param batchIds 在当前操作期间已分配了规范 ID
     * @return 未见的细胞索引，或当扫描结束时为 {@code null}
     */
    private int[] nextUnexploredCell(Set<String> batchIds) {
        if (noBestCursor == null) {
            noBestCursor = new int[specs().size()];
            for (int d = 0; d < noBestCursor.length; d++) {
                noBestCursor[d] = random.nextInt(specs().get(d).cardinality());
            }
        }
        int[] start = noBestCursor.clone();
        do {
            String id = canonicalId(noBestCursor);
            if (!proposed(id) && batchIds.add(id)) {
                int[] cell = noBestCursor.clone();
                advanceCursor();
                return cell;
            }
            advanceCursor();
        } while (!Arrays.equals(noBestCursor, start));
        return null;
    }

    /**
     * 将扫描光标在混合基数顺序中向前移动一个单元格。
     */
    private void advanceCursor() {
        for (int d = noBestCursor.length - 1; d >= 0; d--) {
            if (++noBestCursor[d] < specs().get(d).cardinality()) {
                return;
            }
            noBestCursor[d] = 0;
        }
    }

    private static double clamp(double value, double lower, double upper) {
        if (value < lower) {
            return lower;
        }
        if (value > upper) {
            return upper;
        }
        return value;
    }

    /**
     * 一个粒子：当前位置、速度以及个人最佳状态快照。
     */
    private static final class Particle {

        private final double[] position;
        private final double[] velocity;
        private double[] pbestPosition;
        private ParameterResearch.EvaluatedCandidate pbestEvaluated;

        private Particle(double[] position, double[] velocity, double[] pbestPosition) {
            this.position = position;
            this.velocity = velocity;
            this.pbestPosition = pbestPosition;
        }
    }
}
