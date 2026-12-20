/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.renderer;

import org.jfree.chart.JFreeChart;
import org.jfree.chart.ChartFactory;
import org.jfree.chart.plot.XYPlot;
import org.jfree.data.xy.DefaultOHLCDataset;
import org.junit.jupiter.api.Test;

import java.awt.*;

import static org.junit.jupiter.api.Assertions.*;

import ta4jexamples.charting.ChartingTestFixtures;

/**
 * {@link BaseCandleStickRenderer} 的单元测试
 */
public class BaseCandleStickRendererTest {

    @Test
    public void testConstructor() {
        BaseCandleStickRenderer renderer = new BaseCandleStickRenderer();
        assertNotNull(renderer, "Renderer should not be null");
    }

    @Test
    public void testGetItemPaintUpCandle() {
        BaseCandleStickRenderer renderer = new BaseCandleStickRenderer();

        // 创建一个显示上涨 K 线图数据的图表（收盘价 > 开盘价）
        DefaultOHLCDataset dataset = ChartingTestFixtures.singleCandleDataset(true);
        JFreeChart chart = ChartFactory.createCandlestickChart("Test", "Time", "Price", dataset, true);
        XYPlot plot = chart.getXYPlot();
        plot.setRenderer(renderer);

        // 测试 K 线颜色
        Paint paint = renderer.getItemPaint(0, 0);
        assertNotNull(paint, "Paint should not be null");
        assertTrue(paint instanceof Color, "Paint should be green for up candle");
    }

    @Test
    public void testGetItemPaintDownCandle() {
        BaseCandleStickRenderer renderer = new BaseCandleStickRenderer();

        // 创建一个显示下降 K 线图数据的图表（收盘价 < 开盘价）
        DefaultOHLCDataset dataset = ChartingTestFixtures.singleCandleDataset(false);
        JFreeChart chart = ChartFactory.createCandlestickChart("Test", "Time", "Price", dataset, true);
        XYPlot plot = chart.getXYPlot();
        plot.setRenderer(renderer);

        // 测试 K 线图颜色
        Paint paint = renderer.getItemPaint(0, 0);
        assertNotNull(paint, "Paint should not be null");
        assertTrue(paint instanceof Color, "Paint should be red for down candle");
    }

    @Test
    public void testGetItemPaintWithNullDataset() {
        BaseCandleStickRenderer renderer = new BaseCandleStickRenderer();

        // 创建一个空数据集的图表
        JFreeChart chart = ChartFactory.createCandlestickChart("Test", "Time", "Price", null, true);
        XYPlot plot = chart.getXYPlot();
        plot.setRenderer(renderer);

        // 应优雅地处理空数据集的问题
        Paint paint = renderer.getItemPaint(0, 0);
        assertNotNull(paint, "Paint should not be null even with null dataset");
    }

    @Test
    public void testGetItemPaintWithNonOHLCDataset() {
        BaseCandleStickRenderer renderer = new BaseCandleStickRenderer();

        // 使用非 OHLC 数据集创建图表
        JFreeChart chart = ChartFactory.createXYLineChart("Test", "Time", "Price", null);
        XYPlot plot = chart.getXYPlot();
        plot.setRenderer(renderer);

        // 应该能够妥善处理非 OHLC 数据集
        Paint paint = renderer.getItemPaint(0, 0);
        assertNotNull(paint, "Paint should not be null even with non-OHLC dataset");
    }

    @Test
    public void testGetItemPaintWithNullValues() {
        BaseCandleStickRenderer renderer = new BaseCandleStickRenderer();

        // 创建一个包含空值的数据集
        DefaultOHLCDataset dataset = ChartingTestFixtures.candleDatasetWithZeros();
        JFreeChart chart = ChartFactory.createCandlestickChart("Test", "Time", "Price", dataset, true);
        XYPlot plot = chart.getXYPlot();
        plot.setRenderer(renderer);

        // 应优雅地处理 null 值
        Paint paint = renderer.getItemPaint(0, 0);
        assertNotNull(paint, "Paint should not be null even with null values");
    }

    @Test
    public void testGetItemPaintWithInvalidIndices() {
        BaseCandleStickRenderer renderer = new BaseCandleStickRenderer();

        DefaultOHLCDataset dataset = ChartingTestFixtures.singleCandleDataset(true);
        JFreeChart chart = ChartFactory.createCandlestickChart("Test", "Time", "Price", dataset, true);
        XYPlot plot = chart.getXYPlot();
        plot.setRenderer(renderer);

        // 使用无效的索引进行测试时不应抛出异常。
        try {
            Paint paint1 = renderer.getItemPaint(-1, 0);
            Paint paint2 = renderer.getItemPaint(0, -1);
            Paint paint3 = renderer.getItemPaint(100, 100);
            // 请验证油漆参数不为空。
            assertNotNull(paint1, "Paint for invalid row should not be null");
            assertNotNull(paint2, "Paint for invalid column should not be null");
            assertNotNull(paint3, "Paint for out of bounds should not be null");
        } catch (Exception e) {
            fail("Should not throw exception with invalid indices: " + e.getMessage());
        }
    }

    @Test
    public void testMultipleCalls() {
        BaseCandleStickRenderer renderer = new BaseCandleStickRenderer();

        DefaultOHLCDataset dataset = ChartingTestFixtures.singleCandleDataset(true);
        JFreeChart chart = ChartFactory.createCandlestickChart("Test", "Time", "Price", dataset, true);
        XYPlot plot = chart.getXYPlot();
        plot.setRenderer(renderer);

        // 测试多个对 getItemPaint 的调用
        Paint paint1 = renderer.getItemPaint(0, 0);
        Paint paint2 = renderer.getItemPaint(0, 0);

        assertNotNull(paint1, "First call should return non-null paint");
        assertNotNull(paint2, "Second call should return non-null paint");
        assertEquals(paint1, paint2, "Multiple calls should return same paint");
    }

    @Test
    public void testUpCandleLogic() {
        BaseCandleStickRenderer renderer = new BaseCandleStickRenderer();

        // 创建数据集，其中收盘价高于开盘价（上涨 K 线）
        DefaultOHLCDataset dataset = ChartingTestFixtures.singleCandleDataset(true);
        JFreeChart chart = ChartFactory.createCandlestickChart("Test", "Time", "Price", dataset, true);
        XYPlot plot = chart.getXYPlot();
        plot.setRenderer(renderer);

        Paint paint = renderer.getItemPaint(0, 0);
        assertNotNull(paint, "Paint should not be null");
        // 如果 K 线上升，颜色应为绿色。
        assertTrue(paint instanceof Color, "Should return a Color object");
    }

    @Test
    public void testDownCandleLogic() {
        BaseCandleStickRenderer renderer = new BaseCandleStickRenderer();

        // 创建数据集，其中收盘价低于开盘价（下跌 K 线）
        DefaultOHLCDataset dataset = ChartingTestFixtures.singleCandleDataset(false);
        JFreeChart chart = ChartFactory.createCandlestickChart("Test", "Time", "Price", dataset, true);
        XYPlot plot = chart.getXYPlot();
        plot.setRenderer(renderer);

        Paint paint = renderer.getItemPaint(0, 0);
        assertNotNull(paint, "Paint should not be null");
        // 如果 K 线下降，颜色应为红色。
        assertTrue(paint instanceof Color, "Should return a Color object");
    }

    @Test
    public void testUpCandleColorMatchesTradingView() {
        BaseCandleStickRenderer renderer = new BaseCandleStickRenderer();

        // 创建包含高于开盘价成交量的数据集
        DefaultOHLCDataset dataset = ChartingTestFixtures.singleCandleDataset(true);
        JFreeChart chart = ChartFactory.createCandlestickChart("Test", "Time", "Price", dataset, true);
        XYPlot plot = chart.getXYPlot();
        plot.setRenderer(renderer);

        Paint paint = renderer.getItemPaint(0, 0);
        assertNotNull(paint, "Paint should not be null");
        assertTrue(paint instanceof Color, "Paint should be a Color");

        Color color = (Color) paint;
        // TradingView 的默认阳线颜色：#26A69A（RGB：38, 166, 154）
        assertEquals(38, color.getRed(), "Up candle red component should match TradingView");
        assertEquals(166, color.getGreen(), "Up candle green component should match TradingView");
        assertEquals(154, color.getBlue(), "Up candle blue component should match TradingView");
        assertEquals(BaseCandleStickRenderer.DEFAULT_UP_COLOR, color, "Up candle color should match DEFAULT_UP_COLOR");
    }

    @Test
    public void testDownCandleColorMatchesTradingView() {
        BaseCandleStickRenderer renderer = new BaseCandleStickRenderer();

        // 创建具有下降 K 线的数据集（收盘价 < 开盘价）
        DefaultOHLCDataset dataset = ChartingTestFixtures.singleCandleDataset(false);
        JFreeChart chart = ChartFactory.createCandlestickChart("Test", "Time", "Price", dataset, true);
        XYPlot plot = chart.getXYPlot();
        plot.setRenderer(renderer);

        Paint paint = renderer.getItemPaint(0, 0);
        assertNotNull(paint, "Paint should not be null");
        assertTrue(paint instanceof Color, "Paint should be a Color");

        Color color = (Color) paint;
        // TradingView 的默认悲观 K 线颜色：#EF5350（RGB：239, 83, 80）
        assertEquals(239, color.getRed(), "Down candle red component should match TradingView");
        assertEquals(83, color.getGreen(), "Down candle green component should match TradingView");
        assertEquals(80, color.getBlue(), "Down candle blue component should match TradingView");
        assertEquals(BaseCandleStickRenderer.DEFAULT_DOWN_COLOR, color,
                "Down candle color should match DEFAULT_DOWN_COLOR");
    }

    @Test
    public void testColorConstantsAreTradingViewColors() {
        // 验证颜色常量与 TradingView 的确切颜色匹配
        Color upColor = BaseCandleStickRenderer.DEFAULT_UP_COLOR;
        Color downColor = BaseCandleStickRenderer.DEFAULT_DOWN_COLOR;

        // TradingView 的默认阳线颜色：#26A69A
        assertEquals(38, upColor.getRed(), "DEFAULT_UP_COLOR red should be 38");
        assertEquals(166, upColor.getGreen(), "DEFAULT_UP_COLOR green should be 166");
        assertEquals(154, upColor.getBlue(), "DEFAULT_UP_COLOR blue should be 154");

        // TradingView 的默认阴线颜色：#EF5350
        assertEquals(239, downColor.getRed(), "DEFAULT_DOWN_COLOR red should be 239");
        assertEquals(83, downColor.getGreen(), "DEFAULT_DOWN_COLOR green should be 83");
        assertEquals(80, downColor.getBlue(), "DEFAULT_DOWN_COLOR blue should be 80");
    }

}
