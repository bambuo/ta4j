/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.ConcurrentBarSeries;
import org.ta4j.core.Strategy;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.num.Num;
import org.ta4j.core.reports.TradingStatement;
import org.ta4j.core.reports.TradingStatementGenerator;
import org.ta4j.core.walkforward.AnchoredExpandingWalkForwardSplitter;
import org.ta4j.core.walkforward.WalkForwardConfig;
import org.ta4j.core.walkforward.WalkForwardSplit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

/**
 * 允许对多个策略进行回测，并比较它们以找出哪个策略最为有效。
 *
 * <p>
 * 在运行许多候选策略、参数扫描或加权排名工作流时，优先选择此类。对于同一系列中的多个策略，使用 {@link BarSeriesManager}
 * 以降低设置开销。
 * </p>
 * <p>
 * 每次执行都会记录被管理序列的当前窗口，并且每个策略都会在这个窗口内运行。因此，所有候选者都会在同一图表上进行比较，结果会将其作为一个不可更改、保持索引的
 * {@link BacktestExecutionResult#barSeries() series}来呈现。 在策略运行期间，不会锁定某个系列，因此实时
 * {@link ConcurrentBarSeries} 会持续接受写入操作并服务于其他读取操作，而并行调度适用于所有系列类型。 执行过程中附加的 K
 * 线超出其窗口范围，将被忽略。 如果在策略运行期间，窗口内的 K 线被替换、更新或移除，则执行失败，并会显示
 * {@link IllegalStateException} 错误，而不是报告混合 K 线修订的结果。 策略应依据评估后的指数值来决定：整个序列的属性，如
 * {@link BarSeries#getBarCount()} 或
 * {@link org.ta4j.core.Indicator#isStable()}，在該指数之后就不再依赖于 K 线，同时也会反映执行过程中新增的 K
 * 线。
 * </p>
 * <p>
 * 在窗口端仍然开放的持仓，需要按照特定的分析指标来标记到市场或忽略，除非执行模型为 {@link ExitOnRunEndModel}。
 * 滚动前推的折总是以平端结束，在最后一个关闭处平仓。
 * </p>
 */
public class BacktestExecutor {

    /** 日志记录器。 */
    private static final Logger log = LoggerFactory.getLogger(BacktestExecutor.class);

    private final BarSeriesManager seriesManager;
    private final TradingStatementGenerator tradingStatementGenerator;

    /**
     * 在最近一次执行过程中失败的策略。将这些策略替换为排名前K 的策略以及运行时报告中的执行结果，以便调用者能够区分正常的结果和被跳过的策略。
     */
    private volatile List<BacktestExecutionResult.StrategyFailure> latestFailures = List.of();

    /**
     * 处理策略的默认批量大小。当策略数量超过此阈值时，将分批处理这些策略，以防止内存耗尽。默认值为 500。
     */
    private static final int DEFAULT_BATCH_SIZE = 500;

    /**
     * 对于非常大的策略计数（>5000），采用较小的批量大小可以减轻内存压力。默认值为 250。
     */
    private static final int SMALL_BATCH_SIZE = 250;

    /**
     * 从并行执行切换到顺序执行的阈值。当策略数量超过此值时，将使用批处理顺序处理，而不是无限制的并行执行。默认值为 1000。
     */
    private static final int PARALLEL_THRESHOLD = 1000;

    /**
     * 使用较小批量大小的阈值。当策略数量超过此阈值时，使用 SMALL_BATCH_SIZE 而不是 DEFAULT_BATCH_SIZE。默认值为 5000。
     */
    private static final int LARGE_COUNT_THRESHOLD = 5000;

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public BacktestExecutor(BarSeries series) {
        this(new BarSeriesManager(series), new TradingStatementGenerator());
    }

    /**
     * 构造方法。
     *
     * @param series              K 线序列
     * @param tradeExecutionModel 成交模型
     * @since 0.22.4
     */
    public BacktestExecutor(BarSeries series, TradeExecutionModel tradeExecutionModel) {
        this(new BarSeriesManager(series, tradeExecutionModel), new TradingStatementGenerator());
    }

    /**
     * 构造方法。
     *
     * @param series               K 线序列
     * @param transactionCostModel 该资产交易的成本模型
     * @param holdingCostModel     持有资产的成本模型（例如） 借款)
     * @param tradeExecutionModel  成交模型
     * @since 0.22.4
     */
    public BacktestExecutor(BarSeries series, CostModel transactionCostModel, CostModel holdingCostModel,
            TradeExecutionModel tradeExecutionModel) {
        this(new BarSeriesManager(series, transactionCostModel, holdingCostModel, tradeExecutionModel),
                new TradingStatementGenerator());
    }

    /**
     * 构造方法。
     *
     * @param series                    K 线序列
     * @param tradingStatementGenerator TradingStatementGenerator
     */
    public BacktestExecutor(BarSeries series, TradingStatementGenerator tradingStatementGenerator) {
        this(new BarSeriesManager(series), tradingStatementGenerator);
    }

    /**
     * 构造方法。
     *
     * @param series                    K 线序列
     * @param tradingStatementGenerator TradingStatementGenerator
     * @param tradeExecutionModel       成交模型
     * @since 0.22.4
     */
    public BacktestExecutor(BarSeries series, TradingStatementGenerator tradingStatementGenerator,
            TradeExecutionModel tradeExecutionModel) {
        this(new BarSeriesManager(series, tradeExecutionModel), tradingStatementGenerator);
    }

    /**
     * 构造方法。
     *
     * @param series                    K 线序列
     * @param tradingStatementGenerator TradingStatementGenerator
     * @param transactionCostModel      该资产交易的成本模型
     * @param holdingCostModel          持有资产的成本模型（例如） 借款)
     */
    public BacktestExecutor(BarSeries series, TradingStatementGenerator tradingStatementGenerator,
            CostModel transactionCostModel, CostModel holdingCostModel, TradeExecutionModel tradeExecutionModel) {
        this(new BarSeriesManager(series, transactionCostModel, holdingCostModel, tradeExecutionModel),
                tradingStatementGenerator);
    }

    /**
     * 构造方法。
     *
     * @param seriesManager 预配置的系列管理器，包括其成本模型、成交模型以及默认的交易记录创建策略
     * @since 0.22.4
     */
    public BacktestExecutor(BarSeriesManager seriesManager) {
        this(seriesManager, new TradingStatementGenerator());
    }

    /**
     * 构造方法。
     *
     * @param seriesManager             预配置的系列管理器，包括其成本模型、成交模型以及默认的交易记录创建策略
     * @param tradingStatementGenerator TradingStatementGenerator
     * @since 0.22.4
     */
    public BacktestExecutor(BarSeriesManager seriesManager, TradingStatementGenerator tradingStatementGenerator) {
        this.seriesManager = Objects.requireNonNull(seriesManager, "seriesManager");
        this.tradingStatementGenerator = Objects.requireNonNull(tradingStatementGenerator, "tradingStatementGenerator");
    }

    /**
     * 执行给定的策略，并以 {@code tradeType}（表示开仓）来执行交易指令 = 买入。
     *
     * @param strategies 策略
     * @param amount     用于开仓/平仓的金额
     * @return 一个包含 TradingStatements 的列表
     */
    public List<TradingStatement> execute(List<Strategy> strategies, Num amount) {
        return execute(strategies, amount, Trade.TradeType.BUY);
    }

    /**
     * 执行给定的策略，并使用动态开仓持仓规划器来返回交易指令。
     *
     * @param strategies    策略
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @return 一个包含 TradingStatements 的列表
     * @since 0.22.9
     */
    public List<TradingStatement> execute(List<Strategy> strategies, PositionSizer positionSizer) {
        return execute(strategies, positionSizer, Trade.TradeType.BUY);
    }

    /**
     * 执行指定的交易类型策略，以开仓并返回交易报告。
     *
     * @param strategies 策略
     * @param amount     用于开仓/平仓的金额
     * @param tradeType  第 {@link Trade.TradeType} 个用于开仓
     * @return 一个包含 TradingStatements 的列表
     */
    public List<TradingStatement> execute(List<Strategy> strategies, Num amount, Trade.TradeType tradeType) {
        return executeWithRuntimeReport(strategies, amount, tradeType).tradingStatements();
    }

    /**
     * 执行指定的交易类型策略，以开仓并返回交易报告。
     *
     * @param strategies    策略
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @param tradeType     第 {@link Trade.TradeType} 个用于开仓
     * @return 一个包含 TradingStatements 的列表
     * @since 0.22.9
     */
    public List<TradingStatement> execute(List<Strategy> strategies, PositionSizer positionSizer,
            Trade.TradeType tradeType) {
        return executeWithRuntimeReport(strategies, positionSizer, tradeType).tradingStatements();
    }

    /**
     * 执行策略，同时收集运行时测量数据和交易报告。
     *
     * @param strategies 要执行的策略（只读）
     * @param amount     用于开仓/平仓的金额
     * @return 包含不可变交易报告及运行时报告的执行结果
     *
     * @since 0.19
     */
    public BacktestExecutionResult executeWithRuntimeReport(List<Strategy> strategies, Num amount) {
        return executeWithRuntimeReport(strategies, amount, Trade.TradeType.BUY);
    }

    /**
     * 使用动态仓位计算器（用于开仓）执行策略，同时收集运行时测量数据和交易报告。
     *
     * @param strategies    策略
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @return 包含交易语句和运行报告的执行结果。
     * @since 0.22.9
     */
    public BacktestExecutionResult executeWithRuntimeReport(List<Strategy> strategies, PositionSizer positionSizer) {
        return executeWithRuntimeReport(strategies, positionSizer, Trade.TradeType.BUY);
    }

    /**
     * 执行策略，同时收集运行时测量数据和交易报告。
     *
     * @param strategies 要执行的策略列表（只读）
     * @param amount     用于开仓/平仓的金额
     * @param tradeType  第 {@link Trade.TradeType} 个用于开仓
     * @return 包含不可变交易报告及运行时报告的执行结果
     *
     * @since 0.19
     */
    public BacktestExecutionResult executeWithRuntimeReport(List<Strategy> strategies, Num amount,
            Trade.TradeType tradeType) {
        return executeWithRuntimeReport(strategies, amount, tradeType, null);
    }

    /**
     * 执行策略时，对用于此次执行的平台工作人员的使用进行严格限制，同时收集运行时间测量数据和交易记录。
     * <p>
     * 这种明确的重载方式允许已经在受限的 {@link java.util.concurrent.ForkJoinPool}
     * 环境中运行的集成程序保持其工作资源限制，而无需依赖嵌套的并行流或 ForkJoin 补偿线程。
     * </p>
     *
     * @param strategies  要执行的策略列表（只读）
     * @param amount      用于开仓/平仓的金额
     * @param tradeType   第 {@link Trade.TradeType} 个用于开仓
     * @param parallelism 此执行操作可拥有的平台工作的最大数量
     * @return 包含不可变交易报告及运行时报告的执行结果
     * @throws IllegalArgumentException 如果 {@code parallelism} 不为正
     * @since 0.25.1
     */
    public BacktestExecutionResult executeWithRuntimeReport(List<Strategy> strategies, Num amount,
            Trade.TradeType tradeType, int parallelism) {
        Objects.requireNonNull(amount, "amount must not be null");
        validateParallelism(parallelism);
        return executeWithRuntimeReport(strategies, tradeType, null, DEFAULT_BATCH_SIZE, parallelism, (strategy,
                startIndex, finishIndex) -> seriesManager.run(strategy, tradeType, amount, startIndex, finishIndex));
    }

    /**
     * 执行策略时，对平台用于此次执行的员工数量设有严格限制，同时利用动态入口持仓定位器收集运行时间测量数据和交易报告。
     * <p>
     * 这种明确的重载方式允许已经在受限的 {@link java.util.concurrent.ForkJoinPool}
     * 环境中运行的集成程序保持其工作资源限制，而无需依赖嵌套的并行流或 ForkJoin 补偿线程。
     * </p>
     *
     * @param strategies    要执行的策略列表（只读）
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @param tradeType     第 {@link Trade.TradeType} 个用于开仓
     * @param parallelism   此执行操作可拥有的平台工作的最大数量
     * @return 包含不可变交易报告及运行时报告的执行结果
     * @throws IllegalArgumentException 如果 {@code parallelism} 不为正
     * @since 0.25.1
     */
    public BacktestExecutionResult executeWithRuntimeReport(List<Strategy> strategies, PositionSizer positionSizer,
            Trade.TradeType tradeType, int parallelism) {
        Objects.requireNonNull(positionSizer, "positionSizer must not be null");
        validateParallelism(parallelism);
        return executeWithRuntimeReport(strategies, tradeType, null, DEFAULT_BATCH_SIZE, parallelism,
                (strategy, startIndex, finishIndex) -> seriesManager.run(strategy, tradeType, positionSizer, startIndex,
                        finishIndex));
    }

    /**
     * 使用动态仓位计算器（用于开仓）执行策略，同时收集运行时测量数据和交易报告。
     *
     * @param strategies    策略
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @param tradeType     第 {@link Trade.TradeType} 个用于开仓
     * @return 包含交易语句和运行报告的执行结果。
     * @since 0.22.9
     */
    public BacktestExecutionResult executeWithRuntimeReport(List<Strategy> strategies, PositionSizer positionSizer,
            Trade.TradeType tradeType) {
        return executeWithRuntimeReport(strategies, positionSizer, tradeType, null);
    }

    /**
     * 执行策略时，同时收集运行时间测量数据和交易报告，并可选择进行进度报告。
     * <p>
     * 对于较大的策略计数（大于 {@value #PARALLEL_THRESHOLD}），自动采用批处理顺序处理方式，批处理大小为
     * {@value #DEFAULT_BATCH_SIZE}，以防止内存耗尽。对于较小的计数，则采用标准的并行执行方式。
     * </p>
     * <p>
     * 如果 {@code progressCallback} 为 null，则使用 {@link ProgressCompletion#noOp()}
     * 作为默认值（不报告进度）。要使用默认的日志记录进度，请将 {@link ProgressCompletion#logging(Class)} 或
     * {@link ProgressCompletion#logging(String)} 与您的类或日志器名称一起传递。
     * </p>
     * <p>
     * 在评估过程中出现错误的策略会被隔离处理：其失败情况会被记录并在警告级别上显示，而其余策略仍会继续执行。只有当所有策略都失败时，执行才会中断。
     * </p>
     *
     * @param strategies       策略
     * @param amount           用于开仓/平仓的金额
     * @param tradeType        第 {@link Trade.TradeType} 个用于开仓
     * @param progressCallback 可选的回调函数，用于进度更新（接收完成计数）。可能为 null，在这种情况下使用
     *                         {@link ProgressCompletion#noOp()}。
     * @return 包含交易语句和运行报告的执行结果。
     *
     * @since 0.19
     */
    public BacktestExecutionResult executeWithRuntimeReport(List<Strategy> strategies, Num amount,
            Trade.TradeType tradeType, Consumer<Integer> progressCallback) {
        return executeWithRuntimeReport(strategies, amount, tradeType, progressCallback, DEFAULT_BATCH_SIZE);
    }

    /**
     * 执行策略时，同时收集运行时间测量数据和交易报告，并可选地进行进度报告，使用动态开仓持仓定位器。
     *
     * @param strategies       策略
     * @param positionSizer    动态仓位计算器（用于开仓）
     * @param tradeType        第 {@link Trade.TradeType} 个用于开仓
     * @param progressCallback 可选的回调函数，用于进度更新（接收完成计数）。可能为 null，在这种情况下使用
     *                         {@link ProgressCompletion#noOp()}。
     * @return 包含交易语句和运行报告的执行结果。
     * @since 0.22.9
     */
    public BacktestExecutionResult executeWithRuntimeReport(List<Strategy> strategies, PositionSizer positionSizer,
            Trade.TradeType tradeType, Consumer<Integer> progressCallback) {
        return executeWithRuntimeReport(strategies, positionSizer, tradeType, progressCallback, DEFAULT_BATCH_SIZE);
    }

    /**
     * 执行策略时，同时收集运行时间测量数据和交易报告，可配置批量大小，并可选进行进度报告。
     * <p>
     * 当策略数量超过 {@value #PARALLEL_THRESHOLD}
     * 时，采用批处理顺序处理来防止内存耗尽。每个批次并行处理，但批次之间按顺序排列，因此已完成批次的状态可能在下一个批次开始之前变得无法访问。
     * </p>
     *
     * @param strategies       策略
     * @param amount           用于开仓/平仓的金额
     * @param tradeType        第 {@link Trade.TradeType} 个用于开仓
     * @param progressCallback 可选的回调函数，用于进度更新（接收完成计数）。可能为 null。
     * @param batchSize        每批可以处理的最大策略数量。如果策略数量达到 {@literal <=} 或
     *                         {@value #PARALLEL_THRESHOLD}，则忽略此限制。
     * @return 包含交易语句和运行报告的执行结果。
     *
     * @since 0.19
     */
    public BacktestExecutionResult executeWithRuntimeReport(List<Strategy> strategies, Num amount,
            Trade.TradeType tradeType, Consumer<Integer> progressCallback, int batchSize) {
        Objects.requireNonNull(amount, "amount must not be null");
        return executeWithRuntimeReport(strategies, tradeType, progressCallback, batchSize, 0, (strategy, startIndex,
                finishIndex) -> seriesManager.run(strategy, tradeType, amount, startIndex, finishIndex));
    }

    /**
     * 在收集运行时测量数据和交易语句的同时执行策略，可配置批量大小，并可选进行进度报告，使用动态开仓持仓排序器。
     *
     * @param strategies       策略
     * @param positionSizer    动态仓位计算器（用于开仓）
     * @param tradeType        第 {@link Trade.TradeType} 个用于开仓
     * @param progressCallback 可选的回调函数，用于进度更新（接收完成计数）。可能为 null。
     * @param batchSize        每批可以处理的最大策略数量。如果策略数量达到 {@literal <=} 或
     *                         {@value #PARALLEL_THRESHOLD}，则忽略此限制。
     * @return 包含交易语句和运行报告的执行结果。
     * @since 0.22.9
     */
    public BacktestExecutionResult executeWithRuntimeReport(List<Strategy> strategies, PositionSizer positionSizer,
            Trade.TradeType tradeType, Consumer<Integer> progressCallback, int batchSize) {
        Objects.requireNonNull(positionSizer, "positionSizer must not be null");
        return executeWithRuntimeReport(strategies, tradeType, progressCallback, batchSize, 0, (strategy, startIndex,
                finishIndex) -> seriesManager.run(strategy, tradeType, positionSizer, startIndex, finishIndex));
    }

    private BacktestExecutionResult executeWithRuntimeReport(List<Strategy> strategies, Trade.TradeType tradeType,
            Consumer<Integer> progressCallback, int batchSize, int parallelism, WindowRunner windowRunner) {
        Objects.requireNonNull(strategies, "strategies must not be null");
        Objects.requireNonNull(tradeType, "tradeType must not be null");
        Objects.requireNonNull(windowRunner, "windowRunner must not be null");
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive");
        }
        return executeWithRuntimeReport(strategies, progressCallback, batchSize, parallelism, windowRunner,
                BacktestExecutionResult.snapshot(seriesManager.getBarSeries()));
    }

    /**
     * 每套策略都针对实时系列进行运行，受到基线窗口的限制，不持有该系列：这些策略和指标仅使用自己的短期数据，因此实时数据流持续传输，而其他线程则持续读取数据。
     * 所有策略完成后，结果会与基线数据进行比较验证。
     */
    private BacktestExecutionResult executeWithRuntimeReport(List<Strategy> strategies,
            Consumer<Integer> progressCallback, int batchSize, int parallelism, WindowRunner windowRunner,
            BarSeries baseline) {
        BarSeries managedSeries = seriesManager.getBarSeries();
        if (strategies.isEmpty()) {
            latestFailures = List.of();
            return BacktestExecutionResult.capture(managedSeries, new ArrayList<>(), BacktestRuntimeReport.empty(),
                    List.of(), baseline);
        }

        Strategy[] strategyArray = strategies.toArray(Strategy[]::new);
        int strategyCount = strategyArray.length;
        ConcurrentLinkedQueue<BacktestExecutionResult.StrategyFailure> executionFailures = new ConcurrentLinkedQueue<>();
        TradingStatement[] statements = new TradingStatement[strategyCount];
        long[] durations = new long[strategyCount];

        // 如果未提供任何默认的无操作回调，则使用默认的无操作回调，并为日志记录回调设置总策略。
        Consumer<Integer> effectiveCallback = ProgressCompletion.withTotalStrategies(
                progressCallback != null ? progressCallback : ProgressCompletion.noOp(), strategyCount);

        Function<Strategy, TradingStatement> statementRunner = statementRunner(windowRunner, baseline);
        long overallStart = System.nanoTime();

        if (parallelism > 0) {
            try {
                executeBounded(strategyArray, statements, durations, statementRunner, effectiveCallback, parallelism,
                        executionFailures);
            } catch (RuntimeException | Error failure) {
                publishStrategyFailures(executionFailures);
                throw failure;
            }
        } else if (usesBatchedExecution(strategyCount)) {
            int effectiveBatchSize = effectiveBatchSize(strategyCount, batchSize);
            executeBatched(strategyArray, statements, durations, statementRunner, effectiveCallback, effectiveBatchSize,
                    executionFailures);
        } else {
            executeUnbounded(strategyArray, statements, durations, statementRunner, effectiveCallback,
                    executionFailures);
        }

        Duration overallRuntime = Duration.ofNanos(System.nanoTime() - overallStart);
        publishStrategyFailures(executionFailures);
        afterFailureLedgerPublished();

        if (executionFailures.size() == strategyCount) {
            throw allStrategiesFailed(strategyCount, executionFailures);
        }

        List<TradingStatement> tradingStatements = new ArrayList<>(strategyCount);
        for (TradingStatement statement : statements) {
            if (statement != null) {
                tradingStatements.add(statement);
            }
        }

        List<BacktestRuntimeReport.StrategyRuntime> strategyRuntimes = new ArrayList<>(strategyCount);
        long[] successfulDurations = new long[strategyCount];
        int successfulCount = 0;
        for (int i = 0; i < strategyCount; i++) {
            if (statements[i] != null) {
                strategyRuntimes.add(
                        new BacktestRuntimeReport.StrategyRuntime(strategyArray[i], Duration.ofNanos(durations[i])));
                successfulDurations[successfulCount++] = durations[i];
            }
        }

        BacktestRuntimeReport runtimeReport = buildRuntimeReport(Arrays.copyOf(successfulDurations, successfulCount),
                overallRuntime, strategyRuntimes);
        return BacktestExecutionResult.capture(managedSeries, tradingStatements, runtimeReport,
                executionFailures.stream().toList(), baseline);
    }

    /**
     * 当某个执行中的策略失败且无法产生任何结果时，会抛出此异常。第一个失败的记录被作为原因附在后面，其余的失败则被忽略，这样调用者就可以保留原始的堆栈跟踪信息。
     *
     * @param strategyCount 执行中的策略数量
     * @return 异常描述整体失败情况
     */
    private IllegalStateException allStrategiesFailed(int strategyCount,
            ConcurrentLinkedQueue<BacktestExecutionResult.StrategyFailure> executionFailures) {
        BacktestExecutionResult.StrategyFailure firstFailure = executionFailures.peek();
        String firstMessage = firstFailure == null ? ""
                : " First failure: " + firstFailure.strategy().getName() + " - " + firstFailure.cause().getMessage();
        IllegalStateException exception = new IllegalStateException(
                "All " + strategyCount + " strategies failed during backtest execution." + firstMessage,
                firstFailure == null ? null : firstFailure.cause());
        executionFailures.stream()
                .skip(1)
                .map(BacktestExecutionResult.StrategyFailure::cause)
                .forEach(exception::addSuppressed);
        return exception;
    }

    /**
     * 返回在最近一次执行中失败的策略。
     *
     * @return 不可更改的故障记录快照，按记录顺序排列。
     */
    List<BacktestExecutionResult.StrategyFailure> getStrategyFailures() {
        return latestFailures;
    }

    private void publishStrategyFailures(
            ConcurrentLinkedQueue<BacktestExecutionResult.StrategyFailure> executionFailures) {
        latestFailures = List.copyOf(executionFailures);
    }

    /**
     * 在失败账本被发布之后，但在执行结果被组装之前，会调用此钩子。此功能为包级私有，以便并发测试能够确定性地与结果组装过程重叠；默认实现不会执行任何操作。
     *
     * @since 0.24.2
     */
    void afterFailureLedgerPublished() {
        // 无操作
    }

    /**
     * 决定执行操作是否应使用有限制的批量处理。
     *
     * @param strategyCount 执行中的策略数量
     * @return {@code true} 当需要限制批处理时
     */
    static boolean usesBatchedExecution(int strategyCount) {
        return strategyCount > PARALLEL_THRESHOLD;
    }

    /**
     * 选择请求的批处理大小，对于异常大的工作负载，该大小会被限制。
     *
     * @param strategyCount      执行中的策略数量
     * @param requestedBatchSize 调用方提供的批量大小
     * @return 执行的有效批量大小
     */
    static int effectiveBatchSize(int strategyCount, int requestedBatchSize) {
        return strategyCount > LARGE_COUNT_THRESHOLD ? Math.min(requestedBatchSize, SMALL_BATCH_SIZE)
                : requestedBatchSize;
    }

    private static void validateParallelism(int parallelism) {
        if (parallelism <= 0) {
            throw new IllegalArgumentException("parallelism must be positive");
        }
    }

    /**
     * 在有限并行批次中访问每个项目索引
     *
     * @param itemCount 需要访问的项目索引数量
     * @param batchSize 一次处理中处理的索引数量上限
     * @param action    每个索引对应一次操作
     */
    static void forEachBatchIndex(int itemCount, int batchSize, IntConsumer action) {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive");
        }
        for (int batchStart = 0; batchStart < itemCount; batchStart += batchSize) {
            int batchEnd = Math.min(batchStart + batchSize, itemCount);
            IntStream.range(batchStart, batchEnd).parallel().forEach(action);
        }
    }

    /**
     * 使用策略起始类型和单位金额，对一个策略执行滚动前推测试。
     *
     * <p>
     * 这个和其他的单策略滚动前推重载在每次折时都会评估相同的策略实例，因此规则状态会在不同折之间传递；使用重载时，需要采用策略工厂来实现独立的折（参见
     * {@link StrategyWalkForwardExecutor}）。
     * </p>
     *
     * @param strategy 待执行的策略
     * @param config   滚动前推配置
     * @return 滚动前推执行结果
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutionResult executeWalkForward(Strategy strategy, WalkForwardConfig config) {
        Objects.requireNonNull(strategy, "strategy");
        Num unitAmount = seriesManager.getBarSeries().numFactory().one();
        return executeWalkForward(strategy, unitAmount, strategy.getStartingType(), config, null);
    }

    /**
     * 对一个策略执行滚动前推的测试，其中明确指定了具体的数据量和该策略的起始交易类型。
     *
     * @param strategy 待执行的策略
     * @param amount   用于开仓/平仓的金额
     * @param config   滚动前推配置
     * @return 滚动前推执行结果
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutionResult executeWalkForward(Strategy strategy, Num amount,
            WalkForwardConfig config) {
        Objects.requireNonNull(strategy, "strategy");
        return executeWalkForward(strategy, amount, strategy.getStartingType(), config, null);
    }

    /**
     * 执行一种策略的滚动前推测试，其中明确指定了具体的数据量和交易类型。
     *
     * @param strategy  待执行的策略
     * @param amount    用于开仓/平仓的金额
     * @param tradeType 开仓交易类型
     * @param config    滚动前推配置
     * @return 滚动前推执行结果
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutionResult executeWalkForward(Strategy strategy, Num amount,
            Trade.TradeType tradeType, WalkForwardConfig config) {
        return executeWalkForward(strategy, amount, tradeType, config, null);
    }

    /**
     * 执行一种策略的滚动前推测试，并可选提供每折后的进度回调。
     *
     * @param strategy         待执行的策略
     * @param amount           用于开仓/平仓的金额
     * @param tradeType        开仓交易类型
     * @param config           滚动前推配置
     * @param progressCallback 可选的回调函数，接收已完成的折数
     * @return 滚动前推执行结果
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutionResult executeWalkForward(Strategy strategy, Num amount,
            Trade.TradeType tradeType, WalkForwardConfig config, Consumer<Integer> progressCallback) {
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(tradeType, "tradeType");
        Objects.requireNonNull(config, "config");
        return walkForwardExecutor().execute(strategy, tradeType, amount, config, progressCallback);
    }

    /**
     * 执行针对一种策略的滚动前推测试，该策略使用动态开仓数量提供器，并且策略的起始交易类型也是动态的。
     *
     * @param strategy      待执行的策略
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @param config        滚动前推配置
     * @return 滚动前推执行结果
     * @since 0.22.9
     */
    public StrategyWalkForwardExecutionResult executeWalkForward(Strategy strategy, PositionSizer positionSizer,
            WalkForwardConfig config) {
        Objects.requireNonNull(strategy, "strategy");
        return executeWalkForward(strategy, positionSizer, strategy.getStartingType(), config, null);
    }

    /**
     * 执行针对一种策略的滚动前推测试，该策略采用动态开仓量提供器和明确的交易类型。
     *
     * @param strategy      待执行的策略
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @param tradeType     开仓交易类型
     * @param config        滚动前推配置
     * @return 滚动前推执行结果
     * @since 0.22.9
     */
    public StrategyWalkForwardExecutionResult executeWalkForward(Strategy strategy, PositionSizer positionSizer,
            Trade.TradeType tradeType, WalkForwardConfig config) {
        return executeWalkForward(strategy, positionSizer, tradeType, config, null);
    }

    /**
     * 执行一项策略的滚动前推测试，该策略使用动态开仓数量提供器，并且具有可选的每轮进展回调。
     *
     * @param strategy         待执行的策略
     * @param positionSizer    动态仓位计算器（用于开仓）
     * @param tradeType        开仓交易类型
     * @param config           滚动前推配置
     * @param progressCallback 可选的回调函数，接收已完成的折数
     * @return 滚动前推执行结果
     * @since 0.22.9
     */
    public StrategyWalkForwardExecutionResult executeWalkForward(Strategy strategy, PositionSizer positionSizer,
            Trade.TradeType tradeType, WalkForwardConfig config, Consumer<Integer> progressCallback) {
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(positionSizer, "positionSizer");
        Objects.requireNonNull(tradeType, "tradeType");
        Objects.requireNonNull(config, "config");
        return walkForwardExecutor().execute(strategy, tradeType, positionSizer, config, progressCallback);
    }

    /**
     * 每次独立折时，都采用新的策略执行滚动前推的测试。
     *
     * @param strategy         结果的原始策略快照
     * @param strategyFactory  工厂为每个周期创建新的策略
     * @param positionSizer    动态仓位计算器（用于开仓）
     * @param tradeType        开仓交易类型
     * @param config           滚动前推配置
     * @param progressCallback 可选的回调函数，接收已完成的折数
     * @return 滚动前推执行结果
     * @since 0.29.1
     */
    public StrategyWalkForwardExecutionResult executeWalkForward(Strategy strategy,
            Function<WalkForwardSplit, Strategy> strategyFactory, PositionSizer positionSizer,
            Trade.TradeType tradeType, WalkForwardConfig config, Consumer<Integer> progressCallback) {
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(strategyFactory, "strategyFactory");
        Objects.requireNonNull(positionSizer, "positionSizer");
        Objects.requireNonNull(tradeType, "tradeType");
        Objects.requireNonNull(config, "config");
        StrategyWalkForwardExecutor executor = new StrategyWalkForwardExecutor(seriesManager, tradingStatementGenerator,
                new AnchoredExpandingWalkForwardSplitter());
        return executor.execute(strategy, strategyFactory, tradeType, positionSizer, config, progressCallback);
    }

    /**
     * 使用策略起始类型和单位金额，对一个策略进行标准回测和滚动前推评估。
     *
     * @param strategy 待执行的策略
     * @param config   滚动前推配置
     * @return 组合回测与滚动前推的结果
     * @since 0.22.4
     */
    public BacktestAndWalkForwardResult executeWithWalkForward(Strategy strategy, WalkForwardConfig config) {
        Objects.requireNonNull(strategy, "strategy");
        Num unitAmount = seriesManager.getBarSeries().numFactory().one();
        return executeWithWalkForward(strategy, unitAmount, strategy.getStartingType(), config);
    }

    /**
     * 对一个策略进行标准回测和滚动前推评估，其中明确指出了具体的金额和策略起始交易类型。
     *
     * @param strategy 待执行的策略
     * @param amount   用于开仓/平仓的金额
     * @param config   滚动前推配置
     * @return 组合回测与滚动前推的结果
     * @since 0.22.4
     */
    public BacktestAndWalkForwardResult executeWithWalkForward(Strategy strategy, Num amount,
            WalkForwardConfig config) {
        Objects.requireNonNull(strategy, "strategy");
        return executeWithWalkForward(strategy, amount, strategy.getStartingType(), config);
    }

    /**
     * 对一个策略进行标准回测和滚动前推评估。
     *
     * @param strategy  待执行的策略
     * @param amount    用于开仓/平仓的金额
     * @param tradeType 开仓交易类型
     * @param config    滚动前推配置
     * @return 组合回测与滚动前推的结果
     * @since 0.22.4
     */
    public BacktestAndWalkForwardResult executeWithWalkForward(Strategy strategy, Num amount, Trade.TradeType tradeType,
            WalkForwardConfig config) {
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(tradeType, "tradeType");
        Objects.requireNonNull(config, "config");

        // 两个阶段共享同一个捕获窗口，因此合并后的结果呈现为一组 K 线。
        BarSeries baseline = BacktestExecutionResult.snapshot(seriesManager.getBarSeries());
        BacktestExecutionResult backtestResult = executeWithRuntimeReport(List.of(strategy), null, DEFAULT_BATCH_SIZE,
                0, (candidate, startIndex, finishIndex) -> seriesManager.run(candidate, tradeType, amount, startIndex,
                        finishIndex),
                baseline);
        StrategyWalkForwardExecutionResult walkForwardResult = walkForwardExecutor().execute(strategy, tradeType,
                amount, config, null, baseline);
        return new BacktestAndWalkForwardResult(backtestResult, walkForwardResult);
    }

    /**
     * 对一个采用动态开仓器的策略进行标准回测和滚动前推评估。
     *
     * @param strategy      待执行的策略
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @param config        滚动前推配置
     * @return 组合回测与滚动前推的结果
     * @since 0.22.9
     */
    public BacktestAndWalkForwardResult executeWithWalkForward(Strategy strategy, PositionSizer positionSizer,
            WalkForwardConfig config) {
        Objects.requireNonNull(strategy, "strategy");
        return executeWithWalkForward(strategy, positionSizer, strategy.getStartingType(), config);
    }

    /**
     * 对一个策略进行标准回测和滚动前推评估。
     *
     * @param strategy      待执行的策略
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @param tradeType     开仓交易类型
     * @param config        滚动前推配置
     * @return 组合回测与滚动前推的结果
     * @since 0.22.9
     */
    public BacktestAndWalkForwardResult executeWithWalkForward(Strategy strategy, PositionSizer positionSizer,
            Trade.TradeType tradeType, WalkForwardConfig config) {
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(positionSizer, "positionSizer");
        Objects.requireNonNull(tradeType, "tradeType");
        Objects.requireNonNull(config, "config");

        BarSeries baseline = BacktestExecutionResult.snapshot(seriesManager.getBarSeries());
        BacktestExecutionResult backtestResult = executeWithRuntimeReport(List.of(strategy), null, DEFAULT_BATCH_SIZE,
                0, (candidate, startIndex, finishIndex) -> seriesManager.run(candidate, tradeType, positionSizer,
                        startIndex, finishIndex),
                baseline);
        StrategyWalkForwardExecutionResult walkForwardResult = walkForwardExecutor().execute(strategy, tradeType,
                positionSizer, config, null, baseline);
        return new BacktestAndWalkForwardResult(backtestResult, walkForwardResult);
    }

    /**
     * 执行策略，并根据某个分析指标仅返回排名前K 的结果，采用流式处理方法以最小化内存使用。
     * <p>
     * 这种方法非常适合策略数量非常庞大的情况（如 10,000 种以上），此时你只需要关注表现最好的策略。该方法使用最小堆来仅跟踪排名前K
     * 的策略，立即丢弃表现较差的策略，以最小化内存压力。
     * </p>
     * <p>
     * 内存使用量为O(K + batchSize)，而非O(strategyCount)，这使得该算法适用于大规模参数扫描。
     * </p>
     * <p>
     * 在评估过程中出现失败的策略会被单独记录，其失败程度为警告级别，而其余策略仍会继续竞争前K 名。只有当所有策略都失败时，执行才会失败。
     * </p>
     *
     * @param strategies       需要评估的策略
     * @param amount           用于开仓/平仓的金额
     * @param tradeType        第 {@link Trade.TradeType} 个用于开仓
     * @param criterion        用于评估策略的分析指标（数值越高表示越优）
     * @param topK             最多可返回的策略数量
     * @param progressCallback 可选的回调函数，用于进度更新（接收完成计数）。可能为 null。
     * @return 仅包含前K 种策略的执行结果和运行报告
     *
     * @since 0.19
     */
    public BacktestExecutionResult executeAndKeepTopK(List<Strategy> strategies, Num amount, Trade.TradeType tradeType,
            AnalysisCriterion criterion, int topK, Consumer<Integer> progressCallback) {
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(tradeType, "tradeType must not be null");
        return executeAndKeepTopK(strategies, criterion, topK, progressCallback, (strategy, startIndex,
                finishIndex) -> seriesManager.run(strategy, tradeType, amount, startIndex, finishIndex));
    }

    /**
     * 执行策略，并根据特定分析指标仅返回排名前K 的结果，采用流式处理方式和动态入口定位机制。
     *
     * @param strategies       需要评估的策略
     * @param positionSizer    动态仓位计算器（用于开仓）
     * @param tradeType        第 {@link Trade.TradeType} 个用于开仓
     * @param criterion        用于评估策略的分析指标（数值越高表示越优）
     * @param topK             最多可返回的策略数量
     * @param progressCallback 可选的回调函数，用于进度更新（接收完成计数）。可能为 null。
     * @return 仅包含前K 种策略的执行结果和运行报告
     * @since 0.22.9
     */
    public BacktestExecutionResult executeAndKeepTopK(List<Strategy> strategies, PositionSizer positionSizer,
            Trade.TradeType tradeType, AnalysisCriterion criterion, int topK, Consumer<Integer> progressCallback) {
        Objects.requireNonNull(positionSizer, "positionSizer must not be null");
        Objects.requireNonNull(tradeType, "tradeType must not be null");
        return executeAndKeepTopK(strategies, criterion, topK, progressCallback, (strategy, startIndex,
                finishIndex) -> seriesManager.run(strategy, tradeType, positionSizer, startIndex, finishIndex));
    }

    private BacktestExecutionResult executeAndKeepTopK(List<Strategy> strategies, AnalysisCriterion criterion, int topK,
            Consumer<Integer> progressCallback, WindowRunner windowRunner) {
        Objects.requireNonNull(strategies, "strategies must not be null");
        Objects.requireNonNull(criterion, "criterion must not be null");
        Objects.requireNonNull(windowRunner, "windowRunner must not be null");
        if (topK <= 0) {
            throw new IllegalArgumentException("topK must be positive");
        }
        BarSeries managedSeries = seriesManager.getBarSeries();
        BarSeries baseline = BacktestExecutionResult.snapshot(managedSeries);
        if (strategies.isEmpty()) {
            latestFailures = List.of();
            return BacktestExecutionResult.capture(managedSeries, new ArrayList<>(), BacktestRuntimeReport.empty(),
                    List.of(), baseline);
        }
        ConcurrentLinkedQueue<BacktestExecutionResult.StrategyFailure> executionFailures = new ConcurrentLinkedQueue<>();
        int strategyCount = strategies.size();
        int effectiveTopK = Math.min(topK, strategyCount);

        Comparator<StrategyEvaluation> bestFirstComparator = createBestFirstComparator(criterion);
        PriorityQueue<StrategyEvaluation> topStrategies = new PriorityQueue<>(effectiveTopK + 1,
                bestFirstComparator.reversed());

        ConcurrentLinkedQueue<StrategyEvaluation> batchResults = new ConcurrentLinkedQueue<>();
        // 如果未提供任何默认的无操作回调，则使用默认的无操作回调，并为日志记录回调设置总策略。
        Consumer<Integer> effectiveCallback = ProgressCompletion.withTotalStrategies(
                progressCallback != null ? progressCallback : ProgressCompletion.noOp(), strategyCount);
        ProgressTracker progressTracker = ProgressTracker.create(effectiveCallback);

        long overallStart = System.nanoTime();

        // 根据策略数量确定批量大小。
        int batchSize = strategyCount > LARGE_COUNT_THRESHOLD ? SMALL_BATCH_SIZE : DEFAULT_BATCH_SIZE;

        Strategy[] strategyArray = strategies.toArray(Strategy[]::new);
        Function<Strategy, TradingStatement> statementRunner = statementRunner(windowRunner, baseline);
        long[] durationNanos = new long[strategyCount];
        boolean[] successFlags = new boolean[strategyCount];

        // 批量处理
        for (int batchStart = 0; batchStart < strategyCount; batchStart += batchSize) {
            int batchEnd = Math.min(batchStart + batchSize, strategyCount);
            final int batchStartFinal = batchStart;

            batchResults.clear();

            IntStream.range(0, batchEnd - batchStart).parallel().forEach(localIndex -> {
                int globalIndex = batchStartFinal + localIndex;
                Strategy strategy = strategyArray[globalIndex];

                long strategyStart = System.nanoTime();
                try {
                    TradingStatement statement = statementRunner.apply(strategy);
                    long duration = System.nanoTime() - strategyStart;
                    durationNanos[globalIndex] = duration;
                    Num criterionValue = criterion.calculate(baseline, statement.getTradingRecord());
                    batchResults.add(new StrategyEvaluation(statement, criterionValue, globalIndex));
                    successFlags[globalIndex] = true;
                } catch (RuntimeException e) {
                    durationNanos[globalIndex] = System.nanoTime() - strategyStart;
                    recordStrategyFailure(strategy, e, executionFailures);
                } finally {
                    if (progressTracker != null) {
                        progressTracker.reportCompletion();
                    }
                }
            });

            // 将批量结果合并到 top-K 堆中
            for (StrategyEvaluation evaluation : batchResults) {
                if (topStrategies.size() < effectiveTopK) {
                    topStrategies.offer(evaluation);
                } else {
                    // Heap 已满——与最糟糕的策略相比
                    StrategyEvaluation worst = topStrategies.peek();
                    if (worst != null) {
                        if (bestFirstComparator.compare(evaluation, worst) < 0) {
                            topStrategies.poll(); // 移除最差记录
                            topStrategies.offer(evaluation); // 添加新项
                        }
                    }
                }
            }

            // 在进入下一个有界批次之前，先清除当前批次的结果。
            batchResults.clear();
        }

        Duration overallRuntime = Duration.ofNanos(System.nanoTime() - overallStart);
        publishStrategyFailures(executionFailures);

        if (executionFailures.size() == strategyCount) {
            throw allStrategiesFailed(strategyCount, executionFailures);
        }

        // 提取顶级策略，并按正确顺序排序（最好排在最前面）
        List<StrategyEvaluation> sortedEvaluations = new ArrayList<>(topStrategies);
        sortedEvaluations.sort(bestFirstComparator); // 使用非反转比较器进行排序（从最好到最坏）
        List<TradingStatement> resultStatements = new ArrayList<>(sortedEvaluations.size());
        for (StrategyEvaluation evaluation : sortedEvaluations) {
            resultStatements.add(evaluation.statement());
        }

        // 构建运行时报告（近似的，因为我们不跟踪所有单独的时间点）
        List<BacktestRuntimeReport.StrategyRuntime> strategyRuntimes = new ArrayList<>(sortedEvaluations.size());
        for (StrategyEvaluation evaluation : sortedEvaluations) {
            Duration runtime = Duration.ofNanos(durationNanos[evaluation.index()]);
            strategyRuntimes
                    .add(new BacktestRuntimeReport.StrategyRuntime(evaluation.statement().getStrategy(), runtime));
        }

        // 仅从成功的交易周期中计算汇总统计数据。
        long[] successfulDurations = new long[strategyCount];
        int successfulCount = 0;
        for (int i = 0; i < strategyCount; i++) {
            if (successFlags[i]) {
                successfulDurations[successfulCount++] = durationNanos[i];
            }
        }
        BacktestRuntimeReport runtimeReport = buildRuntimeReport(Arrays.copyOf(successfulDurations, successfulCount),
                overallRuntime, strategyRuntimes);

        return BacktestExecutionResult.capture(managedSeries, resultStatements, runtimeReport,
                executionFailures.stream().toList(), baseline);
    }

    private StrategyWalkForwardExecutor walkForwardExecutor() {
        return new StrategyWalkForwardExecutor(seriesManager, tradingStatementGenerator,
                new AnchoredExpandingWalkForwardSplitter());
    }

    /**
     * 将窗口运行器绑定到基线窗口，并针对基线报告每个交易记录。在窗口的最后一根 K 线之后，运行不会进行交易，因此报表中使用的 K
     * 线数量与交易记录中的数量完全一致。
     */
    private Function<Strategy, TradingStatement> statementRunner(WindowRunner windowRunner, BarSeries baseline) {
        int startIndex = baseline.getBeginIndex();
        int finishIndex = baseline.getEndIndex();
        return strategy -> tradingStatementGenerator.generate(strategy,
                windowRunner.run(strategy, startIndex, finishIndex), baseline);
    }

    /** 在管理序列的明确索引窗口内运行一种策略。 */
    @FunctionalInterface
    private interface WindowRunner {
        TradingRecord run(Strategy strategy, int startIndex, int finishIndex);
    }

    private Comparator<StrategyEvaluation> createBestFirstComparator(AnalysisCriterion criterion) {
        return (left, right) -> {
            Num leftValue = left.criterionValue();
            Num rightValue = right.criterionValue();

            boolean leftNaN = leftValue.isNaN();
            boolean rightNaN = rightValue.isNaN();
            if (leftNaN && rightNaN) {
                return Integer.compare(left.index(), right.index());
            }
            if (leftNaN) {
                return 1;
            }
            if (rightNaN) {
                return -1;
            }

            if (criterion.betterThan(leftValue, rightValue)) {
                return -1;
            }
            if (criterion.betterThan(rightValue, leftValue)) {
                return 1;
            }

            int naturalComparison = leftValue.compareTo(rightValue);
            if (naturalComparison != 0) {
                return naturalComparison;
            }

            return Integer.compare(left.index(), right.index());
        };
    }

    private static final class StrategyEvaluation {

        private final TradingStatement statement;
        private final Num criterionValue;
        private final int index;

        private StrategyEvaluation(TradingStatement statement, Num criterionValue, int index) {
            this.statement = statement;
            this.criterionValue = criterionValue;
            this.index = index;
        }

        private TradingStatement statement() {
            return statement;
        }

        private Num criterionValue() {
            return criterionValue;
        }

        private int index() {
            return index;
        }
    }

    /**
     * 单策略回测与滚动前推执行的综合结果。
     *
     * @param backtest    标准回测输出
     * @param walkForward 滚动前推输出
     * @since 0.22.4
     */
    public record BacktestAndWalkForwardResult(BacktestExecutionResult backtest,
            StrategyWalkForwardExecutionResult walkForward) {

        /**
         * 创建经过验证的合并结果
         *
         * @param backtest    标准回测输出
         * @param walkForward 滚动前推输出
         * @since 0.22.4
         */
        public BacktestAndWalkForwardResult {
            backtest = Objects.requireNonNull(backtest, "backtest");
            walkForward = Objects.requireNonNull(walkForward, "walkForward");
        }
    }

    /**
     * 通过固定数量的平台工作者来执行策略。每个工作者会争夺下一个策略索引，避免了按策略分配任务以及 ForkJoinPool 嵌套并行性语义问题。
     */
    private void executeBounded(Strategy[] strategyArray, TradingStatement[] statements, long[] durations,
            Function<Strategy, TradingStatement> statementRunner, Consumer<Integer> progressCallback, int parallelism,
            ConcurrentLinkedQueue<BacktestExecutionResult.StrategyFailure> failureLedger) {
        int workerCount = Math.min(parallelism, strategyArray.length);
        ExecutorService workerExecutor = Executors.newFixedThreadPool(workerCount);
        AtomicInteger nextStrategyIndex = new AtomicInteger();
        ProgressTracker progressTracker = ProgressTracker.create(progressCallback);
        ExecutorCompletionService<Void> completedWorkers = new ExecutorCompletionService<>(workerExecutor);

        try {
            for (int worker = 0; worker < workerCount; worker++) {
                completedWorkers.submit(() -> {
                    int index;
                    while (!Thread.currentThread().isInterrupted()
                            && (index = nextStrategyIndex.getAndIncrement()) < strategyArray.length) {
                        executeSingleStrategy(index, strategyArray, statements, durations, statementRunner,
                                progressTracker, failureLedger);
                    }
                    if (Thread.currentThread().isInterrupted()) {
                        throw new IllegalStateException("Bounded backtest worker interrupted");
                    }
                }, null);
            }
            for (int workerIndex = 0; workerIndex < workerCount; workerIndex++) {
                completedWorkers.take().get();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for bounded backtest execution", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Bounded backtest worker failed", cause);
        } finally {
            workerExecutor.shutdownNow();
            workerExecutor.close();
        }
    }

    /**
     * 使用无限制并行执行方式执行策略（标准行为）。
     */
    private void executeUnbounded(Strategy[] strategyArray, TradingStatement[] statements, long[] durations,
            Function<Strategy, TradingStatement> statementRunner, Consumer<Integer> progressCallback,
            ConcurrentLinkedQueue<BacktestExecutionResult.StrategyFailure> failureLedger) {
        int strategyCount = strategyArray.length;
        ProgressTracker progressTracker = ProgressTracker.create(progressCallback);

        IntStream indexStream = IntStream.range(0, strategyCount);
        if (strategyCount > 1) {
            indexStream = indexStream.parallel();
        }

        indexStream.forEach(index -> executeSingleStrategy(index, strategyArray, statements, durations, statementRunner,
                progressTracker, failureLedger));
    }

    /**
     * 以有限批次的方式执行策略，以防止内存耗尽。每个批次会并行处理，但批次之间会按顺序排列，因此当一个批次完成之后，下一个批次开始之前，该批次的状态可能已无法访问。
     */
    private void executeBatched(Strategy[] strategyArray, TradingStatement[] statements, long[] durations,
            Function<Strategy, TradingStatement> statementRunner, Consumer<Integer> progressCallback, int batchSize,
            ConcurrentLinkedQueue<BacktestExecutionResult.StrategyFailure> failureLedger) {
        int strategyCount = strategyArray.length;
        ProgressTracker progressTracker = ProgressTracker.create(progressCallback);

        forEachBatchIndex(strategyCount, batchSize, index -> executeSingleStrategy(index, strategyArray, statements,
                durations, statementRunner, progressTracker, failureLedger));
    }

    /**
     * 独立执行一种策略：一种失败策略会记录一个失败条目并被跳过，而健康的策略则保持其结果。进度始终会被报告，因此并行批次不会因失败策略而陷入死锁。
     */
    private void executeSingleStrategy(int index, Strategy[] strategyArray, TradingStatement[] statements,
            long[] durations, Function<Strategy, TradingStatement> statementRunner, ProgressTracker progressTracker,
            ConcurrentLinkedQueue<BacktestExecutionResult.StrategyFailure> failureLedger) {
        Strategy strategy = strategyArray[index];
        long strategyStart = System.nanoTime();
        try {
            statements[index] = statementRunner.apply(strategy);
            durations[index] = System.nanoTime() - strategyStart;
        } catch (RuntimeException e) {
            durations[index] = System.nanoTime() - strategyStart;
            recordStrategyFailure(strategy, e, failureLedger);
        } finally {
            if (progressTracker != null) {
                progressTracker.reportCompletion();
            }
        }
    }

    /**
     * 记录了一个失败的策略，并生成了警告日志。该策略的槽位为空，批量处理将继续使用剩余的策略。
     *
     * @param strategy 失败的策略
     * @param failure  在评估策略时抛出异常。
     */
    private void recordStrategyFailure(Strategy strategy, RuntimeException failure,
            ConcurrentLinkedQueue<BacktestExecutionResult.StrategyFailure> failureLedger) {
        failureLedger.add(new BacktestExecutionResult.StrategyFailure(strategy, failure));
        log.warn("Strategy [{}] failed during backtest execution: {}", strategy.getName(), failure.getMessage(),
                failure);
    }

    private static final class ProgressTracker {

        private final Consumer<Integer> callback;
        private final ReentrantLock lock = new ReentrantLock();
        private final Condition ready = lock.newCondition();
        private int completedCount = 0;
        private int nextToReport = 1;

        private ProgressTracker(Consumer<Integer> callback) {
            this.callback = callback;
        }

        static ProgressTracker create(Consumer<Integer> callback) {
            return callback == null ? null : new ProgressTracker(callback);
        }

        void reportCompletion() {
            int completionOrder;
            lock.lock();
            try {
                completionOrder = ++completedCount;
                while (completionOrder != nextToReport) {
                    ready.await();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while reporting progress", e);
            } finally {
                lock.unlock();
            }

            try {
                callback.accept(completionOrder);
            } finally {
                lock.lock();
                try {
                    nextToReport++;
                    ready.signalAll();
                } finally {
                    lock.unlock();
                }
            }
        }
    }

    private BacktestRuntimeReport buildRuntimeReport(long[] durations, Duration overallRuntime,
            List<BacktestRuntimeReport.StrategyRuntime> strategyRuntimes) {
        LongSummaryStatistics summaryStatistics = Arrays.stream(durations).summaryStatistics();
        if (summaryStatistics.getCount() == 0) {
            return new BacktestRuntimeReport(overallRuntime, Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ZERO,
                    strategyRuntimes);
        }

        long[] sortedDurations = durations.clone();
        Arrays.sort(sortedDurations);
        int midPoint = sortedDurations.length / 2;
        long medianNanos;
        if (sortedDurations.length % 2 == 0) {
            medianNanos = (sortedDurations[midPoint - 1] + sortedDurations[midPoint]) / 2;
        } else {
            medianNanos = sortedDurations[midPoint];
        }

        Duration min = Duration.ofNanos(summaryStatistics.getMin());
        Duration max = Duration.ofNanos(summaryStatistics.getMax());
        Duration average = Duration.ofNanos(Math.round(summaryStatistics.getAverage()));
        Duration median = Duration.ofNanos(medianNanos);

        return new BacktestRuntimeReport(overallRuntime, min, max, average, median, strategyRuntimes);
    }
}
