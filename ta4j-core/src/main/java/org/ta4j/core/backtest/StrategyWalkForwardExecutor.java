/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.ta4j.core.BarSeries;
import org.ta4j.core.ConcurrentBarSeries;
import org.ta4j.core.Strategy;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.num.Num;
import org.ta4j.core.reports.TradingStatement;
import org.ta4j.core.reports.TradingStatementGenerator;
import org.ta4j.core.walkforward.AnchoredExpandingWalkForwardSplitter;
import org.ta4j.core.walkforward.WalkForwardConfig;
import org.ta4j.core.walkforward.WalkForwardRunResult;
import org.ta4j.core.walkforward.WalkForwardRuntimeReport;
import org.ta4j.core.walkforward.WalkForwardSplit;
import org.ta4j.core.walkforward.WalkForwardSplitter;

/**
 * 通过与回测一致的 API 对单个策略执行滚动前推测试。 执行开始时获取序列窗口并据此划分各折。执行各折时不持有序列锁，因此实盘使用的
 * {@link ConcurrentBarSeries} 仍可接收写入。 若执行完成前窗口内的 K 线发生变化，则抛出
 * {@link IllegalStateException}。追加到窗口之后的 K 线不参与本次计算。 每折结束时清仓。若最后一根 K
 * 线上仍有未平仓头寸，则以该根 K 线的收盘价平仓并计收交易成本（参见 {@link ExitOnRunEndModel}）。
 * 这样各折之间不会传递未平仓头寸，交易记录也可串联。
 * <p>
 * 接收单个 {@link Strategy} 的重载在各折中复用同一实例，因此规则状态（例如已触发的
 * {@link org.ta4j.core.rules.JustOnceRule}）会延续到下一折。 要为每折构建独立策略，请使用接收
 * {@code Function<WalkForwardSplit, Strategy>} 工厂的重载。
 * </p>
 *
 * @since 0.22.4
 */
public class StrategyWalkForwardExecutor {

    private static final Logger log = LoggerFactory.getLogger(StrategyWalkForwardExecutor.class);

    private final BarSeriesManager seriesManager;
    private final TradingStatementGenerator tradingStatementGenerator;
    private final WalkForwardSplitter splitter;

    /**
     * 创建一个具有默认成本和成交模型的执行器。
     *
     * @param series 输入 K 线序列
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutor(BarSeries series) {
        this(series, new TradingStatementGenerator(), new ZeroCostModel(), new ZeroCostModel(),
                new TradeOnNextOpenModel());
    }

    /**
     * 创建一个具有明确成本和成交模型的执行器。
     *
     * @param series               输入 K 线序列
     * @param transactionCostModel 交易成本模型
     * @param holdingCostModel     持仓成本模型
     * @param tradeExecutionModel  成交模型
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutor(BarSeries series, CostModel transactionCostModel, CostModel holdingCostModel,
            TradeExecutionModel tradeExecutionModel) {
        this(series, new TradingStatementGenerator(), transactionCostModel, holdingCostModel, tradeExecutionModel);
    }

    /**
     * 创建一个具有显式语句生成器的执行器。
     *
     * @param series                    输入 K 线序列
     * @param tradingStatementGenerator 交易报告生成器
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutor(BarSeries series, TradingStatementGenerator tradingStatementGenerator) {
        this(series, tradingStatementGenerator, new ZeroCostModel(), new ZeroCostModel(), new TradeOnNextOpenModel());
    }

    /**
     * 使用指定的交易报告生成器、成本模型和成交模型创建执行器。
     *
     * @param series                    输入 K 线序列
     * @param tradingStatementGenerator 交易报告生成器
     * @param transactionCostModel      交易成本模型
     * @param holdingCostModel          持仓成本模型
     * @param tradeExecutionModel       成交模型
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutor(BarSeries series, TradingStatementGenerator tradingStatementGenerator,
            CostModel transactionCostModel, CostModel holdingCostModel, TradeExecutionModel tradeExecutionModel) {
        this(new BarSeriesManager(series, transactionCostModel, holdingCostModel, tradeExecutionModel),
                tradingStatementGenerator, new AnchoredExpandingWalkForwardSplitter());
    }

    StrategyWalkForwardExecutor(BarSeriesManager seriesManager, TradingStatementGenerator tradingStatementGenerator,
            WalkForwardSplitter splitter) {
        this.seriesManager = Objects.requireNonNull(seriesManager, "seriesManager").exitingOnRunEnd();
        this.tradingStatementGenerator = Objects.requireNonNull(tradingStatementGenerator, "tradingStatementGenerator");
        this.splitter = Objects.requireNonNull(splitter, "splitter");
    }

    /**
     * 按策略指定的开仓方向，以一个单位的交易数量执行的滚动前推测试。
     *
     * @param strategy 待执行的策略
     * @param config   滚动前推配置
     * @return 执行结果
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutionResult execute(Strategy strategy, WalkForwardConfig config) {
        Objects.requireNonNull(strategy, "strategy");
        Num amount = seriesManager.getBarSeries().numFactory().one();
        return execute(strategy, strategy.getStartingType(), amount, config, null);
    }

    /**
     * 执行滚动前推测试，指定开仓方向，交易数量为一个单位。
     *
     * @param strategy  待执行的策略
     * @param tradeType 开仓交易类型
     * @param config    滚动前推配置
     * @return 执行结果
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutionResult execute(Strategy strategy, Trade.TradeType tradeType,
            WalkForwardConfig config) {
        Num amount = seriesManager.getBarSeries().numFactory().one();
        return execute(strategy, tradeType, amount, config, null);
    }

    /**
     * 按指定的交易数量执行滚动前推测试。
     *
     * @param strategy  待执行的策略
     * @param tradeType 开仓交易类型
     * @param amount    开仓或平仓的交易数量
     * @param config    滚动前推配置
     * @return 执行结果
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutionResult execute(Strategy strategy, Trade.TradeType tradeType, Num amount,
            WalkForwardConfig config) {
        return execute(strategy, tradeType, amount, config, null);
    }

    /**
     * 使用指定的开仓方向和动态仓位计算器执行滚动前推测试。
     *
     * @param strategy      待执行的策略
     * @param tradeType     开仓交易类型
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @param config        滚动前推配置
     * @return 执行结果
     * @since 0.22.9
     */
    public StrategyWalkForwardExecutionResult execute(Strategy strategy, Trade.TradeType tradeType,
            PositionSizer positionSizer, WalkForwardConfig config) {
        return execute(strategy, tradeType, positionSizer, config, null);
    }

    /**
     * 使用策略指定的开仓方向和动态仓位计算器执行滚动前推测试。
     *
     * @param strategy      待执行的策略
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @param config        滚动前推配置
     * @return 执行结果
     * @since 0.22.9
     */
    public StrategyWalkForwardExecutionResult execute(Strategy strategy, PositionSizer positionSizer,
            WalkForwardConfig config) {
        Objects.requireNonNull(strategy, "strategy");
        return execute(strategy, strategy.getStartingType(), positionSizer, config, null);
    }

    /**
     * 执行滚动前推测试，可选择在每折完成后回调以报告进度。
     *
     * @param strategy         待执行的策略
     * @param tradeType        开仓交易类型
     * @param amount           开仓或平仓的交易数量
     * @param config           滚动前推配置
     * @param progressCallback 可选的回调函数，用于接收已处理的折数（包括成功和失败的折）
     * @return 执行结果
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutionResult execute(Strategy strategy, Trade.TradeType tradeType, Num amount,
            WalkForwardConfig config, Consumer<Integer> progressCallback) {
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(tradeType, "tradeType");
        return execute(strategy, tradeType, amount, config, progressCallback,
                BacktestExecutionResult.snapshot(seriesManager.getBarSeries()));
    }

    /** 在调用者已经捕获并共享的窗口内执行。 */
    StrategyWalkForwardExecutionResult execute(Strategy strategy, Trade.TradeType tradeType, Num amount,
            WalkForwardConfig config, Consumer<Integer> progressCallback, BarSeries baseline) {
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(tradeType, "tradeType");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(config, "config");
        return execute(strategy, config, progressCallback, ignored -> strategy, (foldStrategy, split) -> seriesManager
                .run(foldStrategy, tradeType, amount, split.testStart(), split.testEnd()), baseline);
    }

    /**
     * 使用动态仓位计算器执行滚动前推测试，可选择在每折结束后回调以报告进度。
     *
     * @param strategy         待执行的策略
     * @param tradeType        开仓交易类型
     * @param positionSizer    动态仓位计算器（用于开仓）
     * @param config           滚动前推配置
     * @param progressCallback 可选的回调函数，用于接收已处理的折数（包括成功和失败的折）
     * @return 执行结果
     * @since 0.22.9
     */
    public StrategyWalkForwardExecutionResult execute(Strategy strategy, Trade.TradeType tradeType,
            PositionSizer positionSizer, WalkForwardConfig config, Consumer<Integer> progressCallback) {
        return execute(strategy, ignored -> strategy, tradeType, positionSizer, config, progressCallback);
    }

    /**
     * 执行滚动前推测试，每折分别创建新的策略实例。
     *
     * <p>
     * 提供的 {@code strategy} 被保留为结果中的原始策略快照。该工厂每个周期调用一次，其策略用于记录执行和语句生成。
     * </p>
     *
     * @param strategy         结果的原始策略快照
     * @param strategyFactory  工厂为每个周期创建新的策略
     * @param tradeType        开仓交易类型
     * @param positionSizer    动态仓位计算器（用于开仓）
     * @param config           滚动前推配置
     * @param progressCallback 可选的回调函数，用于接收已处理的折数（包括成功和失败的折）
     * @return 执行结果
     * @since 0.29.1
     */
    public StrategyWalkForwardExecutionResult execute(Strategy strategy,
            Function<WalkForwardSplit, Strategy> strategyFactory, Trade.TradeType tradeType,
            PositionSizer positionSizer, WalkForwardConfig config, Consumer<Integer> progressCallback) {
        return execute(strategy, strategyFactory, tradeType, positionSizer, config, progressCallback,
                BacktestExecutionResult.snapshot(seriesManager.getBarSeries()));
    }

    /** 在调用者已经捕获并共享的窗口内执行。 */
    StrategyWalkForwardExecutionResult execute(Strategy strategy, Trade.TradeType tradeType,
            PositionSizer positionSizer, WalkForwardConfig config, Consumer<Integer> progressCallback,
            BarSeries baseline) {
        return execute(strategy, ignored -> strategy, tradeType, positionSizer, config, progressCallback, baseline);
    }

    private StrategyWalkForwardExecutionResult execute(Strategy strategy,
            Function<WalkForwardSplit, Strategy> strategyFactory, Trade.TradeType tradeType,
            PositionSizer positionSizer, WalkForwardConfig config, Consumer<Integer> progressCallback,
            BarSeries baseline) {
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(strategyFactory, "strategyFactory");
        Objects.requireNonNull(tradeType, "tradeType");
        Objects.requireNonNull(positionSizer, "positionSizer");
        Objects.requireNonNull(config, "config");
        return execute(strategy, config, progressCallback, strategyFactory, (foldStrategy, split) -> seriesManager
                .run(foldStrategy, tradeType, positionSizer, split.testStart(), split.testEnd()), baseline);
    }

    /**
     * 按基准窗口划分各折并生成报告。在实时序列上运行各折时不持有序列锁，结束后验证窗口未发生变化。
     */
    private StrategyWalkForwardExecutionResult execute(Strategy strategy, WalkForwardConfig config,
            Consumer<Integer> progressCallback, Function<WalkForwardSplit, Strategy> strategyFactory,
            BiFunction<Strategy, WalkForwardSplit, TradingRecord> foldRecordRunner, BarSeries baseline) {
        List<WalkForwardSplit> splits = splitter.split(baseline, config);
        if (splits.isEmpty()) {
            BacktestExecutionResult.verifyUnchanged(seriesManager.getBarSeries(), baseline);
            return new StrategyWalkForwardExecutionResult(baseline, strategy, config, List.of(),
                    WalkForwardRuntimeReport.empty());
        }

        Consumer<Integer> effectiveCallback = progressCallback == null ? ProgressCompletion.noOp() : progressCallback;
        List<StrategyWalkForwardExecutionResult.FoldResult> foldResults = new ArrayList<>(splits.size());
        List<WalkForwardRuntimeReport.FoldRuntime> foldRuntimes = new ArrayList<>(splits.size());
        List<WalkForwardRunResult.FoldFailure> foldFailures = new ArrayList<>();

        long overallStart = System.nanoTime();
        int completed = 0;
        for (int splitIndex = 0; splitIndex < splits.size(); splitIndex++) {
            WalkForwardSplit split = splits.get(splitIndex);
            long foldStart = System.nanoTime();
            try {
                Strategy foldStrategy = Objects.requireNonNull(strategyFactory.apply(split), "strategyFactory result");
                TradingRecord foldRecord = foldRecordRunner.apply(foldStrategy, split);
                TradingStatement statement = tradingStatementGenerator.generate(foldStrategy, foldRecord, baseline);
                Duration foldRuntime = Duration.ofNanos(System.nanoTime() - foldStart);

                foldResults.add(
                        new StrategyWalkForwardExecutionResult.FoldResult(split, foldRecord, statement, foldRuntime));
                foldRuntimes.add(
                        new WalkForwardRuntimeReport.FoldRuntime(split.foldId(), foldRuntime, split.testBarCount()));

            } catch (RuntimeException e) {
                String message = "Walk-forward fold " + split.foldId() + " failed";
                log.warn(message + ": {}", e.toString());
                foldFailures.add(new WalkForwardRunResult.FoldFailure(split.foldId(), splitIndex, message, e));
            }
            // 进度回调由调用方负责。将回调放在各折的异常处理范围之外，避免回调抛出的异常使已成功的折被标记为失败。
            // 失败的折仍然会记录进度，因此最终的总数总是等于分割后的总数。
            effectiveCallback.accept(++completed);
        }

        Duration overallRuntime = Duration.ofNanos(System.nanoTime() - overallStart);
        WalkForwardRuntimeReport runtimeReport = buildRuntimeReport(foldRuntimes, overallRuntime);
        BacktestExecutionResult.verifyUnchanged(seriesManager.getBarSeries(), baseline);
        return new StrategyWalkForwardExecutionResult(baseline, strategy, config, foldResults, runtimeReport,
                foldFailures);
    }

    private WalkForwardRuntimeReport buildRuntimeReport(List<WalkForwardRuntimeReport.FoldRuntime> foldRuntimes,
            Duration overallRuntime) {
        if (foldRuntimes.isEmpty()) {
            // 即使没有一折成功完成，运行仍消耗了时间。保留实测总耗时，将各折的汇总字段置零。
            return new WalkForwardRuntimeReport(overallRuntime, Duration.ZERO, Duration.ZERO, Duration.ZERO,
                    Duration.ZERO, List.of());
        }

        List<Duration> durations = new ArrayList<>(foldRuntimes.size());
        for (WalkForwardRuntimeReport.FoldRuntime foldRuntime : foldRuntimes) {
            durations.add(foldRuntime.runtime());
        }

        Duration min = Collections.min(durations);
        Duration max = Collections.max(durations);
        long totalNanos = 0L;
        for (Duration duration : durations) {
            totalNanos += duration.toNanos();
        }
        Duration average = Duration.ofNanos(totalNanos / durations.size());

        List<Duration> sorted = new ArrayList<>(durations);
        sorted.sort(Comparator.naturalOrder());
        int middle = sorted.size() / 2;
        Duration median;
        if (sorted.size() % 2 == 0) {
            long medianNanos = (sorted.get(middle - 1).toNanos() + sorted.get(middle).toNanos()) / 2;
            median = Duration.ofNanos(medianNanos);
        } else {
            median = sorted.get(middle);
        }

        return new WalkForwardRuntimeReport(overallRuntime, min, max, average, median, foldRuntimes);
    }
}
