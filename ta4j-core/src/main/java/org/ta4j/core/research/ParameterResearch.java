/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.research;

import java.util.ConcurrentModificationException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.StringJoiner;

import java.time.Duration;
import java.time.Instant;

import org.ta4j.core.Bar;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.BarSeries;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.Num;

/**
 * 在由通用目标函数驱动的类型化参数空间中进行统一参数搜索。
 *
 * <p>
 * 该工作流包括以下几个步骤：参数声明顺序；候选构建与验证；目标与方向（最大化或最小化）。 搜索计划与精确评估预算；训练窗口与可选的保留策略；前K
 * 个保留项；以及最终报告。对于相同的代码、数据、配置和种子，搜索引擎是确定性的：网格搜索按声明顺序迭代笛卡尔积，而遗传算法和粒子群算法则将所有随机性从本地运行种子中衍生出来。
 * </p>
 *
 * <p>
 * <b>泄漏边界。</b> 每次评估都会得到一个 {@link ResearchWindow}，其
 * {@link ResearchWindow#series()}
 * 是一个仅限于该窗口内的子序列，因此仅从提供的窗口中构建和评分的候选工厂和目标无法读取窗口之外的信息。
 * 该工作流无法强制执行针对捕获原始序列并忽略窗口参数的回调操作。 训练窗口结果会选出排名前K 的候选项；这些候选项将在保留窗口中从零开始重新构建。
 * 在任何客观调用之前，都会进行归一化和交叉参数验证，这些过程不会消耗评估预算。
 * </p>
 *
 * <p>
 * <b>预算语义。</b> {@code maxEvaluations}
 * 是训练和保留阶段中唯一目标评估的精确预算：缓存命中次数和重复的提案不会消耗此预算，并且最终生成的批次会被截断，而不是被允许超过此预算。
 * 当配置了保留窗口时，{@code topK} 次评估将保留用于保留窗口的重建，因此训练搜索最多可以尝试
 * {@code maxEvaluations - topK} 次独特的评估，并且预算不会使任何训练评估失败，失败的概率为
 * {@link IllegalArgumentException}。 该报告在 {@link RunCounts#attempted()} 和
 * {@link RunCounts#holdoutAttempted()} 中区分了训练尝试和保留尝试。 在预算有限的网格运行中，当存在有效候选项时，会报告
 * {@link TerminationReason#EVALUATION_BUDGET_EXHAUSTED}；当没有有效候选项时，则报告
 * {@link TerminationReason#NO_VALID_CANDIDATES}，并且不会声称达到最优解；当有效训练候选项少于
 * {@code topK} 时，无法运行的保留点会显示为 {@link RunCounts#budgetRemaining()}。
 * 在尝试评估后发生的目标或候选项失败，会消耗预算，并且其排名低于所有有效的评估结果。 在 {@code run()} 启动时，包括 {@code topK}
 * 和搜索计划在内的运行配置会被快照保存。因此，那些在运行过程中保留构建器并对其进行 mutate
 * 操作的回调，不会改变正在运行的搜索的预算、保留期或报告计划。
 * </p>
 *
 * <p>
 * <b>数据集修订合同.</b> 系列名称、开始索引、结束索引以及 K
 * 线数量在运行开始时被快照保存，并在每个提案批次和保留重建之前进行验证。如果出现不匹配，则运行将以
 * {@link IllegalStateException} 错误告终，而不是在变异数据上默默地评估候选方案。
 * </p>
 *
 * @since 0.24.2
 */
public final class ParameterResearch {

    private static final int SHORT_HASH_LENGTH = 12;

    /**
     * 单次运行可保留的最大评估次数。每个被评估的候选方案都会被保留用于报告（加上去重和缓存机制），因此，即使预算无限，在搜索到大量数据之前，内存也会很快被消耗殆尽；
     * 超过此限制的预算必须分成多个执行阶段。
     */
    static final int MAX_RETAINED_EVALUATIONS = 1_000_000;

    /**
     * 单次运行在终止前可以处理的最大提案数量。
     * 被拒绝的提案永远不会消耗评估预算，因此，在较大空间范围内，高比例的拒绝率会导致遗传算法或粒子群算法不断提出（并保留提案 ID），而这一过程将无限持续。
     * 每个提案事件都会收取上限费用，同时还会包括那些已经被提出的原始提案的重新提案（如基因精英槽位、群体重新投影）。这些重新提案会重新激活正常化器和验证器，因此计数这些重新提案时，其回调功能会受到
     * {@code MAX_PROPOSALS_PER_RUN} 的限制，而不是受到评估预算的限制。 一个新的原始 ID
     * 的规范化别名也是有效的——每一个这样的提案都会经过完整的规范化与验证过程，因此，一个别名规范化器无法隐藏缓存命中背后无限制的工作。
     * 非最终版本，因此测试可以低成本地执行。
     */
    static int MAX_PROPOSALS_PER_RUN = 1_000_000;

    private ParameterResearch() {
    }

    /**
     * 开始对提供的序列进行参数研究流程。
     *
     * @param series 要搜索的数据集
     * @param <T>    根据 {@link Builder#candidate} 推断的候选类型
     * @return 工作流构建器
     * @throws NullPointerException     如果 {@code series} 为空
     * @throws IllegalArgumentException 如果 {@code series} 未通过
     *                                  {@link BarSeries#getBarHistoryRevision()}
     *                                  报告其 K 线历史修订情况
     * @since 0.24.2
     */
    public static <T> Builder<T> builder(BarSeries series) {
        BarSeries validated = Objects.requireNonNull(series, "series");
        if (validated.getBarHistoryRevision() < 0L) {
            throw new IllegalArgumentException("series must report a non-negative bar history revision via "
                    + "getBarHistoryRevision() so dataset mutations are detectable");
        }
        return new Builder<>(validated);
    }

    /**
     * 目标的优化方向。
     *
     * @since 0.24.2
     */
    public enum Direction {
        /** 分数越高越好。 */
        MAXIMIZE,
        /** 评分越低越好。 */
        MINIMIZE
    }

    /**
     * 流畅的工作流构建器。
     *
     * @param <T> 候选项类型，受 {@link #candidate} 限制
     * @since 0.24.2
     */
    public static final class Builder<T> {

        private final BarSeries series;
        private final List<ParameterDomain> domains = new ArrayList<>();
        private CandidateFactory<T> candidateFactory;
        private ObjectiveFunction<T> objective;
        private Direction direction;
        private SearchPlan searchPlan;
        private double holdoutFraction = Double.NaN;
        private int holdoutBarCount = -1;
        private int topK = 10;
        private CandidateValidator validator = CandidateValidator.acceptAll();
        private ParameterNormalizer normalizer;
        private Num targetScore;
        private Integer maxIterations;
        private Integer noImprovementIterations;

        private Builder(BarSeries series) {
            this.series = series;
        }

        /**
         * 声明一个有序整数域。
         *
         * @param name 参数名
         * @param from 包含性下限
         * @param to   包含性上限
         * @return 当前构建器
         * @throws IllegalArgumentException 如果域名无效或名称已声明
         * @since 0.24.2
         */
        public Builder<T> integer(String name, int from, int to) {
            return integer(name, from, to, 1);
        }

        /**
         * 声明一个具有正步长的有序整数域。
         *
         * @param name 参数名
         * @param from 包含性下限
         * @param to   包含性上限
         * @param step 正增量
         * @return 当前构建器
         * @throws IllegalArgumentException 如果域名无效或名称已声明
         * @since 0.24.2
         */
        public Builder<T> integer(String name, int from, int to, int step) {
            return domain(ParameterDomain.integer(name, from, to, step));
        }

        /**
         * 声明一个有序小数域。
         *
         * <p>
         * 已申报的持仓是根据 {@code from + index * step} 生成的，并映射到了其规范的 {@code double} 表示形式。 当
         * {@code step} 低于该范围内最大幅度的 ULP 时，连续持仓可能会合并为同一个
         * {@code double}；合并后的持仓将被整合到不同的规范值中，而有效的基数则按照该独特计数来报告。 由于半个 ULP 到整个 ULP
         * 之间的步骤仍然可以合并持仓，因此合并过程从低于整个 ULP 开始。
         * </p>
         *
         * @param name 参数名
         * @param from 包含性下限
         * @param to   包含性上限
         * @param step 正增量
         * @return 当前构建器
         * @throws IllegalArgumentException 如果域名无效，名称已被声明，或者持仓数量超过 {@code 100_000}
         *                                  时，可区分的值会减少（验证成本将非常高）
         * @since 0.24.2
         */
        public Builder<T> decimal(String name, double from, double to, double step) {
            return domain(ParameterDomain.decimal(name, from, to, step));
        }

        /**
         * 声明一个布尔域，其规范值为 {@code "false"} 和 {@code "true"}，按此顺序排列。
         *
         * @param name 参数名
         * @return 当前构建器
         * @throws IllegalArgumentException 如果名称已声明
         * @since 0.24.2
         */
        public Builder<T> bool(String name) {
            return domain(ParameterDomain.bool(name));
        }

        /**
         * 对有序的字面值声明一个明确的领域。
         *
         * @param name   参数名
         * @param values 有序分类值
         * @return 当前构建器
         * @throws IllegalArgumentException 如果域名无效或名称已声明
         * @since 0.24.2
         */
        public Builder<T> categorical(String name, String... values) {
            return domain(ParameterDomain.categorical(name, values));
        }

        /**
         * 声明一个参数域。
         *
         * @param domain 参数域
         * @return 当前构建器
         * @throws IllegalArgumentException 如果名称已声明
         * @since 0.24.2
         */
        public Builder<T> domain(ParameterDomain domain) {
            Objects.requireNonNull(domain, "domain");
            for (ParameterDomain declared : domains) {
                if (declared.name().equals(domain.name())) {
                    throw new IllegalArgumentException("Duplicate parameter domain name: " + domain.name());
                }
            }
            domains.add(domain);
            return this;
        }

        /**
         * 绑定候选工厂，并返回工作流中的候选阶段。
         *
         * <p>
         * 返回的 {@link CandidateStage}
         * 是唯一一种工作流类型，它提供了目标方法（{@link CandidateStage#maximize}、{@link CandidateStage#minimize}）和
         * {@link CandidateStage#run run()}。
         * 因为过时的预绑定构建器引用不再提供客观的方法，所以一个候选类型与绑定工厂不相符的对象根本无法被表达：类型不匹配会在配置时失败，而不是在运行过程中以桥接
         * {@link ClassCastException} 的形式出现。 每个工作流中只能绑定一个工厂：第二个 {@code candidate(...)}
         * 调用会被拒绝，这样从第一个绑定中保留的阶段就不会改变不同类型工作流的目标字段，并且可以在 {@code run()} 内部实现桥接。
         * </p>
         *
         * @param factory 从窗口和标准化参数集构建候选项
         * @param <U>     候选项类型
         * @return 以 {@code U} 作为候选类型，进入候选阶段。
         * @throws NullPointerException  如果 {@code factory} 为空
         * @throws IllegalStateException 如果候选工厂已绑定
         * @since 0.24.2
         */
        @SuppressWarnings("unchecked")
        public <U> CandidateStage<U> candidate(CandidateFactory<U> factory) {
            Objects.requireNonNull(factory, "factory");
            if (candidateFactory != null) {
                throw new IllegalStateException(
                        "candidate(...) is already bound on this builder; reuse the returned CandidateStage");
            }
            this.candidateFactory = (CandidateFactory<T>) (CandidateFactory<?>) factory;
            return (CandidateStage<U>) (CandidateStage<?>) new CandidateStage<>(this);
        }

        /**
         * 保存由候选阶段确定参数类型的目标函数。
         *
         * <p>
         * 类型转换在运行时会被擦除。调用目标函数时只传入创建该阶段的工厂所构造的候选项，因此目标函数的参数类型始终与绑定的工厂匹配。
         * </p>
         *
         * @param objective 目标函数
         * @param direction 优化方向
         * @since 0.24.2
         */
        @SuppressWarnings("unchecked")
        private void bindObjective(ObjectiveFunction<?> objective, Direction direction) {
            this.objective = (ObjectiveFunction<T>) objective;
            this.direction = direction;
        }

        /**
         * 设置搜索计划（引擎类型、精确预算、种子、设置）。
         *
         * @param plan 搜索计划
         * @return 当前构建器
         * @throws NullPointerException 如果 {@code plan} 为空
         * @since 0.24.2
         */
        public Builder<T> search(SearchPlan plan) {
            this.searchPlan = Objects.requireNonNull(plan, "plan");
            return this;
        }

        /**
         * 保留给定比例的最终 K 线用于验证。
         *
         * @param fraction {@code (0, 1)} 中的持有比例
         * @return 当前构建器
         * @throws IllegalArgumentException 如果该分数超出范围，或者已经设置了保留 K 线的数量
         * @since 0.24.2
         */
        public Builder<T> holdoutFraction(double fraction) {
            if (!(fraction > 0d && fraction < 1d) || Double.isNaN(fraction)) {
                throw new IllegalArgumentException("holdoutFraction must be in (0, 1), but was " + fraction);
            }
            if (holdoutBarCount >= 0) {
                throw new IllegalArgumentException("set either holdoutFraction or holdoutBarCount, not both");
            }
            this.holdoutFraction = fraction;
            return this;
        }

        /**
         * 保留给定数量的最终 K 线用于验证。
         *
         * @param barCount 持有的最终 K 线数
         * @return 当前构建器
         * @throws IllegalArgumentException 如果计数不为正，或者已经设置了保留部分
         * @since 0.24.2
         */
        public Builder<T> holdoutBarCount(int barCount) {
            if (barCount <= 0) {
                throw new IllegalArgumentException("holdoutBarCount must be > 0, but was " + barCount);
            }
            if (!Double.isNaN(holdoutFraction)) {
                throw new IllegalArgumentException("set either holdoutFraction or holdoutBarCount, not both");
            }
            this.holdoutBarCount = barCount;
            return this;
        }

        /**
         * 设置保留多少顶级训练候选项，并在保留窗口期间对其进行重新构建。
         *
         * @param topK 保留的候选条目数
         * @return 当前构建器
         * @throws IllegalArgumentException 如果 {@code topK <= 0}
         * @since 0.24.2
         */
        public Builder<T> topK(int topK) {
            if (topK <= 0) {
                throw new IllegalArgumentException("topK must be > 0, but was " + topK);
            }
            this.topK = topK;
            return this;
        }

        /**
         * 设置应用于每个标准化提案的跨参数验证器，在评估之前使用。
         *
         * @param validator 交叉参数验证器
         * @return 当前构建器
         * @throws NullPointerException 如果 {@code validator} 为空
         * @since 0.24.2
         */
        public Builder<T> validate(CandidateValidator validator) {
            this.validator = Objects.requireNonNull(validator, "validator");
            return this;
        }

        /**
         * 设置在验证之前应用于每个提议值的可选值归一化器。
         *
         * @param normalizer 数值归一化器
         * @return 当前构建器
         * @throws NullPointerException 如果 {@code normalizer} 为空
         * @since 0.24.2
         */
        public Builder<T> normalize(ParameterNormalizer normalizer) {
            this.normalizer = Objects.requireNonNull(normalizer, "normalizer");
            return this;
        }

        /**
         * 设置一个可选的目标分数，一旦达到该分数，运行将立即终止。
         *
         * <p>
         * 比较操作与工厂无关，并且保持精度不变：目标会与每个评估的得分进行比较，采用精确的十进制语义，因此无论目标多么微小或精度要求多么高，都不会通过得分的数值工厂进行四舍五入。
         * </p>
         *
         * @param targetScore 被认为足够好的目标值
         * @return 当前构建器
         * @throws NullPointerException     如果 {@code targetScore} 为空
         * @throws IllegalArgumentException 如果 {@code targetScore} 不是有限的
         * @since 0.24.2
         */
        public Builder<T> targetScore(Num targetScore) {
            this.targetScore = Objects.requireNonNull(targetScore, "targetScore");
            if (!Num.isFinite(targetScore)) {
                throw new IllegalArgumentException("targetScore must be finite, but was " + targetScore);
            }
            return this;
        }

        /**
         * 限制迭代计划中的迭代次数（生成或群体更新）。
         *
         * @param iterations 最大迭代次数
         * @return 当前构建器
         * @throws IllegalArgumentException 如果 {@code iterations <= 0}
         * @since 0.24.2
         */
        public Builder<T> maxIterations(int iterations) {
            if (iterations <= 0) {
                throw new IllegalArgumentException("maxIterations must be > 0, but was " + iterations);
            }
            this.maxIterations = iterations;
            return this;
        }

        /**
         * 当最佳得分在给定次数的迭代后仍未改善时，终止迭代计划。
         *
         * @param iterations 停滞容忍度
         * @return 当前构建器
         * @throws IllegalArgumentException 如果 {@code iterations <= 0}
         * @since 0.24.2
         */
        public Builder<T> noImprovementIterations(int iterations) {
            if (iterations <= 0) {
                throw new IllegalArgumentException("noImprovementIterations must be > 0, but was " + iterations);
            }
            this.noImprovementIterations = iterations;
            return this;
        }

        /**
         * 执行搜索并返回最终报告。
         *
         * @return 最终研究报告
         * @throws IllegalStateException           如果缺少必要的配置或系列为空
         * @throws ConcurrentModificationException 如果在运行过程中数据集发生了变化
         * @throws IllegalArgumentException        当预留窗口未留下任何训练用 K 线、为 topK
         *                                         预留评估次数后没有剩余训练评估预算，或所选引擎不接受声明的某个参数域时抛出
         * @since 0.24.2
         */
        private ParameterResearchReport runInternal() {
            if (domains.isEmpty()) {
                throw new IllegalStateException("at least one parameter domain is required");
            }
            if (objective == null) {
                throw new IllegalStateException("maximize(...) or minimize(...) is required before run()");
            }
            if (searchPlan == null) {
                throw new IllegalStateException("search(...) is required before run()");
            }
            SeriesSnapshot snapshot = new SeriesSnapshot(series);
            if (snapshot.barCount() <= 0) {
                throw new IllegalStateException("series has no bars");
            }
            int holdoutBars = resolveHoldoutBars(snapshot.barCount());
            // Holdout 重建功能能够保留得分高达 topK 的候选项，因此那些
            // 评估项被从预算中预留出来；训练搜索过程不会消耗这些评估项，从而确保总的目标调用预算准确无误。
            // 在窗口副本或引擎显现之前验证预订，这样无效的计划会立即失败，而不是在可能造成大量分配之后才被发现。
            int budget = searchPlan.maxEvaluations();
            int trainingBudget = holdoutBars > 0 ? budget - topK : budget;
            if (trainingBudget <= 0) {
                throw new IllegalArgumentException("search budget of " + budget + " evaluations must exceed the topK "
                        + topK + " holdout reservation; raise maxEvaluations or lower topK");
            }
            // 编排计时涵盖了运行在目标回调之外的所有工作：窗口构建、领域规范、引擎设置、规范化、验证、完整性检查以及保留测试数据的记录。
            long orchestrationStart = System.nanoTime();
            String datasetId = resolveDatasetId(series);
            ResearchWindow trainingWindow = buildWindow(datasetId, ResearchWindow.WindowPhase.TRAINING,
                    snapshot.beginIndex(), snapshot.endIndex() - holdoutBars);
            ResearchWindow holdoutWindow = holdoutBars > 0
                    ? buildWindow(datasetId, ResearchWindow.WindowPhase.HOLDOUT, snapshot.endIndex() - holdoutBars + 1,
                            snapshot.endIndex())
                    : null;
            BarSeries normalizerData = trainingWindow.series();
            SeriesSnapshot trainingSnapshot = new SeriesSnapshot(trainingWindow.series());

            String objectiveId = computeObjectiveId(holdoutBars);
            Comparator<EvaluatedCandidate> ranking = rankingComparator(direction);
            List<DomainSpec> specs = new ArrayList<>(domains.size());
            Map<String, ParameterDomain> runDomainsByName = new LinkedHashMap<>();
            for (ParameterDomain domain : domains) {
                specs.add(DomainSpec.of(domain));
                runDomainsByName.put(domain.name(), domain);
            }
            SearchEngine engine = createEngine(specs, ranking, direction);

            // 在运行开始时，运行配置是固定的：保留构建器的用户回调函数以及修改它的函数不得更改保留的预留或运行搜索时报告的计划。
            SearchPlan executedPlan = searchPlan;
            int reservedTopK = topK;
            // 这种一致性适用于循环执行的每一个回调：一次评估过程中不得交换目标、候选工厂、验证器、归一化器、目标或方向，否则在排序过程中分数会混合目标，而引擎方向和目标
            // ID 则保持为原始配置。
            ObjectiveFunction<T> runObjective = objective;
            CandidateFactory<T> runCandidateFactory = candidateFactory;
            CandidateValidator runValidator = validator;
            ParameterNormalizer runNormalizer = normalizer;
            Num runTargetScore = targetScore;
            Direction runDirection = direction;
            EvaluationCache cache = new EvaluationCache();
            List<EvaluatedCandidate> evaluations = new ArrayList<>();
            List<FailedEvaluation> failures = new ArrayList<>();
            RunCounters counters = new RunCounters();
            long evaluationNanos = 0L;
            TerminationReason reason = null;
            boolean targetReached = false;
            Set<String> proposedRawIds = new HashSet<>();
            // 原始重新提案（遗传精英槽位、群体重新投影）在相同的原始值上重新运行用户归一化和验证器。这两个回调不需要是纯净的，因此每个提案事件都会重新调用这两个回调，而每个原始重新提案都会计入整个运行的提案上限，即使在精英槽位占主导地位的情况下，也能限制那个回调的工作量。
            // 预算。
            while (true) {
                if (Thread.currentThread().isInterrupted()) {
                    engine.finalizeObserved();
                    reason = TerminationReason.CANCELED;
                    break;
                }
                verifyUnchanged(snapshot, series);
                long allowance = MAX_PROPOSALS_PER_RUN - counters.proposed;
                if (allowance <= 0) {
                    engine.terminate(TerminationReason.PROPOSAL_LIMIT_EXCEEDED);
                    engine.finalizeObserved();
                    reason = TerminationReason.PROPOSAL_LIMIT_EXCEEDED;
                    break;
                }
                int remaining = trainingBudget - (int) counters.attempted;
                List<ParameterSet> batch = engine.propose(Math.min(remaining, (int) allowance));
                if (batch.size() > allowance) {
                    // 引擎会尊重请求数量，但针对批量大小的粒度控制非常严格：绝不会处理或保留超出运行范围内允许范围的提案。
                    batch = batch.subList(0, (int) allowance);
                }
                if (batch.isEmpty()) {
                    reason = engine.terminationReason();
                    if (reason == null) {
                        reason = counters.attempted >= trainingBudget ? TerminationReason.EVALUATION_BUDGET_EXHAUSTED
                                : TerminationReason.SEARCH_SPACE_EXHAUSTED;
                    }
                    break;
                }
                boolean batchProcessed = false;
                for (int batchIndex = 0; batchIndex < batch.size(); batchIndex++) {
                    ParameterSet proposed = batch.get(batchIndex);
                    if (Thread.currentThread().isInterrupted()) {
                        break;
                    }
                    batchProcessed = true;
                    counters.proposed++;
                    // 对已经提出的原始
                    // ID（遗传精英槽位、群体重新投影）的重新提议会重新调用归一化和验证函数，因为这两个回调函数都不需要是纯函数或幂等函数，并且其数量上限限制了提议的规模，因此其归一化和验证工作始终保持在
                    // MAX_PROPOSALS_PER_RUN 的范围内。
                    String rawId = proposed.stableId();
                    if (!proposedRawIds.add(rawId)) {
                        counters.rawReproposals++;
                    }
                    ParameterSet processed = normalizeProposal(proposed, normalizerData, runNormalizer,
                            runDomainsByName);
                    if (processed != null) {
                        if (!processed.repairs().isEmpty()) {
                            counters.repaired++;
                        }
                        try {
                            runValidator.validate(processed);
                        } catch (RuntimeException ex) {
                            processed = null;
                        }
                    }
                    verifyUnchanged(trainingSnapshot, trainingWindow.series());
                    if (processed == null) {
                        counters.rejected++;
                        continue;
                    }
                    String candidateId = processed.stableId();
                    EvaluatedCandidate cached = cache.get(new CacheKey(candidateId, null));
                    if (cached != null) {
                        counters.duplicate++;
                        counters.cached++;
                        engine.observe(batchIndex, proposed.stableId(), cached);
                        continue;
                    }
                    counters.attempted++;
                    long evaluationStart = System.nanoTime();
                    EvaluatedCandidate evaluated;
                    try {
                        T candidate = runCandidateFactory.build(trainingWindow, processed);
                        ObjectiveEvaluation outcome = runObjective.evaluate(candidate, trainingWindow);
                        evaluated = classify(candidateId, processed, (int) counters.attempted, outcome);
                    } catch (RuntimeException ex) {
                        evaluated = EvaluatedCandidate.failed(candidateId, processed, (int) counters.attempted,
                                "evaluation threw " + ex.getClass().getSimpleName() + message(ex), Map.of());
                    }
                    evaluationNanos += System.nanoTime() - evaluationStart;
                    verifyUnchanged(trainingSnapshot, trainingWindow.series());

                    cache.put(new CacheKey(candidateId, null), evaluated);
                    engine.observe(batchIndex, proposed.stableId(), evaluated);
                    evaluations.add(evaluated);
                    if (evaluated.valid()) {
                        counters.successful++;
                    } else {
                        counters.failed++;
                        failures.add(evaluated.toFailedEvaluation());
                    }
                    if (evaluated.valid() && runTargetScore != null
                            && reachedTarget(runDirection, runTargetScore, evaluated.score())) {
                        targetReached = true;
                        engine.finalizeObserved();
                        break;
                    }
                }

                if (Thread.currentThread().isInterrupted()) {
                    if (batchProcessed) {
                        engine.finalizeObserved();
                    }
                    reason = TerminationReason.CANCELED;
                    break;
                }
                if (targetReached) {
                    reason = TerminationReason.TARGET_SCORE_REACHED;
                    break;
                }
                if (engine.terminationReason() != null) {
                    engine.finalizeObserved();
                    reason = engine.terminationReason();
                    break;
                }

                if (engine.exhausted()) {
                    engine.finalizeObserved();
                    reason = TerminationReason.SEARCH_SPACE_EXHAUSTED;
                    break;
                }

            }
            verifyUnchanged(snapshot, series);
            if (counters.successful == 0 && reason != TerminationReason.CANCELED) {
                reason = TerminationReason.NO_VALID_CANDIDATES;
            }
            List<EvaluatedCandidate> ranked = evaluations.stream()
                    .filter(EvaluatedCandidate::valid)
                    .sorted(ranking)
                    .toList();
            int leaderboardSize = Math.min(reservedTopK, ranked.size());
            List<RankedCandidate> holdoutLeaderboard = List.of();
            Map<String, HoldoutEvaluation> holdoutById = Map.of();
            if (holdoutWindow != null && !ranked.isEmpty()) {
                verifyUnchanged(snapshot, series);
                HoldoutResult holdout = rebuildOnHoldout(ranked, leaderboardSize, holdoutWindow, trainingWindow,
                        ranking, runObjective, runCandidateFactory, cache, failures);
                holdoutLeaderboard = holdout.leaderboard();
                holdoutById = holdout.byId();
                evaluationNanos += holdout.evaluationNanos();
                counters.holdoutAttempted += holdout.attempted();
                if (Thread.currentThread().isInterrupted()) {
                    reason = TerminationReason.CANCELED;
                }
            }
            verifyUnchanged(snapshot, series);
            List<RankedCandidate> trainingLeaderboard = new ArrayList<>(leaderboardSize);
            for (int i = 0; i < leaderboardSize; i++) {
                EvaluatedCandidate evaluated = ranked.get(i);
                HoldoutEvaluation holdout = holdoutById.get(evaluated.candidateId());
                Integer holdoutRank = holdout == null ? null : holdout.holdoutRank();
                Num holdoutScore = holdout == null ? null : holdout.evaluation().score();
                Num scoreDelta = holdout == null ? null : subtractScores(holdoutScore, evaluated.score());
                trainingLeaderboard.add(new RankedCandidate(evaluated.candidateId(), evaluated.parameters(), i + 1,
                        holdoutRank, evaluated.score(), holdoutScore, scoreDelta, evaluated.metrics(),
                        holdout == null ? Map.of() : holdout.evaluation().metrics()));
            }
            List<String> warnings = new ArrayList<>();
            if (reservedTopK > ranked.size()) {
                warnings.add("topK " + reservedTopK + " exceeds the " + ranked.size()
                        + " valid evaluations; leaderboard contains " + ranked.size() + " candidates");
            }
            RunCounts counts = new RunCounts(counters.proposed, counters.rejected, counters.repaired,
                    counters.duplicate, counters.cached, counters.attempted, counters.holdoutAttempted,
                    counters.successful, counters.failed,
                    budget - (int) counters.attempted - (int) counters.holdoutAttempted, engine.iterationsCompleted());
            long orchestrationNanos = System.nanoTime() - orchestrationStart - evaluationNanos;
            return new ParameterResearchReport(datasetId, executedPlan, objectiveId, trainingWindow,
                    Optional.ofNullable(holdoutWindow), reservedTopK, trainingLeaderboard, holdoutLeaderboard, reason,
                    counts, failures, evaluationNanos, orchestrationNanos, warnings);

        }

        private int resolveHoldoutBars(int totalBars) {
            int holdoutBars = 0;
            if (!Double.isNaN(holdoutFraction)) {
                holdoutBars = Math.max(1, (int) Math.round(totalBars * holdoutFraction));
            } else if (holdoutBarCount >= 0) {
                holdoutBars = holdoutBarCount;
            }
            if (holdoutBars > 0 && holdoutBars >= totalBars) {
                throw new IllegalArgumentException("holdout window of " + holdoutBars
                        + " bars must leave at least one training bar of " + totalBars);
            }
            return holdoutBars;
        }

        private ResearchWindow buildWindow(String datasetId, ResearchWindow.WindowPhase phase, int start, int end) {
            String windowId = datasetId + "|" + phase.name().toLowerCase(Locale.ROOT) + "|" + start + "|" + end;
            // 直接从包含源范围开始构建所拥有的窗口：
            // getSubSeries 需要一个独占的结束索引，当窗口在整数 MAX_VALUE 处合法结束时，该索引会溢出。类似于 getSubSeries。
            // 重建的序列重新基于索引零；原始的绝对范围保持在 ResearchWindow 上以供报告。K
            // 线是冻结的副本，其变异器被禁用，因此任何变异操作都不会破坏通过修订检查无法看到的原始数据。当终端索引被复制后，循环就会中断，这样增量就不会超过整数
            // MAX_VALUE。
            long windowLength = (long) end - start + 1;
            List<Bar> bars = new ArrayList<>((int) Math.min(windowLength, series.getBarCount()));
            for (int i = start; i <= end; i++) {
                bars.add(new UnmodifiableBar(series.getBar(i)));
                if (i == end) {
                    break;
                }
            }
            BarSeries window = new BaseBarSeriesBuilder().withName(series.getName())
                    .withNumFactory(series.numFactory())
                    .withMaxBarCount(series.getMaximumBarCount())
                    .withBeginIndex(0)
                    .withBars(bars)
                    .build();
            return new ResearchWindow(window, start, end, phase, windowId);
        }

        private ParameterSet normalizeProposal(ParameterSet proposed, BarSeries normalizerData,
                ParameterNormalizer activeNormalizer, Map<String, ParameterDomain> runDomainsByName) {
            if (activeNormalizer == null) {
                return proposed;
            }
            List<ParameterValue> values = new ArrayList<>(proposed.values().size());
            for (ParameterValue value : proposed.values()) {
                ParameterValue normalized;
                try {
                    normalized = activeNormalizer.normalize(normalizerData, value.name(), value.value());
                } catch (RuntimeException ex) {
                    return null;
                }
                // 规范化工具不得更改参数名称：重命名会导致声明的参数被别名化或重复，因此该工具会像其他规范化失败情况一样拒绝这种提议。
                if (normalized == null || !value.name().equals(normalized.name())) {
                    return null;
                }
                values.add(canonicalValue(runDomainsByName, normalized));
            }
            try {
                return new ParameterSet(values);
            } catch (RuntimeException ex) {
                return null;
            }
        }

        private static ParameterValue canonicalValue(Map<String, ParameterDomain> domainsByName, ParameterValue value) {
            ParameterDomain domain = domainsByName.get(value.name());
            if (domain == null) {
                return value;
            }
            String canonical = canonicalValueFor(domain, value.value());
            if (canonical == null || canonical.equals(value.value())) {
                return value;
            }
            return new ParameterValue(value.name(), canonical, true,
                    value.note().isBlank() ? "canonicalized" : value.note());
        }

        private static String canonicalValueFor(ParameterDomain domain, String raw) {
            if (domain instanceof ParameterDomain.IntegerDomain d) {
                try {
                    long parsed = Long.parseLong(raw);
                    if (parsed >= d.from() && parsed <= d.to() && (parsed - d.from()) % d.step() == 0L) {
                        return String.valueOf(parsed);
                    }
                    return null;
                } catch (NumberFormatException ex) {
                    return null;
                }
            }
            if (domain instanceof ParameterDomain.DecimalDomain d) {
                try {
                    double parsed = Double.parseDouble(raw);
                    if (!(parsed >= d.from() && parsed <= d.to())) {
                        return null;
                    }
                    String canonical = canonicalDecimal(parsed);
                    // 镜像 DomainSpec 的声明位置算术：最近的声明索引的规范字符串必须等于解析后值的规范字符串。索引窗口会吸收除法中的四舍五入操作，并且 ULP
                    // 以下的位序会合并。解析后的数值通过 BigDecimal.valueOf 进行转换，从而实现减法和除法运算。
                    // 在宽领域上不会无限扩展（例如
                    // [-Double.MAX_VALUE, Double.MAX_VALUE] 以 Double.MAX_VALUE 为步长递增，其中饱和的
                    // Long.MAX_VALUE 索引会覆盖 +2 窗口，并静默跳过所有声明的持仓。因此，所有语法中接受的 Double.parseDouble —
                    // 十六进制浮点常量、填充或指数形式 — 都会转换为相同的声明形式。
                    // 使用其简单的十进制拼写形式表示 id。超出引擎可枚举范围的索引不能属于已声明的持仓。声明的数值与 DomainSpec 完全匹配：
                    // 位置从 0 开始，一直到
                    // lastIndex，不会受到d.to()的限制。因此，最后一个声明的索引实际上是d.to()的别名，而之后的任何位置都超出了范围。lastIndex
                    // 是地板分解法，用于镜像处理。
                    // DomainSpec.of; longValueExact 是安全的，因为经过规范化的域已经通过了 DomainSpec.of 的验证，而
                    // DomainSpec.of 会拒绝那些 cardinality 超过 Integer.MAX_VALUE - 1 的情况。
                    long lastIndex = BigDecimal.valueOf(d.to())
                            .subtract(BigDecimal.valueOf(d.from()))
                            .divide(BigDecimal.valueOf(d.step()), 0, RoundingMode.FLOOR)
                            .longValueExact();
                    BigDecimal rawDecimal = BigDecimal.valueOf(parsed);
                    BigDecimal indexDecimal = rawDecimal.subtract(BigDecimal.valueOf(d.from()))
                            .divide(BigDecimal.valueOf(d.step()), 0, RoundingMode.HALF_UP);
                    if (indexDecimal.abs().compareTo(BigDecimal.valueOf(Long.MAX_VALUE - 2L)) > 0) {
                        return null;
                    }
                    long index = indexDecimal.longValue();
                    long upper = Math.min(index + 2, lastIndex);
                    for (long i = Math.max(0L, index - 2); i <= upper; i++) {
                        double declared = BigDecimal.valueOf(d.from())
                                .add(BigDecimal.valueOf(d.step()).multiply(BigDecimal.valueOf(i)))
                                .doubleValue();
                        if (canonicalDecimal(declared).equals(canonical)) {
                            return canonical;
                        }
                    }
                    return null;
                } catch (NumberFormatException ex) {
                    return null;
                }
            }
            if (domain instanceof ParameterDomain.BooleanDomain) {
                return "true".equals(raw) || "false".equals(raw) ? raw : null;
            }
            if (domain instanceof ParameterDomain.CategoricalDomain c) {
                return c.values().contains(raw) ? raw : null;
            }
            return null;
        }

        private EvaluatedCandidate classify(String candidateId, ParameterSet parameters, int ordinal,
                ObjectiveEvaluation outcome) {
            if (outcome.status() == ObjectiveEvaluation.Status.FAILED) {
                String reason = outcome.failureReason().isBlank() ? "objective declared failure"
                        : outcome.failureReason();
                return EvaluatedCandidate.failed(candidateId, parameters, ordinal, reason, outcome.metrics());
            }
            Num score = outcome.score();
            if (!Num.isFinite(score)) {
                // 非有限分数无法进行排序，但该候选项所报告的目标指标仍然具有诊断意义：
                // 像 FAILED 路径那样保留它们。
                return EvaluatedCandidate.failed(candidateId, parameters, ordinal, "objective score is not finite",
                        outcome.metrics());
            }
            return EvaluatedCandidate.valid(candidateId, parameters, ordinal, score, outcome.metrics());
        }

        private SearchEngine createEngine(List<DomainSpec> specs, Comparator<EvaluatedCandidate> ranking,
                Direction direction) {
            if (specs.isEmpty()) {
                throw new IllegalArgumentException("at least one parameter domain is required");
            }
            int maxIter = maxIterations == null ? -1 : maxIterations;
            int noImprovement = noImprovementIterations == null ? -1 : noImprovementIterations;
            return switch (searchPlan.kind()) {
            case GRID -> new GridSearchEngine(specs);
            case GENETIC -> new GeneticSearchEngine(specs, searchPlan.geneticSettings(), new Random(searchPlan.seed()),
                    ranking, direction, maxIter, noImprovement);
            case PARTICLE_SWARM -> new ParticleSwarmEngine(specs, searchPlan.swarmSettings(),
                    new Random(searchPlan.seed()), ranking, direction, maxIter, noImprovement);
            };
        }

        private boolean reachedTarget(Direction activeDirection, Num activeTargetScore, Num score) {
            if (!Num.isFinite(score)) {
                return false;
            }
            // compareScores 在各个工厂中保持精度不变，因此微小的小数目标永远不会因为更严格的评分标准而缩小到零（或者放大到无穷大）。
            int comparison = compareScores(score, activeTargetScore);
            return activeDirection == Direction.MAXIMIZE ? comparison >= 0 : comparison <= 0;
        }

        private HoldoutResult rebuildOnHoldout(List<EvaluatedCandidate> ranked, int leaderboardSize,
                ResearchWindow holdoutWindow, ResearchWindow trainingWindow, Comparator<EvaluatedCandidate> ranking,
                ObjectiveFunction<T> activeObjective, CandidateFactory<T> activeCandidateFactory, EvaluationCache cache,
                List<FailedEvaluation> failures) {
            List<HoldoutEvaluation> holdoutEvaluations = new ArrayList<>(leaderboardSize);
            SeriesSnapshot holdoutSnapshot = new SeriesSnapshot(holdoutWindow.series());
            // 一个具有状态信息的候选生成器可能在训练调用过程中捕获了训练窗口中的序列数据，并可以在保持期回调过程中对其进行修改。因此，在每次保持期调用时，都会重新检查训练窗口，就像保持窗口本身一样。
            SeriesSnapshot trainingSnapshot = new SeriesSnapshot(trainingWindow.series());

            Map<String, HoldoutEvaluation> byId = new LinkedHashMap<>();
            long evaluationNanos = 0L;
            long attempted = 0L;
            for (int i = 0; i < leaderboardSize; i++) {
                if (Thread.currentThread().isInterrupted()) {
                    break;
                }
                EvaluatedCandidate training = ranked.get(i);
                CacheKey key = new CacheKey(training.candidateId(), holdoutWindow.windowId());
                EvaluatedCandidate cached = cache.get(key);
                EvaluatedCandidate holdout = cached;
                if (cached == null) {
                    long evaluationStart = System.nanoTime();
                    try {
                        T candidate = activeCandidateFactory.build(holdoutWindow, training.parameters());
                        ObjectiveEvaluation outcome = activeObjective.evaluate(candidate, holdoutWindow);
                        holdout = classify(training.candidateId(), training.parameters(), i + 1, outcome);
                    } catch (RuntimeException ex) {
                        holdout = EvaluatedCandidate.failed(training.candidateId(), training.parameters(), i + 1,
                                "holdout evaluation threw " + ex.getClass().getSimpleName() + message(ex), Map.of());
                    }
                    // 在完整性检查之前关闭评估窗口：verifyUnchanged 时间属于编排时间，而非客观评估时间。
                    evaluationNanos += System.nanoTime() - evaluationStart;
                    verifyUnchanged(holdoutSnapshot, holdoutWindow.series());
                    verifyUnchanged(trainingSnapshot, trainingWindow.series());

                    cache.put(key, holdout);
                    attempted++;
                }
                if (!holdout.valid() && cached == null) {
                    failures.add(new FailedEvaluation(holdout.candidateId(), holdout.parameters(),
                            "holdout: " + holdout.failureReason(), holdout.metrics()));
                }
                if (holdout.valid()) {
                    holdoutEvaluations.add(new HoldoutEvaluation(training, holdout, i + 1, 0));
                }
            }
            holdoutEvaluations.sort((a, b) -> ranking.compare(a.evaluation(), b.evaluation()));
            List<RankedCandidate> leaderboard = new ArrayList<>(holdoutEvaluations.size());
            int rank = 1;
            for (HoldoutEvaluation evaluation : holdoutEvaluations) {
                RankedCandidate row = new RankedCandidate(evaluation.evaluation().candidateId(),
                        evaluation.evaluation().parameters(), evaluation.trainingRank(), rank,
                        evaluation.training().score(), evaluation.evaluation().score(),
                        subtractScores(evaluation.evaluation().score(), evaluation.training().score()),
                        evaluation.training().metrics(), evaluation.evaluation().metrics());
                leaderboard.add(row);
                byId.put(row.candidateId(), new HoldoutEvaluation(evaluation.training(), evaluation.evaluation(),
                        evaluation.trainingRank(), rank));
                rank++;
            }
            return new HoldoutResult(leaderboard, byId, evaluationNanos, attempted);
        }

        /**
         * 从基于价值的配置中计算出一个确定的目标指纹：声明过的领域、计划类型、预算、种子值、前K 个元素、保留量大小、目标得分、迭代限制以及引擎设置。
         *
         * <p>
         * 候选工厂、目标、验证者和规范化者都是无标识的 lambdas 函数，并且被有意排除在外。
         * </p>
         */
        private String computeObjectiveId(int holdoutBars) {
            StringJoiner joiner = new StringJoiner("|");
            joiner.add(direction.name());
            for (ParameterDomain domain : domains) {
                joiner.add(domainSpec(domain));
            }
            joiner.add(searchPlan.kind().name())
                    .add(String.valueOf(searchPlan.maxEvaluations()))
                    .add(String.valueOf(searchPlan.seed()))
                    .add(String.valueOf(topK))
                    .add(String.valueOf(holdoutBars))
                    // bigDecimalValue() 是精确的，并且与工厂无关；去除特定信息的字符串会忽略比例，因此 DoubleNum 1.0 和 DecimalNum
                    // 1 对于同一个目标值具有相同的指纹。
                    .add(targetScore == null ? "null" : targetScore.bigDecimalValue().stripTrailingZeros().toString())
                    .add(String.valueOf(maxIterations))
                    .add(String.valueOf(noImprovementIterations));
            if (searchPlan.kind() == SearchPlan.Kind.GENETIC) {
                joiner.add(String.valueOf(searchPlan.geneticSettings()));
            } else if (searchPlan.kind() == SearchPlan.Kind.PARTICLE_SWARM) {
                joiner.add(String.valueOf(searchPlan.swarmSettings()));
            }
            return shortHash(joiner.toString());
        }
    }

    /**
     * 工作流的候选阶段。
     *
     * <p>
     * 由 {@link Builder#candidate} 返回：该阶段包含候选类型
     * {@code T}，由工厂定义，是唯一一个提供目标方法（{@link #maximize}、{@link #minimize}）和
     * {@link #run()} 的工作流类型。 领域、计划、保留、保留期和回调配置方法由底层构建器负责，因此每个阶段的方法都会返回该阶段的信息。
     * </p>
     *
     * @param <T> 受 {@link Builder#candidate} 限制的候选类型
     * @since 0.24.2
     */
    public static final class CandidateStage<T> {

        private final Builder<?> builder;

        private CandidateStage(Builder<?> builder) {
            this.builder = builder;
        }

        /**
         * 通过最大化方向设置目标。
         *
         * @param objective 目标函数
         * @return 当前阶段
         * @throws NullPointerException 如果 {@code objective} 为空
         * @since 0.24.2
         */
        public CandidateStage<T> maximize(ObjectiveFunction<T> objective) {
            builder.bindObjective(Objects.requireNonNull(objective, "objective"), Direction.MAXIMIZE);
            return this;
        }

        /**
         * 通过最小化方向设置目标。
         *
         * @param objective 目标函数
         * @return 当前阶段
         * @throws NullPointerException 如果 {@code objective} 为空
         * @since 0.24.2
         */
        public CandidateStage<T> minimize(ObjectiveFunction<T> objective) {
            builder.bindObjective(Objects.requireNonNull(objective, "objective"), Direction.MINIMIZE);
            return this;
        }

        /**
         * 声明一个有序整数域；委托给 {@link Builder#integer(String, int, int)}。
         *
         * @return 当前阶段
         * @since 0.24.2
         */
        public CandidateStage<T> integer(String name, int from, int to) {
            builder.integer(name, from, to);
            return this;
        }

        /**
         * 声明一个有序整数域，并指定自定义步长；委托给 {@link Builder#integer(String, int, int, int)}。
         *
         * @return 当前阶段
         * @since 0.24.2
         */
        public CandidateStage<T> integer(String name, int from, int to, int step) {
            builder.integer(name, from, to, step);
            return this;
        }

        /**
         * 声明一个有序的十进制域；委托给 {@link Builder#decimal(String, double, double, double)}。
         *
         * @return 当前阶段
         * @since 0.24.2
         */
        public CandidateStage<T> decimal(String name, double from, double to, double step) {
            builder.decimal(name, from, to, step);
            return this;
        }

        /**
         * 声明一个双值布尔域；委托给 {@link Builder#bool(String)}。
         *
         * @return 当前阶段
         * @since 0.24.2
         */
        public CandidateStage<T> bool(String name) {
            builder.bool(name);
            return this;
        }

        /**
         * 声明一个明确的领域；委托给 {@link Builder#categorical(String, String...)}。
         *
         * @return 当前阶段
         * @since 0.24.2
         */
        public CandidateStage<T> categorical(String name, String... values) {
            builder.categorical(name, values);
            return this;
        }

        /**
         * 声明一个自定义参数域；委托给 {@link Builder#domain(ParameterDomain)}。
         *
         * @return 当前阶段
         * @since 0.24.2
         */
        public CandidateStage<T> domain(ParameterDomain domain) {
            builder.domain(domain);
            return this;
        }

        /**
         * 设定搜索计划；委托给 {@link Builder#search(SearchPlan)}。
         *
         * @return 当前阶段
         * @since 0.24.2
         */
        public CandidateStage<T> search(SearchPlan plan) {
            builder.search(plan);
            return this;
        }

        /**
         * 保留最终 K 线中给定的比例；由 {@link Builder#holdoutFraction(double)} 负责处理
         *
         * @return 当前阶段
         * @since 0.24.2
         */
        public CandidateStage<T> holdoutFraction(double fraction) {
            builder.holdoutFraction(fraction);
            return this;
        }

        /**
         * 保留给定的最终 K 线数；委托给 {@link Builder#holdoutBarCount(int)}。
         *
         * @return 当前阶段
         * @since 0.24.2
         */
        public CandidateStage<T> holdoutBarCount(int barCount) {
            builder.holdoutBarCount(barCount);
            return this;
        }

        /**
         * 设置在保留窗口期间，有多少顶级训练候选项将被重新构建； 委托给 {@link Builder#topK(int)}。
         *
         * @return 当前阶段
         * @since 0.24.2
         */
        public CandidateStage<T> topK(int topK) {
            builder.topK(topK);
            return this;
        }

        /**
         * 设置交叉参数验证器；委托给 {@link Builder#validate(CandidateValidator)}。
         *
         * @return 当前阶段
         * @since 0.24.2
         */
        public CandidateStage<T> validate(CandidateValidator validator) {
            builder.validate(validator);
            return this;
        }

        /**
         * 设置可选的值归一化器；委托给 {@link Builder#normalize(ParameterNormalizer)}。
         *
         * @return 当前阶段
         * @since 0.24.2
         */
        public CandidateStage<T> normalize(ParameterNormalizer normalizer) {
            builder.normalize(normalizer);
            return this;
        }

        /**
         * 设置一个可选的目标得分；委托给 {@link Builder#targetScore(Num)}。
         *
         * @return 当前阶段
         * @since 0.24.2
         */
        public CandidateStage<T> targetScore(Num targetScore) {
            builder.targetScore(targetScore);
            return this;
        }

        /**
         * 限制迭代次数；委托给 {@link Builder#maxIterations(int)}。
         *
         * @return 当前阶段
         * @since 0.24.2
         */
        public CandidateStage<T> maxIterations(int iterations) {
            builder.maxIterations(iterations);
            return this;
        }

        /**
         * 设置停滞容忍度；由 {@link Builder#noImprovementIterations(int)} 负责处理。
         *
         * @return 当前阶段
         * @since 0.24.2
         */
        public CandidateStage<T> noImprovementIterations(int iterations) {
            builder.noImprovementIterations(iterations);
            return this;
        }

        /**
         * 执行搜索并返回最终报告。
         *
         * @return 最终研究报告
         * @throws IllegalStateException           如果缺少必要的配置或系列为空
         * @throws ConcurrentModificationException 如果在运行过程中数据集发生了变化
         * @throws IllegalArgumentException        当预留窗口未留下任何训练用 K 线、为 topK
         *                                         预留评估次数后没有剩余训练评估预算，或所选引擎不接受声明的某个参数域时抛出
         * @since 0.24.2
         */
        public ParameterResearchReport run() {
            return builder.runInternal();
        }
    }

    /**
     * 从标准化的参数集中构建一个候选结果。
     *
     * @param <T> 候选项类型
     * @since 0.24.2
     */
    @FunctionalInterface
    public interface CandidateFactory<T> {

        /**
         * 构建一个仅限于所提供的窗口的候选对象。
         *
         * @param window     评估窗口
         * @param parameters 标准化参数集
         * @return 待评估的候选项
         * @since 0.24.2
         */
        T build(ResearchWindow window, ParameterSet parameters);
    }

    /**
     * 在一个窗口中对一名候选项进行评分。
     *
     * @param <T> 候选项类型
     * @since 0.24.2
     */
    @FunctionalInterface
    public interface ObjectiveFunction<T> {

        /**
         * 在提供的窗口时间内评估一个候选项。
         *
         * <p>
         * 通过此方法产生的 {@link RuntimeException} 被视为评估失败，并消耗预算。同样的情况也适用于返回
         * {@link ObjectiveEvaluation} 的 {@link #evaluate}，其得分为 NaN 或无限大，或者其状态为
         * {@link ObjectiveEvaluation.Status#FAILED}。
         * </p>
         *
         * @param candidate 待评估的候选项
         * @param window    评估窗口
         * @return 评估结果
         * @since 0.24.2
         */
        ObjectiveEvaluation evaluate(T candidate, ResearchWindow window);
    }

    /**
     * 一个客观评估结果
     *
     * @param score         目标得分；当状态为 {@link Status#VALID} 时所需
     * @param metrics       按名称键定的可选辅助指标
     * @param status        有效性状态
     * @param failureReason 当状态为 {@link Status#FAILED} 时，实际失败原因
     * @since 0.24.2
     */
    public record ObjectiveEvaluation(Num score, Map<String, Num> metrics, Status status, String failureReason) {

        /**
         * 客观评估的有效性状态。
         *
         * @since 0.24.2
         */
        public enum Status {
            /** 评分可用于排名。 */
            VALID,
            /** 评估无效，排名低于所有有效的评估。 */
            FAILED
        }

        /**
         * 创建经过验证的评估结果。
         *
         * @throws NullPointerException 如果 {@code status} 为 null，或者状态为
         *                              {@link Status#VALID}，且 {@code score} 为 null
         * @since 0.24.2
         */
        public ObjectiveEvaluation {
            metrics = metrics == null ? Map.of() : Map.copyOf(metrics);
            failureReason = failureReason == null ? "" : failureReason;
            Objects.requireNonNull(status, "status");
            if (status == Status.VALID) {
                Objects.requireNonNull(score, "score");
            }
        }

        /**
         * 仅使用分数创建有效的评估
         *
         * @param score 目标得分
         * @return 有效的评估
         * @since 0.24.2
         */
        public static ObjectiveEvaluation of(Num score) {
            return of(score, Map.of());
        }

        /**
         * 使用辅助指标创建有效的评估。
         *
         * @param score   目标得分
         * @param metrics 辅助指标
         * @return 有效的评估
         * @since 0.24.2
         */
        public static ObjectiveEvaluation of(Num score, Map<String, Num> metrics) {
            return new ObjectiveEvaluation(score, metrics, Status.VALID, "");
        }

        /**
         * 以事实原因说明评估失败的情况。
         *
         * @param reason 失败原因
         * @return 失败评估
         * @since 0.24.2
         */
        public static ObjectiveEvaluation failed(String reason) {
            return failed(reason, Map.of());
        }

        /**
         * 以“事实原因”和“指标”为理由，创建了一个失败的评估。
         *
         * @param reason  失败原因
         * @param metrics 辅助指标
         * @return 失败评估
         * @since 0.24.2
         */
        public static ObjectiveEvaluation failed(String reason, Map<String, Num> metrics) {
            return new ObjectiveEvaluation(null, metrics, Status.FAILED, Objects.requireNonNull(reason, "reason"));
        }
    }

    /**
     * 交叉参数验证回调。
     *
     * @since 0.24.2
     */
    @FunctionalInterface
    public interface CandidateValidator {

        /**
         * 通过抛出一个带有事实原因的 {@link RuntimeException} 来接受或拒绝一个标准化的参数集。
         *
         * @param parameters 标准化参数集
         * @since 0.24.2
         */
        void validate(ParameterSet parameters);

        /**
         * 返回一个验证器，该验证器接受所有参数设置。
         *
         * @return 无操作验证器
         * @since 0.24.2
         */
        static CandidateValidator acceptAll() {
            return parameters -> {
                // 无操作
            };
        }
    }

    /**
     * 规范一个拟议的参数值。
     *
     * @since 0.24.2
     */
    @FunctionalInterface
    public interface ParameterNormalizer {

        /**
         * 对某个提议值进行标准化处理。
         *
         * <p>
         * 使用此方法抛出的 {@link RuntimeException} 会拒绝整个提案，而不会消耗评估预算；返回 {@code null} 或
         * {@link ParameterValue} 也是如此，因为其 {@link ParameterValue#name()} 与 {@code name}
         * 不同。 返回一个 {@link ParameterValue}，其 {@link ParameterValue#normalized()} 为
         * {@code true}，记录了一个修复操作。 缓存标识和报告的 {@link RankedCandidate#candidateId()}
         * 是从标准化值中得出的，而 {@link RankedCandidate#parameters()}
         * 也包含它们；原始提案标识仅用于内部将结果链接到提出该提案的引擎。
         * 与相同规范值相关的不同原始提案最终会合并为同一个候选方案：第一次评估中获胜的提案会被保留，后续的提案则从缓存中提供。
         * 修复后的候选项仍然排在未修复的、得分相同的候选项之下，而修复过程则通过 {@link ParameterValue#normalized()} 和
         * {@link ParameterSet#repairs()} 进行报告。
         * </p>
         *
         * <p>
         * 将解析到参数 {@link ParameterDomain}
         * 的声明位置的值重新规范到该位置的规范字符串上，然后再进行缓存或报告（例如，在整数域中，{@code "05"} 变为 {@code "5"}）：返回值的
         * {@code normalized} 标志被强制设置为 {@code true}，而 {@link ParameterValue#note()}
         * 在不存在时则被设置为 {@code "canonicalized"}。
         * 即使规范化器输出可解析的非规范形式，这些保持相等的逻辑值仍被存储在同一缓存标识下。那些无法解析到声明位置的数值（域外修复）则保持原样；它们的原始字符串标识不会与任何引擎提案发生冲突。
         * </p>
         *
         * @param series 搜索的数据集，仅限于配置为 holdout 验证模式时的训练窗口。
         * @param name   参数名
         * @param value  提议的规范值
         * @return 标准化值
         * @since 0.24.2
         */
        ParameterValue normalize(BarSeries series, String name, String value);
    }

    /**
     * 用于生成候选空间的类型化参数域。
     *
     * @since 0.24.2
     */
    public sealed interface ParameterDomain permits ParameterDomain.IntegerDomain, ParameterDomain.DecimalDomain,
            ParameterDomain.BooleanDomain, ParameterDomain.CategoricalDomain {

        /**
         * @return 参数名
         * @since 0.24.2
         */
        String name();

        /**
         * 创建一个包含整数域，并具有固定的步长。
         *
         * @param name 参数名
         * @param from 包含性下限
         * @param to   包含性上限
         * @return 整数域
         * @throws IllegalArgumentException 如果区间无效
         * @since 0.24.2
         */
        static IntegerDomain integer(String name, int from, int to) {
            return integer(name, from, to, 1);
        }

        /**
         * 创建一个包含整数的领域。
         *
         * @param name 参数名
         * @param from 包含性下限
         * @param to   包含性上限
         * @param step 正增量
         * @return 整数域
         * @throws IllegalArgumentException 如果区间无效
         * @since 0.24.2
         */
        static IntegerDomain integer(String name, int from, int to, int step) {
            return new IntegerDomain(name, from, to, step);
        }

        /**
         * 创建一个包含小数的领域。
         *
         * @param name 参数名
         * @param from 包含性下限
         * @param to   包含性上限
         * @param step 正增量
         * @return 小数域。
         * @throws IllegalArgumentException 如果区间无效
         * @since 0.24.2
         */
        static DecimalDomain decimal(String name, double from, double to, double step) {
            return new DecimalDomain(name, from, to, step);
        }

        /**
         * 创建布尔域。
         *
         * @param name 参数名
         * @return 布尔域。
         * @since 0.24.2
         */
        static BooleanDomain bool(String name) {
            return new BooleanDomain(name);
        }

        /**
         * 创建分类域。
         *
         * @param name   参数名
         * @param values 有序分类值
         * @return 分类领域
         * @throws IllegalArgumentException 如果数值无效
         * @since 0.24.2
         */
        static CategoricalDomain categorical(String name, String... values) {
            return new CategoricalDomain(name, List.of(values));
        }

        /**
         * 创建分类域。
         *
         * @param name   参数名
         * @param values 有序分类值
         * @return 分类领域
         * @throws IllegalArgumentException 如果数值无效
         * @since 0.24.2
         */
        static CategoricalDomain categorical(String name, List<String> values) {
            return new CategoricalDomain(name, values);
        }

        /**
         * 有序的包含性整数域
         *
         * @param name 参数名
         * @param from 包含性下限
         * @param to   包含性上限
         * @param step 正增量
         * @since 0.24.2
         */
        record IntegerDomain(String name, int from, int to, int step) implements ParameterDomain {

            /**
             * 创建已验证的整数域。
             *
             * @throws IllegalArgumentException 如果名称为空，则步骤不为正，或 {@code from > to}
             * @since 0.24.2
             */
            public IntegerDomain {
                if (name == null || name.isBlank()) {
                    throw new IllegalArgumentException("name cannot be blank");
                }
                if (step <= 0) {
                    throw new IllegalArgumentException("step must be positive");
                }
                if (from > to) {
                    throw new IllegalArgumentException("from cannot be greater than to");
                }
            }
        }

        /**
         * 有序的包含性十进制域
         *
         * @param name 参数名
         * @param from 包含性下限
         * @param to   包含性上限
         * @param step 正增量
         * @since 0.24.2
         */
        record DecimalDomain(String name, double from, double to, double step) implements ParameterDomain {

            /**
             * 创建已验证的小数域。
             *
             * @throws IllegalArgumentException 如果名称为空，任何约束都不明确，步长不为正，或者 {@code from > to}
             * @since 0.24.2
             */
            public DecimalDomain {
                if (name == null || name.isBlank()) {
                    throw new IllegalArgumentException("name cannot be blank");
                }
                if (!Double.isFinite(from) || !Double.isFinite(to) || !Double.isFinite(step)) {
                    throw new IllegalArgumentException("decimal domain bounds must be finite");
                }
                if (step <= 0d) {
                    throw new IllegalArgumentException("step must be positive");
                }
                if (from > to) {
                    throw new IllegalArgumentException("from cannot be greater than to");
                }
            }
        }

        /**
         * 布尔域，规范值为 {@code "false"} 和 {@code "true"}。
         *
         * @param name 参数名
         * @since 0.24.2
         */
        record BooleanDomain(String name) implements ParameterDomain {

            /**
             * 创建一个经过验证的布尔域。
             *
             * @throws IllegalArgumentException 如果名称为空
             * @since 0.24.2
             */
            public BooleanDomain {
                if (name == null || name.isBlank()) {
                    throw new IllegalArgumentException("name cannot be blank");
                }
            }
        }

        /**
         * 对有序的常量值进行分类处理。
         *
         * @param name   参数名
         * @param values 有序分类值
         * @since 0.24.2
         */
        record CategoricalDomain(String name, List<String> values) implements ParameterDomain {

            /**
             * 创建经过验证的分类领域。
             *
             * @throws IllegalArgumentException 如果名称为空或值为空，或者包含空白项或重复的文字
             * @since 0.24.2
             */
            public CategoricalDomain {
                if (name == null || name.isBlank()) {
                    throw new IllegalArgumentException("name cannot be blank");
                }
                if (values == null || values.isEmpty()) {
                    throw new IllegalArgumentException("values cannot be empty");
                }
                for (String value : values) {
                    if (value == null || value.isBlank()) {
                        throw new IllegalArgumentException("values cannot contain blank entries");
                    }
                }
                if (new LinkedHashSet<>(values).size() != values.size()) {
                    throw new IllegalArgumentException("values cannot contain duplicates");
                }
                values = List.copyOf(values);
            }
        }
    }

    /**
     * 一个规范参数值。
     *
     * @param name       参数名
     * @param value      标准值
     * @param normalized 归一化器是否修复了提议的值
     * @param note       修理通知
     * @since 0.24.2
     */
    public record ParameterValue(String name, String value, boolean normalized, String note) {

        /**
         * 创建一个经过验证的参数值。
         *
         * @throws IllegalArgumentException 如果名称或值为空
         * @since 0.24.2
         */
        public ParameterValue {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("name cannot be blank");
            }
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("value cannot be blank");
            }
            note = note == null ? "" : note;
        }
    }

    /**
     * 请避免使用稳定的-id 分隔符，以确保规范标记具有明确的含义。
     */
    static String escapeToken(String token) {
        StringBuilder builder = new StringBuilder(token.length());
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            switch (c) {
            case '\\' -> builder.append("\\\\");
            case '|' -> builder.append("\\|");
            case '=' -> builder.append("\\=");
            default -> builder.append(c);
            }
        }
        return builder.toString();
    }

    /**
     * 由提案注册（{@link ParameterSet#stableId()}）和引擎查找（{@link SearchEngine#canonicalId(int[])}）共同使用的标准
     * {@code name=value} 令牌；两种格式必须保持字节一致。
     *
     * @param name  逃逸参数名称
     * @param value 逃逸的规范值
     * @return 逃逸的 name-value 标记
     */
    static String canonicalToken(String name, String value) {
        return escapeToken(name) + "=" + escapeToken(value);
    }

    /**
     * 有序的规范化参数集
     *
     * @param values 按声明顺序的规范值。
     * @since 0.24.2
     */
    public record ParameterSet(List<ParameterValue> values) {

        /**
         * 创建了一个经过验证的参数集
         *
         * @throws IllegalArgumentException 如果值为空或包含重复的名称，则不进行处理。
         * @since 0.24.2
         */
        public ParameterSet {
            values = List.copyOf(Objects.requireNonNull(values, "values"));
            if (values.isEmpty()) {
                throw new IllegalArgumentException("values cannot be empty");
            }
            Set<String> names = new LinkedHashSet<>();
            for (ParameterValue value : values) {
                Objects.requireNonNull(value, "values cannot contain null entries");
                if (!names.add(value.name())) {
                    throw new IllegalArgumentException("Duplicate parameter name: " + value.name());
                }
            }
        }

        /**
         * 返回参数的规范值。
         *
         * @param name 参数名
         * @return 标准值
         * @throws IllegalArgumentException 如果参数未知
         * @since 0.24.2
         */
        public String value(String name) {
            for (ParameterValue value : values) {
                if (value.name().equals(name)) {
                    return value.value();
                }
            }
            throw new IllegalArgumentException("Unknown parameter: " + name);
        }

        /**
         * 返回解析为整数的参数值。
         *
         * @param name 参数名
         * @return 整数值
         * @throws IllegalArgumentException 如果参数未知或非整数
         * @since 0.24.2
         */
        public int intValue(String name) {
            String canonical = value(name);
            try {
                return Integer.parseInt(canonical);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Parameter '" + name + "' is not an integer: " + canonical, ex);
            }
        }

        /**
         * 返回解析为十进制数的参数值。
         *
         * @param name 参数名
         * @return decimals 值
         * @throws IllegalArgumentException 如果参数未知或不是小数形式
         * @since 0.24.2
         */
        public double decimalValue(String name) {
            String canonical = value(name);
            try {
                return Double.parseDouble(canonical);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Parameter '" + name + "' is not a decimal: " + canonical, ex);
            }
        }

        /**
         * 返回解析为布尔值的参数值。
         *
         * @param name 参数名
         * @return 布尔值
         * @throws IllegalArgumentException 如果参数未知，或者既不是 {@code "true"} 也不是
         *                                  {@code "false"}
         * @since 0.24.2
         */
        public boolean booleanValue(String name) {
            String canonical = value(name);
            if ("true".equals(canonical)) {
                return true;
            }
            if ("false".equals(canonical)) {
                return false;
            }
            throw new IllegalArgumentException("Parameter '" + name + "' is not a boolean: " + canonical);
        }

        /**
         * 将参数值以分类文字的形式返回。
         *
         * @param name 参数名
         * @return 分类值
         * @throws IllegalArgumentException 如果参数未知
         * @since 0.24.2
         */
        public String categoricalValue(String name) {
            return value(name);
        }

        /**
         * 返回此集合中已修复（标准化）的值的数量。
         *
         * @return 修复次数
         * @since 0.24.2
         */
        public int repairCount() {
            int count = 0;
            for (ParameterValue value : values) {
                if (value.normalized()) {
                    count++;
                }
            }
            return count;
        }

        /**
         * 返回按名称键定的修复值。
         *
         * @return 不可修改的修复地图，当没有任何东西被修复时为空
         * @since 0.24.2
         */
        public Map<String, String> repairs() {
            Map<String, String> repairs = new LinkedHashMap<>();
            for (ParameterValue value : values) {
                if (value.normalized()) {
                    repairs.put(value.name(), value.note());
                }
            }
            return Collections.unmodifiableMap(repairs);
        }

        /**
         * 根据规范值返回一个稳定的候选标识符。
         *
         * <p>
         * 名称/值标记需要转义，以确保 ID 具有明确的含义且不会发生冲突，即使值中包含分隔符（{@code |}、{@code =}）也是如此。
         * </p>
         *
         * @return 稳定 ID
         * @since 0.24.2
         */
        public String stableId() {
            StringJoiner joiner = new StringJoiner("|");
            for (ParameterValue value : values) {
                joiner.add(ParameterResearch.canonicalToken(value.name(), value.value()));
            }
            return joiner.toString();
        }

    }

    /**
     * 在一个数据集上的评估窗口。
     *
     * <p>
     * 窗口序列是一个新的 {@link BaseBarSeries}，由只读的 K 线包装器支持：目标在多次评估中都会得到相同的 K 线，而任何试图修改 K
     * 线的尝试都会失败，而不是破坏原始序列。
     * </p>
     *
     * @param series     仅限于这个窗口内的 K 线，由只读的 K 线包装器支持。
     * @param startIndex 原始序列的包含起始索引
     * @param endIndex   原始序列中的包含性结束索引
     * @param phase      窗口阶段
     * @param windowId   稳定的窗口标识符
     * @since 0.24.2
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "the window series is a fresh "
            + "per-window series created solely for objective access; the workflow never mutates it")
    public record ResearchWindow(BarSeries series, int startIndex, int endIndex, WindowPhase phase, String windowId) {

        /**
         * 窗口阶段。
         *
         * @since 0.24.2
         */
        public enum WindowPhase {
            /** 候选项选拔窗口。 */
            TRAINING,
            /** 独立的验证窗口。 */
            HOLDOUT,
            /** 预留用于“滚动前推 folds”操作；当前工作流不会生成此结果。 */
            FOLD
        }

        /**
         * 创建一个经过验证的研究窗口。
         *
         * @throws NullPointerException     如果 {@code series}、{@code phase} 或
         *                                  {@code windowId} 为空
         * @throws IllegalArgumentException 如果指数出现倒挂，windowId 为空，或者子序列的 K 线数量与指数范围不符
         * @since 0.24.2
         */
        public ResearchWindow {
            Objects.requireNonNull(series, "series");
            Objects.requireNonNull(phase, "phase");
            if (windowId == null || windowId.isBlank()) {
                throw new IllegalArgumentException("windowId cannot be blank");
            }
            if (startIndex > endIndex) {
                throw new IllegalArgumentException("startIndex cannot be greater than endIndex");
            }
            long range = (long) endIndex - (long) startIndex + 1L;
            if (series.getBarCount() != range) {
                throw new IllegalArgumentException("series bar count must match the window index range, but was "
                        + series.getBarCount() + " for [" + startIndex + ", " + endIndex + "]");
            }
        }

        /**
         * @return 窗口中的 K 线数量
         * @since 0.24.2
         */
        public int barCount() {
            return (int) ((long) endIndex - startIndex + 1L);
        }
    }

    /**
     * 搜索计划：引擎类型、精确的评估预算、种子以及引擎设置。
     *
     * @param maxEvaluations  在训练和保留阶段，针对每个独特目标的评估的精确预算；不得超过
     *                        {@link #MAX_RETAINED_EVALUATIONS}，因为每个评估都会被保留用于报告。配置的保留窗口在运行时为保留重建保留了
     *                        {@code topK} 的预算。
     * @param seed            运行本地种子以启动随机性引擎；被网格搜索忽略
     * @param geneticSettings 遗传算法设置；{@link Kind#GENETIC} 所需
     * @param swarmSettings   粒子群设置；适用于 {@link Kind#PARTICLE_SWARM}
     * @since 0.24.2
     */
    public record SearchPlan(Kind kind, int maxEvaluations, long seed, GeneticSettings geneticSettings,
            SwarmSettings swarmSettings) {

        /**
         * 引擎类型
         *
         * @since 0.24.2
         */
        public enum Kind {
            /** 确定性笛卡尔积搜索。 */
            GRID,
            /** 遗传算法搜索。 */
            GENETIC,
            /** 在有限的数字维度上进行粒子群搜索。 */
            PARTICLE_SWARM
        }

        /**
         * 创建经过验证的搜索计划。
         *
         * @throws NullPointerException     如果 {@code kind} 为 null，或者缺少所需的设置记录
         * @throws IllegalArgumentException 如果 {@code maxEvaluations <= 0}，如果它超过
         *                                  {@link #MAX_RETAINED_EVALUATIONS}，或者如果存在所选引擎从未读取的种子或设置值
         * @since 0.24.2
         */
        public SearchPlan {
            Objects.requireNonNull(kind, "kind");
            if (kind == Kind.GRID) {
                if (seed != 0L) {
                    throw new IllegalArgumentException("seed is not used by a grid search plan");
                }
                if (geneticSettings != null) {
                    throw new IllegalArgumentException("geneticSettings are not used by a grid search plan");
                }
                if (swarmSettings != null) {
                    throw new IllegalArgumentException("swarmSettings are not used by a grid search plan");
                }
            } else if (kind == Kind.GENETIC) {
                Objects.requireNonNull(geneticSettings, "geneticSettings are required for a genetic search plan");
                if (swarmSettings != null) {
                    throw new IllegalArgumentException("swarmSettings are not used by a genetic search plan");
                }
            } else {
                Objects.requireNonNull(swarmSettings, "swarmSettings are required for a particle-swarm search plan");
                if (geneticSettings != null) {
                    throw new IllegalArgumentException("geneticSettings are not used by a particle-swarm search plan");
                }
            }
            if (maxEvaluations <= 0) {
                throw new IllegalArgumentException("maxEvaluations must be > 0");
            }
            if (maxEvaluations > MAX_RETAINED_EVALUATIONS) {
                throw new IllegalArgumentException("search plan may evaluate up to " + maxEvaluations
                        + " candidates, which exceeds the retained-evaluation limit of " + MAX_RETAINED_EVALUATIONS
                        + "; every evaluated candidate is retained for the report, so split the search into"
                        + " multiple runs instead of raising the budget");
            }
        }

        /**
         * 创建网格计划
         *
         * @param maxEvaluations 精确的评估预算
         * @return 网格计划
         * @since 0.24.2
         */
        public static SearchPlan grid(int maxEvaluations) {
            return new SearchPlan(Kind.GRID, maxEvaluations, 0L, null, null);
        }

        /**
         * 使用默认设置创建遗传计划
         *
         * @param maxEvaluations 精确的评估预算
         * @param seed           运行本地种子
         * @return 遗传计划
         * @since 0.24.2
         */
        public static SearchPlan genetic(int maxEvaluations, long seed) {
            return new SearchPlan(Kind.GENETIC, maxEvaluations, seed, GeneticSettings.defaults(), null);
        }

        /**
         * 创建具有明确设置的遗传计划。
         *
         * @param maxEvaluations 精确的评估预算
         * @param seed           运行本地种子
         * @param settings       遗传算法设置。
         * @return 遗传计划
         * @since 0.24.2
         */
        public static SearchPlan genetic(int maxEvaluations, long seed, GeneticSettings settings) {
            return new SearchPlan(Kind.GENETIC, maxEvaluations, seed, settings, null);
        }

        /**
         * 创建具有默认设置的粒子群计划。
         *
         * @param maxEvaluations 精确的评估预算
         * @param seed           运行本地种子
         * @return 粒子群计划
         * @since 0.24.2
         */
        public static SearchPlan particleSwarm(int maxEvaluations, long seed) {
            return new SearchPlan(Kind.PARTICLE_SWARM, maxEvaluations, seed, null, SwarmSettings.defaults());
        }

        /**
         * 创建一个具有明确设置的粒子群计划。
         *
         * @param maxEvaluations 精确的评估预算
         * @param seed           运行本地种子
         * @param settings       粒子群设置
         * @return 粒子群计划
         * @since 0.24.2
         */
        public static SearchPlan particleSwarm(int maxEvaluations, long seed, SwarmSettings settings) {
            return new SearchPlan(Kind.PARTICLE_SWARM, maxEvaluations, seed, null, settings);
        }
    }

    /**
     * 遗传算法设置。
     *
     * @param populationSize 每代个体数量
     * @param elitismCount   未复制的最佳个体数量
     * @param tournamentSize 用于选择父代对象的锦标赛选择规模
     * @param crossoverRate  每个维度重新组合的概率；交叉的维度以相等的概率从任一亲本获取其等位基因，而非交叉的维度则继承第一个亲本的等位基因
     * @param mutationRate   每个维度的突变概率
     * @since 0.24.2
     */
    public record GeneticSettings(int populationSize, int elitismCount, int tournamentSize, double crossoverRate,
            double mutationRate) {

        /**
         * 创建经过验证的遗传设置。
         *
         * @throws IllegalArgumentException 如果任何约束被违反
         * @since 0.24.2
         */
        public GeneticSettings {
            if (populationSize < 2) {
                throw new IllegalArgumentException("populationSize must be >= 2");
            }
            if (populationSize > SearchEngine.MAX_COHORT_SIZE) {
                throw new IllegalArgumentException("populationSize must be <= " + SearchEngine.MAX_COHORT_SIZE);
            }
            if (elitismCount < 0 || elitismCount >= populationSize) {
                throw new IllegalArgumentException("elitismCount must be in [0, populationSize)");
            }
            if (tournamentSize < 2 || tournamentSize > populationSize) {
                throw new IllegalArgumentException("tournamentSize must be in [2, populationSize]");
            }
            if (!Double.isFinite(crossoverRate) || crossoverRate < 0d || crossoverRate > 1d) {
                throw new IllegalArgumentException("crossoverRate must be in [0, 1]");
            }
            if (!Double.isFinite(mutationRate) || mutationRate < 0d || mutationRate > 1d) {
                throw new IllegalArgumentException("mutationRate must be in [0, 1]");
            }
        }

        /**
         * 返回保守的默认设置：种群大小 50，精英主义 2，锦标赛 5，交叉点 0.9，变异率 0.1。
         *
         * @return 默认设置
         * @since 0.24.2
         */
        public static GeneticSettings defaults() {
            return new GeneticSettings(50, 2, 5, 0.9, 0.1);
        }
    }

    /**
     * 粒子群设置
     *
     * @param swarmSize           粒子数量
     * @param inertiaWeight       速度保留权重
     * @param cognitiveWeight     个人最佳吸引力权重
     * @param socialWeight        全球最佳吸引力权重
     * @param velocityClampFactor 速度以维度范围的小数形式表示
     * @since 0.24.2
     */
    public record SwarmSettings(int swarmSize, double inertiaWeight, double cognitiveWeight, double socialWeight,
            double velocityClampFactor) {

        /**
         * 创建经过验证的群体设置
         *
         * @throws IllegalArgumentException 如果任何约束被违反
         * @since 0.24.2
         */
        public SwarmSettings {
            if (swarmSize < 2) {
                throw new IllegalArgumentException("swarmSize must be >= 2");
            }
            if (swarmSize > SearchEngine.MAX_COHORT_SIZE) {
                throw new IllegalArgumentException("swarmSize must be <= " + SearchEngine.MAX_COHORT_SIZE);
            }
            if (!Double.isFinite(inertiaWeight) || inertiaWeight < 0d || inertiaWeight > 1d) {
                throw new IllegalArgumentException("inertiaWeight must be in [0, 1]");
            }
            if (!Double.isFinite(cognitiveWeight) || cognitiveWeight < 0d) {
                throw new IllegalArgumentException("cognitiveWeight must be >= 0");
            }
            if (!Double.isFinite(socialWeight) || socialWeight < 0d) {
                throw new IllegalArgumentException("socialWeight must be >= 0");
            }
            if (!Double.isFinite(velocityClampFactor) || velocityClampFactor <= 0d) {
                throw new IllegalArgumentException("velocityClampFactor must be > 0");
            }
        }

        /**
         * 返回经典的 Clerc-Kennedy 默认值：群体规模 50，惯性 0.7298，认知与社会权重 1.49618，速度限制因子 0.2。
         *
         * @return 默认设置
         * @since 0.24.2
         */
        public static SwarmSettings defaults() {
            return new SwarmSettings(50, 0.7298, 1.49618, 1.49618, 0.2);
        }
    }

    /**
     * 搜索终止的原因。
     *
     * @since 0.24.2
     */
    public enum TerminationReason {
        /** 网格搜索遍历了整个已声明空间。 */
        SEARCH_SPACE_EXHAUSTED,
        /**
         * 训练搜索在资源耗尽之前就消耗了它的评估部分——即预算减去保留储备——在启用保留验证且有效训练候选项少于 {@code topK}
         * 的情况下，无法运行的保留点将反映在 {@link RunCounts#budgetRemaining()} 中。
         */
        EVALUATION_BUDGET_EXHAUSTED,
        /** 已达到配置的迭代限制 */
        ITERATION_LIMIT,
        /**
         * 在搜索空间或预算结束之前，该流程处理了 {@code MAX_PROPOSALS_PER_RUN}
         * 个提案，这些提案可以推进搜索过程——包括被拒绝的提案、缓存中存储的新原始 ID，以及新评估的提案，因为被拒绝的提案不会消耗评估预算。
         * 每个提案事件都会收取上限费用，同时还会包括已经提出的原始提案的重新提案（如基因精英槽位、群体重新投影），因为每个重新提案都会重新调用正常化器和验证器，并为此回调工作支付费用。
         */
        PROPOSAL_LIMIT_EXCEEDED,
        /** 有效的评估达到了配置的目标分数。 */
        TARGET_SCORE_REACHED,
        /**
         * 在设定的迭代次数后，最佳得分停滞不前，或者引擎无法提出新的候选方案，因为之前已经有一些候选方案被提出。
         */
        NO_IMPROVEMENT,
        /**
         * 在提案批次或候选评估之间，这一流程被中断了。
         */
        CANCELED,
        /** 搜索没有找到任何一个有效的评估结果。 */
        NO_VALID_CANDIDATES
    }

    /**
     * 运行级别计数。
     *
     * @param proposed            处理的提案
     * @param rejected            被规范化器或验证器拒绝的提案。
     * @param repaired            至少有一个已修复值的提案
     * @param duplicate           在评估后再次看到重复的提案。
     * @param cached              评估侧缓存命中次数。
     * @param attempted           独特的训练窗口目标评估
     * @param holdoutAttempted    保留窗口目标评估；未配置保留窗口时值为 0。
     * @param successful          训练评估具有有效分数；保留测试结果，通过
     *                            {@link ParameterResearchReport#holdoutLeaderboard()}
     *                            进行报告
     * @param failed              训练评估中存在无效得分； 排除掉未成功的持有情况，并通过
     *                            {@link ParameterResearchReport#failedEvaluations()}
     *                            进行报告。
     * @param budgetRemaining     在训练和保留阶段中未使用的评估预算，包括那些在有效训练候选项少于 {@code topK}
     *                            时无法运行的预留保留点
     * @param iterationsCompleted 引擎已完成的迭代次数（网格搜索为 0 次）。
     * @since 0.24.2
     */
    public record RunCounts(long proposed, long rejected, long repaired, long duplicate, long cached, long attempted,
            long holdoutAttempted, long successful, long failed, int budgetRemaining, int iterationsCompleted) {

        /**
         * 创建经过验证的运行计数。
         *
         * @throws IllegalArgumentException 如果任何计数为负数
         * @since 0.24.2
         */
        public RunCounts {
            if (proposed < 0 || rejected < 0 || repaired < 0 || duplicate < 0 || cached < 0 || attempted < 0
                    || holdoutAttempted < 0 || successful < 0 || failed < 0 || budgetRemaining < 0
                    || iterationsCompleted < 0) {
                throw new IllegalArgumentException("run counts cannot be negative");
            }
        }
    }

    /**
     * 在训练和保留样本排行榜上，有一个排名候选项。
     *
     * @param candidateId     稳定候选 ID
     * @param parameters      标准化参数集
     * @param trainingRank    基于 1 的训练排行榜
     * @param holdoutRank     1-based holdout 排行榜排名，或者当候选项不在 holdout 排行榜上时，使用
     *                        {@code null}。
     * @param trainingScore   训练目标得分
     * @param holdoutScore    保留对象的目标得分，或当不存在时采用 {@code null}
     * @param scoreDelta      {@code holdoutScore - trainingScore}，或
     *                        {@code null}（当不存在时）
     * @param trainingMetrics 训练辅助指标。
     * @param holdoutMetrics  保留样本辅助指标，缺失时为空
     * @since 0.24.2
     */
    public record RankedCandidate(String candidateId, ParameterSet parameters, int trainingRank, Integer holdoutRank,
            Num trainingScore, Num holdoutScore, Num scoreDelta, Map<String, Num> trainingMetrics,
            Map<String, Num> holdoutMetrics) {

        /**
         * 创建一个经过验证的排名候选项，包含防御性指标副本。
         *
         * @since 0.24.2
         */
        public RankedCandidate {
            Objects.requireNonNull(candidateId, "candidateId");
            Objects.requireNonNull(parameters, "parameters");
            Objects.requireNonNull(trainingScore, "trainingScore");
            if (trainingRank < 1) {
                throw new IllegalArgumentException("trainingRank must be >= 1");
            }
            if (holdoutRank != null && holdoutRank < 1) {
                throw new IllegalArgumentException("holdoutRank must be >= 1 when present");
            }
            if ((holdoutRank == null) != (holdoutScore == null)) {
                throw new IllegalArgumentException("holdoutRank and holdoutScore must be present together");
            }
            if (holdoutScore != null && scoreDelta == null) {
                throw new IllegalArgumentException("scoreDelta is required when a holdout score is present");
            }
            if (!candidateId.equals(parameters.stableId())) {
                throw new IllegalArgumentException("candidateId must match parameters.stableId()");
            }
            trainingMetrics = trainingMetrics == null ? Map.of() : Map.copyOf(trainingMetrics);
            holdoutMetrics = holdoutMetrics == null ? Map.of() : Map.copyOf(holdoutMetrics);
        }
    }

    /**
     * 报告诊断中保留了一个无效的评估
     *
     * @param candidateId 稳定候选 ID
     * @param parameters  标准化参数集
     * @param reason      实际失败原因
     * @param metrics     目标所报告的指标，或者在没有报告任何指标的情况下为空
     * @since 0.24.2
     */
    public record FailedEvaluation(String candidateId, ParameterSet parameters, String reason,
            Map<String, Num> metrics) {

        /**
         * 创建一个经过验证的失败评估行，并包含防御性副本。
         *
         * @since 0.24.2
         */
        public FailedEvaluation {
            if (candidateId == null || candidateId.isBlank()) {
                throw new IllegalArgumentException("candidateId cannot be blank");
            }
            Objects.requireNonNull(parameters, "parameters");
            reason = reason == null ? "" : reason;
            metrics = metrics == null ? Map.of() : Map.copyOf(metrics);
        }
    }

    /**
     * 最终参数研究报告。
     *
     * @param datasetId                 数据集标识符
     * @param searchPlan                已执行的搜索计划
     * @param objectiveId               基于价值设定目标配置的决定性特征；基于λ的工厂被排除在外
     * @param trainingWindow            训练窗口
     * @param holdoutWindow             如果未配置保留期，则保留期为空
     * @param topK                      请求的排行榜大小。
     * @param trainingLeaderboard       排名训练候选项，最多 {@code topK} 个
     * @param holdoutLeaderboard        独立排名的候补候选项
     * @param terminationReason         为什么搜索终止了
     * @param counts                    运行级别计数
     * @param failedEvaluations         保留用于诊断的无效评估，包括保留阶段失败
     * @param elapsedEvaluationNanos    在候选工厂和目标内花费的纳秒数
     * @param elapsedOrchestrationNanos 在生成、验证、排名以及保持待处理状态的过程中所花费的纳秒数
     * @param warnings                  运行警告
     * @since 0.24.2
     */
    public record ParameterResearchReport(String datasetId, SearchPlan searchPlan, String objectiveId,
            ResearchWindow trainingWindow, Optional<ResearchWindow> holdoutWindow, int topK,
            List<RankedCandidate> trainingLeaderboard, List<RankedCandidate> holdoutLeaderboard,
            TerminationReason terminationReason, RunCounts counts, List<FailedEvaluation> failedEvaluations,
            long elapsedEvaluationNanos, long elapsedOrchestrationNanos, List<String> warnings) {

        /**
         * 创建具有防御性副本的已验证报告。
         *
         * @since 0.24.2
         */
        public ParameterResearchReport {
            if (datasetId == null || datasetId.isBlank()) {
                throw new IllegalArgumentException("datasetId cannot be blank");
            }
            Objects.requireNonNull(searchPlan, "searchPlan");
            if (objectiveId == null || objectiveId.isBlank()) {
                throw new IllegalArgumentException("objectiveId cannot be blank");
            }
            Objects.requireNonNull(trainingWindow, "trainingWindow");
            holdoutWindow = holdoutWindow == null ? Optional.empty() : holdoutWindow;
            Objects.requireNonNull(terminationReason, "terminationReason");
            Objects.requireNonNull(counts, "counts");
            if (topK < 1) {
                throw new IllegalArgumentException("topK must be >= 1");
            }
            trainingLeaderboard = List.copyOf(trainingLeaderboard);
            holdoutLeaderboard = List.copyOf(holdoutLeaderboard);
            failedEvaluations = List.copyOf(failedEvaluations);
            warnings = List.copyOf(warnings);
            if (trainingLeaderboard.size() > topK) {
                throw new IllegalArgumentException("training leaderboard cannot exceed topK");
            }
            for (int i = 0; i < trainingLeaderboard.size(); i++) {
                if (trainingLeaderboard.get(i).trainingRank() != i + 1) {
                    throw new IllegalArgumentException("training leaderboard ranks must be sequential starting at 1");
                }
            }
            if (holdoutLeaderboard.size() > topK) {
                throw new IllegalArgumentException("holdout leaderboard cannot exceed topK");
            }
            for (int i = 0; i < holdoutLeaderboard.size(); i++) {
                if (holdoutLeaderboard.get(i).holdoutRank() == null
                        || holdoutLeaderboard.get(i).holdoutRank() != i + 1) {
                    throw new IllegalArgumentException("holdout leaderboard ranks must be sequential starting at 1");
                }
            }
            if (!holdoutLeaderboard.isEmpty() && holdoutWindow.isEmpty()) {
                throw new IllegalArgumentException("a holdout leaderboard requires a holdout window");
            }
            if (elapsedEvaluationNanos < 0 || elapsedOrchestrationNanos < 0) {
                throw new IllegalArgumentException("elapsed times cannot be negative");
            }
        }
    }

    /**
     * 在流程内部评估的候选方案。
     */
    record EvaluatedCandidate(String candidateId, ParameterSet parameters, int evaluationOrdinal, Num score,
            Map<String, Num> metrics, boolean valid, String failureReason) {

        static EvaluatedCandidate valid(String candidateId, ParameterSet parameters, int ordinal, Num score,
                Map<String, Num> metrics) {
            return new EvaluatedCandidate(candidateId, parameters, ordinal, score, metrics, true, "");
        }

        static EvaluatedCandidate failed(String candidateId, ParameterSet parameters, int ordinal, String reason,
                Map<String, Num> metrics) {
            return new EvaluatedCandidate(candidateId, parameters, ordinal, null, metrics, false, reason);
        }

        FailedEvaluation toFailedEvaluation() {
            return new FailedEvaluation(candidateId, parameters, failureReason, metrics);
        }
    }

    /**
     * 一项保留评估，包括其原始训练评估、训练排名和保留排名。
     */
    private record HoldoutEvaluation(EvaluatedCandidate training, EvaluatedCandidate evaluation, int trainingRank,
            int holdoutRank) {
    }

    /**
     * 保留样本的结果
     */
    private record HoldoutResult(List<RankedCandidate> leaderboard, Map<String, HoldoutEvaluation> byId,
            long evaluationNanos, long attempted) {
    }

    /**
     * 缓存条目键。采用结构化存储方式，而非连接式存储，因此候选 ID 和窗口 ID 不能在同一分隔符后出现：训练条目使用空窗口 ID，保留条目则使用窗口 ID。
     */
    private record CacheKey(String candidateId, String windowId) {
    }

    /**
     * 运行本地评估缓存。
     */
    private static final class EvaluationCache {

        private final Map<CacheKey, EvaluatedCandidate> entries = new LinkedHashMap<>();

        EvaluatedCandidate get(CacheKey key) {
            return entries.get(key);
        }

        void put(CacheKey key, EvaluatedCandidate evaluated) {
            entries.put(key, evaluated);
        }
    }

    /**
     * 冻结的 K 线副本，其变异器已禁用研究窗口每个源条上都有一个独立的窗口，标量值会提前复制：会变异的 {@code window.series()}
     * 条条在出现 {@link UnsupportedOperationException}
     * 错误时失败（被记录为失败评估），而调用者原始系列中的后续变异不会泄漏到已构建的窗口中，因为共享的条对象永远不会被引用。 保留的 {@link Num}
     * 实例是不可更改的，因此共享它们并不会改变原始 K 线的属性。
     */
    private static final class UnmodifiableBar implements Bar {

        private static final long serialVersionUID = 1L;

        private final Duration timePeriod;
        private final Instant beginTime;
        private final Instant endTime;
        private final Num openPrice;
        private final Num highPrice;
        private final Num lowPrice;
        private final Num closePrice;
        private final Num volume;
        private final Num amount;
        private final long trades;

        private UnmodifiableBar(Bar source) {
            Objects.requireNonNull(source, "source");
            this.timePeriod = source.getTimePeriod();
            this.beginTime = source.getBeginTime();
            this.endTime = source.getEndTime();
            this.openPrice = source.getOpenPrice();
            this.highPrice = source.getHighPrice();
            this.lowPrice = source.getLowPrice();
            this.closePrice = source.getClosePrice();
            this.volume = source.getVolume();
            this.amount = source.getAmount();
            this.trades = source.getTrades();
        }

        @Override
        public Duration getTimePeriod() {
            return timePeriod;
        }

        @Override
        public Instant getBeginTime() {
            return beginTime;
        }

        @Override
        public Instant getEndTime() {
            return endTime;
        }

        @Override
        public Num getOpenPrice() {
            return openPrice;
        }

        @Override
        public Num getHighPrice() {
            return highPrice;
        }

        @Override
        public Num getLowPrice() {
            return lowPrice;
        }

        @Override
        public Num getClosePrice() {
            return closePrice;
        }

        @Override
        public Num getVolume() {
            return volume;
        }

        @Override
        public Num getAmount() {
            return amount;
        }

        @Override
        public long getTrades() {
            return trades;
        }

        @Override
        public void addTrade(Num tradeVolume, Num tradePrice) {
            throw new UnsupportedOperationException("research window bars are read-only");
        }

        @Override
        public void addPrice(Num price) {
            throw new UnsupportedOperationException("research window bars are read-only");
        }
    }

    /**
     * 在运行过程中验证了数据集的修订快照。
     */
    private record SeriesSnapshot(String name, int beginIndex, int endIndex, int barCount, long barHistoryRevision,
            int maxBarCount) {
        private SeriesSnapshot(BarSeries series) {
            this(series.getName(), series.getBeginIndex(), series.getEndIndex(), series.getBarCount(),
                    series.getBarHistoryRevision(), series.getMaximumBarCount());
        }
    }

    /**
     * 可变运行计数器。
     */
    private static final class RunCounters {
        long proposed;
        long rejected;
        long repaired;
        long duplicate;
        long cached;
        long attempted;
        long holdoutAttempted;
        long successful;
        long failed;
        // 对已经提出的原始编号进行重新提案，如同所有提案事件一样，需遵守提案上限的限制。
        long rawReproposals;
    }

    /**
     * 一种能够容忍不同 {@link NumFactory} 实现产生的得分的、具有方向感知的初级评分比较。
     *
     * <p>
     * 通过两个 {@code bigDecimalValue()} 转换中的精确 {@link BigDecimal} 值来比较分数，即使自定义
     * {@code Num} 的代理没有以十进制令牌格式呈现，这种比较仍然非常精确。 {@code compareTo} 永远不会被调用：{@code Num}
     * 的实现可能会拒绝外部实例，即使它们属于同一个类（例如 {@link org.ta4j.core.num.DecimalNum#compareTo} 转换为
     * {@code DecimalNum}），而 {@code bigDecimalValue()} 的转换则保留了小数精度，并且不会中断排名过程。
     * 该比较是对称的，并且能够保持两个操作数的小数精度。 每个零值得分与所有其他零值得分进行比较，而不考虑工厂或符号，NaN
     * 得分在所有其他得分之后排序，因此对于非有限得分来说，宣布失败的目标会保持其排名行为。
     * </p>
     *
     * @param left  首次得分
     * @param right 第二得分
     * @return 一个负整数、零或一个正整数，其排名在 {@code left} 之上、等于或低于 {@code right}
     */
    static int compareScores(Num left, Num right) {
        boolean leftNaN = !Num.isFinite(left);
        boolean rightNaN = !Num.isFinite(right);
        if (leftNaN || rightNaN) {
            return Boolean.compare(leftNaN, rightNaN);
        }
        if (left.isZero() && right.isZero()) {
            return 0;
        }
        return left.bigDecimalValue().compareTo(right.bigDecimalValue());
    }

    /**
     * 从 {@code minuend} 中减去 {@code subtrahend}，结果保留小数点后一位。
     *
     * <p>
     * 分数差异总是通过 {@link BigDecimal} 值进行计算，而不是使用原生 {@link Num}
     * 算术方式：原生同级别的快速路径可能会导致溢出、四舍五入或处理无法兼容的同级别实例（例如 {@code DecimalNum.minus}
     * 会处理其操作数），而 {@code bigDecimalValue()} 则具有精确性和与工厂无关的性。
     * </p>
     *
     * @param minuend    需要减去的得分
     * @param subtrahend 需要减去的得分
     * @return {@code minuend - subtrahend} 以精确的小数形式表示
     */
    static Num subtractScores(Num minuend, Num subtrahend) {
        return DecimalNum.valueOf(minuend.bigDecimalValue().subtract(subtrahend.bigDecimalValue()));
    }

    /**
     * 报告在给定目标方向上，{@code candidate} 是否比 {@code current} 有显著改善，仅以主要得分为准。
     *
     * @param direction 目标方向。
     * @param candidate 候选分数
     * @param current   当前最佳得分
     * @return 当候选项的评分明显优于其他者时，输出 {@code true}。
     */
    static boolean scoreIsBetter(Direction direction, Num candidate, Num current) {
        return direction == Direction.MAXIMIZE ? compareScores(candidate, current) > 0
                : compareScores(candidate, current) < 0;
    }

    /**
     * 共享的确定性排名：在目标方向上，初级评分越高，则修复次数越少，评估顺序越低，然后才是规范候选项的
     * ID，按字典顺序排列。该排名被用于训练排行榜、保留者排名以及引擎内部的排序。
     */
    private static Comparator<EvaluatedCandidate> rankingComparator(Direction direction) {
        return (a, b) -> {
            int comparison = direction == Direction.MAXIMIZE ? compareScores(b.score(), a.score())
                    : compareScores(a.score(), b.score());
            if (comparison != 0) {
                return comparison;
            }
            comparison = Integer.compare(a.parameters().repairCount(), b.parameters().repairCount());
            if (comparison != 0) {
                return comparison;
            }
            comparison = Integer.compare(a.evaluationOrdinal(), b.evaluationOrdinal());
            if (comparison != 0) {
                return comparison;
            }
            return a.candidateId().compareTo(b.candidateId());
        };
    }

    private static String resolveDatasetId(BarSeries series) {
        String name = series.getName();
        if (name == null || name.isBlank()) {
            return "series";
        }
        return name;
    }

    private static String domainSpec(ParameterDomain domain) {
        // 在名称前添加长度前缀，这样包含类型标签或分隔符的名称就不会在指纹中出现别名冲突。例如，一个名为“x|bool:y”的布尔域不能与“x”和“bool:y”这两个独立域产生冲突。
        String name = domain.name().length() + ":" + domain.name();
        if (domain instanceof ParameterDomain.IntegerDomain d) {
            return "integer:" + name + ":" + d.from() + ":" + d.to() + ":" + d.step();
        }
        if (domain instanceof ParameterDomain.DecimalDomain d) {
            return "decimal:" + name + ":" + canonicalDecimal(d.from()) + ":" + canonicalDecimal(d.to()) + ":"
                    + canonicalDecimal(d.step());
        }
        if (domain instanceof ParameterDomain.BooleanDomain d) {
            return "bool:" + name;
        }
        if (domain instanceof ParameterDomain.CategoricalDomain d) {
            return "categorical:" + name + ":" + categoricalValues(d.values());
        }
        throw new IllegalArgumentException("Unsupported parameter domain: " + domain.getClass().getName());
    }

    static String canonicalDecimal(double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    private static String categoricalValues(List<String> values) {
        // 为每个字面量添加长度前缀，以防止包含分隔符的值发生冲突：["a,b", "c"] 和 ["a", "b,c"] 不能具有相同的“指纹”。
        StringBuilder builder = new StringBuilder();
        for (String value : values) {
            builder.append(value.length()).append(':').append(value).append(';');
        }
        return builder.toString();
    }

    private static String message(RuntimeException ex) {
        String message = ex.getMessage();
        return message == null ? "" : ": " + message;
    }

    private static void verifyUnchanged(SeriesSnapshot snapshot, BarSeries series) {
        if (!Objects.equals(snapshot.name(), series.getName()) || snapshot.beginIndex() != series.getBeginIndex()
                || snapshot.endIndex() != series.getEndIndex() || snapshot.barCount() != series.getBarCount()
                || snapshot.barHistoryRevision() != series.getBarHistoryRevision()
                || snapshot.maxBarCount() != series.getMaximumBarCount()) {
            throw new ConcurrentModificationException("dataset changed during research: expected name='"
                    + snapshot.name() + "' beginIndex=" + snapshot.beginIndex() + " endIndex=" + snapshot.endIndex()
                    + " barCount=" + snapshot.barCount() + " barHistoryRevision=" + snapshot.barHistoryRevision()
                    + " maxBarCount=" + snapshot.maxBarCount() + ", but observed name='" + series.getName()
                    + "' beginIndex=" + series.getBeginIndex() + " endIndex=" + series.getEndIndex() + " barCount="
                    + series.getBarCount() + " barHistoryRevision=" + series.getBarHistoryRevision() + " maxBarCount="
                    + series.getMaximumBarCount());
        }
    }

    private static String shortHash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder();
            for (byte b : hash) {
                builder.append(String.format(Locale.ROOT, "%02x", b));
            }
            return builder.substring(0, SHORT_HASH_LENGTH);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }
}
