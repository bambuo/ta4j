/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.builder;

import java.util.Collections;
import java.util.ArrayList;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.Optional;
import java.util.Objects;
import java.awt.Color;
import java.util.List;
import java.util.Set;

import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.PriceChannel;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.TradingRecord;
import org.jfree.chart.JFreeChart;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.num.Num;
import org.ta4j.core.Trade;
import org.ta4j.core.Bar;

import ta4jexamples.charting.compose.TradingChartFactory;
import ta4jexamples.charting.AnalysisCriterionIndicator;
import ta4jexamples.charting.ChannelBoundaryIndicator;
import ta4jexamples.charting.workflow.ChartWorkflow;

/**
 * 一个能够反映 Java 流 API
 * 的流畅图表构建工具：用户可以选择一个基础图表，可选地附加覆盖图/子图表，然后调用终端操作（{@link TerminalStage#display()}、{@link TerminalStage#save(String)}、{@link TerminalStage#toChart()}）。
 *
 * <p>
 * 流畅的链通过阶段接口强制实现有效的转换。调用 {@link #withSeries(BarSeries)} 或
 * {@link #withIndicator(Indicator)} 可以创建基础图表。之后，返回的 {@link ChartStage}
 * 允许添加叠加图或嵌套子图表。终端方法通过构建器来避免意外的重复使用（与 Stream 合同相匹配）。
 * </p>
 *
 * @since 0.20
 */
public final class ChartBuilder {

    private static final Logger LOG = LogManager.getLogger(ChartBuilder.class);
    private static final Color DEFAULT_CHANNEL_LINE_COLOR = new Color(0x8FA3AD);
    private static final float DEFAULT_CHANNEL_LINE_OPACITY = 0.5f;
    private static final float DEFAULT_CHANNEL_MEDIAN_OPACITY = 0.35f;
    private static final float DEFAULT_CHANNEL_MEDIAN_WIDTH = 0.9f;
    private static final float DEFAULT_CHANNEL_LINE_WIDTH = 1.2f;
    private static final float DEFAULT_CHANNEL_FILL_OPACITY = 0.25f;
    private static final float[] DEFAULT_CHANNEL_MEDIAN_DASH = { 4.5f, 4.5f };

    private final ChartWorkflow chartWorkflow;
    private final OverlayColorPalette colorPalette = new OverlayColorPalette();
    private final List<PlotContext> plots = new ArrayList<>();

    private boolean consumed;
    private String customTitle;
    private TimeAxisMode timeAxisMode = TimeAxisMode.REAL_TIME;

    public ChartBuilder(ChartWorkflow chartWorkflow, TradingChartFactory chartFactory) {
        this.chartWorkflow = Objects.requireNonNull(chartWorkflow, "Chart workflow cannot be null");
        Objects.requireNonNull(chartFactory, "Chart factory cannot be null");
    }

    /**
     * 在配置任何基础图表之前，设置自定义标题。
     *
     * @param title 期望的标题
     * @return 当前构建器
     */
    public ChartBuilder withTitle(String title) {
        this.customTitle = title;
        return this;
    }

    /**
     * 设置图表域轴的时间轴模式。
     *
     * @param timeAxisMode 要应用的时间轴模式
     * @return 当前构建器
     * @since 0.22.2
     */
    public ChartBuilder withTimeAxisMode(TimeAxisMode timeAxisMode) {
        this.timeAxisMode = Objects.requireNonNull(timeAxisMode, "Time axis mode cannot be null");
        return this;
    }

    /**
     * 开始绘制 K 线图（OHLCV）
     *
     * @param series 图表背后的 K 线序列
     * @return 一个可以接受叠加层或终端操作的图表阶段
     */
    public ChartStage withSeries(BarSeries series) {
        Objects.requireNonNull(series, "Series cannot be null");
        validateSeriesHasBars(series);
        ensureBaseNotConfigured();
        PlotContext context = PlotContext.candlestick(series);
        plots.add(context);
        return new PlotStageImpl(context);
    }

    /**
     * 以提供的指标为基础开始绘制折线图。
     *
     * @param indicator 代表基线的指标
     * @return 一个可以接受叠加层或终端操作的图表阶段
     */
    public ChartStage withIndicator(Indicator<Num> indicator) {
        Objects.requireNonNull(indicator, "Indicator cannot be null");
        BarSeries series = requireIndicatorSeries(indicator);
        ensureBaseNotConfigured();
        PlotContext context = PlotContext.indicator(series, indicator);
        plots.add(context);
        return new PlotStageImpl(context);
    }

    private void ensureBaseNotConfigured() {
        if (!plots.isEmpty()) {
            throw new IllegalStateException("A base chart has already been configured for this builder instance.");
        }
    }

    private void validateReadyForTerminal() {
        if (plots.isEmpty()) {
            throw new IllegalStateException("No chart configured. Call withSeries(...) or withIndicator(...) first.");
        }
        if (consumed) {
            throw new IllegalStateException("This builder has already been consumed by a terminal operation.");
        }
        validateChannelOverlays();
    }

    private void markConsumed() {
        this.consumed = true;
    }

    private void validateSeriesHasBars(BarSeries series) {
        if (series.getBarCount() == 0) {
            throw new IllegalArgumentException("Series must contain at least one bar");
        }
    }

    private BarSeries requireIndicatorSeries(Indicator<?> indicator) {
        BarSeries series = indicator.getBarSeries();
        if (series == null) {
            throw new IllegalArgumentException("Indicator " + indicator + " is not attached to a BarSeries");
        }
        validateSeriesHasBars(series);
        return series;
    }

    private static BarSeries snapshotSeries(final BarSeries series) {
        BarSeries resolvedSeries = Objects.requireNonNull(series, "Series cannot be null");
        // 复制窗口及其绝对索引。在锁定区域外构建：
        // 验证过程可能会调用调用者提供的数值生成器。
        BaseBarSeriesBuilder snapshot = resolvedSeries
                .withReadLock(() -> new BaseBarSeriesBuilder().withName(resolvedSeries.getName())
                        .withNumFactory(resolvedSeries.numFactory())
                        .withBars(resolvedSeries.getBarData())
                        .withBeginIndex(Math.max(0, resolvedSeries.getBeginIndex()))
                        .withMaxBarCount(resolvedSeries.getMaximumBarCount()));
        return snapshot.build();
    }

    private void validateChannelOverlays() {
        for (PlotContext plot : plots) {
            Set<Indicator<?>> channelIndicators = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            for (ChannelOverlayContext channelOverlay : plot.channelOverlays) {
                channelIndicators.add(channelOverlay.upperIndicator);
                channelIndicators.add(channelOverlay.lowerIndicator);
                if (channelOverlay.medianIndicator != null) {
                    channelIndicators.add(channelOverlay.medianIndicator);
                }
            }
            EnumSet<PriceChannel.Boundary> boundaries = EnumSet.noneOf(PriceChannel.Boundary.class);
            boolean hasChannelBoundary = false;
            for (OverlayContext overlay : plot.overlays) {
                Indicator<Num> indicator = overlay.indicator;
                if (indicator instanceof ChannelBoundaryIndicator boundaryIndicator) {
                    if (channelIndicators.contains(indicator)) {
                        continue;
                    }
                    hasChannelBoundary = true;
                    boundaries.add(boundaryIndicator.boundary());
                }
            }
            if (hasChannelBoundary && (!boundaries.contains(PriceChannel.Boundary.UPPER)
                    || !boundaries.contains(PriceChannel.Boundary.LOWER))) {
                throw new IllegalStateException(
                        "Channel overlays require both upper and lower boundaries before charting.");
            }
        }
    }

    private StyledOverlayStage addIndicatorOverlay(PlotContext context, Indicator<Num> indicator, OverlayType type) {
        return addIndicatorOverlay(context, indicator, type, false);
    }

    private StyledChannelStage addChannelOverlay(PlotContext context, Indicator<Num> upper, Indicator<Num> median,
            Indicator<Num> lower) {
        Objects.requireNonNull(upper, "Upper boundary indicator cannot be null");
        Objects.requireNonNull(lower, "Lower boundary indicator cannot be null");
        BarSeries upperSeries = requireIndicatorSeries(upper);
        BarSeries lowerSeries = requireIndicatorSeries(lower);
        if (!Objects.equals(upperSeries, lowerSeries)) {
            throw new IllegalArgumentException("Channel boundaries must be attached to the same BarSeries");
        }
        if (median != null && !Objects.equals(upperSeries, requireIndicatorSeries(median))) {
            throw new IllegalArgumentException("Channel median must be attached to the same BarSeries");
        }

        AxisRange combinedRange = AxisRange.forIndicator(upper).merge(AxisRange.forIndicator(lower));
        AxisSlot slot = assignAxis(context, combinedRange, "channel", false);
        if (slot == null) {
            LOG.warn("Skipping channel overlay because its range does not align with existing axes on {} chart.",
                    context.type);
            return new StyledChannelStageImpl(context, null);
        }

        OverlayStyle lineStyle = OverlayStyle.defaultStyle(DEFAULT_CHANNEL_LINE_COLOR);
        lineStyle.setLineWidth(DEFAULT_CHANNEL_LINE_WIDTH);
        lineStyle.setOpacity(DEFAULT_CHANNEL_LINE_OPACITY);

        OverlayStyle medianStyle = OverlayStyle.defaultStyle(DEFAULT_CHANNEL_LINE_COLOR);
        medianStyle.setLineWidth(DEFAULT_CHANNEL_MEDIAN_WIDTH);
        medianStyle.setOpacity(DEFAULT_CHANNEL_MEDIAN_OPACITY);
        medianStyle.setDashPattern(DEFAULT_CHANNEL_MEDIAN_DASH);
        ChannelFillStyle fillStyle = ChannelFillStyle.defaultStyle(DEFAULT_CHANNEL_LINE_COLOR,
                DEFAULT_CHANNEL_FILL_OPACITY);

        OverlayContext upperOverlay = OverlayContext.indicator(OverlayType.INDICATOR, upper, slot, lineStyle, null);
        OverlayContext lowerOverlay = OverlayContext.indicator(OverlayType.INDICATOR, lower, slot, lineStyle, null);
        OverlayContext medianOverlay = median != null
                ? OverlayContext.indicator(OverlayType.INDICATOR, median, slot, medianStyle, null)
                : null;

        context.overlays.add(upperOverlay);
        if (medianOverlay != null) {
            context.overlays.add(medianOverlay);
        }
        context.overlays.add(lowerOverlay);

        ChannelOverlayContext channelContext = new ChannelOverlayContext(upper, lower, median, slot, lineStyle,
                medianStyle, fillStyle);
        context.channelOverlays.add(channelContext);
        return new StyledChannelStageImpl(context, channelContext);
    }

    private StyledOverlayStage addIndicatorOverlay(PlotContext context, Indicator<Num> indicator, OverlayType type,
            boolean preferSecondaryAxis) {
        Objects.requireNonNull(indicator, "Indicator cannot be null");
        AxisSlot slot = assignAxis(context, AxisRange.forIndicator(indicator), indicator.toString(),
                preferSecondaryAxis);
        if (slot == null) {
            LOG.warn("Skipping {} overlay {} because it does not align with existing axes on {} chart.", type,
                    indicator, context.type);
            return new StyledOverlayStageImpl(context, null);
        }
        OverlayContext overlay = OverlayContext.indicator(type, indicator, slot, colorPalette.nextColor(), null);
        context.overlays.add(overlay);
        return new StyledOverlayStageImpl(context, overlay);
    }

    private ChartStage addTradingRecordOverlay(PlotContext context, TradingRecord tradingRecord) {
        Objects.requireNonNull(tradingRecord, "Trading record cannot be null");
        AxisSlot slot = assignAxis(context, AxisRange.forTradingRecord(tradingRecord), "trading-record", false);
        if (slot == null || slot == AxisSlot.SECONDARY) {
            // 交易标记应保留在主要坐标轴上。如果范围不匹配，则直接跳过该标记。
            LOG.warn(
                    "Skipping trading record overlay because its price range does not align with the existing axes on {} chart.",
                    context.type);
            return new PlotStageImpl(context);
        }
        OverlayContext overlay = OverlayContext.tradingRecord(tradingRecord);
        context.overlays.add(overlay);
        return new PlotStageImpl(context);
    }

    private StyledOverlayStage addAnalysisOverlay(PlotContext context, AnalysisCriterion criterion,
            TradingRecord tradingRecord) {
        Objects.requireNonNull(criterion, "Analysis criterion cannot be null");
        Objects.requireNonNull(tradingRecord, "Trading record cannot be null");
        BarSeries series = ensureDomainSeries();
        AnalysisCriterionIndicator indicator = new AnalysisCriterionIndicator(series, criterion, tradingRecord);
        return addIndicatorOverlay(context, indicator, OverlayType.ANALYSIS_CRITERION, true);
    }

    private StyledMarkerStage addHorizontalMarker(PlotContext context, double yValue) {
        HorizontalMarkerContext marker = HorizontalMarkerContext.create(yValue, colorPalette.nextColor());
        context.horizontalMarkers.add(marker);
        return new StyledMarkerStageImpl(context, marker);
    }

    private ChartStage addIndicatorSubChart(Indicator<Num> indicator) {
        BarSeries series = requireIndicatorSeries(indicator);
        PlotContext context = PlotContext.indicator(series, indicator);
        plots.add(context);
        return new PlotStageImpl(context);
    }

    private ChartStage addAnalysisSubChart(AnalysisCriterion criterion, TradingRecord tradingRecord) {
        Objects.requireNonNull(criterion, "Analysis criterion cannot be null");
        Objects.requireNonNull(tradingRecord, "Trading record cannot be null");
        BarSeries series = ensureDomainSeries();
        AnalysisCriterionIndicator indicator = new AnalysisCriterionIndicator(series, criterion, tradingRecord);
        PlotContext context = PlotContext.indicator(series, indicator);
        plots.add(context);
        return new PlotStageImpl(context);
    }

    private ChartStage addTradingRecordSubChart(TradingRecord tradingRecord) {
        Objects.requireNonNull(tradingRecord, "Trading record cannot be null");
        BarSeries series = ensureDomainSeries();
        PlotContext context = PlotContext.trading(series, tradingRecord);
        plots.add(context);
        return new PlotStageImpl(context);
    }

    private AxisSlot assignAxis(PlotContext context, AxisRange candidateRange, String overlayName,
            boolean preferSecondary) {
        AxisAssignment assignment = context.axisModel.assign(candidateRange, preferSecondary);
        if (assignment == AxisAssignment.REJECTED) {
            return null;
        }
        if (assignment == AxisAssignment.SECONDARY && context.type == PlotType.TRADING_RECORD) {
            // 交易记录图表需要具有价格轴，以便价格显示能够清晰地显示标记。
            LOG.warn("Rejecting overlay {} because trading record charts reserve the secondary axis for analysis.",
                    overlayName);
            return null;
        }
        return assignment == AxisAssignment.PRIMARY ? AxisSlot.PRIMARY : AxisSlot.SECONDARY;
    }

    private BarSeries ensureDomainSeries() {
        if (plots.isEmpty()) {
            throw new IllegalStateException(
                    "No shared BarSeries available. Configure a base chart with a BarSeries before adding this element.");
        }
        return plots.get(0).series;
    }

    private ChartDefinition buildDefinition() {
        PlotDefinition base = PlotDefinition.fromContext(plots.get(0));
        List<PlotDefinition> subplots;
        if (plots.size() > 1) {
            List<PlotDefinition> defs = new ArrayList<>();
            for (int i = 1; i < plots.size(); i++) {
                defs.add(PlotDefinition.fromContext(plots.get(i)));
            }
            subplots = Collections.unmodifiableList(defs);
        } else {
            subplots = Collections.emptyList();
        }
        ChartDefinitionMetadata metadata = new ChartDefinitionMetadata(ensureDomainSeries(), customTitle, timeAxisMode);
        return new ChartDefinition(base, subplots, metadata);
    }

    private ChartPlan createPlan() {
        return new ChartPlan(buildDefinition());
    }

    private ChartPlan planForTerminal() {
        validateReadyForTerminal();
        ChartPlan plan = createPlan();
        markConsumed();
        return plan;
    }

    private BarSeries primarySeries() {
        return plots.get(0).series;
    }

    private void displayInternal(String windowTitle) {
        ChartPlan plan = planForTerminal();
        if (windowTitle == null) {
            chartWorkflow.display(plan);
        } else {
            chartWorkflow.display(plan, windowTitle);
        }
    }

    private Optional<Path> saveInternal(String directory, String filename) {
        ChartPlan plan = planForTerminal();
        return chartWorkflow.save(plan, directory, filename);
    }

    private Optional<Path> saveInternal(Path directory, String filename) {
        Objects.requireNonNull(directory, "Directory cannot be null");
        return saveInternal(directory.toString(), filename);
    }

    private Optional<Path> saveInternal(String filename) {
        ChartPlan plan = planForTerminal();
        return chartWorkflow.save(plan, filename);
    }

    private Optional<Path> saveInternal(Path directory) {
        Objects.requireNonNull(directory, "Directory cannot be null");
        ChartPlan plan = planForTerminal();
        return chartWorkflow.save(plan, directory);
    }

    private Optional<Path> saveInternal() {
        ChartPlan plan = planForTerminal();
        return chartWorkflow.save(plan);
    }

    private JFreeChart toChartInternal() {
        ChartPlan plan = planForTerminal();
        return chartWorkflow.render(plan);
    }

    /**
     * 代表活动图表的阶段或子图。中间操作可以添加叠加层或创建子图表。终端操作会消耗构建器。
     */
    public interface ChartStage extends TerminalStage {

        /**
         * 在当前图表上添加了一个指标覆盖层。
         *
         * @param indicator 要在图表上叠加的指标
         * @return 一个用于配置叠加层外观的样式化叠加层阶段
         */
        StyledOverlayStage withIndicatorOverlay(Indicator<Num> indicator);

        /**
         * 在当前图表上添加上下通道边界作为辅助线；
         *
         * @param upper 上限指标
         * @param lower 下限指标
         * @return 用于配置通道外观的样式化通道阶段
         */
        StyledChannelStage withChannelOverlay(Indicator<Num> upper, Indicator<Num> lower);

        /**
         * 在当前图表上添加了上、中、下通道边界作为叠加层。
         *
         * @param upper  上限指标
         * @param median 中位数边界指标
         * @param lower  下限指标
         * @return 用于配置通道外观的样式化通道阶段
         */
        StyledChannelStage withChannelOverlay(Indicator<Num> upper, Indicator<Num> median, Indicator<Num> lower);

        /**
         * 通过包装一个通道指标，增加了上通道边界、中位数通道边界以及下通道边界。
         *
         * @param channelIndicator 该指标提供了通道边界值
         * @return 用于配置通道外观的样式化通道阶段
         */
        StyledChannelStage withChannelOverlay(Indicator<? extends PriceChannel> channelIndicator);

        /**
         * 在当前图表上添加交易记录覆盖层，显示买入/卖出标记。
         *
         * @param tradingRecord 包含买卖信号的交易记录
         * @return 此图表阶段用于进一步配置
         */
        ChartStage withTradingRecordOverlay(TradingRecord tradingRecord);

        /**
         * 在当前图表上添加一个分析指标覆盖层，通常显示在次要轴上。
         *
         * @param criterion     要显示的分析指标
         * @param tradingRecord 用于评估分析指标的交易记录
         * @return 一个用于配置叠加层外观的样式化叠加层阶段
         */
        StyledOverlayStage withAnalysisCriterionOverlay(AnalysisCriterion criterion, TradingRecord tradingRecord);

        /**
         * 使用指标作为基础创建一个新的子图表。
         *
         * @param indicator 用作子图表基础的指标
         * @return 子图的新图表阶段（之前的阶段将不再有效）
         */
        ChartStage withSubChart(Indicator<Num> indicator);

        /**
         * 创建一个新的子图表，显示交易记录。
         *
         * @param tradingRecord 在子图表中显示的交易记录
         * @return 子图的新图表阶段（之前的阶段将不再有效）
         */
        ChartStage withSubChart(TradingRecord tradingRecord);

        /**
         * 创建一个新的子图表，用于显示分析指标。
         *
         * @param criterion     要显示的分析指标
         * @param tradingRecord 用于评估分析指标的交易记录
         * @return 子图的新图表阶段（之前的阶段将不再有效）
         */
        ChartStage withSubChart(AnalysisCriterion criterion, TradingRecord tradingRecord);

        /**
         * 为图表设置自定义标题
         *
         * @param title 所需的图表标题
         * @return 此图表阶段用于进一步配置
         */
        ChartStage withTitle(String title);

        /**
         * 设置图表域轴的时间轴模式。
         *
         * @param timeAxisMode 要应用的时间轴模式
         * @return 此图表阶段用于进一步配置
         * @since 0.22.2
         */
        ChartStage withTimeAxisMode(TimeAxisMode timeAxisMode);

        /**
         * 在指定的Y 轴值处添加一个水平标记（参考线）。 有助于在振荡器上标记关键水平（例如，RSI 50、30、70）或零线（例如，MACD 0）。
         *
         * @param yValue Y 轴上标记应绘制的位置值
         * @return 用于配置标记外观的样式化标记阶段
         */
        StyledMarkerStage withHorizontalMarker(double yValue);
    }

    /**
     * 在添加了支持颜色、线宽等样式调整功能的覆盖层后，阶段立即返回。
     */
    public interface StyledOverlayStage extends ChartStage {

        /**
         * 设置叠加图的线条颜色。
         *
         * @param color 用于叠加线的颜色
         * @return 此样式覆盖阶段用于方法链连接
         */
        StyledOverlayStage withLineColor(Color color);

        /**
         * 设置叠加图的线宽。
         *
         * @param width 像素级的线宽（必须大于 0.05）
         * @return 此样式覆盖阶段用于方法链连接
         * @throws IllegalArgumentException 如果宽度小于或等于 0.05
         */
        StyledOverlayStage withLineWidth(float width);

        /**
         * 控制叠加图是否应在 NaN（缺失）值之间连接。
         *
         * @param connectAcrossNaN 如果为 true，则将在 NaN 间隔中连接有效值；如果为 false，则将其分割为独立的段。
         * @return 此样式覆盖阶段用于方法链连接
         */
        StyledOverlayStage withConnectAcrossNaN(boolean connectAcrossNaN);

        /**
         * 为叠加图设置一个自定义标签，该标签将用于图表图例和轴标签中。
         *
         * @param label 自定义标签文本
         * @return 此样式覆盖阶段用于方法链连接
         */
        StyledOverlayStage withLabel(String label);

        /**
         * 设置覆盖层的不透明度。
         *
         * @param opacity 不透明度值在 0.0（完全透明）到 1.0（完全不透明）之间
         * @return 此样式覆盖阶段用于方法链连接
         * @throws IllegalArgumentException 透明度是否在[0.0, 1.0]范围内
         */
        StyledOverlayStage withOpacity(float opacity);
    }

    /**
     * 在添加了水平标记后，界面立即返回，该标记支持对样式进行微调，例如颜色、线宽和不透明度等。
     */
    public interface StyledMarkerStage extends ChartStage {

        /**
         * 设置标记的线条颜色
         *
         * @param color 用于标记线的颜色。
         * @return 此方法链使用的标记阶段。
         */
        StyledMarkerStage withLineColor(Color color);

        /**
         * 设置标记的线条宽度
         *
         * @param width 像素级的线宽（必须大于 0.05）
         * @return 此方法链使用的标记阶段。
         * @throws IllegalArgumentException 如果宽度小于或等于 0.05
         */
        StyledMarkerStage withLineWidth(float width);

        /**
         * 设置标记的不透明度。
         *
         * @param opacity 不透明度值在 0.0（完全透明）到 1.0（完全不透明）之间
         * @return 此方法链使用的标记阶段。
         * @throws IllegalArgumentException 透明度是否在[0.0, 1.0]范围内
         */
        StyledMarkerStage withOpacity(float opacity);
    }

    /**
     * 终端操作会消耗构建器，类似于 Java 流。一旦调用了终端操作，构建器就不能再次使用。
     */
    public interface TerminalStage {

        /**
         * 在新窗口中显示图表，使用默认标题。
         */
        void display();

        /**
         * 在带有自定义标题的新窗口中显示该图表。
         *
         * @param windowTitle 图表窗口的标题
         */
        void display(String windowTitle);

        /**
         * 将图表保存到默认位置，并返回保存文件的路径。
         *
         * @return 一个可选的参数，包含保存的图表文件的路径，如果保存失败，则为空
         */
        Optional<Path> save();

        /**
         * 将图表保存到指定文件名的默认目录中。
         *
         * @param filename 要保存的文件的名称
         * @return 一个可选的参数，包含保存的图表文件的路径，如果保存失败，则为空
         */
        Optional<Path> save(String filename);

        /**
         * 将图表保存到指定的目录中，使用指定的文件名。
         *
         * @param directory 要保存图表所在的目录
         * @param filename  要保存的文件的名称
         * @return 一个可选的参数，包含保存的图表文件的路径，如果保存失败，则为空
         */
        Optional<Path> save(Path directory, String filename);

        /**
         * 将图表保存到指定的目录中，使用指定的文件名。
         *
         * @param directory 图表保存的目录路径
         * @param filename  要保存的文件的名称
         * @return 一个可选的参数，包含保存的图表文件的路径，如果保存失败，则为空
         */
        Optional<Path> save(String directory, String filename);

        /**
         * 将图表保存到指定的目录中，文件名由系统自动生成。
         *
         * @param directory 要保存图表所在的目录
         * @return 一个可选的参数，包含保存的图表文件的路径，如果保存失败，则为空
         */
        Optional<Path> save(Path directory);

        /**
         * 构建并返回 JFreeChart 实例，但不显示或保存它。
         *
         * @return 构建的 JFreeChart
         */
        JFreeChart toChart();

        /**
         * 构建并返回 ChartPlan，但不进行渲染。适用于程序化检查或自定义渲染。使用 {@link ChartPlan#context()} 或
         * {@link ChartPlan#metadata()} 来检查共享设置。
         *
         * @return 构建的 ChartPlan
         */
        ChartPlan toPlan();
    }

    private class PlotStageImpl implements ChartStage {

        private final PlotContext context;
        private boolean acceptingCommands = true;

        private PlotStageImpl(PlotContext context) {
            this.context = context;
        }

        protected void ensureActive() {
            if (!acceptingCommands) {
                throw new IllegalStateException(
                        "This chart stage is no longer active. Continue from the stage returned by withSubChart().");
            }
        }

        @Override
        public StyledOverlayStage withIndicatorOverlay(Indicator<Num> indicator) {
            ensureActive();
            return addIndicatorOverlay(context, indicator, OverlayType.INDICATOR);
        }

        @Override
        public StyledChannelStage withChannelOverlay(Indicator<Num> upper, Indicator<Num> lower) {
            ensureActive();
            return addChannelOverlay(context, upper, null, lower);
        }

        @Override
        public StyledChannelStage withChannelOverlay(Indicator<Num> upper, Indicator<Num> median,
                Indicator<Num> lower) {
            ensureActive();
            return addChannelOverlay(context, upper, median, lower);
        }

        @Override
        public StyledChannelStage withChannelOverlay(Indicator<? extends PriceChannel> channelIndicator) {
            ensureActive();
            Objects.requireNonNull(channelIndicator, "Channel indicator cannot be null");
            ChannelBoundaryIndicator upper = new ChannelBoundaryIndicator(channelIndicator,
                    PriceChannel.Boundary.UPPER);
            ChannelBoundaryIndicator median = new ChannelBoundaryIndicator(channelIndicator,
                    PriceChannel.Boundary.MEDIAN);
            ChannelBoundaryIndicator lower = new ChannelBoundaryIndicator(channelIndicator,
                    PriceChannel.Boundary.LOWER);
            return addChannelOverlay(context, upper, median, lower);
        }

        @Override
        public ChartStage withTradingRecordOverlay(TradingRecord tradingRecord) {
            ensureActive();
            return addTradingRecordOverlay(context, tradingRecord);
        }

        @Override
        public StyledOverlayStage withAnalysisCriterionOverlay(AnalysisCriterion criterion,
                TradingRecord tradingRecord) {
            ensureActive();
            return addAnalysisOverlay(context, criterion, tradingRecord);
        }

        @Override
        public ChartStage withSubChart(Indicator<Num> indicator) {
            ensureActive();
            acceptingCommands = false;
            return addIndicatorSubChart(indicator);
        }

        @Override
        public ChartStage withSubChart(TradingRecord tradingRecord) {
            ensureActive();
            acceptingCommands = false;
            return addTradingRecordSubChart(tradingRecord);
        }

        @Override
        public ChartStage withSubChart(AnalysisCriterion criterion, TradingRecord tradingRecord) {
            ensureActive();
            acceptingCommands = false;
            return addAnalysisSubChart(criterion, tradingRecord);
        }

        @Override
        public ChartStage withTitle(String title) {
            ensureActive();
            customTitle = title;
            return this;
        }

        @Override
        public ChartStage withTimeAxisMode(TimeAxisMode timeAxisMode) {
            ensureActive();
            ChartBuilder.this.withTimeAxisMode(timeAxisMode);
            return this;
        }

        @Override
        public StyledMarkerStage withHorizontalMarker(double yValue) {
            ensureActive();
            return addHorizontalMarker(context, yValue);
        }

        @Override
        public void display() {
            ensureActive();
            acceptingCommands = false;
            displayInternal(null);
        }

        @Override
        public void display(String windowTitle) {
            ensureActive();
            acceptingCommands = false;
            displayInternal(windowTitle);
        }

        @Override
        public Optional<Path> save() {
            ensureActive();
            acceptingCommands = false;
            return saveInternal();
        }

        @Override
        public Optional<Path> save(String filename) {
            ensureActive();
            acceptingCommands = false;
            return saveInternal(filename);
        }

        @Override
        public Optional<Path> save(Path directory, String filename) {
            ensureActive();
            acceptingCommands = false;
            return saveInternal(directory, filename);
        }

        @Override
        public Optional<Path> save(String directory, String filename) {
            ensureActive();
            acceptingCommands = false;
            return saveInternal(directory, filename);
        }

        @Override
        public Optional<Path> save(Path directory) {
            ensureActive();
            acceptingCommands = false;
            return saveInternal(directory);
        }

        @Override
        public JFreeChart toChart() {
            ensureActive();
            acceptingCommands = false;
            return toChartInternal();
        }

        @Override
        public ChartPlan toPlan() {
            ensureActive();
            acceptingCommands = false;
            return planForTerminal();
        }
    }

    private final class StyledOverlayStageImpl extends PlotStageImpl implements StyledOverlayStage {

        private final OverlayContext overlay;

        private StyledOverlayStageImpl(PlotContext context, OverlayContext overlay) {
            super(context);
            this.overlay = overlay;
        }

        @Override
        public StyledOverlayStage withLineColor(Color color) {
            ensureOverlay();
            overlay.style.setColor(color);
            return this;
        }

        @Override
        public StyledOverlayStage withLineWidth(float width) {
            ensureOverlay();
            overlay.style.setLineWidth(width);
            return this;
        }

        @Override
        public StyledOverlayStage withConnectAcrossNaN(boolean connectAcrossNaN) {
            ensureOverlay();
            overlay.style.setConnectGaps(connectAcrossNaN);
            return this;
        }

        @Override
        public StyledOverlayStage withLabel(String label) {
            ensureOverlay();
            overlay.setLabel(label);
            return this;
        }

        @Override
        public StyledOverlayStage withOpacity(float opacity) {
            ensureOverlay();
            overlay.style.setOpacity(opacity);
            return this;
        }

        private void ensureOverlay() {
            if (overlay == null) {
                throw new IllegalStateException(
                        "Cannot style overlay because the previous overlay request was rejected due to axis incompatibility.");
            }
        }
    }

    private final class StyledChannelStageImpl extends PlotStageImpl implements StyledChannelStage {

        private final ChannelOverlayContext channelOverlay;

        private StyledChannelStageImpl(PlotContext context, ChannelOverlayContext channelOverlay) {
            super(context);
            this.channelOverlay = channelOverlay;
        }

        @Override
        public StyledChannelStage withLineColor(Color color) {
            ensureChannel();
            channelOverlay.setLineColor(color);
            return this;
        }

        @Override
        public StyledChannelStage withLineWidth(float width) {
            ensureChannel();
            channelOverlay.setLineWidth(width);
            return this;
        }

        @Override
        public StyledChannelStage withOpacity(float opacity) {
            ensureChannel();
            channelOverlay.setLineOpacity(opacity);
            return this;
        }

        @Override
        public StyledChannelStage withFillColor(Color color) {
            ensureChannel();
            channelOverlay.setFillColor(color);
            return this;
        }

        @Override
        public StyledChannelStage withFillOpacity(float opacity) {
            ensureChannel();
            channelOverlay.setFillOpacity(opacity);
            return this;
        }

        private void ensureChannel() {
            if (channelOverlay == null) {
                throw new IllegalStateException(
                        "Cannot style channel overlay because the previous channel request was rejected due to axis incompatibility.");
            }
        }
    }

    private final class StyledMarkerStageImpl extends PlotStageImpl implements StyledMarkerStage {

        private final HorizontalMarkerContext marker;

        private StyledMarkerStageImpl(PlotContext context, HorizontalMarkerContext marker) {
            super(context);
            this.marker = marker;
        }

        @Override
        public StyledMarkerStage withLineColor(Color color) {
            ensureActive();
            marker.style.setColor(color);
            return this;
        }

        @Override
        public StyledMarkerStage withLineWidth(float width) {
            ensureActive();
            marker.style.setLineWidth(width);
            return this;
        }

        @Override
        public StyledMarkerStage withOpacity(float opacity) {
            ensureActive();
            marker.style.setOpacity(opacity);
            return this;
        }
    }

    private static final class PlotContext {
        private final PlotType type;
        private final BarSeries series;
        private final Indicator<Num> baseIndicator;
        private final TradingRecord tradingRecord;
        private final AxisModel axisModel;
        private final List<OverlayContext> overlays = new ArrayList<>();
        private final List<ChannelOverlayContext> channelOverlays = new ArrayList<>();
        private final List<HorizontalMarkerContext> horizontalMarkers = new ArrayList<>();

        private PlotContext(PlotType type, BarSeries series, Indicator<Num> baseIndicator, TradingRecord tradingRecord,
                AxisModel axisModel) {
            this.type = type;
            this.series = series;
            this.baseIndicator = baseIndicator;
            this.tradingRecord = tradingRecord;
            this.axisModel = axisModel;
        }

        static PlotContext candlestick(BarSeries series) {
            AxisModel axisModel = new AxisModel(AxisRange.forSeries(series));
            return new PlotContext(PlotType.CANDLESTICK, series, null, null, axisModel);
        }

        static PlotContext indicator(BarSeries series, Indicator<Num> indicator) {
            AxisModel axisModel = new AxisModel(AxisRange.forIndicator(indicator));
            return new PlotContext(PlotType.INDICATOR, series, indicator, null, axisModel);
        }

        static PlotContext trading(BarSeries series, TradingRecord tradingRecord) {
            AxisRange range = AxisRange.forTradingRecord(tradingRecord);
            if (!range.isValid()) {
                range = AxisRange.forSeries(series);
            }
            AxisModel axisModel = new AxisModel(range);
            return new PlotContext(PlotType.TRADING_RECORD, series, new ClosePriceIndicator(series), tradingRecord,
                    axisModel);
        }
    }

    /**
     * 不可变的完整图表定义，包括基础图表、子图表和元数据。此类在内部用于表示渲染前的图表结构。
     */
    public static final class ChartDefinition {
        private final PlotDefinition basePlot;
        private final List<PlotDefinition> subplots;
        private final ChartDefinitionMetadata metadata;

        ChartDefinition(PlotDefinition basePlot, List<PlotDefinition> subplots, ChartDefinitionMetadata metadata) {
            this.basePlot = basePlot;
            this.subplots = List.copyOf(subplots);
            this.metadata = Objects.requireNonNull(metadata, "Chart metadata cannot be null");
        }

        /**
         * 返回基础图表定义。
         *
         * @return 基础图表定义
         */
        public PlotDefinition basePlot() {
            return basePlot;
        }

        /**
         * 返回不可修改的子图定义列表。
         *
         * @return 子图定义列表
         */
        public List<PlotDefinition> subplots() {
            return List.copyOf(subplots);
        }

        /**
         * 返回图表元数据（标题、领域系列、时间轴模式）。
         *
         * @return 图表元数据
         * @since 0.22.2
         */
        public ChartDefinitionMetadata metadata() {
            return metadata;
        }

        /**
         * 返回图表标题，如果未设置自定义标题，则返回 null。
         *
         * @return 图表标题，或空标题
         */
        public String title() {
            return metadata.title();
        }

        /**
         * 返回图表的共享域序列。
         *
         * @return 域名系列
         * @since 0.22.2
         */
        public BarSeries domainSeries() {
            return metadata.domainSeries();
        }

        /**
         * 返回图表域轴的时间轴模式
         *
         * @return 时间轴模式
         * @since 0.22.2
         */
        public TimeAxisMode timeAxisMode() {
            return metadata.timeAxisMode();
        }
    }

    /**
     * 关于图表定义的元数据，包括共享的域系列和时间轴配置。
     *
     * @since 0.22.2
     */
    public static final class ChartDefinitionMetadata {
        private final BarSeries domainSeries;
        private final String title;
        private final TimeAxisMode timeAxisMode;

        ChartDefinitionMetadata(BarSeries domainSeries, String title, TimeAxisMode timeAxisMode) {
            this.domainSeries = snapshotSeries(Objects.requireNonNull(domainSeries, "Domain series cannot be null"));
            this.title = title;
            this.timeAxisMode = Objects.requireNonNull(timeAxisMode, "Time axis mode cannot be null");
        }

        public BarSeries domainSeries() {
            return snapshotSeries(domainSeries);
        }

        public String title() {
            return title;
        }

        public TimeAxisMode timeAxisMode() {
            return timeAxisMode;
        }
    }

    /**
     * 图表中单个图面的不可更改定义，包括其类型、数据系列、基础指标（如适用）、交易记录（如适用）以及叠加层。
     */
    public static final class PlotDefinition {
        private final PlotType type;
        private final BarSeries series;
        private final BarSeries sourceSeries;
        private final Indicator<Num> baseIndicator;
        private final TradingRecord tradingRecord;
        private final List<OverlayDefinition> overlays;
        private final List<ChannelOverlayDefinition> channelOverlays;
        private final List<HorizontalMarkerDefinition> horizontalMarkers;

        private PlotDefinition(PlotType type, BarSeries series, Indicator<Num> baseIndicator,
                TradingRecord tradingRecord, List<OverlayDefinition> overlays,
                List<ChannelOverlayDefinition> channelOverlays, List<HorizontalMarkerDefinition> horizontalMarkers) {
            this.type = type;
            this.sourceSeries = Objects.requireNonNull(series, "Plot series cannot be null");
            this.series = snapshotSeries(sourceSeries);
            this.baseIndicator = baseIndicator;
            this.tradingRecord = tradingRecord;
            this.overlays = List.copyOf(overlays);
            this.channelOverlays = List.copyOf(channelOverlays);
            this.horizontalMarkers = List.copyOf(horizontalMarkers);
        }

        static PlotDefinition fromContext(PlotContext context) {
            List<OverlayDefinition> overlayDefinitions = new ArrayList<>();
            for (OverlayContext overlayContext : context.overlays) {
                overlayDefinitions.add(OverlayDefinition.fromContext(overlayContext));
            }
            List<ChannelOverlayDefinition> channelDefinitions = new ArrayList<>();
            for (ChannelOverlayContext channelContext : context.channelOverlays) {
                channelDefinitions.add(ChannelOverlayDefinition.fromContext(channelContext));
            }
            List<HorizontalMarkerDefinition> markerDefinitions = new ArrayList<>();
            for (HorizontalMarkerContext markerContext : context.horizontalMarkers) {
                markerDefinitions.add(HorizontalMarkerDefinition.fromContext(markerContext));
            }
            return new PlotDefinition(context.type, context.series, context.baseIndicator, context.tradingRecord,
                    Collections.unmodifiableList(overlayDefinitions), Collections.unmodifiableList(channelDefinitions),
                    Collections.unmodifiableList(markerDefinitions));
        }

        /**
         * 返回此图表的类型。
         *
         * @return 图表类型
         */
        public PlotType type() {
            return type;
        }

        /**
         * 返回支持此图表的 K 线序列数据。
         *
         * @return K 线序列
         */
        public BarSeries series() {
            return snapshotSeries(series);
        }

        /**
         * 检查是否有一系列数据满足该图表中捕获的 K 线件。相同来源的只读视图也会匹配；实时来源不会暴露出来。
         *
         * @param candidate 要比较的序列
         * @return 是否两个指标都引用相同的来源
         * @since 0.27.1
         */
        public boolean hasSameSource(BarSeries candidate) {
            return IndicatorUtils.isSameSeries(sourceSeries, candidate);
        }

        /**
         * 检查是否还有其他图表捕获来自同一来源的 K 线。
         *
         * @param candidate 用于比较的图表
         * @return 两个图表是否指向同一来源
         * @since 0.27.1
         */
        public boolean hasSameSource(PlotDefinition candidate) {
            return candidate != null && hasSameSource(candidate.sourceSeries);
        }

        /**
         * 返回此图表的基准指标，如果这是 K 线图或交易记录图表，则返回 null。
         *
         * @return 基础指标，或空值
         */
        public Indicator<Num> baseIndicator() {
            return baseIndicator;
        }

        /**
         * 返回该图表的交易记录，如果这不是一个交易记录图表，则返回空。
         *
         * @return 交易记录，或空白记录
         */
        public TradingRecord tradingRecord() {
            return tradingRecord;
        }

        /**
         * 为该图表返回一个不可修改的叠加定义列表。
         *
         * @return 叠加图定义列表
         */
        public List<OverlayDefinition> overlays() {
            return List.copyOf(overlays);
        }

        /**
         * 返回此图对应的不可变通道叠加定义列表。
         *
         * @return 通道叠加定义列表
         */
        public List<ChannelOverlayDefinition> channelOverlays() {
            return List.copyOf(channelOverlays);
        }

        /**
         * 返回一个不可修改的横向标记定义列表，用于此图表。
         *
         * @return 水平标记定义的列表
         */
        public List<HorizontalMarkerDefinition> horizontalMarkers() {
            return List.copyOf(horizontalMarkers);
        }
    }

    /**
     * 在添加了支持对通道线和成交进行样式化的通道覆盖层之后，阶段返回。
     */
    public interface StyledChannelStage extends ChartStage {

        /**
         * 设置通道边界的线条颜色。
         *
         * @param color 用于通道线的颜色
         * @return 此样式通道阶段用于方法链连接
         */
        StyledChannelStage withLineColor(Color color);

        /**
         * 设置通道边界的线条宽度。
         *
         * @param width 像素级的线宽（必须大于 0.05）
         * @return 此样式通道阶段用于方法链连接
         * @throws IllegalArgumentException 如果宽度小于或等于 0.05
         */
        StyledChannelStage withLineWidth(float width);

        /**
         * 设置通道边界线的不透明度。
         *
         * @param opacity 不透明度值在 0.0（完全透明）到 1.0（完全不透明）之间
         * @return 此样式通道阶段用于方法链连接
         * @throws IllegalArgumentException 透明度是否在[0.0, 1.0]范围内
         */
        StyledChannelStage withOpacity(float opacity);

        /**
         * 为通道内部设置填充颜色。
         *
         * @param color 用于通道填充的颜色
         * @return 此样式通道阶段用于方法链连接
         */
        StyledChannelStage withFillColor(Color color);

        /**
         * 设置通道成交的不透明度。
         *
         * @param opacity 不透明度值在 0.0（完全透明）到 1.0（完全不透明）之间
         * @return 此样式通道阶段用于方法链连接
         * @throws IllegalArgumentException 透明度是否在[0.0, 1.0]范围内
         */
        StyledChannelStage withFillOpacity(float opacity);
    }

    /**
     * 上下边界之间通道覆盖成交的不可变定义。
     */
    public static final class ChannelOverlayDefinition {
        private final Indicator<Num> upper;
        private final Indicator<Num> lower;
        private final AxisSlot axisSlot;
        private final Color fillColor;
        private final float fillOpacity;

        private ChannelOverlayDefinition(Indicator<Num> upper, Indicator<Num> lower, AxisSlot axisSlot, Color fillColor,
                float fillOpacity) {
            this.upper = upper;
            this.lower = lower;
            this.axisSlot = axisSlot;
            this.fillColor = fillColor;
            this.fillOpacity = fillOpacity;
        }

        static ChannelOverlayDefinition fromContext(ChannelOverlayContext context) {
            return new ChannelOverlayDefinition(context.upperIndicator, context.lowerIndicator, context.axisSlot,
                    context.fillStyle.color(), context.fillStyle.opacity());
        }

        /**
         * 返回上边界指标。
         *
         * @return 上限指标
         */
        public Indicator<Num> upper() {
            return upper;
        }

        /**
         * 返回下边界指标。
         *
         * @return 下限指标
         */
        public Indicator<Num> lower() {
            return lower;
        }

        /**
         * 返回通道成交在哪个轴上显示。
         *
         * @return 轴位槽
         */
        public AxisSlot axisSlot() {
            return axisSlot;
        }

        /**
         * 返回通道内部的基础填充颜色
         *
         * @return 填充颜色
         */
        public Color fillColor() {
            return fillColor;
        }

        /**
         * 返回通道成交的不透明度。
         *
         * @return 填充不透明度
         */
        public float fillOpacity() {
            return fillOpacity;
        }
    }

    /**
     * 在图表上定义覆盖层时不可更改的要素，包括其类型、数据源、轴分配、样式和标签。
     */
    public static final class OverlayDefinition {
        private final OverlayType type;
        private final Indicator<Num> indicator;
        private final TradingRecord tradingRecord;
        private final AxisSlot axisSlot;
        private final OverlayStyle style;
        private final String label;

        private OverlayDefinition(OverlayType type, Indicator<Num> indicator, TradingRecord tradingRecord,
                AxisSlot axisSlot, OverlayStyle style, String label) {
            this.type = type;
            this.indicator = indicator;
            this.tradingRecord = tradingRecord;
            this.axisSlot = axisSlot;
            this.style = style == null ? null : style.copy();
            this.label = label;
        }

        static OverlayDefinition fromContext(OverlayContext context) {
            return new OverlayDefinition(context.type, context.indicator, context.tradingRecord, context.axisSlot,
                    context.style, context.label);
        }

        /**
         * 返回此叠加图的类型。
         *
         * @return 覆盖类型
         */
        public OverlayType type() {
            return type;
        }

        /**
         * 返回此覆盖层的指标，如果这是交易记录覆盖层，则返回空。
         *
         * @return 该指标，或空值
         */
        public Indicator<Num> indicator() {
            return indicator;
        }

        /**
         * 返回该覆盖层的交易记录，如果这不是一个交易记录覆盖层，则返回空。
         *
         * @return 交易记录，或空白记录
         */
        public TradingRecord tradingRecord() {
            return tradingRecord;
        }

        /**
         * 返回该叠加层显示的轴位置（主要或次要）。
         *
         * @return 轴位槽
         */
        public AxisSlot axisSlot() {
            return axisSlot;
        }

        /**
         * 返回此覆盖层的样式信息。
         *
         * @return 叠加样式
         */
        public OverlayStyle style() {
            return style == null ? null : style.copy();
        }

        /**
         * 返回此覆盖层的标签，如果没有设置自定义标签，则返回空。
         *
         * @return 覆盖标签，或空值
         */
        public String label() {
            return label;
        }
    }

    private static final class ChannelOverlayContext {
        private final Indicator<Num> upperIndicator;
        private final Indicator<Num> lowerIndicator;
        private final Indicator<Num> medianIndicator;
        private final AxisSlot axisSlot;
        private final OverlayStyle lineStyle;
        private final OverlayStyle medianStyle;
        private final ChannelFillStyle fillStyle;
        private boolean fillColorCustom;

        private ChannelOverlayContext(Indicator<Num> upperIndicator, Indicator<Num> lowerIndicator,
                Indicator<Num> medianIndicator, AxisSlot axisSlot, OverlayStyle lineStyle, OverlayStyle medianStyle,
                ChannelFillStyle fillStyle) {
            this.upperIndicator = upperIndicator;
            this.lowerIndicator = lowerIndicator;
            this.medianIndicator = medianIndicator;
            this.axisSlot = axisSlot;
            this.lineStyle = lineStyle;
            this.medianStyle = medianStyle;
            this.fillStyle = fillStyle;
        }

        private void setLineColor(Color color) {
            lineStyle.setColor(color);
            medianStyle.setColor(color);
            if (!fillColorCustom) {
                fillStyle.setColor(color);
            }
        }

        private void setLineWidth(float width) {
            lineStyle.setLineWidth(width);
            medianStyle.setLineWidth(width);
        }

        private void setLineOpacity(float opacity) {
            lineStyle.setOpacity(opacity);
            medianStyle.setOpacity(opacity);
        }

        private void setFillColor(Color color) {
            fillStyle.setColor(color);
            fillColorCustom = true;
        }

        private void setFillOpacity(float opacity) {
            fillStyle.setOpacity(opacity);
        }
    }

    private static final class OverlayContext {
        private final OverlayType type;
        private final Indicator<Num> indicator;
        private final TradingRecord tradingRecord;
        private final AxisSlot axisSlot;
        private final OverlayStyle style;
        private String label;

        private OverlayContext(OverlayType type, Indicator<Num> indicator, TradingRecord tradingRecord,
                AxisSlot axisSlot, OverlayStyle style, String label) {
            this.type = type;
            this.indicator = indicator;
            this.tradingRecord = tradingRecord;
            this.axisSlot = axisSlot;
            this.style = style;
            this.label = label;
        }

        static OverlayContext indicator(OverlayType type, Indicator<Num> indicator, AxisSlot axis, Color defaultColor,
                String label) {
            return new OverlayContext(type, indicator, null, axis, OverlayStyle.defaultStyle(defaultColor), label);
        }

        static OverlayContext indicator(OverlayType type, Indicator<Num> indicator, AxisSlot axis, OverlayStyle style,
                String label) {
            return new OverlayContext(type, indicator, null, axis, style, label);
        }

        static OverlayContext tradingRecord(TradingRecord tradingRecord) {
            return new OverlayContext(OverlayType.TRADING_RECORD, null, tradingRecord, AxisSlot.PRIMARY,
                    OverlayStyle.defaultStyle(Color.LIGHT_GRAY), null);
        }

        void setLabel(String label) {
            this.label = label;
        }
    }

    /**
     * 图中水平标记（参考线）的不可变定义，包括其Y 轴数值和样式。
     */
    public static final class HorizontalMarkerDefinition {
        private final double yValue;
        private final OverlayStyle style;

        private HorizontalMarkerDefinition(double yValue, OverlayStyle style) {
            this.yValue = yValue;
            this.style = style == null ? null : style.copy();
        }

        static HorizontalMarkerDefinition fromContext(HorizontalMarkerContext context) {
            return new HorizontalMarkerDefinition(context.yValue, context.style);
        }

        /**
         * 返回Y 轴的值，即标记应绘制的位置。
         *
         * @return Y 轴数值
         */
        public double yValue() {
            return yValue;
        }

        /**
         * 返回此标记的风格配置。
         *
         * @return 标记样式
         */
        public OverlayStyle style() {
            return style == null ? null : style.copy();
        }
    }

    private static final class HorizontalMarkerContext {
        private final double yValue;
        private final OverlayStyle style;

        private HorizontalMarkerContext(double yValue, OverlayStyle style) {
            this.yValue = yValue;
            this.style = style;
        }

        static HorizontalMarkerContext create(double yValue, Color defaultColor) {
            return new HorizontalMarkerContext(yValue, OverlayStyle.defaultStyle(defaultColor));
        }
    }

    /**
     * 可以在图表中显示的图表类型。
     */
    public enum PlotType {
        /** 一个显示价格 K 线的 K 线图（OHLCV 图表） */
        CANDLESTICK,
        /** 显示指标的折线图。 */
        INDICATOR,
        /** 一个显示交易记录的图表，其中包含买入/卖出标记。 */
        TRADING_RECORD
    }

    /**
     * 可以添加到图表中的叠加层类型
     */
    public enum OverlayType {
        /** 一个以线条形式显示的指标覆盖层。 */
        INDICATOR,
        /** 显示买卖标记的交易记录叠加层。 */
        TRADING_RECORD,
        /** 一种分析指标叠加图，通常显示在次要轴上。 */
        ANALYSIS_CRITERION
    }

    /**
     * 可以显示叠加层的轴位
     */
    public enum AxisSlot {
        /** 主要的（左侧）Y 轴 */
        PRIMARY,
        /** 次要（右侧）Y 轴。 */
        SECONDARY
    }

    private enum AxisAssignment {
        PRIMARY, SECONDARY, REJECTED
    }

    private static final class AxisModel {
        private AxisRange primary;
        private AxisRange secondary;

        private AxisModel(AxisRange primary) {
            this.primary = primary;
        }

        AxisAssignment assign(AxisRange candidate, boolean preferSecondary) {
            AxisRange normalizedCandidate = candidate != null ? candidate : new AxisRange(Double.NaN, Double.NaN);
            if (preferSecondary) {
                AxisAssignment secondaryAssignment = assignToSecondary(normalizedCandidate);
                if (secondaryAssignment == AxisAssignment.SECONDARY) {
                    return AxisAssignment.SECONDARY;
                }
            }
            if (primary == null) {
                primary = normalizedCandidate;
                return AxisAssignment.PRIMARY;
            }
            if (!normalizedCandidate.isValid() || !primary.isValid() || primary.overlaps(normalizedCandidate)) {
                primary = primary.merge(normalizedCandidate);
                return AxisAssignment.PRIMARY;
            }
            AxisAssignment secondaryAssignment = assignToSecondary(normalizedCandidate);
            if (secondaryAssignment == AxisAssignment.SECONDARY) {
                return AxisAssignment.SECONDARY;
            }
            return AxisAssignment.REJECTED;
        }

        private AxisAssignment assignToSecondary(AxisRange candidate) {
            if (secondary == null || !secondary.isValid()) {
                secondary = candidate;
                return AxisAssignment.SECONDARY;
            }
            if (candidate == null || !candidate.isValid()) {
                return AxisAssignment.SECONDARY;
            }
            if (secondary.overlaps(candidate)) {
                secondary = secondary.merge(candidate);
                return AxisAssignment.SECONDARY;
            }
            return AxisAssignment.REJECTED;
        }
    }

    private static final class AxisRange {
        private final double min;
        private final double max;

        private AxisRange(double min, double max) {
            this.min = min;
            this.max = max;
        }

        static AxisRange forSeries(BarSeries series) {
            double min = Double.POSITIVE_INFINITY;
            double max = Double.NEGATIVE_INFINITY;
            for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
                Bar bar = series.getBar(i);
                min = Math.min(min, bar.getLowPrice().doubleValue());
                max = Math.max(max, bar.getHighPrice().doubleValue());
            }
            return new AxisRange(min, max);
        }

        static AxisRange forIndicator(Indicator<Num> indicator) {
            BarSeries series = indicator.getBarSeries();
            if (series == null || series.getBarCount() == 0) {
                return new AxisRange(Double.NaN, Double.NaN);
            }
            double min = Double.POSITIVE_INFINITY;
            double max = Double.NEGATIVE_INFINITY;
            for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
                Num value = indicator.getValue(i);
                if (Num.isNaNOrNull(value)) {
                    continue;
                }
                double v = value.doubleValue();
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
            return new AxisRange(min, max);
        }

        static AxisRange forTradingRecord(TradingRecord tradingRecord) {
            double min = Double.POSITIVE_INFINITY;
            double max = Double.NEGATIVE_INFINITY;
            for (Trade trade : tradingRecord.getTrades()) {
                if (Num.isNaNOrNull(trade.getPricePerAsset())) {
                    continue;
                }
                double price = trade.getPricePerAsset().doubleValue();
                min = Math.min(min, price);
                max = Math.max(max, price);
            }
            if (min == Double.POSITIVE_INFINITY || max == Double.NEGATIVE_INFINITY) {
                return new AxisRange(Double.NaN, Double.NaN);
            }
            return new AxisRange(min, max);
        }

        boolean isValid() {
            return !Double.isNaN(min) && !Double.isNaN(max) && min != Double.POSITIVE_INFINITY
                    && max != Double.NEGATIVE_INFINITY;
        }

        boolean overlaps(AxisRange other) {
            if (other == null || !other.isValid() || !isValid()) {
                return true;
            }
            return this.max >= other.min && other.max >= this.min;
        }

        AxisRange merge(AxisRange other) {
            if (other == null || !other.isValid()) {
                return this;
            }
            if (!isValid()) {
                return other;
            }
            return new AxisRange(Math.min(this.min, other.min), Math.max(this.max, other.max));
        }
    }

    /**
     * 图表覆盖层的可变风格配置，包括颜色、线宽、间隙连接行为以及不透明度等参数。
     */
    public static final class OverlayStyle {
        private Color color;
        private float lineWidth;
        private boolean connectGaps;
        private float opacity;
        private float[] dashPattern;

        private OverlayStyle(Color color, float lineWidth, boolean connectGaps, float opacity, float[] dashPattern) {
            this.color = color;
            this.lineWidth = lineWidth;
            this.connectGaps = connectGaps;
            this.opacity = opacity;
            this.dashPattern = dashPattern == null ? null : dashPattern.clone();
        }

        static OverlayStyle defaultStyle(Color color) {
            return new OverlayStyle(color, 1.6f, false, 1.0f, null);
        }

        /**
         * 返回叠加线的颜色。
         *
         * @return 线条颜色
         */
        public Color color() {
            return color;
        }

        /**
         * 返回线条的像素宽度。
         *
         * @return 线条宽度
         */
        public float lineWidth() {
            return lineWidth;
        }

        /**
         * 返回结果表示叠加图是否能够在 NaN（缺失值）处连接。
         *
         * @return 如果间隔相连，则值为 true；如果间隔形成独立段，则值为 false。
         */
        public boolean connectGaps() {
            return connectGaps;
        }

        /**
         * 返回叠加图的不透明度值
         *
         * @return 不透明度值在 0.0（完全透明）到 1.0（完全不透明）之间
         */
        public float opacity() {
            return opacity;
        }

        /**
         * 返回覆盖线的虚线模式，对于实线则返回空值。
         *
         * @return 虚线模式，或空值
         */
        public float[] dashPattern() {
            return dashPattern == null ? null : dashPattern.clone();
        }

        /**
         * 设置叠加线的颜色。
         *
         * @param color 线条颜色（不能为空）
         * @throws NullPointerException 如果颜色为空
         */
        public void setColor(Color color) {
            this.color = Objects.requireNonNull(color, "Color cannot be null");
        }

        /**
         * 设置线条的像素宽度。
         *
         * @param width 线宽（必须大于 0.05）
         * @throws IllegalArgumentException 如果宽度小于或等于 0.05
         */
        public void setLineWidth(float width) {
            if (width <= 0.05f) {
                throw new IllegalArgumentException("Line width must be positive");
            }
            this.lineWidth = width;
        }

        /**
         * 设置是否应在 NaN（缺失）值之间连接叠加层。
         *
         * @param connectGaps 如果为 true，则将在 NaN 间隔中连接有效值；如果为 false，则将其分割为独立的段。
         */
        public void setConnectGaps(boolean connectGaps) {
            this.connectGaps = connectGaps;
        }

        /**
         * 设置覆盖层的不透明度。
         *
         * @param opacity 不透明度值在 0.0（完全透明）到 1.0（完全不透明）之间
         * @throws IllegalArgumentException 透明度是否在[0.0, 1.0]范围内
         */
        public void setOpacity(float opacity) {
            if (opacity < 0.0f || opacity > 1.0f) {
                throw new IllegalArgumentException("Opacity must be between 0.0 and 1.0");
            }
            this.opacity = opacity;
        }

        /**
         * 为覆盖层线条设置虚线图案。
         *
         * @param dashPattern 虚线模式（实线则使用空值）
         */
        public void setDashPattern(float[] dashPattern) {
            this.dashPattern = dashPattern == null ? null : dashPattern.clone();
        }

        private OverlayStyle copy() {
            return new OverlayStyle(color, lineWidth, connectGaps, opacity, dashPattern);
        }
    }

    private static final class ChannelFillStyle {
        private Color color;
        private float opacity;

        private ChannelFillStyle(Color color, float opacity) {
            this.color = Objects.requireNonNull(color, "Color cannot be null");
            setOpacity(opacity);
        }

        static ChannelFillStyle defaultStyle(Color color, float opacity) {
            return new ChannelFillStyle(color, opacity);
        }

        public Color color() {
            return color;
        }

        public float opacity() {
            return opacity;
        }

        public void setColor(Color color) {
            this.color = Objects.requireNonNull(color, "Color cannot be null");
        }

        public void setOpacity(float opacity) {
            if (opacity < 0.0f || opacity > 1.0f) {
                throw new IllegalArgumentException("Opacity must be between 0.0 and 1.0");
            }
            this.opacity = opacity;
        }
    }

    private static final class OverlayColorPalette {
        private static final Color[] DEFAULT_COLORS = { new Color(0x03DAC6), new Color(0xF05454), new Color(0xF6C90E),
                new Color(0x90CAF9), new Color(0xCE93D8), new Color(0x80CBC4) };

        private int index;

        Color nextColor() {
            Color color = DEFAULT_COLORS[index % DEFAULT_COLORS.length];
            index++;
            return color;
        }
    }
}
