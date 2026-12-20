/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 对 {@link JsonFileBarSeriesDataSource} 类进行单元测试。
 * <p>
 * 此测试类验证在从各种 JSON 输入流加载 K 线序列数据时，{@code JsonFileBarSeriesDataSource}
 * 的行为是否正常，包括有效的 Coinbase 和 Binance 格式数据，以及诸如空输入流这样的边缘情况。
 * </p>
 */
public class JsonBarSeriesDataSourceTest {

    @Test
    public void testLoadCoinbaseInputStream() {
        String jsonFile = "Coinbase-ETH-USD-PT1D-20241105_20251020.json";
        InputStream inputStream = getClass().getClassLoader().getResourceAsStream(jsonFile);
        assumeTrue(inputStream != null, "File " + jsonFile + " does not exist");

        BarSeries series = JsonFileBarSeriesDataSource.DEFAULT_INSTANCE.loadSeries(inputStream);

        assertNotNull(series, "BarSeries should be loaded successfully with deserializer");
        assertTrue(series.getBarCount() > 0, "BarSeries should contain bars");
        assertEquals("CoinbaseData", series.getName(), "Series name should be set correctly");

        // 验证第一个 K 线数据
        var firstBar = series.getBar(0);
        assertNotNull(firstBar, "First bar should not be null");
        assertTrue(firstBar.getClosePrice().doubleValue() > 0, "Close price should be positive");
        assertTrue(firstBar.getVolume().doubleValue() > 0, "Volume should be positive");
    }

    @Test
    public void testLoadBinanceInputStream() {
        String jsonFile = "Binance-ETH-USD-PT5M-20230313_20230315.json";
        InputStream inputStream = getClass().getClassLoader().getResourceAsStream(jsonFile);
        assumeTrue(inputStream != null, "File " + jsonFile + " does not exist");

        BarSeries series = JsonFileBarSeriesDataSource.DEFAULT_INSTANCE.loadSeries(inputStream);

        assertNotNull(series, "BarSeries should be loaded successfully");
        assertTrue(series.getBarCount() > 0, "BarSeries should contain bars");

        // 验证第一个 K 线数据
        var firstBar = series.getBar(0);
        assertNotNull(firstBar, "First bar should not be null");
        assertTrue(firstBar.getClosePrice().doubleValue() > 0, "Close price should be positive");
        assertTrue(firstBar.getVolume().doubleValue() > 0, "Volume should be positive");

    }

    @Test
    public void testLoadNullInputStream() {
        BarSeries series = JsonFileBarSeriesDataSource.DEFAULT_INSTANCE.loadSeries((InputStream) null);
        assertNull(series, "Should return null for null input stream");
    }

    @Test
    public void testLoadSeriesFromValidFile() {
        String jsonFile = "Coinbase-ETH-USD-PT1D-20241105_20251020.json";
        String resourcePath = Objects.requireNonNull(getClass().getClassLoader().getResource(jsonFile)).getPath();

        BarSeries series = JsonFileBarSeriesDataSource.DEFAULT_INSTANCE.loadSeries(resourcePath);

        assertNotNull(series, "BarSeries should be loaded successfully from file");
        assertTrue(series.getBarCount() > 0, "BarSeries should contain bars");
        assertEquals("CoinbaseData", series.getName(), "Series name should be set correctly");

        // 验证第一个 K 线数据
        var firstBar = series.getBar(0);
        assertNotNull(firstBar, "First bar should not be null");
        assertTrue(firstBar.getClosePrice().doubleValue() > 0, "Close price should be positive");
        assertTrue(firstBar.getVolume().doubleValue() > 0, "Volume should be positive");

        // 验证最后一根数据条的信息
        var lastBar = series.getBar(series.getBarCount() - 1);
        assertNotNull(lastBar, "Last bar should not be null");
        assertTrue(lastBar.getClosePrice().doubleValue() > 0, "Last bar close price should be positive");
        assertTrue(lastBar.getVolume().doubleValue() > 0, "Last bar volume should be positive");
    }

    @Test
    public void testLoadSeriesFromNonExistentFile() {
        String nonExistentPath = "non-existent-file.json";

        BarSeries series = JsonFileBarSeriesDataSource.DEFAULT_INSTANCE.loadSeries(nonExistentPath);

        assertNull(series, "Should return null for non-existent file");
    }

    @Test
    public void testLoadSeriesFromNullFilename() {
        BarSeries series = JsonFileBarSeriesDataSource.DEFAULT_INSTANCE.loadSeries((String) null);

        assertNull(series, "Should return null for null filename");
    }

    @Test
    public void testLoadSeriesFromEmptyFilename() {
        BarSeries series = JsonFileBarSeriesDataSource.DEFAULT_INSTANCE.loadSeries("");

        assertNull(series, "Should return null for empty filename");
    }

    @Test
    public void testLoadSeriesFromInvalidJsonFile() {
        // 在 temp/目录中创建一个包含无效 JSON 内容的临时文件
        String invalidJsonContent = "invalid json content";
        Path tempDir = Paths.get("temp");
        Path tempFile = null;

        try {
            // 确保临时目录存在
            Files.createDirectories(tempDir);

            // 在 temp/目录中创建临时文件
            tempFile = tempDir.resolve("invalid-" + System.currentTimeMillis() + ".json");
            Files.write(tempFile, invalidJsonContent.getBytes());

            BarSeries series = JsonFileBarSeriesDataSource.DEFAULT_INSTANCE.loadSeries(tempFile.toString());

            assertNull(series, "Should return null for invalid JSON file");
        } catch (Exception e) {
            fail("Unexpected exception during test setup: " + e.getMessage());
        } finally {
            // 清理临时文件
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (Exception e) {
                    // 忽略清理错误
                }
            }
        }
    }

    @Test
    public void testLoadSeriesWithStandardNamingPatternCoinbase() {
        // 使用具有标准命名模式的领域驱动接口对 Coinbase 数据进行加载测试
        // 模式：{交易所}-{股票代码}-{时间间隔}-{startDate}_{endDate}.json
        String expectedFile = "Coinbase-ETH-USD-PT1D-20241105_20251020.json";
        InputStream resourceStream = getClass().getClassLoader().getResourceAsStream(expectedFile);
        assumeTrue(resourceStream != null, "File " + expectedFile + " does not exist");

        JsonFileBarSeriesDataSource dataSource = new JsonFileBarSeriesDataSource();
        Instant start = Instant.parse("2024-11-05T00:00:00Z");
        Instant end = Instant.parse("2025-10-20T23:59:59Z");

        BarSeries series = dataSource.loadSeries("ETH-USD", Duration.ofDays(1), start, end);

        assertNotNull(series, "Should load series using standard naming pattern with Coinbase prefix");
        assertTrue(series.getBarCount() > 0, "Series should contain bars");
        assertEquals("CoinbaseData", series.getName(), "Series name should be set correctly");
    }

    @Test
    public void testLoadSeriesWithStandardNamingPatternBinance() {
        // 使用具有标准命名模式的领域驱动接口对 Binance 数据进行加载测试
        String expectedFile = "Binance-ETH-USD-PT5M-20230313_20230315.json";
        InputStream resourceStream = getClass().getClassLoader().getResourceAsStream(expectedFile);
        assumeTrue(resourceStream != null, "File " + expectedFile + " does not exist");

        JsonFileBarSeriesDataSource dataSource = new JsonFileBarSeriesDataSource();
        Instant start = Instant.parse("2023-03-13T00:00:00Z");
        Instant end = Instant.parse("2023-03-15T23:59:59Z");

        BarSeries series = dataSource.loadSeries("ETH-USD", Duration.ofMinutes(5), start, end);

        assertNotNull(series, "Should load series using standard naming pattern with Binance prefix");
        assertTrue(series.getBarCount() > 0, "Series should contain bars");
    }

    @Test
    public void testLoadSeriesWithNonExistentTicker() {
        JsonFileBarSeriesDataSource dataSource = new JsonFileBarSeriesDataSource();
        Instant start = Instant.parse("2024-01-01T00:00:00Z");
        Instant end = Instant.parse("2024-12-31T23:59:59Z");

        BarSeries series = dataSource.loadSeries("NONEXISTENT-USD", Duration.ofDays(1), start, end);

        assertNull(series, "Should return null for non-existent ticker");
    }

    @Test
    public void testLoadSeriesWithInvalidDateRange() {
        JsonFileBarSeriesDataSource dataSource = new JsonFileBarSeriesDataSource();
        Instant start = Instant.parse("2024-12-31T23:59:59Z");
        Instant end = Instant.parse("2024-01-01T00:00:00Z"); // 在开始之前结束

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("ETH-USD", Duration.ofDays(1), start, end);
        }, "Should throw IllegalArgumentException when end date is before start date");
    }

    @Test
    public void testLoadSeriesWithNullTicker() {
        JsonFileBarSeriesDataSource dataSource = new JsonFileBarSeriesDataSource();
        Instant start = Instant.parse("2024-01-01T00:00:00Z");
        Instant end = Instant.parse("2024-12-31T23:59:59Z");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries(null, Duration.ofDays(1), start, end);
        }, "Should throw IllegalArgumentException for null ticker");
    }

    @Test
    public void testLoadSeriesWithEmptyTicker() {
        JsonFileBarSeriesDataSource dataSource = new JsonFileBarSeriesDataSource();
        Instant start = Instant.parse("2024-01-01T00:00:00Z");
        Instant end = Instant.parse("2024-12-31T23:59:59Z");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("", Duration.ofDays(1), start, end);
        }, "Should throw IllegalArgumentException for empty ticker");
    }

    @Test
    public void testLoadSeriesWithInvalidInterval() {
        JsonFileBarSeriesDataSource dataSource = new JsonFileBarSeriesDataSource();
        Instant start = Instant.parse("2024-01-01T00:00:00Z");
        Instant end = Instant.parse("2024-12-31T23:59:59Z");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("ETH-USD", Duration.ZERO, start, end);
        }, "Should throw IllegalArgumentException for zero interval");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("ETH-USD", Duration.ofSeconds(-1), start, end);
        }, "Should throw IllegalArgumentException for negative interval");
    }

    @Test
    public void testLoadSeriesWithNullDates() {
        JsonFileBarSeriesDataSource dataSource = new JsonFileBarSeriesDataSource();

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("ETH-USD", Duration.ofDays(1), null, Instant.now());
        }, "Should throw IllegalArgumentException for null start date");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("ETH-USD", Duration.ofDays(1), Instant.now(), null);
        }, "Should throw IllegalArgumentException for null end date");
    }

    @Test
    public void testGetSourceName() {
        JsonFileBarSeriesDataSource dataSource = new JsonFileBarSeriesDataSource();
        assertEquals("", dataSource.getSourceName(),
                "Should return empty string as JSON files use exchange-specific prefixes (Coinbase-, Binance-)");
    }

    @Test
    public void testGetSourceNameUsedInFileSearchPattern() {
        // 请验证 getSourceName()返回的是空字符串，并且文件使用了正确的交换前缀。
        JsonFileBarSeriesDataSource dataSource = new JsonFileBarSeriesDataSource();
        String sourceName = dataSource.getSourceName();
        assertTrue(sourceName.isEmpty(),
                "Source name should be empty for JSON files (exchange-specific prefixes used)");

        // 测试文件搜索功能是否适用于交易所前缀（而非源名称前缀）。
        Instant start = Instant.parse("2024-11-05T00:00:00Z");
        Instant end = Instant.parse("2025-10-20T23:59:59Z");
        String expectedFile = "Coinbase-ETH-USD-PT1D-20241105_20251020.json";
        InputStream resourceStream = getClass().getClassLoader().getResourceAsStream(expectedFile);
        assumeTrue(resourceStream != null, "File " + expectedFile + " does not exist");

        BarSeries series = dataSource.loadSeries("ETH-USD", Duration.ofDays(1), start, end);
        assertNotNull(series, "Should find file using exchange prefix (not source name prefix)");
        assertTrue(expectedFile.startsWith("Coinbase-") || expectedFile.startsWith("Binance-"),
                "Expected file should use exchange prefix, not source name prefix");
    }
}
