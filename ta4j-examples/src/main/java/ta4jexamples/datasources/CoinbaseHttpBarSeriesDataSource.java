/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import ta4jexamples.datasources.http.AbstractHttpBarSeriesDataSource;
import ta4jexamples.datasources.http.DefaultHttpClientWrapper;
import ta4jexamples.datasources.http.HttpClientWrapper;
import ta4jexamples.datasources.http.HttpResponseWrapper;
import ta4jexamples.datasources.json.AdaptiveBarSeriesTypeAdapter;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * 从 Coinbase 高级交易 API 加载 OHLCV 数据。
 * <p>
 * 这个加载器可以从 Coinbase 的公共市场数据 API 中获取历史价格数据，而无需进行身份验证。它支持所有 Coinbase
 * 交易对（例如，BTC-USD、ETH-USD）。
 * <p>
 * <strong>示例用法：</strong>
 *
 * <pre>
 * // 按天加载 1 年的比特币日线数据
 * BarSeries series = CoinbaseHttpBarSeriesDataSource.loadSeries("BTC-USD", 365);
 *
 * // 加载了 500 个以太坊的每小时数据条，以条数来计算。
 * BarSeries ethSeries = CoinbaseHttpBarSeriesDataSource.loadSeries("ETH-USD", CoinbaseInterval.ONE_HOUR, 500);
 *
 * // 加载特定日期范围内的数据
 * Instant start = Instant.parse("2023-01-01T00:00:00Z");
 * Instant end = Instant.parse("2023-12-31T23:59:59Z");
 * BarSeries btcSeries = CoinbaseHttpBarSeriesDataSource.loadSeries("BTC-USD", CoinbaseInterval.ONE_DAY, start, end);
 * </pre>
 * <p>
 * <strong>响应缓存：</strong> 为了实现响应缓存，以加快后续请求的速度，请使用带有
 * {@code enableResponseCaching} 的构造方法。
 *
 * <pre>
 * CoinbaseHttpBarSeriesDataSource loader = new CoinbaseHttpBarSeriesDataSource(true);
 * BarSeries series = loader.loadSeriesInstance("BTC-USD", CoinbaseInterval.ONE_DAY, start, end);
 * </pre>
 * <p>
 * 要使用自定义缓存目录，请使用带有 {@code responseCacheDir} 的构造方法。
 *
 * <pre>
 * CoinbaseHttpBarSeriesDataSource loader = new CoinbaseHttpBarSeriesDataSource("/path/to/cache");
 * BarSeries series = loader.loadSeriesInstance("BTC-USD", CoinbaseInterval.ONE_DAY, start, end);
 * </pre>
 * <p>
 * 当缓存功能启用时，响应结果会被保存到缓存目录中（默认： {@code temp/responses})
 * 并在缓存有效期内重复使用（基于时间间隔）。例如，当日数据缓存为当日，15 分钟数据缓存为 15 分钟，等等。历史数据（过去结束日期）则无限期缓存。
 * <p>
 * <strong>单元测试：</strong> 对于使用模拟 HttpClient 进行单元测试的情况，请使用构造方法：
 *
 * <pre>
 * HttpClientWrapper mockHttpClient = mock(HttpClientWrapper.class);
 * CoinbaseHttpBarSeriesDataSource loader = new CoinbaseHttpBarSeriesDataSource(mockHttpClient);
 * // 使用加载器实例方法或将其注入到代码中
 * </pre>
 * <p>
 * <strong>API 限制：</strong> Coinbase API 每个请求的最大记录数为 350 条。此实现将大请求自动分割成多个 API
 * 调用，并合并结果。
 * <p>
 * <strong>注意：</strong> 此接口使用 Coinbase
 * 的公开市场数据端点，无需认证即可使用。若需要更高速率的限制，建议使用经过认证的端点进行生产环境使用。
 *
 * @since 0.20
 */
public class CoinbaseHttpBarSeriesDataSource extends AbstractHttpBarSeriesDataSource {

    public static final String COINBASE_API_URL = "https://api.coinbase.com/api/v3/brokerage/market/products/";
    public static final int MAX_CANDLES_PER_REQUEST = 350;

    private static final Logger LOG = LogManager.getLogger(CoinbaseHttpBarSeriesDataSource.class);

    @Override
    public String getSourceName() {
        return "Coinbase";
    }

    private static final HttpClientWrapper DEFAULT_HTTP_CLIENT = new DefaultHttpClientWrapper();
    private static final CoinbaseHttpBarSeriesDataSource DEFAULT_INSTANCE = new CoinbaseHttpBarSeriesDataSource(
            DEFAULT_HTTP_CLIENT);

    /**
     * 会创建一个新的 CoinbaseHttpBarSeriesDataSource，并附带一个默认的 HttpClient。为了单元测试，请使用
     * {@link #CoinbaseHttpBarSeriesDataSource(HttpClientWrapper)} 来注入一个模拟的
     * HttpClientWrapper。
     */
    public CoinbaseHttpBarSeriesDataSource() {
        super(DEFAULT_HTTP_CLIENT, false);
    }

    /**
     * 创建一个新的 CoinbaseHttpBarSeriesDataSource，默认使用 HttpClient，并启用缓存选项。
     *
     * @param enableResponseCaching 如果为 true，响应将被缓存到磁盘上，以便后续请求能够更快完成
     */
    public CoinbaseHttpBarSeriesDataSource(boolean enableResponseCaching) {
        super(DEFAULT_HTTP_CLIENT, enableResponseCaching);
    }

    /**
     * 创建一个新的 CoinbaseHttpBarSeriesDataSource，使用默认的 HttpClient
     * 和自定义的缓存目录。当指定了缓存目录时，响应缓存会自动启用。
     *
     * @param responseCacheDir 缓存响应所需的目录路径（可以是相对路径或绝对路径）。
     */
    public CoinbaseHttpBarSeriesDataSource(String responseCacheDir) {
        super(DEFAULT_HTTP_CLIENT, responseCacheDir);
    }

    /**
     * 创建一个新的 CoinbaseHttpBarSeriesDataSource 对象，使用指定的
     * HttpClientWrapper。这个构造方法允许通过模拟的 HttpClientWrapper 对象进行依赖注入，以便于单元测试。
     *
     * @param httpClient HttpClientWrapper 用于 API 请求（可用于测试，可以是模拟的）
     */
    public CoinbaseHttpBarSeriesDataSource(HttpClientWrapper httpClient) {
        super(httpClient, false);
    }

    /**
     * 创建一个新的 CoinbaseHttpBarSeriesDataSource，使用指定的 HttpClientWrapper
     * 和缓存选项。这个构造方法允许通过 mock HttpClientWrapper 进行依赖注入，以便于单元测试，并启用响应缓存功能。
     *
     * @param httpClient            HttpClientWrapper 用于 API 请求（可用于测试，可以是模拟的）
     * @param enableResponseCaching 如果为 true，响应将被缓存到磁盘上，以便后续请求能够更快完成
     */
    public CoinbaseHttpBarSeriesDataSource(HttpClientWrapper httpClient, boolean enableResponseCaching) {
        super(httpClient, enableResponseCaching);
    }

    /**
     * 使用指定的 HttpClient 创建一个新的 CoinbaseHttpBarSeriesDataSource。 这是一个便捷构造方法，它将
     * HttpClient 封装在 DefaultHttpClientWrapper 中。
     *
     * @param httpClient 用于 API 请求的 HttpClient
     */
    public CoinbaseHttpBarSeriesDataSource(HttpClient httpClient) {
        super(httpClient, false);
    }

    /**
     * 创建一个新的 CoinbaseHttpBarSeriesDataSource，使用指定的 HttpClient 和缓存选项。
     *
     * @param httpClient            用于 API 请求的 HttpClient
     * @param enableResponseCaching 如果为 true，响应将被缓存到磁盘上，以便后续请求能够更快完成
     */
    public CoinbaseHttpBarSeriesDataSource(HttpClient httpClient, boolean enableResponseCaching) {
        super(httpClient, enableResponseCaching);
    }

    /**
     * 创建一个新的 CoinbaseHttpBarSeriesDataSource，使用指定的 HttpClientWrapper
     * 和自定义缓存目录。当指定了缓存目录时，响应缓存会自动启用。
     *
     * @param httpClient       HttpClientWrapper 用于 API 请求（可用于测试，可以是模拟的）
     * @param responseCacheDir 缓存响应所需的目录路径（可以是相对路径或绝对路径）。
     */
    public CoinbaseHttpBarSeriesDataSource(HttpClientWrapper httpClient, String responseCacheDir) {
        super(httpClient, responseCacheDir);
    }

    /**
     * 创建一个新的 CoinbaseHttpBarSeriesDataSource，使用指定的 HttpClient
     * 和自定义缓存目录。当指定了缓存目录时，响应缓存会自动启用。
     *
     * @param httpClient       用于 API 请求的 HttpClient
     * @param responseCacheDir 缓存响应所需的目录路径（可以是相对路径或绝对路径）。
     */
    public CoinbaseHttpBarSeriesDataSource(HttpClient httpClient, String responseCacheDir) {
        super(httpClient, responseCacheDir);
    }

    /**
     * 为指定日期范围内的某个产品 ID 加载历史 OHLCV 数据。这是所有其他便捷方法所依赖的基础方法。
     * <p>
     * <strong>自动分页：</strong> 如果请求的时间范围超过 350 根 K 线图（Coinbase
     * 每次请求的最大限制），此方法会自动将请求分割成多个较小的部分，依次获取这些部分的数据，并将结果合并为单个 BarSeries。这样可以在尊重 API
     * 限制的同时，确保对大时间范围的数据检索具有可靠性。
     *
     * @param productId     产品 ID（例如，“BTC-USD”、“ETH-USD”）
     * @param interval      该 K 线间隔必须属于支持的 Coinbase 间隔之一
     * @param startDateTime 数据范围的起始日期/时间（包含范围）
     * @param endDateTime   数据范围的结束日期/时间（包含在内）
     * @return 一个包含历史数据的 BarSeries，如果请求失败，则为空
     */
    public static BarSeries loadSeries(String productId, CoinbaseInterval interval, Instant startDateTime,
            Instant endDateTime) {
        return DEFAULT_INSTANCE.loadSeriesInstance(productId, interval, startDateTime, endDateTime);
    }

    /**
     * 为给定的产品 ID 加载历史 OHLCV 数据，数据中包含指定数量的 K 线。结束日期/时间设置为当前时间，开始日期/时间根据 K
     * 线的数量和间隔进行计算。
     * <p>
     * <strong>注意：</strong> 如果计算出的日期范围超过 350 根 K 线，此方法会自动将请求分割成多个 API
     * 调用，并合并结果。这样可以确保对于大量 K 线数据时仍能获取可靠的数据。
     *
     * @param productId 产品 ID（例如，“BTC-USD”、“ETH-USD”）
     * @param interval  该 K 线间隔必须属于支持的 Coinbase 间隔之一
     * @param barCount  需要获取的 K 线数量
     * @return 一个包含历史数据的 BarSeries，如果请求失败，则为空
     */
    public static BarSeries loadSeries(String productId, CoinbaseInterval interval, int barCount) {
        if (barCount <= 0) {
            LOG.error("Bar count must be greater than 0");
            return null;
        }

        Instant endDateTime = Instant.now();
        Duration totalDuration = interval.getDuration().multipliedBy(barCount);
        Instant startDateTime = endDateTime.minus(totalDuration);

        return loadSeries(productId, interval, startDateTime, endDateTime);
    }

    /**
     * 为给定的产品 ID 加载历史 OHLCV 数据，以每日 K 线形式展示。 使用天数来计算日期范围的便捷方法。
     *
     * @param productId 产品 ID（例如，“BTC-USD”、“ETH-USD”）
     * @param days      需要获取的历史数据天数
     * @return 一个包含历史数据的 BarSeries，如果请求失败，则为空
     */
    public static BarSeries loadSeries(String productId, int days) {
        return loadSeries(productId, CoinbaseInterval.ONE_DAY, days);
    }

    /**
     * 加载给定产品 ID 的历史 OHLCV 数据，并指定时间间隔。 使用天数来计算日期范围的便捷方法。
     *
     * @param productId 产品 ID（例如，“BTC-USD”、“ETH-USD”）
     * @param days      需要获取的历史数据天数
     * @param interval  该 K 线间隔必须属于支持的 Coinbase 间隔之一
     * @return 一个包含历史数据的 BarSeries，如果请求失败，则为空
     */
    public static BarSeries loadSeries(String productId, int days, CoinbaseInterval interval) {
        if (days <= 0) {
            LOG.error("Days must be greater than 0");
            return null;
        }

        Instant endDateTime = Instant.now();
        Instant startDateTime = endDateTime.minusSeconds(days * 86400L);

        return loadSeries(productId, interval, startDateTime, endDateTime);
    }

    /**
     * 将 Coinbase API 的 JSON 响应解析为 BarSeries，使用 AdaptiveBarSeriesTypeAdapter。
     * <p>
     * 该方法重用了现有的支持 Coinbase 格式且能够处理空值的 AdaptiveBarSeriesTypeAdapter。适配器正确地将 Coinbase
     * 的“start”字段解释为 K 线期的开始时间，并将结束时间计算为开始时间加上间隔。直接从 API 请求中获得的已知间隔也被直接使用。
     *
     * @param jsonResponse 来自 Coinbase API 的 JSON 响应字符串
     * @param productId    产品 ID（用作系列名称）
     * @param barInterval  从 API 请求中获得的已知 K 线间隔。
     * @return 一个包含解析后的数据的 a BarSeries，如果解析失败则为空
     */
    private static BarSeries parseCoinbaseResponse(String jsonResponse, String productId, Duration barInterval) {
        try {
            JsonObject root = JsonParser.parseString(jsonResponse).getAsJsonObject();

            // 使用 AdaptiveBarSeriesTypeAdapter 的静态辅助方法，该方法能够正确处理 Coinbase
            // 格式的数据（将“start”视为开始时间，将“end”计算为开始时间加上间隔时间），并利用 API 请求中已知的间隔时间。
            BarSeries series = AdaptiveBarSeriesTypeAdapter.parseCoinbaseFormat(root, productId, barInterval);

            if (series == null || series.isEmpty()) {
                LOG.error("No candles found in Coinbase response for product: {}", productId);
                return null;
            }

            LOG.debug("Successfully loaded {} bars for product {}", series.getBarCount(), productId);
            return series;

        } catch (Exception e) {
            LOG.error("Error parsing Coinbase response for product {}: {}", productId, e.getMessage(), e);
            return null;
        }
    }

    /**
     * 将多个 BarSeries 合并为单个 BarSeries，去除重复项并按时间顺序排序。使用以时间戳为键的 TreeMap 来处理自动去重和排序。
     *
     * @param chunks      合并的 BarSeries 列表
     * @param productId   产品 ID（用于合并的序列名称）。
     * @param barInterval K 线间隔
     * @return 合并的 BarSeries
     */
    private static BarSeries mergeBarSeries(List<BarSeries> chunks, String productId, Duration barInterval) {
        // 使用 TreeMap 按时间戳自动排序并消除重复项。
        TreeMap<Instant, BarData> barMap = new TreeMap<>();

        // 收集所有块中的所有 K 线
        for (BarSeries chunk : chunks) {
            for (int i = 0; i < chunk.getBarCount(); i++) {
                var bar = chunk.getBar(i);
                Instant endTime = bar.getEndTime();

                // 如果我们在这个时间戳上已经有一根 K 线，就保留第一根 K 线。
                barMap.putIfAbsent(endTime, new BarData(bar));
            }
        }

        // 构建合并后的序列
        BarSeries merged = new BaseBarSeriesBuilder().withName(productId).build();

        for (BarData barData : barMap.values()) {
            merged.barBuilder()
                    .timePeriod(barInterval)
                    .endTime(barData.endTime)
                    .openPrice(barData.open)
                    .highPrice(barData.high)
                    .lowPrice(barData.low)
                    .closePrice(barData.close)
                    .volume(barData.volume)
                    .amount(0)
                    .add();
        }

        LOG.debug("Merged {} chunks into {} unique bars for product {}", chunks.size(), merged.getBarCount(),
                productId);
        return merged;
    }

    /**
     * 一个实例方法，用于加载给定产品 ID 的历史 OHLCV 数据，数据包含指定数量的 K 线。结束日期/时间设置为当前时间，而开始日期/时间则根据 K
     * 线的数量和时间间隔进行计算。
     *
     * @param productId 产品 ID（例如，“BTC-USD”、“ETH-USD”）
     * @param interval  该 K 线间隔必须属于支持的 Coinbase 间隔之一
     * @param barCount  需要获取的 K 线数量
     * @return 一个包含历史数据的 BarSeries，如果请求失败，则为空
     */
    public BarSeries loadSeriesInstance(String productId, CoinbaseInterval interval, int barCount) {
        return loadSeriesInstance(productId, interval, barCount, null);
    }

    /**
     * 一个实例方法，用于加载给定产品 ID 的历史 OHLCV 数据，数据包含指定数量的 K
     * 线，并允许为缓存文件命名添加可选的注释。结束日期/时间设置为当前时间，而开始日期/时间则根据 K 线的数量以及时间间隔进行计算。
     *
     * @param productId 产品 ID（例如，“BTC-USD”、“ETH-USD”）
     * @param interval  该 K 线间隔必须属于支持的 Coinbase 间隔之一
     * @param barCount  需要获取的 K 线数量
     * @param notes     在缓存文件名中包含的可选注释（为唯一性，例如测试标识符）
     * @return 一个包含历史数据的 BarSeries，如果请求失败，则为空
     */
    public BarSeries loadSeriesInstance(String productId, CoinbaseInterval interval, int barCount, String notes) {
        if (barCount <= 0) {
            LOG.error("Bar count must be greater than 0");
            return null;
        }

        Instant endDateTime = Instant.now();
        Duration totalDuration = interval.getDuration().multipliedBy(barCount);
        Instant startDateTime = endDateTime.minus(totalDuration);

        return loadSeriesInstance(productId, interval, startDateTime, endDateTime, notes);
    }

    @Override
    public BarSeries loadSeries(String productId, Duration interval, Instant start, Instant end) {
        if (productId == null || productId.trim().isEmpty()) {
            throw new IllegalArgumentException("Product ID cannot be null or empty");
        }
        if (interval == null || interval.isNegative() || interval.isZero()) {
            throw new IllegalArgumentException("Interval must be positive");
        }
        if (start == null || end == null) {
            throw new IllegalArgumentException("Start and end dates cannot be null");
        }
        if (start.isAfter(end)) {
            throw new IllegalArgumentException("Start date must be before or equal to end date");
        }

        // 将持续时间映射到 CoinbaseInterval
        CoinbaseInterval cbInterval = mapDurationToInterval(interval);
        if (cbInterval == null) {
            LOG.warn("Unsupported interval duration: {}. Falling back to ONE_DAY", interval);
            cbInterval = CoinbaseInterval.ONE_DAY;
        }

        return loadSeriesInstance(productId, cbInterval, start, end);
    }

    @Override
    public BarSeries loadSeries(String source) {
        if (source == null || source.trim().isEmpty()) {
            throw new IllegalArgumentException("Source cannot be null or empty");
        }

        // 检查是否为缓存文件路径
        String sourcePrefix = getSourceName().isEmpty() ? "" : getSourceName() + "-";
        if (source.startsWith(responseCacheDir) || (!sourcePrefix.isEmpty() && source.contains(sourcePrefix))) {
            Path cacheFile = Paths.get(source);
            if (Files.exists(cacheFile)) {
                String cachedResponse = readFromCache(cacheFile);
                if (cachedResponse != null) {
                    // 尝试从文件名中提取产品 ID
                    Path fileNamePath = cacheFile.getFileName();
                    if (fileNamePath == null) {
                        return null;
                    }
                    String filename = fileNamePath.toString();
                    // 格式：{sourceName}-PRODUCTID-INTERVAL-START-END[_NOTES].json
                    // 移除扩展
                    String baseName = filename.replace(".json", "");
                    String[] parts = baseName.split("-");
                    if (parts.length >= 5) {
                        String productId = decodeTickerFromCacheFilename(parts[1]);
                        // 尝试从文件名中确定时间间隔
                        CoinbaseInterval interval = parseIntervalFromCacheToken(parts[2]);

                        return parseCoinbaseResponse(cachedResponse, productId, interval.getDuration());
                    }
                }
            }
        }

        // 如果不是缓存文件，则返回 null（可以扩展以解析其他格式）
        return null;
    }

    /**
     * 将期限映射到最接近的匹配 CoinbaseInterval。
     *
     * @param duration 映射的持续时间
     * @return 匹配的 CoinbaseInterval，或如果未找到匹配项则设为 null
     */
    private CoinbaseInterval mapDurationToInterval(Duration duration) {
        long seconds = duration.getSeconds();
        for (CoinbaseInterval interval : CoinbaseInterval.values()) {
            if (interval.getDuration().getSeconds() == seconds) {
                return interval;
            }
        }
        return null;
    }

    /**
     * 从其 API 值字符串中解析 CoinbaseInterval。
     *
     * @param apiValue API 值（例如，“ONE_MINUTE”、“ONE_DAY”）
     * @return 匹配的 CoinbaseInterval
     * @throws IllegalArgumentException 如果未找到匹配的区间
     */
    private CoinbaseInterval parseIntervalFromApiValue(String apiValue) {
        for (CoinbaseInterval interval : CoinbaseInterval.values()) {
            if (interval.getApiValue().equals(apiValue)) {
                return interval;
            }
        }
        throw new IllegalArgumentException("Unknown interval API value: " + apiValue);
    }

    /**
     * 将缓存文件名的间隔标记解析为 {@link CoinbaseInterval}。
     * <p>
     * {@link #getCacheFilePath(String, Instant, Instant, Duration, String)} 所写的标记是
     * ISO-8601 格式的 {@link Duration} 字符串（例如 {@code PT1H}）；API 值（例如 {@code ONE_HOUR})
     * 被作为旧式或手工编写的文件名的替代方案。无法解析的标记将回退到 {@link CoinbaseInterval#ONE_DAY}。
     *
     * @param token 从缓存文件名中获取间隔标记
     * @return 匹配间隔，或者当标记无法解析或映射时称为 {@link CoinbaseInterval#ONE_DAY}
     */
    private CoinbaseInterval parseIntervalFromCacheToken(String token) {
        try {
            CoinbaseInterval interval = mapDurationToInterval(Duration.parse(token));
            if (interval != null) {
                return interval;
            }
        } catch (DateTimeParseException e) {
            LOG.debug("Could not parse duration from cache filename interval '{}': {}", token, e.getMessage());
        }
        try {
            return parseIntervalFromApiValue(token);
        } catch (IllegalArgumentException e) {
            LOG.debug("Could not parse interval '{}' from cache filename, using default: {}", token, e.getMessage());
        }
        return CoinbaseInterval.ONE_DAY;
    }

    void pauseBetweenPaginatedRequests() throws InterruptedException {
        Thread.sleep(100);
    }

    /**
     * 执行实际加载逻辑的实例方法。该方法使用实例的 HttpClient（可用于测试时注入）。
     */
    public BarSeries loadSeriesInstance(String productId, CoinbaseInterval interval, Instant startDateTime,
            Instant endDateTime) {
        return loadSeriesInstance(productId, interval, startDateTime, endDateTime, null);
    }

    /**
     * 实现实际加载逻辑的类方法，附带可选的注释。 此方法使用了实例的 HttpClient（可以注入用于测试）。
     *
     * @param productId     产品 ID
     * @param interval      间隔时间
     * @param startDateTime 开始日期/时间
     * @param endDateTime   结束日期/时间
     * @param notes         需要包含在缓存文件名中的可选注释（为了唯一性）
     * @return 如果请求失败，则为 BarSeries 或空值
     */
    public BarSeries loadSeriesInstance(String productId, CoinbaseInterval interval, Instant startDateTime,
            Instant endDateTime, String notes) {
        if (productId == null || productId.trim().isEmpty()) {
            LOG.error("Product ID cannot be null or empty");
            return null;
        }

        if (startDateTime == null || endDateTime == null) {
            LOG.error("Start and end date/time cannot be null");
            return null;
        }

        if (startDateTime.isAfter(endDateTime)) {
            LOG.error("Start date/time must be before or equal to end date/time");
            return null;
        }

        // 如果需要分页，请进行计算（每个请求最多可请求 350 根 K 线图记录）。
        Duration requestedRange = Duration.between(startDateTime, endDateTime);
        long requestedBars = requestedRange.dividedBy(interval.getDuration());

        if (requestedBars > MAX_CANDLES_PER_REQUEST) {
            LOG.debug(
                    "Requested date range would result in {} bars (max {}). "
                            + "Splitting into multiple requests and combining results.",
                    requestedBars, MAX_CANDLES_PER_REQUEST);
            return loadSeriesPaginated(productId, interval, startDateTime, endDateTime, notes);
        }

        // 单个请求适用于较小的范围
        return loadSeriesSingleRequest(productId, interval, startDateTime, endDateTime, notes);
    }

    /**
     * 为特定请求生成缓存文件路径
     *
     * @param productId     产品 ID
     * @param interval      间隔时间
     * @param startDateTime 开始日期/时间（将被截断）
     * @param endDateTime   结束日期/时间（将被截断）
     * @param notes         附加到文件名的可选注释部分（可以为空或空）
     * @return 缓存文件路径
     */
    private Path getCacheFilePath(String productId, CoinbaseInterval interval, Instant startDateTime,
            Instant endDateTime, String notes) {
        return getCacheFilePath(productId, startDateTime, endDateTime, interval.getDuration(), notes);
    }

    /**
     * 为给定的请求生成缓存文件路径（不包括注释）。
     *
     * @param productId     产品 ID
     * @param interval      间隔时间
     * @param startDateTime 开始日期/时间（将被截断）
     * @param endDateTime   结束日期/时间（将被截断）
     * @return 缓存文件路径
     */
    private Path getCacheFilePath(String productId, CoinbaseInterval interval, Instant startDateTime,
            Instant endDateTime) {
        return getCacheFilePath(productId, interval, startDateTime, endDateTime, null);
    }

    /**
     * 针对指定的日期范围发起单个 API 请求，并附带可选的注释。 这用于不超过 350 根 K 线图的请求。如果启用了缓存，在发起 API
     * 请求之前会先检查缓存。
     *
     * @param productId     产品 ID
     * @param interval      间隔时间
     * @param startDateTime 开始日期/时间
     * @param endDateTime   结束日期/时间
     * @param notes         需要包含在缓存文件名中的可选注释（为了唯一性）
     * @return 如果请求失败，则为 BarSeries 或空值
     */
    private BarSeries loadSeriesSingleRequest(String productId, CoinbaseInterval interval, Instant startDateTime,
            Instant endDateTime, String notes) {
        // 如果启用了缓存，请先检查缓存状态。
        if (enableResponseCaching) {
            // 首先尝试精确匹配（无论是否有注释）
            Path cacheFile = getCacheFilePath(productId, interval, startDateTime, endDateTime, notes);
            if (isCacheValid(cacheFile, interval.getDuration(), endDateTime)) {
                String cachedResponse = readFromCache(cacheFile);
                if (cachedResponse != null) {
                    LOG.debug("Using cached response for {} ({} to {})", productId, startDateTime, endDateTime);
                    return parseCoinbaseResponse(cachedResponse, productId, interval.getDuration());
                }
            }
            // 也请尝试无注释版本（用于向后兼容）
            if (notes != null && !notes.trim().isEmpty()) {
                Path cacheFileNoNotes = getCacheFilePath(productId, interval, startDateTime, endDateTime);
                if (isCacheValid(cacheFileNoNotes, interval.getDuration(), endDateTime)) {
                    String cachedResponse = readFromCache(cacheFileNoNotes);
                    if (cachedResponse != null) {
                        LOG.debug("Using cached response for {} ({} to {})", productId, startDateTime, endDateTime);
                        return parseCoinbaseResponse(cachedResponse, productId, interval.getDuration());
                    }
                }
            }
        }

        try {
            String encodedProductId = URLEncoder.encode(productId.trim(), StandardCharsets.UTF_8);
            long startTimestamp = startDateTime.getEpochSecond();
            long endTimestamp = endDateTime.getEpochSecond();

            String url = String.format("%s%s/candles?start=%d&end=%d&granularity=%s&limit=%d", COINBASE_API_URL,
                    encodedProductId, startTimestamp, endTimestamp, interval.getApiValue(), MAX_CANDLES_PER_REQUEST);

            LOG.trace("Fetching data from Coinbase: {}", url);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Accept", "application/json")
                    .timeout(Duration.ofSeconds(30))
                    .GET()
                    .build();

            HttpResponseWrapper<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                LOG.error("Coinbase API returned status code: {}", response.statusCode());
                return null;
            }

            String responseBody = response.body();
            LOG.trace("Response body: {}", responseBody);

            // 如果启用了缓存，则缓存响应结果
            if (enableResponseCaching) {
                Path cacheFile = getCacheFilePath(productId, interval, startDateTime, endDateTime, notes);
                writeToCache(cacheFile, responseBody);
            }

            return parseCoinbaseResponse(responseBody, productId, interval.getDuration());

        } catch (IOException | InterruptedException e) {
            LOG.error("Error fetching data from Coinbase for product {}: {}", productId, e.getMessage(), e);
            return null;
        }
    }

    /**
     * 通过将大日期范围分割成多个较小的请求（分页），来加载数据。每个数据块都遵循 350 根 K 线图的限制，并且结果按时间顺序合并。
     *
     * @param productId     产品 ID
     * @param interval      K 线间隔
     * @param startDateTime 开始日期/时间
     * @param endDateTime   结束日期/时间
     * @param notes         需要包含在缓存文件名中的可选注释（为了唯一性）
     * @return 一个包含所有合并数据的 BarSeries，如果所有请求都失败，则为空
     */
    private BarSeries loadSeriesPaginated(String productId, CoinbaseInterval interval, Instant startDateTime,
            Instant endDateTime, String notes) {
        List<BarSeries> chunks = new ArrayList<>();
        Instant currentStart = startDateTime;
        int requestCount = 0;

        // 计算数据块大小（相当于 350 根 K 线的时间长度）
        Duration chunkSize = interval.getDuration().multipliedBy(MAX_CANDLES_PER_REQUEST);

        // 计算所需的块数量
        Duration totalRange = Duration.between(startDateTime, endDateTime);
        int estimatedChunks = (int) Math.ceil((double) totalRange.toSeconds() / chunkSize.toSeconds());
        LOG.trace("Splitting request into approximately {} chunks", estimatedChunks);

        while (currentStart.isBefore(endDateTime)) {
            // 计算区块结束时间（不要超过要求的结束时间）
            Instant chunkEnd = currentStart.plus(chunkSize);
            if (chunkEnd.isAfter(endDateTime)) {
                chunkEnd = endDateTime;
            }

            requestCount++;
            LOG.trace("Fetching chunk {}/? ({} to {})", requestCount, currentStart, chunkEnd);

            BarSeries chunk = loadSeriesSingleRequest(productId, interval, currentStart, chunkEnd, notes);
            if (chunk != null && chunk.getBarCount() > 0) {
                chunks.add(chunk);
                LOG.trace("Successfully loaded chunk {} with {} bars", requestCount, chunk.getBarCount());
            } else {
                LOG.warn("Chunk {} returned no data or failed", requestCount);
            }

            // 从当前块末尾开始，移动到下一个块。
            currentStart = chunkEnd;

            // 如果我们已经到达末尾，则中断
            if (chunkEnd.equals(endDateTime) || !currentStart.isBefore(endDateTime)) {
                break;
            }

            // 在请求之间添加少量延迟，以避免速率限制
            try {
                pauseBetweenPaginatedRequests();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                LOG.warn("Interrupted during pagination delay");
                break;
            }
        }

        if (chunks.isEmpty()) {
            LOG.error("All paginated requests failed for product {}", productId);
            return null;
        }

        LOG.debug("Successfully fetched {} chunks, merging {} total bars", chunks.size(),
                chunks.stream().mapToInt(BarSeries::getBarCount).sum());

        return mergeBarSeries(chunks, productId, interval.getDuration());
    }

    /**
     * Coinbase API 支持的间隔范围与 Coinbase 高级交易 API 所支持的间隔范围相对应。
     */
    public enum CoinbaseInterval {
        /**
         * 1 分钟 K 线图
         */
        ONE_MINUTE(Duration.ofMinutes(1), "ONE_MINUTE"),
        /**
         * 5 分钟 K 线图
         */
        FIVE_MINUTE(Duration.ofMinutes(5), "FIVE_MINUTE"),
        /**
         * 15 分钟 K 线
         */
        FIFTEEN_MINUTE(Duration.ofMinutes(15), "FIFTEEN_MINUTE"),
        /**
         * 30 分钟 K 线
         */
        THIRTY_MINUTE(Duration.ofMinutes(30), "THIRTY_MINUTE"),
        /**
         * 1 小时 K 线
         */
        ONE_HOUR(Duration.ofHours(1), "ONE_HOUR"),
        /**
         * 2 小时 K 线
         */
        TWO_HOUR(Duration.ofHours(2), "TWO_HOUR"),
        /**
         * 4 小时 K 线
         */
        FOUR_HOUR(Duration.ofHours(4), "FOUR_HOUR"),
        /**
         * 6 小时 K 线
         */
        SIX_HOUR(Duration.ofHours(6), "SIX_HOUR"),
        /**
         * 1 天 K 线
         */
        ONE_DAY(Duration.ofDays(1), "ONE_DAY");

        private final Duration duration;
        private final String apiValue;

        CoinbaseInterval(Duration duration, String apiValue) {
            this.duration = duration;
            this.apiValue = apiValue;
        }

        /**
         * 返回此间隔的持续时间。
         *
         * @return 持续时间
         */
        public Duration getDuration() {
            return duration;
        }

        /**
         * 返回该间隔时间的 API 字符串值。
         *
         * @return API 字符串值
         */
        public String getApiValue() {
            return apiValue;
        }
    }

    /**
     * 在合并过程中用于保存 K 线数据的辅助类
     */
    private static class BarData {
        final Instant endTime;
        final double open;
        final double high;
        final double low;
        final double close;
        final double volume;

        BarData(Bar bar) {
            this.endTime = bar.getEndTime();
            this.open = bar.getOpenPrice().doubleValue();
            this.high = bar.getHighPrice().doubleValue();
            this.low = bar.getLowPrice().doubleValue();
            this.close = bar.getClosePrice().doubleValue();
            this.volume = bar.getVolume().doubleValue();
        }
    }

}
