/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.storage;

import org.jfree.chart.ChartFactory;
import org.jfree.chart.JFreeChart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

import ta4jexamples.charting.ChartingTestFixtures;

/**
 * {@link FileSystemChartStorage} 的单元测试
 */
class FileSystemChartStorageTest {

    private FileSystemChartStorage storage;
    private BarSeries barSeries;
    private JFreeChart chart;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        storage = new FileSystemChartStorage(tempDir);
        barSeries = ChartingTestFixtures.standardDailySeries();
        chart = ChartFactory.createCandlestickChart("Test Chart", "Date", "Price",
                ChartingTestFixtures.seriesToDataset(barSeries), true);
    }

    @Test
    void testConstructorWithNullPath() {
        assertThrows(NullPointerException.class, () -> new FileSystemChartStorage(null));
    }

    @Test
    void testSaveRejectsOversizedImageBeforeWriting() {
        assertThrows(IllegalArgumentException.class, () -> storage.save(chart, barSeries, "Huge", 100_000, 100_000));
        assertThrows(IllegalArgumentException.class, () -> storage.save(chart, barSeries, "Empty", 0, 600));
    }

    @Test
    void testSaveWithValidInput() {
        Optional<Path> result = storage.save(chart, barSeries, "Test Strategy", 800, 600);

        assertTrue(result.isPresent(), "Save should return a path");
        assertTrue(Files.exists(result.get()), "Chart file should exist");
        assertTrue(Files.isRegularFile(result.get()), "Saved path should be a file");
    }

    @Test
    void testSaveCreatesDirectories() {
        Optional<Path> result = storage.save(chart, barSeries, "Test Strategy", 800, 600);

        assertTrue(result.isPresent());
        Path parent = result.get().getParent();
        assertTrue(Files.exists(parent), "Parent directories should be created");
        assertTrue(Files.isDirectory(parent), "Parent should be a directory");
    }

    @Test
    void testSaveWithNullChart() {
        assertThrows(NullPointerException.class, () -> storage.save(null, barSeries, "Test Strategy", 800, 600));
    }

    @Test
    void testSaveWithNullSeries() {
        assertThrows(NullPointerException.class, () -> storage.save(chart, null, "Test Strategy", 800, 600));
    }

    @Test
    void testPathSanitization() {
        BarSeries seriesWithSpecialChars = ChartingTestFixtures.seriesWithSpecialChars();

        Optional<Path> result = storage.save(chart, seriesWithSpecialChars, "Test:Strategy/Path", 800, 600);

        assertTrue(result.isPresent());
        // 注意：路径可能包含文件系统分隔符，但不含特殊字符
        // 组件名称路径组件本身应该经过消毒处理
        String fileName = result.get().getFileName().toString();
        assertFalse(fileName.contains(":"), "File name should not contain ':'");
        assertFalse(fileName.contains("?"), "File name should not contain '?'");
        assertFalse(fileName.contains("*"), "File name should not contain '*'");
        assertFalse(fileName.contains("<") || fileName.contains(">"), "File name should not contain angle brackets");
    }

    @Test
    void testPathSanitizationWithNullSeriesName() {
        BarSeries seriesWithNullName = new BaseBarSeriesBuilder().build();

        String chartTitle = "Test Strategy";
        Optional<Path> result = storage.save(chart, seriesWithNullName, chartTitle, 800, 600);

        assertTrue(result.isPresent());
        assertTrue(result.get().toString().endsWith(chartTitle.replaceAll(" ", "_") + ".jpg"),
                "Should use chart title for null series name");
    }

    @Test
    void testPathSanitizationWithEmptySeriesName() {
        BarSeries seriesWithEmptyName = new BaseBarSeriesBuilder().withName("").build();

        String chartTitle = "Test Strategy";
        Optional<Path> result = storage.save(chart, seriesWithEmptyName, chartTitle, 800, 600);

        assertTrue(result.isPresent());
        assertTrue(result.get().toString().endsWith(chartTitle.replaceAll(" ", "_") + ".jpg"),
                "Should use chart title for empty series name");
    }

    @Test
    void testPathSanitizationWhitespaceHandling() {
        BarSeries seriesWithWhitespace = new BaseBarSeriesBuilder().withName("Series   Name  With   Spaces").build();

        Optional<Path> result = storage.save(chart, seriesWithWhitespace, "Strategy  Name", 800, 600);

        assertTrue(result.isPresent());
        String pathString = result.get().toString();
        // 空白字符应替换为下划线
        assertFalse(pathString.contains("  "), "Multiple consecutive spaces should be collapsed");
    }

    @Test
    void testPathSanitizationRemovesLeadingAndTrailingDots() {
        BarSeries seriesWithDots = new BaseBarSeriesBuilder().withName("...Series...").build();

        Optional<Path> result = storage.save(chart, seriesWithDots, "...Strategy...", 800, 600);

        assertTrue(result.isPresent());
        String pathString = result.get().toString();
        assertFalse(pathString.contains("..."), "Leading and trailing dots should be removed");
    }

    @Test
    void testSaveWithDifferentChartSizes() {
        Optional<Path> result1 = storage.save(chart, barSeries, "Test Strategy", 1024, 768);
        assertTrue(result1.isPresent(), "Should save with 1024x768");

        Optional<Path> result2 = storage.save(chart, barSeries, "Test Strategy 2", 1920, 1080);
        assertTrue(result2.isPresent(), "Should save with 1920x1080");
    }

    @Test
    void testSaveWithNullChartTitleUsesSeriesName() {
        Optional<Path> result = storage.save(chart, barSeries, null, 800, 600);

        assertTrue(result.isPresent());
    }

    @Test
    void testSaveWithLongChartTitle() {
        String longTitle = "Test Strategy with a very long name that might cause issues "
                + "with path length limits on some file systems";
        Optional<Path> result = storage.save(chart, barSeries, longTitle, 800, 600);

        assertTrue(result.isPresent());
    }

    @Test
    void testSaveIncludesSeriesPeriodDescription() {
        Optional<Path> result = storage.save(chart, barSeries, "Test Strategy", 800, 600);

        assertTrue(result.isPresent());
        // 路径应该具有多个层次（系列/时期/标题）。
        Path parentDir = result.get().getParent();
        assertNotNull(parentDir, "Should have parent directory");
    }

}
