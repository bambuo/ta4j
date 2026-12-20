/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.workflow;

import org.jfree.chart.ChartUtils;
import org.jfree.chart.JFreeChart;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

import java.awt.Dimension;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

import ta4jexamples.charting.ChartImageSize;
import ta4jexamples.charting.builder.ChartBuilder;
import ta4jexamples.charting.builder.ChartContext;
import ta4jexamples.charting.builder.TimeAxisMode;
import ta4jexamples.charting.builder.ChartPlan;
import ta4jexamples.charting.compose.TradingChartFactory;
import ta4jexamples.charting.display.ChartDisplayer;
import ta4jexamples.charting.display.SwingChartDisplayer;
import ta4jexamples.charting.storage.ChartStorage;
import ta4jexamples.charting.storage.FileSystemChartStorage;

/**
 * 用于组合、显示和持久化 TA4J 图表的接口
 *
 * <p>
 * 重构后的 {@link ChartWorkflow} 将职责分配给专门的合作人员：
 * </p>
 * <ul>
 * <li>{@link TradingChartFactory} 构建 {@link JFreeChart} 实例。</li>
 * <li>{@link ChartDisplayer} 向用户界面展示图表。</li>
 * <li>{@link ChartStorage} 将图表保存到文件系统中（可选）</li>
 * </ul>
 *
 * <p>
 * 在将职责委托给这些协作人员的同时，高级的便捷方法仍然可用，这使得单元测试更加集中，并且未来可以进一步扩展。
 * </p>
 *
 * @since 0.19
 */
public final class ChartWorkflow {

    /**
     * 默认的保存图表图像宽度。
     *
     * <p>
     * 保存/导出的图表默认设置为 4K，因此即使屏幕显示使用更小的、适应屏幕的尺寸，保留的图表细节仍然清晰。这个常数自 0.19 版本就已存在；在 0.22.7
     * 版本中，默认的导出尺寸从 1920x1080 增加到 3840x2160。
     * </p>
     *
     * @since 0.19
     */
    static final int DEFAULT_CHART_IMAGE_WIDTH = 3840;

    /**
     * 默认保存的图表图像高度
     *
     * <p>
     * 与 {@link #DEFAULT_CHART_IMAGE_WIDTH} 配对时，默认的导出尺寸被提升为 3840x2160，分辨率为
     * 0.22.7，同时保持了原有的恒定比例。
     * </p>
     *
     * @since 0.19
     */
    static final int DEFAULT_CHART_IMAGE_HEIGHT = 2160;

    private static final Logger LOG = LogManager.getLogger(ChartWorkflow.class);
    private static final int FIRST_POSITION_NUMBER = 1;

    private final TradingChartFactory chartFactory;
    private final ChartDisplayer chartDisplayer;
    private final ChartStorage chartStorage;

    /**
     * 创建一个支持图表组合和显示的 {@link ChartWorkflow}，但省略了图表的持久性功能。
     *
     * @since 0.19
     */
    public ChartWorkflow() {
        this(new TradingChartFactory(), new SwingChartDisplayer(), ChartStorage.noOp());
    }

    /**
     * 创建一个具有文件系统持久性功能的 {@link ChartWorkflow}。
     *
     * @param chartImageSaveDirectory 用于存储生成的图表图像的目录。
     * @since 0.19
     */
    public ChartWorkflow(String chartImageSaveDirectory) {
        this(new TradingChartFactory(), new SwingChartDisplayer(),
                new FileSystemChartStorage(resolveSaveDirectory(chartImageSaveDirectory)));
    }

    /**
     * 创建一个带有明确合作者的 {@link ChartWorkflow}。
     *
     * <p>
     * 这个构造方法是测试和调用者的依赖注入入口点，它们希望在不继承工作流外观的情况下切换渲染、显示或持久化行为。
     * </p>
     *
     * @param chartFactory   负责绘制图表的工厂。
     * @param chartDisplayer 用于屏幕渲染的显示策略。
     * @param chartStorage   用于保存的图表数据的持久性策略
     * @since 0.22.7
     */
    public ChartWorkflow(TradingChartFactory chartFactory, ChartDisplayer chartDisplayer, ChartStorage chartStorage) {
        this.chartFactory = Objects.requireNonNull(chartFactory, "Chart factory cannot be null");
        this.chartDisplayer = Objects.requireNonNull(chartDisplayer, "Chart displayer cannot be null");
        this.chartStorage = Objects.requireNonNull(chartStorage, "Chart storage cannot be null");
    }

    /**
     * 为流畅的图表构建创建新的图表构建器。
     *
     * @return 新的图表构建工具
     * @since 0.19
     */
    public ChartBuilder builder() {
        return new ChartBuilder(this, chartFactory);
    }

    /**
     * 从提供的计划中渲染图表。
     *
     * @param plan 要显示的图表计划
     * @return 渲染的图表
     */
    public JFreeChart render(ChartPlan plan) {
        Objects.requireNonNull(plan, "Chart plan cannot be null");
        return chartFactory.compose(plan.context());
    }

    /**
     * 从提供的图表上下文中绘制图表。
     *
     * @param context 需要渲染的图表上下文
     * @return 渲染的图表
     * @since 0.22.2
     */
    public JFreeChart render(ChartContext context) {
        Objects.requireNonNull(context, "Chart context cannot be null");
        return chartFactory.compose(context);
    }

    /**
     * 根据提供的计划显示图表。
     *
     * @param plan 图表计划
     */
    public void display(ChartPlan plan) {
        String windowTitle = plan.metadata().title();
        if (windowTitle != null && !windowTitle.trim().isEmpty()) {
            displayChart(render(plan), windowTitle);
        } else {
            displayChart(render(plan));
        }
    }

    /**
     * 按照提供的计划显示图表，并自定义窗口标题。
     *
     * @param plan        图表计划
     * @param windowTitle 自定义窗口标题
     */
    public void display(ChartPlan plan, String windowTitle) {
        displayChart(render(plan), windowTitle);
    }

    /**
     * 使用提供的计划描述图表，并采用自定义的窗口标题和首选显示尺寸。
     *
     * @param plan          图表计划
     * @param windowTitle   自定义窗口标题
     * @param preferredSize 屏幕窗口的推荐显示尺寸
     * @since 0.22.7
     */
    public void display(ChartPlan plan, String windowTitle, Dimension preferredSize) {
        Objects.requireNonNull(plan, "Chart plan cannot be null");
        String effectiveWindowTitle = windowTitle;
        if (effectiveWindowTitle == null || effectiveWindowTitle.trim().isEmpty()) {
            effectiveWindowTitle = plan.metadata().title();
        }
        displayChart(render(plan), effectiveWindowTitle, preferredSize);
    }

    /**
     * 按照提供的计划保存所描述的图表，使用默认的存储策略。
     *
     * @param plan 图表计划
     * @return 保存的图表的可选路径
     */
    public Optional<Path> save(ChartPlan plan) {
        return saveChartImage(render(plan), plan.primarySeries());
    }

    /**
     * 使用明确的导出分辨率保存由提供的计划描述的图表。
     *
     * @param plan        图表计划
     * @param imageWidth  导出图片宽度
     * @param imageHeight 导出的图像高度
     * @return 保存的图表的可选路径
     * @since 0.22.7
     */
    public Optional<Path> save(ChartPlan plan, int imageWidth, int imageHeight) {
        return saveChartImage(render(plan), plan.primarySeries(), imageWidth, imageHeight);
    }

    /**
     * 使用自定义文件名保存由提供的计划描述的图表。
     *
     * @param plan     图表计划
     * @param filename 期望的文件名
     * @return 保存的图表的可选路径
     */
    public Optional<Path> save(ChartPlan plan, String filename) {
        return saveChartImage(render(plan), plan.primarySeries(), filename);
    }

    /**
     * 将提供的计划所描述的图表保存为自定义文件名，并指定明确的导出分辨率。
     *
     * @param plan        图表计划
     * @param filename    期望的文件名
     * @param imageWidth  导出图片宽度
     * @param imageHeight 导出的图像高度
     * @return 保存的图表的可选路径
     * @since 0.22.7
     */
    public Optional<Path> save(ChartPlan plan, String filename, int imageWidth, int imageHeight) {
        return saveChartImage(render(plan), plan.primarySeries(), filename, imageWidth, imageHeight);
    }

    /**
     * 将提供的计划所描述的图表保存到指定的目录中。
     *
     * @param plan      图表计划
     * @param directory 目标目录
     * @return 可选保存路径
     */
    public Optional<Path> save(ChartPlan plan, Path directory) {
        return saveChartImage(render(plan), plan.primarySeries(), directory);
    }

    /**
     * 使用指定的导出分辨率，将提供的计划所描述的图表保存到指定的目录中。
     *
     * @param plan        图表计划
     * @param directory   目标目录
     * @param imageWidth  导出图片宽度
     * @param imageHeight 导出的图像高度
     * @return 可选保存路径
     * @since 0.22.7
     */
    public Optional<Path> save(ChartPlan plan, Path directory, int imageWidth, int imageHeight) {
        return saveChartImage(render(plan), plan.primarySeries(), directory, imageWidth, imageHeight);
    }

    /**
     * 根据提供的计划保存所描述的图表，使用字符串目录和文件名作为输入。
     *
     * @param plan      图表计划
     * @param directory 目录以字符串形式表示
     * @param filename  可选文件名
     * @return 可选保存路径
     */
    public Optional<Path> save(ChartPlan plan, String directory, String filename) {
        return saveChartImage(render(plan), plan.primarySeries(), filename, directory);
    }

    /**
     * 根据提供的计划保存所描述的图表，使用字符串目录和文件名作为输入，并指定一个明确的导出分辨率。
     *
     * @param plan        图表计划
     * @param directory   目录以字符串形式表示
     * @param filename    可选文件名
     * @param imageWidth  导出图片宽度
     * @param imageHeight 导出的图像高度
     * @return 可选保存路径
     * @since 0.22.7
     */
    public Optional<Path> save(ChartPlan plan, String directory, String filename, int imageWidth, int imageHeight) {
        return saveChartImage(render(plan), plan.primarySeries(), filename, directory, imageWidth, imageHeight);
    }

    /**
     * 将提供的计划中所描述的图表保存到指定的目录中，并使用自定义的文件名进行保存。
     *
     * @param plan      图表计划
     * @param directory 目标目录
     * @param filename  期望的文件名
     * @return 可选保存路径
     */
    public Optional<Path> save(ChartPlan plan, Path directory, String filename) {
        Objects.requireNonNull(directory, "Directory cannot be null");
        return save(plan, directory.toString(), filename);
    }

    /**
     * 将提供的计划所描述的图表保存到指定的目录中，使用自定义的文件名和输出分辨率。
     *
     * @param plan        图表计划
     * @param directory   目标目录
     * @param filename    期望的文件名
     * @param imageWidth  导出图片宽度
     * @param imageHeight 导出的图像高度
     * @return 可选保存路径
     * @since 0.22.7
     */
    public Optional<Path> save(ChartPlan plan, Path directory, String filename, int imageWidth, int imageHeight) {
        Objects.requireNonNull(directory, "Directory cannot be null");
        return save(plan, directory.toString(), filename, imageWidth, imageHeight);
    }

    /**
     * 构建一个图表，将交易记录与 OHLC 数据叠加显示。
     *
     * @since 0.19
     */
    public JFreeChart createTradingRecordChart(BarSeries series, String strategyName, TradingRecord tradingRecord) {
        return createTradingRecordChart(series, strategyName, tradingRecord, TimeAxisMode.REAL_TIME);
    }

    /**
     * 构建一个图表，将交易记录与 OHLC 数据叠加在一起，使用提供的时间轴模式。
     *
     * @since 0.22.2
     */
    public JFreeChart createTradingRecordChart(BarSeries series, String strategyName, TradingRecord tradingRecord,
            TimeAxisMode timeAxisMode) {
        return buildTradingRecordChart(series, strategyName, tradingRecord, timeAxisMode, FIRST_POSITION_NUMBER, null,
                false);
    }

    /**
     * 构建一个图表，将交易记录与 OHLC 数据叠加在一起，并使用从提供的源位置编号开始的标签进行标注。
     *
     * @param series              要绘制的 K 线序列
     * @param strategyName        图表标题中显示的策略名称
     * @param tradingRecord       需要渲染的交易记录
     * @param timeAxisMode        图表时间轴模式
     * @param sourcePositionStart 图中第一笔持仓在源数据中的编号，从 1 开始
     * @return 标有持仓区间和交易标签的图表，持仓编号沿用源数据中的编号
     * @since 0.22.9
     */
    public JFreeChart createTradingRecordChart(BarSeries series, String strategyName, TradingRecord tradingRecord,
            TimeAxisMode timeAxisMode, int sourcePositionStart) {
        return buildTradingRecordChart(series, strategyName, tradingRecord, timeAxisMode, sourcePositionStart, null,
                false);
    }

    /**
     * 构建一个图表，将交易记录叠加在 OHLC 数据上，并附加指标子图。
     *
     * @since 0.19
     */
    @SafeVarargs
    public final JFreeChart createTradingRecordChart(BarSeries series, String strategyName, TradingRecord tradingRecord,
            Indicator<Num>... indicators) {
        return createTradingRecordChart(series, strategyName, tradingRecord, TimeAxisMode.REAL_TIME, indicators);
    }

    /**
     * 构建一个图表，将交易记录叠加在 OHLC 数据上，并使用提供的时间轴模式添加指标子图。
     *
     * @since 0.22.2
     */
    @SafeVarargs
    public final JFreeChart createTradingRecordChart(BarSeries series, String strategyName, TradingRecord tradingRecord,
            TimeAxisMode timeAxisMode, Indicator<Num>... indicators) {
        return buildTradingRecordChart(series, strategyName, tradingRecord, timeAxisMode, FIRST_POSITION_NUMBER,
                indicators, true);
    }

    /**
     * 构建一个图表，将交易记录叠加在 OHLC 数据上，添加指标子图，并使用从提供的源位置编号开始的标签。
     *
     * @param series              要绘制的 K 线序列
     * @param strategyName        图表标题中显示的策略名称
     * @param tradingRecord       需要渲染的交易记录
     * @param timeAxisMode        图表时间轴模式
     * @param sourcePositionStart 图中第一笔持仓在源数据中的编号，从 1 开始
     * @param indicators          在子图中显示的可选指标
     * @return 标有持仓区间和交易标签的图表，持仓编号沿用源数据中的编号
     * @since 0.22.9
     */
    @SafeVarargs
    public final JFreeChart createTradingRecordChart(BarSeries series, String strategyName, TradingRecord tradingRecord,
            TimeAxisMode timeAxisMode, int sourcePositionStart, Indicator<Num>... indicators) {
        return buildTradingRecordChart(series, strategyName, tradingRecord, timeAxisMode, sourcePositionStart,
                indicators, true);
    }

    /**
     * 如果配置了持续显示功能，则会持续显示交易记录图表。
     *
     * @return 存储的图表的可选路径
     * @since 0.19
     */
    public Optional<Path> saveTradingRecordChart(BarSeries series, String strategyName, TradingRecord tradingRecord) {
        return saveTradingRecordChart(series, strategyName, tradingRecord, TimeAxisMode.REAL_TIME);
    }

    /**
     * 如果配置了持续显示功能，并且使用了所提供的时间轴模式，则会持续显示交易记录图表。
     *
     * @return 存储的图表的可选路径
     * @since 0.22.2
     */
    public Optional<Path> saveTradingRecordChart(BarSeries series, String strategyName, TradingRecord tradingRecord,
            TimeAxisMode timeAxisMode) {
        return saveTradingRecordChart(series, strategyName, tradingRecord, timeAxisMode, FIRST_POSITION_NUMBER);
    }

    /**
     * 使用从提供的源位置编号开始的标签，持续显示交易记录图表。
     *
     * @param series              要绘制的 K 线序列
     * @param strategyName        图表标题中显示的策略名称
     * @param tradingRecord       需要渲染的交易记录
     * @param timeAxisMode        图表时间轴模式
     * @param sourcePositionStart 图中第一笔持仓在源数据中的编号，从 1 开始
     * @return 存储的图表的可选路径
     * @since 0.22.9
     */
    public Optional<Path> saveTradingRecordChart(BarSeries series, String strategyName, TradingRecord tradingRecord,
            TimeAxisMode timeAxisMode, int sourcePositionStart) {
        JFreeChart chart = buildTradingRecordChart(series, strategyName, tradingRecord, timeAxisMode,
                sourcePositionStart, null, false);
        String chartTitle = resolveChartTitle(chart, series, strategyName);
        return chartStorage.save(chart, series, chartTitle, DEFAULT_CHART_IMAGE_WIDTH, DEFAULT_CHART_IMAGE_HEIGHT);
    }

    /**
     * 如果启用了持久性功能，则会显示一个带有指标子图的交易记录图表。
     *
     * @return 存储的图表的可选路径
     * @since 0.19
     */
    @SafeVarargs
    public final Optional<Path> saveTradingRecordChart(BarSeries series, String strategyName,
            TradingRecord tradingRecord, Indicator<Num>... indicators) {
        return saveTradingRecordChart(series, strategyName, tradingRecord, TimeAxisMode.REAL_TIME, indicators);
    }

    /**
     * 如果启用了持久性功能，会加载带有指标子图的交易记录图表，同时使用提供的时间轴模式。
     *
     * @return 存储的图表的可选路径
     * @since 0.22.2
     */
    @SafeVarargs
    public final Optional<Path> saveTradingRecordChart(BarSeries series, String strategyName,
            TradingRecord tradingRecord, TimeAxisMode timeAxisMode, Indicator<Num>... indicators) {
        return saveTradingRecordChart(series, strategyName, tradingRecord, timeAxisMode, FIRST_POSITION_NUMBER,
                indicators);
    }

    /**
     * 保留带有指标的图表，使用从提供的源位置编号开始的标签。
     *
     * @param series              要绘制的 K 线序列
     * @param strategyName        图表标题中显示的策略名称
     * @param tradingRecord       需要渲染的交易记录
     * @param timeAxisMode        图表时间轴模式
     * @param sourcePositionStart 图中第一笔持仓在源数据中的编号，从 1 开始
     * @param indicators          在子图中显示的可选指标
     * @return 存储的图表的可选路径
     * @since 0.22.9
     */
    @SafeVarargs
    public final Optional<Path> saveTradingRecordChart(BarSeries series, String strategyName,
            TradingRecord tradingRecord, TimeAxisMode timeAxisMode, int sourcePositionStart,
            Indicator<Num>... indicators) {
        JFreeChart chart = buildTradingRecordChart(series, strategyName, tradingRecord, timeAxisMode,
                sourcePositionStart, indicators, true);
        String chartTitle = resolveChartTitle(chart, series, strategyName);
        return chartStorage.save(chart, series, chartTitle, DEFAULT_CHART_IMAGE_WIDTH, DEFAULT_CHART_IMAGE_HEIGHT);
    }

    /**
     * 显示交易记录图表，记录任何展示异常。
     *
     * @since 0.19
     */
    public void displayTradingRecordChart(BarSeries series, String strategyName, TradingRecord tradingRecord) {
        displayTradingRecordChart(series, strategyName, tradingRecord, TimeAxisMode.REAL_TIME);
    }

    /**
     * 显示交易记录图表，记录任何展示异常，使用提供的时间轴模式。
     *
     * @since 0.22.2
     */
    public void displayTradingRecordChart(BarSeries series, String strategyName, TradingRecord tradingRecord,
            TimeAxisMode timeAxisMode) {
        displayTradingRecordChart(series, strategyName, tradingRecord, timeAxisMode, FIRST_POSITION_NUMBER);
    }

    /**
     * 使用从提供的源位置编号开始的标签显示交易记录图表，并记录任何展示异常。
     *
     * @param series              要绘制的 K 线序列
     * @param strategyName        图表标题中显示的策略名称
     * @param tradingRecord       需要渲染的交易记录
     * @param timeAxisMode        图表时间轴模式
     * @param sourcePositionStart 图中第一笔持仓在源数据中的编号，从 1 开始
     * @since 0.22.9
     */
    public void displayTradingRecordChart(BarSeries series, String strategyName, TradingRecord tradingRecord,
            TimeAxisMode timeAxisMode, int sourcePositionStart) {
        validateTradingInputs(series, strategyName, tradingRecord);
        validateTimeAxisMode(timeAxisMode);
        JFreeChart chart = chartFactory.createTradingRecordChart(series, strategyName, tradingRecord, timeAxisMode,
                sourcePositionStart);
        displayChartSafely(() -> chart, null, "Failed to display trading record chart for {}@{}", strategyName,
                safeSeriesName(series));
    }

    /**
     * 显示带有指标子图的交易记录图表，记录任何展示异常。
     *
     * @since 0.19
     */
    @SafeVarargs
    public final void displayTradingRecordChart(BarSeries series, String strategyName, TradingRecord tradingRecord,
            Indicator<Num>... indicators) {
        displayTradingRecordChart(series, strategyName, tradingRecord, TimeAxisMode.REAL_TIME, indicators);
    }

    /**
     * 显示带有指标子图的交易记录图表，记录任何展示异常，使用提供的时间轴模式。
     *
     * @since 0.22.2
     */
    @SafeVarargs
    public final void displayTradingRecordChart(BarSeries series, String strategyName, TradingRecord tradingRecord,
            TimeAxisMode timeAxisMode, Indicator<Num>... indicators) {
        displayTradingRecordChart(series, strategyName, tradingRecord, timeAxisMode, FIRST_POSITION_NUMBER, indicators);
    }

    /**
     * 显示带有指标子图的交易记录图表，使用从提供的源位置编号开始的标签，并记录任何展示异常。
     *
     * @param series              要绘制的 K 线序列
     * @param strategyName        图表标题中显示的策略名称
     * @param tradingRecord       需要渲染的交易记录
     * @param timeAxisMode        图表时间轴模式
     * @param sourcePositionStart 图中第一笔持仓在源数据中的编号，从 1 开始
     * @param indicators          在子图中显示的可选指标
     * @since 0.22.9
     */
    @SafeVarargs
    public final void displayTradingRecordChart(BarSeries series, String strategyName, TradingRecord tradingRecord,
            TimeAxisMode timeAxisMode, int sourcePositionStart, Indicator<Num>... indicators) {
        validateTradingInputs(series, strategyName, tradingRecord);
        validateTimeAxisMode(timeAxisMode);
        validateIndicators(indicators);
        JFreeChart chart = chartFactory.createTradingRecordChart(series, strategyName, tradingRecord, timeAxisMode,
                sourcePositionStart, indicators);
        displayChartSafely(() -> chart, null, "Failed to display trading record chart for {}@{}", strategyName,
                safeSeriesName(series));
    }

    /**
     * 生成交易记录图表的 PNG 格式文件。
     *
     * @since 0.19
     */
    public byte[] createTradingRecordChartBytes(BarSeries series, String strategyName, TradingRecord tradingRecord) {
        return createTradingRecordChartBytes(series, strategyName, tradingRecord, TimeAxisMode.REAL_TIME);
    }

    /**
     * 使用所提供的时间轴模式，生成交易记录图表的 PNG 格式。
     *
     * @since 0.22.2
     */
    public byte[] createTradingRecordChartBytes(BarSeries series, String strategyName, TradingRecord tradingRecord,
            TimeAxisMode timeAxisMode) {
        return createTradingRecordChartBytes(series, strategyName, tradingRecord, timeAxisMode, FIRST_POSITION_NUMBER);
    }

    /**
     * 生成一个使用标签从提供的源位置编号开始的 PNG 格式的交易记录图表。
     *
     * @param series              要绘制的 K 线序列
     * @param strategyName        图表标题中显示的策略名称
     * @param tradingRecord       需要渲染的交易记录
     * @param timeAxisMode        图表时间轴模式
     * @param sourcePositionStart 图中第一笔持仓在源数据中的编号，从 1 开始
     * @return 编码后的 PNG 字节
     * @since 0.22.9
     */
    public byte[] createTradingRecordChartBytes(BarSeries series, String strategyName, TradingRecord tradingRecord,
            TimeAxisMode timeAxisMode, int sourcePositionStart) {
        JFreeChart chart = buildTradingRecordChart(series, strategyName, tradingRecord, timeAxisMode,
                sourcePositionStart, null, false);
        return getChartAsByteArray(chart);
    }

    /**
     * 生成带有指标子图的交易记录图表的 PNG 格式。
     *
     * @since 0.19
     */
    @SafeVarargs
    public final byte[] createTradingRecordChartBytes(BarSeries series, String strategyName,
            TradingRecord tradingRecord, Indicator<Num>... indicators) {
        return createTradingRecordChartBytes(series, strategyName, tradingRecord, TimeAxisMode.REAL_TIME, indicators);
    }

    /**
     * 生成一个 PNG 格式的交易记录图表，该图表包含使用提供的时间轴模式绘制的指标子图。
     *
     * @since 0.22.2
     */
    @SafeVarargs
    public final byte[] createTradingRecordChartBytes(BarSeries series, String strategyName,
            TradingRecord tradingRecord, TimeAxisMode timeAxisMode, Indicator<Num>... indicators) {
        return createTradingRecordChartBytes(series, strategyName, tradingRecord, timeAxisMode, FIRST_POSITION_NUMBER,
                indicators);
    }

    /**
     * 生成一个 PNG 格式的交易记录图表，该图表包含使用从提供的源位置编号开始的标签的指标子图。
     *
     * @param series              要绘制的 K 线序列
     * @param strategyName        图表标题中显示的策略名称
     * @param tradingRecord       需要渲染的交易记录
     * @param timeAxisMode        图表时间轴模式
     * @param sourcePositionStart 图中第一笔持仓在源数据中的编号，从 1 开始
     * @param indicators          在子图中显示的可选指标
     * @return 编码后的 PNG 字节
     * @since 0.22.9
     */
    @SafeVarargs
    public final byte[] createTradingRecordChartBytes(BarSeries series, String strategyName,
            TradingRecord tradingRecord, TimeAxisMode timeAxisMode, int sourcePositionStart,
            Indicator<Num>... indicators) {
        JFreeChart chart = buildTradingRecordChart(series, strategyName, tradingRecord, timeAxisMode,
                sourcePositionStart, indicators, true);
        return getChartAsByteArray(chart);
    }

    /**
     * 构建一个指标图表，将 K 线序列作为主部分，每个指标作为独立的部分，每个指标都有自己的Y 轴。
     *
     * @since 0.19
     */
    @SafeVarargs
    public final JFreeChart createIndicatorChart(BarSeries series, Indicator<Num>... indicators) {
        return createIndicatorChart(series, TimeAxisMode.REAL_TIME, indicators);
    }

    /**
     * 在主要部分构建一个指标图表，其中 K 线序列位于主体部分，每个指标分别位于其下方的独立部分，每个部分都有自己的Y 轴，并使用提供的时间轴模式。
     *
     * @since 0.22.2
     */
    @SafeVarargs
    public final JFreeChart createIndicatorChart(BarSeries series, TimeAxisMode timeAxisMode,
            Indicator<Num>... indicators) {
        return buildIndicatorChart(series, timeAxisMode, indicators);
    }

    /**
     * 在主部分显示一个指标图表，其中 K 线序列位于主区域，每个指标分别位于下方独立的区域，每个指标都有自己的Y 轴。
     *
     * @since 0.19
     */
    @SafeVarargs
    public final void displayIndicatorChart(BarSeries series, Indicator<Num>... indicators) {
        displayIndicatorChart(series, TimeAxisMode.REAL_TIME, indicators);
    }

    /**
     * 在主部分显示一个指标图表，其中 K 线序列位于主区域，每个指标分别位于下方独立的区域，每个区域都有自己的Y 轴，并采用提供的时间轴模式。
     *
     * @since 0.22.2
     */
    @SafeVarargs
    public final void displayIndicatorChart(BarSeries series, TimeAxisMode timeAxisMode, Indicator<Num>... indicators) {
        validateTimeAxisMode(timeAxisMode);
        displayChartSafely(() -> createIndicatorChart(series, timeAxisMode, indicators), null,
                "Failed to display indicator chart for {}", safeSeriesName(series));
    }

    /**
     * 构建一个带有两个指标的双轴图表。
     *
     * @param series             K 线序列
     * @param primaryIndicator   主要指标（左轴）
     * @param primaryLabel       主轴的标签
     * @param secondaryIndicator 次要指标（右侧轴）
     * @param secondaryLabel     次要坐标轴的标签
     * @return 双轴图表
     * @since 0.19
     */
    public JFreeChart createDualAxisChart(BarSeries series, Indicator<Num> primaryIndicator, String primaryLabel,
            Indicator<Num> secondaryIndicator, String secondaryLabel) {
        return createDualAxisChart(series, primaryIndicator, primaryLabel, secondaryIndicator, secondaryLabel, null,
                TimeAxisMode.REAL_TIME);
    }

    /**
     * 构建一个双轴图表，其中包含两个指标和一个自定义图表标题。
     *
     * @param series             K 线序列
     * @param primaryIndicator   主要指标（左轴）
     * @param primaryLabel       主轴的标签
     * @param secondaryIndicator 次要指标（右侧轴）
     * @param secondaryLabel     次要坐标轴的标签
     * @param chartTitle         图表的标题（可选，如果为空则使用系列名称）
     * @return 双轴图表
     * @since 0.19
     */
    public JFreeChart createDualAxisChart(BarSeries series, Indicator<Num> primaryIndicator, String primaryLabel,
            Indicator<Num> secondaryIndicator, String secondaryLabel, String chartTitle) {
        return createDualAxisChart(series, primaryIndicator, primaryLabel, secondaryIndicator, secondaryLabel,
                chartTitle, TimeAxisMode.REAL_TIME);
    }

    /**
     * 构建一个双轴图表，包含两个指标、一个自定义的图表标题，以及一个自定义的时间轴模式。
     *
     * @param series             K 线序列
     * @param primaryIndicator   主要指标（左轴）
     * @param primaryLabel       主轴的标签
     * @param secondaryIndicator 次要指标（右侧轴）
     * @param secondaryLabel     次要坐标轴的标签
     * @param chartTitle         图表的标题（可选，如果为空则使用系列名称）
     * @param timeAxisMode       使用的时间轴模式
     * @return 双轴图表
     * @since 0.22.2
     */
    public JFreeChart createDualAxisChart(BarSeries series, Indicator<Num> primaryIndicator, String primaryLabel,
            Indicator<Num> secondaryIndicator, String secondaryLabel, String chartTitle, TimeAxisMode timeAxisMode) {
        validateSeries(series);
        if (primaryIndicator == null) {
            throw new IllegalArgumentException("Primary indicator cannot be null");
        }
        if (secondaryIndicator == null) {
            throw new IllegalArgumentException("Secondary indicator cannot be null");
        }
        if (primaryLabel == null || primaryLabel.trim().isEmpty()) {
            throw new IllegalArgumentException("Primary label cannot be null or empty");
        }
        if (secondaryLabel == null || secondaryLabel.trim().isEmpty()) {
            throw new IllegalArgumentException("Secondary label cannot be null or empty");
        }
        validateTimeAxisMode(timeAxisMode);
        return chartFactory.createDualAxisChart(series, primaryIndicator, primaryLabel, secondaryIndicator,
                secondaryLabel, chartTitle, timeAxisMode);
    }

    /**
     * 显示带有两个指标的双轴图表。
     *
     * @param series             K 线序列
     * @param primaryIndicator   主要指标（左轴）
     * @param primaryLabel       主轴的标签
     * @param secondaryIndicator 次要指标（右侧轴）
     * @param secondaryLabel     次要坐标轴的标签
     * @since 0.19
     */
    public void displayDualAxisChart(BarSeries series, Indicator<Num> primaryIndicator, String primaryLabel,
            Indicator<Num> secondaryIndicator, String secondaryLabel) {
        displayDualAxisChart(series, primaryIndicator, primaryLabel, secondaryIndicator, secondaryLabel,
                safeSeriesName(series), null, TimeAxisMode.REAL_TIME);
    }

    /**
     * 显示带有两个指标和一个自定义时间轴模式的双轴图表。
     *
     * @param series             K 线序列
     * @param primaryIndicator   主要指标（左轴）
     * @param primaryLabel       主轴的标签
     * @param secondaryIndicator 次要指标（右侧轴）
     * @param secondaryLabel     次要坐标轴的标签
     * @param timeAxisMode       使用的时间轴模式
     * @since 0.22.2
     */
    public void displayDualAxisChart(BarSeries series, Indicator<Num> primaryIndicator, String primaryLabel,
            Indicator<Num> secondaryIndicator, String secondaryLabel, TimeAxisMode timeAxisMode) {
        displayDualAxisChart(series, primaryIndicator, primaryLabel, secondaryIndicator, secondaryLabel,
                safeSeriesName(series), null, timeAxisMode);
    }

    /**
     * 显示带有两个指标的双轴图表，可选择图表标题和窗口标题。
     *
     * @param series             K 线序列
     * @param primaryIndicator   主要指标（左轴）
     * @param primaryLabel       主轴的标签
     * @param secondaryIndicator 次要指标（右侧轴）
     * @param secondaryLabel     次要坐标轴的标签
     * @param chartTitle         图表的标题（可选，如果为空则使用系列名称）
     * @param windowTitle        窗口/框架的标题（可选，如果为空则使用默认标题）
     * @since 0.19
     */
    public void displayDualAxisChart(BarSeries series, Indicator<Num> primaryIndicator, String primaryLabel,
            Indicator<Num> secondaryIndicator, String secondaryLabel, String chartTitle, String windowTitle) {
        displayDualAxisChart(series, primaryIndicator, primaryLabel, secondaryIndicator, secondaryLabel, chartTitle,
                windowTitle, TimeAxisMode.REAL_TIME);
    }

    /**
     * 显示一个双轴图表，其中包含两个指标、可选的图表标题、可选的窗口标题，以及自定义的时间轴模式。
     *
     * @param series             K 线序列
     * @param primaryIndicator   主要指标（左轴）
     * @param primaryLabel       主轴的标签
     * @param secondaryIndicator 次要指标（右侧轴）
     * @param secondaryLabel     次要坐标轴的标签
     * @param chartTitle         图表的标题（可选，如果为空则使用系列名称）
     * @param windowTitle        窗口/框架的标题（可选，如果为空则使用默认标题）
     * @param timeAxisMode       使用的时间轴模式
     * @since 0.22.2
     */
    public void displayDualAxisChart(BarSeries series, Indicator<Num> primaryIndicator, String primaryLabel,
            Indicator<Num> secondaryIndicator, String secondaryLabel, String chartTitle, String windowTitle,
            TimeAxisMode timeAxisMode) {
        displayChartSafely(
                () -> createDualAxisChart(series, primaryIndicator, primaryLabel, secondaryIndicator, secondaryLabel,
                        chartTitle, timeAxisMode),
                windowTitle, "Failed to display dual-axis chart for {}", safeSeriesName(series));
    }

    /**
     * 使用配置的显示器显示调用方提供的图表。
     *
     * @since 0.19
     */
    public void displayChart(JFreeChart chart) {
        displayChart(chart, null, null);
    }

    /**
     * 使用配置的显示器以自定义窗口标题显示调用方提供的图表。
     *
     * @param chart       用于显示的图表
     * @param windowTitle 窗口/框架的标题（可选，如果为空则使用默认标题）
     * @since 0.19
     */
    public void displayChart(JFreeChart chart, String windowTitle) {
        displayChart(chart, windowTitle, null);
    }

    /**
     * 使用配置的显示工具来显示调用方提供的图表，并采用自定义的窗口标题和首选显示尺寸。
     *
     * @param chart         用于显示的图表
     * @param windowTitle   窗口/框架的标题（可选，如果为空则使用默认标题）
     * @param preferredSize 屏幕窗口的推荐显示尺寸
     * @since 0.22.7
     */
    public void displayChart(JFreeChart chart, String windowTitle, Dimension preferredSize) {
        if (chart == null) {
            throw new IllegalArgumentException("Chart cannot be null");
        }
        if (windowTitle != null && !windowTitle.trim().isEmpty()) {
            chartDisplayer.display(chart, windowTitle, preferredSize);
        } else if (preferredSize != null) {
            chartDisplayer.display(chart, null, preferredSize);
        } else {
            chartDisplayer.display(chart);
        }
    }

    /**
     * 保留提供的图表。如果通过构造方法配置了默认保存目录，则使用该目录；否则，保存至当前目录。
     *
     * @return 存储的图表的可选路径
     * @since 0.19
     */
    public Optional<Path> saveChartImage(JFreeChart chart, BarSeries series, String chartFileName) {
        return saveChartImage(chart, series, chartFileName, DEFAULT_CHART_IMAGE_WIDTH, DEFAULT_CHART_IMAGE_HEIGHT);
    }

    /**
     * 保留提供的图表。如果通过构造方法配置了默认保存目录，则使用该目录；否则，保存至当前目录。
     *
     * @param chart         需要保存的图表
     * @param series        原始 K 线序列
     * @param chartFileName 图表的文件名（可选）。
     * @param imageWidth    导出图片宽度
     * @param imageHeight   导出的图像高度
     * @return 存储的图表的可选路径
     * @since 0.22.7
     */
    public Optional<Path> saveChartImage(JFreeChart chart, BarSeries series, String chartFileName, int imageWidth,
            int imageHeight) {
        if (chart == null) {
            throw new IllegalArgumentException("Chart cannot be null");
        }
        validateSeries(series);
        validateImageSize(imageWidth, imageHeight);
        String effectiveFileName = (chartFileName != null && !chartFileName.trim().isEmpty()) ? chartFileName
                : (chart.getTitle() != null ? chart.getTitle().getText()
                        : chartFactory.buildChartTitle(series.getName(), ""));

        // 首先尝试使用构造方法存储，如果返回为空（无操作），则使用当前目录。
        Optional<Path> result = chartStorage.save(chart, series, effectiveFileName, imageWidth, imageHeight);
        if (result.isEmpty()) {
            // 构造方法存储为无操作，使用当前目录
            ChartStorage currentDirStorage = new FileSystemChartStorage(Paths.get("."));
            return currentDirStorage.save(chart, series, effectiveFileName, imageWidth, imageHeight);
        }
        return result;
    }

    /**
     * 将图表图像保存到指定的文件路径中。如果通过构造方法配置了默认保存目录，则使用该目录；否则，将保存至当前目录。
     *
     * @param chart  将 JFreeChart 对象保存为图像
     * @param series 包含图表数据的 BarSeries 对象
     * @return 一个可选的字段，包含图表图像保存的路径，如果保存失败，则为空
     * @since 0.19
     */
    public Optional<Path> saveChartImage(JFreeChart chart, BarSeries series) {
        return saveChartImage(chart, series, (String) null);
    }

    /**
     * 使用明确的导出分辨率将图表图像保存到文件路径中。如果通过构造方法配置了默认保存目录，则使用该目录；否则，将文件保存到当前目录中。
     *
     * @param chart       将 JFreeChart 对象保存为图像
     * @param series      包含图表数据的 BarSeries 对象
     * @param imageWidth  导出图片宽度
     * @param imageHeight 导出的图像高度
     * @return 一个可选的字段，包含图表图像保存的路径，如果保存失败，则为空
     * @since 0.22.7
     */
    public Optional<Path> saveChartImage(JFreeChart chart, BarSeries series, int imageWidth, int imageHeight) {
        return saveChartImage(chart, series, (String) null, imageWidth, imageHeight);
    }

    /**
     * 将提供的图表保存到指定的目录中。
     *
     * @param chart                   需要保存的图表
     * @param series                  原始 K 线序列
     * @param chartImageSaveDirectory 保存图表图像的目录
     * @return 存储的图表的可选路径
     * @since 0.19
     */
    public Optional<Path> saveChartImage(JFreeChart chart, BarSeries series, Path chartImageSaveDirectory) {
        return saveChartImage(chart, series, chartImageSaveDirectory, DEFAULT_CHART_IMAGE_WIDTH,
                DEFAULT_CHART_IMAGE_HEIGHT);
    }

    /**
     * 将提供的图表以指定的导出分辨率保存到指定的目录中。
     *
     * @param chart                   需要保存的图表
     * @param series                  原始 K 线序列
     * @param chartImageSaveDirectory 保存图表图像的目录
     * @param imageWidth              导出图片宽度
     * @param imageHeight             导出的图像高度
     * @return 存储的图表的可选路径
     * @since 0.22.7
     */
    public Optional<Path> saveChartImage(JFreeChart chart, BarSeries series, Path chartImageSaveDirectory,
            int imageWidth, int imageHeight) {
        if (chart == null) {
            throw new IllegalArgumentException("Chart cannot be null");
        }
        if (chartImageSaveDirectory == null) {
            throw new IllegalArgumentException("Chart image save directory cannot be null");
        }
        return saveChartImage(chart, series, null, chartImageSaveDirectory.toString(), imageWidth, imageHeight);
    }

    /**
     * 将提供的图表保存到指定的目录中。
     *
     * @param chart                   需要保存的图表
     * @param series                  原始 K 线序列
     * @param chartFileName           图表的文件名（可选，可以为空）
     * @param chartImageSaveDirectory 保存图表图像的目录
     * @return 存储的图表的可选路径
     * @since 0.19
     */
    public Optional<Path> saveChartImage(JFreeChart chart, BarSeries series, String chartFileName,
            String chartImageSaveDirectory) {
        return saveChartImage(chart, series, chartFileName, chartImageSaveDirectory, DEFAULT_CHART_IMAGE_WIDTH,
                DEFAULT_CHART_IMAGE_HEIGHT);
    }

    /**
     * 将提供的图表以指定的导出分辨率保存到指定的目录中。
     *
     * @param chart                   需要保存的图表
     * @param series                  原始 K 线序列
     * @param chartFileName           图表的文件名（可选，可以为空）
     * @param chartImageSaveDirectory 保存图表图像的目录
     * @param imageWidth              导出图片宽度
     * @param imageHeight             导出的图像高度
     * @return 存储的图表的可选路径
     * @since 0.22.7
     */
    public Optional<Path> saveChartImage(JFreeChart chart, BarSeries series, String chartFileName,
            String chartImageSaveDirectory, int imageWidth, int imageHeight) {
        if (chart == null) {
            throw new IllegalArgumentException("Chart cannot be null");
        }
        validateSeries(series);
        if (chartImageSaveDirectory == null || chartImageSaveDirectory.trim().isEmpty()) {
            throw new IllegalArgumentException("Chart image save directory cannot be null or empty");
        }
        validateImageSize(imageWidth, imageHeight);
        String effectiveFileName = (chartFileName != null && !chartFileName.trim().isEmpty()) ? chartFileName
                : (chart.getTitle() != null ? chart.getTitle().getText()
                        : chartFactory.buildChartTitle(series.getName(), ""));
        ChartStorage customStorage = new FileSystemChartStorage(resolveSaveDirectory(chartImageSaveDirectory));
        return customStorage.save(chart, series, effectiveFileName, imageWidth, imageHeight);
    }

    /**
     * 将图表转换为 PNG 字节格式。
     *
     * @since 0.19
     */
    public byte[] getChartAsByteArray(JFreeChart chart) {
        return getChartAsByteArray(chart, DEFAULT_CHART_IMAGE_WIDTH, DEFAULT_CHART_IMAGE_HEIGHT);
    }

    /**
     * 使用明确的导出分辨率将图表转换为 PNG 字节。
     *
     * @param chart       需要编码的图表
     * @param imageWidth  导出图片宽度
     * @param imageHeight 导出的图像高度
     * @return 编码后的 PNG 字节
     * @since 0.22.7
     */
    public byte[] getChartAsByteArray(JFreeChart chart, int imageWidth, int imageHeight) {
        if (chart == null) {
            throw new IllegalArgumentException("Chart cannot be null");
        }
        validateImageSize(imageWidth, imageHeight);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ChartUtils.writeChartAsPNG(out, chart, imageWidth, imageHeight);
        } catch (IOException ex) {
            LOG.error("Failed to write chart to byte array", ex);
        }
        return out.toByteArray();
    }

    private JFreeChart buildTradingRecordChart(BarSeries series, String strategyName, TradingRecord tradingRecord,
            TimeAxisMode timeAxisMode, int sourcePositionStart, Indicator<Num>[] indicators,
            boolean validateIndicators) {
        validateTradingInputs(series, strategyName, tradingRecord);
        validateTimeAxisMode(timeAxisMode);
        if (validateIndicators) {
            validateIndicators(indicators);
        }
        return chartFactory.createTradingRecordChart(series, strategyName, tradingRecord, timeAxisMode,
                sourcePositionStart, indicators);
    }

    @SafeVarargs
    private final JFreeChart buildIndicatorChart(BarSeries series, TimeAxisMode timeAxisMode,
            Indicator<Num>... indicators) {
        validateSeries(series);
        validateTimeAxisMode(timeAxisMode);
        validateIndicators(indicators);
        return chartFactory.createIndicatorChart(series, timeAxisMode, indicators);
    }

    private String resolveChartTitle(JFreeChart chart, BarSeries series, String strategyName) {
        return chart.getTitle() != null ? chart.getTitle().getText()
                : chartFactory.buildChartTitle(series.getName(), strategyName);
    }

    private void displayChartSafely(Supplier<JFreeChart> chartSupplier, String windowTitle, String message,
            Object... args) {
        try {
            displayChart(chartSupplier.get(), windowTitle);
        } catch (Exception ex) {
            LOG.error(message, appendArgs(args, ex));
        }
    }

    private static Object[] appendArgs(Object[] args, Object extra) {
        if (args == null || args.length == 0) {
            return new Object[] { extra };
        }
        Object[] extended = Arrays.copyOf(args, args.length + 1);
        extended[extended.length - 1] = extra;
        return extended;
    }

    private void validateTradingInputs(BarSeries series, String strategyName, TradingRecord tradingRecord) {
        validateSeries(series);
        if (strategyName == null || strategyName.trim().isEmpty()) {
            throw new IllegalArgumentException("Strategy name cannot be null or empty");
        }
        if (tradingRecord == null) {
            throw new IllegalArgumentException("Trading record cannot be null");
        }
    }

    private void validateIndicators(Indicator<Num>[] indicators) {
        if (indicators == null) {
            throw new IllegalArgumentException("Indicators cannot be null");
        }
        for (Indicator<Num> indicator : indicators) {
            if (indicator == null) {
                throw new IllegalArgumentException("Indicators cannot contain null values");
            }
        }
    }

    private void validateTimeAxisMode(TimeAxisMode timeAxisMode) {
        Objects.requireNonNull(timeAxisMode, "Time axis mode cannot be null");
    }

    private void validateImageSize(int imageWidth, int imageHeight) {
        ChartImageSize.validate(imageWidth, imageHeight);
    }

    private void validateSeries(BarSeries series) {
        if (series == null) {
            throw new IllegalArgumentException("Series cannot be null");
        }
        if (series.getBarCount() == 0) {
            throw new IllegalArgumentException("Series must contain at least one bar");
        }
    }

    private String safeSeriesName(BarSeries series) {
        if (series == null) {
            return "unknown-series";
        }
        String name = series.getName();
        return name != null ? name : "unnamed-series";
    }

    private static Path resolveSaveDirectory(String directory) {
        if (directory == null || directory.trim().isEmpty()) {
            throw new IllegalArgumentException("Chart image save directory cannot be null or empty");
        }
        return Paths.get(directory);
    }
}
