/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.backtesting;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.*;
import org.ta4j.core.backtest.BacktestExecutionResult;
import org.ta4j.core.backtest.BacktestExecutor;
import org.ta4j.core.backtest.ProgressCompletion;
import org.ta4j.core.criteria.ExpectancyCriterion;
import org.ta4j.core.criteria.pnl.NetProfitCriterion;
import org.ta4j.core.indicators.NetMomentumIndicator;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;
import org.ta4j.core.reports.TradingStatement;
import org.ta4j.core.rules.CrossedDownIndicatorRule;
import org.ta4j.core.rules.CrossedUpIndicatorRule;
import org.ta4j.core.serialization.DurationTypeAdapter;
import ta4jexamples.datasources.JsonFileBarSeriesDataSource;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 性能调优用于回测大量策略。
 * <p>
 * 这个类提供了一个全面的工具，通过系统地测试不同的参数组合，并识别适合您硬件和数据集的最佳设置，来优化回测性能。它有助于调整几个相互关联的性能参数：
 * <ul>
 * <li><b>策略数量：</b> 在单次回测中需要评估的策略数量</li>
 * <li><b>K 线序列大小：</b> 使用的 K 线数量（从数据集中选取最后N 根 K 线）</li>
 * <li><b>最大 K 线数量提示：</b> 通过 {@link BarSeries#getMaximumBarCount()}
 * 控制指标缓存窗口大小，以控制内存使用</li>
 * <li><b>JVM 堆内存大小：</b> 可选：使用具有不同堆内存大小的子 JVM 来寻找最佳的内存配置</li>
 * </ul>
 * <p>
 * 该工具使用基于 NetMomentumIndicator
 * 的非平凡策略来优化垃圾回收和缓存行为。它能够自动检测非线性性能下降（例如，过高的垃圾回收开销或超出预期的增长速度），并推荐最佳的参数组合。
 * <p>
 * <h2>执行模式</h2>
 * <p>
 * 该工具支持四种执行模式：
 * <ol>
 * <li><b>运行一次 (默认):</b> 使用指定参数执行一次回测。适用于快速性能检查或已知最优设置下的生产环境运行。</li>
 * <li><b>进程内调优：</b>通过不同的参数运行多个回测，以找出最佳设置。系统地测试不同的策略计数、K 线计数以及最大 K 线数量提示。</li>
 * <li><b>跨堆调优：</b> 通过不同堆大小的子 JVM 来测试内存配置的影响。每个子 JVM 运行一个完整的调优周期。</li>
 * <li><b>吞吐量控制：</b> 运行固定策略/K 线/缓存矩阵，并编写
 * {@code matrix_performance.json}，其中包含单元格/分钟和假设/分钟，以便进行前后对比。</li>
 * </ol>
 * <p>
 * <h2>使用示例</h2>
 * <p>
 * <h3>示例 1：快速检查性能</h3> 在最近 2,000 根 K 线上对 1,000 个策略执行一次回测：
 *
 * <pre>{@code
 * java BacktestPerformanceTuningHarness \
 *   --strategies 1000 \
 *   --barCount 2000 \
 *   --executionMode full
 * }</pre>
 * <p>
 * <h3>示例 2：寻找最优设置。</h3> 运行调整周期以找出硬件的最优参数：
 *
 * <pre>{@code
 * java BacktestPerformanceTuningHarness \
 *   --tune \
 *   --tuneStrategyStart 2000 \
 *   --tuneStrategyStep 2000 \
 *   --tuneStrategyMax 20000 \
 *   --tuneBarCounts 500,1000,2000,full \
 *   --tuneMaxBarCountHints 0,512,1024,2048 \
 *   --executionMode topK \
 *   --topK 20
 * }</pre>
 *
 * 这将测试策略在 2000 到 20000 之间的计数（以 2000 为步长），涵盖不同的 K 线计数和最大 K 线数量提示，然后推荐最佳配置。
 * <p>
 * <h3>示例 3：测试不同堆大小</h3> 比较不同 JVM 堆大小下的性能：
 *
 * <pre>{@code
 * java BacktestPerformanceTuningHarness \
 *   --tuneHeaps 4g,8g,16g \
 *   --tuneStrategyStart 5000 \
 *   --tuneStrategyMax 50000 \
 *   --executionMode topK \
 *   --topK 20
 * }</pre>
 *
 * 这些分支分别针对配备 4GB、8GB 和 16GB 内存的 JVM，每个分支都运行了完整的调优周期。
 * <p>
 * <h3>示例 4：使用最优配置运行生产任务</h3> 调优后，使用推荐配置执行生产任务：
 *
 * <pre>{@code
 * java BacktestPerformanceTuningHarness \
 *   --strategies 10000 \
 *   --barCount 2000 \
 *   --maxBarCountHint 1024 \
 *   --executionMode topK \
 *   --topK 20 \
 *   --progress
 * }</pre>
 *
 * {@code --progress} 标志支持记录进度信息及内存使用情况。
 * <p>
 * <h3>示例 5：固定吞吐量矩阵</h3> 为固定矩阵生成可解析的吞吐量遥测数据：
 *
 * <pre>{@code
 * java BacktestPerformanceTuningHarness \
 *   --throughputControl \
 *   --throughputOutputDir .agents/benchmarks/backtest-throughput/current \
 *   --matrixStrategyCounts 250,500,1000 \
 *   --matrixBarCounts 500,1000 \
 *   --matrixMaxBarCountHints 0 \
 *   --executionMode topK \
 *   --topK 10 \
 *   --parallelism 1
 * }</pre>
 * <p>
 * <h2>性能调优工作流图</h2>
 * <ol>
 * <li><b>初步探索：</b>从广泛的调整阶段开始，以识别有潜力的区域：
 *
 * <pre>{@code --tune --tuneStrategyStart 1000 --tuneStrategyStep 5000 --tuneStrategyMax 50000}</pre>
 *
 * </li>
 * <li><b>微调：</b> 以较小的步长将范围缩小到有潜力的区域：
 *
 * <pre>{@code --tune --tuneStrategyStart 8000 --tuneStrategyStep 1000 --tuneStrategyMax 15000}</pre>
 *
 * </li>
 * <li><b>内存优化：</b> 测试不同的最大 K 线数量提示，以平衡内存和性能：
 *
 * <pre>{@code --tune --tuneMaxBarCountHints 0,256,512,1024,2048,4096}</pre>
 *
 * </li>
 * <li><b>堆大小测试：</b> 如果内存是一个问题，请测试不同的堆大小：
 *
 * <pre>{@code --tuneHeaps 2g,4g,8g,16g}</pre>
 *
 * </li>
 * </ol>
 * <p>
 * <h2>理解结果</h2>
 * <p>
 * 该工具会输出几种类型的信息：
 * <ul>
 * <li><b>HARNESS_RESULT:</b> 每次运行的 JSON 格式结果，包括运行时间统计、GC 开销、堆使用情况以及工作单元数（策略×根 K
 * 线）</li>
 * <li><b>RECOMMENDED_SETTINGS:</b> 基于线性性能特性的最优参数组合（在检测到非线性退化之前）</li>
 * <li><b>非线性检测：</b> 当性能下降超过预期范围时（如 GC 开销过高或减速比率过高），系统会标记此情况，并建议保持低于该阈值。</li>
 * </ul>
 * <p>
 * <h2>策略生成</h2>
 * <p>
 * 该工具通过 NetMomentumIndicator 参数的网格搜索来生成策略：
 * <ul>
 * <li>RSI 周期：7 至 49 根 K 线（递增：7）</li>
 * <li>动量时间周期：100 到 400（增量：100）</li>
 * <li>反弹开仓阈值：0 到 1500（递增间隔为 250）。</li>
 * <li>衰竭平仓阈值：-2000 到 0（递增幅度：250）</li>
 * <li>衰减因子：0.9 到 1.0（增量：0.02）</li>
 * </ul>
 * 这大约会产生 10,416
 * 种独特的策略组合。当请求的策略数量较少时，系统会从这个网格中选择样本。当请求的策略数量较多时，系统会重复这个网格，并使用不同的重复标记。
 * <p>
 * <h2>命令行选项</h2>
 * <p>
 * 使用 {@code --help} 运行以查看所有可用选项。关键选项包括：
 * <ul>
 * <li>{@code --dataset <file>}：OHLC 数据文件（默认：
 * Coinbase-ETH-USD-PT1D-20160517_20251028.json）</li>
 * <li>{@code --strategies <N>}: 需要测试的策略数量（默认：全网格约 10,416 种）</li>
 * <li>{@code --barCount <N>}：使用的 K 线数量（默认：完整系列）</li>
 * <li>{@code --maxBarCountHint <N>}：用于指标缓存的最大 K 线数量提示（0 = 禁用）</li>
 * <li>{@code --executionMode full|topK}：执行模式（默认：完全模式）</li>
 * <li>{@code --topK <N>}: 在启用 topK 模式时保留的排名靠前的策略数量（默认：20）</li>
 * <li>{@code --tune}：启用调整模式</li>
 * <li>{@code --tuneStrategyStart <N>}: 用于调优的策略计数（默认：2000）</li>
 * <li>{@code --tuneStrategyStep <N>}：用于调优的策略计数增加量（默认值：2000）</li>
 * <li>{@code --tuneStrategyMax <N>}: 用于调优的最大策略数量（默认：20000）</li>
 * <li>{@code --tuneBarCounts <csv>}: K 线用于测试（默认设置： 500,1000,2000,full）</li>
 * <li>{@code --tuneMaxBarCountHints <csv>}：最大 K 线数量提示用于测试（默认：0, 512, 1024,
 * 2048）</li>
 * <li>{@code --nonlinearGcOverhead <0..1>}: 用于非线性检测的 GC 开销阈值（默认：0.25）</li>
 * <li>{@code --nonlinearSlowdownRatio <x>}：非线性检测的速度下降阈值（默认：1.25）</li>
 * <li>{@code --tuneHeaps <csv>}: 要测试的堆内存大小（例如，4GB、8GB、16GB）</li>
 * <li>{@code --throughputControl}：固定矩阵吞吐量相关文件</li>
 * <li>{@code --throughputOutputDir}: 吞吐量控制模式下的构建产物目录</li>
 * <li>{@code --matrixStrategyCounts <csv>}: 策略计数单元格用于吞吐量模式</li>
 * <li>{@code --matrixBarCounts <csv>}: 用于吞吐量模式的 K 线计数单元格； 接受 {@code full}</li>
 * <li>{@code --matrixMaxBarCountHints <csv>}: 吞吐量模式下的最大 K 线数量提示单元格</li>
 * <li>{@code --parallelism <auto|N>}: 吞吐量矩阵扇出</li>
 * <li>{@code --progress}：启用带有内存信息的进度日志记录</li>
 * <li>{@code --pauseBetweenRuns}: 在两次调优运行之间暂停（默认 true）</li>
 * </ul>
 * <p>
 * <h2>性能说明</h2>
 * <ul>
 * <li>默认的参数范围可以生成约 10,000 种策略。 BacktestExecutor
 * 会自动使用批处理方式来处理大量策略计算的情况（&gt;1000），以避免内存耗尽的问题。</li>
 * <li>如果执行速度过慢，请考虑以下情况：
 * <ol>
 * <li>增加增量值以减少网格密度。</li>
 * <li>根据初步结果缩小 MIN/MAX 范围</li>
 * <li>采用较粗的增量进行初步探索，然后对有前景的区域进行微调。</li>
 * </ol>
 * </li>
 * <li>在调整之前， harness 会进行一段预热运行，以稳定 JVM 的性能指标。</li>
 * <li>非线性行为检测有助于识别何时增加策略数量或 K 线数量会导致性能下降，超出预期的线性增长。</li>
 * </ul>
 * <p>
 * <h2>另见：</h2>
 * <ul>
 * <li>{@link BacktestExecutionResult#getTopStrategies(int, AnalysisCriterion...)}
 * - 用于检索表现最佳策略的方法</li>
 * <li>{@link BacktestExecutor} - 用于回测的基础执行器。</li>
 * <li>{@link BarSeries#getMaximumBarCount()} - 指标缓存的最大 K 线数量提示</li>
 * </ul>
 */
public class BacktestPerformanceTuningHarness {

    // 性能说明：当前范围可生成约 10,500 种策略。
    // BacktestExecutor 会自动使用批处理处理来应对大量策略计数（>1000）的情况，以防止内存耗尽。如果执行速度仍然过慢，请考虑以下方法：
    // 1. 增加 INCREMENT 值以降低网格密度
    // 2. 根据初步结果，缩小 MIN/MAX 范围
    // 3. 采用较粗的增量进行初步探索，然后进行微调。
    // 有前景的区域
    private static final int RSI_BARCOUNT_INCREMENT = 7;
    private static final int RSI_BARCOUNT_MIN = 7;
    private static final int RSI_BARCOUNT_MAX = 49;

    private static final int MOMENTUM_TIMEFRAME_INCREMENT = 100;
    private static final int MOMENTUM_TIMEFRAME_MIN = 100;
    private static final int MOMENTUM_TIMEFRAME_MAX = 400;

    private static final int REBOUND_ENTRY_THRESHOLD_INCREMENT = 250;
    private static final int REBOUND_ENTRY_THRESHOLD_MIN = 0;
    private static final int REBOUND_ENTRY_THRESHOLD_MAX = 1500;

    private static final int EXHAUSTION_EXIT_THRESHOLD_INCREMENT = 250;
    private static final int EXHAUSTION_EXIT_THRESHOLD_MIN = -2000;
    private static final int EXHAUSTION_EXIT_THRESHOLD_MAX = 0;

    private static final double DECAY_FACTOR_INCREMENT = 0.02;
    private static final double DECAY_FACTOR_MIN = 0.9;
    private static final double DECAY_FACTOR_MAX = 1;

    private static final Logger LOG = LogManager.getLogger(BacktestPerformanceTuningHarness.class);

    static final String DEFAULT_OHLC_RESOURCE_FILE = "Coinbase-ETH-USD-PT1D-20160517_20251028.json";

    static final int DEFAULT_TOP_K = 20;
    static final int DEFAULT_TUNE_STRATEGY_START = 2_000;
    static final int DEFAULT_TUNE_STRATEGY_STEP = 2_000;
    static final int DEFAULT_TUNE_STRATEGY_MAX = 20_000;

    static final double DEFAULT_NONLINEAR_GC_OVERHEAD = 0.25d;
    static final double DEFAULT_NONLINEAR_SLOWDOWN_RATIO = 1.25d;

    static final List<Integer> DEFAULT_MATRIX_STRATEGY_COUNTS = List.of(250, 500, 1_000);
    static final List<Integer> DEFAULT_MATRIX_BAR_COUNTS = List.of(500, 1_000);
    static final List<Integer> DEFAULT_MATRIX_MAX_BAR_COUNT_HINTS = List.of(0);
    static final String MATRIX_PERFORMANCE_FILE = "matrix_performance.json";
    static final String MATRIX_CELLS_FILE = "matrix_cells.json";
    static final String THROUGHPUT_MANIFEST_FILE = "throughput_manifest.json";

    static final String HARNESS_RESULT_PREFIX = "HARNESS_RESULT: ";
    static final String RECOMMENDED_SETTINGS_PREFIX = "RECOMMENDED_SETTINGS: ";
    static final String THROUGHPUT_RESULT_PREFIX = "THROUGHPUT_RESULT: ";

    static final Gson GSON = new GsonBuilder().registerTypeAdapter(Duration.class, new DurationTypeAdapter()).create();
    static final Gson PRETTY_GSON = new GsonBuilder().registerTypeAdapter(Duration.class, new DurationTypeAdapter())
            .setPrettyPrinting()
            .create();

    /**
     * 性能调优工具的主要入口点。
     * <p>
     * 解析命令行参数并执行所请求的操作：
     * <ul>
     * <li>如果指定了 {@code --help}，则打印使用信息并退出</li>
     * <li>如果指定了 {@code --tuneHeaps}，则使用具有不同堆大小的子 JVM，并在每个 JVM 中执行调优操作。</li>
     * <li>如果指定了 {@code --tune}，则会运行一个过程性调整周期，以找出最佳参数。</li>
     * <li>否则，将使用指定参数运行一次回测</li>
     * </ul>
     * <p>
     * 示例用法：
     *
     * <pre>{@code
     * // 单次运行
     * java BacktestPerformanceTuningHarness --strategies 1000 --barCount 2000
     *
     * // 调优模式
     * java BacktestPerformanceTuningHarness --tune --tuneStrategyMax 20000
     *
     * // 交叉堆调整
     * java BacktestPerformanceTuningHarness --tuneHeaps 4g,8g,16g
     * }</pre>
     *
     * @param args 命令行参数（参见 {@code --help} 以获取完整列表）
     * @throws Exception 如果在执行过程中出现错误
     */
    public static void main(String[] args) throws Exception {
        HarnessCli cli = HarnessCli.parse(args);
        if (cli.help) {
            logUsage();
            return;
        }

        if (!cli.tuneHeaps.isEmpty()) {
            runTuneAcrossHeaps(cli);
            return;
        }

        BarSeries baseSeries = loadSeries(cli.ohlcResourceFile);
        Objects.requireNonNull(baseSeries, "Bar series was null");

        if (cli.throughputControl) {
            runThroughputControl(baseSeries, cli);
            return;
        }

        if (cli.tune) {
            warmupOnce(baseSeries);
            runTuneInProcess(baseSeries, cli);
            return;
        }

        RunOnceConfig runConfig = new RunOnceConfig(cli.strategyCount, cli.barCount, cli.maximumBarCountHint,
                cli.executionMode, cli.topK, cli.progress);
        RunOutcome runOutcome = runOnce(baseSeries, runConfig);
        if (cli.topK > 0) {
            logTopStrategies(runOutcome.result(), cli.topK);
        }
    }

    static void runThroughputControl(BarSeries baseSeries, HarnessCli cli) throws IOException {
        Objects.requireNonNull(baseSeries, "baseSeries must not be null");
        Objects.requireNonNull(cli, "cli must not be null");

        ThroughputControlPlan plan = ThroughputControlPlan.fromCli(cli, baseSeries.getBarCount());
        Files.createDirectories(plan.outputDir());
        HostTelemetry host = HostTelemetry.capture();
        writeJson(plan.outputDir().resolve(THROUGHPUT_MANIFEST_FILE), plan.toManifest(host));

        LOG.info("Throughput control plan: cells={}, parallelism={}, outputDir={}", plan.cells().size(),
                plan.resolvedParallelism(), plan.outputDir());

        long startedNanos = System.nanoTime();
        ThroughputMatrixPerformanceTracker tracker = new ThroughputMatrixPerformanceTracker();
        if (plan.resolvedParallelism() == 1) {
            for (ThroughputMatrixCell cell : plan.cells()) {
                tracker.record(runThroughputCell(baseSeries, plan, cell));
                if (plan.pauseBetweenRuns()) {
                    pauseBetweenRuns();
                }
            }
        } else {
            runThroughputCellsInParallel(baseSeries, plan, tracker);
        }

        long totalWallTimeMs = elapsedMillis(startedNanos);
        JsonObject performance = tracker.toJson(totalWallTimeMs, plan, host);
        writeJson(plan.outputDir().resolve(MATRIX_PERFORMANCE_FILE), performance);
        writeJson(plan.outputDir().resolve(MATRIX_CELLS_FILE), tracker.cellsJson());
        LOG.info(THROUGHPUT_RESULT_PREFIX + "{}", PRETTY_GSON.toJson(performance));
    }

    private static void runThroughputCellsInParallel(BarSeries baseSeries, ThroughputControlPlan plan,
            ThroughputMatrixPerformanceTracker tracker) throws IOException {
        ExecutorService executor = Executors.newFixedThreadPool(plan.resolvedParallelism());
        try {
            List<Future<ThroughputCellResult>> futures = new ArrayList<>(plan.cells().size());
            for (ThroughputMatrixCell cell : plan.cells()) {
                futures.add(executor.submit(() -> runThroughputCell(baseSeries, plan, cell)));
            }
            for (Future<ThroughputCellResult> future : futures) {
                try {
                    tracker.record(future.get());
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted while executing throughput matrix cells", ex);
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    if (cause instanceof IOException ioException) {
                        throw ioException;
                    }
                    throw new IOException("Throughput matrix cell failed", cause);
                }
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private static ThroughputCellResult runThroughputCell(BarSeries baseSeries, ThroughputControlPlan plan,
            ThroughputMatrixCell cell) {
        long startedNanos = System.nanoTime();
        RunOutcome outcome = runOnce(baseSeries, cell.toRunOnceConfig(plan.progress()));
        return new ThroughputCellResult(cell, outcome.runResult(), elapsedMillis(startedNanos));
    }

    private static void warmupOnce(BarSeries baseSeries) {
        int warmupStrategies = Math.min(250, DEFAULT_TUNE_STRATEGY_START);
        int warmupBars = Math.min(500, baseSeries.getBarCount());

        RunOnceConfig warmupConfig = new RunOnceConfig(warmupStrategies, warmupBars, 0, ExecutionMode.KEEP_TOP_K, 1,
                false);
        LOG.info("Warm-up run (strategies={}, bars={})", warmupStrategies, warmupBars);
        try {
            runOnce(baseSeries, warmupConfig);
        } catch (Exception ex) {
            LOG.warn("Warm-up failed (continuing): {}", ex.getMessage());
        }
        pauseBetweenRuns();
    }

    /**
     * 执行一次基于指定配置的回测运行。
     * <p>
     * 该方法：
     * <ol>
     * <li>将基础序列按请求的 K 线数量进行分割</li>
     * <li>如果指定了，则应用最大 K 线数量提示。</li>
     * <li>创建所需数量的策略</li>
     * <li>执行回测，并监控进度</li>
     * <li>捕获性能指标（内存占用、堆内存、运行统计）</li>
     * <li>以 JSON 格式记录结果，前缀为 {@code HARNESS_RESULT:}</li>
     * </ol>
     *
     * @param baseSeries 要使用的基准 K 线序列
     * @param config     本次运行的配置（策略数量、K 线数量、执行模式等）。
     * @return 包含执行结果和性能指标的一个 {@link RunOutcome}
     * @throws NullPointerException 如果 baseSeries 或配置为 null
     */
    private static RunOutcome runOnce(BarSeries baseSeries, RunOnceConfig config) {
        Objects.requireNonNull(baseSeries, "baseSeries must not be null");
        Objects.requireNonNull(config, "config must not be null");

        BarSeries series = sliceToLastBars(baseSeries, config.barCount());
        series = applyMaximumBarCountHint(series, config.maximumBarCountHint());

        long strategiesStart = System.nanoTime();
        List<Strategy> strategies = createStrategies(series, config.strategyCount());
        Duration strategiesBuildDuration = Duration.ofNanos(System.nanoTime() - strategiesStart);

        int barCount = series.getEndIndex() - series.getBeginIndex() + 1;
        long workUnits = (long) strategies.size() * (long) barCount;

        LOG.info("Backtesting {} strategies (mode={}) on {} bars (maxBarCountHint={}, heapMax={})", strategies.size(),
                config.executionMode(), barCount, series.getMaximumBarCount(),
                formatBytes(Runtime.getRuntime().maxMemory()));

        GcSnapshot gcBefore = GcSnapshot.capture();
        HeapSnapshot heapBefore = HeapSnapshot.capture();

        Consumer<Integer> progressCallback = config.progress()
                ? ProgressCompletion.loggingWithMemory(BacktestPerformanceTuningHarness.class)
                : null;
        BacktestExecutionResult result = executeBacktest(series, strategies, config.executionMode(), config.topK(),
                progressCallback);

        HeapSnapshot heapAfter = HeapSnapshot.capture();
        GcSnapshot gcAfter = GcSnapshot.capture();

        GcSnapshot gcDelta = gcAfter.delta(gcBefore);

        BacktestRuntimeStats runtimeStats = BacktestRuntimeStats.from(result.runtimeReport());

        RunResult runResult = new RunResult(config.executionMode(), strategies.size(), barCount,
                config.maximumBarCountHint(), series.getMaximumBarCount(), config.barCount(), strategiesBuildDuration,
                runtimeStats, workUnits, gcDelta, heapBefore, heapAfter,
                series.numFactory().getClass().getSimpleName());

        LOG.info("Backtest complete. runtimeReport={}", runtimeStats.runtimeReportJson());
        LOG.info(HARNESS_RESULT_PREFIX + "{}", runResult.toJson());

        return new RunOutcome(result, runResult);
    }

    private static BacktestExecutionResult executeBacktest(BarSeries series, List<Strategy> strategies,
            ExecutionMode mode, int topK, Consumer<Integer> progressCallback) {
        BacktestExecutor executor = new BacktestExecutor(series);
        Num amount = series.numFactory().numOf(1);

        if (mode == ExecutionMode.KEEP_TOP_K) {
            int effectiveTopK = Math.max(1, topK);
            AnalysisCriterion criterion = new NetProfitCriterion();
            return executor.executeAndKeepTopK(strategies, amount, Trade.TradeType.BUY, criterion, effectiveTopK,
                    progressCallback);
        }

        return executor.executeWithRuntimeReport(strategies, amount, Trade.TradeType.BUY, progressCallback);
    }

    private static void runTuneInProcess(BarSeries baseSeries, HarnessCli cli) {
        Thresholds thresholds = new Thresholds(cli.nonlinearGcOverheadThreshold, cli.nonlinearSlowdownRatioThreshold);
        TunePlan plan = TunePlan.fromCli(cli, baseSeries.getBarCount());

        LOG.info("Tuning plan: {}", plan.describe());
        LOG.info("Non-linear thresholds: {}", thresholds.describe());

        List<VariantTuningResult> variantResults = new ArrayList<>(plan.variants().size());
        for (SeriesVariant variant : plan.variants()) {
            BarSeries series = variant.apply(baseSeries);
            series = applyMaximumBarCountHint(series, variant.maximumBarCountHint());

            LOG.info("=== Series variant: {} ===", variant.describe(series));

            RunResult lastLinear = null;
            RunResult previous = null;
            RunResult firstNonLinear = null;
            for (int strategyCount : plan.strategyCounts()) {
                RunOnceConfig runConfig = new RunOnceConfig(strategyCount, variant.barCount(),
                        variant.maximumBarCountHint(), plan.executionMode(), plan.topK(), plan.progress());
                RunOutcome outcome = runOnce(series, runConfig);
                RunResult current = outcome.runResult();

                if (previous != null && isNonLinear(previous, current, thresholds)) {
                    firstNonLinear = current;
                    LOG.info("Non-linear behavior detected at strategies={} (previousLinearStrategies={})",
                            current.strategyCount(), lastLinear != null ? lastLinear.strategyCount() : null);
                    break;
                }

                lastLinear = current;
                previous = current;
                if (plan.pauseBetweenRuns()) {
                    pauseBetweenRuns();
                }
            }

            if (lastLinear == null) {
                LOG.info("No linear runs recorded for {}", variant.describe(series));
            } else {
                LOG.info("Sweet spot (last linear run): {}", lastLinear.describeSweetSpot());
            }

            variantResults.add(new VariantTuningResult(variant, lastLinear, firstNonLinear));
        }

        logRecommendedSettings(cli, plan, thresholds, variantResults);
    }

    private static void logRecommendedSettings(HarnessCli cli, TunePlan plan, Thresholds thresholds,
            List<VariantTuningResult> results) {
        long heapMax = Runtime.getRuntime().maxMemory();
        LOG.info("=== Recommended settings (heapMax={}, dataset={}) ===", formatBytes(heapMax), cli.ohlcResourceFile);
        LOG.info("Non-linear definition: {}", thresholds.describe());

        RunResult best = selectBestRecommendation(results);
        if (best == null) {
            LOG.info(RECOMMENDED_SETTINGS_PREFIX + "No recommendation available (no successful linear runs).");
            return;
        }

        LOG.info(RECOMMENDED_SETTINGS_PREFIX + "BEST {}", best.describeSweetSpot());
        LOG.info(RECOMMENDED_SETTINGS_PREFIX + "BEST CLI {}", buildRunOnceArgs(cli, plan, best));

        for (VariantTuningResult result : results) {
            if (result.lastLinear() == null) {
                continue;
            }
            String label = result.variant().describeLabel();
            String transition = result.firstNonLinear() == null ? "no non-linear detected up to max tested"
                    : "non-linear at strategies=" + result.firstNonLinear().strategyCount();

            LOG.info(RECOMMENDED_SETTINGS_PREFIX + "{} strategies<={} ({}) | {}", label,
                    result.lastLinear().strategyCount(), transition, buildRunOnceArgs(cli, plan, result.lastLinear()));
        }

        LOG.info(RECOMMENDED_SETTINGS_PREFIX
                + "If you hit 'no non-linear detected', increase --tuneStrategyMax to probe further.");
    }

    private static void pauseBetweenRuns() {
        Thread.yield();
    }

    /**
     * 从一系列变体调优结果中选择最佳推荐方案。
     * <p>
     * 最佳推荐由以下因素决定：
     * <ol>
     * <li>最高工作单元（策略×K 线）——表示最有效率地完成的工作数量。</li>
     * <li>最高策略数量（决胜标准）</li>
     * <li>最高 K 线数量（决胜条件）</li>
     * <li>最高有效最大 K 线数量提示（决胜条件）</li>
     * </ol>
     * <p>
     * 仅考虑那些具有非空 {@code lastLinear} 的结果（表示线性性能测试成功）。
     *
     * @param results 待评估的变体调优结果列表
     * @return 最佳推荐，如果没有有效结果则为空
     */
    static RunResult selectBestRecommendation(List<VariantTuningResult> results) {
        if (results == null || results.isEmpty()) {
            return null;
        }
        return results.stream()
                .map(VariantTuningResult::lastLinear)
                .filter(Objects::nonNull)
                .max(Comparator.comparingLong(RunResult::workUnits)
                        .thenComparingInt(RunResult::strategyCount)
                        .thenComparingInt(RunResult::barCount)
                        .thenComparingInt(RunResult::maximumBarCountHintEffective))
                .orElse(null);
    }

    private static String buildRunOnceArgs(HarnessCli cli, TunePlan plan, RunResult recommendation) {
        StringJoiner args = new StringJoiner(" ");
        args.add("--dataset");
        args.add(cli.ohlcResourceFile);
        args.add("--strategies");
        args.add(Integer.toString(recommendation.strategyCount()));

        if (recommendation.barCountRequested() > 0) {
            args.add("--barCount");
            args.add(Integer.toString(recommendation.barCountRequested()));
        }
        if (recommendation.maximumBarCountHintRequested() > 0) {
            args.add("--maxBarCountHint");
            args.add(Integer.toString(recommendation.maximumBarCountHintRequested()));
        }

        args.add("--executionMode");
        args.add(plan.executionMode() == ExecutionMode.KEEP_TOP_K ? "topK" : "full");

        if (plan.executionMode() == ExecutionMode.KEEP_TOP_K) {
            args.add("--topK");
            args.add(Integer.toString(plan.topK()));
        }

        return args.toString();
    }

    private static void runTuneAcrossHeaps(HarnessCli cli) throws Exception {
        List<String> childArgs = cli.toChildTuneArgs();
        String javaExecutable = javaExecutablePath();
        String classpath = System.getProperty("java.class.path");

        for (String heap : cli.tuneHeaps) {
            LOG.info("=== Forking tune run: heap={} ===", heap);
            List<String> command = new ArrayList<>();
            command.add(javaExecutable);
            command.add("-Xms" + heap);
            command.add("-Xmx" + heap);
            command.add("-cp");
            command.add(classpath);
            command.add(BacktestPerformanceTuningHarness.class.getName());
            command.addAll(childArgs);

            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            Process process = builder.start();

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    LOG.info(line);
                }
            }

            int exitCode = process.waitFor();
            if (exitCode != 0) {
                throw new IllegalStateException("Child JVM exited with code=" + exitCode + " for heap=" + heap);
            }
        }
    }

    private static String javaExecutablePath() {
        String javaHome = System.getProperty("java.home");
        String executable = isWindows() ? "java.exe" : "java";
        return Path.of(javaHome, "bin", executable).toString();
    }

    private static boolean isWindows() {
        String osName = System.getProperty("os.name");
        return osName != null && osName.toLowerCase(Locale.ROOT).contains("win");
    }

    private static BarSeries loadSeries(String jsonOhlcResourceFile) {
        try (InputStream resourceStream = BacktestPerformanceTuningHarness.class.getClassLoader()
                .getResourceAsStream(jsonOhlcResourceFile)) {
            if (resourceStream == null) {
                LOG.error("Resource not found: {}", jsonOhlcResourceFile);
                return null;
            }
            return JsonFileBarSeriesDataSource.DEFAULT_INSTANCE.loadSeries(resourceStream);
        } catch (IOException ex) {
            LOG.error("IOException while loading resource: {} - {}", jsonOhlcResourceFile, ex.getMessage());
            return null;
        }
    }

    /**
     * 确定两次运行之间性能是否出现非线性下降。
     * <p>
     * 当出现以下情况时，可检测到非线性行为：
     * <ul>
     * <li>GC 开销超过阈值（默认：总运行时间的 25%）</li>
     * <li>归一化减速比率超过阈值（默认：1.25 倍）</li>
     * </ul>
     * <p>
     * 归一化的减速比率计算如下：
     *
     * <pre>{@code
     * (runtimeRatio / workRatio)
     * }</pre>
     *
     * 其中，runtimeRatio 是运行时间的比例，workRatio 是工作单元的比例（策略×K 线）。数值大于 1.0
     * 表示运行时间的增长速度快于工作量的增长，这表明存在非线性扩展。
     * <p>
     * 该方法在调优过程中被使用，用于确定当增加策略数量或 K 线数量导致性能下降超过预期的线性扩展时对应的点。
     *
     * @param previous   之前的运行结果（基线）
     * @param current    当前运行结果（与基线进行比较）
     * @param thresholds 检测非线性行为的阈值
     * @return 如果检测到非线性行为，则返回 true；否则返回 false
     * @throws NullPointerException 如果任何参数为空
     */
    static boolean isNonLinear(RunResult previous, RunResult current, Thresholds thresholds) {
        Objects.requireNonNull(previous, "previous must not be null");
        Objects.requireNonNull(current, "current must not be null");
        Objects.requireNonNull(thresholds, "thresholds must not be null");

        if (previous.workUnits() <= 0 || current.workUnits() <= 0) {
            return false;
        }
        if (previous.runtimeStats().overallRuntime().isZero() || current.runtimeStats().overallRuntime().isZero()) {
            return false;
        }

        double workRatio = current.workUnits() / (double) previous.workUnits();
        double runtimeRatio = current.runtimeStats().overallRuntime().toNanos()
                / (double) previous.runtimeStats().overallRuntime().toNanos();
        double normalizedSlowdown = runtimeRatio / workRatio;

        double gcOverhead = current.gcOverhead();
        boolean gcNonLinear = gcOverhead >= thresholds.gcOverheadThreshold();
        boolean slowdownNonLinear = normalizedSlowdown >= thresholds.slowdownRatioThreshold();

        if (gcNonLinear || slowdownNonLinear) {
            LOG.info("Non-linear check: gcOverhead={} (threshold={}), slowdown={} (threshold={})",
                    formatPercent(gcOverhead), formatPercent(thresholds.gcOverheadThreshold()),
                    String.format(Locale.ROOT, "%.3f", normalizedSlowdown),
                    String.format(Locale.ROOT, "%.3f", thresholds.slowdownRatioThreshold()));
            return true;
        }
        return false;
    }

    private static String formatPercent(double value) {
        return String.format(Locale.ROOT, "%.2f%%", value * 100d);
    }

    private static long elapsedMillis(long startedNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
    }

    private static void writeJson(Path path, JsonObject object) throws IOException {
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(path, PRETTY_GSON.toJson(object) + System.lineSeparator(), StandardCharsets.UTF_8);
    }

    static String shortSha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                builder.append(String.format(Locale.ROOT, "%02x", hash[i]));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    /**
     * 将 K 线序列切割为仅包含最后N 根 K 线的形式。
     * <p>
     * 如果 barCount 为 0、负数，或者大于或等于可用的 K 线数量，则原始序列保持不变。否则，将返回一个子序列，其中包含最后 barCount 根 K
     * 线。
     * <p>
     * 这对于在不加载多个文件的情况下，测试不同数据集大小下的性能非常有用。
     *
     * @param series   要切分的 K 线序列
     * @param barCount 保留的 K 线数量（0 或负数表示保留所有）
     * @return 包含最后 barCount 根 K 线的子系列，或者如果不需要分割的话，则使用原始系列。
     * @throws NullPointerException 如果系列为空
     */
    static BarSeries sliceToLastBars(BarSeries series, int barCount) {
        Objects.requireNonNull(series, "series must not be null");
        if (barCount <= 0) {
            return series;
        }

        int availableBars = series.getBarCount();
        if (barCount >= availableBars) {
            return series;
        }

        int endExclusive = series.getEndIndex() + 1;
        int startIndex = Math.max(0, endExclusive - barCount);
        return series.getSubSeries(startIndex, endExclusive);
    }

    /**
     * 为指标缓存优化，对 K 线序列应用最大 K 线数量提示。
     * <p>
     * 最大 K 线数量提示控制着指标缓存窗口的大小。 当设置此选项时，指标只会缓存最近N 根 K 线的数据，这样可以减少大型数据集下的内存占用。
     * <p>
     * 如果 maximumBarCountHint 为 0 或负数，则原始序列保持不变。如果它匹配序列当前的最大 K 线数，则原始序列被返回。否则，返回一个覆盖
     * {@link BarSeries#getMaximumBarCount()} 的包装器。
     * <p>
     * 这有助于测试指标缓存对性能和内存使用的影响。
     *
     * @param series              用于包裹的 K 线序列
     * @param maximumBarCountHint 最大 K 线数量提示（0 = 禁用，使用序列默认值）
     * @return 在提示最大 K 线计数的情况下进行系列分析，或者在没有需要更改的情况下，使用原始系列。
     * @throws NullPointerException 如果系列为空
     */
    static BarSeries applyMaximumBarCountHint(BarSeries series, int maximumBarCountHint) {
        Objects.requireNonNull(series, "series must not be null");
        if (maximumBarCountHint <= 0) {
            return series;
        }
        if (maximumBarCountHint == series.getMaximumBarCount()) {
            return series;
        }
        return new MaxBarCountHintSeries(series, maximumBarCountHint);
    }

    /**
     * 使用 NetMomentumIndicator 和不同的参数组合创建多种策略，以进行性能测试。
     * <p>
     * 通过系统地改变以下参数来生成策略：
     * <ul>
     * <li>RSI 周期：7 至 49 根 K 线（递增：7）</li>
     * <li>动量时间周期：100 到 400（增量：100）</li>
     * <li>反弹开仓阈值：0 到 1500（递增间隔为 250）。</li>
     * <li>衰竭平仓阈值：-2000 到 0（递增幅度：250）</li>
     * <li>衰减因子：0.9 到 1.0（增量：0.02）</li>
     * </ul>
     * <p>
     * 这会产生大约 10,416 种独特的策略组合。当请求的策略数量较少时，该方法会从这个网格中采样。当请求的策略数量较多时，它会用不同的重复标记重复这个网格。
     * <p>
     * 策略使用：
     * <ul>
     * <li>开仓规则：当 NetMomentumIndicator 超过反弹开仓阈值时，触发 CrossedUpIndicatorRule</li>
     * <li>平仓规则：当 NetMomentumIndicator 跌破衰竭平仓阈值时，执行 CrossedDownIndicatorRule</li>
     * </ul>
     * <p>
     * 那些具有相同的
     * RSI、净动量时间周期和衰减因子的策略会使用相同的指标图。底层缓存的指标是线程安全的，共享这些指标可以使得这个基准测试专注于规则阈值，而不是反复计算相同的动量序列。
     *
     * @param series                 用于指标计算的 K 线序列
     * @param requestedStrategyCount 需要创建的策略数量。使用-1 表示全网格，或者使用一个正数来表示要采样多少个策略。
     * @return 需要测试的策略列表
     * @throws NullPointerException     如果系列为空
     * @throws IllegalArgumentException 如果 requestedStrategyCount 为零
     */
    static List<Strategy> createStrategies(BarSeries series, int requestedStrategyCount) {
        Objects.requireNonNull(series, "series cannot be null");

        int effectiveTarget;
        if (requestedStrategyCount < 0) {
            effectiveTarget = Integer.MAX_VALUE;
        } else if (requestedStrategyCount == 0) {
            throw new IllegalArgumentException("requestedStrategyCount must not be zero");
        } else {
            effectiveTarget = requestedStrategyCount;
        }

        List<Strategy> strategies = new ArrayList<>(requestedStrategyCount > 0 ? requestedStrategyCount : 10_584);
        ClosePriceIndicator closePriceIndicator = new ClosePriceIndicator(series);
        Map<Integer, RSIIndicator> rsiIndicators = new LinkedHashMap<>();
        Map<String, NetMomentumIndicator> netMomentumIndicators = new LinkedHashMap<>();
        int created = 0;

        int repetition = 0;
        while (created < effectiveTarget) {
            boolean fullGrid = requestedStrategyCount < 0;
            boolean addedAny = false;

            for (int rsiBarCount = RSI_BARCOUNT_MIN; rsiBarCount <= RSI_BARCOUNT_MAX; rsiBarCount += RSI_BARCOUNT_INCREMENT) {
                for (int timeFrame = MOMENTUM_TIMEFRAME_MIN; timeFrame <= MOMENTUM_TIMEFRAME_MAX; timeFrame += MOMENTUM_TIMEFRAME_INCREMENT) {
                    for (int reboundEntryThreshold = REBOUND_ENTRY_THRESHOLD_MIN; reboundEntryThreshold <= REBOUND_ENTRY_THRESHOLD_MAX; reboundEntryThreshold += REBOUND_ENTRY_THRESHOLD_INCREMENT) {
                        for (int exhaustionExitThreshold = EXHAUSTION_EXIT_THRESHOLD_MIN; exhaustionExitThreshold <= EXHAUSTION_EXIT_THRESHOLD_MAX; exhaustionExitThreshold += EXHAUSTION_EXIT_THRESHOLD_INCREMENT) {
                            int decayStepCount = (int) Math
                                    .round((DECAY_FACTOR_MAX - DECAY_FACTOR_MIN) / DECAY_FACTOR_INCREMENT);
                            for (int decayStep = 0; decayStep <= decayStepCount; decayStep++) {
                                double decayFactor = DECAY_FACTOR_MIN + (decayStep * DECAY_FACTOR_INCREMENT);
                                try {
                                    int currentRsiBarCount = rsiBarCount;
                                    int currentTimeFrame = timeFrame;
                                    double currentDecayFactor = decayFactor;
                                    NetMomentumIndicator netMomentumIndicator = netMomentumIndicators
                                            .computeIfAbsent(
                                                    netMomentumKey(currentRsiBarCount, currentTimeFrame,
                                                            currentDecayFactor),
                                                    ignored -> NetMomentumIndicator
                                                            .forRsiWithDecay(
                                                                    rsiIndicators.computeIfAbsent(currentRsiBarCount,
                                                                            key -> new RSIIndicator(closePriceIndicator,
                                                                                    key)),
                                                                    currentTimeFrame, currentDecayFactor));
                                    Strategy strategy = createStrategy(netMomentumIndicator, currentRsiBarCount,
                                            currentTimeFrame, reboundEntryThreshold, exhaustionExitThreshold,
                                            currentDecayFactor, repetition);
                                    strategies.add(strategy);
                                    created++;
                                    addedAny = true;
                                    if (created >= effectiveTarget) {
                                        return strategies;
                                    }
                                } catch (Exception e) {
                                    LOG.debug("Skipping invalid strategy combination: rsiBarCount={}, timeFrame={}, "
                                            + "reboundEntryThreshold={}, exhaustionExitThreshold={}, decayFactor={}: {}",
                                            rsiBarCount, timeFrame, reboundEntryThreshold, exhaustionExitThreshold,
                                            decayFactor, e.getMessage());
                                }
                            }
                        }
                    }
                }
            }

            if (fullGrid) {
                break;
            }
            if (!addedAny) {
                break;
            }
            repetition++;
        }

        return strategies;
    }

    private static String netMomentumKey(int rsiBarCount, int timeFrame, double decayFactor) {
        return rsiBarCount + "|" + timeFrame + "|" + String.format(Locale.ROOT, "%.8f", decayFactor);
    }

    /**
     * 使用 NetMomentumIndicator 创建单一策略，并指定相关参数。
     * <p>
     * 该策略使用：
     * <ul>
     * <li>指定 K 线数量的 RSI 指标</li>
     * <li>NetMomentumIndicator 使用指定的时间周期和衰减因子来包裹 RSI 指标</li>
     * <li>开仓规则：当 NetMomentumIndicator 交叉超过反弹开仓阈值时买入</li>
     * <li>平仓规则：当 NetMomentumIndicator 跌破衰竭平仓阈值时卖出</li>
     * </ul>
     * <p>
     * 重复参数用于创建多个具有相同参数的策略，当需要的策略数量超过网格所能提供的数量时，就会使用此参数。该参数会包含在策略名称中，以便于识别。
     *
     * @param series                  用于指标计算的 K 线序列
     * @param rsiBarCount             用于计算 RSI 的 K 线数量（必须为正数）
     * @param timeFrame               NetMomentumIndicator 的时间周期（必须是正数）
     * @param reboundEntryThreshold   开仓信号的反弹阈值
     * @param exhaustionExitThreshold 平仓信号的衰竭阈值
     * @param decayFactor             NetMomentumIndicator 的衰减因子（通常为 0.9 到 1.0）
     * @param repetition              重复次数（第一次出现为 0，重复时递增）
     * @return - 使用指定参数的新策略
     * @throws NullPointerException     如果系列为空
     * @throws IllegalArgumentException 如果 rsiBarCount 或 timeFrame 不为正数
     */
    static Strategy createStrategy(BarSeries series, int rsiBarCount, int timeFrame, int reboundEntryThreshold,
            int exhaustionExitThreshold, double decayFactor, int repetition) {
        Objects.requireNonNull(series, "series cannot be null");

        ClosePriceIndicator closePriceIndicator = new ClosePriceIndicator(series);
        RSIIndicator rsiIndicator = new RSIIndicator(closePriceIndicator, rsiBarCount);
        NetMomentumIndicator netMomentumIndicator = NetMomentumIndicator.forRsiWithDecay(rsiIndicator, timeFrame,
                decayFactor);
        return createStrategy(netMomentumIndicator, rsiBarCount, timeFrame, reboundEntryThreshold,
                exhaustionExitThreshold, decayFactor, repetition);
    }

    private static Strategy createStrategy(NetMomentumIndicator netMomentumIndicator, int rsiBarCount, int timeFrame,
            int reboundEntryThreshold, int exhaustionExitThreshold, double decayFactor, int repetition) {
        Objects.requireNonNull(netMomentumIndicator, "netMomentumIndicator cannot be null");

        if (rsiBarCount <= 0) {
            throw new IllegalArgumentException("rsiBarCount should be positive");
        }
        if (timeFrame <= 0) {
            throw new IllegalArgumentException("timeFrame should be positive");
        }

        Rule entryRule = new CrossedUpIndicatorRule(netMomentumIndicator, reboundEntryThreshold);
        Rule exitRule = new CrossedDownIndicatorRule(netMomentumIndicator, exhaustionExitThreshold);

        String suffix = repetition > 0 ? " (rep=" + repetition + ")" : "";
        String strategyName = "Entry Crossed Up: {rsiBarCount=" + rsiBarCount + ", timeFrame=" + timeFrame
                + ", reboundEntryThreshold=" + reboundEntryThreshold + "}, Exit Crossed Down: {rsiBarCount="
                + rsiBarCount + ", timeFrame=" + timeFrame + ", exhaustionExitThreshold=" + exhaustionExitThreshold
                + ", decayFactor=" + decayFactor + "}" + suffix;

        return new BaseStrategy(strategyName, entryRule, exitRule);
    }

    private static void logTopStrategies(BacktestExecutionResult result, int topK) {
        AnalysisCriterion netProfitCriterion = new NetProfitCriterion();
        AnalysisCriterion expectancyCriterion = new ExpectancyCriterion();

        List<TradingStatement> topStrategies = result.getTopStrategies(topK, netProfitCriterion, expectancyCriterion);
        LOG.debug("=== Top {} Strategies ===", topStrategies.size());

        for (int i = 0; i < topStrategies.size(); i++) {
            TradingStatement statement = topStrategies.get(i);
            Strategy strategy = statement.getStrategy();

            Num netProfit = statement.getCriterionScore(netProfitCriterion)
                    .orElseGet(() -> netProfitCriterion.calculate(result.barSeries(), statement.getTradingRecord()));
            Num expectancy = statement.getCriterionScore(expectancyCriterion)
                    .orElseGet(() -> expectancyCriterion.calculate(result.barSeries(), statement.getTradingRecord()));

            LOG.debug("{}. {}", (i + 1), strategy.getName());
            LOG.debug("    Net Profit: {}", netProfit);
            LOG.debug("    Expectancy: {}", expectancy);
            LOG.debug("    Positions:  {}", statement.getTradingRecord().getPositionCount());
        }
    }

    private static void logUsage() {
        StringJoiner usage = new StringJoiner(System.lineSeparator());
        usage.add("BacktestPerformanceTuningHarness - performance harness");
        usage.add("");
        usage.add("Run once (default):");
        usage.add("  --strategies <N>           (default: full grid ~10,416)");
        usage.add("  --barCount <N>             (default: full series)");
        usage.add("  --maxBarCountHint <N>      (0 disables; default: 0)");
        usage.add("  --executionMode full|topK  (default: full)");
        usage.add("  --topK <N>                 (default: 20)");
        usage.add("  --progress                 (enable progress+memory logging)");
        usage.add("");
        usage.add("Throughput control matrix:");
        usage.add("  --throughputControl");
        usage.add("  --throughputOutputDir <dir>");
        usage.add("  --matrixStrategyCounts <csv>      (default: 250,500,1000)");
        usage.add("  --matrixBarCounts <csv>           (default: 500,1000; accepts full)");
        usage.add("  --matrixMaxBarCountHints <csv>    (default: 0)");
        usage.add("  --parallelism <auto|N>            (default: 1)");
        usage.add("");
        usage.add("Tune in current JVM:");
        usage.add("  --tune");
        usage.add("  --tuneStrategyStart <N>        (default: " + DEFAULT_TUNE_STRATEGY_START + ")");
        usage.add("  --tuneStrategyStep <N>         (default: " + DEFAULT_TUNE_STRATEGY_STEP + ")");
        usage.add("  --tuneStrategyMax <N>          (default: " + DEFAULT_TUNE_STRATEGY_MAX + ")");
        usage.add("  --tuneBarCounts <csv>          (default: 500,1000,2000,full)");
        usage.add("  --tuneMaxBarCountHints <csv>   (default: 0,512,1024,2048)");
        usage.add("  --nonlinearGcOverhead <0..1>   (default: " + DEFAULT_NONLINEAR_GC_OVERHEAD + ")");
        usage.add("  --nonlinearSlowdownRatio <x>   (default: " + DEFAULT_NONLINEAR_SLOWDOWN_RATIO + ")");
        usage.add("  --pauseBetweenRuns             (default: true)");
        usage.add("  --gcBetweenRuns                (legacy alias for --pauseBetweenRuns)");
        usage.add("");
        usage.add("Tune across heaps (fork child JVM per heap):");
        usage.add("  --tuneHeaps <csv>  (e.g. 4g,8g,16g)");
        LOG.info(System.lineSeparator() + usage);
    }

    /**
     * 将字节计数转换为人类可读的字符串，并指明相应的单位。
     * <p>
     * 使用二进制单位（KiB、MiB、GiB、TiB）表示字节数，保留 2 位小数。 示例：
     * <ul>
     * <li>1023 字节 → “1023 B”</li>
     * <li>1024 字节 → "1.00 KiB"</li>
     * <li>1048576 字节 → “1.00 MiB”</li>
     * </ul>
     *
     * @param bytes 需要格式化的字节数
     * @return 以适当单位表示的格式化字符串（B、KiB、MiB、GiB 或 TiB）
     */
    static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double value = bytes;
        String[] units = new String[] { "B", "KiB", "MiB", "GiB", "TiB" };
        int unitIndex = 0;
        while (value >= 1024d && unitIndex < units.length - 1) {
            value /= 1024d;
            unitIndex++;
        }
        return String.format(Locale.ROOT, "%.2f %s", value, units[unitIndex]);
    }
}

/**
 * 回测运行的执行模式。
 * <ul>
 * <li>{@link #FULL_RESULT}：执行所有策略，并获取所有策略的完整结果</li>
 * <li>{@link #KEEP_TOP_K}: 执行所有策略，但仅保留表现最好的前K 个策略的结果（对于大量策略时，这种方式更节省内存）</li>
 * </ul>
 */
enum ExecutionMode {
    /** 执行所有策略并返回完整结果。 */
    FULL_RESULT,
    /** 执行所有策略，但仅保留排名前K 的结果。 */
    KEEP_TOP_K
}

/**
 * 单次回测的配置。
 *
 * @param strategyCount       需要测试的策略数量（-1 表示全网格）
 * @param barCount            要使用的 K 线数量（0 或负数表示全系列）
 * @param maximumBarCountHint 指标缓存的最大 K 线数量提示（0 表示禁用）
 * @param executionMode       执行模式（FULL_RESULT 或 KEEP_TOP_K）
 * @param topK                使用 KEEP_TOP_K 模式时保留的前置策略数量
 * @param progress            是否启用带有内存信息的进度日志记录功能。
 */
record RunOnceConfig(int strategyCount, int barCount, int maximumBarCountHint, ExecutionMode executionMode, int topK,
        boolean progress) {
}

/**
 * 检测非线性表现行为的阈值。
 *
 * @param gcOverheadThreshold    GC 处理阈值（0.0 到 1.0，例如 0.25 表示运行时间的 25%）
 * @param slowdownRatioThreshold 标准化减速比率阈值（例如，1.25 表示 25%的减速）
 */
record Thresholds(double gcOverheadThreshold, double slowdownRatioThreshold) {

    String describe() {
        return String.format(Locale.ROOT, "{gcOverhead=%s, slowdownRatio>=%.3f}", formatPercent(gcOverheadThreshold),
                slowdownRatioThreshold);
    }

    private static String formatPercent(double value) {
        return String.format(Locale.ROOT, "%.2f%%", value * 100d);
    }
}

record TunePlan(List<Integer> strategyCounts, List<SeriesVariant> variants, ExecutionMode executionMode, int topK,
        boolean progress, boolean pauseBetweenRuns) {

    static TunePlan fromCli(HarnessCli cli, int fullBarCount) {
        List<Integer> strategyCounts = cli.buildTuneStrategyCounts();
        List<SeriesVariant> variants = cli.buildSeriesVariants(fullBarCount);
        return new TunePlan(strategyCounts, variants, cli.executionMode, cli.topK, cli.progress, cli.pauseBetweenRuns);
    }

    String describe() {
        return String.format(Locale.ROOT, "{strategyCounts=%s, variants=%d, executionMode=%s, topK=%d}", strategyCounts,
                variants.size(), executionMode, topK);
    }
}

record SeriesVariant(int barCount, int maximumBarCountHint) {

    BarSeries apply(BarSeries baseSeries) {
        return BacktestPerformanceTuningHarness.sliceToLastBars(baseSeries, barCount);
    }

    String describeLabel() {
        return String.format(Locale.ROOT, "barCount=%s, maxBarCountHint=%s",
                barCount <= 0 ? "full" : Integer.toString(barCount),
                maximumBarCountHint <= 0 ? "default" : Integer.toString(maximumBarCountHint));
    }

    String describe(BarSeries series) {
        return String.format(Locale.ROOT, "{barCount=%s, maxBarCountHint=%s, effectiveBars=%d}",
                barCount <= 0 ? "full" : Integer.toString(barCount),
                maximumBarCountHint <= 0 ? "default" : Integer.toString(maximumBarCountHint),
                series.getEndIndex() - series.getBeginIndex() + 1);
    }
}

record VariantTuningResult(SeriesVariant variant, RunResult lastLinear, RunResult firstNonLinear) {
}

record BacktestRuntimeStats(Duration overallRuntime, Duration minStrategyRuntime, Duration maxStrategyRuntime,
        Duration averageStrategyRuntime, Duration medianStrategyRuntime, String runtimeReportJson) {

    static BacktestRuntimeStats from(org.ta4j.core.backtest.BacktestRuntimeReport report) {
        return new BacktestRuntimeStats(report.overallRuntime(), report.minStrategyRuntime(),
                report.maxStrategyRuntime(), report.averageStrategyRuntime(), report.medianStrategyRuntime(),
                report.toString());
    }
}

record RunOutcome(BacktestExecutionResult result, RunResult runResult) {
}

/**
 * 使用稳定的哈希主机标识符捕获主机元数据，以便在不暴露本地机器名称的情况下共享基准测试结果。
 */
record HostTelemetry(String hostId, String osName, String osArch, String osVersion, int logicalProcessors,
        long maxMemoryBytes, String javaVersion, String javaVmName) {

    static HostTelemetry capture() {
        return new HostTelemetry(detectHostId(), System.getProperty("os.name", "unknown"),
                System.getProperty("os.arch", "unknown"), System.getProperty("os.version", "unknown"),
                Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory(),
                System.getProperty("java.version", "unknown"), System.getProperty("java.vm.name", "unknown"));
    }

    private static String detectHostId() {
        String hostname = detectHostname();
        return "unknown".equals(hostname) ? hostname
                : "sha256:" + BacktestPerformanceTuningHarness.shortSha256(hostname);
    }

    private static String detectHostname() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException ex) {
            return "unknown";
        }
    }
}

record ThroughputMatrixCell(String cellId, int strategyCount, int barCount, int maximumBarCountHint,
        ExecutionMode executionMode, int topK) {

    RunOnceConfig toRunOnceConfig(boolean progress) {
        return new RunOnceConfig(strategyCount, barCount, maximumBarCountHint, executionMode, topK, progress);
    }

    JsonObject toJson() {
        return BacktestPerformanceTuningHarness.GSON.toJsonTree(this).getAsJsonObject();
    }
}

record ThroughputCellResult(ThroughputMatrixCell cell, RunResult runResult, long wallTimeMs) {

    JsonObject toJson() {
        JsonObject object = new JsonObject();
        object.add("cell", cell.toJson());
        object.add("runResult", BacktestPerformanceTuningHarness.GSON.toJsonTree(runResult));
        object.addProperty("wallTimeMs", wallTimeMs);
        object.addProperty("strategyBuildWallTimeMs", runResult.strategyBuildDuration().toMillis());
        object.addProperty("backtestRuntimeMs", runResult.runtimeStats().overallRuntime().toMillis());
        return object;
    }
}

record ThroughputControlPlan(String dataset, Path outputDir, List<ThroughputMatrixCell> cells, String parallelism,
        int resolvedParallelism, ExecutionMode executionMode, int topK, boolean progress, boolean pauseBetweenRuns,
        String specFingerprint) {

    static ThroughputControlPlan fromCli(HarnessCli cli, int fullBarCount) {
        List<ThroughputMatrixCell> cells = cli.buildThroughputCells(fullBarCount);
        int resolvedParallelism = resolveParallelism(cli.parallelism, cells.size());
        StringJoiner fingerprintSource = new StringJoiner("|");
        fingerprintSource.add(cli.ohlcResourceFile)
                .add(cli.executionMode.name())
                .add(Integer.toString(cli.topK))
                .add(cli.parallelism)
                .add(Integer.toString(resolvedParallelism))
                .add(Boolean.toString(cli.progress))
                .add(Boolean.toString(cli.pauseBetweenRuns));
        cells.forEach(cell -> fingerprintSource.add(cell.toString()));
        Path outputDir = cli.throughputOutputDir == null ? Path.of(".agents", "benchmarks", "backtest-throughput",
                "matrix-" + Instant.now().toString().replace(':', '-')) : cli.throughputOutputDir;
        return new ThroughputControlPlan(cli.ohlcResourceFile, outputDir.toAbsolutePath().normalize(), cells,
                cli.parallelism, resolvedParallelism, cli.executionMode, cli.topK, cli.progress, cli.pauseBetweenRuns,
                BacktestPerformanceTuningHarness.shortSha256(fingerprintSource.toString()));
    }

    JsonObject toManifest(HostTelemetry host) {
        JsonObject object = new JsonObject();
        object.addProperty("schemaVersion", 1);
        object.addProperty("createdAt", Instant.now().toString());
        object.addProperty("dataset", dataset);
        object.addProperty("specFingerprint", specFingerprint);
        object.addProperty("parallelism", parallelism);
        object.addProperty("resolvedParallelism", resolvedParallelism);
        object.addProperty("executionMode", executionMode.name());
        object.addProperty("topK", topK);
        object.addProperty("progress", progress);
        object.addProperty("pauseBetweenRuns", pauseBetweenRuns);
        object.add("host", BacktestPerformanceTuningHarness.GSON.toJsonTree(host));
        JsonArray cellArray = new JsonArray();
        cells.forEach(cell -> cellArray.add(cell.toJson()));
        object.add("cells", cellArray);
        return object;
    }

    private static int resolveParallelism(String rawParallelism, int cellCount) {
        int cells = Math.max(1, cellCount);
        String raw = rawParallelism == null || rawParallelism.isBlank() ? "1" : rawParallelism.trim();
        if ("auto".equalsIgnoreCase(raw)) {
            int processors = Math.max(1, Runtime.getRuntime().availableProcessors());
            int withHeadroom = Math.max(1, (int) Math.ceil(processors * 0.50d));
            return Math.min(cells, withHeadroom);
        }
        int parsed = Integer.parseInt(raw);
        if (parsed <= 0) {
            throw new IllegalArgumentException("--parallelism must be positive or auto");
        }
        return Math.min(cells, parsed);
    }
}

/**
 * 汇总附加吞吐量遥测数据，用于固定的回测矩阵运行。
 */
final class ThroughputMatrixPerformanceTracker {

    private final List<ThroughputCellResult> cells = new ArrayList<>();

    synchronized void record(ThroughputCellResult cell) {
        cells.add(Objects.requireNonNull(cell, "cell"));
    }

    synchronized JsonObject cellsJson() {
        JsonObject root = new JsonObject();
        JsonArray cellArray = new JsonArray();
        for (ThroughputCellResult cell : cells) {
            cellArray.add(cell.toJson());
        }
        root.add("cells", cellArray);
        return root;
    }

    synchronized JsonObject toJson(long totalWallTimeMs, ThroughputControlPlan plan, HostTelemetry host) {
        int cellCount = cells.size();
        int hypothesisCount = 0;
        long sumCellWallTimeMs = 0L;
        long strategyBuildWallTimeMs = 0L;
        long backtestRuntimeMs = 0L;
        JsonArray cellArray = new JsonArray();
        for (ThroughputCellResult cell : cells) {
            RunResult runResult = cell.runResult();
            hypothesisCount += runResult.strategyCount();
            sumCellWallTimeMs += cell.wallTimeMs();
            strategyBuildWallTimeMs += runResult.strategyBuildDuration().toMillis();
            backtestRuntimeMs += runResult.runtimeStats().overallRuntime().toMillis();
            cellArray.add(cell.toJson());
        }

        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("completedAt", Instant.now().toString());
        root.addProperty("dataset", plan.dataset());
        root.addProperty("specFingerprint", plan.specFingerprint());
        root.addProperty("parallelism", plan.parallelism());
        root.addProperty("resolvedParallelism", plan.resolvedParallelism());
        root.addProperty("executionMode", plan.executionMode().name());
        root.addProperty("topK", plan.topK());
        root.addProperty("progress", plan.progress());
        root.addProperty("pauseBetweenRuns", plan.pauseBetweenRuns());
        root.addProperty("totalWallTimeMs", totalWallTimeMs);
        root.addProperty("sumCellWallTimeMs", sumCellWallTimeMs);
        root.addProperty("strategyBuildWallTimeMs", strategyBuildWallTimeMs);
        root.addProperty("backtestRuntimeMs", backtestRuntimeMs);
        root.addProperty("cellCount", cellCount);
        root.addProperty("hypothesisKind", "strategy");
        root.addProperty("hypothesisCount", hypothesisCount);
        root.addProperty("cellsPerMinute", perMinute(cellCount, totalWallTimeMs));
        root.addProperty("hypothesesPerMinute", perMinute(hypothesisCount, totalWallTimeMs));
        root.add("host", BacktestPerformanceTuningHarness.GSON.toJsonTree(host));
        JsonObject phases = new JsonObject();
        JsonObject matrix = new JsonObject();
        matrix.addProperty("cellCount", cellCount);
        matrix.addProperty("hypothesisCount", hypothesisCount);
        matrix.addProperty("sumCellWallTimeMs", sumCellWallTimeMs);
        matrix.add("cells", cellArray);
        phases.add("backtest", matrix);
        root.add("phases", phases);
        return root;
    }

    private static double perMinute(long count, long wallTimeMs) {
        return wallTimeMs <= 0L ? count * 60_000.0d : count * 60_000.0d / wallTimeMs;
    }
}

/**
 * 单次回测结果，包括性能指标。
 *
 * @param executionMode                使用的执行模式
 * @param strategyCount                测试的策略数量
 * @param barCount                     实际使用的 K 线数量
 * @param maximumBarCountHintRequested 请求的最大 K 线数量提示
 * @param maximumBarCountHintEffective - 应用了有效最大 K 线数提示
 * @param barCountRequested            请求的 K 线计数（0 = 完整系列）
 * @param strategyBuildDuration        构建所有策略所需的时间
 * @param runtimeStats                 回测执行过程中的运行时间统计信息
 * @param workUnits                    总工作单元数（策略×K 线）
 * @param gcDelta                      GC 统计差异（后-前）
 * @param heapBefore                   执行前的堆快照
 * @param heapAfter                    执行后的内存快照
 * @param numFactory                   使用的 NumFactory 类名称
 */
record RunResult(ExecutionMode executionMode, int strategyCount, int barCount, int maximumBarCountHintRequested,
        int maximumBarCountHintEffective, int barCountRequested, Duration strategyBuildDuration,
        BacktestRuntimeStats runtimeStats, long workUnits, GcSnapshot gcDelta, HeapSnapshot heapBefore,
        HeapSnapshot heapAfter, String numFactory) {

    String toJson() {
        return BacktestPerformanceTuningHarness.GSON.toJson(this);
    }

    double gcOverhead() {
        if (runtimeStats.overallRuntime().isZero()) {
            return 0d;
        }
        return gcDelta.collectionTime().toNanos() / (double) runtimeStats.overallRuntime().toNanos();
    }

    String describeSweetSpot() {
        return String.format(Locale.ROOT,
                "{strategies=%d, bars=%d, barCount=%s, maxBarCountHint=%s (effective=%s), heapMax=%s, overallRuntime=%s, gcOverhead=%s}",
                strategyCount, barCount, barCountRequested <= 0 ? "full" : Integer.toString(barCountRequested),
                maximumBarCountHintRequested <= 0 ? "default" : Integer.toString(maximumBarCountHintRequested),
                Integer.toString(maximumBarCountHintEffective),
                BacktestPerformanceTuningHarness.formatBytes(heapAfter.maxBytes()), runtimeStats.overallRuntime(),
                String.format(Locale.ROOT, "%.2f%%", gcOverhead() * 100d));
    }
}

record HeapSnapshot(long maxBytes, long committedBytes, long usedBytes) {

    static HeapSnapshot capture() {
        MemoryUsage heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        return new HeapSnapshot(Runtime.getRuntime().maxMemory(), heap.getCommitted(), heap.getUsed());
    }
}

record GcSnapshot(long collections, Duration collectionTime) {

    static GcSnapshot capture() {
        long count = 0;
        long timeMillis = 0;
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            long beanCount = bean.getCollectionCount();
            if (beanCount >= 0) {
                count += beanCount;
            }
            long beanTime = bean.getCollectionTime();
            if (beanTime >= 0) {
                timeMillis += beanTime;
            }
        }
        return new GcSnapshot(count, Duration.ofMillis(timeMillis));
    }

    GcSnapshot delta(GcSnapshot before) {
        return new GcSnapshot(collections - before.collections, collectionTime.minus(before.collectionTime));
    }
}

/**
 * 一个围绕 BarSeries 的包装器，用于覆盖指标缓存的最大 K 线数量提示。
 * <p>
 * 这个包装器在性能调优过程中被使用，用于测试不同的最大 K 线数量提示对性能和内存使用的影响。它将所有 BarSeries 操作委托给底层序列，但会覆盖
 * {@link #getMaximumBarCount()} 以返回指定的提示。
 * <p>
 * 最大 K 线数量提示在构建后无法更改（setMaximumBarCount 会抛出
 * UnsupportedOperationException），因为这是一个仅用于基准测试的提示性覆盖。
 */
final class MaxBarCountHintSeries implements BarSeries {

    private static final long serialVersionUID = 4398573823756330718L;

    private final BarSeries delegate;
    private final int maximumBarCountHint;

    MaxBarCountHintSeries(BarSeries delegate, int maximumBarCountHint) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        this.maximumBarCountHint = maximumBarCountHint;
    }

    @Override
    public NumFactory numFactory() {
        return delegate.numFactory();
    }

    @Override
    public BarBuilder barBuilder() {
        return delegate.barBuilder();
    }

    @Override
    public String getName() {
        return delegate.getName();
    }

    @Override
    public Bar getBar(int i) {
        return delegate.getBar(i);
    }

    @Override
    public int getBarCount() {
        return delegate.getBarCount();
    }

    @Override
    public List<Bar> getBarData() {
        return delegate.getBarData();
    }

    @Override
    public int getBeginIndex() {
        return delegate.getBeginIndex();
    }

    @Override
    public int getEndIndex() {
        return delegate.getEndIndex();
    }

    @Override
    public int getMaximumBarCount() {
        return maximumBarCountHint;
    }

    @Override
    public void setMaximumBarCount(int maximumBarCount) {
        throw new UnsupportedOperationException("Maximum bar count is a hint-only override for benchmarking");
    }

    @Override
    public int getRemovedBarsCount() {
        return delegate.getRemovedBarsCount();
    }

    @Override
    public void addBar(Bar bar, boolean replace) {
        delegate.addBar(bar, replace);
    }

    @Override
    public void addTrade(Num tradeVolume, Num tradePrice) {
        delegate.addTrade(tradeVolume, tradePrice);
    }

    @Override
    public void addPrice(Num price) {
        delegate.addPrice(price);
    }

    @Override
    public BarSeries getSubSeries(int startIndex, int endIndex) {
        return delegate.getSubSeries(startIndex, endIndex);
    }
}

final class HarnessCli {

    boolean help;
    boolean tune;
    boolean throughputControl;
    boolean progress;
    boolean pauseBetweenRuns = true;

    int topK = BacktestPerformanceTuningHarness.DEFAULT_TOP_K;
    int barCount;
    int strategyCount = -1;
    int maximumBarCountHint;

    int tuneStrategyStart = BacktestPerformanceTuningHarness.DEFAULT_TUNE_STRATEGY_START;
    int tuneStrategyStep = BacktestPerformanceTuningHarness.DEFAULT_TUNE_STRATEGY_STEP;
    int tuneStrategyMax = BacktestPerformanceTuningHarness.DEFAULT_TUNE_STRATEGY_MAX;

    double nonlinearGcOverheadThreshold = BacktestPerformanceTuningHarness.DEFAULT_NONLINEAR_GC_OVERHEAD;
    double nonlinearSlowdownRatioThreshold = BacktestPerformanceTuningHarness.DEFAULT_NONLINEAR_SLOWDOWN_RATIO;

    String ohlcResourceFile = BacktestPerformanceTuningHarness.DEFAULT_OHLC_RESOURCE_FILE;
    String parallelism = "1";
    Path throughputOutputDir;

    ExecutionMode executionMode = ExecutionMode.FULL_RESULT;

    List<Integer> tuneBarCounts = List.of();
    List<Integer> tuneMaxBarCountHints = List.of();
    List<String> tuneHeaps = List.of();
    List<Integer> matrixStrategyCounts = List.of();
    List<Integer> matrixBarCounts = List.of();
    List<Integer> matrixMaxBarCountHints = List.of();

    static HarnessCli parse(String[] args) {
        HarnessCli cli = new HarnessCli();
        if (args == null || args.length == 0) {
            return cli;
        }

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
            case "-h", "--help" -> cli.help = true;
            case "--tune" -> cli.tune = true;
            case "--throughputControl", "--throughput-control" -> cli.throughputControl = true;
            case "--progress" -> cli.progress = true;
            case "--pauseBetweenRuns", "--gcBetweenRuns" -> cli.pauseBetweenRuns = true;
            case "--noPauseBetweenRuns", "--noGcBetweenRuns" -> cli.pauseBetweenRuns = false;
            case "--topK" -> cli.topK = Integer.parseInt(requireValue(args, ++i, arg));
            case "--bars", "--barCount" -> cli.barCount = Integer.parseInt(requireValue(args, ++i, arg));
            case "--strategies" -> cli.strategyCount = Integer.parseInt(requireValue(args, ++i, arg));
            case "--maxBarCountHint" -> cli.maximumBarCountHint = Integer.parseInt(requireValue(args, ++i, arg));
            case "--dataset" -> cli.ohlcResourceFile = requireValue(args, ++i, arg);
            case "--executionMode" -> cli.executionMode = parseExecutionMode(requireValue(args, ++i, arg));
            case "--parallelism" -> cli.parallelism = parseParallelism(requireValue(args, ++i, arg));
            case "--throughputOutputDir", "--throughput-output-dir" ->
                cli.throughputOutputDir = Path.of(requireValue(args, ++i, arg));
            case "--matrixStrategyCounts", "--matrix-strategy-counts" ->
                cli.matrixStrategyCounts = parseCsvPositiveInts(requireValue(args, ++i, arg), arg);
            case "--matrixBarCounts", "--matrix-bar-counts" ->
                cli.matrixBarCounts = parseCsvBarCounts(requireValue(args, ++i, arg), arg);
            case "--matrixMaxBarCountHints", "--matrix-max-bar-count-hints" ->
                cli.matrixMaxBarCountHints = parseCsvNonNegativeInts(requireValue(args, ++i, arg), arg);
            case "--tuneStrategyStart" -> cli.tuneStrategyStart = Integer.parseInt(requireValue(args, ++i, arg));
            case "--tuneStrategyStep" -> cli.tuneStrategyStep = Integer.parseInt(requireValue(args, ++i, arg));
            case "--tuneStrategyMax" -> cli.tuneStrategyMax = Integer.parseInt(requireValue(args, ++i, arg));
            case "--tuneBarCounts" -> cli.tuneBarCounts = parseCsvBarCounts(requireValue(args, ++i, arg), arg);
            case "--tuneMaxBarCountHints" ->
                cli.tuneMaxBarCountHints = parseCsvNonNegativeInts(requireValue(args, ++i, arg), arg);
            case "--nonlinearGcOverhead" ->
                cli.nonlinearGcOverheadThreshold = Double.parseDouble(requireValue(args, ++i, arg));
            case "--nonlinearSlowdownRatio" ->
                cli.nonlinearSlowdownRatioThreshold = Double.parseDouble(requireValue(args, ++i, arg));
            case "--tuneHeaps" -> cli.tuneHeaps = parseCsvStrings(requireValue(args, ++i, arg));
            default -> throw new IllegalArgumentException("Unknown argument: " + arg);
            }
        }

        if (!cli.tuneHeaps.isEmpty()) {
            cli.tune = true;
        }

        return cli;
    }

    List<String> toChildTuneArgs() {
        List<String> args = new ArrayList<>();
        args.add("--tune");
        args.add("--dataset");
        args.add(ohlcResourceFile);
        args.add("--executionMode");
        args.add(executionMode == ExecutionMode.KEEP_TOP_K ? "topK" : "full");
        args.add("--topK");
        args.add(Integer.toString(topK));

        args.add("--tuneStrategyStart");
        args.add(Integer.toString(tuneStrategyStart));
        args.add("--tuneStrategyStep");
        args.add(Integer.toString(tuneStrategyStep));
        args.add("--tuneStrategyMax");
        args.add(Integer.toString(tuneStrategyMax));

        if (!tuneBarCounts.isEmpty()) {
            args.add("--tuneBarCounts");
            args.add(joinCsvInts(tuneBarCounts));
        }
        if (!tuneMaxBarCountHints.isEmpty()) {
            args.add("--tuneMaxBarCountHints");
            args.add(joinCsvInts(tuneMaxBarCountHints));
        }

        args.add("--nonlinearGcOverhead");
        args.add(Double.toString(nonlinearGcOverheadThreshold));
        args.add("--nonlinearSlowdownRatio");
        args.add(Double.toString(nonlinearSlowdownRatioThreshold));

        if (progress) {
            args.add("--progress");
        }
        if (pauseBetweenRuns) {
            args.add("--pauseBetweenRuns");
        } else {
            args.add("--noPauseBetweenRuns");
        }

        return args;
    }

    List<Integer> buildTuneStrategyCounts() {
        if (tuneStrategyStart <= 0 || tuneStrategyStep <= 0 || tuneStrategyMax <= 0) {
            throw new IllegalArgumentException("Tune strategy counts must be positive");
        }
        if (tuneStrategyStart > tuneStrategyMax) {
            throw new IllegalArgumentException("tuneStrategyStart must be <= tuneStrategyMax");
        }

        List<Integer> counts = new ArrayList<>();
        for (int strategies = tuneStrategyStart; strategies <= tuneStrategyMax; strategies += tuneStrategyStep) {
            counts.add(strategies);
        }
        return counts;
    }

    List<SeriesVariant> buildSeriesVariants(int fullBarCount) {
        List<SeriesVariant> variants = new ArrayList<>();

        List<Integer> barCounts = tuneBarCounts.isEmpty() ? List.of(500, 1_000, 2_000, 0) : tuneBarCounts;
        for (int barCount : barCounts) {
            int normalized = barCount <= 0 ? 0 : Math.min(barCount, fullBarCount);
            variants.add(new SeriesVariant(normalized, 0));
        }

        List<Integer> hints = tuneMaxBarCountHints.isEmpty() ? List.of(0, 512, 1_024, 2_048) : tuneMaxBarCountHints;
        for (int hint : hints) {
            if (hint < 0) {
                continue;
            }
            variants.add(new SeriesVariant(0, hint));
        }

        return dedupeVariants(variants);
    }

    List<ThroughputMatrixCell> buildThroughputCells(int fullBarCount) {
        List<Integer> strategyCounts = matrixStrategyCounts.isEmpty()
                ? BacktestPerformanceTuningHarness.DEFAULT_MATRIX_STRATEGY_COUNTS
                : matrixStrategyCounts;
        strategyCounts = dedupeIntegers(strategyCounts);
        List<Integer> barCounts = matrixBarCounts.isEmpty() ? BacktestPerformanceTuningHarness.DEFAULT_MATRIX_BAR_COUNTS
                : matrixBarCounts;
        barCounts = dedupeIntegers(barCounts);
        List<Integer> maximumBarCountHints = matrixMaxBarCountHints.isEmpty()
                ? BacktestPerformanceTuningHarness.DEFAULT_MATRIX_MAX_BAR_COUNT_HINTS
                : matrixMaxBarCountHints;
        maximumBarCountHints = dedupeIntegers(maximumBarCountHints);

        List<ThroughputMatrixCell> cells = new ArrayList<>();
        for (int strategyCount : strategyCounts) {
            for (int rawBarCount : barCounts) {
                int barCount = rawBarCount <= 0 ? 0 : Math.min(rawBarCount, fullBarCount);
                for (int maximumBarCountHint : maximumBarCountHints) {
                    String cellId = "s" + strategyCount + "-b" + (barCount <= 0 ? "full" : barCount) + "-m"
                            + maximumBarCountHint;
                    cells.add(new ThroughputMatrixCell(cellId, strategyCount, barCount, maximumBarCountHint,
                            executionMode, topK));
                }
            }
        }
        return cells;
    }

    private static List<Integer> dedupeIntegers(List<Integer> values) {
        List<Integer> deduped = new ArrayList<>();
        for (Integer candidate : values) {
            if (!deduped.contains(candidate)) {
                deduped.add(candidate);
            }
        }
        return deduped;
    }

    private List<SeriesVariant> dedupeVariants(List<SeriesVariant> variants) {
        List<SeriesVariant> deduped = new ArrayList<>();
        for (SeriesVariant candidate : variants) {
            boolean exists = false;
            for (SeriesVariant existing : deduped) {
                if (existing.barCount() == candidate.barCount()
                        && existing.maximumBarCountHint() == candidate.maximumBarCountHint()) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                deduped.add(candidate);
            }
        }
        return deduped;
    }

    private static ExecutionMode parseExecutionMode(String raw) {
        String normalized = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
        case "topk", "top_k", "keeptopk", "keep_top_k" -> ExecutionMode.KEEP_TOP_K;
        case "full", "all", "full_result", "fullresult" -> ExecutionMode.FULL_RESULT;
        default -> throw new IllegalArgumentException("Unknown executionMode: " + raw);
        };
    }

    private static String requireValue(String[] args, int index, String flag) {
        if (index >= args.length) {
            throw new IllegalArgumentException("Missing value for " + flag);
        }
        return args[index];
    }

    private static List<String> parseCsvStrings(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return Arrays.stream(value.split(",")).map(String::trim).filter(part -> !part.isEmpty()).toList();
    }

    private static String parseParallelism(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if ("auto".equals(normalized)) {
            return normalized;
        }
        int parsed = Integer.parseInt(normalized);
        if (parsed <= 0) {
            throw new IllegalArgumentException("--parallelism must be positive or auto");
        }
        return Integer.toString(parsed);
    }

    private static List<Integer> parseCsvBarCounts(String value, String flag) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        List<Integer> values = Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(part -> !part.isEmpty())
                .map(part -> parseBarCount(part, flag))
                .toList();
        return values;
    }

    private static int parseBarCount(String value, String flag) {
        if ("full".equalsIgnoreCase(value)) {
            return 0;
        }
        int parsed = Integer.parseInt(value);
        if (parsed < 0) {
            String source = flag == null ? "bar count" : flag;
            throw new IllegalArgumentException(source + " values must be >= 0 or full");
        }
        return parsed;
    }

    private static List<Integer> parseCsvPositiveInts(String value, String flag) {
        return parseCsvBoundedInts(value, flag, 1);
    }

    private static List<Integer> parseCsvNonNegativeInts(String value, String flag) {
        return parseCsvBoundedInts(value, flag, 0);
    }

    private static List<Integer> parseCsvBoundedInts(String value, String flag, int minimum) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        List<Integer> values = Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(part -> !part.isEmpty())
                .map(Integer::parseInt)
                .toList();
        for (int parsed : values) {
            if (parsed < minimum) {
                throw new IllegalArgumentException(flag + " values must be >= " + minimum);
            }
        }
        return values;
    }

    private static String joinCsvInts(List<Integer> values) {
        return values.stream().map(Object::toString).reduce((left, right) -> left + "," + right).orElse("");
    }
}
