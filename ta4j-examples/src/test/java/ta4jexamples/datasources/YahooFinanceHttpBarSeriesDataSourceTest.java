/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import ta4jexamples.datasources.http.AbstractHttpBarSeriesDataSource;
import ta4jexamples.datasources.http.HttpClientWrapper;
import ta4jexamples.datasources.http.HttpResponseWrapper;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 对 {@link YahooFinanceHttpBarSeriesDataSource} 类进行单元测试。
 * <p>
 * 这个测试类验证了在从 Yahoo Finance API 加载 K
 * 线序列数据时，{@code YahooFinanceHttpBarSeriesDataSource}
 * 的行为，包括成功的响应、错误处理、分页以及边缘情况的处理。
 * </p>
 */
@SuppressWarnings("unchecked")
public class YahooFinanceHttpBarSeriesDataSourceTest {

    private static final String VALID_JSON_RESPONSE = """
            {
                "chart": {
                    "result": [{
                        "timestamp": [1609459200, 1609545600, 1609632000],
                        "indicators": {
                            "quote": [{
                                "open": [100.0, 101.0, 102.0],
                                "high": [105.0, 106.0, 107.0],
                                "low": [99.0, 100.0, 101.0],
                                "close": [104.0, 105.0, 106.0],
                                "volume": [1000000, 1100000, 1200000]
                            }]
                        }
                    }]
                }
            }
            """;

    private static final String ADJUSTED_JSON_RESPONSE = """
            {
                "chart": {
                    "result": [{
                        "timestamp": [1609459200, 1609545600],
                        "indicators": {
                            "quote": [{
                                "open": [100.0, 200.0],
                                "high": [110.0, 220.0],
                                "low": [90.0, 180.0],
                                "close": [105.0, 210.0],
                                "volume": [1000, 2000]
                            }],
                            "adjclose": [{
                                "adjclose": [52.5, 210.0]
                            }]
                        }
                    }]
                }
            }
            """;

    /**
     * 辅助方法用于清理符合特定模式的缓存文件。这样可以确保测试在干净的缓存状态下开始。
     *
     * @param pattern 需要匹配的文件名模式（例如，“YahooFinance-AAPL-PT24H-”）
     */
    private void cleanupCacheFiles(String pattern) {
        Path cacheDir = Paths.get(AbstractHttpBarSeriesDataSource.DEFAULT_RESPONSE_CACHE_DIR);
        if (Files.exists(cacheDir)) {
            try {
                Files.list(cacheDir).filter(path -> path.getFileName().toString().startsWith(pattern)).forEach(path -> {
                    try {
                        Files.delete(path);
                    } catch (IOException e) {
                        // 忽略清理错误
                    }
                });
            } catch (IOException e) {
                // 忽略清理错误
            }
        }
    }

    /**
     * 辅助方法，用于递归删除一个目录及其所有内容。
     *
     * @param dirPath 要删除的目录路径
     */
    private void deleteDirectory(Path dirPath) {
        if (Files.exists(dirPath)) {
            try {
                // 首先删除目录中的所有文件。
                if (Files.isDirectory(dirPath)) {
                    try (Stream<Path> stream = Files.list(dirPath)) {
                        stream.forEach(path -> {
                            try {
                                if (Files.isDirectory(path)) {
                                    deleteDirectory(path);
                                } else {
                                    Files.delete(path);
                                }
                            } catch (IOException e) {
                                // 忽略清理错误
                            }
                        });
                    }
                    // 删除目录本身（仅当目录为空时有效）。
                    Files.delete(dirPath);
                } else {
                    // 这是一个文件，而不是目录
                    Files.delete(dirPath);
                }
            } catch (IOException e) {
                // 忽略清理错误
            }
        }
    }

    /**
     * 辅助方法，用于使用 getSourceName()构建缓存文件前缀。
     *
     * @return 缓存文件前缀（例如，“YahooFinance-”）。
     */
    private String getCachePrefix() {
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource();
        String sourceName = dataSource.getSourceName();
        return sourceName.isEmpty() ? "" : sourceName + "-";
    }

    @Test
    public void testConstructorWithNullHttpClientWrapper() {
        assertThrows(IllegalArgumentException.class, () -> {
            new YahooFinanceHttpBarSeriesDataSource((HttpClientWrapper) null);
        }, "Constructor should throw IllegalArgumentException for null HttpClientWrapper");
    }

    @Test
    public void testConstructorWithHttpClientWrapper() {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient);
        assertNotNull(dataSource, "DataSource should be created successfully");
    }

    @Test
    public void testConstructorWithHttpClient() {
        HttpClient httpClient = HttpClient.newHttpClient();
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(httpClient);
        assertNotNull(dataSource, "DataSource should be created successfully");
    }

    @Test
    public void testLoadSeriesWithValidResponse() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNotNull(series, "BarSeries should not be null");
        assertEquals(3, series.getBarCount(), "Should have 3 bars");
        assertEquals("AAPL", series.getName(), "Series name should match ticker");
        assertTrue(series.getBar(0).getClosePrice().doubleValue() > 0, "Close price should be positive");
    }

    @Test
    public void loadsAdjustedPricesWithoutChangingRawPriceBehavior() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(ADJUSTED_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-02T00:00:00Z");

        BarSeries adjusted = dataSource.loadAdjustedSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);
        BarSeries raw = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertEquals(50.0, adjusted.getBar(0).getOpenPrice().doubleValue(), 0.000001);
        assertEquals(55.0, adjusted.getBar(0).getHighPrice().doubleValue(), 0.000001);
        assertEquals(45.0, adjusted.getBar(0).getLowPrice().doubleValue(), 0.000001);
        assertEquals(52.5, adjusted.getBar(0).getClosePrice().doubleValue(), 0.000001);
        assertEquals(1000.0, adjusted.getBar(0).getVolume().doubleValue(), 0.000001);
        assertEquals(100.0, raw.getBar(0).getOpenPrice().doubleValue(), 0.000001);
        assertEquals(105.0, raw.getBar(0).getClosePrice().doubleValue(), 0.000001);
    }

    @Test
    public void testLoadSeriesWithNullTicker() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance(null,
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNull(series, "Should return null for null ticker");
        verify(mockClient, never()).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testLoadSeriesWithEmptyTicker() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("   ",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNull(series, "Should return null for empty ticker");
        verify(mockClient, never()).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testLoadSeriesWithNullStartDateTime() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient);
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, null, end);

        assertNull(series, "Should return null for null start date");
        verify(mockClient, never()).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testLoadSeriesWithNullEndDateTime() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, null);

        assertNull(series, "Should return null for null end date");
        verify(mockClient, never()).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testLoadSeriesWithInvalidDateRange() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-03T00:00:00Z");
        Instant end = Instant.parse("2021-01-01T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNull(series, "Should return null when start is after end");
        verify(mockClient, never()).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testLoadSeriesWithHttpError() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(404);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNull(series, "Should return null for HTTP error status");
    }

    @Test
    public void testLoadSeriesWithIOException() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new IOException("Network error"));

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNull(series, "Should return null when IOException occurs");
    }

    @Test
    public void testLoadSeriesWithInterruptedException() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new InterruptedException("Interrupted"));

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNull(series, "Should return null when InterruptedException occurs");
    }

    @Test
    public void testLoadSeriesWithInvalidJson() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn("invalid json");
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNull(series, "Should return null for invalid JSON");
    }

    @Test
    public void testLoadSeriesWithEmptyResults() throws IOException, InterruptedException {
        String emptyResultsJson = """
                {
                    "chart": {
                        "result": []
                    }
                }
                """;

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(emptyResultsJson);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNull(series, "Should return null for empty results");
    }

    @Test
    public void testLoadSeriesWithNullValuesInData() throws IOException, InterruptedException {
        String jsonWithNulls = """
                {
                    "chart": {
                        "result": [{
                            "timestamp": [1609459200, null, 1609632000],
                            "indicators": {
                                "quote": [{
                                    "open": [100.0, null, 102.0],
                                    "high": [105.0, 106.0, 107.0],
                                    "low": [99.0, 100.0, 101.0],
                                    "close": [104.0, null, 106.0],
                                    "volume": [1000000, 1100000, 1200000]
                                }]
                            }
                        }]
                    }
                }
                """;

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(jsonWithNulls);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNotNull(series, "BarSeries should not be null");
        assertEquals(2, series.getBarCount(), "Should skip bars with null values");
    }

    @Test
    public void testLoadSeriesStaticMethodWithBarCount() throws IOException, InterruptedException {
        // 注意：静态方法使用 DEFAULT_INSTANCE，而实际使用的是 HttpClient。
        // 此测试用于验证静态方法签名和错误处理
        BarSeries series = YahooFinanceHttpBarSeriesDataSource.loadSeries("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, 0);

        assertNull(series, "Should return null for bar count <= 0");
    }

    @Test
    public void testLoadSeriesStaticMethodWithDays() throws IOException, InterruptedException {
        // 注意：静态方法使用 DEFAULT_INSTANCE，而实际使用的是 HttpClient。
        // 此测试用于验证静态方法签名。在实际场景中，这将触发实际的 API 调用。在单元测试中，我们重点关注带有被模拟的 HttpClient 的实例方法。
        BarSeries series = YahooFinanceHttpBarSeriesDataSource.loadSeries("AAPL", 0);

        assertNull(series, "Should return null for days <= 0");
    }

    @Test
    public void testYahooFinanceIntervalEnum() {
        YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval interval = YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1;
        assertEquals(Duration.ofDays(1), interval.getDuration(), "Duration should match");
        assertEquals("1d", interval.getApiValue(), "API value should match");
    }

    @Test
    public void testLoadSeriesSkipsNullVolume() throws IOException, InterruptedException {
        String jsonWithNullVolume = """
                {
                    "chart": {
                        "result": [{
                            "timestamp": [1609459200],
                            "indicators": {
                                "quote": [{
                                    "open": [100.0],
                                    "high": [105.0],
                                    "low": [99.0],
                                    "close": [104.0],
                                    "volume": [null]
                                }]
                            }
                        }]
                    }
                }
                """;

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(jsonWithNullVolume);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-02T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNotNull(series, "BarSeries should not be null");
        assertEquals(1, series.getBarCount(), "Should have 1 bar");
        assertEquals(0.0, series.getBar(0).getVolume().doubleValue(), 0.001, "Null volume should be 0");
    }

    /**
     * 测试子类，允许覆盖用于分页测试的保守限制。
     */
    private static class TestableYahooFinanceDataSource extends YahooFinanceHttpBarSeriesDataSource {
        private final Duration testConservativeLimit;

        TestableYahooFinanceDataSource(HttpClientWrapper httpClient, Duration testConservativeLimit) {
            super(httpClient);
            this.testConservativeLimit = testConservativeLimit;
        }

        @Override
        protected Duration getConservativeLimit(YahooFinanceInterval interval) {
            return testConservativeLimit;
        }

        @Override
        void pauseBetweenPaginatedRequests() {
            // 保持模拟的分页测试具有确定性和高效性。
        }
    }

    @Test
    public void testPaginationWithMultipleChunks() throws IOException, InterruptedException {
        // 使用非常小的保守限制（1 天）以强制分页
        Duration testLimit = Duration.ofDays(1);
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);

        // 第一个响应块
        String chunk1Json = """
                {
                    "chart": {
                        "result": [{
                            "timestamp": [1609459200, 1609545600],
                            "indicators": {
                                "quote": [{
                                    "open": [100.0, 101.0],
                                    "high": [105.0, 106.0],
                                    "low": [99.0, 100.0],
                                    "close": [104.0, 105.0],
                                    "volume": [1000000, 1100000]
                                }]
                            }
                        }]
                    }
                }
                """;

        // 第二部分响应
        String chunk2Json = """
                {
                    "chart": {
                        "result": [{
                            "timestamp": [1609632000, 1609718400],
                            "indicators": {
                                "quote": [{
                                    "open": [102.0, 103.0],
                                    "high": [107.0, 108.0],
                                    "low": [101.0, 102.0],
                                    "close": [106.0, 107.0],
                                    "volume": [1200000, 1300000]
                                }]
                            }
                        }]
                    }
                }
                """;

        HttpResponseWrapper<String> mockResponse1 = mock(HttpResponseWrapper.class);
        HttpResponseWrapper<String> mockResponse2 = mock(HttpResponseWrapper.class);

        when(mockResponse1.statusCode()).thenReturn(200);
        when(mockResponse1.body()).thenReturn(chunk1Json);
        when(mockResponse2.statusCode()).thenReturn(200);
        when(mockResponse2.body()).thenReturn(chunk2Json);

        // 针对不同的请求返回不同的响应。
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse1)
                .thenReturn(mockResponse2)
                .thenReturn(mockResponse2); // 如果有更多调用情况

        TestableYahooFinanceDataSource dataSource = new TestableYahooFinanceDataSource(mockClient, testLimit);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z"); // 2 天，超过 1 天的限制

        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNotNull(series, "BarSeries should not be null");
        assertEquals(4, series.getBarCount(), "Should have 4 bars from 2 chunks");
        assertEquals("AAPL", series.getName(), "Series name should match ticker");

        // 验证是否进行了多个 HTTP 请求（发生了分页）。
        verify(mockClient, atLeast(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testPaginationWithOverlappingTimestamps() throws IOException, InterruptedException {
        // 测试分页功能是否正确去重了重复的时间戳
        Duration testLimit = Duration.ofDays(1);
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);

        // 两个片段具有相同的时间戳（重叠场景）。
        String chunk1Json = """
                {
                    "chart": {
                        "result": [{
                            "timestamp": [1609459200],
                            "indicators": {
                                "quote": [{
                                    "open": [100.0],
                                    "high": [105.0],
                                    "low": [99.0],
                                    "close": [104.0],
                                    "volume": [1000000]
                                }]
                            }
                        }]
                    }
                }
                """;

        String chunk2Json = """
                {
                    "chart": {
                        "result": [{
                            "timestamp": [1609459200, 1609545600],
                            "indicators": {
                                "quote": [{
                                    "open": [100.0, 101.0],
                                    "high": [105.0, 106.0],
                                    "low": [99.0, 100.0],
                                    "close": [104.0, 105.0],
                                    "volume": [1000000, 1100000]
                                }]
                            }
                        }]
                    }
                }
                """;

        HttpResponseWrapper<String> mockResponse1 = mock(HttpResponseWrapper.class);
        HttpResponseWrapper<String> mockResponse2 = mock(HttpResponseWrapper.class);

        when(mockResponse1.statusCode()).thenReturn(200);
        when(mockResponse1.body()).thenReturn(chunk1Json);
        when(mockResponse2.statusCode()).thenReturn(200);
        when(mockResponse2.body()).thenReturn(chunk2Json);

        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse1)
                .thenReturn(mockResponse2);

        TestableYahooFinanceDataSource dataSource = new TestableYahooFinanceDataSource(mockClient, testLimit);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNotNull(series, "BarSeries should not be null");
        // 应去除重复的时间戳，只保留 2 个唯一的 K 线。
        assertEquals(2, series.getBarCount(), "Should deduplicate overlapping timestamps");
    }

    @Test
    public void testPaginationWithFailedChunk() throws IOException, InterruptedException {
        // 测试即使一个片段出现故障，分页功能仍将继续运行。
        Duration testLimit = Duration.ofDays(1);
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);

        String chunk1Json = """
                {
                    "chart": {
                        "result": [{
                            "timestamp": [1609459200],
                            "indicators": {
                                "quote": [{
                                    "open": [100.0],
                                    "high": [105.0],
                                    "low": [99.0],
                                    "close": [104.0],
                                    "volume": [1000000]
                                }]
                            }
                        }]
                    }
                }
                """;

        HttpResponseWrapper<String> mockResponse1 = mock(HttpResponseWrapper.class);
        HttpResponseWrapper<String> mockResponse2 = mock(HttpResponseWrapper.class);

        when(mockResponse1.statusCode()).thenReturn(200);
        when(mockResponse1.body()).thenReturn(chunk1Json);
        when(mockResponse2.statusCode()).thenReturn(404); // 第二部分失败。

        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse1)
                .thenReturn(mockResponse2);

        TestableYahooFinanceDataSource dataSource = new TestableYahooFinanceDataSource(mockClient, testLimit);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNotNull(series, "BarSeries should not be null");
        assertEquals(1, series.getBarCount(), "Should have 1 bar from successful chunk");
    }

    @Test
    public void testPaginationWithAllChunksFailing() throws IOException, InterruptedException {
        // 测试当所有块都失败时，分页功能是否会返回 null。
        Duration testLimit = Duration.ofDays(1);
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);

        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(500); // 所有块都失败

        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        TestableYahooFinanceDataSource dataSource = new TestableYahooFinanceDataSource(mockClient, testLimit);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNull(series, "Should return null when all chunks fail");
    }

    @Test
    public void testNoPaginationWhenUnderLimit() throws IOException, InterruptedException {
        // 测试当范围低于限制时，分页功能是否不会被触发。
        Duration testLimit = Duration.ofDays(10); // 大额限价
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);

        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        TestableYahooFinanceDataSource dataSource = new TestableYahooFinanceDataSource(mockClient, testLimit);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-02T00:00:00Z"); // 仅 1 天，低于 10 天的限制

        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNotNull(series, "BarSeries should not be null");
        // 应仅进行一次请求（无分页）。
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testConstructorWithCachingEnabled() {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient, true);
        assertNotNull(dataSource, "DataSource should be created successfully with caching enabled");
    }

    @Test
    public void testConstructorWithCachingDisabled() {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient, false);
        assertNotNull(dataSource, "DataSource should be created successfully with caching disabled");
    }

    @Test
    public void testConstructorWithBooleanCachingParameter() {
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(true);
        assertNotNull(dataSource, "DataSource should be created successfully with caching enabled");
    }

    @Test
    public void testCacheHitForSameRequest() throws IOException, InterruptedException {
        // 清理与此测试相关的所有缓存文件
        cleanupCacheFiles(getCachePrefix() + "AAPL-PT24H-");

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient, true);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 第一个请求 - 应该会调用 API
        BarSeries series1 = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNotNull(series1, "First request should return data");
        assertEquals(3, series1.getBarCount(), "Should have 3 bars");
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 第二个请求具有相同的参数——应使用缓存。
        BarSeries series2 = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNotNull(series2, "Second request should return cached data");
        assertEquals(3, series2.getBarCount(), "Should have 3 bars from cache");
        // 不应再调用其他 API
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理由此测试生成的缓存文件
        cleanupCacheFiles(getCachePrefix() + "AAPL-PT24H-");
    }

    @Test
    public void testCacheMissForDifferentTicker() throws IOException, InterruptedException {
        // 清理任何现有的缓存文件
        cleanupCacheFiles(getCachePrefix() + "AAPL-PT24H-");
        cleanupCacheFiles(getCachePrefix() + "MSFT-PT24H-");

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient, true);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 对 AAPL 的首次请求
        dataSource.loadSeriesInstance("AAPL", YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start,
                end);
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 第二次对 MSFT 的请求——应属于缓存缺失情况
        dataSource.loadSeriesInstance("MSFT", YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start,
                end);
        verify(mockClient, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理
        cleanupCacheFiles(getCachePrefix() + "AAPL-PT24H-");
        cleanupCacheFiles(getCachePrefix() + "MSFT-PT24H-");
    }

    @Test
    public void testCacheMissForDifferentInterval() throws IOException, InterruptedException {
        // 清理任何现有的缓存文件
        cleanupCacheFiles(getCachePrefix() + "AAPL-PT24H-");
        cleanupCacheFiles(getCachePrefix() + "AAPL-PT1H-");

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient, true);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 第一个请求，时间间隔为 DAY_1
        dataSource.loadSeriesInstance("AAPL", YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start,
                end);
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 第二个请求，时间间隔为 HOUR_1 - 应该是缓存未命中
        dataSource.loadSeriesInstance("AAPL", YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.HOUR_1, start,
                end);
        verify(mockClient, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理
        cleanupCacheFiles(getCachePrefix() + "AAPL-PT24H-");
        cleanupCacheFiles(getCachePrefix() + "AAPL-PT1H-");
    }

    @Test
    public void testCacheHitWithTruncatedTimestamps() throws IOException, InterruptedException {
        // 清理任何现有的缓存文件
        cleanupCacheFiles(getCachePrefix() + "AAPL-PT24H-");

        // 测试当时间戳被截断为相同的缓存键时，缓存命中功能是否仍然有效。
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient, true);
        Instant baseStart = Instant.parse("2021-01-01T00:00:00Z");
        Instant baseEnd = Instant.parse("2021-01-03T00:00:00Z");

        // 首次请求
        dataSource.loadSeriesInstance("AAPL", YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, baseStart,
                baseEnd);
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 第二个请求的时间戳略有不同，应该缩放到相同的缓存键。对于 DAY_1，时间戳应该缩放到一天的开始。
        Instant start2 = Instant.parse("2021-01-01T12:30:45Z"); // 同一天，不同时间
        Instant end2 = Instant.parse("2021-01-03T18:20:10Z"); // 同一天，不同时间

        dataSource.loadSeriesInstance("AAPL", YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start2,
                end2);
        // 应使用缓存，因为时间戳会被截断为相同的值
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理
        cleanupCacheFiles(getCachePrefix() + "AAPL-PT24H-");
    }

    @Test
    public void testCacheFileReloadRoundTripsDashedTickerAndInterval() throws IOException, InterruptedException {
        // 清理与此测试相关的所有缓存文件
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-");

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient, true);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 第一个请求会写入缓存文件
        BarSeries written = dataSource.loadSeriesInstance("BTC-USD",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.HOUR_1, start, end);
        assertNotNull(written, "First request should return data");

        // 找到虚线股票代码的缓存文件
        Path cacheDir = Paths.get(AbstractHttpBarSeriesDataSource.DEFAULT_RESPONSE_CACHE_DIR);
        List<Path> cacheFiles;
        try (Stream<Path> stream = Files.list(cacheDir)) {
            cacheFiles = stream
                    .filter(path -> path.getFileName().toString().startsWith(getCachePrefix() + "BTC%2DUSD-"))
                    .toList();
        }
        assertEquals(1, cacheFiles.size(), "Exactly one cache file should be written for BTC-USD");
        Path cacheFile = cacheFiles.getFirst();

        // 从缓存文件路径加载： ticker 和 interval 必须完全一致
        BarSeries reloaded = dataSource.loadSeries(cacheFile.toString());
        assertNotNull(reloaded, "Reload from cache file should return data");
        assertEquals("BTC-USD", reloaded.getName(), "Dashed ticker must round-trip exactly");
        assertEquals(Duration.ofHours(1), reloaded.getFirstBar().getTimePeriod(), "Interval must round-trip exactly");

        // 清理
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-");
    }

    @Test
    public void testCacheWriteOnSuccessfulRequest() throws IOException, InterruptedException {
        // 清理任何现有的缓存文件
        cleanupCacheFiles(getCachePrefix() + "AAPL-PT24H-");

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient, true);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);

        assertNotNull(series, "Should return data");
        // 验证是否已创建缓存文件（通过检查第二个请求是否使用缓存来间接判断）
        BarSeries series2 = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);
        assertNotNull(series2, "Second request should return cached data");
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理
        cleanupCacheFiles(getCachePrefix() + "AAPL-PT24H-");
    }

    @Test
    public void testNoCacheWriteWhenCachingDisabled() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient, false);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 首次请求
        dataSource.loadSeriesInstance("AAPL", YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start,
                end);
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 第二个请求——由于缓存已禁用，应该再次调用 API
        dataSource.loadSeriesInstance("AAPL", YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start,
                end);
        verify(mockClient, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testCacheHitForHistoricalData() throws IOException, InterruptedException {
        // 清理任何现有的缓存文件
        cleanupCacheFiles(getCachePrefix() + "AAPL-PT24H-");

        // 历史数据（结束日期为过去）应无限期缓存。
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient, true);
        // 使用历史日期（过去超过 1 天）
        Instant start = Instant.parse("2020-01-01T00:00:00Z");
        Instant end = Instant.parse("2020-01-03T00:00:00Z");

        // 首次请求
        dataSource.loadSeriesInstance("AAPL", YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start,
                end);
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 第二个请求——即使时间已经过去，仍应使用缓存（实际上我们无法等待，但我们可以确认缓存文件会被使用）
        dataSource.loadSeriesInstance("AAPL", YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start,
                end);
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理
        cleanupCacheFiles(getCachePrefix() + "AAPL-PT24H-");
    }

    @Test
    public void testCacheWithBarCountMethod() throws IOException, InterruptedException {
        // 使用唯一的注释标识符，以避免与其他测试发生缓存冲突
        String uniqueNotes = String.valueOf(System.currentTimeMillis());
        String ticker = "TEST-BARCOUNT";
        cleanupCacheFiles(getCachePrefix() + ticker.replace("-", "%2D") + "-PT24H-");

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient, true);

        // 首次使用 barCount 方法时附带注释
        BarSeries series1 = dataSource.loadSeriesInstance(ticker,
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, 3, uniqueNotes);
        assertNotNull(series1, "Should return data");
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 第二个请求，与之前的 barCount 和注释相同——应该为 DAY_1 的间隔使用缓存。缓存有效期为 1 天，因此肯定能命中缓存。
        BarSeries series2 = dataSource.loadSeriesInstance(ticker,
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, 3, uniqueNotes);
        assertNotNull(series2, "Should return data");
        // 请使用仅限缓存使用的 1 次 API 调用。
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理
        cleanupCacheFiles(getCachePrefix() + ticker.replace("-", "%2D") + "-PT24H-");
    }

    @Test
    public void testCacheDirectoryCreation() {
        // 测试在启用缓存功能时，缓存目录是否创建成功。
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient, true);

        // 构造方法应该尝试创建缓存目录。如果没有文件系统访问权限，我们无法轻松测试这一点，但我们可以验证构造方法不会抛出异常。
        assertNotNull(dataSource, "DataSource should be created successfully");
    }

    @Test
    public void testCacheWithDifferentIntervalsTruncation() throws IOException, InterruptedException {
        // 清理任何现有的缓存文件
        cleanupCacheFiles(getCachePrefix() + "AAPL-PT5M-");

        // 测试不同的时间间隔是否能够正确地截断时间戳
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient, true);
        Instant start = Instant.parse("2021-01-01T12:30:45Z");
        Instant end = Instant.parse("2021-01-01T18:20:10Z");

        // 测试 MINUTE_5 - 应截断为 5 分钟的边界
        dataSource.loadSeriesInstance("AAPL", YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.MINUTE_5, start,
                end);
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 相同的请求应命中缓存
        dataSource.loadSeriesInstance("AAPL", YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.MINUTE_5, start,
                end);
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 不同的 5 分钟周期应该是一个缓存未命中的情况
        Instant start2 = Instant.parse("2021-01-01T12:35:00Z"); // 不同的 5 分钟周期
        dataSource.loadSeriesInstance("AAPL", YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.MINUTE_5, start2,
                end);
        verify(mockClient, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理
        cleanupCacheFiles(getCachePrefix() + "AAPL-PT5M-");
    }

    @Test
    public void testCacheWithFailedRequest() throws IOException, InterruptedException {
        // 清理任何现有的缓存文件——确保没有缓存的成功响应
        cleanupCacheFiles(getCachePrefix() + "AAPL-PT24H-");

        // 未通过的测试请求不会写入缓存
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(404); // 失败请求
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient, true);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 首次请求失败
        BarSeries series1 = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);
        assertNull(series1, "Should return null for failed request");
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 第二次请求仍应能够调用 API（对于失败的请求，不创建缓存）
        BarSeries series2 = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);
        assertNull(series2, "Should return null for failed request");
        verify(mockClient, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testGetSourceName() {
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource();
        assertEquals("YahooFinance", dataSource.getSourceName(), "Should return 'YahooFinance' as source name");
    }

    @Test
    public void testGetSourceNameUsedInCacheFileGeneration() {
        // 请确认 getSourceName()在缓存文件生成过程中被正确使用。
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource();
        String sourceName = dataSource.getSourceName();
        assertFalse(sourceName.isEmpty(), "Source name should not be empty");
        assertEquals("YahooFinance", sourceName, "Source name should be 'YahooFinance'");

        // 验证缓存前缀与源名称是否匹配。
        String cachePrefix = getCachePrefix();
        assertEquals(sourceName + "-", cachePrefix, "Cache prefix should be source name followed by dash");
    }

    @Test
    public void testConstructorWithCustomCacheDirectory() throws IOException {
        String customCacheDir = "temp/yahoo-custom";
        Path customCachePath = Paths.get(customCacheDir);
        try {
            YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(customCacheDir);
            assertNotNull(dataSource, "DataSource should be created successfully");
            assertEquals(customCacheDir, dataSource.getResponseCacheDir(),
                    "Cache directory should match the provided custom directory");
        } finally {
            // 清理：如果已创建目录，请删除该目录。
            deleteDirectory(customCachePath);
        }
    }

    @Test
    public void testConstructorWithHttpClientWrapperAndCustomCacheDirectory() throws IOException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        String customCacheDir = "temp/yahoo-custom-wrapper";
        Path customCachePath = Paths.get(customCacheDir);
        try {
            YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient,
                    customCacheDir);
            assertNotNull(dataSource, "DataSource should be created successfully");
            assertEquals(customCacheDir, dataSource.getResponseCacheDir(),
                    "Cache directory should match the provided custom directory");
        } finally {
            // 清理：如果已创建目录，请删除该目录。
            deleteDirectory(customCachePath);
        }
    }

    @Test
    public void testConstructorWithHttpClientAndCustomCacheDirectory() throws IOException {
        HttpClient httpClient = HttpClient.newHttpClient();
        String customCacheDir = "temp/yahoo-custom-http";
        Path customCachePath = Paths.get(customCacheDir);
        try {
            YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(httpClient,
                    customCacheDir);
            assertNotNull(dataSource, "DataSource should be created successfully");
            assertEquals(customCacheDir, dataSource.getResponseCacheDir(),
                    "Cache directory should match the provided custom directory");
        } finally {
            // 清理：如果已创建目录，请删除该目录。
            deleteDirectory(customCachePath);
        }
    }

    @Test
    public void testConstructorWithNullCacheDirectory() {
        assertThrows(IllegalArgumentException.class, () -> {
            new YahooFinanceHttpBarSeriesDataSource((String) null);
        }, "Constructor should throw IllegalArgumentException for null cache directory");
    }

    @Test
    public void testConstructorWithEmptyCacheDirectory() {
        assertThrows(IllegalArgumentException.class, () -> {
            new YahooFinanceHttpBarSeriesDataSource("");
        }, "Constructor should throw IllegalArgumentException for empty cache directory");

        assertThrows(IllegalArgumentException.class, () -> {
            new YahooFinanceHttpBarSeriesDataSource("   ");
        }, "Constructor should throw IllegalArgumentException for whitespace-only cache directory");
    }

    @Test
    public void testGetResponseCacheDirWithDefaultDirectory() {
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource();
        assertEquals(AbstractHttpBarSeriesDataSource.DEFAULT_RESPONSE_CACHE_DIR, dataSource.getResponseCacheDir(),
                "Default cache directory should be used when not specified");
    }

    @Test
    public void testGetResponseCacheDirWithCustomDirectory() throws IOException {
        String customCacheDir = "temp/my-custom-yahoo-cache";
        Path customCachePath = Paths.get(customCacheDir);
        try {
            YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(customCacheDir);
            assertEquals(customCacheDir, dataSource.getResponseCacheDir(), "Custom cache directory should be returned");
        } finally {
            // 清理：如果已创建目录，请删除该目录。
            deleteDirectory(customCachePath);
        }
    }

    @Test
    public void testCacheFilesCreatedInCustomDirectory() throws IOException, InterruptedException {
        // 为此测试使用唯一的自定义缓存目录。
        String customCacheDir = "temp/yahoo-custom-dir-test";
        Path customCachePath = Paths.get(customCacheDir);

        // 清理任何现有的缓存文件
        if (Files.exists(customCachePath)) {
            Files.list(customCachePath)
                    .filter(path -> path.getFileName().toString().startsWith(getCachePrefix() + "AAPL-PT24H-"))
                    .forEach(path -> {
                        try {
                            Files.delete(path);
                        } catch (IOException e) {
                            // 忽略清理错误
                        }
                    });
        }

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient,
                customCacheDir);

        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 第一个请求——应在自定义目录中创建缓存文件
        BarSeries series1 = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);
        assertNotNull(series1, "First request should return data");

        // 验证缓存文件已创建在自定义目录中
        assertTrue(Files.exists(customCachePath), "Custom cache directory should exist");
        boolean cacheFileExists = Files.list(customCachePath)
                .anyMatch(path -> path.getFileName().toString().startsWith(getCachePrefix() + "AAPL-PT24H-"));
        assertTrue(cacheFileExists, "Cache file should be created in custom directory");

        // 第二个请求——应使用缓存（仅验证一次 API 调用）
        BarSeries series2 = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);
        assertNotNull(series2, "Second request should return cached data");
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理：删除所有文件，然后删除目录
        deleteDirectory(customCachePath);
    }

    @Test
    public void testCacheDirectoryTrimming() throws IOException {
        // 测试缓存目录路径是否正确修剪
        String customCacheDirWithWhitespace = "  temp/yahoo-trimmed  ";
        String trimmedDir = "temp/yahoo-trimmed";
        Path trimmedDirPath = Paths.get(trimmedDir);
        try {
            YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(
                    customCacheDirWithWhitespace);
            assertEquals(trimmedDir, dataSource.getResponseCacheDir(),
                    "Cache directory should be trimmed of leading/trailing whitespace");
        } finally {
            // 清理：如果已创建目录，请删除该目录。
            deleteDirectory(trimmedDirPath);
        }
    }

    @Test
    public void testDeleteAllCacheFiles() throws IOException, InterruptedException {
        // 为此测试使用唯一的自定义缓存目录。
        String customCacheDir = "temp/yahoo-delete-all-test";
        Path customCachePath = Paths.get(customCacheDir);

        // 清理任何现有的缓存文件
        if (Files.exists(customCachePath)) {
            Files.list(customCachePath)
                    .filter(path -> path.getFileName().toString().startsWith(getCachePrefix() + "AAPL-PT24H-"))
                    .forEach(path -> {
                        try {
                            Files.delete(path);
                        } catch (IOException e) {
                            // 忽略清理错误
                        }
                    });
        }

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient,
                customCacheDir);

        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 创建缓存文件
        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);
        assertNotNull(series, "Should return data");

        // 验证缓存文件已创建。
        assertTrue(Files.exists(customCachePath), "Custom cache directory should exist");
        long fileCountBefore = Files.list(customCachePath)
                .filter(path -> path.getFileName().toString().startsWith(getCachePrefix() + "AAPL-PT24H-"))
                .count();
        assertTrue(fileCountBefore > 0, "Cache file should exist");

        // 删除所有缓存文件
        int deletedCount = dataSource.deleteAllCacheFiles();
        assertTrue(deletedCount > 0, "Should have deleted at least one file");

        // 验证缓存文件已删除
        long fileCountAfter = Files.list(customCachePath)
                .filter(path -> path.getFileName().toString().startsWith(getCachePrefix() + "AAPL-PT24H-"))
                .count();
        assertEquals(0, fileCountAfter, "All cache files should be deleted");

        // 清理：删除目录
        deleteDirectory(customCachePath);
    }

    @Test
    public void testDeleteCacheFilesOlderThan() throws IOException, InterruptedException {
        // 为此测试使用唯一的自定义缓存目录。
        String customCacheDir = "temp/yahoo-delete-old-test";
        Path customCachePath = Paths.get(customCacheDir);

        // 清理任何现有的缓存文件
        if (Files.exists(customCachePath)) {
            Files.list(customCachePath)
                    .filter(path -> path.getFileName().toString().startsWith(getCachePrefix()))
                    .forEach(path -> {
                        try {
                            Files.delete(path);
                        } catch (IOException e) {
                            // 忽略清理错误
                        }
                    });
        }

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient,
                customCacheDir);

        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 创建缓存文件
        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);
        assertNotNull(series, "Should return data");

        // 验证缓存文件已创建。
        assertTrue(Files.exists(customCachePath), "Custom cache directory should exist");

        // 删除超过 1 天的文件（不应删除我们刚刚创建的文件）
        int deletedCount = dataSource.deleteCacheFilesOlderThan(Duration.ofDays(1));
        assertEquals(0, deletedCount, "Should not delete recently created file");

        // 删除超过 0 秒的文件（应删除所有文件）
        deletedCount = dataSource.deleteCacheFilesOlderThan(Duration.ZERO);
        assertTrue(deletedCount > 0, "Should have deleted the cache file");

        // 验证缓存文件已删除
        long fileCountAfter = Files.list(customCachePath)
                .filter(path -> path.getFileName().toString().startsWith(getCachePrefix()))
                .count();
        assertEquals(0, fileCountAfter, "All cache files should be deleted");

        // 清理：删除目录
        deleteDirectory(customCachePath);
    }

    @Test
    public void testDeleteStaleCacheFiles() throws IOException, InterruptedException {
        // 为此测试使用唯一的自定义缓存目录。
        String customCacheDir = "temp/yahoo-delete-stale-test";
        Path customCachePath = Paths.get(customCacheDir);

        // 清理任何现有的缓存文件
        if (Files.exists(customCachePath)) {
            Files.list(customCachePath)
                    .filter(path -> path.getFileName().toString().startsWith(getCachePrefix()))
                    .forEach(path -> {
                        try {
                            Files.delete(path);
                        } catch (IOException e) {
                            // 忽略清理错误
                        }
                    });
        }

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient,
                customCacheDir);

        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 创建缓存文件
        BarSeries series = dataSource.loadSeriesInstance("AAPL",
                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end);
        assertNotNull(series, "Should return data");

        // 删除过期的文件（默认 30 天）- 不应删除最近创建的文件
        int deletedCount = dataSource.deleteStaleCacheFiles();
        assertEquals(0, deletedCount, "Should not delete recently created file");

        // 删除具有自定义过期时间（0 天）的旧文件——应删除所有文件
        deletedCount = dataSource.deleteStaleCacheFiles(Duration.ZERO);
        assertTrue(deletedCount > 0, "Should have deleted the cache file");

        // 清理：删除目录
        deleteDirectory(customCachePath);
    }

    @Test
    public void testDeleteCacheFilesWithNonExistentDirectory() throws IOException {
        String cacheDir = "temp/yahoo-non-existent-cache-dir";
        Path cacheDirPath = Paths.get(cacheDir);
        try {
            YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(cacheDir);
            int deletedCount = dataSource.deleteAllCacheFiles();
            assertEquals(0, deletedCount, "Should return 0 for non-existent directory");
        } finally {
            // 清理：如果由构造方法创建了目录，请删除该目录
            deleteDirectory(cacheDirPath);
        }
    }

    @Test
    public void testPathTraversalInNotesIsSanitized() throws Exception {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        String customCacheDir = "temp/yahoo-path-traversal-test";
        Path customCachePath = Paths.get(customCacheDir).toAbsolutePath();
        try {
            YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient,
                    customCacheDir);
            Instant start = Instant.parse("2023-01-01T00:00:00Z");
            Instant end = Instant.parse("2023-01-10T00:00:00Z");

            // 包含路径遍历字符的注释
            BarSeries series = dataSource.loadSeriesInstance("AAPL",
                    YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end,
                    "../../path_traversal_note");

            assertNotNull(series, "Series should load successfully");
            // 验证缓存文件严格位于 customCachePath 内部
            try (Stream<Path> files = Files.list(customCachePath)) {
                List<Path> cachedFiles = files.toList();
                assertFalse(cachedFiles.isEmpty(), "Cache file should be created");
                for (Path file : cachedFiles) {
                    assertTrue(file.normalize().toAbsolutePath().startsWith(customCachePath),
                            "Cache file path must remain strictly inside cache directory");
                    assertFalse(file.getFileName().toString().contains(".."),
                            "Cache file name must not contain path traversal sequence '..'");
                    assertTrue(file.getFileName().toString().endsWith("_%2E%2E%2F%2E%2E%2Fpath_traversal_note.json"),
                            "Notes must be percent-encoded into the cache file name");
                }
            }
        } finally {
            deleteDirectory(customCachePath);
        }
    }

    @Test
    public void testDistinctNotesNeverShareCacheFile() throws Exception {
        HttpClientWrapper mockClient = mockClientReturning(VALID_JSON_RESPONSE);
        String customCacheDir = "temp/yahoo-distinct-notes-test";
        Path customCachePath = Paths.get(customCacheDir).toAbsolutePath();
        // 一个字符替换的清理工具会将其中几个文件合并到一个文件中。
        // 名称（例如“run/a”和“run a”）；大小写形式在不区分大小写的文件系统中也会共享同一个文件
        List<String> notes = List.of("run_a", "run/a", "run?a", "run\\a", "run a", "run.a", "run%2Fa", "Run_a", "run_A",
                "run_\u00e4", "run_\u00e5");
        try {
            YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient,
                    customCacheDir);
            Instant start = Instant.parse("2023-01-01T00:00:00Z");
            Instant end = Instant.parse("2023-01-10T00:00:00Z");

            for (String note : notes) {
                assertNotNull(
                        dataSource.loadSeriesInstance("AAPL",
                                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end, note),
                        "Series should load for notes '" + note + "'");
            }
            // 所有注释都未缓存：没有其他注释的文件中的内容被保留
            verify(mockClient, times(notes.size())).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
            try (Stream<Path> files = Files.list(customCachePath)) {
                List<String> fileNames = files.map(file -> file.getFileName().toString()).toList();
                assertEquals(notes.size(), fileNames.size(), "Each distinct note must get its own cache file");
                assertEquals(notes.size(),
                        fileNames.stream().map(name -> name.toLowerCase(Locale.ROOT)).distinct().count(),
                        "Cache file names must differ even when compared case-insensitively");
            }

            // 重复请求会读取自己的缓存文件，而不是再次获取。
            for (String note : notes) {
                assertNotNull(
                        dataSource.loadSeriesInstance("AAPL",
                                YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end, note),
                        "Series should load from cache for notes '" + note + "'");
            }
            verify(mockClient, times(notes.size())).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        } finally {
            deleteDirectory(customCachePath);
        }
    }

    @Test
    public void testNotesArePercentEncodedIntoCacheFileName() throws Exception {
        HttpClientWrapper mockClient = mockClientReturning(VALID_JSON_RESPONSE);
        String customCacheDir = "temp/yahoo-encoded-notes-test";
        Path customCachePath = Paths.get(customCacheDir).toAbsolutePath();
        try {
            YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient,
                    customCacheDir);
            Instant start = Instant.parse("2023-01-01T00:00:00Z");
            Instant end = Instant.parse("2023-01-10T00:00:00Z");

            assertNotNull(dataSource.loadSeriesInstance("AAPL",
                    YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end, "Run 1/\u00e4.json%"));

            try (Stream<Path> files = Files.list(customCachePath)) {
                List<String> fileNames = files.map(file -> file.getFileName().toString()).toList();
                assertEquals(1, fileNames.size(), "A single cache file should be created");
                assertTrue(fileNames.get(0).endsWith("_%52un%201%2F%C3%A4%2Ejson%25.json"),
                        "Only lowercase letters, digits, '-' and '_' stay readable: " + fileNames.get(0));
            }
        } finally {
            deleteDirectory(customCachePath);
        }
    }

    @Test
    public void testBlankNotesAddNoSuffixToCacheFileName() throws Exception {
        HttpClientWrapper mockClient = mockClientReturning(VALID_JSON_RESPONSE);
        String customCacheDir = "temp/yahoo-blank-notes-test";
        Path customCachePath = Paths.get(customCacheDir).toAbsolutePath();
        try {
            YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient,
                    customCacheDir);
            Instant start = Instant.parse("2023-01-01T00:00:00Z");
            Instant end = Instant.parse("2023-01-10T00:00:00Z");

            assertNotNull(dataSource.loadSeriesInstance("AAPL",
                    YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end, null));
            assertNotNull(dataSource.loadSeriesInstance("AAPL",
                    YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end, "   "));

            verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
            try (Stream<Path> files = Files.list(customCachePath)) {
                List<String> fileNames = files.map(file -> file.getFileName().toString()).toList();
                assertEquals(1, fileNames.size(), "Null and blank notes must share the notes-free cache file");
                assertTrue(fileNames.get(0).matches("YahooFinance-AAPL-PT24H-\\d+-\\d+\\.json"),
                        "Notes-free cache file must have no notes suffix: " + fileNames.get(0));
            }
        } finally {
            deleteDirectory(customCachePath);
        }
    }

    @Test
    public void testSurroundingWhitespaceInNotesIsIgnored() throws Exception {
        HttpClientWrapper mockClient = mockClientReturning(VALID_JSON_RESPONSE);
        String customCacheDir = "temp/yahoo-trimmed-notes-test";
        Path customCachePath = Paths.get(customCacheDir).toAbsolutePath();
        try {
            YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient,
                    customCacheDir);
            Instant start = Instant.parse("2023-01-01T00:00:00Z");
            Instant end = Instant.parse("2023-01-10T00:00:00Z");

            assertNotNull(dataSource.loadSeriesInstance("AAPL",
                    YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end, "  run  "));
            assertNotNull(dataSource.loadSeriesInstance("AAPL",
                    YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end, "run"));

            verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
            try (Stream<Path> files = Files.list(customCachePath)) {
                List<String> fileNames = files.map(file -> file.getFileName().toString()).toList();
                assertEquals(1, fileNames.size(), "Padded and trimmed notes must share one cache file");
                assertTrue(fileNames.get(0).endsWith("_run.json"), "Unexpected cache file " + fileNames.get(0));
            }
        } finally {
            deleteDirectory(customCachePath);
        }
    }

    @Test
    public void testLongNotesKeepCacheFileNamesBoundedAndDistinct() throws Exception {
        HttpClientWrapper mockClient = mockClientReturning(VALID_JSON_RESPONSE);
        Path customCachePath = Files.createTempDirectory("yahoo-long-cache-notes-");
        Instant start = Instant.parse("2023-01-01T00:00:00Z");
        Instant end = Instant.parse("2023-01-10T00:00:00Z");
        int notesBudget = 255
                - (getCachePrefix() + "AAPL-PT24H-" + start.getEpochSecond() + "-" + end.getEpochSecond() + "_.json")
                        .length();
        String boundaryNote = "a".repeat(notesBudget);
        String uppercaseNote = "A".repeat(69);
        String digest = HexFormat.of()
                .withUpperCase()
                .formatHex(MessageDigest.getInstance("SHA-256").digest(uppercaseNote.getBytes(StandardCharsets.UTF_8)));
        List<String> notes = List.of(boundaryNote, boundaryNote + "a", uppercaseNote, "\u00e4".repeat(100),
                "A".repeat(4096), "A".repeat(4095) + "B", "../\u00e4/".repeat(100),
                "%sha256-" + digest.toLowerCase(Locale.ROOT));
        try {
            YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(mockClient,
                    customCachePath.toString());
            for (int pass = 0; pass < 2; pass++) {
                for (String note : notes) {
                    assertNotNull(dataSource.loadSeriesInstance("AAPL",
                            YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval.DAY_1, start, end, note));
                }
            }
            verify(mockClient, times(notes.size())).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
            try (Stream<Path> files = Files.list(customCachePath)) {
                List<Path> cacheFiles = files.toList();
                List<String> fileNames = cacheFiles.stream().map(file -> file.getFileName().toString()).toList();
                assertEquals(notes.size(), fileNames.size(), "Every note must have a reusable cache file");
                assertEquals(notes.size(),
                        fileNames.stream().map(name -> name.toLowerCase(Locale.ROOT)).distinct().count(),
                        "Digest keys and literal digest-shaped notes must remain distinct");
                assertTrue(fileNames.stream().anyMatch(name -> name.endsWith("_" + boundaryNote + ".json")),
                        "A note that exactly fits the filename budget must keep its readable encoding");
                assertTrue(fileNames.stream().anyMatch(name -> name.endsWith("_%sha256-" + digest + ".json")),
                        "The full note must determine the SHA-256 key");
                for (Path file : cacheFiles) {
                    assertEquals(customCachePath, file.getParent());
                    assertTrue(file.getFileName().toString().getBytes(StandardCharsets.UTF_8).length <= 255,
                            "Cache file must fit the filesystem component limit: " + file);
                    assertNotNull(dataSource.loadSeries(file.toString()), "Digest-key filenames must remain loadable");
                }
            }
        } finally {
            deleteDirectory(customCachePath);
        }
    }

    private static HttpClientWrapper mockClientReturning(String body) throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(body);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);
        return mockClient;
    }
}
