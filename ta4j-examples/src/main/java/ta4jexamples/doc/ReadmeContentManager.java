/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.doc;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jfree.chart.JFreeChart;
import org.ta4j.core.*;
import org.ta4j.core.backtest.BarSeriesManager;
import org.ta4j.core.criteria.drawdown.MaximumDrawdownCriterion;
import org.ta4j.core.criteria.pnl.NetProfitLossCriterion;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.MACDIndicator;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.rules.*;
import org.ta4j.core.serialization.ComponentSerialization;
import org.ta4j.core.serialization.RuleSerialization;
import ta4jexamples.charting.workflow.ChartWorkflow;
import ta4jexamples.datasources.BitStampCsvTradesFileBarSeriesDataSource;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 实用类，用于管理包含图表图像、代码片段和文档的 README 内容。
 *
 * <p>
 * 这个类作为 README 内容的唯一来源。它生成图表图像，使用特殊的注释标记从源代码中提取代码片段，并将 README 与最新的代码示例进行同步。
 * <p>
 * <strong>工作原理：</strong>
 * <ul>
 * <li>代码片段在图表生成方法中用 {@code // START_SNIPPET: snippet-id} 和
 * {@code // END_SNIPPET: snippet-id} 注释进行标记</li>
 * <li>README.md 文件中包含相应的 HTML 注释标记： {@code <!-- START_SNIPPET: snippet-id -->}
 * 和 {@code <!-- END_SNIPPET: snippet-id -->}</li>
 * <li>通过参数“update-readme”运行，可以自动提取片段并更新 README 文件：
 * {@code mvn -pl ta4j-examples exec:java -Dexec.mainClass=ta4jexamples.doc.ReadmeContentManager -Dexec.args=update-readme}</li>
 * </ul>
 * <p>
 * <strong>使用：</strong>
 * <ul>
 * <li>生成图表并更新 README 文件（默认设置）：
 * {@code mvn -pl ta4j-examples exec:java -Dexec.mainClass=ta4jexamples.doc.ReadmeContentManager}</li>
 * <li>仅更新 README 片段：
 * {@code mvn -pl ta4j-examples exec:java -Dexec.mainClass=ta4jexamples.doc.ReadmeContentManager -Dexec.args=update-readme}</li>
 * <li>仅显示片段：
 * {@code mvn -pl ta4j-examples exec:java -Dexec.mainClass=ta4jexamples.doc.ReadmeContentManager -Dexec.args=snippets}</li>
 * </ul>
 */
public class ReadmeContentManager {

    private static final Logger LOG = LogManager.getLogger(ReadmeContentManager.class);

    /**
     * 生成与 README 快速入门示例相匹配的 EMA 交叉图表。
     *
     * @param outputDir 保存图表图像的目录（例如："docs/charts" 或 "."）。
     * @return 保存的图表图像的路径，如果保存失败则为空
     */
    public static Optional<Path> generateEmaCrossoverChart(String outputDir) {
        LOG.info("Generating EMA Crossover chart for README...");

        // 历史价格数据
        BarSeries fullSeries = BitStampCsvTradesFileBarSeriesDataSource.loadBitstampSeries();
        LOG.info("Loaded {} bars from Bitstamp series", fullSeries.getBarCount());

        // 使用较小的子集以呈现更清晰的图表（最后约 150 根 K 线）
        int totalBars = fullSeries.getBarCount();
        int startIndex = Math.max(0, totalBars - 150);
        BarSeries series = fullSeries.getSubSeries(startIndex, totalBars);
        LOG.info("Using subset: {} bars (indices {} to {})", series.getBarCount(), startIndex, totalBars - 1);

        // 创建指标：从收盘价计算移动平均线。
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        EMAIndicator fastEma = new EMAIndicator(close, 12); // 12 周期 EMA
        EMAIndicator slowEma = new EMAIndicator(close, 26); // 26 周期 EMA

        // 定义开仓规则：当快速 EMA 超过慢速 EMA 时买入（金叉）
        Rule entry = new CrossedUpIndicatorRule(fastEma, slowEma);

        // 定义平仓规则：当价格上涨 3%或下跌 1.5%时卖出
        Rule exit = new StopGainRule(close, 3.0) // 获利点为+3%
                .or(new StopLossRule(close, 1.5)); // 或在 -1.5% 时止损

        // 将规则组合成策略
        Strategy strategy = new BaseStrategy("EMA Crossover", entry, exit);

        // 在历史数据上运行策略
        BarSeriesManager manager = new BarSeriesManager(series);
        TradingRecord record = manager.run(strategy);

        LOG.info("Strategy executed: {} positions", record.getPositionCount());

        // START_SNIPPET：EMA 交叉点
        // 生成简化的图表——仅显示价格、指标和信号（无子图表）
        ChartWorkflow chartWorkflow = new ChartWorkflow();
        JFreeChart chart = chartWorkflow.builder()
                .withTitle("EMA Crossover Strategy")
                .withSeries(series) // 价格条块（K 线图）
                .withIndicatorOverlay(fastEma) // 在价格图表上叠加指标。
                .withIndicatorOverlay(slowEma)
                .withTradingRecordOverlay(record) // 用箭头标记进出点
                .toChart();
        chartWorkflow.saveChartImage(chart, series, "ema-crossover-strategy", "output/charts"); // 保存为图片
        // END_SNIPPET：EMA 交叉点

        // 在交互式窗口中显示图表（仅限非无头环境）
        if (!GraphicsEnvironment.isHeadless()) {
            chartWorkflow.displayChart(chart);
        }

        // 保存图表图像
        Optional<Path> savedPath = chartWorkflow.saveChartImage(chart, series, "ema-crossover-readme", outputDir);

        if (savedPath.isPresent()) {
            Path relativePath = getRelativePath(savedPath.get());
            LOG.info("Chart saved to: {}", relativePath);
        } else {
            LOG.warn("Failed to save ema-crossover-readme.jpg chart image");
        }

        return savedPath;
    }

    /**
     * 生成一个带有 RSI 指标的 RSI 策略图表，该指标被放在一个子图表中。 演示如何使用子图表显示不同尺度的指标。
     *
     * @param outputDir 保存图表图像的目录
     * @return 保存的图表图像的路径，如果保存失败则为空
     */
    public static Optional<Path> generateRsiStrategyChart(String outputDir) {
        LOG.info("Generating RSI Strategy chart with subchart for README...");

        // 历史价格数据
        BarSeries fullSeries = BitStampCsvTradesFileBarSeriesDataSource.loadBitstampSeries();
        LOG.info("Loaded {} bars from Bitstamp series", fullSeries.getBarCount());

        // 使用较小的子集以呈现更清晰的图表（最后约 150 根 K 线）
        int totalBars = fullSeries.getBarCount();
        int startIndex = Math.max(0, totalBars - 150);
        BarSeries series = fullSeries.getSubSeries(startIndex, totalBars);
        LOG.info("Using subset: {} bars (indices {} to {})", series.getBarCount(), startIndex, totalBars - 1);

        // START_SNIPPET: RSI 策略
        // 创建指标
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        RSIIndicator rsi = new RSIIndicator(close, 14);

        // RSI 策略：当 RSI 跌至 30 以下时买入（超卖），当 RSI 涨至 70 以上时卖出（超买）。
        Rule entry = new CrossedDownIndicatorRule(rsi, 30);
        Rule exit = new CrossedUpIndicatorRule(rsi, 70);
        Strategy strategy = new BaseStrategy("RSI Strategy", entry, exit);
        TradingRecord record = new BarSeriesManager(series).run(strategy);

        ChartWorkflow chartWorkflow = new ChartWorkflow();
        JFreeChart chart = chartWorkflow.builder()
                .withTitle("RSI Strategy with Subchart")
                .withSeries(series) // 价格条块（K 线图）
                .withTradingRecordOverlay(record) // 标记进入/平仓点
                .withSubChart(rsi) // 单独的子图表面板中显示 RSI 指标。
                .toChart();
        // END_SNIPPET: RSI 策略

        // 保存图表图像
        Optional<Path> savedPath = chartWorkflow.saveChartImage(chart, series, "rsi-strategy-readme", outputDir);

        if (savedPath.isPresent()) {
            Path relativePath = getRelativePath(savedPath.get());
            LOG.info("Chart saved to: {}", relativePath);
        } else {
            LOG.warn("Failed to save rsi-strategy-readme.jpg chart image");
        }

        return savedPath;
    }

    /**
     * 生成一个策略图表，其中包含绩效指标的子图表。能够展示随时间变化的绩效分析指标。
     *
     * @param outputDir 保存图表图像的目录
     * @return 保存的图表图像的路径，如果保存失败则为空
     */
    public static Optional<Path> generateStrategyPerformanceChart(String outputDir) {
        LOG.info("Generating Strategy Performance chart with metrics subchart for README...");

        // 历史价格数据
        BarSeries fullSeries = BitStampCsvTradesFileBarSeriesDataSource.loadBitstampSeries();
        LOG.info("Loaded {} bars from Bitstamp series", fullSeries.getBarCount());

        // 使用较小的子集以呈现更清晰的图表（最后约 150 根 K 线）
        int totalBars = fullSeries.getBarCount();
        int startIndex = Math.max(0, totalBars - 150);
        BarSeries series = fullSeries.getSubSeries(startIndex, totalBars);
        LOG.info("Using subset: {} bars (indices {} to {})", series.getBarCount(), startIndex, totalBars - 1);

        // START_SNIPPET: 策略表现
        // 创建多个移动平均线指标
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        SMAIndicator sma20 = new SMAIndicator(close, 20);
        EMAIndicator ema12 = new EMAIndicator(close, 12);

        // 策略：当 EMA 超过 SMA 时买入，当 EMA 低于 SMA 时卖出。
        Rule entry = new CrossedUpIndicatorRule(ema12, sma20);
        Rule exit = new CrossedDownIndicatorRule(ema12, sma20);
        Strategy strategy = new BaseStrategy("EMA/SMA Crossover", entry, exit);
        TradingRecord record = new BarSeriesManager(series).run(strategy);

        ChartWorkflow chartWorkflow = new ChartWorkflow();
        JFreeChart chart = chartWorkflow.builder()
                .withTitle("Strategy Performance Analysis")
                .withSeries(series) // 价格条块（K 线图）
                .withIndicatorOverlay(sma20) // 价格图表上的叠加 SMA
                .withIndicatorOverlay(ema12) // 价格图表上的叠加 EMA
                .withTradingRecordOverlay(record) // 标记进入/平仓点
                .withSubChart(new MaximumDrawdownCriterion(), record) // 子图表中的性能指标
                .toChart();
        // END_SNIPPET: 策略表现

        // 保存图表图像
        Optional<Path> savedPath = chartWorkflow.saveChartImage(chart, series, "strategy-performance-readme",
                outputDir);

        if (savedPath.isPresent()) {
            Path relativePath = getRelativePath(savedPath.get());
            LOG.info("Chart saved to: {}", relativePath);
        } else {
            LOG.warn("Failed to save strategy-performance-readme.jpg chart image");
        }

        return savedPath;
    }

    /**
     * 生成一个高级的多指标策略图表，包含多个子图表。 具备完整的图表功能，并支持多个分析层次。
     *
     * @param outputDir 保存图表图像的目录
     * @return 保存的图表图像的路径，如果保存失败则为空
     */
    public static Optional<Path> generateAdvancedStrategyChart(String outputDir) {
        LOG.info("Generating Advanced Multi-Indicator Strategy chart for README...");

        // 历史价格数据
        BarSeries fullSeries = BitStampCsvTradesFileBarSeriesDataSource.loadBitstampSeries();
        LOG.info("Loaded {} bars from Bitstamp series", fullSeries.getBarCount());

        // 使用较小的子集以呈现更清晰的图表（最后约 150 根 K 线）
        int totalBars = fullSeries.getBarCount();
        int startIndex = Math.max(0, totalBars - 150);
        BarSeries series = fullSeries.getSubSeries(startIndex, totalBars);
        LOG.info("Using subset: {} bars (indices {} to {})", series.getBarCount(), startIndex, totalBars - 1);

        // START_SNIPPET: 高级策略
        // 创建指标
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        SMAIndicator sma50 = new SMAIndicator(close, 50);
        EMAIndicator ema12 = new EMAIndicator(close, 12);
        MACDIndicator macd = new MACDIndicator(close, 12, 26);
        RSIIndicator rsi = new RSIIndicator(close, 14);

        // 策略：当 EMA 超过 SMA 且 RSI 大于 50 时买入，当 EMA 再次超过 SMA 时卖出。
        // 低于 SMA
        Rule entry = new CrossedUpIndicatorRule(ema12, sma50).and(new OverIndicatorRule(rsi, 50));
        Rule exit = new CrossedDownIndicatorRule(ema12, sma50);
        Strategy strategy = new BaseStrategy("Advanced Multi-Indicator Strategy", entry, exit);
        TradingRecord record = new BarSeriesManager(series).run(strategy);

        ChartWorkflow chartWorkflow = new ChartWorkflow();
        JFreeChart chart = chartWorkflow.builder()
                .withTitle("Advanced Multi-Indicator Strategy")
                .withSeries(series) // 价格条块（K 线图）
                .withIndicatorOverlay(sma50) // 价格图表上的叠加 SMA
                .withIndicatorOverlay(ema12) // 价格图表上的叠加 EMA
                .withTradingRecordOverlay(record) // 标记进入/平仓点
                .withSubChart(macd) // 子图表中的 MACD 指标
                .withSubChart(rsi) // 子图表中的 RSI 指标
                .withSubChart(new NetProfitLossCriterion(), record) // 净利润/亏损绩效指标
                .toChart();
        // END_SNIPPET: 高级策略

        // 保存图表图像
        Optional<Path> savedPath = chartWorkflow.saveChartImage(chart, series, "advanced-strategy-readme", outputDir);

        if (savedPath.isPresent()) {
            Path relativePath = getRelativePath(savedPath.get());
            LOG.info("Chart saved to: {}", relativePath);
        } else {
            LOG.warn("Failed to save advanced-strategy-readme.jpg chart image");
        }

        return savedPath;
    }

    /**
     * 通过搜索 README.md 文件来查找项目根目录。从当前工作目录开始，遍历目录树。
     *
     * @return 项目根路径，或当前目录（如果未找到）
     */
    private static Path findProjectRoot() {
        Path current = Paths.get("").toAbsolutePath().normalize();
        Path root = current.getRoot();

        // 浏览目录树以查找 README.md 文件
        while (current != null && !current.equals(root)) {
            Path readmePath = current.resolve("README.md");
            if (Files.exists(readmePath)) {
                return current;
            }
            current = current.getParent();
        }

        // 如果找不到，则返回当前工作目录作为替代方案
        return Paths.get("").toAbsolutePath().normalize();
    }

    /**
     * 将绝对路径转换为从项目根目录开始的相对路径。
     *
     * @param absolutePath 需要转换的绝对路径
     * @return 相对路径，或者如果转换失败则使用原始路径
     */
    private static Path getRelativePath(Path absolutePath) {
        try {
            Path projectRoot = findProjectRoot();
            Path normalized = absolutePath.normalize();
            if (normalized.startsWith(projectRoot)) {
                return projectRoot.relativize(normalized);
            }
            return normalized;
        } catch (Exception e) {
            LOG.warn("Failed to convert path to relative: {}", e.getMessage());
            return absolutePath;
        }
    }

    /**
     * 为 README 生成序列化示例。该方法演示了将指标、规则和策略序列化为 JSON 格式。这些示例是通过代码片段标记提取的，以便包含在 README 中。
     *
     * @param series 用于示例的 K 线序列
     */
    @SuppressWarnings("unused")
    public static void generateSerializationExamples(BarSeries series) {
        // START_SNIPPET: 序列化-指标
        // 将指标（RSI）序列化为 JSON 格式
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        RSIIndicator rsi = new RSIIndicator(close, 14);
        String rsiJson = rsi.toJson();
        LOG.info("Output: {}", rsiJson);
        // 输出：
        // {"type":"RSIIndicator","parameters":{"barCount":14},"components":[{"type":"ClosePriceIndicator"}]}
        // END_SNIPPET: 序列化-指标

        // START_SNIPPET: 序列化规则
        // 将规则（AndRule）序列化为 JSON 格式
        Rule rule1 = new OverIndicatorRule(rsi, 50);
        Rule rule2 = new UnderIndicatorRule(rsi, 80);
        Rule andRule = new AndRule(rule1, rule2);
        String ruleJson = ComponentSerialization.toJson(RuleSerialization.describe(andRule));
        LOG.info("Output: {}", ruleJson);
        // 输出：
        // {"type":"AndRule","label":"AndRule","components":[{"type":"OverIndicatorRule","label":"OverIndicatorRule","components":[{"type":"RSIIndicator","parameters":{"barCount":14},"components":[{"type":"ClosePriceIndicator"}]}],"parameters":{"threshold":50.0}},{"type":"UnderIndicatorRule","label":"UnderIndicatorRule","components":[{"type":"RSIIndicator","parameters":{"barCount":14},"components":[{"type":"ClosePriceIndicator"}]}],"parameters":{"threshold":80.0}}]}
        // END_SNIPPET: 序列化规则

        // START_SNIPPET: 序列化策略
        // 将策略（EMA 交叉点）序列化为 JSON 格式
        EMAIndicator fastEma = new EMAIndicator(close, 12);
        EMAIndicator slowEma = new EMAIndicator(close, 26);
        Rule entry = new CrossedUpIndicatorRule(fastEma, slowEma);
        Rule exit = new CrossedDownIndicatorRule(fastEma, slowEma);
        Strategy strategy = new BaseStrategy("EMA Crossover", entry, exit);
        String strategyJson = strategy.toJson();
        LOG.info("Output: {}", strategyJson);
        // {"type":"BaseStrategy","label":"EMA
        // Crossover","parameters":{"unstableBars":0},"rules":[{"type":"CrossedUpIndicatorRule","label":"开仓","components":[{"type":"EMAIndicator","parameters":{"barCount":12},"components":[{"type":"ClosePriceIndicator"}]},{"type":"EMAIndicator","parameters":{"barCount":26},"components":[{"type":"ClosePriceIndicator"}]}]},{"type":"CrossedDownIndicatorRule","label":"平仓","components":[{"type":"EMAIndicator","parameters":{"barCount":12},"components":[{"type":"ClosePriceIndicator"}]},{"type":"EMAIndicator","parameters":{"barCount":26},"components":[{"type":"ClosePriceIndicator"}]}]}]}
        // END_SNIPPET: 序列化策略
    }

    /**
     * 从源文件中提取 START_SNIPPET 和 END_SNIPPET 标记之间的代码。
     *
     * @param sourceFile 需要读取的 Java 源文件
     * @param snippetId  片段标识符（例如，“ema-crossover”）
     * @return 如果未找到提取的代码片段，则将其置为空。
     */
    public static Optional<String> extractCodeSnippet(Path sourceFile, String snippetId) {
        try {
            String content = Files.readString(sourceFile, StandardCharsets.UTF_8);
            String startMarker = "// START_SNIPPET: " + snippetId;
            String endMarker = "// END_SNIPPET: " + snippetId;

            int startIndex = content.indexOf(startMarker);
            if (startIndex == -1) {
                LOG.warn("Start marker not found for snippet: {}", snippetId);
                return Optional.empty();
            }

            int endIndex = content.indexOf(endMarker, startIndex);
            if (endIndex == -1) {
                LOG.warn("End marker not found for snippet: {}", snippetId);
                return Optional.empty();
            }

            // 提取标记之间的代码（不包括标记本身）。
            int newlineIndex = content.indexOf('\n', startIndex);
            if (newlineIndex == -1) {
                LOG.warn("No newline found after start marker for snippet: {}", snippetId);
                return Optional.empty();
            }
            int codeStart = newlineIndex + 1;
            // 不要在这里进行修剪——我们需要保留原始的缩进结构。处理完成后，我们只会修剪整个代码片段末尾的空白字符。
            String snippet = content.substring(codeStart, endIndex);

            // 去除首行缩进（找到最小缩进并删除）策略：在缩进大于 0 的行中，找出最小缩进。
            // 但如果所有行的缩进都为 0，则使用 0。这适用于第一种情况，即第一行（例如，注释行）没有缩进，但后续行有缩进的情况。
            String[] lines = snippet.split("\n");
            int minIndent = Integer.MAX_VALUE;
            int minIndentIncludingZero = Integer.MAX_VALUE;
            boolean hasIndentedLines = false;

            for (String line : lines) {
                if (!line.trim().isEmpty()) {
                    int indent = 0;
                    for (char c : line.toCharArray()) {
                        if (c == ' ') {
                            indent++;
                        } else {
                            break;
                        }
                    }
                    minIndentIncludingZero = Math.min(minIndentIncludingZero, indent);
                    if (indent > 0) {
                        minIndent = Math.min(minIndent, indent);
                        hasIndentedLines = true;
                    }
                }
            }

            // 如果存在缩进较深的行，请使用最小缩进；如果没有缩进，则使用 0
            int indentToRemove = hasIndentedLines ? minIndent
                    : (minIndentIncludingZero == Integer.MAX_VALUE ? 0 : minIndentIncludingZero);

            // 取消所有行的最小缩进
            StringBuilder result = new StringBuilder();
            for (String line : lines) {
                if (line.trim().isEmpty()) {
                    result.append("\n");
                } else {
                    // 确保我们不会超出行长度限制
                    int indentToRemoveForLine = Math.min(indentToRemove, line.length());
                    result.append(line.substring(indentToRemoveForLine)).append("\n");
                }
            }

            // 仅修剪末尾的空白或换行符，保留开头的格式。
            String resultStr = result.toString();
            // 删除末尾的换行符和空白字符
            while (resultStr.endsWith("\n") || resultStr.endsWith(" ") || resultStr.endsWith("\r")) {
                resultStr = resultStr.substring(0, resultStr.length() - 1);
            }
            return Optional.of(resultStr);
        } catch (IOException e) {
            LOG.error("Error reading source file: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * 通过替换 HTML 注释标记之间的代码片段，更新 README 文件。
     *
     * @param readmePath 通往 README.md 文件的路径
     * @param sourceFile ReadmeContentManager.java 文件的路径
     * @return 如果更新成功，则设置为 true
     */
    public static boolean updateReadmeSnippets(Path readmePath, Path sourceFile) {
        try {
            String readmeContent = Files.readString(readmePath, StandardCharsets.UTF_8);
            String lineSeparator = detectPreferredLineSeparator(readmeContent);
            String[] snippetIds = { "ema-crossover", "rsi-strategy", "strategy-performance", "advanced-strategy",
                    "serialize-indicator", "serialize-rule", "serialize-strategy" };

            boolean updated = false;
            for (String snippetId : snippetIds) {
                Optional<String> snippet = extractCodeSnippet(sourceFile, snippetId);
                if (snippet.isEmpty()) {
                    LOG.warn("Could not extract snippet: {}", snippetId);
                    continue;
                }

                String startMarker = "<!-- START_SNIPPET: " + snippetId + " -->";
                String endMarker = "<!-- END_SNIPPET: " + snippetId + " -->";

                // 在标记之间找到代码块
                Pattern pattern = Pattern.compile(Pattern.quote(startMarker) + ".*?" + Pattern.quote(endMarker),
                        Pattern.DOTALL);

                String normalizedSnippet = normalizeLineSeparators(snippet.get(), lineSeparator);
                String replacement = startMarker + lineSeparator + "```java" + lineSeparator + normalizedSnippet
                        + lineSeparator + "```" + lineSeparator + endMarker;
                String before = readmeContent;
                readmeContent = pattern.matcher(readmeContent).replaceAll(Matcher.quoteReplacement(replacement));

                if (!readmeContent.equals(before)) {
                    updated = true;
                    LOG.info("Updated snippet in README: {}", snippetId);
                } else {
                    LOG.warn("Snippet markers not found in README for: {}", snippetId);
                }
            }

            if (updated) {
                Files.writeString(readmePath, readmeContent, StandardCharsets.UTF_8);
                LOG.info("README updated successfully");
                return true;
            } else {
                LOG.warn("No updates made to README");
                return false;
            }
        } catch (IOException e) {
            LOG.error("Error updating README: {}", e.getMessage());
            return false;
        }
    }

    private static String detectPreferredLineSeparator(String content) {
        int crlfCount = 0;
        int lfCount = 0;

        for (int i = 0; i < content.length(); i++) {
            if (content.charAt(i) == '\n') {
                if (i > 0 && content.charAt(i - 1) == '\r') {
                    crlfCount++;
                } else {
                    lfCount++;
                }
            }
        }

        if (crlfCount >= lfCount && crlfCount > 0) {
            return "\r\n";
        }
        if (lfCount > 0) {
            return "\n";
        }
        return System.lineSeparator();
    }

    private static String normalizeLineSeparators(String content, String lineSeparator) {
        String normalized = content.replace("\r\n", "\n").replace("\r", "\n");
        if ("\n".equals(lineSeparator)) {
            return normalized;
        }
        return normalized.replace("\n", lineSeparator);
    }

    /**
     * 主要方法用于生成所有 README 图表，并自动更新 README 代码片段。
     *
     * <p>
     * 默认情况下，该方法会生成所有图表图像，并自动在 README 文件中更新从图表生成方法中提取的代码片段，以保持同步。
     * </p>
     *
     * @param args 可选参数：- "update-readme": 仅更新 README.md 文件中的代码片段（不生成图表）-
     *             "snippets": 仅将所有代码片段打印到日志中（不生成图表）-
     *             其他参数：图表的输出目录（默认值为"ta4j-examples/docs/img"）
     */
    public static void main(String[] args) {
        if (args.length > 0 && "update-readme".equals(args[0])) {
            LOG.info("=== Updating README with code snippets ===");
            Path projectRoot = findProjectRoot();
            Path sourceFile = projectRoot
                    .resolve("ta4j-examples/src/main/java/ta4jexamples/doc/ReadmeContentManager.java")
                    .normalize();
            Path readmePath = projectRoot.resolve("README.md").normalize();

            if (!Files.exists(sourceFile)) {
                LOG.error("Source file not found: {}", sourceFile.toAbsolutePath());
                return;
            }
            if (!Files.exists(readmePath)) {
                LOG.error("README file not found: {}", readmePath.toAbsolutePath());
                return;
            }

            boolean success = updateReadmeSnippets(readmePath, sourceFile);
            if (success) {
                LOG.info("=== README update complete ===");
            } else {
                LOG.warn("=== README update failed or no changes made ===");
            }
            return;
        }

        if (args.length > 0 && "snippets".equals(args[0])) {
            LOG.info("=== Extracting code snippets ===");
            Path projectRoot = findProjectRoot();
            Path sourceFile = projectRoot
                    .resolve("ta4j-examples/src/main/java/ta4jexamples/doc/ReadmeContentManager.java")
                    .normalize();
            String[] snippetIds = { "ema-crossover", "rsi-strategy", "strategy-performance", "advanced-strategy",
                    "serialize-indicator", "serialize-rule", "serialize-strategy" };

            for (String snippetId : snippetIds) {
                Optional<String> snippet = extractCodeSnippet(sourceFile, snippetId);
                if (snippet.isPresent()) {
                    LOG.info("\n=== {} Code Snippet ===", snippetId);
                    LOG.info("\n{}", snippet.get());
                } else {
                    LOG.warn("Could not extract snippet: {}", snippetId);
                }
            }
            return;
        }

        // 图表生成需要显示功能（非无头环境）。
        if (GraphicsEnvironment.isHeadless()) {
            LOG.error("Cannot generate charts in headless environment. Chart generation requires a display.");
            LOG.error("Use 'update-readme' or 'snippets' arguments for headless operations.");
            System.exit(1);
        }

        String outputDir = args.length > 0 ? args[0] : "ta4j-examples/docs/img";

        LOG.info("=== README Content Manager ===");
        LOG.info("Output directory: {}", outputDir);

        // 生成所有图表
        generateEmaCrossoverChart(outputDir);
        generateRsiStrategyChart(outputDir);
        generateStrategyPerformanceChart(outputDir);
        generateAdvancedStrategyChart(outputDir);

        LOG.info("=== Chart generation complete ===");

        // 自动更新 README 文件中的代码片段，以保持同步
        LOG.info("=== Updating README with code snippets ===");
        Path projectRoot = findProjectRoot();
        Path sourceFile = projectRoot.resolve("ta4j-examples/src/main/java/ta4jexamples/doc/ReadmeContentManager.java")
                .normalize();
        Path readmePath = projectRoot.resolve("README.md").normalize();

        if (Files.exists(sourceFile) && Files.exists(readmePath)) {
            boolean success = updateReadmeSnippets(readmePath, sourceFile);
            if (success) {
                LOG.info("=== README updated successfully ===");
            } else {
                LOG.warn("=== README update completed (no changes or warnings occurred) ===");
            }
        } else {
            LOG.warn("Could not update README: source file or README not found");
            LOG.warn("Source: {}, exists: {}", sourceFile.toAbsolutePath(), Files.exists(sourceFile));
            LOG.warn("README: {}, exists: {}", readmePath.toAbsolutePath(), Files.exists(readmePath));
        }

        LOG.info("To view code snippets only, run with argument 'snippets'");
    }
}
