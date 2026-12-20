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
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 对 {@link CoinbaseHttpBarSeriesDataSource} 类进行单元测试。
 * <p>
 * 此测试类验证了 {@code CoinbaseHttpBarSeriesDataSource} 在从 Coinbase API 加载 K
 * 线序列数据时的行为，包括成功的响应、错误处理、分页以及边缘情况的处理。
 * </p>
 */
@SuppressWarnings("unchecked")
public class CoinbaseHttpBarSeriesDataSourceTest {

    private static final String VALID_JSON_RESPONSE = """
            {
                "candles": [
                    {
                        "start": "1609459200",
                        "low": "99.0",
                        "high": "105.0",
                        "open": "100.0",
                        "close": "104.0",
                        "volume": "1000000"
                    },
                    {
                        "start": "1609545600",
                        "low": "100.0",
                        "high": "106.0",
                        "open": "101.0",
                        "close": "105.0",
                        "volume": "1100000"
                    },
                    {
                        "start": "1609632000",
                        "low": "101.0",
                        "high": "107.0",
                        "open": "102.0",
                        "close": "106.0",
                        "volume": "1200000"
                    }
                ]
            }
            """;

    /**
     * 辅助方法用于清理符合特定模式的缓存文件。这样可以确保测试在干净的缓存状态下开始。
     *
     * @param pattern 需要匹配的文件名模式（例如："Coinbase-BTC-USD-PT24H-"）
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
     * @return 缓存文件前缀（例如："Coinbase-"）
     */
    private String getCachePrefix() {
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource();
        String sourceName = dataSource.getSourceName();
        return sourceName.isEmpty() ? "" : sourceName + "-";
    }

    private CoinbaseHttpBarSeriesDataSource newNoDelayDataSource(HttpClientWrapper httpClient) {
        return new CoinbaseHttpBarSeriesDataSource(httpClient) {
            @Override
            void pauseBetweenPaginatedRequests() {
                // 保持模拟的分页测试具有确定性和高效性。
            }
        };
    }

    @Test
    public void testConstructorWithNullHttpClientWrapper() {
        assertThrows(IllegalArgumentException.class, () -> {
            new CoinbaseHttpBarSeriesDataSource((HttpClientWrapper) null);
        }, "Constructor should throw IllegalArgumentException for null HttpClientWrapper");
    }

    @Test
    public void testConstructorWithHttpClientWrapper() {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient);
        assertNotNull(dataSource, "DataSource should be created successfully");
    }

    @Test
    public void testConstructorWithHttpClient() {
        HttpClient httpClient = HttpClient.newHttpClient();
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(httpClient);
        assertNotNull(dataSource, "DataSource should be created successfully");
    }

    @Test
    public void testLoadSeriesWithValidResponse() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNotNull(series, "BarSeries should not be null");
        assertEquals(3, series.getBarCount(), "Should have 3 bars");
        assertEquals("BTC-USD", series.getName(), "Series name should match product ID");
        assertTrue(series.getBar(0).getClosePrice().doubleValue() > 0, "Close price should be positive");
    }

    @Test
    public void testLoadSeriesWithNullProductId() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance(null, CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY,
                start, end);

        assertNull(series, "Should return null for null product ID");
        verify(mockClient, never()).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testLoadSeriesWithEmptyProductId() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("   ",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNull(series, "Should return null for empty product ID");
        verify(mockClient, never()).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testLoadSeriesWithNullStartDateTime() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient);
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, null, end);

        assertNull(series, "Should return null for null start date");
        verify(mockClient, never()).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testLoadSeriesWithNullEndDateTime() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, null);

        assertNull(series, "Should return null for null end date");
        verify(mockClient, never()).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testLoadSeriesWithInvalidDateRange() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-03T00:00:00Z");
        Instant end = Instant.parse("2021-01-01T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNull(series, "Should return null when start is after end");
        verify(mockClient, never()).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testLoadSeriesWithHttpError() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(404);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNull(series, "Should return null for HTTP error status");
    }

    @Test
    public void testLoadSeriesWithIOException() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new IOException("Network error"));

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNull(series, "Should return null when IOException occurs");
    }

    @Test
    public void testLoadSeriesWithInterruptedException() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new InterruptedException("Interrupted"));

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNull(series, "Should return null when InterruptedException occurs");
    }

    @Test
    public void testLoadSeriesWithInvalidJson() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn("invalid json");
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNull(series, "Should return null for invalid JSON");
    }

    @Test
    public void testLoadSeriesWithEmptyResults() throws IOException, InterruptedException {
        String emptyResultsJson = """
                {
                    "candles": []
                }
                """;

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(emptyResultsJson);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNull(series, "Should return null for empty results");
    }

    @Test
    public void testLoadSeriesWithNullValuesInData() throws IOException, InterruptedException {
        String jsonWithNulls = """
                {
                    "candles": [
                        {
                            "start": "1609459200",
                            "low": "99.0",
                            "high": "105.0",
                            "open": "100.0",
                            "close": "104.0",
                            "volume": "1000000"
                        },
                        {
                            "start": null,
                            "low": "100.0",
                            "high": "106.0",
                            "open": null,
                            "close": "105.0",
                            "volume": "1100000"
                        },
                        {
                            "start": "1609632000",
                            "low": "101.0",
                            "high": "107.0",
                            "open": "102.0",
                            "close": "106.0",
                            "volume": "1200000"
                        }
                    ]
                }
                """;

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(jsonWithNulls);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNotNull(series, "BarSeries should not be null");
        assertEquals(2, series.getBarCount(), "Should skip bars with null values");
    }

    @Test
    public void testLoadSeriesStaticMethodWithBarCount() {
        // 注意：静态方法使用 DEFAULT_INSTANCE，而实际使用的是 HttpClient。
        // 此测试用于验证静态方法签名和错误处理
        BarSeries series = CoinbaseHttpBarSeriesDataSource.loadSeries("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, 0);

        assertNull(series, "Should return null for bar count <= 0");
    }

    @Test
    public void testLoadSeriesStaticMethodWithDays() {
        // 注意：静态方法使用 DEFAULT_INSTANCE，而实际使用的是 HttpClient。
        // 此测试验证静态方法签名
        BarSeries series = CoinbaseHttpBarSeriesDataSource.loadSeries("BTC-USD", 0);

        assertNull(series, "Should return null for days <= 0");
    }

    @Test
    public void testCoinbaseIntervalEnum() {
        CoinbaseHttpBarSeriesDataSource.CoinbaseInterval interval = CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY;
        assertEquals(Duration.ofDays(1), interval.getDuration(), "Duration should match");
        assertEquals("ONE_DAY", interval.getApiValue(), "API value should match");
    }

    @Test
    public void testLoadSeriesSkipsNullVolume() throws IOException, InterruptedException {
        String jsonWithNullVolume = """
                {
                    "candles": [
                        {
                            "start": "1609459200",
                            "low": "99.0",
                            "high": "105.0",
                            "open": "100.0",
                            "close": "104.0",
                            "volume": null
                        }
                    ]
                }
                """;

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(jsonWithNullVolume);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-02T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNotNull(series, "BarSeries should not be null");
        assertEquals(1, series.getBarCount(), "Should have 1 bar");
        assertEquals(0.0, series.getBar(0).getVolume().doubleValue(), 0.001, "Null volume should be 0");
    }

    @Test
    public void testPaginationWithMultipleChunks() throws IOException, InterruptedException {
        // 通过请求超过 350 根 K 线来测试分页功能
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);

        // 第一部分响应（350 根 K 线柱）
        StringBuilder chunk1Json = new StringBuilder("{\"candles\":[");
        for (int i = 0; i < 350; i++) {
            if (i > 0) {
                chunk1Json.append(",");
            }
            long timestamp = 1609459200L + (i * 86400L); // 每日 K 线图
            chunk1Json.append(String.format(
                    "{\"start\":\"%d\",\"low\":\"99.0\",\"high\":\"105.0\",\"open\":\"100.0\",\"close\":\"104.0\",\"volume\":\"1000000\"}",
                    timestamp));
        }
        chunk1Json.append("]}");

        // 第二部分响应——时间戳应在第一部分结束之后
        // 第一部分结束于：1609459200 + (350 * 86400) = 1639699200
        // 第二部分从：1639699200 + 86400 = 1639785600 开始
        String chunk2Json = """
                {
                    "candles": [
                        {
                            "start": "1639785600",
                            "low": "101.0",
                            "high": "107.0",
                            "open": "102.0",
                            "close": "106.0",
                            "volume": "1200000"
                        }
                    ]
                }
                """;

        HttpResponseWrapper<String> mockResponse1 = mock(HttpResponseWrapper.class);
        HttpResponseWrapper<String> mockResponse2 = mock(HttpResponseWrapper.class);

        when(mockResponse1.statusCode()).thenReturn(200);
        when(mockResponse1.body()).thenReturn(chunk1Json.toString());
        when(mockResponse2.statusCode()).thenReturn(200);
        when(mockResponse2.body()).thenReturn(chunk2Json);

        // 针对不同的请求返回不同的响应。
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse1)
                .thenReturn(mockResponse2)
                .thenReturn(mockResponse2); // 如果有更多调用情况

        CoinbaseHttpBarSeriesDataSource dataSource = newNoDelayDataSource(mockClient);
        // 请求：351 天的每日数据（超过 350 根 K 线限制）
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-12-18T00:00:00Z"); // ~351 天

        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNotNull(series, "BarSeries should not be null");
        assertEquals(351, series.getBarCount(), "Should have 351 bars from 2 chunks");
        assertEquals("BTC-USD", series.getName(), "Series name should match product ID");

        // 验证是否进行了多个 HTTP 请求（发生了分页）。
        verify(mockClient, atLeast(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testPaginationWithOverlappingTimestamps() throws IOException, InterruptedException {
        // 测试分页功能是否正确去重了重复的时间戳
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);

        // 两个片段具有相同的时间戳（重叠场景）。
        String chunk1Json = """
                {
                    "candles": [
                        {
                            "start": "1609459200",
                            "low": "99.0",
                            "high": "105.0",
                            "open": "100.0",
                            "close": "104.0",
                            "volume": "1000000"
                        }
                    ]
                }
                """;

        String chunk2Json = """
                {
                    "candles": [
                        {
                            "start": "1609459200",
                            "low": "99.0",
                            "high": "105.0",
                            "open": "100.0",
                            "close": "104.0",
                            "volume": "1000000"
                        },
                        {
                            "start": "1609545600",
                            "low": "100.0",
                            "high": "106.0",
                            "open": "101.0",
                            "close": "105.0",
                            "volume": "1100000"
                        }
                    ]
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

        CoinbaseHttpBarSeriesDataSource dataSource = newNoDelayDataSource(mockClient);
        // 触发分页请求的请求范围
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-12-18T00:00:00Z"); // 超过 350 根 K 线

        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNotNull(series, "BarSeries should not be null");
        // 应去除重复的时间戳，只保留 2 个唯一的 K 线。
        assertEquals(2, series.getBarCount(), "Should deduplicate overlapping timestamps");
    }

    @Test
    public void testPaginationWithFailedChunk() throws IOException, InterruptedException {
        // 测试即使一个片段出现故障，分页功能仍将继续运行。
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);

        String chunk1Json = """
                {
                    "candles": [
                        {
                            "start": "1609459200",
                            "low": "99.0",
                            "high": "105.0",
                            "open": "100.0",
                            "close": "104.0",
                            "volume": "1000000"
                        }
                    ]
                }
                """;

        HttpResponseWrapper<String> mockResponse1 = mock(HttpResponseWrapper.class);
        HttpResponseWrapper<String> mockResponse2 = mock(HttpResponseWrapper.class);

        when(mockResponse1.statusCode()).thenReturn(200);
        when(mockResponse1.body()).thenReturn(chunk1Json);
        when(mockResponse2.statusCode()).thenReturn(404); // 第二部分失败。

        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse1)
                .thenReturn(mockResponse2);

        CoinbaseHttpBarSeriesDataSource dataSource = newNoDelayDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-12-18T00:00:00Z"); // 超过 350 根 K 线

        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNotNull(series, "BarSeries should not be null");
        assertEquals(1, series.getBarCount(), "Should have 1 bar from successful chunk");
    }

    @Test
    public void testPaginationWithAllChunksFailing() throws IOException, InterruptedException {
        // 测试当所有块都失败时，分页功能是否会返回 null。
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);

        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(500); // 所有块都失败

        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = newNoDelayDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-12-18T00:00:00Z"); // 超过 350 根 K 线

        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNull(series, "Should return null when all chunks fail");
    }

    @Test
    public void testNoPaginationWhenUnderLimit() throws IOException, InterruptedException {
        // 测试当范围低于 350 根 K 线时，分页功能是否不会被触发
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);

        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z"); // 仅 3 天，低于 350 的限额

        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNotNull(series, "BarSeries should not be null");
        // 应仅进行一次请求（无分页）。
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testConstructorWithCachingEnabled() {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, true);
        assertNotNull(dataSource, "DataSource should be created successfully with caching enabled");
    }

    @Test
    public void testConstructorWithCachingDisabled() {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, false);
        assertNotNull(dataSource, "DataSource should be created successfully with caching disabled");
    }

    @Test
    public void testConstructorWithBooleanCachingParameter() {
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(true);
        assertNotNull(dataSource, "DataSource should be created successfully with caching enabled");
    }

    @Test
    public void testCacheHitForSameRequest() throws IOException, InterruptedException {
        // 清理与此测试相关的所有缓存文件
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-PT24H-");

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, true);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 第一个请求 - 应该会调用 API
        BarSeries series1 = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNotNull(series1, "First request should return data");
        assertEquals(3, series1.getBarCount(), "Should have 3 bars");
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 第二个请求具有相同的参数——应使用缓存。
        BarSeries series2 = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNotNull(series2, "Second request should return cached data");
        assertEquals(3, series2.getBarCount(), "Should have 3 bars from cache");
        // 不应再调用其他 API
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理由此测试生成的缓存文件
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-PT24H-");
    }

    @Test
    public void testCacheFileReloadRoundTripsDashedProductIdAndInterval() throws IOException, InterruptedException {
        // 清理与此测试相关的所有缓存文件
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-");

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, true);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 第一个请求会写入缓存文件
        BarSeries written = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_HOUR, start, end);
        assertNotNull(written, "First request should return data");

        // 找到与虚线产品 ID 对应的缓存文件
        Path cacheDir = Paths.get(AbstractHttpBarSeriesDataSource.DEFAULT_RESPONSE_CACHE_DIR);
        List<Path> cacheFiles;
        try (Stream<Path> stream = Files.list(cacheDir)) {
            cacheFiles = stream
                    .filter(path -> path.getFileName().toString().startsWith(getCachePrefix() + "BTC%2DUSD-"))
                    .toList();
        }
        assertEquals(1, cacheFiles.size(), "Exactly one cache file should be written for BTC-USD");
        Path cacheFile = cacheFiles.getFirst();

        // 从缓存文件路径加载：产品 ID 和间隔必须完全一致
        BarSeries reloaded = dataSource.loadSeries(cacheFile.toString());
        assertNotNull(reloaded, "Reload from cache file should return data");
        assertEquals("BTC-USD", reloaded.getName(), "Dashed product ID must round-trip exactly");
        assertEquals(Duration.ofHours(1), reloaded.getFirstBar().getTimePeriod(), "Interval must round-trip exactly");

        // 清理
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-");
    }

    @Test
    public void testCacheMissForDifferentProductId() throws IOException, InterruptedException {
        // 清理任何现有的缓存文件
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-PT24H-");
        cleanupCacheFiles(getCachePrefix() + "ETH%2DUSD-PT24H-");

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, true);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 首次 BTC-USD 请求
        dataSource.loadSeriesInstance("BTC-USD", CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 第二次对 ETH-USD 的请求——应该是一个缓存缺失
        dataSource.loadSeriesInstance("ETH-USD", CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);
        verify(mockClient, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-PT24H-");
        cleanupCacheFiles(getCachePrefix() + "ETH%2DUSD-PT24H-");
    }

    @Test
    public void testCacheMissForDifferentInterval() throws IOException, InterruptedException {
        // 清理任何现有的缓存文件
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-PT24H-");
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-PT1H-");

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, true);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 第一个请求，时间间隔为 ONE_DAY
        dataSource.loadSeriesInstance("BTC-USD", CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 第二个请求，时间间隔为 ONE_HOUR - 应该是缓存未命中
        dataSource.loadSeriesInstance("BTC-USD", CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_HOUR, start, end);
        verify(mockClient, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-PT24H-");
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-PT1H-");
    }

    @Test
    public void testCacheHitWithTruncatedTimestamps() throws IOException, InterruptedException {
        // 清理任何现有的缓存文件
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-PT24H-");

        // 测试当时间戳被截断为相同的缓存键时，缓存命中功能是否仍然有效。
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, true);
        Instant baseStart = Instant.parse("2021-01-01T00:00:00Z");
        Instant baseEnd = Instant.parse("2021-01-03T00:00:00Z");

        // 首次请求
        dataSource.loadSeriesInstance("BTC-USD", CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, baseStart,
                baseEnd);
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 第二个请求的时间戳略有不同，应该缩放到相同的缓存键。对于 ONE_DAY，时间戳应该缩放到一天的开始。
        Instant start2 = Instant.parse("2021-01-01T12:30:45Z"); // 同一天，不同时间
        Instant end2 = Instant.parse("2021-01-03T18:20:10Z"); // 同一天，不同时间

        dataSource.loadSeriesInstance("BTC-USD", CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start2,
                end2);
        // 应使用缓存，因为时间戳会被截断为相同的值
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-PT24H-");
    }

    @Test
    public void testCacheWriteOnSuccessfulRequest() throws IOException, InterruptedException {
        // 清理任何现有的缓存文件
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-PT24H-");

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, true);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);

        assertNotNull(series, "Should return data");
        // 验证是否已创建缓存文件（通过检查第二个请求是否使用缓存来间接判断）
        BarSeries series2 = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);
        assertNotNull(series2, "Second request should return cached data");
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-PT24H-");
    }

    @Test
    public void testNoCacheWriteWhenCachingDisabled() throws IOException, InterruptedException {
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, false);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 首次请求
        dataSource.loadSeriesInstance("BTC-USD", CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 第二个请求——由于缓存已禁用，应该再次调用 API
        dataSource.loadSeriesInstance("BTC-USD", CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);
        verify(mockClient, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testCacheHitForHistoricalData() throws IOException, InterruptedException {
        // 清理任何现有的缓存文件
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-PT24H-");

        // 历史数据（结束日期为过去）应无限期缓存。
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, true);
        // 使用历史日期（过去超过 1 天）
        Instant start = Instant.parse("2020-01-01T00:00:00Z");
        Instant end = Instant.parse("2020-01-03T00:00:00Z");

        // 首次请求
        dataSource.loadSeriesInstance("BTC-USD", CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 第二个请求——即使时间已经过去，仍应使用缓存
        dataSource.loadSeriesInstance("BTC-USD", CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-PT24H-");
    }

    @Test
    public void testCacheWithBarCountMethod() throws IOException, InterruptedException {
        // 使用唯一的注释标识符，以避免与其他测试发生缓存冲突
        String uniqueNotes = String.valueOf(System.currentTimeMillis());
        String productId = "TEST-BARCOUNT";
        cleanupCacheFiles(getCachePrefix() + productId.replace("-", "%2D") + "-PT24H-");

        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, true);

        // 首次使用 barCount 方法时附带注释
        BarSeries series1 = dataSource.loadSeriesInstance(productId,
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, 3, uniqueNotes);
        assertNotNull(series1, "Should return data");
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 第二个请求与相同的 barCount 和注释 - 应使用缓存
        BarSeries series2 = dataSource.loadSeriesInstance(productId,
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, 3, uniqueNotes);
        assertNotNull(series2, "Should return data");
        // 请使用仅限缓存使用的 1 次 API 调用。
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理
        cleanupCacheFiles(getCachePrefix() + productId.replace("-", "%2D") + "-PT24H-");
    }

    @Test
    public void testCacheDirectoryCreation() {
        // 测试在启用缓存功能时，缓存目录是否创建成功。
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, true);

        // 构造方法应该尝试创建缓存目录。如果没有文件系统访问权限，我们无法轻松测试这一点，但我们可以验证构造方法不会抛出异常。
        assertNotNull(dataSource, "DataSource should be created successfully");
    }

    @Test
    public void testCacheWithDifferentIntervalsTruncation() throws IOException, InterruptedException {
        // 清理任何现有的缓存文件
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-PT5M-");

        // 测试不同的时间间隔是否能够正确地截断时间戳
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, true);
        Instant start = Instant.parse("2021-01-01T12:30:45Z");
        Instant end = Instant.parse("2021-01-01T18:20:10Z");

        // 测试 FIVE_MINUTE - 应截断为 5 分钟的边界
        dataSource.loadSeriesInstance("BTC-USD", CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.FIVE_MINUTE, start,
                end);
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 相同的请求应命中缓存
        dataSource.loadSeriesInstance("BTC-USD", CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.FIVE_MINUTE, start,
                end);
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 不同的 5 分钟周期应该是一个缓存未命中的情况
        Instant start2 = Instant.parse("2021-01-01T12:35:00Z"); // 不同的 5 分钟周期
        dataSource.loadSeriesInstance("BTC-USD", CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.FIVE_MINUTE, start2,
                end);
        verify(mockClient, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-PT5M-");
    }

    @Test
    public void testCacheWithFailedRequest() throws IOException, InterruptedException {
        // 清理任何现有的缓存文件——确保没有缓存的成功响应
        cleanupCacheFiles(getCachePrefix() + "BTC%2DUSD-PT24H-");

        // 未通过的测试请求不会写入缓存
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);

        when(mockResponse.statusCode()).thenReturn(404); // 失败请求
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, true);
        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 首次请求失败
        BarSeries series1 = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);
        assertNull(series1, "Should return null for failed request");
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 第二次请求仍应能够调用 API（对于失败的请求，不创建缓存）
        BarSeries series2 = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);
        assertNull(series2, "Should return null for failed request");
        verify(mockClient, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    public void testGetSourceName() {
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource();
        assertEquals("Coinbase", dataSource.getSourceName(), "Should return 'Coinbase' as source name");
    }

    @Test
    public void testGetSourceNameUsedInCacheFileGeneration() {
        // 请确认 getSourceName()在缓存文件生成过程中被正确使用。
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource();
        String sourceName = dataSource.getSourceName();
        assertFalse(sourceName.isEmpty(), "Source name should not be empty");
        assertEquals("Coinbase", sourceName, "Source name should be 'Coinbase'");

        // 验证缓存前缀与源名称是否匹配。
        String cachePrefix = getCachePrefix();
        assertEquals(sourceName + "-", cachePrefix, "Cache prefix should be source name followed by dash");
    }

    @Test
    public void testAllCoinbaseIntervalValues() {
        // 测试所有间隔枚举值
        CoinbaseHttpBarSeriesDataSource.CoinbaseInterval[] intervals = CoinbaseHttpBarSeriesDataSource.CoinbaseInterval
                .values();

        assertTrue(intervals.length > 0, "Should have at least one interval");

        for (CoinbaseHttpBarSeriesDataSource.CoinbaseInterval interval : intervals) {
            assertNotNull(interval.getDuration(), "Duration should not be null for " + interval);
            assertNotNull(interval.getApiValue(), "API value should not be null for " + interval);
            assertFalse(interval.getApiValue().isEmpty(), "API value should not be empty for " + interval);
        }
    }

    @Test
    public void testLoadSeriesWithBarSeriesDataSourceInterface() {
        // 测试 BarSeriesDataSource 接口方法。
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource();

        // 使用持续时间测试 loadSeries
        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries(null, Duration.ofDays(1), Instant.now().minusSeconds(86400), Instant.now());
        }, "Should throw IllegalArgumentException for null product ID");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("BTC-USD", (Duration) null, Instant.now().minusSeconds(86400), Instant.now());
        }, "Should throw IllegalArgumentException for null interval");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("BTC-USD", Duration.ofDays(1), null, Instant.now());
        }, "Should throw IllegalArgumentException for null start date");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("BTC-USD", Duration.ofDays(1), Instant.now().minusSeconds(86400), null);
        }, "Should throw IllegalArgumentException for null end date");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("BTC-USD", Duration.ofDays(1), Instant.now(), Instant.now().minusSeconds(86400));
        }, "Should throw IllegalArgumentException when start is after end");
    }

    @Test
    public void testLoadSeriesWithStringSource() {
        // 测试 loadSeries（字符串来源）方法
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource();

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries((String) null);
        }, "Should throw IllegalArgumentException for null source");

        assertThrows(IllegalArgumentException.class, () -> {
            dataSource.loadSeries("   ");
        }, "Should throw IllegalArgumentException for empty source");

        // 使用不存在的缓存文件进行测试
        BarSeries series = dataSource.loadSeries("nonexistent-file.json");
        assertNull(series, "Should return null for non-existent file");
    }

    @Test
    public void testConstructorWithCustomCacheDirectory() throws IOException {
        String customCacheDir = "temp/custom";
        Path customCachePath = Paths.get(customCacheDir);
        try {
            CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(customCacheDir);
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
        String customCacheDir = "temp/custom-wrapper";
        Path customCachePath = Paths.get(customCacheDir);
        try {
            CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient,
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
        String customCacheDir = "temp/custom-http";
        Path customCachePath = Paths.get(customCacheDir);
        try {
            CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(httpClient,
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
            new CoinbaseHttpBarSeriesDataSource((String) null);
        }, "Constructor should throw IllegalArgumentException for null cache directory");
    }

    @Test
    public void testConstructorWithEmptyCacheDirectory() {
        assertThrows(IllegalArgumentException.class, () -> {
            new CoinbaseHttpBarSeriesDataSource("");
        }, "Constructor should throw IllegalArgumentException for empty cache directory");

        assertThrows(IllegalArgumentException.class, () -> {
            new CoinbaseHttpBarSeriesDataSource("   ");
        }, "Constructor should throw IllegalArgumentException for whitespace-only cache directory");
    }

    @Test
    public void testGetResponseCacheDirWithDefaultDirectory() {
        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource();
        assertEquals(AbstractHttpBarSeriesDataSource.DEFAULT_RESPONSE_CACHE_DIR, dataSource.getResponseCacheDir(),
                "Default cache directory should be used when not specified");
    }

    @Test
    public void testGetResponseCacheDirWithCustomDirectory() throws IOException {
        String customCacheDir = "temp/my-custom-cache";
        Path customCachePath = Paths.get(customCacheDir);
        try {
            CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(customCacheDir);
            assertEquals(customCacheDir, dataSource.getResponseCacheDir(), "Custom cache directory should be returned");
        } finally {
            // 清理：如果已创建目录，请删除该目录。
            deleteDirectory(customCachePath);
        }
    }

    @Test
    public void testCacheFilesCreatedInCustomDirectory() throws IOException, InterruptedException {
        // 为此测试使用唯一的自定义缓存目录。
        String customCacheDir = "temp/custom-dir-test";
        Path customCachePath = Paths.get(customCacheDir);

        // 清理任何现有的缓存文件
        if (Files.exists(customCachePath)) {
            Files.list(customCachePath)
                    .filter(path -> path.getFileName().toString().startsWith(getCachePrefix() + "BTC%2DUSD-PT24H-"))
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

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, customCacheDir);

        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 第一个请求——应在自定义目录中创建缓存文件
        BarSeries series1 = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);
        assertNotNull(series1, "First request should return data");

        // 验证缓存文件已创建在自定义目录中
        assertTrue(Files.exists(customCachePath), "Custom cache directory should exist");
        boolean cacheFileExists = Files.list(customCachePath)
                .anyMatch(path -> path.getFileName().toString().startsWith(getCachePrefix() + "BTC%2DUSD-PT24H-"));
        assertTrue(cacheFileExists, "Cache file should be created in custom directory");

        // 第二个请求——应使用缓存（仅验证一次 API 调用）
        BarSeries series2 = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);
        assertNotNull(series2, "Second request should return cached data");
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

        // 清理：删除所有文件，然后删除目录
        deleteDirectory(customCachePath);
    }

    @Test
    public void testCacheDirectoryTrimming() throws IOException {
        // 测试缓存目录路径是否正确修剪
        String customCacheDirWithWhitespace = "  temp/trimmed  ";
        String trimmedDir = "temp/trimmed";
        Path trimmedDirPath = Paths.get(trimmedDir);
        try {
            CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(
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
        String customCacheDir = "temp/delete-all-test";
        Path customCachePath = Paths.get(customCacheDir);

        // 清理任何现有的缓存文件
        if (Files.exists(customCachePath)) {
            Files.list(customCachePath)
                    .filter(path -> path.getFileName().toString().startsWith(getCachePrefix() + "BTC%2DUSD-PT24H-"))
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

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, customCacheDir);

        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 创建缓存文件
        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);
        assertNotNull(series, "Should return data");

        // 验证缓存文件已创建。
        assertTrue(Files.exists(customCachePath), "Custom cache directory should exist");
        long fileCountBefore = Files.list(customCachePath)
                .filter(path -> path.getFileName().toString().startsWith(getCachePrefix() + "BTC%2DUSD-PT24H-"))
                .count();
        assertTrue(fileCountBefore > 0, "Cache file should exist");

        // 删除所有缓存文件
        int deletedCount = dataSource.deleteAllCacheFiles();
        assertTrue(deletedCount > 0, "Should have deleted at least one file");

        // 验证缓存文件已删除
        long fileCountAfter = Files.list(customCachePath)
                .filter(path -> path.getFileName().toString().startsWith(getCachePrefix() + "BTC%2DUSD-PT24H-"))
                .count();
        assertEquals(0, fileCountAfter, "All cache files should be deleted");

        // 清理：删除目录
        deleteDirectory(customCachePath);
    }

    @Test
    public void testDeleteCacheFilesOlderThan() throws IOException, InterruptedException {
        // 为此测试使用唯一的自定义缓存目录。
        String customCacheDir = "temp/delete-old-test";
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

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, customCacheDir);

        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 创建缓存文件
        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);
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
        String customCacheDir = "temp/delete-stale-test";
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

        CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient, customCacheDir);

        Instant start = Instant.parse("2021-01-01T00:00:00Z");
        Instant end = Instant.parse("2021-01-03T00:00:00Z");

        // 创建缓存文件
        BarSeries series = dataSource.loadSeriesInstance("BTC-USD",
                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end);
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
        String cacheDir = "temp/non-existent-cache-dir";
        Path cacheDirPath = Paths.get(cacheDir);
        try {
            CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(cacheDir);
            int deletedCount = dataSource.deleteAllCacheFiles();
            assertEquals(0, deletedCount, "Should return 0 for non-existent directory");
        } finally {
            // 清理：如果由构造方法创建了目录，请删除该目录
            deleteDirectory(cacheDirPath);
        }
    }

    @Test
    public void testDistinctNotesNeverShareCacheFile() throws IOException, InterruptedException {
        String customCacheDir = "temp/coinbase-distinct-notes-test";
        Path customCachePath = Paths.get(customCacheDir).toAbsolutePath();
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        // 一个字符替换的清理工具会将其中几个文件合并到一个文件中。
        // 名称（例如“run/a”和“run a”）；大小写形式在不区分大小写的文件系统中也会共享同一个文件
        List<String> notes = List.of("run_a", "run/a", "run a", "run.a", "run%2Fa", "Run_a", "../run_a");
        try {
            CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient,
                    customCacheDir);
            Instant start = Instant.parse("2021-01-01T00:00:00Z");
            Instant end = Instant.parse("2021-01-03T00:00:00Z");

            for (String note : notes) {
                assertNotNull(
                        dataSource.loadSeriesInstance("BTC-USD",
                                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end, note),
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
                        dataSource.loadSeriesInstance("BTC-USD",
                                CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end, note),
                        "Series should load from cache for notes '" + note + "'");
            }
            verify(mockClient, times(notes.size())).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        } finally {
            deleteDirectory(customCachePath);
        }
    }

    @Test
    public void testLongNotesAreCachedWithoutFilenameOverflow() throws Exception {
        Path customCachePath = Files.createTempDirectory("coinbase-long-cache-notes-");
        HttpClientWrapper mockClient = mock(HttpClientWrapper.class);
        HttpResponseWrapper<String> mockResponse = mock(HttpResponseWrapper.class);
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(VALID_JSON_RESPONSE);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);
        List<String> notes = List.of("A".repeat(69), "\u00e4".repeat(100), "a".repeat(4096));
        try {
            CoinbaseHttpBarSeriesDataSource dataSource = new CoinbaseHttpBarSeriesDataSource(mockClient,
                    customCachePath.toString());
            Instant start = Instant.parse("2021-01-01T00:00:00Z");
            Instant end = Instant.parse("2021-01-03T00:00:00Z");
            for (int pass = 0; pass < 2; pass++) {
                for (String note : notes) {
                    assertNotNull(dataSource.loadSeriesInstance("BTC-USD",
                            CoinbaseHttpBarSeriesDataSource.CoinbaseInterval.ONE_DAY, start, end, note));
                }
            }
            verify(mockClient, times(notes.size())).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
            try (Stream<Path> files = Files.list(customCachePath)) {
                List<Path> cacheFiles = files.toList();
                assertEquals(notes.size(), cacheFiles.size());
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
}
