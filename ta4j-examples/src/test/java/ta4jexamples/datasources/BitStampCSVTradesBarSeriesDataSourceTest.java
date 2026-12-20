/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.WriterAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;

import java.io.InputStream;
import java.io.StringWriter;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 对 {@link BitStampCsvTradesFileBarSeriesDataSource} 类进行单元测试。
 */
public class BitStampCSVTradesBarSeriesDataSourceTest {

    private StringWriter logOutput;
    private Appender appender;

    @BeforeEach
    public void setUp() {
        logOutput = new StringWriter();
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        Configuration config = context.getConfiguration();
        PatternLayout layout = PatternLayout.newBuilder().withPattern("%level %msg%n").build();
        appender = WriterAppender.newBuilder().setTarget(logOutput).setLayout(layout).setName("TestAppender").build();
        appender.start();
        config.addAppender(appender);
        org.apache.logging.log4j.core.Logger logger = (org.apache.logging.log4j.core.Logger) LogManager
                .getLogger(BitStampCsvTradesFileBarSeriesDataSource.class);
        logger.addAppender(appender);
        logger.setLevel(org.apache.logging.log4j.Level.WARN);
    }

    @AfterEach
    public void tearDown() {
        if (appender != null) {
            org.apache.logging.log4j.core.Logger logger = (org.apache.logging.log4j.core.Logger) LogManager
                    .getLogger(BitStampCsvTradesFileBarSeriesDataSource.class);
            logger.removeAppender(appender);
            appender.stop();
        }
    }

    @Test
    public void testMain() {
        BitStampCsvTradesFileBarSeriesDataSource.main(null);
    }

    @Test
    public void testLoadSeriesWithStandardNamingPattern() {
        // 使用具有标准命名模式的领域驱动接口对 Bitstamp BTC 数据进行测试加载
        // 格式：Bitstamp-{ticker}-{interval}-{startDate}_{endDate}.csv
        String expectedFile = "Bitstamp-BTC-USD-PT5M-20131125_20131201.csv";
        InputStream resourceStream = getClass().getClassLoader().getResourceAsStream(expectedFile);
        assumeTrue(resourceStream != null, "File " + expectedFile + " does not exist");

        BitStampCsvTradesFileBarSeriesDataSource dataSource = new BitStampCsvTradesFileBarSeriesDataSource();
        Instant start = Instant.parse("2013-11-25T00:00:00Z");
        Instant end = Instant.parse("2013-12-01T23:59:59Z");

        BarSeries series = dataSource.loadSeries("BTC-USD", Duration.ofMinutes(5), start, end);

        assertNotNull(series, "Should load series using standard naming pattern with Bitstamp prefix");
        assertTrue(series.getBarCount() > 0, "Series should contain bars");
        assertEquals(expectedFile, series.getName(), "Series name should match the filename with Bitstamp prefix");
    }

    @Test
    public void testLoadSeriesWithDirectFilename() {
        // 通过直接文件名进行测试（向后兼容性）
        BarSeries series = BitStampCsvTradesFileBarSeriesDataSource
                .loadBitstampSeries("Bitstamp-BTC-USD-PT5M-20131125_20131201.csv");

        assertNotNull(series, "Should load series from direct filename with Bitstamp prefix");
        assertTrue(series.getBarCount() > 0, "Series should contain bars");
    }

    @Test
    public void testLoadSeriesWithDefaultFile() {
        // 测试加载默认的 Bitstamp 文件
        BarSeries series = BitStampCsvTradesFileBarSeriesDataSource.loadBitstampSeries();

        assertNotNull(series, "Should load default Bitstamp series");
        assertTrue(series.getBarCount() > 0, "Series should contain bars");
    }

    @Test
    public void testLoadSeriesWithNonExistentTicker() {
        BitStampCsvTradesFileBarSeriesDataSource dataSource = new BitStampCsvTradesFileBarSeriesDataSource();
        Instant start = Instant.parse("2013-11-25T00:00:00Z");
        Instant end = Instant.parse("2013-12-01T23:59:59Z");

        BarSeries series = dataSource.loadSeries("NONEXISTENT-USD", Duration.ofMinutes(5), start, end);

        assertNull(series, "Should return null for non-existent ticker");
    }

    @Test
    public void testLoadSeriesWithInvalidDateRange() {
        BitStampCsvTradesFileBarSeriesDataSource dataSource = new BitStampCsvTradesFileBarSeriesDataSource();
        Instant start = Instant.parse("2013-12-01T23:59:59Z");
        Instant end = Instant.parse("2013-11-25T00:00:00Z"); // 在开始之前结束

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("BTC-USD", Duration.ofMinutes(5), start, end);
        }, "Should throw IllegalArgumentException when end date is before start date");
    }

    @Test
    public void testLoadSeriesWithNullTicker() {
        BitStampCsvTradesFileBarSeriesDataSource dataSource = new BitStampCsvTradesFileBarSeriesDataSource();
        Instant start = Instant.parse("2013-11-25T00:00:00Z");
        Instant end = Instant.parse("2013-12-01T23:59:59Z");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries(null, Duration.ofMinutes(5), start, end);
        }, "Should throw IllegalArgumentException for null ticker");
    }

    @Test
    public void testLoadSeriesWithEmptyTicker() {
        BitStampCsvTradesFileBarSeriesDataSource dataSource = new BitStampCsvTradesFileBarSeriesDataSource();
        Instant start = Instant.parse("2013-11-25T00:00:00Z");
        Instant end = Instant.parse("2013-12-01T23:59:59Z");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("", Duration.ofMinutes(5), start, end);
        }, "Should throw IllegalArgumentException for empty ticker");
    }

    @Test
    public void testLoadSeriesWithInvalidInterval() {
        BitStampCsvTradesFileBarSeriesDataSource dataSource = new BitStampCsvTradesFileBarSeriesDataSource();
        Instant start = Instant.parse("2013-11-25T00:00:00Z");
        Instant end = Instant.parse("2013-12-01T23:59:59Z");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("BTC-USD", Duration.ZERO, start, end);
        }, "Should throw IllegalArgumentException for zero interval");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("BTC-USD", Duration.ofSeconds(-1), start, end);
        }, "Should throw IllegalArgumentException for negative interval");
    }

    @Test
    public void testGetSourceName() {
        BitStampCsvTradesFileBarSeriesDataSource dataSource = new BitStampCsvTradesFileBarSeriesDataSource();
        assertEquals("Bitstamp", dataSource.getSourceName(), "Should return 'Bitstamp' as source name");
    }

    @Test
    public void testGetSourceNameUsedInFileSearchPattern() {
        // 验证 getSourceName()在文件搜索模式中的使用
        BitStampCsvTradesFileBarSeriesDataSource dataSource = new BitStampCsvTradesFileBarSeriesDataSource();
        String sourceName = dataSource.getSourceName();
        assertFalse(sourceName.isEmpty(), "Source name should not be empty");
        assertEquals("Bitstamp", sourceName, "Source name should be 'Bitstamp'");

        // 测试文件搜索是否使用源名称前缀
        Instant start = Instant.parse("2013-11-25T00:00:00Z");
        Instant end = Instant.parse("2013-12-01T23:59:59Z");
        String expectedFile = "Bitstamp-BTC-USD-PT5M-20131125_20131201.csv";
        InputStream resourceStream = getClass().getClassLoader().getResourceAsStream(expectedFile);
        assumeTrue(resourceStream != null, "File " + expectedFile + " does not exist");

        BarSeries series = dataSource.loadSeries("BTC-USD", Duration.ofMinutes(5), start, end);
        assertNotNull(series, "Should find file using source name prefix");
        assertTrue(expectedFile.startsWith(sourceName + "-"), "Expected file should start with source name prefix");
    }

    @Test
    public void testLoadSeriesWithMismatchedIntervalReturnsNull() {
        // 测试当请求的时间间隔与文件中的时间间隔不同时，是否会返回空值（文件搜索将无法找到时间间隔不匹配的文件）。
        //
        // 注意：在 filterAndAggregateSeries 中的修复措施确保，如果某个文件曾经
        // 如果找到但存在不匹配的区间，将会记录警告，而不是静默失败。然而，当前的文件搜索逻辑可以防止这种情况通过公共 API
        // 发生，因此我们测试的是预期的行为（返回空值），而不是警告。
        String expectedFile = "Bitstamp-BTC-USD-PT5M-20131125_20131201.csv";
        InputStream resourceStream = getClass().getClassLoader().getResourceAsStream(expectedFile);
        assumeTrue(resourceStream != null, "File " + expectedFile + " does not exist");

        BitStampCsvTradesFileBarSeriesDataSource dataSource = new BitStampCsvTradesFileBarSeriesDataSource();
        Instant start = Instant.parse("2013-11-25T00:00:00Z");
        Instant end = Instant.parse("2013-12-01T23:59:59Z");

        // 首先验证文件可以通过匹配间隔加载。
        BarSeries seriesWithMatchingInterval = dataSource.loadSeries("BTC-USD", Duration.ofMinutes(5), start, end);
        assertNotNull(seriesWithMatchingInterval, "File should be loadable with matching 5-minute interval");

        // 请求 1 小时 K 线 - 文件搜索无法找到 5 分钟的文件，因此返回为空。
        BarSeries series = dataSource.loadSeries("BTC-USD", Duration.ofHours(1), start, end);
        assertNull(series, "Should return null when no file matches the requested interval");
    }
}
