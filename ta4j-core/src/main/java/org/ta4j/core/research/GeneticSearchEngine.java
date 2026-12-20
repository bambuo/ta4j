/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.research;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * 采用遗传算法在已定义的离散域空间中进行搜索。
 *
 * <p>
 * 基因组是每个维度一个规范值的索引。初始种群被独立采样——当随机抽样发生冲突时，会退回到对剩余空间的确定性枚举——而每一代繁殖批次都更偏好未被观察到的基因组：
 * 
 * 当这些候选对象不再是新提出的候选时，它们将被重新采样，以便每个批次至少能有一个新的评估结果，从而覆盖整个搜索空间。
 * 当无法生成任何未见过的基因组时，引擎会向种群中引入精英个体（这些个体已经过评估，从缓存中无需预算即可获取），并且一旦整个空间被提出，流程将以
 * {@code SEARCH_SPACE_EXHAUSTED} 结束。
 * </p>
 *
 * <p>
 * 每一代的最终确定都基于下一次的提案请求：对每一代的最佳有效评估，仅通过主要评分来与有史以来最好的评估进行比较——标准化后的平局决胜规则不会重置——以此得出无改进
 * streak，迭代计数器递增，而下一代则通过精英主义、锦标赛选择、统一维度交叉以及维度突变，从当前代的有效评估中培育出来。 所有的随机性都来自
 * run-local seeded {@link Random}，因此相同的配置会复制相同的提议。
 * </p>
 */
final class GeneticSearchEngine extends SearchEngine {

    private static final int UNSEEN_CHILD_ATTEMPTS = 1000;
    private final ParameterResearch.Direction direction;

    private final ParameterResearch.GeneticSettings settings;
    private final Random random;
    private final Comparator<ParameterResearch.EvaluatedCandidate> ranking;
    private final int maxIterations;
    private final int noImprovementIterations;
    private final Map<String, int[]> genomesById = new HashMap<>();

    private boolean initialized;
    private long sweepCursor;

    private List<int[]> population;
    private List<GenomeEvaluation> generationEvaluations = new ArrayList<>();
    private ParameterResearch.EvaluatedCandidate bestEver;
    private int noImprovementStreak;
    private boolean generationPending;

    GeneticSearchEngine(List<DomainSpec> specs, ParameterResearch.GeneticSettings settings, Random random,
            Comparator<ParameterResearch.EvaluatedCandidate> ranking, ParameterResearch.Direction direction,
            int maxIterations, int noImprovementIterations) {
        super(specs);
        this.direction = direction;
        this.settings = settings;

        this.random = random;
        this.ranking = ranking;
        this.maxIterations = maxIterations;
        this.noImprovementIterations = noImprovementIterations;
    }

    List<ParameterResearch.ParameterSet> propose(int maxNew) {
        if (!initialized) {
            initialized = true;
            int size = Math.min(settings.populationSize(), maxNew);
            population = sampleDistinct(size);
            return proposalBatch(population);
        }
        // 在进行任何限制检查之前，先完成待处理的生成工作，这样即使存在限制，仅生成被拒绝的部分也会被准确计为一次。
        // 响应此请求；限制机制培育出新的世代。
        List<GenomeEvaluation> valid = finalizeGeneration();
        if (terminationReason() != null) {
            return List.of();
        }
        if (maxIterations > 0 && iterationsCompleted() >= maxIterations) {
            terminate(ParameterResearch.TerminationReason.ITERATION_LIMIT);
            return List.of();
        }
        if (maxNew <= 0) {
            // 没有获得容量：最终化处理仍然会运行，因此仅允许拒绝生成的个体被计算一次。但是，零容量的请求不得导致零种群规模，从而将搜索范围缩小至无。
            return List.of();
        }
        int count = Math.min(settings.populationSize(), maxNew);
        population = breed(count, valid);
        return proposalBatch(population);
    }

    @Override
    void observe(int occurrence, String rawId, ParameterResearch.EvaluatedCandidate evaluated) {
        int[] genome = genomesById.get(rawId);
        if (genome != null) {
            generationEvaluations.add(new GenomeEvaluation(genome, evaluated));
        }
    }

    @Override
    void finalizeObserved() {
        if (generationPending) {
            finalizeGeneration();
        }
    }

    private List<GenomeEvaluation> finalizeGeneration() {
        if (!generationPending) {
            return List.of();
        }
        completeIteration();
        List<GenomeEvaluation> valid = generationEvaluations.stream()
                .filter(g -> g.evaluated().valid())
                .sorted((a, b) -> ranking.compare(a.evaluated(), b.evaluated()))
                .toList();
        // 全无效化生成不会产生排名证据：最佳有效得分既没有提高也没有下降，因此停滞趋势会持续，而 NO_IMPROVEMENT
        // 在未被发现的基因组中无法触发。这种趋势只会在产生有效评估的世代中发生变异。
        if (!valid.isEmpty()) {
            ParameterResearch.EvaluatedCandidate generationBest = valid.get(0).evaluated();
            if (bestEver == null
                    || ParameterResearch.scoreIsBetter(direction, generationBest.score(), bestEver.score())) {
                bestEver = generationBest;
                noImprovementStreak = 0;
            } else {
                noImprovementStreak++;
            }
            if (noImprovementIterations > 0 && noImprovementStreak >= noImprovementIterations) {
                terminate(ParameterResearch.TerminationReason.NO_IMPROVEMENT);
            }
        }
        generationEvaluations = new ArrayList<>();
        generationPending = false;
        return valid;
    }

    private List<int[]> breed(int count, List<GenomeEvaluation> valid) {
        List<int[]> next = new ArrayList<>(count);
        Set<String> batchIds = new HashSet<>();
        // 先预留已配置的精英席位：这些席位已经过评估，因此系统会从缓存中直接提供这些席位，无需消耗预算。
        // 始终为儿童留至少有一个名额，这样最后的预算就不会浪费在精英身上。
        int eliteCount = Math.min(settings.elitismCount(), Math.min(Math.max(0, count - 1), valid.size()));
        for (int i = 0; i < eliteCount; i++) {
            int[] elite = valid.get(i).genome().clone();
            next.add(elite);
            batchIds.add(canonicalId(elite));
        }
        int childrenFound = 0;
        for (int i = 0; i < count - eliteCount; i++) {
            int[] child = unseenChild(valid, batchIds);
            if (child == null) {
                // 使用这些设置，育种无法接触到未知的基因组（例如，使用 mutationRate 0 并采用收敛种群的方法）：
                // 转而采用随机探索方式，搜索会持续消耗其预算，直到已声明的搜索空间被覆盖或达到配置的限制为止，而不是以从未被配置的 NO_IMPROVEMENT
                // 序列来停止。
                child = unseenGenome(batchIds);
                if (child == null) {
                    // 此次确定性扫描已经遍历了所有声明的单元格，没有发现未处理的单元格。因此，无法为这批剩余的时间槽找到合适的位置，因此停止扫描，而不是重新运行整个扫描过程以处理剩余的每个时间槽。
                    break;
                }
            }
            next.add(child);
            childrenFound++;
        }
        if (childrenFound == 0 && count > 0) {
            // 没有未被发现的基因组被创造出来，也没有任何未被发现的细胞可供随机探索：宣布的太空区域已经被有效覆盖。
            if (exhausted()) {
                terminate(ParameterResearch.TerminationReason.SEARCH_SPACE_EXHAUSTED);
            } else {
                // 在实践中无法实现：在 unseenGenome 中的确定性扫描方法，每提出一个单元格后才会放弃一次。
                terminate(ParameterResearch.TerminationReason.NO_IMPROVEMENT);
            }
            return List.of();
        }
        return next;
    }

    private int[] unseenGenome(Set<String> batchIds) {
        for (int attempt = 0; attempt < UNSEEN_CHILD_ATTEMPTS; attempt++) {
            int[] candidate = randomGenome();
            String id = canonicalId(candidate);
            if (!proposed(id) && batchIds.add(id)) {
                return candidate;
            }
        }
        // 当空间几乎被填满时，随机抽选可能会反复碰撞：需要确定性地扫描剩余的空间，直到所有声明过的单元格都被考虑在内时，探索才停止。
        // 在多次调用过程中，光标会被保留，因此繁殖批次不会重新扫描索引 0 中已访问过的单元格，而只是对每一个子项进行扫描。
        long space = totalSpace();
        if (space <= Integer.MAX_VALUE) {
            for (long step = 0; step < space; step++) {
                int[] candidate = genomeAt(sweepCursor);
                sweepCursor = (sweepCursor + 1L) % space;
                String id = canonicalId(candidate);
                if (!proposed(id) && batchIds.add(id)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private int[] unseenChild(List<GenomeEvaluation> valid, Set<String> batchIds) {
        for (int attempt = 0; attempt < UNSEEN_CHILD_ATTEMPTS; attempt++) {
            int[] child;
            if (valid.isEmpty()) {
                child = randomGenome();
            } else {
                int[] parentA = tournament(valid).genome();
                int[] parentB = tournament(valid).genome();
                child = new int[parentA.length];
                for (int d = 0; d < child.length; d++) {
                    // crossoverRate 是某个维度发生重组的概率：交叉的维度以相等的概率从任一亲本获取等位基因，而非交叉的维度则继承来自第一个亲本的等位基因。
                    child[d] = random.nextDouble() < settings.crossoverRate()
                            ? (random.nextBoolean() ? parentA[d] : parentB[d])
                            : parentA[d];
                }
                for (int d = 0; d < child.length; d++) {
                    if (random.nextDouble() < settings.mutationRate()) {
                        child[d] = random.nextInt(specs().get(d).cardinality());
                    }
                }
            }
            String id = canonicalId(child);
            if (!proposed(id) && batchIds.add(id)) {
                return child;
            }
        }
        return null;
    }

    private GenomeEvaluation tournament(List<GenomeEvaluation> valid) {
        GenomeEvaluation best = null;
        for (int i = 0; i < settings.tournamentSize(); i++) {
            GenomeEvaluation pick = valid.get(random.nextInt(valid.size()));
            if (best == null || ranking.compare(pick.evaluated(), best.evaluated()) < 0) {
                best = pick;
            }
        }
        return best;
    }

    private List<int[]> sampleDistinct(int target) {
        List<int[]> genomes = new ArrayList<>(target);
        if (target <= 0) {
            return genomes;
        }
        Set<String> seen = new HashSet<>();
        long attempts = Math.min((long) target * 100L, totalSpace());
        for (long attempt = 0; attempt < attempts && genomes.size() < target; attempt++) {
            int[] genome = randomGenome();
            if (seen.add(Arrays.toString(genome))) {
                genomes.add(genome);
            }
        }
        // 当声明中的空间接近所要求的种群规模时，随机抽样可能会反复发生冲突。需要确定性地枚举剩余的空间，以确保种群能够达到其规定的规模，同时仍然保留未发现的基因组。
        if (genomes.size() < target && totalSpace() <= Integer.MAX_VALUE) {
            for (long index = 0; index < totalSpace() && genomes.size() < target; index++) {
                int[] genome = genomeAt(index);
                if (seen.add(Arrays.toString(genome))) {
                    genomes.add(genome);
                }
            }
        }
        return genomes;
    }

    private int[] randomGenome() {
        int[] genome = new int[specs().size()];
        for (int d = 0; d < genome.length; d++) {
            genome[d] = random.nextInt(specs().get(d).cardinality());
        }
        return genome;
    }

    private int[] genomeAt(long index) {
        int[] genome = new int[specs().size()];
        long remaining = index;
        for (int dimension = genome.length - 1; dimension >= 0; dimension--) {
            int cardinality = specs().get(dimension).cardinality();
            genome[dimension] = (int) (remaining % cardinality);
            remaining /= cardinality;
        }
        return genome;
    }

    private List<ParameterResearch.ParameterSet> proposalBatch(List<int[]> genomes) {
        // 管道在请求下一个批次之前会先评估并查看前一个批次的数据。来自旧批次的 raw-id 绑定数据无法再次被查询到，因此只需保留正在处理中的批次数据。
        genomesById.clear();
        List<ParameterResearch.ParameterSet> batch = new ArrayList<>(genomes.size());
        for (int[] genome : genomes) {
            ParameterResearch.ParameterSet set = parameterSet(genome);
            genomesById.put(set.stableId(), genome);
            batch.add(set);
        }
        if (!batch.isEmpty()) {
            generationPending = true;
        }
        return batch;
    }

    /**
     * 一项针对其提出的基因组的观察性评估。
     */
    private record GenomeEvaluation(int[] genome, ParameterResearch.EvaluatedCandidate evaluated) {
    }
}
