/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis.elliottwave;

import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.time.Duration;
import java.util.Optional;
import java.time.Instant;
import java.util.Objects;
import java.awt.Color;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import org.ta4j.core.indicators.elliott.ElliottConfidenceScorer;
import org.ta4j.core.indicators.elliott.ElliottInvalidationIndicator;
import org.ta4j.core.indicators.elliott.ElliottConfluenceIndicator;
import org.ta4j.core.indicators.elliott.ElliottWaveCountIndicator;
import org.ta4j.core.indicators.elliott.ElliottScenarioIndicator;
import org.ta4j.core.indicators.elliott.ElliottChannelIndicator;
import org.ta4j.core.indicators.elliott.ElliottSwingCompressor;
import org.ta4j.core.indicators.elliott.ElliottPhaseIndicator;
import org.ta4j.core.indicators.elliott.ElliottRatioIndicator;
import org.ta4j.core.indicators.elliott.ElliottSwingMetadata;
import org.ta4j.core.indicators.elliott.ElliottScenarioSet;
import org.ta4j.core.indicators.elliott.ElliottWaveFacade;
import org.ta4j.core.indicators.elliott.ElliottScenario;
import org.ta4j.core.indicators.elliott.ElliottDegree;
import org.ta4j.core.indicators.elliott.ElliottRatio;
import org.ta4j.core.indicators.elliott.ElliottTrendBias;
import org.ta4j.core.indicators.elliott.ScenarioType;
import org.ta4j.core.indicators.elliott.ElliottSwing;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.PriceChannel;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

import ta4jexamples.charting.annotation.BarSeriesLabelIndicator.LabelPlacement;
import ta4jexamples.charting.annotation.BarSeriesLabelIndicator.BarLabel;
import ta4jexamples.charting.annotation.BarSeriesLabelIndicator;
import ta4jexamples.charting.ChannelBoundaryIndicator;
import ta4jexamples.charting.workflow.ChartWorkflow;
import ta4jexamples.charting.builder.ChartPlan;

import ta4jexamples.datasources.YahooFinanceHttpBarSeriesDataSource;
import ta4jexamples.datasources.CoinbaseHttpBarSeriesDataSource;
import ta4jexamples.datasources.BarSeriesDataSource;
import ta4jexamples.analysis.elliottwave.demo.ElliottWaveDemoSupport;
import ta4jexamples.analysis.elliottwave.support.OssifiedElliottWaveSeriesLoader;

/**
 * 展示了艾略特波浪指标套件（波段、阶段、斐波那契验证、通道、比例、汇合评分、无效性检查），以及图表可视化和枢轴标签。
 * <p>
 * 此分析类提供了使用艾略特波浪分析框架的完整示例，包括：
 * <ul>
 * <li>使用基于 ZigZag 的摆动识别进行摆动检测</li>
 * <li>阶段识别（脉冲波 1-5 和修正波A-B-C）</li>
 * <li>使用可配置的容差进行斐波那契比率验证</li>
 * <li>通道投影（上、下和中位边界）</li>
 * <li>Confluence 评分（结合多个艾略特波信号）</li>
 * <li>基于情景的分析与置信度评分</li>
 * <li>带有波型转折点标签的图表可视化</li>
 * </ul>
 * <p>
 * 该类可以通过命令行运行，并带有可选参数来从外部源加载数据，或者它会使用默认的固化数据集。
 * <p>
 * 命令行用法（可选）：
 *
 * <pre>
 * java ElliottWaveIndicatorSuiteDemo [dataSource] [ticker] [barDuration] [startEpoch] [endEpoch]
 * java ElliottWaveIndicatorSuiteDemo [dataSource] [ticker] [barDuration] [degree] [startEpoch] [endEpoch]
 * </pre>
 *
 * 位置：
 * <ul>
 * <li>{@code dataSource}: "YahooFinance" 或 "Coinbase"</li>
 * <li>{@code ticker}: 符号（例如，"BTC-USD"、"AAPL"）</li>
 * <li>{@code barDuration}: ISO-8601 格式的时间长度（例如，“PT1D”表示每日）</li>
 * <li>{@code degree}: 艾略特级别（可选；如果省略，则推荐基于 K 线的持续时间和 K 线数量）</li>
 * <li>{@code startEpoch}: 开始时间，以 Unix 纪元秒为单位</li>
 * <li>{@code endEpoch}: 结束时间以 Unix 纪元秒表示（可选，默认为当前时间）</li>
 * </ul>
 * <p>
 * 如果未提供任何参数，该类将从类路径资源中加载默认的固化数据集。
 * <p>
 * 关于特定资产的使用示例，请参阅：
 * <ul>
 * <li>{@link ElliottWavePresetDemo} - 用于固定化和实时运行的预设启动器</li>
 * <li>{@link ta4jexamples.analysis.elliottwave.demo.ElliottWaveAdaptiveSwingAnalysis}
 * - 自适应波段检测演示</li>
 * <li>{@link ta4jexamples.analysis.elliottwave.demo.ElliottWaveMultiDegreeAnalysisDemo}
 * - cross-degree 场景验证演示</li>
 * <li>{@link ta4jexamples.analysis.elliottwave.demo.ElliottWavePatternProfileDemo}
 * - 模式感知配置文件演示</li>
 * </ul>
 * <p>
 * 用于程序化使用时，请参见 {@link #analyze(BarSeries, ElliottDegree, double)} 和
 * {@link #visualizeAnalysisResult(AnalysisResult)}。
 *
 * @see org.ta4j.core.indicators.elliott.ElliottWaveFacade
 * @see org.ta4j.core.indicators.elliott.ElliottSwingIndicator
 * @see org.ta4j.core.indicators.elliott.ElliottPhaseIndicator
 * @see org.ta4j.core.indicators.elliott.ElliottScenarioIndicator
 * @see ElliottWavePresetDemo
 * @since 0.22.4
 */
public class ElliottWaveIndicatorSuiteDemo {

    private static final Logger LOG = LogManager.getLogger(ElliottWaveIndicatorSuiteDemo.class);

    /**
     * 从类路径加载的默认 OHLCV 资源文件，未提供参数时加载。
     */
    private static final String DEFAULT_OHLCV_RESOURCE = "Coinbase-BTC-USD-PT1D-20230616_20231011.json";
    /**
     * 在显式解析或自动选择失败时使用默认的艾略特波度。
     */
    private static final ElliottDegree DEFAULT_DEGREE = ElliottDegree.PRIMARY;
    /** 相位验证的默认斐波那契容忍度 = 0.25 = 25%。 */
    private static final double DEFAULT_FIB_TOLERANCE = 0.25;

    /**
     * 艾略特波浪分析演示的主要入口点。
     * <p>
     * 支持两种操作模式：
     * <ol>
     * <li><b>通过位置参数传递外部/实时负载：</b>从数据源中加载市场数据，并运行完整的分析+图表工作流。</li>
     * <li><b>无参数：</b> 加载默认的固化类路径数据集。</li>
     * </ol>
     * <p>
     * 位置参数合同具有确定性：
     * <ol>
     * <li><b>自动度形式（4-5 个参数）：</b>
     * {@code [0]=dataSource, [1]=ticker, [2]=barDuration, [3]=startEpochSeconds, [4]=endEpochSeconds(optional)}</li>
     * <li><b>显式形式（5-6 个参数）：</b>
     * {@code [0]=dataSource, [1]=ticker, [2]=barDuration, [3]=degree, [4]=startEpochSeconds, [5]=endEpochSeconds(optional)}</li>
     * </ol>
     * <p>
     * 在 5 个参数的情况下，{@code args[3]} 的歧义被消除如下：
     * <ul>
     * <li>以数字表示的纪元秒数（自动度形式）</li>
     * <li>当为非数字形式时，使用 {@link ElliottDegree} 代币</li>
     * </ul>
     *
     * @param args 在上述位置性合约之一之后的命令行参数
     */
    public static void main(String[] args) {
        BarSeries series = loadBarSeries(args);
        if (series == null || series.isEmpty()) {
            if (series == null) {
                LOG.error("Bar series was null");
            } else {
                LOG.error("Series is empty, nothing to analyze.");
            }
            System.exit(1);
            return;
        }

        ElliottDegree degree = resolveDegree(args, series);
        ElliottWaveIndicatorSuiteDemo analysis = new ElliottWaveIndicatorSuiteDemo();
        AnalysisResult result = analysis.analyze(series, degree, DEFAULT_FIB_TOLERANCE);

        // 将输出结果以 JSON 格式结构化呈现（默认不显示图表图像）
        ElliottWaveAnalysisReport structuredResult = result.structuredResult();
        String json = structuredResult.toJson(false);
        LOG.info("Structured analysis result: {}", json);

        // 可选：可视化图表
        analysis.visualizeAnalysisResult(result);
    }

    /**
     * 使用固定的类路径数据集运行艾略特波浪套件。
     *
     * @param resourceOwner  类路径资源解析的拥有者类
     * @param resource       将 classpath JSON 资源用于加载
     * @param seriesName     要分配的系列名称。
     * @param explicitDegree 级别覆盖，或 {@code null} 以自动选择
     */
    static void runOssifiedResource(Class<?> resourceOwner, String resource, String seriesName,
            ElliottDegree explicitDegree) {
        BarSeries series = OssifiedElliottWaveSeriesLoader.loadSeries(resourceOwner, resource, seriesName, LOG);
        if (series == null || series.isEmpty()) {
            LOG.error("No data available for resource {}", resource);
            return;
        }

        ElliottDegree degree = explicitDegree == null ? ElliottWaveDemoSupport.autoSelectDegree(series)
                : explicitDegree;
        ElliottWaveIndicatorSuiteDemo analysis = new ElliottWaveIndicatorSuiteDemo();
        AnalysisResult result = analysis.analyze(series, degree, DEFAULT_FIB_TOLERANCE);
        String json = result.structuredResult().toJson(false);
        LOG.info("Structured analysis result: {}", json);
        analysis.visualizeAnalysisResult(result);
    }

    /**
     * 根据命令行参数或默认值加载一根 K 线序列。
     * <p>
     * 如果提供了 4-6 个参数，则从外部数据源加载数据。否则，将从类路径资源中加载默认的固化数据集。
     * <p>
     * 参数布局（以 0 为基准的索引）与 {@link #loadBarSeriesFromArgs(String[])} 中记录的相同。
     *
     * @param args 命令行参数
     * @return 加载的 K 线序列，或者如果加载失败则为 {@code null}
     */
    private static BarSeries loadBarSeries(String[] args) {
        if (args.length >= 4) {
            return loadBarSeriesFromArgs(args);
        } else {
            return loadSeries(DEFAULT_OHLCV_RESOURCE);
        }
    }

    /**
     * 解析命令行参数，并从外部数据源加载 K 线序列数据。
     * <p>
     * 参数布局（以 0 为基准的索引）：
     * <ul>
     * <li>{@code args[0]}：数据源名称（"YahooFinance"或"Coinbase"）</li>
     * <li>{@code args[1]}: 股票代码（例如，“BTC-USD”、“AAPL”）</li>
     * <li>{@code args[2]}: K 线持续时间（ISO-8601 格式，例如："PT1D"、"PT4H"、"PT5M"）</li>
     * <li>{@code args[3]}：根据整体参数数量以及该参数是否解析为时间单位，可以是
     * {@link ElliottDegree}（不区分大小写）或者起始时间单位（秒）。</li>
     * <li>{@code args[4]}: 当提供度数时，起始纪元秒数；否则为结束纪元秒数。</li>
     * <li>{@code args[5]}：结束纪元秒数（仅当提供了度数且明确指定了结束时间时适用）</li>
     * </ul>
     * <p>
     * 支持的格式（以 Unix epoch 秒为单位的 {@code startEpoch} 和 {@code endEpoch}）：
     * <ul>
     * <li>4 个参数：dataSource、ticker、barDuration、startEpoch（endEpoch 默认为现在）</li>
     * <li>5 个参数无度数：dataSource、ticker、barDuration、startEpoch、endEpoch</li>
     * <li>5 个参数，包括：度数为 dataSource， ticker，度数为 barDuration，度数为 startEpoch（endEpoch
     * 默认为现在）</li>
     * <li>6 个参数：dataSource、ticker、barDuration、degree、startEpoch、endEpoch</li>
     * </ul>
     *
     * @param args 命令行参数（至少包含 4 个元素）
     * @return 加载的 K 线序列，或者如果解析或加载失败则为 {@code null}
     */
    private static BarSeries loadBarSeriesFromArgs(String[] args) {
        Optional<BarSeriesRequest> request = parseBarSeriesRequest(args);
        if (request.isEmpty()) {
            return null;
        }
        BarSeriesRequest parsed = request.get();
        BarSeries series = loadSeriesFromDataSource(parsed.dataSource(), parsed.ticker(), parsed.barDuration(),
                parsed.startTime(), parsed.endTime());
        if (series == null) {
            LOG.error("Failed to retrieve bar series from {} for ticker {} with duration {} from {} to {}",
                    parsed.dataSource(), parsed.ticker(), parsed.barDuration(), parsed.startTime(), parsed.endTime());
        }
        return series;
    }

    /**
     * 将命令行参数解析为 {@link BarSeriesRequest} 格式。
     * <p>
     * 参数布局和支持的格式与 {@link #loadBarSeriesFromArgs(String[])} 一致。总结如下：
     * <ul>
     * <li>{@code args[0]}: 数据来源（"YahooFinance"或"Coinbase"）</li>
     * <li>{@code args[1]}：股票代码</li>
     * <li>{@code args[2]}: K 线持续时间（ISO-8601 标准）</li>
     * <li>{@code args[3]}: {@link ElliottDegree} 或起始时刻的秒数</li>
     * <li>{@code args[4]}: 当提供度数时，起始纪元秒数；否则为结束纪元秒数。</li>
     * <li>{@code args[5]}：结束纪元秒数（仅当提供了度数且明确指定了结束时间时适用）</li>
     * </ul>
     *
     * @param args 命令行参数
     * @return 当参数有效时，输出 {@link BarSeriesRequest}；当解析失败时，输出
     *         {@link Optional#empty()}。
     */
    static Optional<BarSeriesRequest> parseBarSeriesRequest(String[] args) {
        if (args.length < 4) {
            LOG.error(
                    "Insufficient arguments: expected at least 4, but got {}. Required: [dataSource] [ticker] [barDuration] [startEpoch] [endEpoch?] (optional degree before startEpoch)",
                    args.length);
            return Optional.empty();
        }

        String dataSource = args[0];
        if (dataSource == null || dataSource.trim().isEmpty()) {
            LOG.error(
                    "Invalid dataSource argument: cannot be null or empty. Provided value: '{}'. Supported sources: YahooFinance, Coinbase",
                    dataSource);
            return Optional.empty();
        }
        dataSource = dataSource.trim();
        if (!"YahooFinance".equalsIgnoreCase(dataSource) && !"Coinbase".equalsIgnoreCase(dataSource)) {
            LOG.error("Unsupported dataSource: '{}'. Supported sources: YahooFinance, Coinbase", dataSource);
            return Optional.empty();
        }

        String ticker = args[1];
        if (ticker == null || ticker.trim().isEmpty()) {
            LOG.error("Invalid ticker argument: cannot be null or empty. Provided value: '{}'", ticker);
            return Optional.empty();
        }
        ticker = ticker.trim();

        String barDurationStr = args[2];
        if (barDurationStr == null || barDurationStr.trim().isEmpty()) {
            LOG.error(
                    "Invalid barDuration argument: cannot be null or empty. Provided value: '{}'. Expected ISO-8601 duration format (e.g., PT1D, PT4H, PT5M)",
                    barDurationStr);
            return Optional.empty();
        }
        barDurationStr = barDurationStr.trim();

        String normalizedDurationStr = normalizeDurationString(barDurationStr);

        Duration barDuration;
        try {
            barDuration = Duration.parse(normalizedDurationStr);
            if (barDuration.isZero() || barDuration.isNegative()) {
                LOG.error("Invalid barDuration: '{}' must be a positive duration. Parsed value: {}", barDurationStr,
                        barDuration);
                return Optional.empty();
            }
        } catch (Exception ex) {
            LOG.error(
                    "Failed to parse barDuration '{}' as ISO-8601 duration. Error: {}. Expected format: PT1D (daily), PT4H (4-hour), PT5M (5-minute), etc. Note: Java Duration.parse() converts days to hours (PT1D becomes PT24H)",
                    barDurationStr, ex.getMessage());
            return Optional.empty();
        }

        boolean hasDegreeToken = hasDegreeToken(args);
        if (args.length >= 6 && isEpochSeconds(args[3])) {
            LOG.error(
                    "Invalid arguments: expected degree in position 4 when providing 6 arguments. Received epoch value '{}'",
                    args[3]);
            return Optional.empty();
        }

        int startEpochIndex = hasDegreeToken ? 4 : 3;

        String startEpochStr = args[startEpochIndex];
        if (startEpochStr == null || startEpochStr.trim().isEmpty()) {
            LOG.error(
                    "Invalid startEpoch argument: cannot be null or empty. Provided value: '{}'. Expected Unix timestamp in seconds",
                    startEpochStr);
            return Optional.empty();
        }
        startEpochStr = startEpochStr.trim();
        Instant startTime;
        try {
            long startEpochSeconds = Long.parseLong(startEpochStr);
            if (startEpochSeconds < 0) {
                LOG.error(
                        "Invalid startEpoch: '{}' must be a non-negative Unix timestamp (seconds since 1970-01-01). Provided value: {}",
                        startEpochStr, startEpochSeconds);
                return Optional.empty();
            }
            startTime = Instant.ofEpochSecond(startEpochSeconds);
        } catch (NumberFormatException ex) {
            LOG.error(
                    "Failed to parse startEpoch '{}' as a long integer. Error: {}. Expected Unix timestamp in seconds (e.g., 1686960000)",
                    startEpochStr, ex.getMessage());
            return Optional.empty();
        } catch (Exception ex) {
            LOG.error("Failed to create Instant from startEpoch '{}'. Error: {}", startEpochStr, ex.getMessage());
            return Optional.empty();
        }

        String endEpochStr = args.length > startEpochIndex + 1 ? args[startEpochIndex + 1] : null;
        Instant endTime;
        if (endEpochStr != null) {
            if (endEpochStr.trim().isEmpty()) {
                LOG.warn("endEpoch argument is empty, using current time");
                endTime = Instant.now();
            } else {
                endEpochStr = endEpochStr.trim();
                try {
                    long endEpochSeconds = Long.parseLong(endEpochStr);
                    if (endEpochSeconds < 0) {
                        LOG.error(
                                "Invalid endEpoch: '{}' must be a non-negative Unix timestamp (seconds since 1970-01-01). Provided value: {}",
                                endEpochStr, endEpochSeconds);
                        return Optional.empty();
                    }
                    endTime = Instant.ofEpochSecond(endEpochSeconds);
                } catch (NumberFormatException ex) {
                    LOG.error(
                            "Failed to parse endEpoch '{}' as a long integer. Error: {}. Expected Unix timestamp in seconds (e.g., 1697040000)",
                            endEpochStr, ex.getMessage());
                    return Optional.empty();
                } catch (Exception ex) {
                    LOG.error("Failed to create Instant from endEpoch '{}'. Error: {}", endEpochStr, ex.getMessage());
                    return Optional.empty();
                }
            }
        } else {
            endTime = Instant.now();
        }

        if (!startTime.isBefore(endTime)) {
            LOG.error("Invalid time range: startTime ({}) must be before endTime ({}). startEpoch: {}, endEpoch: {}",
                    startTime, endTime, startEpochStr, endEpochStr != null ? endEpochStr : "now");
            return Optional.empty();
        }

        return Optional.of(new BarSeriesRequest(dataSource, ticker, barDuration, startTime, endTime));
    }

    /**
     * 从位置命令行参数中派生出的市场数据请求。
     *
     * @param dataSource  标准化数据源令牌（YahooFinance 或 Coinbase）
     * @param ticker      市场符号（例如 BTC-USD，^GSPC）
     * @param barDuration 解析 K 线持续时间
     * @param startTime   解析开始时间（包含）
     * @param endTime     解析结束时间（包含）
     */
    record BarSeriesRequest(String dataSource, String ticker, Duration barDuration, Instant startTime,
            Instant endTime) {
    }

    /**
     * 为 Java 的 Duration.parse()格式 ISO-8601 持续时间字符串进行标准化
     * <p>
     * Java 的 {@link Duration#parse(String)} 不支持 ISO-8601
     * 格式中的天数（D），只支持小时（H）、分钟（M）和秒（S）。此方法将基于天数的持续时间转换为基于小时的持续时间（例如，PT1D -> PT24H，PT2D
     * -> PT48H）。
     * <p>
     * 如果持续时间字符串不包含天数，则保持不变返回。
     *
     * @param durationStr ISO-8601 持续时间字符串（例如，"PT1D"、"PT4H"、"PT5M"）
     * @return 可通过 {@link Duration#parse(String)} 解析的规范化持续时间字符串
     */
    private static String normalizeDurationString(String durationStr) {
        if (durationStr == null || durationStr.trim().isEmpty()) {
            return durationStr;
        }

        // 检查持续时间是否包含天数（D）的模式：PT 后面跟着一个数字和D（例如，PT1D、PT2D）。Java 的
        // Duration.parse()不支持天数，因此需要转换为小时数。
        if (durationStr.contains("D") && durationStr.startsWith("PT")) {
            java.util.regex.Pattern dayPattern = java.util.regex.Pattern.compile("PT(\\d+)D");
            java.util.regex.Matcher matcher = dayPattern.matcher(durationStr);

            if (matcher.find()) {
                try {
                    int days = Integer.parseInt(matcher.group(1));
                    int hours = days * 24;
                    // 将 PT(\d+)D 替换为 PT(\d+)H
                    return durationStr.replaceFirst("PT\\d+D", "PT" + hours + "H");
                } catch (NumberFormatException e) {
                    LOG.warn("Failed to parse day component from duration string '{}'", durationStr, e);
                    // 返回原始持续时间字符串，保持不变
                    return durationStr;
                }
            }
        }

        // 未找到天数，或者模式不匹配，直接返回原样
        return durationStr;
    }

    /**
     * 根据命令行参数中的位置信息，确定艾略特波级。
     * <p>
     * 如果 {@code args[3]} 中存在一个明确的度数标记（由 {@link #hasDegreeToken(String[])}
     * 确定），则使用该值。否则，度数将从 {@code series} 特征中自动选择。
     *
     * @param args   命令行参数
     * @param series 用于自动选择的 K 线序列
     * @return 解析分析等级
     */
    static ElliottDegree resolveDegree(String[] args, BarSeries series) {
        Optional<ElliottDegree> explicitDegree = parseExplicitDegree(args);
        if (explicitDegree.isPresent()) {
            return explicitDegree.get();
        }
        return ElliottWaveDemoSupport.autoSelectDegree(series);
    }

    /**
     * 自动从 K 线序列的持续时间和历史数据大小中选择一个艾略特度数。
     * <p>
     * 这个辅助工具用于演示性进入点，这些进入点应该遵循与这个套件相同的推荐逻辑。相关功能由
     * {@link ElliottWaveDemoSupport#autoSelectDegree(BarSeries)} 负责。
     *
     * @param series 用于推荐的 K 线序列
     * @return 推荐的幅度，或当无法得出推荐值时为 {@link #DEFAULT_DEGREE}
     * @since 0.24.2
     * @deprecated 用 {@link ElliottWaveDemoSupport#autoSelectDegree(BarSeries)} 代替
     */
    @Deprecated(since = "0.24.2", forRemoval = false)
    public static ElliottDegree autoSelectDegree(BarSeries series) {
        return ElliottWaveDemoSupport.autoSelectDegree(series);
    }

    /**
     * 当存在时，解析 {@code args[3]} 中的明确程度标记。
     * <p>
     * 此方法仅在 {@link #hasDegreeToken(String[])} 返回 {@code true} 时生效。
     *
     * @param args 命令行参数
     * @return 解析程度，{@link #DEFAULT_DEGREE} 表示无效程度标记，当不存在明确的程度标记时，该值为空。
     */
    private static Optional<ElliottDegree> parseExplicitDegree(String[] args) {
        if (!hasDegreeToken(args)) {
            return Optional.empty();
        }
        String degreeValue = args[3];
        if (degreeValue == null || degreeValue.trim().isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(ElliottDegree.valueOf(degreeValue.trim().toUpperCase()));
        } catch (IllegalArgumentException ex) {
            LOG.warn("Invalid degree '{}', using default: {}", degreeValue, DEFAULT_DEGREE);
            return Optional.of(DEFAULT_DEGREE);
        }
    }

    /**
     * 确定参数数组是否在 {@code args[3]} 位置包含一个明确的度数标记。
     * <p>
     * 规则：
     * <ul>
     * <li>{@code args.length < 5}：未明确指定程度标记</li>
     * <li>{@code args.length >= 6}：在 {@code args[3]} 处需要明确的度数标记</li>
     * <li>{@code args.length == 5}: 当 {@code args[3]} 不是数字时，仅将其视为度数，而不是以秒为单位。</li>
     * </ul>
     *
     * @param args 命令行参数
     * @return {@code true} 当 {@code args[3]} 应被解释为程度标记时
     */
    private static boolean hasDegreeToken(String[] args) {
        if (args.length < 5) {
            return false;
        }
        if (args.length >= 6) {
            return true;
        }
        return !isEpochSeconds(args[3]);
    }

    /**
     * 检查一个标记是否可以解析为 Unix 纪元秒。
     *
     * @param value 从参数解析中获取原始令牌
     * @return {@code true} 当令牌是有效的 {@code long} 值时
     */
    private static boolean isEpochSeconds(String value) {
        if (value == null || value.trim().isEmpty()) {
            return false;
        }
        try {
            Long.parseLong(value.trim());
            return true;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    /**
     * 对提供的 K 线序列进行全面的艾略特波浪分析。
     * <p>
     * 该方法支持执行完整的分析工作流：
     * <ol>
     * <li>设置艾略特波分析框架（压缩器和外层接口）。</li>
     * <li>检索所有分析指标</li>
     * <li>记录分析结果和情景细节</li>
     * <li>为所有场景构建图表计划（但不显示这些图表）。</li>
     * </ol>
     * <p>
     * 可以通过编程方式调用此方法，无需显示图表即可对任何 K 线序列进行艾略特波浪分析。要查看结果，请调用
     * {@link #visualizeAnalysisResult(AnalysisResult)} 并传入返回的结果。
     * <p>
     * 示例用法：
     *
     * <pre>
     * BarSeries series = // ... load your bar series
     * ElliottWaveIndicatorSuiteDemo analysis = new ElliottWaveIndicatorSuiteDemo();
     * AnalysisResult result = analysis.analyze(series, ElliottDegree.PRIMARY, 0.25);
     * // 可选可视化
     * analysis.visualizeAnalysisResult(result);
     * </pre>
     *
     * @param series       需要分析的 K 线序列（不能为空或为空）
     * @param degree       用于检测波动的艾略特波级别
     * @param fibTolerance 用于相位验证的斐波那契容差（0.0-1.0）。 更高的数值允许更远离理想的斐波那契比例。默认值为
     *                     0.25（25%）。
     * @return 包含所有分析发现和图表计划的 {@link AnalysisResult}。
     * @throws NullPointerException     如果系列为 null
     * @throws IllegalArgumentException 如果系列为空
     */
    public AnalysisResult analyze(BarSeries series, ElliottDegree degree, double fibTolerance) {
        Objects.requireNonNull(series, "Series cannot be null");
        if (series.isEmpty()) {
            throw new IllegalArgumentException("Series cannot be empty");
        }

        ElliottWaveFacade facade = createElliottWaveFacade(series, degree, fibTolerance);
        int endIndex = series.getEndIndex();

        // 从外观中提取所有指标
        ElliottPhaseIndicator phaseIndicator = facade.phase();
        ElliottInvalidationIndicator invalidationIndicator = facade.invalidation();
        ElliottChannelIndicator channelIndicator = facade.channel();
        ElliottRatioIndicator ratioIndicator = facade.ratio();
        ElliottConfluenceIndicator confluenceIndicator = facade.confluence();
        ElliottWaveCountIndicator swingCount = facade.waveCount();
        ElliottWaveCountIndicator filteredSwingCount = facade.filteredWaveCount();
        ElliottScenarioIndicator scenarioIndicator = facade.scenarios();
        ElliottSwingMetadata swingMetadata = ElliottSwingMetadata.of(facade.swing().getValue(endIndex),
                series.numFactory());
        ElliottScenarioSet scenarioSet = scenarioIndicator.getValue(endIndex);
        ElliottTrendBias trendBias = scenarioSet.trendBias();

        // 创建图表指标
        Indicator<Num> ratioValue = new RatioValueIndicator(series, ratioIndicator, "Elliott ratio value");
        Indicator<Num> swingCountAsNum = new IntegerAsNumIndicator(series, swingCount, "Swings (raw)");
        Indicator<Num> filteredSwingCountAsNum = new IntegerAsNumIndicator(series, filteredSwingCount,
                "Swings (compressed)");

        // 为所有场景构建图表计划
        ChartWorkflow chartWorkflow = new ChartWorkflow();
        Optional<ChartPlan> baseCaseChartPlan = Optional.empty();
        List<ChartPlan> alternativeChartPlans = new ArrayList<>();

        String trendLabel = formatTrendBiasLabel(trendBias);
        if (scenarioSet.base().isPresent()) {
            ElliottScenario baseCase = scenarioSet.base().get();
            String baseCaseLabel = "BASE CASE";
            String baseCaseTitle = buildScenarioTitle(degree, series, trendLabel, baseCaseLabel, baseCase);
            BarSeriesLabelIndicator baseCaseWaveLabels = buildWaveLabelsFromScenario(series, baseCase);
            baseCaseChartPlan = Optional.of(buildChartPlan(chartWorkflow, series, channelIndicator, baseCaseWaveLabels,
                    swingCountAsNum, filteredSwingCountAsNum, ratioValue, confluenceIndicator, baseCaseTitle));
        }

        List<ElliottScenario> alternatives = scenarioSet.alternatives();
        for (int i = 0; i < alternatives.size(); i++) {
            ElliottScenario alt = alternatives.get(i);
            String altLabel = String.format("ALTERNATIVE %d", i + 1);
            String altTitle = buildScenarioTitle(degree, series, trendLabel, altLabel, alt);
            BarSeriesLabelIndicator altWaveLabels = buildWaveLabelsFromScenario(series, alt);
            alternativeChartPlans.add(buildChartPlan(chartWorkflow, series, channelIndicator, altWaveLabels,
                    swingCountAsNum, filteredSwingCountAsNum, ratioValue, confluenceIndicator, altTitle));
        }

        // 创建包含图表图像的结构化分析结果
        ElliottWaveAnalysisReport structuredResult = ElliottWaveAnalysisReport.from(degree, swingMetadata,
                phaseIndicator, ratioIndicator, channelIndicator, confluenceIndicator, invalidationIndicator,
                scenarioSet, endIndex, baseCaseChartPlan, alternativeChartPlans);

        // 记录结构化结果（用于向后兼容）
        logStructuredAnalysisResult(structuredResult, scenarioSet, series.numFactory());

        return new AnalysisResult(series.getName(), degree, endIndex, phaseIndicator, invalidationIndicator,
                channelIndicator, ratioIndicator, confluenceIndicator, swingCount, filteredSwingCount,
                scenarioIndicator, swingMetadata, scenarioSet, ratioValue, swingCountAsNum, filteredSwingCountAsNum,
                baseCaseChartPlan, alternativeChartPlans, structuredResult);
    }

    /**
     * 通过显示和保存所有情景的图表来可视化分析结果。
     * <p>
     * 图表被保存到 {@code temp/charts/} 目录中，如果在无头环境运行，则能够显示这些图表。
     * <p>
     * 该方法处理分析结果中包含的图表计划，并使用 JFreeChart 将其呈现出来。首先显示基础情景图表（如果存在），然后显示其他情景图表。
     *
     * @param result 该分析结果包含图表计划和分析数据
     * @throws NullPointerException 如果结果为 null
     */
    public void visualizeAnalysisResult(AnalysisResult result) {
        Objects.requireNonNull(result, "Analysis result cannot be null");

        ChartWorkflow chartWorkflow = new ChartWorkflow();
        boolean isHeadless = GraphicsEnvironment.isHeadless();
        String trendLabel = formatTrendBiasLabel(result.structuredResult().trendBias(),
                result.structuredResult().outlookGate());

        // 显示并保存基础情景图。
        if (result.baseCaseChartPlan().isPresent()) {
            ChartPlan baseCasePlan = result.baseCaseChartPlan().get();
            ElliottScenario baseCase = result.scenarioSet().base().orElseThrow();
            String baseCaseLabel = "BASE CASE";
            String baseCaseWindowTitle = buildScenarioWindowTitle(result.degree(), trendLabel, baseCaseLabel, baseCase,
                    result.seriesName());

            if (!isHeadless) {
                chartWorkflow.display(baseCasePlan, baseCaseWindowTitle);
            }
            chartWorkflow.save(baseCasePlan, "temp/charts", "elliott-wave-analysis-" + result.seriesName().toLowerCase()
                    + "-" + result.degree().name().toLowerCase() + "-base-case");
        }

        // 显示并保存其他情景图表
        List<ElliottScenario> alternatives = result.scenarioSet().alternatives();
        for (int i = 0; i < result.alternativeChartPlans().size() && i < alternatives.size(); i++) {
            ChartPlan altPlan = result.alternativeChartPlans().get(i);
            ElliottScenario alt = alternatives.get(i);
            String altLabel = String.format("ALTERNATIVE %d", i + 1);
            String altWindowTitle = buildScenarioWindowTitle(result.degree(), trendLabel, altLabel, alt,
                    result.seriesName());

            if (!isHeadless) {
                chartWorkflow.display(altPlan, altWindowTitle);
            }
            chartWorkflow.save(altPlan, "temp/charts", "elliott-wave-analysis-" + result.seriesName().toLowerCase()
                    + "-" + result.degree().name().toLowerCase() + "-alternative-" + (i + 1));
        }
    }

    /**
     * 创建用于分析的波段压缩器和艾略特波浪接口。
     * <p>
     * 压缩器通过要求以下条件来过滤噪声：
     * <ul>
     * <li>最小振幅：当前价格的 1%（与资产价格相关的相对阈值）</li>
     * <li>最小长度：2 根 K 线（确保波动代表实际的价格变动）</li>
     * </ul>
     * <p>
     * 这种过滤对于更高阶的分析（初级、中级）非常重要，因为我们需要识别主要趋势结构，而不是微小的日内波动。
     *
     * @param series       要分析的 K 线序列
     * @param degree       艾略特波浪等级
     * @param fibTolerance 用于相位验证的斐波那契区间
     * @return 已配置的艾略特波浪外观
     */
    private static ElliottWaveFacade createElliottWaveFacade(BarSeries series, ElliottDegree degree,
            double fibTolerance) {
        ElliottSwingCompressor compressor = new ElliottSwingCompressor(series);
        return ElliottWaveFacade.zigZag(series, degree, Optional.of(series.numFactory().numOf(fibTolerance)),
                Optional.of(compressor));
    }

    /**
     * 记录结构化分析结果，取代之前的日志记录方式。
     * <p>
     * 该方法会记录在 {@link ElliottWaveAnalysisReport} 中捕获的所有数据，同时保持与之前记录格式向后兼容性。
     *
     * @param result 结构化分析结果
     */
    private static void logStructuredAnalysisResult(ElliottWaveAnalysisReport result, ElliottScenarioSet scenarioSet,
            NumFactory numFactory) {
        // 记录波段快照
        ElliottWaveAnalysisReport.SwingSnapshot snapshot = result.swingSnapshot();
        LOG.info("Elliott swing snapshot valid={}, swings={}, high={}, low={}", snapshot.valid(), snapshot.swings(),
                snapshot.high(), snapshot.low());

        // 记录最新分析
        ElliottWaveAnalysisReport.LatestAnalysis latest = result.latestAnalysis();
        LOG.info("Latest phase={} impulseConfirmed={} correctiveConfirmed={}", latest.phase(),
                latest.impulseConfirmed(), latest.correctiveConfirmed());
        LOG.info("Latest ratio type={} value={}", latest.ratioType(), latest.ratioValue());
        if (latest.channel() != null) {
            LOG.info("Latest channel valid={} upper={} lower={} median={}", latest.channel().valid(),
                    latest.channel().upper(), latest.channel().lower(), latest.channel().median());
        } else {
            LOG.info("Latest channel valid=false");
        }
        LOG.info("Latest confluence score={} confluent={}", latest.confluenceScore(), latest.confluent());
        LOG.info("Latest invalidation={}", latest.invalidation());

        // 日志场景总结
        ElliottWaveAnalysisReport.ScenarioSummary summary = result.scenarioSummary();
        LOG.info("=== Elliott Wave Scenario Analysis ===");
        LOG.info("Scenario summary: {}", summary.summary());
        LOG.info("Strong consensus: {} | Consensus phase: {}", summary.strongConsensus(), summary.consensusPhase());
        logTrendBias(result.trendBias());
        ElliottWaveAnalysisReport.ProbabilityCalibration calibration = result.probabilityCalibration();
        if (calibration != null) {
            LOG.info("Probability calibration: profile={} method={} shrink={}", calibration.profile(),
                    calibration.method(), String.format("%.3f", calibration.shrinkFactor()));
        }
        ElliottWaveAnalysisReport.OutlookGate outlookGate = result.outlookGate();
        if (outlookGate != null) {
            LOG.info(
                    "Outlook gate: eligible={} label={} reason={} topRaw={} topCalibrated={} spread12={} spread13={} strongConsensus={} directionalConsensus={} trendStrength={}",
                    outlookGate.eligible(), outlookGate.outlookLabel(), outlookGate.reason(),
                    String.format("%.1f%%", outlookGate.topScenarioProbability() * 100.0),
                    String.format("%.1f%%", outlookGate.calibratedTopProbability() * 100.0),
                    String.format("%.1f%%", outlookGate.topTwoSpread() * 100.0),
                    String.format("%.1f%%", outlookGate.topThreeSpread() * 100.0), outlookGate.strongConsensus(),
                    outlookGate.directionalConsensus(), String.format("%.1f%%", outlookGate.trendStrength() * 100.0));
        }

        // 以对数形式表示的案例情景
        if (result.baseCase() != null) {
            ElliottWaveAnalysisReport.BaseCaseScenario baseCase = result.baseCase();
            LOG.info("BASE CASE SCENARIO: {} ({})", baseCase.currentPhase(), baseCase.type());
            LOG.info("  Overall confidence: {}% ({})", String.format("%.1f", baseCase.overallConfidence()),
                    baseCase.confidenceLevel());
            LOG.info("  Scenario probability: raw={}%, calibrated={}%",
                    String.format("%.1f", baseCase.scenarioProbability() * 100.0),
                    String.format("%.1f", baseCase.calibratedProbability() * 100.0));
            LOG.info("  Factor scores: Fibonacci={}% | Time={}% | Alternation={}% | Channel={}% | Completeness={}%",
                    String.format("%.1f", baseCase.fibonacciScore()), String.format("%.1f", baseCase.timeScore()),
                    String.format("%.1f", baseCase.alternationScore()), String.format("%.1f", baseCase.channelScore()),
                    String.format("%.1f", baseCase.completenessScore()));
            LOG.info("  Primary reason: {}", baseCase.primaryReason());
            LOG.info("  Weakest factor: {}", baseCase.weakestFactor());
            LOG.info("  Direction: {} | Invalidation: {} | Target: {}", baseCase.direction(),
                    baseCase.invalidationPrice(), baseCase.primaryTarget());
            scenarioSet.base().ifPresent(scenario -> logTimeAlternationDiagnostics(numFactory, scenario));
        }

        // 记录其他情景
        List<ElliottWaveAnalysisReport.AlternativeScenario> alternatives = result.alternatives();
        if (!alternatives.isEmpty()) {
            LOG.info("ALTERNATIVE SCENARIOS ({}):", alternatives.size());
            for (int i = 0; i < Math.min(alternatives.size(), 3); i++) {
                ElliottWaveAnalysisReport.AlternativeScenario alt = alternatives.get(i);
                LOG.info("  {}. {} ({}) - {}% confidence | raw={}%, calibrated={}%", i + 1, alt.currentPhase(),
                        alt.type(), String.format("%.1f", alt.confidencePercent()),
                        String.format("%.1f", alt.scenarioProbability() * 100.0),
                        String.format("%.1f", alt.calibratedProbability() * 100.0));
            }
        }
        LOG.info("======================================");
    }

    /**
     * 从类路径中的 JSON 资源文件加载一根 K 线序列。
     * <p>
     * 资源文件应为与 {@link JsonFileBarSeriesDataSource} 兼容的 JSON
     * 格式。加载的序列被复制到一个新的序列中，并赋予描述性的名称，以便于图表展示。
     *
     * @param resource JSON 文件中包含 OHLCV 数据的资源路径
     * @return 加载的 K 线序列，或者如果资源缺失或无法加载，则使用 {@code null}。
     */
    private static BarSeries loadSeries(String resource) {
        return OssifiedElliottWaveSeriesLoader.loadSeries(ElliottWaveIndicatorSuiteDemo.class, resource,
                "BTC-USD_PT1D@Coinbase (daily)", LOG);
    }

    /**
     * 从外部数据源（YahooFinance 或 Coinbase）加载一根 K 线序列。
     * <p>
     * 该方法支持从以下来源加载历史 OHLCV 数据：
     * <ul>
     * <li><b>YahooFinance:</b>通过 Yahoo Finance API 获取股票和 ETF 数据</li>
     * <li><b>Coinbase：通过 Coinbase API 获取</b>加密货币数据</li>
     * </ul>
     * <p>
     * 数据源已配置为启用响应缓存，以提升性能并减少 API 调用次数。
     *
     * @param dataSource  数据来源名称（“YahooFinance”或“Coinbase”，不区分大小写）
     * @param ticker      股票代码（例如，"BTC-USD"、"AAPL"）
     * @param barDuration 每根 K 线的长度（例如，PT1D 表示每日数据，PT4H 表示 4 小时数据，PT5M 表示 5 分钟数据）
     * @param startTime   数据范围的起始时间
     * @param endTime     数据范围的结束时间
     * @return 如果加载的 K 线序列，或者 {@code null}（如果数据源不受支持、请求失败或返回的系列为空），则无法执行。
     */
    static BarSeries loadSeriesFromDataSource(String dataSource, String ticker, Duration barDuration, Instant startTime,
            Instant endTime) {
        try {
            BarSeriesDataSource source;
            if ("YahooFinance".equalsIgnoreCase(dataSource)) {
                source = new YahooFinanceHttpBarSeriesDataSource(true);
            } else if ("Coinbase".equalsIgnoreCase(dataSource)) {
                source = new CoinbaseHttpBarSeriesDataSource(true);
            } else {
                LOG.error("Unsupported data source: {}. Supported sources: YahooFinance, Coinbase", dataSource);
                return null;
            }
            return loadSeriesFromDataSource(source, ticker, barDuration, startTime, endTime);
        } catch (Exception ex) {
            LOG.error("Exception while loading series from {}: {}", dataSource, ex.getMessage(), ex);
            return null;
        }
    }

    static BarSeries loadSeriesFromDataSource(BarSeriesDataSource source, String ticker, Duration barDuration,
            Instant startTime, Instant endTime) {
        Objects.requireNonNull(source, "source");
        String sourceName = source.getSourceName();
        if (sourceName == null || sourceName.isBlank()) {
            sourceName = source.getClass().getSimpleName();
        }
        try {
            BarSeries series = source.loadSeries(ticker, barDuration, startTime, endTime);
            if (series == null) {
                LOG.error("Data source returned null for ticker {} with duration {} from {} to {}", ticker, barDuration,
                        startTime, endTime);
                return null;
            }

            if (series.isEmpty()) {
                LOG.error("Data source returned empty series for ticker {} with duration {} from {} to {}", ticker,
                        barDuration, startTime, endTime);
                return null;
            }

            return series;
        } catch (Exception ex) {
            LOG.error("Exception while loading series from {}: {}", sourceName, ex.getMessage(), ex);
            return null;
        }
    }

    /**
     * 构建图表计划以可视化艾略特波浪分析结果。
     * <p>
     * 图表包括：
     * <ul>
     * <li><b>主图表：</b> 价格 K 线，包含艾略特通道的边界（上、下、中值）以及波浪转折点标签</li>
     * <li><b>摆动计数子图：</b> 原始摆动计数与过滤后的（压缩）摆动计数叠加图</li>
     * <li><b>子图表比率：</b>艾略特比率值，并在 1.0 处添加水平标记</li>
     * <li><b>汇合子图：</b>汇合得分，水平标记位于 2.0 处</li>
     * </ul>
     * <p>
     * 通道的边界使用一种柔和的共享颜色，并带有半透明的线条，而通道的内部则采用与背景相呼应的浅色阴影。
     *
     * @param chartWorkflow           用于构建图表的图表工作流实例
     * @param series                  要绘制的 K 线序列
     * @param channelIndicator        提供通道边界的指标
     * @param waveLabels              提供波浪转折标签的指标（1-5 代表冲力，A-B-C 代表修正）
     * @param swingCountAsNum         原始波段次数的指标（以数字表示）
     * @param filteredSwingCountAsNum 用于过滤后波段次数的指标（以数字形式表示）
     * @param ratioValue              用于艾略特比率值的指标
     * @param confluenceIndicator     用于计算关联分数的指标
     * @param title                   图表标题
     * @return 已配置好的图表计划，准备显示或保存
     */
    private static ChartPlan buildChartPlan(ChartWorkflow chartWorkflow, BarSeries series,
            Indicator<? extends PriceChannel> channelIndicator, BarSeriesLabelIndicator waveLabels,
            Indicator<Num> swingCountAsNum, Indicator<Num> filteredSwingCountAsNum, Indicator<Num> ratioValue,
            Indicator<Num> confluenceIndicator, String title) {
        ChannelBoundaryIndicator channelUpper = new ChannelBoundaryIndicator(channelIndicator,
                PriceChannel.Boundary.UPPER, "Elliott channel upper");
        ChannelBoundaryIndicator channelLower = new ChannelBoundaryIndicator(channelIndicator,
                PriceChannel.Boundary.LOWER, "Elliott channel lower");
        ChannelBoundaryIndicator channelMedian = new ChannelBoundaryIndicator(channelIndicator,
                PriceChannel.Boundary.MEDIAN, "Elliott channel median");
        return chartWorkflow.builder()
                .withTitle(title)
                .withSeries(series)
                .withChannelOverlay(channelUpper, channelMedian, channelLower)
                .withIndicatorOverlay(waveLabels)
                .withLineColor(new Color(0x40FFFF)) // 更亮的青色以提高可见性
                .withLineWidth(2.0f)
                .withOpacity(1.0f) // 完全不透明度以实现最大可见度
                .withLabel("Wave pivots")
                .withSubChart(swingCountAsNum)
                .withIndicatorOverlay(filteredSwingCountAsNum)
                .withLineColor(new Color(0x90CAF9))
                .withOpacity(0.85f)
                .withLabel("Swings (compressed)")
                .withSubChart(ratioValue)
                .withHorizontalMarker(1.0)
                .withLineColor(Color.GRAY)
                .withOpacity(0.3f)
                .withSubChart(confluenceIndicator)
                .withHorizontalMarker(2.0)
                .withLineColor(Color.GRAY)
                .withOpacity(0.3f)
                .toPlan();
    }

    /**
     * 从艾略特走势序列中构建波段转折点标签。
     * <p>
     * 标签是根据场景类型分配的：
     * <ul>
     * <li><b>冲力模式：</b>标签编号为 1、2、3、4、5，分别对应冲力模式的五个波段。</li>
     * <li><b>修正模式：</b>标签分别标记为A、B、C，对应修正模式的三个波段。</li>
     * <li><b>未知的模式：</b> 标签按顺序排列（1、2、3、...）</li>
     * </ul>
     * <p>
     * 标签位置由枢轴类型决定：
     * <ul>
     * <li>高转折点（上升趋势）：标签位于转折点的上方</li>
     * <li>低转折点（下降趋势）：标签位于转折点的下方</li>
     * </ul>
     *
     * @param series   K 线序列（用于创建标签指标）
     * @param scenario 包含用于标记波段序列的艾略特序列
     * @return 用于该场景的波位标签配置的标签指标
     */
    private static BarSeriesLabelIndicator buildWaveLabelsFromScenario(BarSeries series, ElliottScenario scenario) {
        List<ElliottSwing> swings = scenario.swings();
        if (swings.isEmpty()) {
            return new BarSeriesLabelIndicator(series, new ArrayList<>());
        }

        List<BarLabel> labels = new ArrayList<>();
        ScenarioType type = scenario.type();

        addFirstSwingLabel(swings, labels);

        if (type.isImpulse()) {
            addImpulseWaveLabels(swings, labels);
        } else if (type.isCorrective()) {
            addCorrectiveWaveLabels(swings, labels);
        } else {
            addSequentialWaveLabels(swings, labels);
        }

        return new BarSeriesLabelIndicator(series, labels);
    }

    /**
     * 为第一个波动的起始点添加标签（通常没有标签）。
     *
     * @param swings 波段列表
     * @param labels 要附加的标签列表
     */
    private static void addFirstSwingLabel(List<ElliottSwing> swings, List<BarLabel> labels) {
        if (!swings.isEmpty()) {
            ElliottSwing first = swings.get(0);
            labels.add(new BarLabel(first.fromIndex(), first.fromPrice(), "", placementForPivot(!first.isRising())));
        }
    }

    /**
     * 为脉冲波模式添加标签（编号为 1、2、3、4、5）。
     *
     * @param swings 波段列表
     * @param labels 要附加的标签列表
     */
    private static void addImpulseWaveLabels(List<ElliottSwing> swings, List<BarLabel> labels) {
        for (int i = 0; i < swings.size(); i++) {
            ElliottSwing swing = swings.get(i);
            labels.add(new BarLabel(swing.toIndex(), swing.toPrice(), String.valueOf(i + 1),
                    placementForPivot(swing.isRising())));
        }
    }

    /**
     * 为修正波模式添加标签（用A、B、C 表示）。
     *
     * @param swings 波段列表
     * @param labels 要附加的标签列表
     */
    private static void addCorrectiveWaveLabels(List<ElliottSwing> swings, List<BarLabel> labels) {
        for (int i = 0; i < swings.size(); i++) {
            ElliottSwing swing = swings.get(i);
            String label = switch (i) {
            case 0 -> "A";
            case 1 -> "B";
            default -> "C";
            };
            labels.add(new BarLabel(swing.toIndex(), swing.toPrice(), label, placementForPivot(swing.isRising())));
        }
    }

    /**
     * 为未知的模式类型添加标签（按顺序编号 1、2、3 等）
     *
     * @param swings 波段列表
     * @param labels 要附加的标签列表
     */
    private static void addSequentialWaveLabels(List<ElliottSwing> swings, List<BarLabel> labels) {
        for (int i = 0; i < swings.size(); i++) {
            ElliottSwing swing = swings.get(i);
            labels.add(new BarLabel(swing.toIndex(), swing.toPrice(), String.valueOf(i + 1),
                    placementForPivot(swing.isRising())));
        }
    }

    /**
     * 根据枢轴点是处于高位还是低位，确定枢轴点的标签位置。
     *
     * @param isHighPivot 如果枢轴点是高点，则 {@code true}；如果枢轴点是低点，则 {@code false}
     * @return {@link LabelPlacement#ABOVE} 表示高 pivots，{@link LabelPlacement#BELOW}
     *         表示低 pivots
     */
    private static LabelPlacement placementForPivot(boolean isHighPivot) {
        return isHighPivot ? LabelPlacement.ABOVE : LabelPlacement.BELOW;
    }

    private static String buildScenarioTitle(ElliottDegree degree, BarSeries series, String trendLabel,
            String scenarioLabel, ElliottScenario scenario) {
        return String.format("Elliott Wave (%s) - %s - %s - %s: %s (%s) - %.1f%% confidence", degree, series.getName(),
                trendLabel, scenarioLabel, scenario.currentPhase(), scenario.type(),
                scenario.confidence().asPercentage());
    }

    private static String buildScenarioWindowTitle(ElliottDegree degree, String trendLabel, String scenarioLabel,
            ElliottScenario scenario, String seriesName) {
        return String.format("%s - %s - %s: %s (%s) - %.1f%% - %s", degree, trendLabel, scenarioLabel,
                scenario.currentPhase(), scenario.type(), scenario.confidence().asPercentage(), seriesName);
    }

    private static String formatTrendBiasLabel(ElliottTrendBias trendBias) {
        return formatTrendBiasLabel(trendBias, null);
    }

    private static String formatTrendBiasLabel(ElliottTrendBias trendBias,
            ElliottWaveAnalysisReport.OutlookGate outlookGate) {
        if (trendBias == null || trendBias.isUnknown()) {
            return appendLowConvictionSuffix("TREND: UNKNOWN", outlookGate);
        }
        if (trendBias.isNeutral()) {
            return appendLowConvictionSuffix("TREND: NEUTRAL", outlookGate);
        }
        double strength = trendBias.strength();
        if (Double.isNaN(strength)) {
            return appendLowConvictionSuffix("TREND: " + trendBias.direction(), outlookGate);
        }
        return appendLowConvictionSuffix(String.format("TREND: %s (%.0f%%)", trendBias.direction(), strength * 100.0),
                outlookGate);
    }

    private static String appendLowConvictionSuffix(String label, ElliottWaveAnalysisReport.OutlookGate outlookGate) {
        if (outlookGate != null && !outlookGate.eligible()) {
            return label + " [LOW-CONVICTION]";
        }
        return label;
    }

    private static void logTrendBias(ElliottTrendBias trendBias) {
        if (trendBias == null) {
            LOG.info("Trend bias: UNKNOWN");
            return;
        }
        String score = Double.isNaN(trendBias.score()) ? "n/a" : String.format("%.3f", trendBias.score());
        String strength = Double.isNaN(trendBias.strength()) ? "n/a"
                : String.format("%.1f%%", trendBias.strength() * 100.0);
        LOG.info("Trend bias: {} | score={} | strength={} | consensus={} | directionalScenarios={}/{}",
                trendBias.direction(), score, strength, trendBias.consensus(), trendBias.knownDirectionCount(),
                trendBias.totalScenarios());
    }

    private static void logTimeAlternationDiagnostics(NumFactory numFactory, ElliottScenario scenario) {
        if (numFactory == null || scenario == null) {
            return;
        }
        ElliottConfidenceScorer scorer = new ElliottConfidenceScorer(numFactory);
        ElliottConfidenceScorer.AlternationDiagnostics diagnostics = scorer.alternationDiagnostics(scenario.swings(),
                scenario.currentPhase());
        String ratio = Double.isNaN(diagnostics.durationRatio()) ? "n/a"
                : String.format("%.2f", diagnostics.durationRatio());
        LOG.info("  Time alternation: barsW2={} | barsW4={} | ratio={} | depthDiff={} | timeDiff={} | score={}",
                diagnostics.barsWave2(), diagnostics.barsWave4(), ratio,
                String.format("%.2f", diagnostics.depthDifference()),
                String.format("%.2f", diagnostics.timeDifference()), String.format("%.2f", diagnostics.score()));
    }

    /**
     * 从艾略特比率指标中提取数值比例值的指标。
     * <p>
     * {@link ElliottRatioIndicator} 返回包含比率值和类型的 {@link ElliottRatio}
     * 记录。这个封装器仅提取数值部分用于图表绘制。
     */
    private static final class RatioValueIndicator extends CachedIndicator<Num> {

        private final ElliottRatioIndicator ratioIndicator;
        private final String label;

        /**
         * 创建比率值指标。
         *
         * @param series         K 线序列
         * @param ratioIndicator 用于提取数据的艾略特比率指标
         * @param label          此指标的显示标签
         */
        private RatioValueIndicator(BarSeries series, ElliottRatioIndicator ratioIndicator, String label) {
            super(series);
            this.ratioIndicator = Objects.requireNonNull(ratioIndicator, "ratioIndicator");
            this.label = Objects.requireNonNull(label, "label");
        }

        @Override
        protected Num calculate(int index) {
            ElliottRatio ratio = ratioIndicator.getValue(index);
            if (ratio == null) {
                return getBarSeries().numFactory().numOf(Double.NaN);
            }
            return ratio.value();
        }

        @Override
        public int getCountOfUnstableBars() {
            return ratioIndicator.getCountOfUnstableBars();
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * 将整数指标转换为数字指标的指标。
     * <p>
     * 这个封装允许在需要数字指标的图表环境中使用基于整数的指标（如 {@link ElliottWaveCountIndicator}）。
     */
    private static final class IntegerAsNumIndicator extends CachedIndicator<Num> {

        private final Indicator<Integer> delegate;
        private final String label;

        /**
         * 创建一个整数到数字指标的封装器。
         *
         * @param series   K 线序列
         * @param delegate 用于包裹的整数指标
         * @param label    此指标的显示标签
         */
        private IntegerAsNumIndicator(BarSeries series, Indicator<Integer> delegate, String label) {
            super(series);
            this.delegate = Objects.requireNonNull(delegate, "delegate");
            this.label = Objects.requireNonNull(label, "label");
        }

        @Override
        protected Num calculate(int index) {
            Integer value = delegate.getValue(index);
            return value == null ? getBarSeries().numFactory().numOf(Double.NaN)
                    : getBarSeries().numFactory().numOf(value);
        }

        @Override
        public int getCountOfUnstableBars() {
            return delegate.getCountOfUnstableBars();
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * 用于艾略特波浪分析结果的容器。
     * <p>
     * 此类保存了在艾略特波浪分析过程中产生的不可变报告/图表所有权状态。可变的指标协作组件则作为包级局部产物，用于测试/报告构建支持，而不是成为公共结果合同的一部分。
     */
    public static final class AnalysisResult {
        private final String seriesName;
        private final ElliottDegree degree;
        private final int endIndex;
        private final ElliottSwingMetadata swingMetadata;
        private final ElliottScenarioSet scenarioSet;
        private final Indicator<Num> ratioValue;
        private final Indicator<Num> swingCountAsNum;
        private final Indicator<Num> filteredSwingCountAsNum;
        private final Optional<ChartPlan> baseCaseChartPlan;
        private final List<ChartPlan> alternativeChartPlans;
        private final ElliottWaveAnalysisReport structuredResult;
        private final AnalysisArtifacts artifacts;

        AnalysisResult(String seriesName, ElliottDegree degree, int endIndex, ElliottPhaseIndicator phaseIndicator,
                ElliottInvalidationIndicator invalidationIndicator, ElliottChannelIndicator channelIndicator,
                ElliottRatioIndicator ratioIndicator, ElliottConfluenceIndicator confluenceIndicator,
                ElliottWaveCountIndicator swingCount, ElliottWaveCountIndicator filteredSwingCount,
                ElliottScenarioIndicator scenarioIndicator, ElliottSwingMetadata swingMetadata,
                ElliottScenarioSet scenarioSet, Indicator<Num> ratioValue, Indicator<Num> swingCountAsNum,
                Indicator<Num> filteredSwingCountAsNum, Optional<ChartPlan> baseCaseChartPlan,
                List<ChartPlan> alternativeChartPlans, ElliottWaveAnalysisReport structuredResult) {
            this.seriesName = Objects.requireNonNull(seriesName, "seriesName");
            this.degree = Objects.requireNonNull(degree, "degree");
            this.endIndex = endIndex;
            this.swingMetadata = Objects.requireNonNull(swingMetadata, "swingMetadata");
            this.scenarioSet = Objects.requireNonNull(scenarioSet, "scenarioSet");
            this.ratioValue = Objects.requireNonNull(ratioValue, "ratioValue");
            this.swingCountAsNum = Objects.requireNonNull(swingCountAsNum, "swingCountAsNum");
            this.filteredSwingCountAsNum = Objects.requireNonNull(filteredSwingCountAsNum, "filteredSwingCountAsNum");
            this.baseCaseChartPlan = Objects.requireNonNull(baseCaseChartPlan, "baseCaseChartPlan");
            this.alternativeChartPlans = alternativeChartPlans == null ? List.of() : List.copyOf(alternativeChartPlans);
            this.structuredResult = Objects.requireNonNull(structuredResult, "structuredResult");
            this.artifacts = new AnalysisArtifacts(phaseIndicator, invalidationIndicator, channelIndicator,
                    ratioIndicator, confluenceIndicator, swingCount, filteredSwingCount, scenarioIndicator);
        }

        public String seriesName() {
            return seriesName;
        }

        public ElliottDegree degree() {
            return degree;
        }

        public int endIndex() {
            return endIndex;
        }

        public ElliottSwingMetadata swingMetadata() {
            return swingMetadata;
        }

        public ElliottScenarioSet scenarioSet() {
            return scenarioSet;
        }

        public Indicator<Num> ratioValue() {
            return ratioValue;
        }

        public Indicator<Num> swingCountAsNum() {
            return swingCountAsNum;
        }

        public Indicator<Num> filteredSwingCountAsNum() {
            return filteredSwingCountAsNum;
        }

        public Optional<ChartPlan> baseCaseChartPlan() {
            return baseCaseChartPlan;
        }

        public List<ChartPlan> alternativeChartPlans() {
            return List.copyOf(alternativeChartPlans);
        }

        public ElliottWaveAnalysisReport structuredResult() {
            return structuredResult;
        }

        ElliottPhaseIndicator phaseIndicator() {
            return artifacts.phaseIndicator();
        }

        ElliottInvalidationIndicator invalidationIndicator() {
            return artifacts.invalidationIndicator();
        }

        ElliottChannelIndicator channelIndicator() {
            return artifacts.channelIndicator();
        }

        ElliottRatioIndicator ratioIndicator() {
            return artifacts.ratioIndicator();
        }

        ElliottConfluenceIndicator confluenceIndicator() {
            return artifacts.confluenceIndicator();
        }

        ElliottWaveCountIndicator swingCount() {
            return artifacts.swingCount();
        }

        ElliottWaveCountIndicator filteredSwingCount() {
            return artifacts.filteredSwingCount();
        }

        ElliottScenarioIndicator scenarioIndicator() {
            return artifacts.scenarioIndicator();
        }
    }

    private record AnalysisArtifacts(ElliottPhaseIndicator phaseIndicator,
            ElliottInvalidationIndicator invalidationIndicator, ElliottChannelIndicator channelIndicator,
            ElliottRatioIndicator ratioIndicator, ElliottConfluenceIndicator confluenceIndicator,
            ElliottWaveCountIndicator swingCount, ElliottWaveCountIndicator filteredSwingCount,
            ElliottScenarioIndicator scenarioIndicator) {
        private AnalysisArtifacts {
            Objects.requireNonNull(phaseIndicator, "phaseIndicator");
            Objects.requireNonNull(invalidationIndicator, "invalidationIndicator");
            Objects.requireNonNull(channelIndicator, "channelIndicator");
            Objects.requireNonNull(ratioIndicator, "ratioIndicator");
            Objects.requireNonNull(confluenceIndicator, "confluenceIndicator");
            Objects.requireNonNull(swingCount, "swingCount");
            Objects.requireNonNull(filteredSwingCount, "filteredSwingCount");
            Objects.requireNonNull(scenarioIndicator, "scenarioIndicator");
        }
    }

}
