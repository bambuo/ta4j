/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.workflow;

import org.jfree.chart.annotations.XYTextAnnotation;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.plot.CombinedDomainXYPlot;
import org.jfree.chart.plot.IntervalMarker;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import org.jfree.chart.title.LegendTitle;
import org.jfree.chart.ui.Layer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.num.Num;

import ta4jexamples.charting.display.SwingChartDisplayer;

import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Collection;
import java.util.Comparator;
import java.util.Arrays;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.*;

import ta4jexamples.charting.ChartingTestFixtures;
import ta4jexamples.charting.builder.ChartBuilder;
import ta4jexamples.charting.builder.ChartContext;
import ta4jexamples.charting.builder.ChartPlan;
import ta4jexamples.charting.builder.TimeAxisMode;
import ta4jexamples.charting.compose.TradingChartFactory;
import ta4jexamples.charting.display.ChartDisplayer;
import ta4jexamples.charting.storage.ChartStorage;
import ta4jexamples.charting.storage.FileSystemChartStorage;

/**
 * {@link ChartWorkflow} 的集成测试。
 *
 * <p>
 * 这个测试类专注于测试 ChartWorkflow 与其合作方之间的集成。特定组件的单元测试位于：
 * </p>
 * <ul>
 * <li>{@link FileSystemChartStorageTest} - 图表存储功能</li>
 * <li>{@link SwingChartDisplayerTest} - 图表显示功能</li>
 * <li>{@link TradingChartFactoryTest} - 图表创建功能</li>
 * </ul>
 */
public class ChartWorkflowTest {

    private ChartWorkflow chartWorkflow;
    private BarSeries barSeries;
    private TradingRecord tradingRecord;

    @BeforeEach
    public void setUp() {
        chartWorkflow = new ChartWorkflow();
        barSeries = ChartingTestFixtures.standardDailySeries();
        tradingRecord = ChartingTestFixtures.completedTradeRecord(barSeries);
    }

    @Test
    public void testDefaultConstructor() {
        ChartWorkflow maker = new ChartWorkflow();
        assertNotNull(maker);
    }

    @Test
    public void testConstructorWithSaveDirectory() {
        String saveDir = "test/charts";
        ChartWorkflow maker = new ChartWorkflow(saveDir);
        assertNotNull(maker);
    }

    @Test
    public void testConstructorWithNullSaveDirectory() {
        assertThrows(IllegalArgumentException.class, () -> new ChartWorkflow(null));
    }

    @Test
    public void testConstructorWithEmptySaveDirectory() {
        assertThrows(IllegalArgumentException.class, () -> new ChartWorkflow(""));
    }

    @Test
    public void testConstructorWithBlankSaveDirectory() {
        assertThrows(IllegalArgumentException.class, () -> new ChartWorkflow("   "));
    }

    @Test
    public void testBuilder() {
        ChartBuilder builder = chartWorkflow.builder();
        assertNotNull(builder, "Builder should not be null");
    }

    @Test
    public void testBuilderProducesChart() {
        JFreeChart chart = chartWorkflow.builder()
                .withSeries(barSeries)
                .withTradingRecordOverlay(tradingRecord)
                .toChart();
        assertNotNull(chart, "Chart should not be null");
        assertInstanceOf(CombinedDomainXYPlot.class, chart.getPlot(),
                "Chart built through builder should use CombinedDomainXYPlot");
    }

    @Test
    public void testRenderFromChartContext() {
        ChartPlan plan = chartWorkflow.builder().withSeries(barSeries).withTradingRecordOverlay(tradingRecord).toPlan();

        ChartContext context = plan.context();
        JFreeChart chart = chartWorkflow.render(context);

        assertNotNull(chart, "Chart should not be null");
        assertInstanceOf(CombinedDomainXYPlot.class, chart.getPlot(),
                "Chart rendered from context should use CombinedDomainXYPlot");
    }

    @Test
    public void testGenerateChartWithTradingRecord() {
        JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);

        assertNotNull(chart, "Chart should not be null");
        assertNotNull(chart.getTitle(), "Chart title should not be null");
        assertTrue(chart.getTitle().getText().contains("Test Strategy"), "Chart title should contain strategy name");
    }

    @Test
    public void testGenerateChartAddsTradeMarkers() {
        JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
        XYPlot plot = chart.getXYPlot();

        assertTrue(plot.getDatasetCount() > 1, "Trade dataset should be present on the chart");
        assertNotNull(plot.getDataset(1), "Trade dataset should not be null");
        assertInstanceOf(XYLineAndShapeRenderer.class, plot.getRenderer(1),
                "Trade renderer should provide marker shapes");

        Collection<?> domainMarkers = plot.getDomainMarkers(Layer.BACKGROUND);
        assertNotNull(domainMarkers, "Position shading markers should be present");
        assertFalse(domainMarkers.isEmpty(), "Position shading should highlight completed trades");
        assertTrue(domainMarkers.stream().anyMatch(marker -> marker instanceof IntervalMarker),
                "Position shading should use interval markers");

        assertTrue(plot.getAnnotations().stream().anyMatch(XYTextAnnotation.class::isInstance),
                "Trade annotations should contain readable labels");
    }

    @Test
    public void testCustomSourcePositionStartFlowsThroughPlainAndVolumeCharts() {
        JFreeChart plainChart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord,
                TimeAxisMode.BAR_INDEX, 2);
        assertSourceOrdinalLabels(plainChart.getXYPlot(), 2);

        VolumeIndicator volume = new VolumeIndicator(barSeries);
        JFreeChart volumeChart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord,
                TimeAxisMode.BAR_INDEX, 2, volume);
        CombinedDomainXYPlot combinedPlot = assertInstanceOf(CombinedDomainXYPlot.class, volumeChart.getPlot());
        assertSourceOrdinalLabels(combinedPlot.getSubplots().get(0), 2);
    }

    @Test
    public void testCustomSourcePositionStartFlowsThroughSavedAndEncodedCharts() throws IOException {
        RecordingChartStorage storage = new RecordingChartStorage();
        ChartWorkflow persistentWorkflow = new ChartWorkflow(new TradingChartFactory(), new MockChartDisplayer(),
                storage);

        persistentWorkflow.saveTradingRecordChart(barSeries, "Test Strategy", tradingRecord, TimeAxisMode.BAR_INDEX, 2);
        assertSourceOrdinalLabels(storage.lastChart.getXYPlot(), 2);

        VolumeIndicator volume = new VolumeIndicator(barSeries);
        persistentWorkflow.saveTradingRecordChart(barSeries, "Test Strategy", tradingRecord, TimeAxisMode.BAR_INDEX, 2,
                volume);
        CombinedDomainXYPlot savedVolumePlot = assertInstanceOf(CombinedDomainXYPlot.class,
                storage.lastChart.getPlot());
        assertSourceOrdinalLabels(savedVolumePlot.getSubplots().get(0), 2);

        byte[] defaultBytes = chartWorkflow.createTradingRecordChartBytes(barSeries, "Test Strategy", tradingRecord,
                TimeAxisMode.BAR_INDEX);
        byte[] shiftedBytes = chartWorkflow.createTradingRecordChartBytes(barSeries, "Test Strategy", tradingRecord,
                TimeAxisMode.BAR_INDEX, 2);
        assertNotNull(decodeImage(shiftedBytes));
        assertFalse(Arrays.equals(defaultBytes, shiftedBytes),
                "Shifted trade labels should change encoded chart output");

        byte[] defaultVolumeBytes = chartWorkflow.createTradingRecordChartBytes(barSeries, "Test Strategy",
                tradingRecord, TimeAxisMode.BAR_INDEX, volume);
        byte[] shiftedVolumeBytes = chartWorkflow.createTradingRecordChartBytes(barSeries, "Test Strategy",
                tradingRecord, TimeAxisMode.BAR_INDEX, 2, volume);
        assertNotNull(decodeImage(shiftedVolumeBytes));
        assertFalse(Arrays.equals(defaultVolumeBytes, shiftedVolumeBytes),
                "Shifted trade labels should change encoded volume chart output");
    }

    @Test
    public void testCreateTradingRecordChartWithIndicators() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        SMAIndicator sma = new SMAIndicator(closePrice, 5);

        JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord, closePrice,
                sma);

        assertNotNull(chart, "Chart should not be null");
        assertNotNull(chart.getTitle(), "Chart title should not be null");
        assertInstanceOf(CombinedDomainXYPlot.class, chart.getPlot(), "Combined plot expected for mixed chart");
        CombinedDomainXYPlot combinedPlot = (CombinedDomainXYPlot) chart.getPlot();
        assertEquals(1 + 2, combinedPlot.getSubplots().size(),
                "Main OHLC subplot plus each indicator subplot should be present");
        XYPlot mainPlot = combinedPlot.getSubplots().get(0);
        assertTrue(mainPlot.getDatasetCount() > 1, "Trading markers should be attached to main subplot");
        assertInstanceOf(XYLineAndShapeRenderer.class, mainPlot.getRenderer(1),
                "Trading markers should use line-and-shape renderer");
        assertTrue(mainPlot.getAnnotations().stream().anyMatch(XYTextAnnotation.class::isInstance),
                "Combined chart should display trade annotations");
    }

    @Test
    public void testCreateTradingRecordChartWithIndicatorsRejectsNullVarargs() {
        assertThrows(IllegalArgumentException.class, () -> chartWorkflow.createTradingRecordChart(barSeries,
                "Test Strategy", tradingRecord, (Indicator<Num>[]) null));
    }

    @Test
    public void testCreateTradingRecordChartWithIndicatorsRejectsNullElement() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        assertThrows(IllegalArgumentException.class, () -> chartWorkflow.createTradingRecordChart(barSeries,
                "Test Strategy", tradingRecord, closePrice, null));
    }

    @Test
    public void testSaveTradingRecordChartWithIndicatorsRejectsNullVarargs() {
        assertThrows(IllegalArgumentException.class, () -> chartWorkflow.saveTradingRecordChart(barSeries,
                "Test Strategy", tradingRecord, (Indicator<Num>[]) null));
    }

    @Test
    public void testSaveTradingRecordChartWithIndicatorsRejectsNullElement() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        assertThrows(IllegalArgumentException.class, () -> chartWorkflow.saveTradingRecordChart(barSeries,
                "Test Strategy", tradingRecord, closePrice, null));
    }

    @Test
    public void testCreateTradingRecordChartBytesWithIndicatorsRejectsNullVarargs() {
        assertThrows(IllegalArgumentException.class, () -> chartWorkflow.createTradingRecordChartBytes(barSeries,
                "Test Strategy", tradingRecord, (Indicator<Num>[]) null));
    }

    @Test
    public void testCreateTradingRecordChartBytesWithIndicatorsRejectsNullElement() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        assertThrows(IllegalArgumentException.class, () -> chartWorkflow.createTradingRecordChartBytes(barSeries,
                "Test Strategy", tradingRecord, closePrice, null));
    }

    @Test
    public void testDisplayTradingRecordChartWithIndicatorsRejectsNullVarargs() {
        // 禁用图表显示以防止窗口出现（适用于无头模式和非无头模式）
        System.setProperty(SwingChartDisplayer.DISABLE_DISPLAY_PROPERTY, "true");
        try {
            assertThrows(IllegalArgumentException.class, () -> chartWorkflow.displayTradingRecordChart(barSeries,
                    "Test Strategy", tradingRecord, (Indicator<Num>[]) null));
        } finally {
            System.clearProperty(SwingChartDisplayer.DISABLE_DISPLAY_PROPERTY);
        }
    }

    @Test
    public void testDisplayTradingRecordChartWithIndicatorsRejectsNullElement() {
        // 禁用图表显示以防止窗口出现（适用于无头模式和非无头模式）
        System.setProperty(SwingChartDisplayer.DISABLE_DISPLAY_PROPERTY, "true");
        try {
            ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
            assertThrows(IllegalArgumentException.class, () -> chartWorkflow.displayTradingRecordChart(barSeries,
                    "Test Strategy", tradingRecord, closePrice, null));
        } finally {
            System.clearProperty(SwingChartDisplayer.DISABLE_DISPLAY_PROPERTY);
        }
    }

    @Test
    public void testGenerateChartWithNullSeries() {
        assertThrows(IllegalArgumentException.class,
                () -> chartWorkflow.createTradingRecordChart(null, "Test Strategy", tradingRecord));
    }

    @Test
    public void testGenerateChartWithNullStrategyName() {
        assertThrows(IllegalArgumentException.class,
                () -> chartWorkflow.createTradingRecordChart(barSeries, null, tradingRecord));
    }

    @Test
    public void testGenerateChartWithEmptyStrategyName() {
        assertThrows(IllegalArgumentException.class,
                () -> chartWorkflow.createTradingRecordChart(barSeries, "", tradingRecord));
    }

    @Test
    public void testGenerateChartWithNullTradingRecord() {
        assertThrows(IllegalArgumentException.class,
                () -> chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", null));
    }

    @Test
    public void testGenerateChartWithIndicators() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        SMAIndicator sma = new SMAIndicator(closePrice, 5);

        JFreeChart chart = chartWorkflow.createIndicatorChart(barSeries, closePrice, sma);

        assertNotNull(chart, "Chart should not be null");
        assertNotNull(chart.getTitle(), "Chart title should not be null");
    }

    @Test
    public void testGenerateChartWithNullSeriesForIndicators() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        assertThrows(IllegalArgumentException.class, () -> chartWorkflow.createIndicatorChart(null, closePrice));
    }

    @Test
    public void testGenerateChartWithNullIndicators() {
        assertThrows(IllegalArgumentException.class,
                () -> chartWorkflow.createIndicatorChart(barSeries, (Indicator<Num>[]) null));
    }

    @Test
    public void testCreateIndicatorChartWithNullElement() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        assertThrows(IllegalArgumentException.class,
                () -> chartWorkflow.createIndicatorChart(barSeries, closePrice, null));
    }

    @Test
    public void testGenerateChartAsBytes() throws IOException {
        byte[] chartBytes = chartWorkflow.createTradingRecordChartBytes(barSeries, "Test Strategy", tradingRecord);

        BufferedImage image = decodeImage(chartBytes);
        assertEquals(ChartWorkflow.DEFAULT_CHART_IMAGE_WIDTH, image.getWidth());
        assertEquals(ChartWorkflow.DEFAULT_CHART_IMAGE_HEIGHT, image.getHeight());
    }

    @Test
    public void testGenerateChartAsBytesWithIndicators() throws IOException {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        SMAIndicator sma = new SMAIndicator(closePrice, 5);

        JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord, closePrice,
                sma);
        byte[] chartBytes = chartWorkflow.createTradingRecordChartBytes(barSeries, "Test Strategy", tradingRecord,
                closePrice, sma);

        assertInstanceOf(CombinedDomainXYPlot.class, chart.getPlot(),
                "Indicator convenience method should build the combined chart before encoding");
        assertTrue(decodeImage(chartBytes).getWidth() > 0, "Indicator convenience export should produce PNG bytes");
    }

    @Test
    public void testGetChartAsByteArrayUsesExplicitDimensions() throws IOException {
        JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);

        byte[] chartBytes = chartWorkflow.getChartAsByteArray(chart, 640, 360);

        BufferedImage image = decodeImage(chartBytes);
        assertEquals(640, image.getWidth());
        assertEquals(360, image.getHeight());
    }

    @Test
    public void testGenerateChartAsBytesWithNullChart() {
        assertThrows(IllegalArgumentException.class, () -> chartWorkflow.getChartAsByteArray(null));
    }

    @Test
    public void testGetChartAsByteArray() {
        JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
        byte[] bytes = chartWorkflow.getChartAsByteArray(chart, 640, 360);

        assertNotNull(bytes, "Bytes should not be null");
        assertTrue(bytes.length > 0, "Bytes should not be empty");
    }

    @Test
    public void testGetChartAsByteArrayWithCustomResolution() throws IOException {
        JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);

        byte[] bytes = chartWorkflow.getChartAsByteArray(chart, 640, 360);

        BufferedImage image = decodeImage(bytes);
        assertEquals(640, image.getWidth());
        assertEquals(360, image.getHeight());
    }

    @Test
    public void testGetChartAsByteArrayRejectsInvalidResolution() {
        JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);

        assertThrows(IllegalArgumentException.class, () -> chartWorkflow.getChartAsByteArray(chart, 0, 360));
        assertThrows(IllegalArgumentException.class, () -> chartWorkflow.getChartAsByteArray(chart, 640, -1));
    }

    @Test
    public void testGetChartAsByteArrayRejectsOversizedResolution() {
        JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);

        assertThrows(IllegalArgumentException.class, () -> chartWorkflow.getChartAsByteArray(chart, 100_000, 360));
        assertThrows(IllegalArgumentException.class, () -> chartWorkflow.getChartAsByteArray(chart, 16_000, 16_000));
    }

    // 显示比例测试已移至 SwingChartDisplayerTest

    @Test
    public void testGenerateAndSaveChartImageWithoutSaveDirectory() {
        assertTrue(chartWorkflow.saveTradingRecordChart(barSeries, "Test Strategy", tradingRecord).isEmpty(),
                "Result should be empty when save directory is not configured");
    }

    @Test
    public void testSaveTradingRecordChartWithIndicatorsWithoutSaveDirectory() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        assertTrue(
                chartWorkflow.saveTradingRecordChart(barSeries, "Test Strategy", tradingRecord, closePrice).isEmpty(),
                "No-op storage should still return empty optional for indicator overload");
    }

    @Test
    public void testGenerateAndSaveChartImageWithSaveDirectory() {
        RecordingChartStorage storage = new RecordingChartStorage();
        ChartWorkflow makerWithSave = new ChartWorkflow(new TradingChartFactory(), new MockChartDisplayer(), storage);
        TradingRecord emptyRecord = new BaseTradingRecord();

        Optional<Path> result = makerWithSave.saveTradingRecordChart(barSeries, "TestStrat", emptyRecord);

        assertTrue(result.isPresent(), "Save workflow should return the storage path");
        assertEquals(1, storage.saveCount, "Storage should be invoked once");
        assertSame(barSeries, storage.lastSeries, "Workflow should pass the source series to storage");
        assertEquals(ChartWorkflow.DEFAULT_CHART_IMAGE_WIDTH, storage.lastWidth);
        assertEquals(ChartWorkflow.DEFAULT_CHART_IMAGE_HEIGHT, storage.lastHeight);
    }

    @Test
    public void testGenerateAndSaveChartImageWithConstructorDirectoryWritesFile() throws IOException {
        Path tempDir = Files.createTempDirectory("ChartWorkflow-constructor-save");
        try {
            ChartWorkflow makerWithSave = new ChartWorkflow(tempDir.toString());
            TradingRecord emptyRecord = new BaseTradingRecord();

            Optional<Path> result = makerWithSave.saveTradingRecordChart(barSeries, "TestStrat", emptyRecord);

            Path path = result.orElseThrow();
            assertTrue(Files.exists(path), "Constructor-backed save should write an image file");
            assertTrue(path.startsWith(tempDir), "Constructor-backed save should use the configured directory");
            assertTrue(Files.size(path) > 0, "Saved image file should not be empty");
        } finally {
            if (Files.exists(tempDir)) {
                Files.walk(tempDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
        }
    }

    @Test
    public void testSaveChartImageWithCustomResolution() throws IOException {
        Path tempDir = Files.createTempDirectory("ChartWorkflow-custom-resolution");
        try {
            ChartWorkflow makerWithSave = new ChartWorkflow(tempDir.toString());
            JFreeChart chart = makerWithSave.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);

            Optional<Path> result = makerWithSave.saveChartImage(chart, barSeries, "custom-resolution", 640, 360);

            assertTrue(result.isPresent(), "Custom resolution save should return a path");
            BufferedImage image = ImageIO.read(result.orElseThrow().toFile());
            assertNotNull(image, "Saved image should be readable");
            assertEquals(640, image.getWidth());
            assertEquals(360, image.getHeight());
        } finally {
            if (Files.exists(tempDir)) {
                Files.walk(tempDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
        }
    }

    @Test
    public void testSaveTradingRecordChartWithIndicators() {
        RecordingChartStorage storage = new RecordingChartStorage();
        ChartWorkflow makerWithSave = new ChartWorkflow(new TradingChartFactory(), new MockChartDisplayer(), storage);
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        SMAIndicator sma = new SMAIndicator(closePrice, 5);

        Optional<Path> result = makerWithSave.saveTradingRecordChart(barSeries, "Strategy", tradingRecord, closePrice,
                sma);

        assertTrue(result.isPresent(), "Combined chart should be routed to storage when configured");
        assertEquals(1, storage.saveCount, "Storage should be invoked once");
        assertInstanceOf(CombinedDomainXYPlot.class, storage.lastChart.getPlot(),
                "Saved chart should include indicator subplots");
        assertEquals(ChartWorkflow.DEFAULT_CHART_IMAGE_WIDTH, storage.lastWidth);
        assertEquals(ChartWorkflow.DEFAULT_CHART_IMAGE_HEIGHT, storage.lastHeight);
    }

    @Test
    public void testGenerateAndSaveChartImageWithNullParameters() {
        assertThrows(IllegalArgumentException.class,
                () -> chartWorkflow.saveTradingRecordChart(null, "Test Strategy", tradingRecord));
    }

    @Test
    public void testGenerateAndDisplayTradingRecordChart() {
        // 使用依赖注入的 spy 功能来防止实际图表显示
        MockChartDisplayer spyDisplayer = new MockChartDisplayer();
        TradingChartFactory factory = new TradingChartFactory();
        ChartWorkflow workflow = new ChartWorkflow(factory, spyDisplayer, ChartStorage.noOp());

        workflow.displayTradingRecordChart(barSeries, "Test Strategy", tradingRecord);

        // 确认显示调用了一次
        assertEquals(1, spyDisplayer.getTotalDisplayCallCount(), "Display should be called exactly once");
        assertEquals(1, spyDisplayer.getDisplayCallCount(), "Display without title should be called once");
        assertNotNull(spyDisplayer.getLastChart(), "Chart should have been passed to displayer");
        assertTrue(spyDisplayer.getLastChart().getTitle().getText().contains("Test Strategy"),
                "Chart title should contain strategy name");
    }

    @Test
    public void testDisplayTradingRecordChartWithIndicators() {
        // 使用依赖注入的 spy 功能来防止实际图表显示
        MockChartDisplayer spyDisplayer = new MockChartDisplayer();
        TradingChartFactory factory = new TradingChartFactory();
        ChartWorkflow workflow = new ChartWorkflow(factory, spyDisplayer, ChartStorage.noOp());

        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        SMAIndicator sma = new SMAIndicator(closePrice, 5);

        workflow.displayTradingRecordChart(barSeries, "Test Strategy", tradingRecord, closePrice, sma);

        // 确认显示调用了一次
        assertEquals(1, spyDisplayer.getTotalDisplayCallCount(), "Display should be called exactly once");
        assertEquals(1, spyDisplayer.getDisplayCallCount(), "Display without title should be called once");
        assertNotNull(spyDisplayer.getLastChart(), "Chart should have been passed to displayer");
        assertTrue(spyDisplayer.getLastChart().getTitle().getText().contains("Test Strategy"),
                "Chart title should contain strategy name");
    }

    @Test
    public void testDisplayTradingRecordChartUsesCustomSourcePositionStart() {
        MockChartDisplayer displayer = new MockChartDisplayer();
        ChartWorkflow workflow = new ChartWorkflow(new TradingChartFactory(), displayer, ChartStorage.noOp());

        workflow.displayTradingRecordChart(barSeries, "Test Strategy", tradingRecord, TimeAxisMode.BAR_INDEX, 2);
        assertSourceOrdinalLabels(displayer.getLastChart().getXYPlot(), 2);

        VolumeIndicator volume = new VolumeIndicator(barSeries);
        workflow.displayTradingRecordChart(barSeries, "Test Strategy", tradingRecord, TimeAxisMode.BAR_INDEX, 2,
                volume);
        CombinedDomainXYPlot combinedPlot = assertInstanceOf(CombinedDomainXYPlot.class,
                displayer.getLastChart().getPlot());
        assertSourceOrdinalLabels(combinedPlot.getSubplots().get(0), 2);
    }

    @Test
    public void testDisplayTradingRecordChartRejectsInvalidSourcePositionStart() {
        MockChartDisplayer displayer = new MockChartDisplayer();
        ChartWorkflow workflow = new ChartWorkflow(new TradingChartFactory(), displayer, ChartStorage.noOp());
        VolumeIndicator volume = new VolumeIndicator(barSeries);

        assertThrows(IllegalArgumentException.class, () -> workflow.displayTradingRecordChart(barSeries,
                "Test Strategy", tradingRecord, TimeAxisMode.BAR_INDEX, 0));
        assertThrows(IllegalArgumentException.class, () -> workflow.displayTradingRecordChart(barSeries,
                "Test Strategy", tradingRecord, TimeAxisMode.BAR_INDEX, 0, volume));

        BaseTradingRecord overflowRecord = new BaseTradingRecord();
        Num amount = barSeries.numFactory().numOf(1);
        overflowRecord.enter(1, barSeries.getBar(1).getClosePrice(), amount);
        overflowRecord.exit(3, barSeries.getBar(3).getClosePrice(), amount);
        overflowRecord.enter(5, barSeries.getBar(5).getClosePrice(), amount);

        assertThrows(IllegalArgumentException.class, () -> workflow.displayTradingRecordChart(barSeries,
                "Test Strategy", overflowRecord, TimeAxisMode.BAR_INDEX, Integer.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> workflow.displayTradingRecordChart(barSeries,
                "Test Strategy", overflowRecord, TimeAxisMode.BAR_INDEX, Integer.MAX_VALUE, volume));
        assertNull(displayer.getLastChart(), "Invalid source positions must not reach the displayer");
    }

    @Test
    public void testDisplayChartWithNullChart() {
        assertThrows(IllegalArgumentException.class, () -> chartWorkflow.displayChart(null));
    }

    @Test
    public void testGenerateAndDisplayChartWithIndicators() {
        // 使用依赖注入的 spy 功能来防止实际图表显示
        MockChartDisplayer spyDisplayer = new MockChartDisplayer();
        TradingChartFactory factory = new TradingChartFactory();
        ChartWorkflow workflow = new ChartWorkflow(factory, spyDisplayer, ChartStorage.noOp());

        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        workflow.displayIndicatorChart(barSeries, closePrice);

        // 确认显示调用了一次
        assertEquals(1, spyDisplayer.getTotalDisplayCallCount(), "Display should be called exactly once");
        assertEquals(1, spyDisplayer.getDisplayCallCount(), "Display without title should be called once");
        assertNotNull(spyDisplayer.getLastChart(), "Chart should have been passed to displayer");
    }

    // 图表标题、空记录、单根 K 线、时间区间以及多种分析测试已移动到 TradingChartFactoryTest 中。

    @Test
    public void testErrorHandlingWithInvalidData() {
        // 测试可能引发问题的序列
        BarSeries problematicSeries = ChartingTestFixtures.problematicSeries();
        JFreeChart chart = chartWorkflow.createTradingRecordChart(problematicSeries, "Test Strategy", tradingRecord);

        // 应能够优雅地处理这种情况，并返回一个图表（可能为空）。
        assertNotNull(chart, "Chart should not be null even with problematic data");
    }

    @Test
    public void testPathSanitizationSimple() {
        // 测试：验证消毒操作不会使系统崩溃（无需创建文件）
        BarSeries seriesWithSpecialChars = ChartingTestFixtures.seriesWithSpecialChars();
        JFreeChart chart = chartWorkflow.createTradingRecordChart(seriesWithSpecialChars, "Test Strategy",
                new BaseTradingRecord());

        assertNotNull(chart, "Chart should not be null even with special chars in series name");
    }

    // ========== 双轴图表测试 ==========

    @Test
    public void testCreateDualAxisChart() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        SMAIndicator sma = new SMAIndicator(closePrice, 5);

        JFreeChart chart = chartWorkflow.createDualAxisChart(barSeries, closePrice, "Price (USD)", sma, "SMA");

        assertNotNull(chart, "Dual-axis chart should not be null");
        assertNotNull(chart.getTitle(), "Chart should have a title");
        assertTrue(chart.getTitle().getText().contains(barSeries.getName()) || barSeries.getName() == null,
                "Chart title should contain series name");
    }

    @Test
    public void testCreateDualAxisChartWithCustomTitle() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        SMAIndicator sma = new SMAIndicator(closePrice, 5);

        JFreeChart chart = chartWorkflow.createDualAxisChart(barSeries, closePrice, "Price (USD)", sma, "SMA",
                "Custom Chart Title");

        assertNotNull(chart, "Dual-axis chart should not be null");
        assertNotNull(chart.getTitle(), "Chart should have a title");
        assertEquals("Custom Chart Title", chart.getTitle().getText(), "Chart title should match custom title");
    }

    @Test
    public void testCreateDualAxisChartWithBarIndexTimeAxisMode() {
        BarSeries gapSeries = ChartingTestFixtures.dailySeriesWithWeekendGap("Gap Series");
        ClosePriceIndicator closePrice = new ClosePriceIndicator(gapSeries);
        SMAIndicator sma = new SMAIndicator(closePrice, 3);

        JFreeChart chart = chartWorkflow.createDualAxisChart(gapSeries, closePrice, "Price", sma, "SMA", null,
                TimeAxisMode.BAR_INDEX);

        XYPlot plot = (XYPlot) chart.getPlot();
        assertInstanceOf(NumberAxis.class, plot.getDomainAxis());
        assertEquals(gapSeries.getBeginIndex(), plot.getDataset(0).getXValue(0, 0), 0.0);
    }

    @Test
    public void testCreateDualAxisChartWithNullSeries() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        SMAIndicator sma = new SMAIndicator(closePrice, 5);

        assertThrows(IllegalArgumentException.class,
                () -> chartWorkflow.createDualAxisChart(null, closePrice, "Price", sma, "SMA"));
    }

    @Test
    public void testCreateDualAxisChartWithNullPrimaryIndicator() {
        SMAIndicator sma = new SMAIndicator(new ClosePriceIndicator(barSeries), 5);

        assertThrows(IllegalArgumentException.class,
                () -> chartWorkflow.createDualAxisChart(barSeries, null, "Price", sma, "SMA"));
    }

    @Test
    public void testCreateDualAxisChartWithNullSecondaryIndicator() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);

        assertThrows(IllegalArgumentException.class,
                () -> chartWorkflow.createDualAxisChart(barSeries, closePrice, "Price", null, "SMA"));
    }

    @Test
    public void testCreateDualAxisChartWithNullPrimaryLabel() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        SMAIndicator sma = new SMAIndicator(closePrice, 5);

        assertThrows(IllegalArgumentException.class,
                () -> chartWorkflow.createDualAxisChart(barSeries, closePrice, null, sma, "SMA"));
    }

    @Test
    public void testCreateDualAxisChartWithEmptyPrimaryLabel() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        SMAIndicator sma = new SMAIndicator(closePrice, 5);

        assertThrows(IllegalArgumentException.class,
                () -> chartWorkflow.createDualAxisChart(barSeries, closePrice, "", sma, "SMA"));
    }

    @Test
    public void testCreateDualAxisChartWithNullSecondaryLabel() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        SMAIndicator sma = new SMAIndicator(closePrice, 5);

        assertThrows(IllegalArgumentException.class,
                () -> chartWorkflow.createDualAxisChart(barSeries, closePrice, "Price", sma, null));
    }

    @Test
    public void testCreateDualAxisChartWithEmptySecondaryLabel() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        SMAIndicator sma = new SMAIndicator(closePrice, 5);

        assertThrows(IllegalArgumentException.class,
                () -> chartWorkflow.createDualAxisChart(barSeries, closePrice, "Price", sma, ""));
    }

    @Test
    public void testDisplayDualAxisChart() {
        // 使用依赖注入的 spy 功能来防止实际图表显示
        MockChartDisplayer spyDisplayer = new MockChartDisplayer();
        TradingChartFactory factory = new TradingChartFactory();
        ChartWorkflow workflow = new ChartWorkflow(factory, spyDisplayer, ChartStorage.noOp());

        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        SMAIndicator sma = new SMAIndicator(closePrice, 5);

        workflow.displayDualAxisChart(barSeries, closePrice, "Price (USD)", sma, "SMA");

        // 确认显示调用了一次
        assertEquals(1, spyDisplayer.getTotalDisplayCallCount(), "Display should be called exactly once");
        assertEquals(1, spyDisplayer.getDisplayCallCount(), "Display without title should be called once");
        assertNotNull(spyDisplayer.getLastChart(), "Chart should have been passed to displayer");
    }

    @Test
    public void testDisplayDualAxisChartWithCustomTitles() {
        // 使用依赖注入的 spy 功能来防止实际图表显示
        MockChartDisplayer spyDisplayer = new MockChartDisplayer();
        TradingChartFactory factory = new TradingChartFactory();
        ChartWorkflow workflow = new ChartWorkflow(factory, spyDisplayer, ChartStorage.noOp());

        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        SMAIndicator sma = new SMAIndicator(closePrice, 5);

        workflow.displayDualAxisChart(barSeries, closePrice, "Price (USD)", sma, "SMA", "Custom Chart",
                "Custom Window");

        // 确认“显示”功能仅被调用一次，且窗口标题为自定义设置。
        assertEquals(1, spyDisplayer.getTotalDisplayCallCount(), "Display should be called exactly once");
        assertEquals(1, spyDisplayer.getDisplayWithTitleCallCount(), "Display with title should be called once");
        assertEquals("Custom Window", spyDisplayer.getLastWindowTitle(), "Window title should match");
        assertNotNull(spyDisplayer.getLastChart(), "Chart should have been passed to displayer");
    }

    @Test
    public void testDisplayChartWithWindowTitle() {
        // 使用依赖注入的 spy 功能来防止实际图表显示
        MockChartDisplayer spyDisplayer = new MockChartDisplayer();
        TradingChartFactory factory = new TradingChartFactory();
        ChartWorkflow workflow = new ChartWorkflow(factory, spyDisplayer, ChartStorage.noOp());

        JFreeChart chart = workflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
        workflow.displayChart(chart, "Custom Window Title");

        // 确认“显示”功能仅被调用一次，且窗口标题为自定义设置。
        assertEquals(1, spyDisplayer.getTotalDisplayCallCount(), "Display should be called exactly once");
        assertEquals(1, spyDisplayer.getDisplayWithTitleCallCount(), "Display with title should be called once");
        assertEquals("Custom Window Title", spyDisplayer.getLastWindowTitle(), "Window title should match");
        assertEquals(chart, spyDisplayer.getLastChart(), "Same chart instance should be passed to displayer");
    }

    @Test
    public void testDisplayChartWithNullWindowTitle() {
        // 使用依赖注入的 spy 功能来防止实际图表显示
        MockChartDisplayer spyDisplayer = new MockChartDisplayer();
        TradingChartFactory factory = new TradingChartFactory();
        ChartWorkflow workflow = new ChartWorkflow(factory, spyDisplayer, ChartStorage.noOp());

        JFreeChart chart = workflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
        workflow.displayChart(chart, null);

        // 验证显示调用次数恰好为一次，且标题为空（空标题会触发默认行为）
        assertEquals(1, spyDisplayer.getTotalDisplayCallCount(), "Display should be called exactly once");
        assertEquals(1, spyDisplayer.getDisplayCallCount(), "Display without title should be called once");
        assertTrue(spyDisplayer.wasDisplayCalledWithoutTitle(), "Display without title should have been called");
        assertEquals(chart, spyDisplayer.getLastChart(), "Same chart instance should be passed to displayer");
    }

    @Test
    public void testDisplayChartWithEmptyWindowTitle() {
        // 使用依赖注入的 spy 功能来防止实际图表显示
        MockChartDisplayer spyDisplayer = new MockChartDisplayer();
        TradingChartFactory factory = new TradingChartFactory();
        ChartWorkflow workflow = new ChartWorkflow(factory, spyDisplayer, ChartStorage.noOp());

        JFreeChart chart = workflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
        workflow.displayChart(chart, "");

        // 验证显示调用次数恰好为一次，且标题为空（空标题会触发默认行为）
        assertEquals(1, spyDisplayer.getTotalDisplayCallCount(), "Display should be called exactly once");
        assertEquals(1, spyDisplayer.getDisplayCallCount(), "Display without title should be called once");
        assertTrue(spyDisplayer.wasDisplayCalledWithoutTitle(), "Display without title should have been called");
        assertEquals(chart, spyDisplayer.getLastChart(), "Same chart instance should be passed to displayer");
    }

    @Test
    public void testDisplayChartWithPreferredSize() {
        MockChartDisplayer spyDisplayer = new MockChartDisplayer();
        TradingChartFactory factory = new TradingChartFactory();
        ChartWorkflow workflow = new ChartWorkflow(factory, spyDisplayer, ChartStorage.noOp());
        Dimension preferredSize = new Dimension(1280, 720);

        JFreeChart chart = workflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
        workflow.displayChart(chart, "Sized Window", preferredSize);

        assertEquals(preferredSize, spyDisplayer.getLastPreferredSize());
        assertEquals("Sized Window", spyDisplayer.getLastWindowTitle());
        assertEquals(chart, spyDisplayer.getLastChart());
    }

    @Test
    public void testChartLegendNotDuplicatedWhenReusingChartWorkflow() {
        // 使用依赖注入的 spy 功能来防止实际图表显示
        MockChartDisplayer spyDisplayer = new MockChartDisplayer();
        TradingChartFactory factory = new TradingChartFactory();
        RecordingChartStorage storage = new RecordingChartStorage();
        ChartWorkflow makerWithSave = new ChartWorkflow(factory, spyDisplayer, storage);

        // 创建图表
        JFreeChart chart = makerWithSave.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);

        // 在显示之前统计图例项数量
        int legendItemCountBefore = countLegendItems(chart);

        // 显示图表（这不应修改原图表，因为我们使用的是监控方式）。
        makerWithSave.displayChart(chart);

        // 验证显示已调用
        assertEquals(1, spyDisplayer.getTotalDisplayCallCount(), "Display should be called once");

        // 显示后统计图例项
        int legendItemCountAfter = countLegendItems(chart);

        // 图例项不应发生变化
        assertEquals(legendItemCountBefore, legendItemCountAfter,
                "Legend items should not be duplicated when reusing ChartWorkflow instance");

        // 保存图表图像（使用相同的图表实例）。
        makerWithSave.saveChartImage(chart, barSeries, "Test Chart");

        // 保存后统计图例项数量
        int legendItemCountAfterSave = countLegendItems(chart);

        // 图例项不应发生变化
        assertEquals(legendItemCountBefore, legendItemCountAfterSave,
                "Legend items should not be duplicated after save operation");
        assertEquals(1, storage.saveCount, "Save should be routed to storage once");
    }

    private int countLegendItems(JFreeChart chart) {
        // 统计包含图例的副标题在 JFreeChart 中的数量
        int subtitleCount = chart.getSubtitleCount();
        // 筛选以仅计数 LegendTitle 实例
        int legendCount = 0;
        for (int i = 0; i < subtitleCount; i++) {
            if (chart.getSubtitle(i) instanceof LegendTitle) {
                legendCount++;
            }
        }
        return legendCount;
    }

    // ========== 使用自定义目录测试的 saveChartImage ==========

    @Test
    public void testSaveChartImageWithPathDirectory() throws IOException {
        Path customDir = Files.createTempDirectory("ChartWorkflow-custom-dir");
        try {
            JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
            Optional<Path> result = chartWorkflow.saveChartImage(chart, barSeries, customDir, 640, 360);

            assertTrue(result.isPresent(), "Chart should be saved to custom directory");
            assertTrue(Files.exists(result.get()), "Saved chart file should exist");
            assertTrue(result.get().startsWith(customDir), "Chart should be saved in the specified directory");
            assertTrue(Files.isRegularFile(result.get()), "Saved path should be a file");
            assertTrue(result.get().toString().endsWith(".jpg"), "Saved file should have .jpg extension");
        } finally {
            if (Files.exists(customDir)) {
                Files.walk(customDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
        }
    }

    @Test
    public void testSaveChartImageWithPathDirectoryCreatesDirectories() throws IOException {
        Path customDir = Files.createTempDirectory("ChartWorkflow-custom-dir");
        Path nestedDir = customDir.resolve("nested").resolve("subdirectory");
        try {
            JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
            Optional<Path> result = chartWorkflow.saveChartImage(chart, barSeries, nestedDir, 640, 360);

            assertTrue(result.isPresent(), "Chart should be saved even to nested directory");
            assertTrue(Files.exists(result.get()), "Saved chart file should exist");
            assertTrue(Files.exists(nestedDir), "Nested directories should be created");
            assertTrue(result.get().startsWith(nestedDir), "Chart should be saved in the nested directory");
        } finally {
            if (Files.exists(customDir)) {
                Files.walk(customDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
        }
    }

    @Test
    public void testSaveChartImageWithPathDirectoryUsesCustomDirectoryNotConstructorDirectory() throws IOException {
        Path constructorDir = Files.createTempDirectory("ChartWorkflow-constructor-dir");
        Path customDir = Files.createTempDirectory("ChartWorkflow-custom-dir");
        try {
            ChartWorkflow makerWithConstructorDir = new ChartWorkflow(constructorDir.toString());
            JFreeChart chart = makerWithConstructorDir.createTradingRecordChart(barSeries, "Test Strategy",
                    tradingRecord);

            // 保存到自定义目录（非构造方法目录）
            Optional<Path> result = makerWithConstructorDir.saveChartImage(chart, barSeries, customDir, 640, 360);

            assertTrue(result.isPresent(), "Chart should be saved");
            assertTrue(result.get().startsWith(customDir),
                    "Chart should be saved in custom directory, not constructor directory");
            assertFalse(result.get().startsWith(constructorDir), "Chart should NOT be saved in constructor directory");
        } finally {
            if (Files.exists(constructorDir)) {
                Files.walk(constructorDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
            if (Files.exists(customDir)) {
                Files.walk(customDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
        }
    }

    @Test
    public void testSaveChartImageWithPathDirectoryWorksWithoutConstructorDirectory() throws IOException {
        Path customDir = Files.createTempDirectory("ChartWorkflow-custom-dir");
        try {
            // ChartWorkflow 创建时未设置保存目录
            ChartWorkflow makerWithoutDir = new ChartWorkflow();
            JFreeChart chart = makerWithoutDir.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);

            // 应该仍然可以通过自定义目录参数来使用。
            Optional<Path> result = makerWithoutDir.saveChartImage(chart, barSeries, customDir, 640, 360);

            assertTrue(result.isPresent(),
                    "Chart should be saved even when ChartWorkflow has no constructor directory");
            assertTrue(Files.exists(result.get()), "Saved chart file should exist");
            assertTrue(result.get().startsWith(customDir), "Chart should be saved in the specified custom directory");
        } finally {
            if (Files.exists(customDir)) {
                Files.walk(customDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
        }
    }

    @Test
    public void testSaveChartImageWithPathDirectoryRejectsNullPath() {
        JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
        assertThrows(IllegalArgumentException.class, () -> chartWorkflow.saveChartImage(chart, barSeries, (Path) null),
                "Should reject null Path directory");
    }

    @Test
    public void testSaveChartImageWithPathDirectoryRejectsNullChart() throws IOException {
        Path customDir = Files.createTempDirectory("ChartWorkflow-custom-dir");
        try {
            assertThrows(IllegalArgumentException.class, () -> chartWorkflow.saveChartImage(null, barSeries, customDir),
                    "Should reject null chart when saving to Path directory");
        } finally {
            if (Files.exists(customDir)) {
                Files.walk(customDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
        }
    }

    @Test
    public void testSaveChartImageWithPathDirectoryRejectsNullSeries() throws IOException {
        Path customDir = Files.createTempDirectory("ChartWorkflow-custom-dir");
        try {
            JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
            assertThrows(IllegalArgumentException.class, () -> chartWorkflow.saveChartImage(chart, null, customDir),
                    "Should reject null BarSeries when saving to Path directory");
        } finally {
            if (Files.exists(customDir)) {
                Files.walk(customDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
        }
    }

    @Test
    public void testSaveChartImageWithStringDirectory() throws IOException {
        Path customDir = Files.createTempDirectory("ChartWorkflow-custom-dir");
        try {
            JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
            Optional<Path> result = chartWorkflow.saveChartImage(chart, barSeries, null, customDir.toString(), 640,
                    360);

            assertTrue(result.isPresent(), "Chart should be saved to custom directory");
            assertTrue(Files.exists(result.get()), "Saved chart file should exist");
            assertTrue(result.get().startsWith(customDir), "Chart should be saved in the specified directory");
            assertTrue(Files.isRegularFile(result.get()), "Saved path should be a file");
            assertTrue(result.get().toString().endsWith(".jpg"), "Saved file should have .jpg extension");
        } finally {
            if (Files.exists(customDir)) {
                Files.walk(customDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
        }
    }

    @Test
    public void testSaveChartImageWithStringDirectoryAndFileName() throws IOException {
        Path customDir = Files.createTempDirectory("ChartWorkflow-custom-dir");
        try {
            JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
            String customFileName = "MyCustomChart";
            Optional<Path> result = chartWorkflow.saveChartImage(chart, barSeries, customFileName, customDir.toString(),
                    640, 360);

            assertTrue(result.isPresent(), "Chart should be saved to custom directory");
            assertTrue(Files.exists(result.get()), "Saved chart file should exist");
            assertTrue(result.get().startsWith(customDir), "Chart should be saved in the specified directory");
            assertTrue(result.get().toString().contains(customFileName), "Saved file should contain custom filename");
            assertTrue(result.get().toString().endsWith(".jpg"), "Saved file should have .jpg extension");
        } finally {
            if (Files.exists(customDir)) {
                Files.walk(customDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
        }
    }

    @Test
    public void testSaveChartImageWithStringDirectoryUsesCustomDirectoryNotConstructorDirectory() throws IOException {
        Path constructorDir = Files.createTempDirectory("ChartWorkflow-constructor-dir");
        Path customDir = Files.createTempDirectory("ChartWorkflow-custom-dir");
        try {
            ChartWorkflow makerWithConstructorDir = new ChartWorkflow(constructorDir.toString());
            JFreeChart chart = makerWithConstructorDir.createTradingRecordChart(barSeries, "Test Strategy",
                    tradingRecord);

            // 保存到自定义目录（非构造方法目录）
            Optional<Path> result = makerWithConstructorDir.saveChartImage(chart, barSeries, null, customDir.toString(),
                    640, 360);

            assertTrue(result.isPresent(), "Chart should be saved");
            assertTrue(result.get().startsWith(customDir),
                    "Chart should be saved in custom directory, not constructor directory");
            assertFalse(result.get().startsWith(constructorDir), "Chart should NOT be saved in constructor directory");
        } finally {
            if (Files.exists(constructorDir)) {
                Files.walk(constructorDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
            if (Files.exists(customDir)) {
                Files.walk(customDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
        }
    }

    @Test
    public void testSaveChartImageWithStringDirectoryWorksWithoutConstructorDirectory() throws IOException {
        Path customDir = Files.createTempDirectory("ChartWorkflow-custom-dir");
        try {
            // ChartWorkflow 创建时未设置保存目录
            ChartWorkflow makerWithoutDir = new ChartWorkflow();
            JFreeChart chart = makerWithoutDir.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);

            // 应该仍然可以通过自定义目录参数来使用。
            Optional<Path> result = makerWithoutDir.saveChartImage(chart, barSeries, null, customDir.toString(), 640,
                    360);

            assertTrue(result.isPresent(),
                    "Chart should be saved even when ChartWorkflow has no constructor directory");
            assertTrue(Files.exists(result.get()), "Saved chart file should exist");
            assertTrue(result.get().startsWith(customDir), "Chart should be saved in the specified custom directory");
        } finally {
            if (Files.exists(customDir)) {
                Files.walk(customDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
        }
    }

    @Test
    public void testSaveChartImageWithStringDirectoryRejectsNullDirectory() {
        JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
        assertThrows(IllegalArgumentException.class,
                () -> chartWorkflow.saveChartImage(chart, barSeries, null, (String) null),
                "Should reject null String directory");
    }

    @Test
    public void testSaveChartImageWithStringDirectoryRejectsEmptyDirectory() {
        JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
        assertThrows(IllegalArgumentException.class, () -> chartWorkflow.saveChartImage(chart, barSeries, null, ""),
                "Should reject empty String directory");
    }

    @Test
    public void testSaveChartImageWithStringDirectoryRejectsBlankDirectory() {
        JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
        assertThrows(IllegalArgumentException.class, () -> chartWorkflow.saveChartImage(chart, barSeries, null, "   "),
                "Should reject blank String directory");
    }

    @Test
    public void testSaveChartImageWithStringDirectoryRejectsNullChart() throws IOException {
        Path customDir = Files.createTempDirectory("ChartWorkflow-custom-dir");
        try {
            assertThrows(IllegalArgumentException.class,
                    () -> chartWorkflow.saveChartImage(null, barSeries, null, customDir.toString()),
                    "Should reject null chart");
        } finally {
            if (Files.exists(customDir)) {
                Files.walk(customDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
        }
    }

    @Test
    public void testSaveChartImageWithStringDirectoryRejectsNullSeries() throws IOException {
        Path customDir = Files.createTempDirectory("ChartWorkflow-custom-dir");
        try {
            JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
            assertThrows(IllegalArgumentException.class,
                    () -> chartWorkflow.saveChartImage(chart, null, null, customDir.toString()),
                    "Should reject null series");
        } finally {
            if (Files.exists(customDir)) {
                Files.walk(customDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
        }
    }

    @Test
    public void testSaveChartImageWithStringDirectoryAutoGeneratesFileNameWhenNull() throws IOException {
        Path customDir = Files.createTempDirectory("ChartWorkflow-custom-dir");
        try {
            JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
            Optional<Path> result = chartWorkflow.saveChartImage(chart, barSeries, null, customDir.toString(), 640,
                    360);

            assertTrue(result.isPresent(), "Chart should be saved even with null filename");
            assertTrue(Files.exists(result.get()), "Saved chart file should exist");
            // 当文件名为空时，应使用图表标题或序列名称
            String fileName = result.get().getFileName().toString();
            assertTrue(fileName.endsWith(".jpg"), "File should have .jpg extension");
            assertFalse(fileName.isEmpty(), "File should have a generated name");
        } finally {
            if (Files.exists(customDir)) {
                Files.walk(customDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
        }
    }

    @Test
    public void testSaveChartImageWithStringDirectoryUsesProvidedFileName() throws IOException {
        Path customDir = Files.createTempDirectory("ChartWorkflow-custom-dir");
        try {
            JFreeChart chart = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
            String expectedFileName = "MyCustomChartName";
            Optional<Path> result = chartWorkflow.saveChartImage(chart, barSeries, expectedFileName,
                    customDir.toString(), 640, 360);

            assertTrue(result.isPresent(), "Chart should be saved");
            assertTrue(Files.exists(result.get()), "Saved chart file should exist");
            String actualFileName = result.get().getFileName().toString();
            assertTrue(actualFileName.contains(expectedFileName), "File should contain the provided filename");
            assertTrue(actualFileName.endsWith(".jpg"), "File should have .jpg extension");
        } finally {
            if (Files.exists(customDir)) {
                Files.walk(customDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
        }
    }

    @Test
    public void testSaveChartImageWithPathAndStringDirectoryProduceSameResult() throws IOException {
        Path customDir = Files.createTempDirectory("ChartWorkflow-custom-dir");
        try {
            JFreeChart chart1 = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);
            JFreeChart chart2 = chartWorkflow.createTradingRecordChart(barSeries, "Test Strategy", tradingRecord);

            Optional<Path> resultPath = chartWorkflow.saveChartImage(chart1, barSeries, customDir, 640, 360);
            Optional<Path> resultString = chartWorkflow.saveChartImage(chart2, barSeries, null, customDir.toString(),
                    640, 360);

            assertTrue(resultPath.isPresent(), "Path version should save chart");
            assertTrue(resultString.isPresent(), "String version should save chart");
            assertTrue(Files.exists(resultPath.get()), "Path version file should exist");
            assertTrue(Files.exists(resultString.get()), "String version file should exist");
            // 两者都应保存到同一个目录中
            assertEquals(resultPath.get().getParent(), resultString.get().getParent(),
                    "Both methods should save to the same directory");
        } finally {
            if (Files.exists(customDir)) {
                Files.walk(customDir).sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            }
        }
    }

    // ========== 带标题的 ChartPlan 显示测试 ==========

    @Test
    public void testDisplayChartPlanUsesTitleFromPlan() {
        // 创建一个记录窗口标题的模拟显示器
        MockChartDisplayer mockDisplayer = new MockChartDisplayer();
        TradingChartFactory factory = new TradingChartFactory();
        ChartWorkflow workflow = new ChartWorkflow(factory, mockDisplayer, ChartStorage.noOp());

        // 创建一个带有标题的图表计划
        String expectedTitle = "Test Chart Title";
        ChartPlan plan = workflow.builder().withSeries(barSeries).withTitle(expectedTitle).toPlan();

        // 显示计划
        workflow.display(plan);

        // 验证窗口标题是否正确传递
        assertEquals(expectedTitle, mockDisplayer.getLastWindowTitle(),
                "Window title should match the title from ChartPlan");
        assertNotNull(mockDisplayer.getLastChart(), "Chart should have been passed to displayer");
    }

    @Test
    public void testDisplayChartPlanUsesDefaultWhenTitleIsNull() {
        // 创建一个记录窗口标题的模拟显示器
        MockChartDisplayer mockDisplayer = new MockChartDisplayer();
        TradingChartFactory factory = new TradingChartFactory();
        ChartWorkflow workflow = new ChartWorkflow(factory, mockDisplayer, ChartStorage.noOp());

        // 创建一个没有标题的图表计划（空）
        ChartPlan plan = workflow.builder()
                .withSeries(barSeries)
                // 不调用 withTitle() - 标题将为空
                .toPlan();

        // 显示计划
        workflow.display(plan);

        // 验证默认行为（无窗口标题表示使用默认设置）
        assertNull(mockDisplayer.getLastWindowTitle(),
                "Window title should be null when plan title is null, triggering default behavior");
        assertTrue(mockDisplayer.wasDisplayCalledWithoutTitle(),
                "display(chart) should have been called (without window title parameter)");
        assertNotNull(mockDisplayer.getLastChart(), "Chart should have been passed to displayer");
    }

    @Test
    public void testDisplayChartPlanUsesDefaultWhenTitleIsEmpty() {
        // 创建一个记录窗口标题的模拟显示器
        MockChartDisplayer mockDisplayer = new MockChartDisplayer();
        TradingChartFactory factory = new TradingChartFactory();
        ChartWorkflow workflow = new ChartWorkflow(factory, mockDisplayer, ChartStorage.noOp());

        // 创建一个带有空标题的图表计划。
        ChartPlan plan = workflow.builder().withSeries(barSeries).withTitle("").toPlan();

        // 显示计划
        workflow.display(plan);

        // 验证默认行为（空标题意味着使用默认设置）
        assertNull(mockDisplayer.getLastWindowTitle(),
                "Window title should be null when plan title is empty, triggering default behavior");
        assertTrue(mockDisplayer.wasDisplayCalledWithoutTitle(),
                "display(chart) should have been called (without window title parameter)");
        assertNotNull(mockDisplayer.getLastChart(), "Chart should have been passed to displayer");
    }

    @Test
    public void testDisplayChartPlanUsesDefaultWhenTitleIsBlank() {
        // 创建一个记录窗口标题的模拟显示器
        MockChartDisplayer mockDisplayer = new MockChartDisplayer();
        TradingChartFactory factory = new TradingChartFactory();
        ChartWorkflow workflow = new ChartWorkflow(factory, mockDisplayer, ChartStorage.noOp());

        // 创建一个图表计划，标题为空（仅包含空白空间）
        ChartPlan plan = workflow.builder().withSeries(barSeries).withTitle("   ").toPlan();

        // 显示计划
        workflow.display(plan);

        // 验证默认行为（标题为空表示使用默认设置）
        assertNull(mockDisplayer.getLastWindowTitle(),
                "Window title should be null when plan title is blank, triggering default behavior");
        assertTrue(mockDisplayer.wasDisplayCalledWithoutTitle(),
                "display(chart) should have been called (without window title parameter)");
        assertNotNull(mockDisplayer.getLastChart(), "Chart should have been passed to displayer");
    }

    @Test
    public void testDisplayChartPlanWithExplicitWindowTitleOverridesPlanTitle() {
        // 创建一个记录窗口标题的模拟显示器
        MockChartDisplayer mockDisplayer = new MockChartDisplayer();
        TradingChartFactory factory = new TradingChartFactory();
        ChartWorkflow workflow = new ChartWorkflow(factory, mockDisplayer, ChartStorage.noOp());

        // 创建一个带有标题的图表计划
        ChartPlan plan = workflow.builder().withSeries(barSeries).withTitle("Plan Title").toPlan();

        // 以明确的窗口标题显示计划（应覆盖计划标题）。
        String explicitTitle = "Explicit Window Title";
        workflow.display(plan, explicitTitle);

        // 请验证使用的是明确的窗口标题，而非计划标题。
        assertEquals(explicitTitle, mockDisplayer.getLastWindowTitle(),
                "Explicit window title should override plan title");
        assertNotNull(mockDisplayer.getLastChart(), "Chart should have been passed to displayer");
    }

    @Test
    public void testDisplayChartPlanWithPreferredSizeRejectsNullPlanBeforeFallbackTitleLookup() {
        MockChartDisplayer mockDisplayer = new MockChartDisplayer();
        TradingChartFactory factory = new TradingChartFactory();
        ChartWorkflow workflow = new ChartWorkflow(factory, mockDisplayer, ChartStorage.noOp());

        NullPointerException thrown = assertThrows(NullPointerException.class,
                () -> workflow.display(null, null, new Dimension(1280, 720)));

        assertEquals("Chart plan cannot be null", thrown.getMessage());
        assertNull(mockDisplayer.getLastChart(), "Displayer should not be invoked when plan validation fails");
    }

    private static BufferedImage decodeImage(byte[] bytes) throws IOException {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
        assertNotNull(image, "Encoded chart bytes should decode into an image");
        return image;
    }

    private static void assertSourceOrdinalLabels(XYPlot plot, int sourcePositionNumber) {
        String buyPrefix = "B" + sourcePositionNumber + " @";
        String sellPrefix = "S" + sourcePositionNumber + " @";
        assertTrue(
                plot.getAnnotations()
                        .stream()
                        .filter(XYTextAnnotation.class::isInstance)
                        .map(XYTextAnnotation.class::cast)
                        .map(XYTextAnnotation::getText)
                        .anyMatch(text -> text.startsWith(buyPrefix)),
                "Buy annotation should use the source position number");
        assertTrue(
                plot.getAnnotations()
                        .stream()
                        .filter(XYTextAnnotation.class::isInstance)
                        .map(XYTextAnnotation.class::cast)
                        .map(XYTextAnnotation::getText)
                        .anyMatch(text -> text.startsWith(sellPrefix)),
                "Sell annotation should use the source position number");

        Collection<?> markers = plot.getDomainMarkers(Layer.BACKGROUND);
        assertNotNull(markers, "Position band should be present");
        assertTrue(
                markers.stream()
                        .filter(IntervalMarker.class::isInstance)
                        .map(IntervalMarker.class::cast)
                        .map(IntervalMarker::getLabel)
                        .anyMatch(("Position " + sourcePositionNumber)::equals),
                "Position band should use the source position number");
    }

    private static final class RecordingChartStorage implements ChartStorage {
        private int saveCount;
        private JFreeChart lastChart;
        private BarSeries lastSeries;
        private int lastWidth;
        private int lastHeight;

        @Override
        public Optional<Path> save(JFreeChart chart, BarSeries series, String chartTitle, int width, int height) {
            saveCount++;
            lastChart = chart;
            lastSeries = series;
            lastWidth = width;
            lastHeight = height;
            return Optional.of(Path.of("recorded-chart.jpg"));
        }
    }

    /**
     * ChartDisplayer 的间谍实现，用于跟踪所有显示调用以进行测试目的。这可以防止在测试过程中实际显示图表，同时允许验证显示行为。
     */
    private static class MockChartDisplayer implements ChartDisplayer {
        private JFreeChart lastChart;
        private String lastWindowTitle;
        private Dimension lastPreferredSize;
        private boolean displayWithoutTitleCalled;
        private int displayCallCount = 0;
        private int displayWithTitleCallCount = 0;
        private final java.util.List<DisplayCall> allCalls = new java.util.ArrayList<>();

        /**
         * 为了跟踪目的，表示一个单独的显示调用
         */
        private static class DisplayCall {
            final JFreeChart chart;
            final String windowTitle;
            final boolean hadTitle;

            DisplayCall(JFreeChart chart, String windowTitle, boolean hadTitle) {
                this.chart = chart;
                this.windowTitle = windowTitle;
                this.hadTitle = hadTitle;
            }
        }

        @Override
        public void display(JFreeChart chart) {
            this.lastChart = chart;
            this.lastWindowTitle = null;
            this.lastPreferredSize = null;
            this.displayWithoutTitleCalled = true;
            this.displayCallCount++;
            this.allCalls.add(new DisplayCall(chart, null, false));
        }

        @Override
        public void display(JFreeChart chart, String windowTitle) {
            this.lastChart = chart;
            this.lastWindowTitle = windowTitle;
            this.lastPreferredSize = null;
            this.displayWithoutTitleCalled = false;
            this.displayWithTitleCallCount++;
            this.allCalls.add(new DisplayCall(chart, windowTitle, true));
        }

        public void display(JFreeChart chart, Dimension preferredSize) {
            this.lastChart = chart;
            this.lastWindowTitle = null;
            this.lastPreferredSize = preferredSize;
            this.displayWithoutTitleCalled = true;
            this.displayCallCount++;
            this.allCalls.add(new DisplayCall(chart, null, false));
        }

        @Override
        public void display(JFreeChart chart, String windowTitle, Dimension preferredSize) {
            this.lastChart = chart;
            this.lastWindowTitle = windowTitle;
            this.lastPreferredSize = preferredSize;
            this.displayWithoutTitleCalled = false;
            this.displayWithTitleCallCount++;
            this.allCalls.add(new DisplayCall(chart, windowTitle, true));
        }

        JFreeChart getLastChart() {
            return lastChart;
        }

        String getLastWindowTitle() {
            return lastWindowTitle;
        }

        Dimension getLastPreferredSize() {
            return lastPreferredSize;
        }

        boolean wasDisplayCalledWithoutTitle() {
            return displayWithoutTitleCalled;
        }

        /**
         * 返回 display()调用总数（不包括标题）。
         */
        int getDisplayCallCount() {
            return displayCallCount;
        }

        /**
         * 返回包含标题的显示调用总数。
         */
        int getDisplayWithTitleCallCount() {
            return displayWithTitleCallCount;
        }

        /**
         * 返回显示调用的总次数（两种变体）。
         */
        int getTotalDisplayCallCount() {
            return displayCallCount + displayWithTitleCallCount;
        }

    }

}
