/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.ta4j.core.BarSeries;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 对 {@link CsvFileBarSeriesDataSource} 类进行单元测试。
 */
public class CsvBarSeriesDataSourceTest {

    @Test
    public void testMain() {
        CsvFileBarSeriesDataSource.main(null);
    }

    @Test
    public void testLoadSeriesWithStandardNamingPattern() {
        // 使用具有标准命名模式的领域驱动接口来加载 AAPL 数据
        // 模式：{ticker}-{interval}-{startDate}_{endDate}.csv
        String expectedFile = "AAPL-PT1D-20130102_20131231.csv";
        InputStream resourceStream = getClass().getClassLoader().getResourceAsStream(expectedFile);
        assumeTrue(resourceStream != null, "File " + expectedFile + " does not exist");

        CsvFileBarSeriesDataSource dataSource = new CsvFileBarSeriesDataSource();
        Instant start = Instant.parse("2013-01-02T00:00:00Z");
        Instant end = Instant.parse("2013-12-31T23:59:59Z");

        BarSeries series = dataSource.loadSeries("AAPL", Duration.ofDays(1), start, end);

        assertNotNull(series, "Should load series using standard naming pattern");
        assertTrue(series.getBarCount() > 0, "Series should contain bars");
        assertEquals(expectedFile, series.getName(), "Series name should match the filename");
    }

    @Test
    public void testLoadSeriesWithDirectFilename() {
        // 通过直接文件名进行测试（向后兼容性）
        BarSeries series = CsvFileBarSeriesDataSource.loadCsvSeries("AAPL-PT1D-20130102_20131231.csv");

        assertNotNull(series, "Should load series from direct filename");
        assertTrue(series.getBarCount() > 0, "Series should contain bars");
    }

    @Test
    public void testRelativeLocalFileDoesNotShadowBundledClasspathResource() throws Exception {
        // 回归分析：loadCsvSeries(...)始终解析相对文件名
        // 与类路径相对，现有的调用者（loadSeriesFromFile()、基于示例的工具）依赖于打包好的示例数据。本地文件支持不应无意识地优先选择恰好具有相同相对名称的任意本地文件，因为这样会导致调用者在不加任何提示的情况下开始分析不同的数据。
        String bundledFile = "AAPL-PT1D-20130102_20131231.csv";
        long bundledBarCount;
        try (InputStream resourceStream = getClass().getClassLoader().getResourceAsStream(bundledFile)) {
            assertNotNull(resourceStream, "Missing bundled resource: " + bundledFile);
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(resourceStream, StandardCharsets.UTF_8))) {
                bundledBarCount = reader.lines().skip(1).count();
            }
        }

        Path isolatedDirectory = Files.createTempDirectory("ta4j-csv-precedence-");
        Path shadow = isolatedDirectory.resolve(bundledFile);
        try {
            Files.writeString(shadow, "date,open,high,low,close,volume\n", StandardCharsets.US_ASCII,
                    StandardOpenOption.CREATE_NEW);

            BarSeries loaded = CsvFileBarSeriesDataSource.loadCsvSeries(bundledFile, isolatedDirectory);

            assertNotNull(loaded, "Bundled classpath data must load despite a same-named local file");
            assertEquals(bundledBarCount, loaded.getBarCount(),
                    "Bundled classpath data must win over a same-named local file");
        } finally {
            Files.deleteIfExists(shadow);
            Files.deleteIfExists(isolatedDirectory);
        }
    }

    @Test
    public void testLoadSeriesFromLocalCsvPath() throws Exception {
        String csvFile = "AAPL-PT1D-20130102_20131231.csv";
        InputStream resourceStream = getClass().getClassLoader().getResourceAsStream(csvFile);
        assertNotNull(resourceStream, "Bundled fixture " + csvFile + " must be on the test classpath");

        Path tempFile = Files.createTempFile("ta4j-local-series-", ".csv");
        try {
            try (resourceStream) {
                Files.copy(resourceStream, tempFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            BarSeries series = CsvFileBarSeriesDataSource.loadCsvSeries(tempFile.toString());

            assertNotNull(series, "Should load series from a local filesystem path");
            assertTrue(series.getBarCount() > 0, "Series should contain bars");
            assertEquals(tempFile.getFileName().toString(), series.getName(),
                    "Series name should match the local file");
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    @Test
    public void testLoadSeriesWithNonExistentTicker() {
        CsvFileBarSeriesDataSource dataSource = new CsvFileBarSeriesDataSource();
        Instant start = Instant.parse("2013-01-02T00:00:00Z");
        Instant end = Instant.parse("2013-12-31T23:59:59Z");

        BarSeries series = dataSource.loadSeries("NONEXISTENT", Duration.ofDays(1), start, end);

        assertNull(series, "Should return null for non-existent ticker");
    }

    @Test
    public void testInvalidLocalPathStillFallsBackToClasspathLookup() {
        assertNull(CsvFileBarSeriesDataSource.loadCsvSeries("invalid\0path.csv"));
    }

    @Test
    public void testLoadSeriesWithInvalidDateRange() {
        CsvFileBarSeriesDataSource dataSource = new CsvFileBarSeriesDataSource();
        Instant start = Instant.parse("2013-12-31T23:59:59Z");
        Instant end = Instant.parse("2013-01-02T00:00:00Z"); // 在开始之前结束

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("AAPL", Duration.ofDays(1), start, end);
        }, "Should throw IllegalArgumentException when end date is before start date");
    }

    @Test
    public void testLoadSeriesWithNullTicker() {
        CsvFileBarSeriesDataSource dataSource = new CsvFileBarSeriesDataSource();
        Instant start = Instant.parse("2013-01-02T00:00:00Z");
        Instant end = Instant.parse("2013-12-31T23:59:59Z");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries(null, Duration.ofDays(1), start, end);
        }, "Should throw IllegalArgumentException for null ticker");
    }

    @Test
    public void testLoadSeriesWithEmptyTicker() {
        CsvFileBarSeriesDataSource dataSource = new CsvFileBarSeriesDataSource();
        Instant start = Instant.parse("2013-01-02T00:00:00Z");
        Instant end = Instant.parse("2013-12-31T23:59:59Z");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("", Duration.ofDays(1), start, end);
        }, "Should throw IllegalArgumentException for empty ticker");
    }

    @Test
    public void testLoadSeriesWithInvalidInterval() {
        CsvFileBarSeriesDataSource dataSource = new CsvFileBarSeriesDataSource();
        Instant start = Instant.parse("2013-01-02T00:00:00Z");
        Instant end = Instant.parse("2013-12-31T23:59:59Z");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("AAPL", Duration.ZERO, start, end);
        }, "Should throw IllegalArgumentException for zero interval");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("AAPL", Duration.ofSeconds(-1), start, end);
        }, "Should throw IllegalArgumentException for negative interval");
    }

    @Test
    public void testGetSourceName() {
        CsvFileBarSeriesDataSource dataSource = new CsvFileBarSeriesDataSource();
        assertEquals("", dataSource.getSourceName(), "Should return empty string as CSV files don't use source prefix");
    }

    @Test
    public void testGetSourceNameUsedInFileSearchPattern() {
        // 验证 getSourceName()返回空字符串，且文件不使用前缀
        CsvFileBarSeriesDataSource dataSource = new CsvFileBarSeriesDataSource();
        String sourceName = dataSource.getSourceName();
        assertTrue(sourceName.isEmpty(), "Source name should be empty for generic CSV files");

        // 测试该文件搜索功能在无需源名称前缀的情况下能否正常工作
        Instant start = Instant.parse("2013-01-02T00:00:00Z");
        Instant end = Instant.parse("2013-12-31T23:59:59Z");
        String expectedFile = "AAPL-PT1D-20130102_20131231.csv";
        InputStream resourceStream = getClass().getClassLoader().getResourceAsStream(expectedFile);
        assumeTrue(resourceStream != null, "File " + expectedFile + " does not exist");

        BarSeries series = dataSource.loadSeries("AAPL", Duration.ofDays(1), start, end);
        assertNotNull(series, "Should find file without source name prefix");
        // 请确认文件的开头不是以源前缀开头的（如"Bitstamp-"或"YahooFinance-"）。
        assertFalse(expectedFile.startsWith("Bitstamp-"), "Expected file should not start with Bitstamp prefix");
        assertFalse(expectedFile.startsWith("YahooFinance-"),
                "Expected file should not start with YahooFinance prefix");
        assertTrue(expectedFile.startsWith("AAPL-"), "Expected file should start with ticker directly");
    }

    @Test
    public void testLoadSeriesWithBroaderPatternWildcardInterval() {
        // 测试当精确的时间间隔不匹配时，更通用的模式搜索是否仍然有效。这个练习使用了通配符模式：AAPL-*-20130102_*.csv。该文件存在为
        // AAPL-PT1D-20130102_20131231.csv。请求的时间间隔为 PT5M（这与实际时间不匹配），但日期相同。应通过尝试使用 PT1D
        // 来处理时间间隔，从而找到该文件。
        // 通配符
        String expectedFile = "AAPL-PT1D-20130102_20131231.csv";
        InputStream resourceStream = getClass().getClassLoader().getResourceAsStream(expectedFile);
        assumeTrue(resourceStream != null, "File " + expectedFile + " does not exist");

        CsvFileBarSeriesDataSource dataSource = new CsvFileBarSeriesDataSource();
        Instant start = Instant.parse("2013-01-02T00:00:00Z");
        Instant end = Instant.parse("2013-12-31T23:59:59Z");

        // 以 PT5M 间隔提交的请求（文件为 PT1D） - 精确模式无法与 Broader 模式匹配。AAPL-*-20130102_*.csv
        // 文件应该能找到该请求。
        BarSeries series = dataSource.loadSeries("AAPL", Duration.ofMinutes(5), start, end);

        assertNotNull(series, "Should find file via broader pattern when interval doesn't match exactly");
        assertTrue(series.getBarCount() > 0, "Series should contain bars");
        assertEquals(expectedFile, series.getName(), "Series name should match the found filename");
    }

    @Test
    public void testLoadSeriesWithBroaderPatternWildcardEndDate() {
        // 测试这种更广泛的模式搜索是否正确处理了多个通配符。模式：AAPL-*-20130102_*.csv。第一个通配符应替换为间隔（PT1D），第二个通配符应替换为结束日期。这验证了将两个通配符都替换为相同值的修复方案。
        String expectedFile = "AAPL-PT1D-20130102_20131231.csv";
        InputStream resourceStream = getClass().getClassLoader().getResourceAsStream(expectedFile);
        assumeTrue(resourceStream != null, "File " + expectedFile + " does not exist");

        CsvFileBarSeriesDataSource dataSource = new CsvFileBarSeriesDataSource();
        Instant start = Instant.parse("2013-01-02T00:00:00Z");
        // 使用稍微不同的结束日期，不要与确切的模式完全匹配，但更广泛的模式仍然能够找到该文件。
        Instant end = Instant.parse("2013-12-31T12:00:00Z"); // 不同的时间，相同的日期

        // 请求具有 PT1H 间隔（文件具有 PT1D） - 精确模式无法匹配。可以通过为第一个通配符选择 PT1D，为第二个通配符选择
        // 20131231（来自结束日期参数），来尝试找到更通用的模式。
        BarSeries series = dataSource.loadSeries("AAPL", Duration.ofHours(1), start, end);

        assertNotNull(series,
                "Should find file via broader pattern when exact pattern doesn't match, verifying wildcard fix");
        assertTrue(series.getBarCount() > 0, "Series should contain bars");
        assertEquals(expectedFile, series.getName(), "Series name should match the found filename");
    }

    @Test
    public void testLoadSeriesWithBroaderPatternDateOnlyFormat() {
        // 测试这种基于日期的广泛模式搜索功能。模式：AAPL-*-20130102_*.csv（仅日期版本）。此测试用于验证仅日期的广泛模式回退机制。
        String expectedFile = "AAPL-PT1D-20130102_20131231.csv";
        InputStream resourceStream = getClass().getClassLoader().getResourceAsStream(expectedFile);
        assumeTrue(resourceStream != null, "File " + expectedFile + " does not exist");

        CsvFileBarSeriesDataSource dataSource = new CsvFileBarSeriesDataSource();
        Instant start = Instant.parse("2013-01-02T00:00:00Z");
        Instant end = Instant.parse("2013-12-31T23:59:59Z");

        // 请求具有 PT1H 间隔（文件具有 PT1D）——精确模式无法匹配。仅日期的更通用模式
        // AAPL-*-20130102_*.csv，可以通过将第一个通配符设为 PT1D，将第二个通配符设为 20131231 来查找该文件。
        BarSeries series = dataSource.loadSeries("AAPL", Duration.ofHours(1), start, end);

        assertNotNull(series, "Should find file via date-only broader pattern when exact pattern doesn't match");
        assertTrue(series.getBarCount() > 0, "Series should contain bars");
        assertEquals(expectedFile, series.getName(), "Series name should match the found filename");
    }

    @Test
    public void testCorruptedRowIsUnparseableRatherThanTruncatingTheSeries() throws Exception {
        Path tempFile = Files.createTempFile("ta4j-corrupt-row-", ".csv");
        try {
            Files.writeString(tempFile, """
                    date,open,high,low,close,volume
                    2013-01-02,553.82,555.00,541.63,549.03,20018500
                    2013-01-03,547.88,549.67,541.00,541.21,12605900
                    """);
            Files.write(tempFile, new byte[] { (byte) 0xC3, (byte) 0x28 }, StandardOpenOption.APPEND);

            assertNull(CsvFileBarSeriesDataSource.loadCsvSeriesStrict(tempFile.toString()));
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    @Test
    public void testNonUtf8HeaderBytesAndBlankLinesStillLoad() throws Exception {
        Path tempFile = Files.createTempFile("ta4j-cp1252-header-", ".csv");
        try {
            Files.write(tempFile, new byte[] { 'd', 'a', 't', 'e', (byte) 0xE9, ',', 'o', ',', 'h', ',', 'l', ',', 'c',
                    ',', 'v', '\n' });
            Files.writeString(tempFile, "2013-01-02,553.82,555.00,541.63,549.03,20018500\n\n",
                    StandardOpenOption.APPEND);

            BarSeries series = CsvFileBarSeriesDataSource.loadCsvSeries(tempFile.toString());

            assertNotNull(series);
            assertEquals(1, series.getBarCount());
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    @Test
    public void testLoadSeriesWithPathTraversalTicker() {
        CsvFileBarSeriesDataSource dataSource = new CsvFileBarSeriesDataSource();
        Instant start = Instant.parse("2013-01-02T00:00:00Z");
        Instant end = Instant.parse("2013-12-31T23:59:59Z");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("../AAPL", Duration.ofDays(1), start, end);
        }, "Should throw IllegalArgumentException for ticker with relative path traversal");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("AAPL/sub", Duration.ofDays(1), start, end);
        }, "Should throw IllegalArgumentException for ticker with forward slash path traversal");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("AAPL\\sub", Duration.ofDays(1), start, end);
        }, "Should throw IllegalArgumentException for ticker with backslash path traversal");
    }

    @ParameterizedTest
    @ValueSource(strings = { "2013-01-03,not-a-number,549.67,541.00,541.21,12605900",
            "not-a-date,547.88,549.67,541.00,541.21,12605900", "2013-01-03,547.88" })
    public void testMalformedRowsAreSkippedByDefaultAndRejectedInStrictMode(String malformedRow) throws Exception {
        Path tempFile = Files.createTempFile("ta4j-malformed-row-", ".csv");
        try {
            Files.writeString(tempFile,
                    "date,open,high,low,close,volume\n" + "2013-01-02,553.82,555.00,541.63,549.03,20018500\n"
                            + malformedRow + "\n" + "2013-01-04,550.00,556.00,548.00,554.00,14000000\n");

            BarSeries series = CsvFileBarSeriesDataSource.loadCsvSeries(tempFile.toString());

            assertNotNull(series);
            assertEquals(2, series.getBarCount());
            assertEquals(Instant.parse("2013-01-04T00:00:00Z"), series.getLastBar().getEndTime());
            assertNull(CsvFileBarSeriesDataSource.loadCsvSeriesStrict(tempFile.toString()));
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }
}
