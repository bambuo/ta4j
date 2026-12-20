/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources;

import com.google.gson.JsonArray;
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
 * 从雅虎财经 API 获取负载的 OHLCV 数据。
 * <p>
 * 这个加载器可以从 Yahoo Finance 的公共 API 获取历史价格数据，无需使用 API 密钥。它支持股票、ETF 和加密货币的交易。
 * <p>
 * <strong>示例用法：</strong>
 *
 * <pre>
 * // 按天加载 1 年的苹果股票日线数据
 * BarSeries series = YahooFinanceHttpBarSeriesDataSource.loadSeries("AAPL", 365);
 *
 * // 使用 K 线图，加载 500 条比特币的每小时数据
 * BarSeries btcSeries = YahooFinanceHttpBarSeriesDataSource.loadSeries("BTC-USD", YahooFinanceInterval.HOUR_1, 500);
 *
 * // 加载特定日期范围内的数据
 * Instant start = Instant.parse("2023-01-01T00:00:00Z");
 * Instant end = Instant.parse("2023-12-31T23:59:59Z");
 * BarSeries msftSeries = YahooFinanceHttpBarSeriesDataSource.loadSeries("MSFT", YahooFinanceInterval.DAY_1, start,
 *         end);
 * </pre>
 * <p>
 * <strong>响应缓存：</strong> 为了实现响应缓存，以加快后续请求的速度，请使用带有
 * {@code enableResponseCaching} 的构造方法。
 *
 * <pre>
 * YahooFinanceHttpBarSeriesDataSource loader = new YahooFinanceHttpBarSeriesDataSource(true);
 * BarSeries series = loader.loadSeriesInstance("AAPL", YahooFinanceInterval.DAY_1, start, end);
 * </pre>
 * <p>
 * 要使用自定义缓存目录，请使用带有 {@code responseCacheDir} 的构造方法。
 *
 * <pre>
 * YahooFinanceHttpBarSeriesDataSource loader = new YahooFinanceHttpBarSeriesDataSource("/path/to/cache");
 * BarSeries series = loader.loadSeriesInstance("AAPL", YahooFinanceInterval.DAY_1, start, end);
 * </pre>
 * <p>
 * 当缓存功能启用时，响应结果会被保存到缓存目录中（默认： {@code temp/responses})
 * 并在缓存有效期内重复使用（基于时间间隔）。例如，当日数据缓存为当日，15 分钟数据缓存为 15 分钟，等等。历史数据（过去结束日期）则无限期缓存。
 * <p>
 * <strong>单元测试：</strong> 对于使用模拟 HttpClient 进行单元测试的情况，请使用构造方法：
 *
 * <pre>
 * HttpClientWrapper mockHttpClient = mock(HttpClientWrapper.class);
 * YahooFinanceHttpBarSeriesDataSource loader = new YahooFinanceHttpBarSeriesDataSource(mockHttpClient);
 * // 使用加载器实例方法或将其注入到代码中
 * </pre>
 * <p>
 * <strong>注意：</strong> Yahoo Finance 是一个非官方的 API，可能存在速率限制或可用性问题。对于生产环境使用，建议采用
 * Alpha Vantage、Polygon.io 或 IEX Cloud 等官方 API。
 *
 * @since 0.20
 */
public class YahooFinanceHttpBarSeriesDataSource extends AbstractHttpBarSeriesDataSource {

    public static final String YAHOO_FINANCE_API_URL = "https://query1.finance.yahoo.com/v8/finance/chart/";

    private static final Logger LOG = LogManager.getLogger(YahooFinanceHttpBarSeriesDataSource.class);

    @Override
    public String getSourceName() {
        return "YahooFinance";
    }

    private static final HttpClientWrapper DEFAULT_HTTP_CLIENT = new DefaultHttpClientWrapper();
    private static final YahooFinanceHttpBarSeriesDataSource DEFAULT_INSTANCE = new YahooFinanceHttpBarSeriesDataSource(
            DEFAULT_HTTP_CLIENT);

    /**
     * 创建一个新的 YahooFinanceHttpBarSeriesDataSource，其默认设置来自 HttpClient。 进行单元测试时，使用
     * {@link #YahooFinanceHttpBarSeriesDataSource(HttpClientWrapper)} 注入模拟的
     * HttpClientWrapper。
     */
    public YahooFinanceHttpBarSeriesDataSource() {
        super(DEFAULT_HTTP_CLIENT, false);
    }

    /**
     * 创建一个新的 YahooFinanceHttpBarSeriesDataSource，默认使用 HttpClient，并启用缓存选项。
     *
     * @param enableResponseCaching 如果为 true，响应将被缓存到磁盘上，以便后续请求能够更快完成
     */
    public YahooFinanceHttpBarSeriesDataSource(boolean enableResponseCaching) {
        super(DEFAULT_HTTP_CLIENT, enableResponseCaching);
    }

    /**
     * 创建一个新的 YahooFinanceHttpBarSeriesDataSource，使用默认的 HttpClient
     * 和自定义的缓存目录。当指定了缓存目录时，响应缓存会自动启用。
     *
     * @param responseCacheDir 缓存响应所需的目录路径（可以是相对路径或绝对路径）。
     */
    public YahooFinanceHttpBarSeriesDataSource(String responseCacheDir) {
        super(DEFAULT_HTTP_CLIENT, responseCacheDir);
    }

    /**
     * 创建一个新的 YahooFinanceHttpBarSeriesDataSource 对象，使用指定的
     * HttpClientWrapper。这个构造方法允许通过模拟的 HttpClientWrapper 对象进行依赖注入，以便于单元测试。
     *
     * @param httpClient HttpClientWrapper 用于 API 请求（可用于测试，可以是模拟的）
     */
    public YahooFinanceHttpBarSeriesDataSource(HttpClientWrapper httpClient) {
        super(httpClient, false);
    }

    /**
     * 创建一个新的 YahooFinanceHttpBarSeriesDataSource，使用指定的 HttpClientWrapper
     * 和缓存选项。这个构造方法允许通过 mock HttpClientWrapper 进行依赖注入，以便于单元测试，并启用响应缓存功能。
     *
     * @param httpClient            HttpClientWrapper 用于 API 请求（可用于测试，可以是模拟的）
     * @param enableResponseCaching 如果为 true，响应将被缓存到磁盘上，以便后续请求能够更快完成
     */
    public YahooFinanceHttpBarSeriesDataSource(HttpClientWrapper httpClient, boolean enableResponseCaching) {
        super(httpClient, enableResponseCaching);
    }

    /**
     * 使用指定的 HttpClient 创建一个新的 YahooFinanceHttpBarSeriesDataSource。这是一个便捷构造方法，它将
     * HttpClient 封装在 DefaultHttpClientWrapper 中。
     *
     * @param httpClient 用于 API 请求的 HttpClient
     */
    public YahooFinanceHttpBarSeriesDataSource(HttpClient httpClient) {
        super(httpClient, false);
    }

    /**
     * 创建一个新的 YahooFinanceHttpBarSeriesDataSource，使用指定的 HttpClient 和缓存选项。
     *
     * @param httpClient            用于 API 请求的 HttpClient
     * @param enableResponseCaching 如果为 true，响应将被缓存到磁盘上，以便后续请求能够更快完成
     */
    public YahooFinanceHttpBarSeriesDataSource(HttpClient httpClient, boolean enableResponseCaching) {
        super(httpClient, enableResponseCaching);
    }

    /**
     * 创建一个新的 YahooFinanceHttpBarSeriesDataSource，使用指定的 HttpClientWrapper
     * 和自定义缓存目录。当指定了缓存目录时，响应缓存会自动启用。
     *
     * @param httpClient       HttpClientWrapper 用于 API 请求（可用于测试，可以是模拟的）
     * @param responseCacheDir 缓存响应所需的目录路径（可以是相对路径或绝对路径）。
     */
    public YahooFinanceHttpBarSeriesDataSource(HttpClientWrapper httpClient, String responseCacheDir) {
        super(httpClient, responseCacheDir);
    }

    /**
     * 创建一个新的 YahooFinanceHttpBarSeriesDataSource，使用指定的 HttpClient
     * 和自定义缓存目录。当指定了缓存目录时，响应缓存会自动启用。
     *
     * @param httpClient       用于 API 请求的 HttpClient
     * @param responseCacheDir 缓存响应所需的目录路径（可以是相对路径或绝对路径）。
     */
    public YahooFinanceHttpBarSeriesDataSource(HttpClient httpClient, String responseCacheDir) {
        super(httpClient, responseCacheDir);
    }

    /**
     * 为指定的 ticker 符号在指定的日期范围内加载历史 OHLCV 数据。这是所有其他便捷方法所依赖的基础方法。
     * <p>
     * <strong>自动分页：</strong> 如果请求的时间范围超过保守的 API
     * 限制，此方法会自动将请求拆分为多个较小的部分，依次获取这些部分的数据，并将结果合并为单个 BarSeries。这样可以在尊重 API
     * 速率限制的同时，确保对大时间范围的数据进行可靠获取。
     * <p>
     * <strong>API 限制：</strong> Yahoo Finance 的非官方 API 具有实际限制：
     * <ul>
     * <li>速率限制：每个 IP 每小时约 2000 次请求（超过此限制可能导致临时封禁）。</li>
     * <li>数据范围限制（近似，可能有所不同）：
     * <ul>
     * <li>日内（1 分钟-4 小时）：通常每个请求最多支持 60-90 天的数据</li>
     * <li>每日（1 天）：通常每个请求最多 2-5 年</li>
     * <li>每周/每月（1 周、1 月）：每次请求可请求多个年份</li>
     * </ul>
     * </li>
     * </ul>
     * <p>
     * <strong>保守限制（触发分页）</strong>
     * <ul>
     * <li>日内数据（1 分钟-4 小时）：每个数据块 30 天</li>
     * <li>每小时（1 小时、4 小时）：每个数据块包含 60 天的数据</li>
     * <li>每日（1 天）：每个数据块代表 1 年</li>
     * <li>每周/每月（1wk, 1mo）：每个块为 5 年</li>
     * </ul>
     *
     * @param ticker        股票代码（例如，“AAPL”、“MSFT”、“BTC-USD”、“ETH-USD”）
     * @param interval      K 线间隔（必须是支持的 Yahoo Finance 间隔之一）
     * @param startDateTime 数据范围的起始日期/时间（包含范围）
     * @param endDateTime   数据范围的结束日期/时间（包含在内）
     * @return 一个包含历史数据的 BarSeries，如果请求失败，则为空
     */
    public static BarSeries loadSeries(String ticker, YahooFinanceInterval interval, Instant startDateTime,
            Instant endDateTime) {
        return DEFAULT_INSTANCE.loadSeriesInstance(ticker, interval, startDateTime, endDateTime);
    }

    /**
     * 加载了经过调整以考虑分割和分配的历史 OHLCV 数据。
     *
     * <p>
     * Yahoo 的调整收盘比率适用于开盘、高盘、低盘和收盘价，其价格行为与 {@code yfinance} 与
     * {@code auto_adjust=True} 的价格行为一致。成交量保持不变。
     * </p>
     *
     * @param ticker        股票代码
     * @param interval      K 线间隔
     * @param startDateTime 数据范围的起始日期/时间
     * @param endDateTime   数据范围的最终日期/时间
     * @return 调整后的 BarSeries，如果请求失败则显示 null
     * @since 0.25.1
     */
    public static BarSeries loadAdjustedSeries(String ticker, YahooFinanceInterval interval, Instant startDateTime,
            Instant endDateTime) {
        return DEFAULT_INSTANCE.loadAdjustedSeriesInstance(ticker, interval, startDateTime, endDateTime);
    }

    /**
     * 为给定的 ticker 符号加载历史 OHLCV 数据，数据包含指定数量的 K 线。结束日期/时间设置为当前时间，开始日期/时间根据 K
     * 线的数量和间隔进行计算。
     * <p>
     * <strong>注意：</strong> 如果计算出的日期范围超过保守的 API 限制，此方法会自动将请求拆分成多个 API
     * 调用，并合并结果。这样可以确保在处理大量 K 线数据时获得可靠的数据检索结果。
     *
     * @param ticker   股票代码（例如，“AAPL”、“MSFT”、“BTC-USD”、“ETH-USD”）
     * @param interval K 线间隔（必须是支持的 Yahoo Finance 间隔之一）
     * @param barCount 需要获取的 K 线数量
     * @return 一个包含历史数据的 BarSeries，如果请求失败，则为空
     */
    public static BarSeries loadSeries(String ticker, YahooFinanceInterval interval, int barCount) {
        if (barCount <= 0) {
            LOG.error("Bar count must be greater than 0");
            return null;
        }

        Instant endDateTime = Instant.now();
        Duration totalDuration = interval.getDuration().multipliedBy(barCount);
        Instant startDateTime = endDateTime.minus(totalDuration);

        return loadSeries(ticker, interval, startDateTime, endDateTime);
    }

    /**
     * 为给定的 ticker 符号加载历史 OHLCV 数据，以每日 K 线形式呈现。 使用天数来计算日期范围的便捷方法。
     *
     * @param ticker 股票代码（例如，“AAPL”、“MSFT”、“BTC-USD”、“ETH-USD”）
     * @param days   需要获取的历史数据天数
     * @return 一个包含历史数据的 BarSeries，如果请求失败，则为空
     */
    public static BarSeries loadSeries(String ticker, int days) {
        return loadSeries(ticker, YahooFinanceInterval.DAY_1, days);
    }

    /**
     * 以指定的时间间隔，为给定的 ticker 符号加载历史性的 OHLCV 数据。这是一种方便的方法，通过天数来计算日期范围。
     *
     * @param ticker   股票代码（例如，“AAPL”、“MSFT”、“BTC-USD”、“ETH-USD”）
     * @param days     需要获取的历史数据天数
     * @param interval K 线间隔（必须是支持的 Yahoo Finance 间隔之一）
     * @return 一个包含历史数据的 BarSeries，如果请求失败，则为空
     */
    public static BarSeries loadSeries(String ticker, int days, YahooFinanceInterval interval) {
        if (days <= 0) {
            LOG.error("Days must be greater than 0");
            return null;
        }

        Instant endDateTime = Instant.now();
        Instant startDateTime = endDateTime.minusSeconds(days * 86400L);

        return loadSeries(ticker, interval, startDateTime, endDateTime);
    }

    /**
     * 将雅虎财经的 API JSON 响应解析为 BarSeries 格式。
     */
    private static BarSeries parseYahooFinanceResponse(String jsonResponse, String ticker, Duration barInterval,
            boolean adjusted) {
        try {
            JsonObject root = JsonParser.parseString(jsonResponse).getAsJsonObject();
            JsonObject chart = root.getAsJsonObject("chart");
            JsonArray results = chart.getAsJsonArray("result");

            if (results == null || results.isEmpty()) {
                LOG.error("No results found in Yahoo Finance response for ticker: {}", ticker);
                return null;
            }

            JsonObject result = results.get(0).getAsJsonObject();

            // 获取时间戳数组
            JsonArray timestamps = result.getAsJsonArray("timestamp");
            if (timestamps == null) {
                LOG.error("No timestamp data found in Yahoo Finance response for ticker: {}", ticker);
                return null;
            }

            JsonObject indicators = result.getAsJsonObject("indicators");
            if (indicators == null) {
                LOG.error("No indicators found in Yahoo Finance response for ticker: {}", ticker);
                return null;
            }

            JsonArray quotes = indicators.getAsJsonArray("quote");

            if (quotes == null || quotes.isEmpty()) {
                LOG.error("No quote data found in Yahoo Finance response for ticker: {}", ticker);
                return null;
            }

            JsonObject quote = quotes.get(0).getAsJsonObject();
            JsonArray opens = quote.getAsJsonArray("open");
            JsonArray highs = quote.getAsJsonArray("high");
            JsonArray lows = quote.getAsJsonArray("low");
            JsonArray closes = quote.getAsJsonArray("close");
            JsonArray volumes = quote.getAsJsonArray("volume");
            JsonArray adjustedCloses = null;
            JsonArray adjustedCloseGroups = indicators.getAsJsonArray("adjclose");
            if (adjustedCloseGroups != null && !adjustedCloseGroups.isEmpty()) {
                adjustedCloses = adjustedCloseGroups.get(0).getAsJsonObject().getAsJsonArray("adjclose");
            }

            BarSeries series = new BaseBarSeriesBuilder().withName(ticker).build();

            int dataLength = timestamps.size();

            for (int i = 0; i < dataLength; i++) {
                // 跳过包含空值的 K 线
                if (timestamps.get(i).isJsonNull() || opens.get(i).isJsonNull() || highs.get(i).isJsonNull()
                        || lows.get(i).isJsonNull() || closes.get(i).isJsonNull()) {
                    continue;
                }

                long timestamp = timestamps.get(i).getAsLong();
                Instant endTime = Instant.ofEpochSecond(timestamp);

                double openValue = opens.get(i).getAsDouble();
                double highValue = highs.get(i).getAsDouble();
                double lowValue = lows.get(i).getAsDouble();
                double closeValue = closes.get(i).getAsDouble();
                double volumeValue = volumes.get(i).isJsonNull() ? 0.0 : volumes.get(i).getAsDouble();
                if (adjusted && adjustedCloses != null && i < adjustedCloses.size()
                        && !adjustedCloses.get(i).isJsonNull() && closeValue != 0.0) {
                    double adjustedClose = adjustedCloses.get(i).getAsDouble();
                    double adjustmentRatio = adjustedClose / closeValue;
                    if (Double.isFinite(adjustmentRatio)) {
                        openValue *= adjustmentRatio;
                        highValue *= adjustmentRatio;
                        lowValue *= adjustmentRatio;
                        closeValue = adjustedClose;
                    }
                }

                series.barBuilder()
                        .timePeriod(barInterval)
                        .endTime(endTime)
                        .openPrice(openValue)
                        .highPrice(highValue)
                        .lowPrice(lowValue)
                        .closePrice(closeValue)
                        .volume(volumeValue)
                        .amount(0)
                        .add();
            }

            LOG.debug("Successfully loaded {} bars for ticker {}", series.getBarCount(), ticker);
            return series;

        } catch (Exception e) {
            LOG.error("Error parsing Yahoo Finance response for ticker {}: {}", ticker, e.getMessage(), e);
            return null;
        }
    }

    /**
     * 将多个 BarSeries 合并为单个 BarSeries，去除重复项并按时间顺序排序。使用以时间戳为键的 TreeMap 来处理自动去重和排序。
     *
     * @param chunks      合并的 BarSeries 列表
     * @param ticker      使用 ticker 符号作为合并序列的名称。
     * @param barInterval K 线间隔
     * @return 合并的 BarSeries
     */
    private static BarSeries mergeBarSeries(List<BarSeries> chunks, String ticker, Duration barInterval) {
        // 使用 TreeMap 按时间戳自动排序并消除重复项。
        TreeMap<Instant, BarData> barMap = new TreeMap<>();

        // 收集所有块中的所有 K 线
        for (BarSeries chunk : chunks) {
            for (int i = 0; i < chunk.getBarCount(); i++) {
                var bar = chunk.getBar(i);
                Instant endTime = bar.getEndTime();

                // 如果在这个时间戳上已经有一根 K 线，请保留第一个的 K 线（或者你可以合并它们）。
                barMap.putIfAbsent(endTime, new BarData(bar));
            }
        }

        // 构建合并后的序列
        BarSeries merged = new BaseBarSeriesBuilder().withName(ticker).build();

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

        LOG.debug("Merged {} chunks into {} unique bars for ticker {}", chunks.size(), merged.getBarCount(), ticker);
        return merged;
    }

    /**
     * 一个实例方法，用于加载给定 ticker 符号的历史 OHLCV 数据，数据包含指定数量的 K 线。结束日期/时间设置为当前时间，而开始日期/时间则根据
     * K 线的数量和间隔来计算。
     *
     * @param ticker   股票代码（例如，“AAPL”、“MSFT”、“BTC-USD”、“ETH-USD”）
     * @param interval K 线间隔（必须是支持的 Yahoo Finance 间隔之一）
     * @param barCount 需要获取的 K 线数量
     * @return 一个包含历史数据的 BarSeries，如果请求失败，则为空
     */
    public BarSeries loadSeriesInstance(String ticker, YahooFinanceInterval interval, int barCount) {
        return loadSeriesInstance(ticker, interval, barCount, null);
    }

    /**
     * 一个实例方法，用于加载给定 ticker 符号的历史 OHLCV 数据，数据包含指定数量的 K
     * 线、可选的注释，用于缓存文件命名。结束日期/时间设置为当前时间，开始日期/时间则根据 K 线的数量和间隔来计算。
     *
     * @param ticker   股票代码（例如，“AAPL”、“MSFT”、“BTC-USD”、“ETH-USD”）
     * @param interval K 线间隔（必须是支持的 Yahoo Finance 间隔之一）
     * @param barCount 需要获取的 K 线数量
     * @param notes    在缓存文件名中包含的可选注释（为唯一性，例如测试标识符）
     * @return 一个包含历史数据的 BarSeries，如果请求失败，则为空
     */
    public BarSeries loadSeriesInstance(String ticker, YahooFinanceInterval interval, int barCount, String notes) {
        if (barCount <= 0) {
            LOG.error("Bar count must be greater than 0");
            return null;
        }

        Instant endDateTime = Instant.now();
        Duration totalDuration = interval.getDuration().multipliedBy(barCount);
        Instant startDateTime = endDateTime.minus(totalDuration);

        return loadSeriesInstance(ticker, interval, startDateTime, endDateTime, notes);
    }

    @Override
    public BarSeries loadSeries(String ticker, Duration interval, Instant start, Instant end) {
        if (ticker == null || ticker.trim().isEmpty()) {
            throw new IllegalArgumentException("Ticker cannot be null or empty");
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

        // 将持续时间映射到 YahooFinanceInterval
        YahooFinanceInterval yfInterval = mapDurationToInterval(interval);
        if (yfInterval == null) {
            LOG.warn("Unsupported interval duration: {}. Falling back to DAY_1", interval);
            yfInterval = YahooFinanceInterval.DAY_1;
        }

        return loadSeriesInstance(ticker, yfInterval, start, end);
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
                    // 尝试从文件名中提取 ticker 字段
                    Path fileNamePath = cacheFile.getFileName();
                    if (fileNamePath == null) {
                        return null;
                    }
                    String filename = fileNamePath.toString();
                    // 格式：{sourceName}-TICKER-INTERVAL-START-END[_NOTES].json
                    // 移除扩展
                    String baseName = filename.replace(".json", "");
                    // 注释部分是指结束时间戳后面的所有内容，即最后一个下划线的之后。
                    // 我们需要解析：{sourceName}-TICKER-INTERVAL-START-END_[_NOTES]
                    String[] parts = baseName.split("-");
                    if (parts.length >= 5) {
                        // 检查最后一部分是否包含下划线（表示是注释部分） 格式：END 或 END_NOTES 注释部分在解析过程中会被忽略，因此我们只需要提取股票代码和间隔时间

                        String ticker = decodeTickerFromCacheFilename(parts[1]);
                        // 尝试从文件名中确定时间间隔
                        YahooFinanceInterval interval = parseIntervalFromCacheToken(parts[2]);
                        return parseYahooFinanceResponse(cachedResponse, ticker, interval.getDuration(), false);
                    }
                }
            }
        }

        // 如果不是缓存文件，则返回 null（可以扩展以解析其他格式）
        return null;
    }

    /**
     * 将期限映射到最接近的匹配 YahooFinanceInterval。
     *
     * @param duration 映射的持续时间
     * @return 匹配的 YahooFinanceInterval，或如果未找到匹配项则设为 null
     */
    private YahooFinanceInterval mapDurationToInterval(Duration duration) {
        long seconds = duration.getSeconds();
        for (YahooFinanceInterval interval : YahooFinanceInterval.values()) {
            if (interval.getDuration().getSeconds() == seconds) {
                return interval;
            }
        }
        return null;
    }

    /**
     * 从其 API 值字符串中解析 YahooFinanceInterval。
     *
     * @param apiValue API 值（例如，“1m”、“1d”、“1wk”）
     * @return 匹配的 YahooFinanceInterval
     * @throws IllegalArgumentException 如果未找到匹配的区间
     */
    private YahooFinanceInterval parseIntervalFromApiValue(String apiValue) {
        for (YahooFinanceInterval interval : YahooFinanceInterval.values()) {
            if (interval.getApiValue().equals(apiValue)) {
                return interval;
            }
        }
        throw new IllegalArgumentException("Unknown interval API value: " + apiValue);
    }

    /**
     * 将缓存文件名的间隔标记解析为 {@link YahooFinanceInterval}。
     * <p>
     * {@link #getCacheFilePath(String, Instant, Instant, Duration, String)} 所写的标记是
     * ISO-8601 格式的 {@link Duration} 字符串（例如 {@code PT1H}）；API 值（例如 {@code 1h})
     * 被作为传统或手工创建的文件名的备用方案。 无法解析的标记将回退到 {@link YahooFinanceInterval#DAY_1}。
     *
     * @param token 从缓存文件名中获取间隔标记
     * @return 匹配间隔，或者当标记无法解析或映射时称为 {@link YahooFinanceInterval#DAY_1}
     */
    private YahooFinanceInterval parseIntervalFromCacheToken(String token) {
        try {
            YahooFinanceInterval interval = mapDurationToInterval(Duration.parse(token));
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
        return YahooFinanceInterval.DAY_1;
    }

    void pauseBetweenPaginatedRequests() throws InterruptedException {
        Thread.sleep(100);
    }

    /**
     * 执行实际加载逻辑的实例方法。该方法使用实例的 HttpClient（可用于测试时注入）。
     */
    public BarSeries loadSeriesInstance(String ticker, YahooFinanceInterval interval, Instant startDateTime,
            Instant endDateTime) {
        return loadSeriesInstance(ticker, interval, startDateTime, endDateTime, null);
    }

    /**
     * 加载了经过调整以考虑分割和分配的历史 OHLCV 数据。
     *
     * @param ticker        股票代码
     * @param interval      K 线间隔
     * @param startDateTime 开始日期/时间
     * @param endDateTime   结束日期/时间
     * @return 调整后的 BarSeries，如果请求失败则显示 null
     * @since 0.25.1
     */
    public BarSeries loadAdjustedSeriesInstance(String ticker, YahooFinanceInterval interval, Instant startDateTime,
            Instant endDateTime) {
        return loadSeriesInstance(ticker, interval, startDateTime, endDateTime, null, true);
    }

    /**
     * 实现实际加载逻辑的类方法，附带可选的注释。 此方法使用了实例的 HttpClient（可以注入用于测试）。
     *
     * @param ticker        股票代码
     * @param interval      间隔时间
     * @param startDateTime 开始日期/时间
     * @param endDateTime   结束日期/时间
     * @param notes         需要包含在缓存文件名中的可选注释（为了唯一性）
     * @return 如果请求失败，则为 BarSeries 或空值
     */
    public BarSeries loadSeriesInstance(String ticker, YahooFinanceInterval interval, Instant startDateTime,
            Instant endDateTime, String notes) {
        return loadSeriesInstance(ticker, interval, startDateTime, endDateTime, notes, false);
    }

    private BarSeries loadSeriesInstance(String ticker, YahooFinanceInterval interval, Instant startDateTime,
            Instant endDateTime, String notes, boolean adjusted) {
        if (ticker == null || ticker.trim().isEmpty()) {
            LOG.error("Ticker symbol cannot be null or empty");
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

        Duration requestedRange = Duration.between(startDateTime, endDateTime);
        Duration conservativeLimit = this.getConservativeLimit(interval);

        // 如果请求范围超过保守限制，则分页处理请求。
        if (requestedRange.compareTo(conservativeLimit) > 0) {
            LOG.debug(
                    "Requested date range ({}) exceeds conservative limit ({}) for interval {}. "
                            + "Splitting into multiple requests and combining results.",
                    requestedRange, conservativeLimit, interval);
            return loadSeriesPaginated(ticker, interval, startDateTime, endDateTime, conservativeLimit, notes,
                    adjusted);
        }

        // 单个请求适用于较小的范围
        return loadSeriesSingleRequest(ticker, interval, startDateTime, endDateTime, notes, adjusted);
    }

    /**
     * 根据间隔时间来截断时间戳，以便在同一时间范围内的请求能够触发缓存命中。此覆盖功能为 Yahoo Finance 提供了针对周和月边界的特定截断逻辑。
     * <p>
     * 例如，对于 1 天的间隔，时间戳会被截断为当天的开始时间。对于 15 分钟的间隔，时间戳会被截断为 15
     * 分钟时段的开始时间。对于一周的间隔，时间戳会被截断为一周的开始时间（星期一）。对于一个月的间隔，时间戳会被截断为一个月的开始时间。
     *
     * @param instant  时间戳截断
     * @param interval 用于截断的间隔
     * @return 截断的时间戳
     */

    /**
     * 为特定请求生成缓存文件路径
     *
     * @param ticker        股票代码
     * @param interval      间隔时间
     * @param startDateTime 开始日期/时间（将被截断）
     * @param endDateTime   结束日期/时间（将被截断）
     * @param notes         附加到文件名的可选注释部分（可以为空或空）
     * @return 缓存文件路径
     */
    private Path getCacheFilePath(String ticker, YahooFinanceInterval interval, Instant startDateTime,
            Instant endDateTime, String notes) {
        return getCacheFilePath(ticker, startDateTime, endDateTime, interval.getDuration(), notes);
    }

    /**
     * 为给定的请求生成缓存文件路径（不包括注释）。
     *
     * @param ticker        股票代码
     * @param interval      间隔时间
     * @param startDateTime 开始日期/时间（将被截断）
     * @param endDateTime   结束日期/时间（将被截断）
     * @return 缓存文件路径
     */
    private Path getCacheFilePath(String ticker, YahooFinanceInterval interval, Instant startDateTime,
            Instant endDateTime) {
        return getCacheFilePath(ticker, interval, startDateTime, endDateTime, null);
    }

    /**
     * 针对指定的日期范围发起单个 API 请求，并附带可选的注释。 这用于那些不超过保守限制的请求。如果启用了缓存，在发起 API 请求之前会先检查缓存。
     *
     * @param ticker        股票代码
     * @param interval      间隔时间
     * @param startDateTime 开始日期/时间
     * @param endDateTime   结束日期/时间
     * @param notes         需要包含在缓存文件名中的可选注释（为了唯一性）
     * @return 如果请求失败，则为 BarSeries 或空值
     */
    private BarSeries loadSeriesSingleRequest(String ticker, YahooFinanceInterval interval, Instant startDateTime,
            Instant endDateTime, String notes, boolean adjusted) {
        // 如果启用了缓存，请先检查缓存状态。
        if (enableResponseCaching) {
            // 首先尝试精确匹配（无论是否有注释）
            Path cacheFile = getCacheFilePath(ticker, interval, startDateTime, endDateTime, notes);
            if (isCacheValid(cacheFile, interval.getDuration(), endDateTime)) {
                String cachedResponse = readFromCache(cacheFile);
                if (cachedResponse != null) {
                    LOG.debug("Using cached response for {} ({} to {})", ticker, startDateTime, endDateTime);
                    return parseYahooFinanceResponse(cachedResponse, ticker, interval.getDuration(), adjusted);
                }
            }
            // 也请尝试无注释版本（用于向后兼容）
            if (notes != null && !notes.trim().isEmpty()) {
                Path cacheFileNoNotes = getCacheFilePath(ticker, interval, startDateTime, endDateTime);
                if (isCacheValid(cacheFileNoNotes, interval.getDuration(), endDateTime)) {
                    String cachedResponse = readFromCache(cacheFileNoNotes);
                    if (cachedResponse != null) {
                        LOG.debug("Using cached response for {} ({} to {})", ticker, startDateTime, endDateTime);
                        return parseYahooFinanceResponse(cachedResponse, ticker, interval.getDuration(), adjusted);
                    }
                }
            }
        }

        try {
            String encodedTicker = URLEncoder.encode(ticker.trim(), StandardCharsets.UTF_8);
            long period1 = startDateTime.getEpochSecond();
            long period2 = endDateTime.getEpochSecond();

            String url = String.format("%s%s?interval=%s&period1=%d&period2=%d", YAHOO_FINANCE_API_URL, encodedTicker,
                    interval.getApiValue(), period1, period2);

            LOG.trace("Fetching data from Yahoo Finance: {}", url);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("User-Agent", "Mozilla/5.0")
                    .timeout(Duration.ofSeconds(30))
                    .GET()
                    .build();

            HttpResponseWrapper<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                LOG.error("Yahoo Finance API returned status code: {}", response.statusCode());
                return null;
            }

            String responseBody = response.body();
            LOG.trace("Response body: {}", responseBody);

            // 如果启用了缓存，则缓存响应结果
            if (enableResponseCaching) {
                Path cacheFile = getCacheFilePath(ticker, interval, startDateTime, endDateTime, notes);
                writeToCache(cacheFile, responseBody);
            }

            return parseYahooFinanceResponse(responseBody, ticker, interval.getDuration(), adjusted);

        } catch (IOException | InterruptedException e) {
            LOG.error("Error fetching data from Yahoo Finance for ticker {}: {}", ticker, e.getMessage(), e);
            return null;
        }
    }

    /**
     * 通过将大日期范围分割成多个较小的请求（分页），来加载数据。每个数据块都遵循保守的限制，并且结果按时间顺序合并。
     *
     * @param ticker        股票代码
     * @param interval      K 线间隔
     * @param startDateTime 开始日期/时间
     * @param endDateTime   结束日期/时间
     * @param chunkSize     每个数据块的最大大小
     * @param notes         需要包含在缓存文件名中的可选注释（为了唯一性）
     * @return 一个包含所有合并数据的 BarSeries，如果所有请求都失败，则为空
     */
    private BarSeries loadSeriesPaginated(String ticker, YahooFinanceInterval interval, Instant startDateTime,
            Instant endDateTime, Duration chunkSize, String notes, boolean adjusted) {
        List<BarSeries> chunks = new ArrayList<>();
        Instant currentStart = startDateTime;
        int requestCount = 0;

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

            BarSeries chunk = loadSeriesSingleRequest(ticker, interval, currentStart, chunkEnd, notes, adjusted);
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
            LOG.error("All paginated requests failed for ticker {}", ticker);
            return null;
        }

        LOG.debug("Successfully fetched {} chunks, merging {} total bars", chunks.size(),
                chunks.stream().mapToInt(BarSeries::getBarCount).sum());

        return mergeBarSeries(chunks, ticker, interval.getDuration());
    }

    /**
     * 返回给定区间的保守（安全）最大日期范围。 这些数值小于绝对最大值，以确保 API 响应可靠。用于确定何时需要分页。
     * <p>
     * 此方法受到保护，以便子类（例如在测试中）可以覆盖用于测试分页功能的保守限制。
     *
     * @param interval K 线间隔
     * @return 保守的最大日期范围
     */
    protected Duration getConservativeLimit(YahooFinanceInterval interval) {
        return switch (interval) {
        case MINUTE_1, MINUTE_5, MINUTE_15, MINUTE_30 -> Duration.ofDays(30); // 日内数据使用 30 天作为时间范围（保守估计）
        case HOUR_1, HOUR_4 -> Duration.ofDays(60); // 60 天的时间段（保守估计）
        case DAY_1 -> Duration.ofDays(365); // 每日数据为 1 年（保守估计）
        case WEEK_1, MONTH_1 -> Duration.ofDays(365 * 5); // 每周/每月为 5 年（保守估计）
        };
    }

    /**
     * 雅虎金融 API 支持的区间。这些区间与雅虎金融图表 API 所支持的区间相对应。
     */
    public enum YahooFinanceInterval {
        /**
         * 1 分钟 K 线图
         */
        MINUTE_1(Duration.ofMinutes(1), "1m"),
        /**
         * 5 分钟 K 线图
         */
        MINUTE_5(Duration.ofMinutes(5), "5m"),
        /**
         * 15 分钟 K 线
         */
        MINUTE_15(Duration.ofMinutes(15), "15m"),
        /**
         * 30 分钟 K 线
         */
        MINUTE_30(Duration.ofMinutes(30), "30m"),
        /**
         * 1 小时 K 线
         */
        HOUR_1(Duration.ofHours(1), "1h"),
        /**
         * 4 小时 K 线
         */
        HOUR_4(Duration.ofHours(4), "4h"),
        /**
         * 1 天 K 线
         */
        DAY_1(Duration.ofDays(1), "1d"),
        /**
         * 1 周 K 线
         */
        WEEK_1(Duration.ofDays(7), "1wk"),
        /**
         * 1 个月的 K 线数据
         */
        MONTH_1(Duration.ofDays(30), "1mo");

        private final Duration duration;
        private final String apiValue;

        YahooFinanceInterval(Duration duration, String apiValue) {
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
