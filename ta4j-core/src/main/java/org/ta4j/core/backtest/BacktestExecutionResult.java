/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import java.util.ConcurrentModificationException;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.time.Duration;
import java.time.Instant;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.Bar;
import org.ta4j.core.BarBuilder;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.Strategy;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;
import org.ta4j.core.reports.BaseTradingStatement;
import org.ta4j.core.reports.TradingStatement;
import org.ta4j.core.serialization.DurationTypeAdapter;

import java.util.*;

/**
 * 封装了 {@link BacktestExecutor} 运行的结果，包括运行时间指标。
 *
 * @since 0.19
 */
public record BacktestExecutionResult(BarSeries barSeries, List<TradingStatement> tradingStatements,
        BacktestRuntimeReport runtimeReport,
        List<StrategyFailure> strategyFailures) implements TradingStatementExecutionResult<BacktestRuntimeReport> {

    /**
     * 确保属性不为空，并且快照可以修改输入集合。
     *
     * @param barSeries         用于回测的 K 线序列。
     * @param tradingStatements 按传入的策略顺序排列的成功交易报告
     * @param runtimeReport     执行的运行时间统计
     * @param strategyFailures  由于执行失败而跳过的策略。
     */
    public BacktestExecutionResult {
        barSeries = snapshotSeries(Objects.requireNonNull(barSeries, "barSeries must not be null"));
        tradingStatements = List
                .copyOf(Objects.requireNonNull(tradingStatements, "tradingStatements must not be null"));
        runtimeReport = Objects.requireNonNull(runtimeReport, "runtimeReport must not be null");
        strategyFailures = List.copyOf(Objects.requireNonNull(strategyFailures, "strategyFailures must not be null"));
    }

    /**
     * 在单个读取范围内，捕获源当前窗口的不可变、保持索引的副本。执行操作针对此窗口内的源数据，并将其作为结果序列进行报告。
     */
    static BarSeries snapshot(BarSeries source) {
        return snapshotSeries(Objects.requireNonNull(source, "source must not be null"));
    }

    /**
     * 当在基线捕获之后，源数据在基线窗口内发生变化时，该过程会失败。允许在窗口之外追加的 K 线；但在窗口内被替换、更新或移除的 K
     * 线则不允许追加，因为之前和之后运行的策略所观察到的数据与基线数据存在差异。
     *
     * @throws ConcurrentModificationException 如果窗口发生变化
     */
    static void verifyUnchanged(BarSeries source, BarSeries baseline) {
        if (!(baseline instanceof FrozenBarSeries frozenBaseline)) {
            throw new IllegalArgumentException("baseline must be a frozen result series");
        }
        String change = source.withReadLock(() -> frozenBaseline.changeSince(source));
        if (change != null) {
            throw new ConcurrentModificationException(String.format(
                    "Bar series '%s' changed inside the backtest window [%d, %d] while strategies were running: %s. "
                            + "Results would mix bar revisions. Pause writes to the series while backtesting, or "
                            + "build the strategies on a copy the feed does not update (for example "
                            + "series.getSubSeries(begin, end), which also leaves out the forming last bar).",
                    frozenBaseline.getName(), frozenBaseline.getBeginIndex(), frozenBaseline.getEndIndex(), change));
        }
    }

    /**
     * 验证基线窗口，并在此基础上构建结果。
     */
    static BacktestExecutionResult capture(BarSeries source, List<TradingStatement> tradingStatements,
            BacktestRuntimeReport runtimeReport, List<StrategyFailure> strategyFailures, BarSeries baseline) {
        verifyUnchanged(source, baseline);
        return new BacktestExecutionResult(baseline, tradingStatements, runtimeReport, strategyFailures);
    }

    private static BarSeries snapshotSeries(BarSeries source) {
        if (source instanceof FrozenBarSeries) {
            return source;
        }
        return source.withReadLock(() -> snapshotSeriesUnlocked(source));
    }

    private static BarSeries snapshotSeriesUnlocked(BarSeries source) {
        List<Bar> sourceBars = source.getBarData();
        List<Bar> frozenBars = sourceBars.stream().<Bar>map(ImmutableBar::new).toList();
        return new FrozenBarSeries(source, frozenBars);
    }

    private static final class FrozenBarSeries implements BarSeries {
        private final String name;
        private final NumFactory numFactory;
        private final List<Bar> bars;
        private final int beginIndex;
        private final int endIndex;
        private final int removedBarsCount;
        private final int maximumBarCount;
        private final long revision;

        private FrozenBarSeries(BarSeries source, List<Bar> bars) {
            this.name = source.getName();
            this.numFactory = source.numFactory();
            this.bars = List.copyOf(bars);
            this.beginIndex = source.getBeginIndex();
            this.endIndex = source.getEndIndex();
            this.removedBarsCount = source.getRemovedBarsCount();
            this.maximumBarCount = source.getMaximumBarCount();
            this.revision = source.getBarHistoryRevision();
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public BarBuilder barBuilder() {
            throw new UnsupportedOperationException("Result bar series is immutable");
        }

        @Override
        public NumFactory numFactory() {
            return numFactory;
        }

        /**
         * 描述了自复制以来源方对此窗口所做的第一次更改，或者当窗口未发生变化时返回 {@code null}。每根 K 线都按值进行比较：未跟踪修订的系列、自定义
         * K 线类，以及在其变更字段在发布前发生变化的被跟踪 K 线，所有这些都会改变其值，而不会改变修订。
         */
        private String changeSince(BarSeries source) {
            // 运行结果从未超出逻辑窗口范围，因此原始数据仍然被保留
            // 在其结束之后可以自由更改；在更改开始之前进行跟踪更改会被拒绝，因为它可能会掩盖其中的更改。
            int firstIndex = Math.max(beginIndex, removedBarsCount);
            if (bars.isEmpty() || endIndex < firstIndex) {
                // 窗口内的内容没有被捕获，因此追加操作（这也会使一个空序列的起始值从-1 变为其他值）并不会使结果无效。
                return null;
            }
            if (source.getRemovedBarsCount() > firstIndex) {
                return "bars before index " + source.getRemovedBarsCount() + " were evicted";
            }
            int sourceBeginIndex = Math.max(source.getBeginIndex(), source.getRemovedBarsCount());
            if (sourceBeginIndex != firstIndex) {
                return "the series begin moved to index " + sourceBeginIndex;
            }
            int sourceEndIndex = source.getEndIndex();
            if (sourceEndIndex < endIndex) {
                return "the series end moved back to index " + sourceEndIndex;
            }
            long sourceRevision = source.getBarHistoryRevision();
            if (revision >= 0L && sourceRevision >= 0L && sourceRevision != revision) {
                // 快照报告仅显示最早的变化：即窗口内较后的变化在窗口关闭前已被撤销，因此只有窗口之后发生的变更才具有决定性意义。
                int changedIndex = source.getBarSeriesChangeSnapshot(revision).earliestChangedIndex();
                if (changedIndex >= firstIndex && changedIndex <= endIndex) {
                    return "bar " + changedIndex + " was replaced or updated";
                }
                if (changedIndex >= 0 && changedIndex < firstIndex) {
                    return "bar " + changedIndex + " before the window changed, so changes inside it cannot be "
                            + "ruled out";
                }
            }
            List<Bar> sourceBars = source.getBarData();
            int sourceRemoved = source.getRemovedBarsCount();
            if ((long) sourceRemoved + sourceBars.size() - 1L < endIndex) {
                return "bars after index " + (sourceRemoved + sourceBars.size() - 1) + " were removed";
            }
            // 长光标：窗口可能在 Integer.MAX_VALUE 处结束。
            for (long index = firstIndex; index <= endIndex; index++) {
                if (!sameBar(bars.get((int) (index - removedBarsCount)),
                        sourceBars.get((int) (index - sourceRemoved)))) {
                    return "bar " + index + " was replaced or updated";
                }
            }
            return null;
        }

        private static boolean sameBar(Bar left, Bar right) {
            return Objects.equals(left.getTimePeriod(), right.getTimePeriod())
                    && Objects.equals(left.getBeginTime(), right.getBeginTime())
                    && Objects.equals(left.getEndTime(), right.getEndTime())
                    && Objects.equals(left.getOpenPrice(), right.getOpenPrice())
                    && Objects.equals(left.getHighPrice(), right.getHighPrice())
                    && Objects.equals(left.getLowPrice(), right.getLowPrice())
                    && Objects.equals(left.getClosePrice(), right.getClosePrice())
                    && Objects.equals(left.getVolume(), right.getVolume())
                    && Objects.equals(left.getAmount(), right.getAmount()) && left.getTrades() == right.getTrades();
        }

        @Override
        public Bar getBar(int index) {
            long position = (long) index - removedBarsCount;
            if (position < 0) {
                if (index < 0 || bars.isEmpty()) {
                    throw new IndexOutOfBoundsException("Index is outside the frozen result series: " + index);
                }
                position = 0;
            }
            if (position >= bars.size()) {
                throw new IndexOutOfBoundsException("Index is outside the frozen result series: " + index);
            }
            return bars.get((int) position);
        }

        @Override
        public int getBarCount() {
            if (endIndex < 0) {
                return 0;
            }
            return endIndex - Math.max(removedBarsCount, beginIndex) + 1;
        }

        @Override
        public List<Bar> getBarData() {
            return bars;
        }

        @Override
        public long getBarHistoryRevision() {
            return revision;
        }

        @Override
        public BarSeriesChangeSnapshot getBarSeriesChangeSnapshot(long sinceRevision) {
            return new BarSeriesChangeSnapshot(revision, -1, removedBarsCount - 1, maximumBarCount, endIndex);
        }

        @Override
        public void clear() {
            throw new UnsupportedOperationException("Result bar series is immutable");
        }

        @Override
        public int getBeginIndex() {
            return beginIndex;
        }

        @Override
        public int getEndIndex() {
            return endIndex;
        }

        @Override
        public int getMaximumBarCount() {
            return maximumBarCount;
        }

        @Override
        public void setMaximumBarCount(int maximumBarCount) {
            throw new UnsupportedOperationException("Result bar series is immutable");
        }

        @Override
        public int getRemovedBarsCount() {
            return removedBarsCount;
        }

        @Override
        public void addBar(Bar bar, boolean replace) {
            throw new UnsupportedOperationException("Result bar series is immutable");
        }

        @Override
        public void addTrade(Num tradeVolume, Num tradePrice) {
            throw new UnsupportedOperationException("Result bar series is immutable");
        }

        @Override
        public void addPrice(Num price) {
            throw new UnsupportedOperationException("Result bar series is immutable");
        }

        @Override
        public BarSeries getSubSeries(int startIndex, int endIndex) {
            if (startIndex < 0 || startIndex >= endIndex) {
                throw new IllegalArgumentException("Subseries requires 0 <= startIndex < endIndex");
            }
            int retainedStart = Math.max(startIndex, beginIndex);
            int from = Math.min(bars.size(), Math.max(0, retainedStart - removedBarsCount));
            int to = (int) Math.max(from,
                    Math.min(bars.size(), Math.min((long) endIndex, (long) this.endIndex + 1) - removedBarsCount));
            List<Bar> selected = bars.subList(from, to);
            BarSeries view = new BaseBarSeriesBuilder().withName(name)
                    .withNumFactory(numFactory)
                    .withMaxBarCount(maximumBarCount)
                    .withBeginIndex(removedBarsCount > 0 ? retainedStart : 0)
                    .withBars(selected)
                    .build();
            return new FrozenBarSeries(view, selected);
        }
    }

    private static final class ImmutableBar implements Bar {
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

        private ImmutableBar(Bar source) {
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
            throw new UnsupportedOperationException("Result bars are immutable");
        }

        @Override
        public void addPrice(Num price) {
            throw new UnsupportedOperationException("Result bars are immutable");
        }
    }

    /**
     * 创建无记录策略失败的结果
     *
     * @param barSeries         用于回测的 K 线序列。
     * @param tradingStatements 成功生成的交易报告
     * @param runtimeReport     执行的运行时间统计
     */
    public BacktestExecutionResult(BarSeries barSeries, List<TradingStatement> tradingStatements,
            BacktestRuntimeReport runtimeReport) {
        this(barSeries, tradingStatements, runtimeReport, List.of());
    }

    /**
     * 描述了一种因执行失败而被跳过策略。
     *
     * @param strategy 失败的策略
     * @param cause    在评估策略时抛出异常。
     * @since 0.24.2
     */
    public record StrategyFailure(Strategy strategy, RuntimeException cause) {

        /**
         * 确保故障描述完整。
         *
         * @param strategy 失败的策略
         * @param cause    在评估策略时抛出异常。
         * @since 0.24.2
         */
        @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "StrategyFailure intentionally captures the "
                + "original strategy reference and exception for fail-loud backtest diagnostics; the strategy is "
                + "identified by reference and exceptions are never mutated after capture")
        public StrategyFailure {
            Objects.requireNonNull(strategy, "strategy must not be null");
            Objects.requireNonNull(cause, "cause must not be null");
        }

        /**
         * @return 失败的策略
         * @since 0.24.2
         */
        @Override
        @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "StrategyFailure intentionally exposes the "
                + "original strategy reference for fail-loud backtest diagnostics")
        public Strategy strategy() {
            return strategy;
        }

        /**
         * @return 在评估策略时抛出异常。
         * @since 0.24.2
         */
        @Override
        @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "StrategyFailure intentionally exposes the "
                + "original exception for fail-loud backtest diagnostics; exceptions are never mutated after capture")
        public RuntimeException cause() {
            return cause;
        }
    }

    /**
     * 返回为此次结果捕获的不变 K 线序列快照。每次调用都会返回相同的只读系列视图。
     */
    @Override
    @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "Returns the immutable result snapshot series captured for this execution.")
    public BarSeries barSeries() {
        return barSeries;
    }

    @Override
    public List<TradingStatement> tradingStatements() {
        return List.copyOf(tradingStatements);
    }

    /**
     * 根据提供的分析指标，按重要性顺序返回排名靠前的策略。
     * <p>
     * 该方法保留了传统的词典排序方式，即先按照首要分析指标进行排序，之后按照其他分析指标进行平衡。对于加权及标准化排序，请使用
     * {@link #getTopStrategiesWeighted(int, RankingProfile)} 或
     * {@link #getTopStrategiesWeighted(int, TradingStatementExecutionResult.WeightedCriterion...)}。
     * </p>
     *
     * @param limit    返回的最大策略数量
     * @param criteria 用于排序的分析指标，按重要性顺序排列（第一个分析指标是主要的，第二个分析指标在相等的情况下优先处理，等等）
     * @return 按分析指标排序的顶级交易语句列表
     * @throws NullPointerException     如果分析指标为空
     * @throws IllegalArgumentException 当分析指标集合为空或数量上限为负时抛出
     * @since 0.19
     */
    public List<TradingStatement> getTopStrategies(int limit, AnalysisCriterion... criteria) {
        Objects.requireNonNull(criteria, "criteria must not be null");
        if (criteria.length == 0) {
            throw new IllegalArgumentException("At least one criterion must be provided");
        }
        if (limit < 0) {
            throw new IllegalArgumentException("limit must not be negative");
        }

        return getTopStrategies(limit, Arrays.asList(criteria));
    }

    /**
     * 根据提供的分析指标，按重要性顺序返回排名靠前的策略。
     * <p>
     * 该方法保留了传统的词典排序方式，即先按照首要分析指标进行排序，之后按照其他分析指标进行平衡。对于加权及标准化排序，请使用
     * {@link #getTopStrategiesWeighted(int, RankingProfile)} 或
     * {@link #getTopStrategiesWeighted(int, TradingStatementExecutionResult.WeightedCriterion...)}。
     * </p>
     * <p>
     * 性能：采用混合方法，根据限价大小与策略总数的比例来选择最优算法。对于较小的限价（{@literal <} 总金额的
     * 25%），采用基于堆的排序算法，时间复杂度为O(n log k)。对于较大的限价，采用完全排序算法，时间复杂度为O(n log
     * n)，这种排序方式更适合缓存使用。
     *
     * @param limit    返回的最大策略数量
     * @param criteria 用于排序的分析指标，按重要性顺序排列（第一个分析指标是主要的，第二个分析指标在相等的情况下优先处理，等等）
     * @return 按分析指标排序的顶级交易语句列表
     * @throws NullPointerException     如果分析指标为空
     * @throws IllegalArgumentException 当分析指标集合为空或数量上限为负时抛出
     * @since 0.19
     */
    public List<TradingStatement> getTopStrategies(int limit, List<AnalysisCriterion> criteria) {
        Objects.requireNonNull(criteria, "criteria must not be null");
        if (criteria.isEmpty()) {
            throw new IllegalArgumentException("At least one criterion must be provided");
        }
        if (limit < 0) {
            throw new IllegalArgumentException("limit must not be negative");
        }

        // 边缘案例的早期收益率
        if (limit == 0 || tradingStatements.isEmpty()) {
            return Collections.emptyList();
        }

        int effectiveLimit = Math.min(limit, tradingStatements.size());

        // 使用 IdentityHashMap 预计算所有语句的分析指标值（比使用 HashMap 针对对象身份的计算速度更快）
        Map<TradingStatement, List<Num>> criterionValuesMap = new IdentityHashMap<>(tradingStatements.size());
        Map<TradingStatement, Map<AnalysisCriterion, Num>> criterionScoresMap = new IdentityHashMap<>(
                tradingStatements.size());
        for (TradingStatement statement : tradingStatements) {
            List<Num> values = new ArrayList<>(criteria.size());
            Map<AnalysisCriterion, Num> scores = new HashMap<>(criteria.size());
            for (AnalysisCriterion criterion : criteria) {
                Num value = criterion.calculate(barSeries, statement.getTradingRecord());
                values.add(value);
                scores.put(criterion, value);
            }
            criterionValuesMap.put(statement, values);
            criterionScoresMap.put(statement, scores);
        }

        Comparator<TradingStatement> comparator = createComparator(criteria, criterionValuesMap);

        // 对于较小的数据量，使用基于堆的部分排序（更高效，时间复杂度为 O(n log k））；对于较大的数据量，使用全排序（更适合缓存处理）
        List<TradingStatement> topStatements;
        if (effectiveLimit < tradingStatements.size() / 4) {
            topStatements = selectTopKWithHeap(tradingStatements, effectiveLimit, comparator);
        } else {
            topStatements = selectTopKWithSort(tradingStatements, effectiveLimit, comparator);
        }

        // 为返回的数据附加分析指标评分。
        return attachCriterionScores(topStatements, criterionScoresMap);
    }

    /**
     * 返回采用加权、标准化分析指标排名的顶级策略。
     * <p>
     * 乘数在内部进行了标准化处理，因此任何正数比例都是被接受的（例如，{@code 1.5/1.1/0.8} 和 {@code 15/11/8}
     * 产生的权重比例是相同的）。
     * </p>
     *
     * @param limit   返回的最大策略数量
     * @param profile 加权排名曲线
     * @return 按综合加权得分排序的前几份交易报告
     * @throws NullPointerException     如果 profile 为 null
     * @throws IllegalArgumentException 如果限制值为负数
     * @since 0.22.4
     */
    public List<TradingStatement> getTopStrategiesWeighted(int limit, RankingProfile profile) {
        if (limit < 0) {
            throw new IllegalArgumentException("limit must not be negative");
        }
        if (limit == 0 || tradingStatements.isEmpty()) {
            return Collections.emptyList();
        }

        List<RankedTradingStatement> rankedStatements = rankTradingStatements(profile);
        return attachRankedCriterionScores(rankedStatements, limit);
    }

    /**
     * 根据默认的归一化器和缺失值策略，使用加权、标准化的分析指标对顶级策略进行排序。
     *
     * <p>
     * 当调用者已经知道他们的分析指标和相对权重时，这种重载是进行加权排名的最短路径。
     * </p>
     *
     * @param limit    返回的最大策略数量
     * @param criteria 用于规范和合并的加权分析指标
     * @return 按综合加权得分排序的前几份交易报告
     * @throws NullPointerException     如果分析指标为空
     * @throws IllegalArgumentException 如果限制值为负数
     * @since 0.22.4
     */
    public List<TradingStatement> getTopStrategiesWeighted(int limit,
            TradingStatementExecutionResult.WeightedCriterion... criteria) {
        return getTopStrategiesWeighted(limit, RankingProfile.weighted(criteria));
    }

    /**
     * 通过创建包含评分的新 BaseTradingStatement 实例，将评分附加到交易报告中。
     *
     * @param statements         待添加评分的交易报告
     * @param criterionScoresMap 将语句映射到分析指标分数
     * @return 附有分析指标评分的交易记录列表
     */
    private List<TradingStatement> attachCriterionScores(List<TradingStatement> statements,
            Map<TradingStatement, Map<AnalysisCriterion, Num>> criterionScoresMap) {
        List<TradingStatement> result = new ArrayList<>(statements.size());
        for (TradingStatement statement : statements) {
            Map<AnalysisCriterion, Num> scores = criterionScoresMap.get(statement);
            result.add(attachCriterionScores(statement, scores));
        }
        return result;
    }

    private List<TradingStatement> attachRankedCriterionScores(List<RankedTradingStatement> rankedStatements,
            int limit) {
        int effectiveLimit = Math.min(limit, rankedStatements.size());
        List<TradingStatement> statementsWithScores = new ArrayList<>(effectiveLimit);
        for (int i = 0; i < effectiveLimit; i++) {
            RankedTradingStatement rankedStatement = rankedStatements.get(i);
            statementsWithScores.add(attachCriterionScores(rankedStatement.statement(), rankedStatement.rawScores()));
        }
        return statementsWithScores;
    }

    private TradingStatement attachCriterionScores(TradingStatement statement, Map<AnalysisCriterion, Num> scores) {
        if (statement instanceof BaseTradingStatement && scores != null && !scores.isEmpty()) {
            BaseTradingStatement baseStatement = (BaseTradingStatement) statement;
            return new BaseTradingStatement(baseStatement.strategy, baseStatement.tradingRecord,
                    baseStatement.positionStatsReport, baseStatement.performanceReport, scores);
        }
        return statement;
    }

    /**
     * 创建比较器，按重要性顺序依次使用多个分析指标对交易报告排序。
     *
     * @param criteria           可用于排序的分析指标
     * @param criterionValuesMap 为每个语句预先计算好的指标值
     * @return 用于比较交易语句的参数
     */
    private Comparator<TradingStatement> createComparator(List<AnalysisCriterion> criteria,
            Map<TradingStatement, List<Num>> criterionValuesMap) {
        return (statement1, statement2) -> {
            List<Num> values1 = criterionValuesMap.get(statement1);
            List<Num> values2 = criterionValuesMap.get(statement2);

            for (int i = 0; i < criteria.size(); i++) {
                AnalysisCriterion criterion = criteria.get(i);
                Num value1 = values1.get(i);
                Num value2 = values2.get(i);

                // 使用分析指标 betterThan 方法来确定订单
                if (criterion.betterThan(value1, value2)) {
                    return -1; // statement1 更优，应优先显示
                } else if (criterion.betterThan(value2, value1)) {
                    return 1; // statement2 更优，应优先显示
                }
                // 如果相等，则继续下一个分析指标
            }
            return 0; // 所有条件均满足
        };
    }

    /**
     * 使用最小堆（优先队列）选择排名前k 的策略。对于较小的k 值相对于n 来说，这种算法效率较高：O(n log k)。
     *
     * @param statements 待筛选的交易报告
     * @param k          返回的最高策略数量
     * @param comparator 用于确定排名的比较器。
     * @return 前k 条交易语句的列表
     */
    private List<TradingStatement> selectTopKWithHeap(List<TradingStatement> statements, int k,
            Comparator<TradingStatement> comparator) {
        // 使用具有反转比较器的最小堆（即排名最靠后的前K 个元素位于堆顶）
        PriorityQueue<TradingStatement> heap = new PriorityQueue<>(k + 1, comparator.reversed());

        for (TradingStatement statement : statements) {
            heap.offer(statement);
            if (heap.size() > k) {
                heap.poll(); // 从 top-k 元素中移除最差元素
            }
        }

        // 提取结果并正确排序（最佳优先）
        List<TradingStatement> result = new ArrayList<>(heap);
        result.sort(comparator);
        return result;
    }

    /**
     * 通过全排序选择排名前k 的策略。对于较大的k 与n 来说，这种算法非常高效：O(n log n)。
     *
     * @param statements 待筛选的交易报告
     * @param k          返回的最高策略数量
     * @param comparator 用于确定排名的比较器。
     * @return 前k 条交易语句的列表
     */
    private List<TradingStatement> selectTopKWithSort(List<TradingStatement> statements, int k,
            Comparator<TradingStatement> comparator) {
        List<TradingStatement> sorted = new ArrayList<>(statements);
        sorted.sort(comparator);
        return sorted.subList(0, k);
    }

    @Override
    public String toString() {
        Gson gson = new GsonBuilder().registerTypeAdapter(Duration.class, new DurationTypeAdapter()).create();

        JsonObject json = new JsonObject();
        json.addProperty("barSeriesName", barSeries.getName());
        json.addProperty("tradingStatementsCount", tradingStatements.size());
        json.add("runtimeReport", JsonParser.parseString(runtimeReport.toString()).getAsJsonObject());
        return gson.toJson(json);
    }

}
