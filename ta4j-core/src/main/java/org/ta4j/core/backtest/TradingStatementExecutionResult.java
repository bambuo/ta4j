/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.WeightedValue;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;
import org.ta4j.core.reports.TradingStatement;

/**
 * 共享合约用于执行结果，会显示声明级别的输出。
 *
 * <p>
 * 该合同提供了用于回测和策略滚动前推结果模型的通用声明/分析指标。
 * </p>
 *
 * @param <R> 运行时报告类型
 * @since 0.22.4
 */
public interface TradingStatementExecutionResult<R> {

    /**
     * @return 用于生成此结果的 K 线序列
     * @since 0.22.4
     */
    BarSeries barSeries();

    /**
     * @return 由该结果生成的有序交易语句
     * @since 0.22.4
     */
    List<TradingStatement> tradingStatements();

    /**
     * @return 该结果的运行时间报告。
     * @since 0.22.4
     */
    R runtimeReport();

    /**
     * 按语句顺序返回交易记录。
     *
     * @return 有序的交易记录
     * @since 0.22.4
     */
    default List<TradingRecord> tradingRecords() {
        List<TradingRecord> records = new ArrayList<>(tradingStatements().size());
        for (TradingStatement statement : tradingStatements()) {
            records.add(statement.getTradingRecord());
        }
        return Collections.unmodifiableList(records);
    }

    /**
     * 按语句顺序，对所有的语句交易记录中的一项分析指标进行评估。
     *
     * @param criterion 分析指标
     * @return 按语句顺序排列的分析指标值
     * @since 0.22.4
     */
    default List<Num> criterionValues(AnalysisCriterion criterion) {
        Objects.requireNonNull(criterion, "criterion");
        BarSeries series = barSeries();
        List<Num> values = new ArrayList<>(tradingStatements().size());
        for (TradingStatement statement : tradingStatements()) {
            TradingRecord tradingRecord = statement.getTradingRecord();
            Num value = tradingRecord == null ? NaN.NaN : criterion.calculate(series, tradingRecord);
            values.add(value);
        }
        return Collections.unmodifiableList(values);
    }

    /**
     * 评估一个分析指标，并返回根据语句索引键定的值。
     *
     * @param criterion 分析指标
     * @return 将语句索引顺序转换为指标值映射
     * @since 0.22.4
     */
    default Map<Integer, Num> criterionValuesByIndex(AnalysisCriterion criterion) {
        Objects.requireNonNull(criterion, "criterion");
        Map<Integer, Num> values = new LinkedHashMap<>();
        BarSeries series = barSeries();
        List<TradingStatement> statements = tradingStatements();
        for (int index = 0; index < statements.size(); index++) {
            TradingRecord tradingRecord = statements.get(index).getTradingRecord();
            Num value = tradingRecord == null ? NaN.NaN : criterion.calculate(series, tradingRecord);
            values.put(index, value);
        }
        return Collections.unmodifiableMap(values);
    }

    /**
     * 使用加权、标准化的分析指标对所有语句进行排名。
     *
     * @param profile 排名配置文件
     * @return 按综合得分降序排列的排名语句行
     * @since 0.22.4
     */
    default List<RankedTradingStatement> rankTradingStatements(RankingProfile profile) {
        Objects.requireNonNull(profile, "profile");

        List<TradingStatement> statements = tradingStatements();
        if (statements.isEmpty()) {
            return List.of();
        }

        BarSeries series = barSeries();
        NumFactory numFactory = series.numFactory();
        List<WeightedCriterion> weightedCriteria = profile.criteria();
        int criterionCount = weightedCriteria.size();
        List<WeightedValue<AnalysisCriterion>> normalizedWeightedCriteria = normalizeCriteria(weightedCriteria,
                numFactory);
        AnalysisCriterion[] criteria = new AnalysisCriterion[criterionCount];
        for (int i = 0; i < criterionCount; i++) {
            criteria[i] = normalizedWeightedCriteria.get(i).value();
        }

        int statementCount = statements.size();
        Num[][] rawValuesByCriterion = new Num[criterionCount][statementCount];
        for (int statementIndex = 0; statementIndex < statementCount; statementIndex++) {
            TradingRecord tradingRecord = statements.get(statementIndex).getTradingRecord();
            for (int criterionIndex = 0; criterionIndex < criterionCount; criterionIndex++) {
                AnalysisCriterion criterion = criteria[criterionIndex];
                rawValuesByCriterion[criterionIndex][statementIndex] = tradingRecord == null ? NaN.NaN
                        : criterion.calculate(series, tradingRecord);
            }
        }

        Num[] bestValuesByCriterion = new Num[criterionCount];
        Num[] worstValuesByCriterion = new Num[criterionCount];
        for (int criterionIndex = 0; criterionIndex < criterionCount; criterionIndex++) {
            Num[] pair = findBestWorst(rawValuesByCriterion[criterionIndex], criteria[criterionIndex]);
            bestValuesByCriterion[criterionIndex] = pair[0];
            worstValuesByCriterion[criterionIndex] = pair[1];
        }

        List<RankedTradingStatement> rankedStatements = new ArrayList<>(statementCount);
        for (int statementIndex = 0; statementIndex < statementCount; statementIndex++) {
            TradingStatement statement = statements.get(statementIndex);
            Map<AnalysisCriterion, Num> rawScores = new LinkedHashMap<>();
            Map<AnalysisCriterion, Num> normalizedScores = new LinkedHashMap<>();

            Num weightedScore = numFactory.zero();
            Num activeWeight = numFactory.zero();
            boolean excluded = false;

            for (int criterionIndex = 0; criterionIndex < criterionCount; criterionIndex++) {
                AnalysisCriterion criterion = criteria[criterionIndex];
                Num weight = normalizedWeightedCriteria.get(criterionIndex).weight();
                Num rawValue = rawValuesByCriterion[criterionIndex][statementIndex];
                rawScores.put(criterion, rawValue);

                Num normalizedValue = resolveNormalizedScore(rawValue, criterion, bestValuesByCriterion[criterionIndex],
                        worstValuesByCriterion[criterionIndex], profile.normalizer(), numFactory);
                Num effectiveScore = normalizedValue;
                if (Num.isNaNOrNull(normalizedValue)) {
                    if (profile.missingValuePolicy() == MissingValuePolicy.EXCLUDE_STATEMENT) {
                        excluded = true;
                        break;
                    }
                    if (profile.missingValuePolicy() == MissingValuePolicy.RENORMALIZE_WEIGHTS) {
                        normalizedScores.put(criterion, NaN.NaN);
                        continue;
                    }
                    effectiveScore = numFactory.zero();
                }
                normalizedScores.put(criterion, effectiveScore);
                weightedScore = weightedScore.plus(weight.multipliedBy(effectiveScore));
                activeWeight = activeWeight.plus(weight);
            }

            if (excluded) {
                continue;
            }

            Num compositeScore = weightedScore;
            if (profile.missingValuePolicy() == MissingValuePolicy.RENORMALIZE_WEIGHTS) {
                compositeScore = activeWeight.isZero() ? numFactory.zero() : weightedScore.dividedBy(activeWeight);
            }

            rankedStatements
                    .add(new RankedTradingStatement(statement, compositeScore, Collections.unmodifiableMap(rawScores),
                            Collections.unmodifiableMap(normalizedScores), statementIndex));
        }

        rankedStatements.sort(Comparator
                .comparing(RankedTradingStatement::compositeScore, TradingStatementExecutionResult::compareScores)
                .reversed()
                .thenComparingInt(RankedTradingStatement::originalIndex));
        return Collections.unmodifiableList(rankedStatements);
    }

    /**
     * 使用默认的归一化器和缺失值策略，根据加权分析指标对所有的语句进行排序。
     *
     * <p>
     * 这是最短的路径，当调用者已经知道他们想要组合的分析指标和权重，并且不需要一个可重用的 {@link RankingProfile} 实例时。
     * </p>
     *
     * @param criteria 用于规范和合并的加权分析指标
     * @return 按综合得分降序排列的排名语句行
     * @since 0.22.4
     */
    default List<RankedTradingStatement> rankTradingStatements(WeightedCriterion... criteria) {
        return rankTradingStatements(RankingProfile.weighted(criteria));
    }

    /**
     * 返回为所提供的加权配置文件所排名最高的语句。
     *
     * @param limit   返回的语句的最大数量
     * @param profile 加权排名曲线
     * @return 排名最高的语句
     * @since 0.22.4
     */
    default List<TradingStatement> topTradingStatements(int limit, RankingProfile profile) {
        if (limit < 0) {
            throw new IllegalArgumentException("limit must not be negative");
        }
        if (limit == 0) {
            return List.of();
        }

        List<RankedTradingStatement> ranked = rankTradingStatements(profile);
        int effectiveLimit = Math.min(limit, ranked.size());
        List<TradingStatement> topStatements = new ArrayList<>(effectiveLimit);
        for (int i = 0; i < effectiveLimit; i++) {
            topStatements.add(ranked.get(i).statement());
        }
        return Collections.unmodifiableList(topStatements);
    }

    /**
     * 根据提供的加权分析指标，使用默认的归一器和缺失值策略，返回排名最高的语句。
     *
     * @param limit    返回的语句的最大数量
     * @param criteria 用于规范和合并的加权分析指标
     * @return 排名最高的语句
     * @since 0.22.4
     */
    default List<TradingStatement> topTradingStatements(int limit, WeightedCriterion... criteria) {
        return topTradingStatements(limit, RankingProfile.weighted(criteria));
    }

    /**
     * 用于复合排名的加权分析指标条目。
     *
     * @param criterion  评估的分析指标。
     * @param multiplier 任意非负乘数
     * @since 0.22.4
     */
    record WeightedCriterion(AnalysisCriterion criterion, Num multiplier) {

        /**
         * 创建经过验证的加权分析指标
         *
         * @param criterion  评估的分析指标。
         * @param multiplier 任意非负乘数
         * @since 0.22.4
         */
        public WeightedCriterion {
            Objects.requireNonNull(criterion, "criterion");
            Objects.requireNonNull(multiplier, "multiplier");
            if (multiplier.isNaN()) {
                throw new IllegalArgumentException("multiplier must be finite");
            }
            if (Double.isInfinite(multiplier.doubleValue())) {
                throw new IllegalArgumentException("multiplier must be finite");
            }
            if (multiplier.isNegative()) {
                throw new IllegalArgumentException("multiplier must be >= 0");
            }
        }

        /**
         * 创建等权重的分析指标。
         *
         * @param criterion 评估的分析指标。
         * @return 带乘数的加权分析指标 {@code 1}
         * @since 0.22.4
         */
        public static WeightedCriterion of(AnalysisCriterion criterion) {
            return new WeightedCriterion(criterion, DoubleNumFactory.getInstance().one());
        }

        /**
         * 根据明确的 {@link Num} 乘数，创建一个加权分析指标。
         *
         * @param criterion  评估的分析指标。
         * @param multiplier 任意非负乘数
         * @return 加权分析指标
         * @since 0.22.4
         */
        public static WeightedCriterion of(AnalysisCriterion criterion, Num multiplier) {
            return new WeightedCriterion(criterion, multiplier);
        }

        /**
         * 从原始乘数中创建一个加权分析指标。
         *
         * <p>
         * 原始乘数被存储为 {@link org.ta4j.core.num.DoubleNum} 值，并在排名过程中被规范到结果序列工厂中。
         * </p>
         *
         * @param criterion  评估的分析指标。
         * @param multiplier 任意非负乘数
         * @return 加权分析指标
         * @since 0.22.4
         */
        public static WeightedCriterion of(AnalysisCriterion criterion, double multiplier) {
            return new WeightedCriterion(criterion, DoubleNumFactory.getInstance().numOf(multiplier));
        }
    }

    /**
     * 采用加权排名策略进行分析指标归一化。
     *
     * @since 0.22.4
     */
    @FunctionalInterface
    interface CriterionNormalizer {

        /**
         * 使用特定分析指标的最佳/最差值对原始指标值进行标准化处理。
         *
         * @param criterion  分析指标已标准化
         * @param rawValue   某一语句的原始指标值
         * @param bestValue  在此分析指标下，各语句中观测到的有效值最大。
         * @param worstValue 在该分析指标下，各语句中最差的有限值。
         * @param numFactory 目标数量工厂
         * @return 标准化值（预期在 {@code [0,1]} 中）；NaN 表示缺失/无法获取的标准化值
         * @since 0.22.4
         */
        Num normalize(AnalysisCriterion criterion, Num rawValue, Num bestValue, Num worstValue, NumFactory numFactory);
    }

    /**
     * 方向感知的 Min-Max 归一化器。
     *
     * <p>
     * 最佳观测值对应 {@code 1}，最差观测值对应 {@code 0}，而中间值则按线性方式缩放。
     * </p>
     *
     * @since 0.22.4
     */
    final class DirectionAwareMinMaxNormalizer implements CriterionNormalizer {

        /**
         * 共享单例实例
         *
         * @since 0.22.4
         */
        public static final DirectionAwareMinMaxNormalizer INSTANCE = new DirectionAwareMinMaxNormalizer();

        private DirectionAwareMinMaxNormalizer() {
        }

        @Override
        public Num normalize(AnalysisCriterion criterion, Num rawValue, Num bestValue, Num worstValue,
                NumFactory numFactory) {
            Objects.requireNonNull(criterion, "criterion");
            Objects.requireNonNull(rawValue, "rawValue");
            Objects.requireNonNull(bestValue, "bestValue");
            Objects.requireNonNull(worstValue, "worstValue");
            Objects.requireNonNull(numFactory, "numFactory");

            Num normalizedRaw = normalizeToFactory(rawValue, numFactory);
            Num normalizedBest = normalizeToFactory(bestValue, numFactory);
            Num normalizedWorst = normalizeToFactory(worstValue, numFactory);

            if (Num.isNaNOrNull(normalizedRaw) || Num.isNaNOrNull(normalizedBest) || Num.isNaNOrNull(normalizedWorst)) {
                return NaN.NaN;
            }
            if (normalizedBest.isEqual(normalizedWorst)) {
                return numFactory.one();
            }

            if (normalizedBest.isGreaterThan(normalizedWorst)) {
                Num denominator = normalizedBest.minus(normalizedWorst);
                if (denominator.isZero()) {
                    return numFactory.one();
                }
                return normalizedRaw.minus(normalizedWorst).dividedBy(denominator);
            }

            Num denominator = normalizedWorst.minus(normalizedBest);
            if (denominator.isZero()) {
                return numFactory.one();
            }
            return normalizedWorst.minus(normalizedRaw).dividedBy(denominator);
        }
    }

    /**
     * 加权排名的缺失值行为。
     *
     * @since 0.22.4
     */
    enum MissingValuePolicy {
        /** 将缺失的指标值视为标准化得分 0。 */
        WORST_SCORE,
        /** 从语句级别的权重总和中排除缺失的分析指标。 */
        RENORMALIZE_WEIGHTS,
        /** 排除任何缺少指标值的语句 */
        EXCLUDE_STATEMENT
    }

    /**
     * 加权排名配置。
     *
     * @param criteria           分析指标乘数。
     * @param normalizer         分析指标归一器（默认为
     *                           {@link DirectionAwareMinMaxNormalizer#INSTANCE}）
     * @param missingValuePolicy 缺失值处理策略（默认为 {@link MissingValuePolicy#WORST_SCORE}）
     * @since 0.22.4
     */
    record RankingProfile(List<WeightedCriterion> criteria, CriterionNormalizer normalizer,
            MissingValuePolicy missingValuePolicy) {

        /**
         * 创建已验证的排名配置文件。
         *
         * @param criteria           分析指标乘数。
         * @param normalizer         分析指标归一化器
         * @param missingValuePolicy 缺失值处理策略
         * @since 0.22.4
         */
        public RankingProfile {
            criteria = List.copyOf(Objects.requireNonNull(criteria, "criteria"));
            if (criteria.isEmpty()) {
                throw new IllegalArgumentException("criteria must not be empty");
            }
            normalizer = normalizer == null ? DirectionAwareMinMaxNormalizer.INSTANCE : normalizer;
            missingValuePolicy = missingValuePolicy == null ? MissingValuePolicy.WORST_SCORE : missingValuePolicy;

            Set<AnalysisCriterion> uniqueCriteria = new LinkedHashSet<>();
            for (WeightedCriterion weightedCriterion : criteria) {
                Objects.requireNonNull(weightedCriterion, "criteria must not contain null entries");
                if (!uniqueCriteria.add(weightedCriterion.criterion())) {
                    throw new IllegalArgumentException("criteria must not contain duplicates");
                }
            }
        }

        /**
         * 创建一个带有默认归一器和缺失值策略的配置文件。
         *
         * @param criteria 分析指标乘数。
         * @return 排名配置文件
         * @since 0.22.4
         */
        public static RankingProfile of(List<WeightedCriterion> criteria) {
            return weighted(criteria);
        }

        /**
         * 创建一个带有默认归一器和缺失值策略的配置文件。
         *
         * <p>
         * 这个名为“工厂”的入口点，是那些希望获得加权、标准化排名的用户的首要选择，而无需选择自定义的归一化行为。
         * </p>
         *
         * @param criteria 分析指标乘数。
         * @return 排名配置文件
         * @since 0.22.4
         */
        public static RankingProfile weighted(List<WeightedCriterion> criteria) {
            return new RankingProfile(criteria, DirectionAwareMinMaxNormalizer.INSTANCE,
                    MissingValuePolicy.WORST_SCORE);
        }

        /**
         * 创建一个带有默认归一器和缺失值策略的配置文件。
         *
         * @param criteria 分析指标乘数。
         * @return 排名配置文件
         * @since 0.22.4
         */
        public static RankingProfile of(WeightedCriterion... criteria) {
            Objects.requireNonNull(criteria, "criteria");
            return weighted(criteria);
        }

        /**
         * 创建一个带有默认归一器和缺失值策略的配置文件。
         *
         * @param criteria 分析指标乘数。
         * @return 排名配置文件
         * @since 0.22.4
         */
        public static RankingProfile weighted(WeightedCriterion... criteria) {
            Objects.requireNonNull(criteria, "criteria");
            return weighted(List.of(criteria));
        }
    }

    /**
     * 包含复合指标和每个分析指标详细信息的排序语句行。
     *
     * @param statement        交易报告
     * @param compositeScore   加权标准化综合评分。
     * @param rawScores        按分析指标逐条计算原始评分
     * @param normalizedScores 按分析指标划分的归一化分析指标得分
     * @param originalIndex    排名前的原始声明索引
     * @since 0.22.4
     */
    record RankedTradingStatement(TradingStatement statement, Num compositeScore, Map<AnalysisCriterion, Num> rawScores,
            Map<AnalysisCriterion, Num> normalizedScores, int originalIndex) {

        /**
         * 创建经过验证的排序语句行。
         *
         * @param statement        交易报告
         * @param compositeScore   加权标准化综合评分。
         * @param rawScores        按分析指标逐条计算原始评分
         * @param normalizedScores 按分析指标划分的归一化分析指标得分
         * @param originalIndex    排名前的原始声明索引
         * @since 0.22.4
         */
        public RankedTradingStatement {
            Objects.requireNonNull(statement, "statement");
            Objects.requireNonNull(compositeScore, "compositeScore");
            rawScores = Collections
                    .unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(rawScores, "rawScores")));
            normalizedScores = Collections
                    .unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(normalizedScores, "normalizedScores")));
            if (originalIndex < 0) {
                throw new IllegalArgumentException("originalIndex must be >= 0");
            }
        }
    }

    private static Num compareSafe(Num value, NumFactory numFactory) {
        if (Num.isNaNOrNull(value)) {
            return numFactory.minusOne();
        }
        return value;
    }

    private static int compareScores(Num left, Num right) {
        NumFactory numFactory = left != null && !left.isNaN() ? left.getNumFactory()
                : right != null && !right.isNaN() ? right.getNumFactory() : null;
        if (numFactory == null) {
            return 0;
        }
        Num leftComparable = compareSafe(left, numFactory);
        Num rightComparable = compareSafe(right, numFactory);
        return leftComparable.compareTo(rightComparable);
    }

    private static Num normalizeToFactory(Num value, NumFactory numFactory) {
        if (Num.isNaNOrNull(value)) {
            return NaN.NaN;
        }
        if (numFactory.produces(value)) {
            return value;
        }
        return numFactory.numOf(value.doubleValue());
    }

    private static Num clamp01(Num value, NumFactory numFactory) {
        if (Num.isNaNOrNull(value)) {
            return NaN.NaN;
        }
        Num normalizedValue = normalizeToFactory(value, numFactory);
        Num zero = numFactory.zero();
        Num one = numFactory.one();
        if (normalizedValue.isLessThan(zero)) {
            return zero;
        }
        if (normalizedValue.isGreaterThan(one)) {
            return one;
        }
        return normalizedValue;
    }

    private static Num resolveNormalizedScore(Num rawValue, AnalysisCriterion criterion, Num bestValue, Num worstValue,
            CriterionNormalizer normalizer, NumFactory numFactory) {
        if (Num.isNaNOrNull(rawValue)) {
            return NaN.NaN;
        }
        Num normalized = normalizer.normalize(criterion, rawValue, bestValue, worstValue, numFactory);
        if (Num.isNaNOrNull(normalized)) {
            return NaN.NaN;
        }
        return clamp01(normalized, numFactory);
    }

    private static List<WeightedValue<AnalysisCriterion>> normalizeCriteria(List<WeightedCriterion> weightedCriteria,
            NumFactory numFactory) {
        List<WeightedValue<AnalysisCriterion>> weightedValues = new ArrayList<>(weightedCriteria.size());
        for (WeightedCriterion weightedCriterion : weightedCriteria) {
            Num multiplier = normalizeToFactory(weightedCriterion.multiplier(), numFactory);
            if (Num.isNaNOrNull(multiplier) || multiplier.isNegative()) {
                throw new IllegalArgumentException("criterion multiplier must be finite and >= 0");
            }
            weightedValues.add(new WeightedValue<>(weightedCriterion.criterion(), multiplier));
        }
        return WeightedValue.normalizeWeights(weightedValues, numFactory);
    }

    private static Num[] findBestWorst(Num[] values, AnalysisCriterion criterion) {
        Num bestValue = null;
        Num worstValue = null;
        for (Num value : values) {
            if (Num.isNaNOrNull(value)) {
                continue;
            }
            if (bestValue == null) {
                bestValue = value;
                worstValue = value;
                continue;
            }
            if (criterion.betterThan(value, bestValue)) {
                bestValue = value;
            }
            if (criterion.betterThan(worstValue, value)) {
                worstValue = value;
            }
        }
        if (bestValue == null) {
            return new Num[] { NaN.NaN, NaN.NaN };
        }
        return new Num[] { bestValue, worstValue };
    }
}
