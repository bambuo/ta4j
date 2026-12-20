/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources.http;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.HexFormat;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * 基于 HTTP 的 BarSeries 数据源的抽象基类。
 * <p>
 * 这个类为基于 HTTP 的数据源提供了通用基础设施，包括：
 * <ul>
 * <li>通过 {@link HttpClientWrapper} 进行 HTTP 客户端管理</li>
 * <li>将响应缓存到磁盘上，以便后续请求时更快获取。</li>
 * <li>缓存验证与管理</li>
 * <li>常见缓存文件操作</li>
 * </ul>
 * <p>
 * 子类应实现与 API 相关的逻辑，例如：
 * <ul>
 * <li>构建特定于 API 的 URL 和请求参数。</li>
 * <li>解析特定于 API 的响应格式</li>
 * <li>定义区间枚举及其 API 值</li>
 * <li>实施特定时间间隔的时间戳截断逻辑</li>
 * </ul>
 * <p>
 * <strong>示例用法：</strong>
 *
 * <pre>
 * public class MyHttpDataSource extends AbstractHttpBarSeriesDataSource {
 *     public MyHttpDataSource() {
 *         super(new DefaultHttpClientWrapper(), false);
 *     }
 *
 *     // 实现抽象方法和 API 特定逻辑
 * }
 * </pre>
 *
 * @since 0.20
 */
public abstract class AbstractHttpBarSeriesDataSource implements HttpBarSeriesDataSource {

    /**
     * 缓存 HTTP 响应的默认目录。
     */
    public static final String DEFAULT_RESPONSE_CACHE_DIR = "temp/responses";

    private static final Logger LOG = LogManager.getLogger(AbstractHttpBarSeriesDataSource.class);
    private static final HexFormat UPPERCASE_HEX = HexFormat.of().withUpperCase();
    private static final int MAX_CACHE_FILENAME_BYTES = 255;

    protected final HttpClientWrapper httpClient;
    protected final boolean enableResponseCaching;
    protected final String responseCacheDir;

    /**
     * 使用指定的 HttpClientWrapper 和缓存选项，创建一个新的
     * AbstractHttpBarSeriesDataSource，并采用默认的缓存目录。
     *
     * @param httpClient            HttpClientWrapper 用于 API 请求（可用于测试，可以是模拟的）
     * @param enableResponseCaching 如果为 true，响应将被缓存到磁盘上，以便后续请求能够更快完成
     * @throws IllegalArgumentException if httpClient is null
     */
    protected AbstractHttpBarSeriesDataSource(HttpClientWrapper httpClient, boolean enableResponseCaching) {
        this(new DataSourceConfig(httpClientWrapper(httpClient), enableResponseCaching, DEFAULT_RESPONSE_CACHE_DIR));
    }

    /**
     * 创建一个新的 AbstractHttpBarSeriesDataSource，使用指定的 HttpClientWrapper
     * 和自定义缓存目录。当指定了缓存目录时，响应缓存会自动启用。
     *
     * @param httpClient       HttpClientWrapper 用于 API 请求（可用于测试，可以是模拟的）
     * @param responseCacheDir 缓存响应所需的目录路径（可以是相对路径或绝对路径）。
     * @throws IllegalArgumentException 如果 httpClient 为 null 或 responseCacheDir 为
     *                                  null 或为空
     */
    protected AbstractHttpBarSeriesDataSource(HttpClientWrapper httpClient, String responseCacheDir) {
        this(new DataSourceConfig(httpClientWrapper(httpClient), true, validatedCacheDir(responseCacheDir)));
    }

    /**
     * 使用指定的 HttpClient 创建一个新的 AbstractHttpBarSeriesDataSource。 这是一个便捷构造方法，它将
     * HttpClient 封装在 DefaultHttpClientWrapper 中，并使用默认的缓存目录。
     *
     * @param httpClient            用于 API 请求的 HttpClient
     * @param enableResponseCaching 如果为 true，响应将被缓存到磁盘上，以便后续请求能够更快完成
     */
    protected AbstractHttpBarSeriesDataSource(HttpClient httpClient, boolean enableResponseCaching) {
        this(new DataSourceConfig(new DefaultHttpClientWrapper(javaHttpClient(httpClient)), enableResponseCaching,
                DEFAULT_RESPONSE_CACHE_DIR));
    }

    /**
     * 创建一个新的 AbstractHttpBarSeriesDataSource，使用指定的 HttpClient 和自定义缓存目录。这是一个便捷构造方法，将
     * HttpClient 封装在 DefaultHttpClientWrapper 中。当指定了缓存目录时，响应缓存会自动启用。
     *
     * @param httpClient       用于 API 请求的 HttpClient
     * @param responseCacheDir 缓存响应所需的目录路径（可以是相对路径或绝对路径）。
     */
    protected AbstractHttpBarSeriesDataSource(HttpClient httpClient, String responseCacheDir) {
        this(dataSourceConfig(httpClient, responseCacheDir));
    }

    private AbstractHttpBarSeriesDataSource(DataSourceConfig config) {
        this.httpClient = config.httpClient();
        this.enableResponseCaching = config.enableResponseCaching();
        this.responseCacheDir = config.responseCacheDir();
        if (enableResponseCaching) {
            ensureCacheDirectoryExists();
        }
    }

    private static HttpClientWrapper httpClientWrapper(HttpClientWrapper httpClient) {
        if (httpClient == null) {
            throw new IllegalArgumentException("HttpClientWrapper cannot be null");
        }
        return httpClient;
    }

    private static HttpClient javaHttpClient(HttpClient httpClient) {
        if (httpClient == null) {
            throw new IllegalArgumentException("HttpClient cannot be null");
        }
        return httpClient;
    }

    private static String validatedCacheDir(String responseCacheDir) {
        if (responseCacheDir == null || responseCacheDir.trim().isEmpty()) {
            throw new IllegalArgumentException("Response cache directory cannot be null or empty");
        }
        return responseCacheDir.trim();
    }

    private static DataSourceConfig dataSourceConfig(HttpClient httpClient, String responseCacheDir) {
        return new DataSourceConfig(new DefaultHttpClientWrapper(javaHttpClient(httpClient)), true,
                validatedCacheDir(responseCacheDir));
    }

    private record DataSourceConfig(HttpClientWrapper httpClient, boolean enableResponseCaching,
            String responseCacheDir) {
    }

    @Override
    public HttpClientWrapper getHttpClient() {
        return httpClient;
    }

    @Override
    public boolean isResponseCachingEnabled() {
        return enableResponseCaching;
    }

    /**
     * 返回响应缓存目录路径。
     *
     * @return 缓存目录路径
     */
    public String getResponseCacheDir() {
        return responseCacheDir;
    }

    /**
     * 确保缓存目录存在，如有必要则创建。
     */
    protected void ensureCacheDirectoryExists() {
        try {
            Path cacheDir = Paths.get(responseCacheDir);
            if (!Files.exists(cacheDir)) {
                Files.createDirectories(cacheDir);
                LOG.debug("Created cache directory: {}", cacheDir.toAbsolutePath());
            }
        } catch (IOException e) {
            LOG.warn("Failed to create cache directory: {}", e.getMessage());
        }
    }

    /**
     * 根据时间间隔截断时间戳，以在相同时间范围内的请求中实现缓存命中。这是一种适用于 Duration
     * 的通用实现方式。子类可以覆盖此方法，为特定时间间隔类型（例如，周边界、月边界）提供更精确的截断逻辑。
     * <p>
     * 例如，对于 1 天的间隔，时间戳会被截断为当天的开始时间。对于 15 分钟的间隔，时间戳会被截断为 15 分钟时间段的开始时间。
     *
     * @param instant  时间戳截断
     * @param interval 用于截断的间隔时长
     * @return 截断的时间戳
     */
    protected Instant truncateTimestampForCache(Instant instant, Duration interval) {
        ZonedDateTime zdt = instant.atZone(ZoneOffset.UTC);
        ZonedDateTime truncated;

        long seconds = interval.getSeconds();
        long minutes = seconds / 60;
        long hours = minutes / 60;
        long days = hours / 24;

        if (days >= 30) {
            // 以月度间隔（约 30 天）计算时，需截断至月份的起始时间
            truncated = zdt.withDayOfMonth(1).withHour(0).withMinute(0).withSecond(0).withNano(0);
        } else if (days >= 7) {
            // 以每周为间隔（约 7 天），截断至第一周开始（周一）。
            int daysFromMonday = zdt.getDayOfWeek().getValue() - java.time.DayOfWeek.MONDAY.getValue();
            if (daysFromMonday < 0) {
                daysFromMonday += 7; // 处理日（数值 7）
            }
            truncated = zdt.minusDays(daysFromMonday).withHour(0).withMinute(0).withSecond(0).withNano(0);
        } else if (days >= 1) {
            // 对于每日间隔，截断到当天的开始。
            truncated = zdt.withHour(0).withMinute(0).withSecond(0).withNano(0);
        } else if (hours >= 1) {
            // 对于小时间隔，截断为小时期的开始时间。
            int hour = (int) ((zdt.getHour() / hours) * hours);
            truncated = zdt.withHour(hour).withMinute(0).withSecond(0).withNano(0);
        } else if (minutes >= 1) {
            // 对于分钟级的时间间隔，数据会截断至分钟期的开始。
            int minute = (int) ((zdt.getMinute() / minutes) * minutes);
            truncated = zdt.withMinute(minute).withSecond(0).withNano(0);
        } else {
            // 对于二级间隔，截断至第二级的开始位置
            int second = (int) ((zdt.getSecond() / seconds) * seconds);
            truncated = zdt.withSecond(second).withNano(0);
        }

        return truncated.toInstant();
    }

    /**
     * 为特定请求生成缓存文件路径
     * <p>
     * 缓存文件的命名格式为
     * {@code {source}-{TICKER}-{INTERVAL}-{START}-{END}[_{NOTES}].json}，其中
     * {@code TICKER} 是大写字母，任何破折号都表示为 {@code %2D}（参见
     * {@link #encodeTickerForCacheFilename(String)}），{@code INTERVAL} 是 ISO-8601
     * 格式的 {@link Duration} 字符串（例如： {@code PT1H} 表示一小时的时间段），而 {@code NOTES} 是百分比编码后的
     * {@code notes} 参数，或者在编码时，如果 SHA-256 密钥过大，则会导致文件名超出限制。 因此，通过
     * {@code loadSeries(String)} 可以无损地读取 ticker 和 interval 字段，即使是像 {@code BTC-USD}
     * 这样的虚线符号也不例外。
     * <p>
     * 在 0.24.2 之前编写的缓存文件，会将符号名称首字母大写，并采用原始连字符格式。这些文件仍然可以加载没有连字符的符号（因为它们的间隔标记已经使用了
     * ISO-8601 格式），但是那些符号名称中包含连字符的文件无法被可靠解析，应该被删除（参见
     * {@link #deleteAllCacheFiles()}），因此这些文件需要重新生成。
     *
     * @param symbol        股票名称（代码、产品 ID 等）
     * @param startDateTime 开始日期/时间（将被截断）
     * @param endDateTime   结束日期/时间（将被截断）
     * @param interval      间隔时长（用于截断和文件名）
     * @param notes         附加到文件名的可选注释部分（可以为空或空）。 周围的空白字符被忽略，其余字符按字节编码（UTF-8）：小写
     *                      ASCII 字母、数字、{@code -} 和 {@code _}
     *                      被保留，而包括路径分隔符、{@code .}、{@code %} 以及大写字母在内的所有其他字符都被转换为
     *                      {@code %XX}。 如果完整文件的名称超过 255 个 UTF-8 字节，则使用
     *                      {@code %sha256-} 后跟其 SHA-256 摘要来表示。
     *                      这两种形式即使在不区分大小写的文件系统中也能实现数据隔离，并且无法指向缓存目录之外的位置。
     * @return 缓存文件路径
     * @throws IllegalArgumentException 如果生成的路径位于缓存目录之外
     */
    protected Path getCacheFilePath(String symbol, Instant startDateTime, Instant endDateTime, Duration interval,
            String notes) {
        Instant truncatedStart = truncateTimestampForCache(startDateTime, interval);
        Instant truncatedEnd = truncateTimestampForCache(endDateTime, interval);

        String sourcePrefix = getSourceName().isEmpty() ? "" : getSourceName() + "-";
        String filenamePrefix = String.format("%s%s-%s-%d-%d", sourcePrefix, encodeTickerForCacheFilename(symbol),
                interval, truncatedStart.getEpochSecond(), truncatedEnd.getEpochSecond());
        int notesBudget = MAX_CACHE_FILENAME_BYTES - filenamePrefix.getBytes(StandardCharsets.UTF_8).length
                - "_".length() - ".json".length();
        String encodedNotes = notes == null ? "" : encodeNotesForCacheFilename(notes.trim(), notesBudget);
        String filename = filenamePrefix + (!encodedNotes.isEmpty() ? "_" + encodedNotes : "") + ".json";

        Path cacheDir = Paths.get(responseCacheDir).normalize().toAbsolutePath();
        Path resolvedPath = cacheDir.resolve(filename).normalize();
        if (!resolvedPath.startsWith(cacheDir)) {
            throw new IllegalArgumentException("Invalid cache file path outside cache directory");
        }
        return resolvedPath;
    }

    /**
     * 编码一个符号（股票代码、产品 ID），以便作为单个缓存文件名字段安全使用。分隔文件名字段的破折号会被百分比编码为 {@code %2D}，因此像
     * {@code BTC-USD} 这样的破折号在缓存文件名中能够准确再现；而 {@code [A-Z0-9]} 之外的任何字符则会被替换为
     * {@code _}。
     *
     * @param symbol 要编码的符号（ never null）
     * @return 该符号可以安全地作为无横线的文件名字段进行嵌入。
     * @since 0.24.2
     */
    protected static String encodeTickerForCacheFilename(String symbol) {
        return symbol.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9-]", "_").replace("-", "%2D");
    }

    /**
     * 百分比编码的注释用于作为单个尾随缓存文件名的字段 保留小写字母、数字、{@code -} 和 {@code _}；其他 UTF-8
     * 编码的字节（路径分隔符、{@code .}、{@code %}、大写字母、空白字符和非 ASCII 文本）转换为
     * {@code %XX}，并采用大写十六进制数字表示。 A {@code %sha256-}
     * 摘要键用于替换超出剩余文件名预算的注释。其前缀不能通过百分比编码生成，因此以文字形式表示的摘要式注释无法为摘要键提供别名。在不区分大小写的文件系统中，这两种形式仍然具有区别。
     *
     * @param notes     修剪后的记录（永远不会为空）
     * @param maxLength 剩余的 ASCII 文件名预算
     * @return 笔记的文件名安全编码或摘要密钥
     */
    private static String encodeNotesForCacheFilename(String notes, int maxLength) {
        byte[] bytes = notes.getBytes(StandardCharsets.UTF_8);
        StringBuilder encoded = new StringBuilder(Math.min(bytes.length, MAX_CACHE_FILENAME_BYTES));
        for (byte value : bytes) {
            if ((value >= 'a' && value <= 'z') || (value >= '0' && value <= '9') || value == '-' || value == '_') {
                encoded.append((char) value);
            } else {
                int unsigned = Byte.toUnsignedInt(value);
                encoded.append('%')
                        .append(UPPERCASE_HEX.toHighHexDigit(unsigned))
                        .append(UPPERCASE_HEX.toLowHexDigit(unsigned));
            }
            if (encoded.length() > maxLength) {
                try {
                    return "%sha256-" + UPPERCASE_HEX.formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
                } catch (NoSuchAlgorithmException e) {
                    throw new IllegalStateException("SHA-256 is unavailable", e);
                }
            }
        }
        return encoded.toString();
    }

    /**
     * 将之前由 {@link #encodeTickerForCacheFilename(String)} 编码的符号还原为原始形式。
     *
     * @param token 编码的缓存文件名称字段（永远不会为空）
     * @return 原始符号
     * @since 0.24.2
     */
    protected static String decodeTickerFromCacheFilename(String token) {
        return token.replace("%2D", "-");
    }

    /**
     * 根据时间间隔，检查缓存文件是否存在且仍然有效。对于历史数据（结束日期为过去），缓存无限期有效。对于当前数据（结束日期为最近），缓存会在时间间隔结束后失效。
     * <p>
     * 缓存的有效性是由文件的修改时间决定的（即缓存文件创建的时间），而不是访问时间。这是合理的，因为我们想要知道缓存的数据有多久以前创建的，而不是它最后一次被读取的时间。
     *
     * @param cacheFile   缓存文件路径
     * @param interval    间隔持续时间
     * @param endDateTime 请求的结束日期/时间
     * @return 如果缓存有效，则返回“true”，否则返回“false”
     */
    protected boolean isCacheValid(Path cacheFile, Duration interval, Instant endDateTime) {
        if (!Files.exists(cacheFile)) {
            return false;
        }

        try {
            // 检查文件修改时间（即缓存文件创建/写入的时间）。
            Instant fileModified = Files.getLastModifiedTime(cacheFile).toInstant();
            Instant now = Instant.now();

            // 如果请求的是历史数据（结束日期为过去时间），缓存将无限期有效。
            if (endDateTime.isBefore(now.minus(interval))) {
                return true;
            }

            // 对于当前/最近的数据，缓存会在指定的时间间隔后过期。
            Duration age = Duration.between(fileModified, now);
            return age.compareTo(interval) < 0;
        } catch (IOException e) {
            LOG.warn("Failed to check cache file validity: {}", e.getMessage());
            return false;
        }
    }

    /**
     * 从磁盘中读取缓存的响应数据。
     *
     * @param cacheFile 缓存文件路径
     * @return 缓存的 JSON 响应，如果读取失败则为空
     */
    protected String readFromCache(Path cacheFile) {
        try {
            String content = Files.readString(cacheFile, StandardCharsets.UTF_8);
            LOG.debug("Cache hit: {}", cacheFile.getFileName());
            return content;
        } catch (IOException e) {
            LOG.warn("Failed to read from cache: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 将响应写入缓存中。
     *
     * @param cacheFile 缓存文件路径
     * @param response  缓存的 JSON 响应
     */
    protected void writeToCache(Path cacheFile, String response) {
        try {
            // 确保父目录存在
            Path parentDir = cacheFile.getParent();
            if (parentDir != null && !Files.exists(parentDir)) {
                Files.createDirectories(parentDir);
            }
            Files.writeString(cacheFile, response, StandardCharsets.UTF_8);
            LOG.debug("Cached response: {}", cacheFile.getFileName());
        } catch (IOException e) {
            LOG.warn("Failed to write to cache: {}", e.getMessage());
        }
    }

    /**
     * 删除属于此数据源的缓存目录中的所有缓存文件。文件通过源名称前缀进行识别（例如，“Coinbase-”、“YahooFinance-”）。
     *
     * @return 已删除的文件数量
     */
    public int deleteAllCacheFiles() {
        return deleteCacheFilesOlderThan(Duration.ZERO);
    }

    /**
     * 删除超过指定最大年龄的缓存文件。文件通过源名称前缀（例如“Coinbase-”、“YahooFinance-”）进行识别，并根据缓存文件的修改时间（即创建/写入时间）进行删除。
     * <p>
     * <strong>注意：</strong>
     * 该方法使用文件修改时间，而非访问时间。修改时间表示缓存文件创建的时间（即响应被缓存的时间），这适用于确定缓存的老化程度。由于无法在所有平台和文件系统中可靠地获取访问时间（即文件最后一次被读取的时间），因此未使用访问时间。
     *
     * @param maxAge 需要保留的文件的最大年龄限制（超过此年龄的文件将被删除）。使用 {@link Duration#ZERO} 可以删除所有文件。
     * @return 已删除的文件数量
     */
    public int deleteCacheFilesOlderThan(Duration maxAge) {
        if (!Files.exists(Paths.get(responseCacheDir))) {
            return 0;
        }

        String sourcePrefix = getSourceName().isEmpty() ? "" : getSourceName() + "-";
        int deletedCount = 0;
        Instant cutoffTime = Instant.now().minus(maxAge);

        try {
            Path cacheDir = Paths.get(responseCacheDir);
            try (Stream<Path> paths = Files.list(cacheDir)) {
                for (Path path : paths.toList()) {
                    if (Files.isRegularFile(path)) {
                        Path fileNamePath = path.getFileName();
                        if (fileNamePath == null) {
                            continue;
                        }
                        String filename = fileNamePath.toString();
                        // 检查文件是否属于此数据源
                        if (sourcePrefix.isEmpty() || filename.startsWith(sourcePrefix)) {
                            try {
                                // 如果 maxAge 为零，则删除所有文件，不论其保存时间长短
                                if (maxAge.isZero()
                                        || Files.getLastModifiedTime(path).toInstant().isBefore(cutoffTime)) {
                                    Files.delete(path);
                                    deletedCount++;
                                    LOG.debug("Deleted cache file: {}", filename);
                                }
                            } catch (IOException e) {
                                LOG.warn("Failed to delete cache file {}: {}", filename, e.getMessage());
                            }
                        }
                    }
                }
            }
        } catch (IOException e) {
            LOG.warn("Failed to list cache directory: {}", e.getMessage());
            return deletedCount;
        }

        if (deletedCount > 0) {
            LOG.info("Deleted {} stale cache file(s) with prefix '{}'", deletedCount, sourcePrefix);
        }

        return deletedCount;
    }

    /**
     * 删除过期的缓存文件。如果一个文件超过 30
     * 天没有更新，并且文件名中编码的结束时间戳表明该文件是用于历史数据（不会发生变化的数据），那么这个文件就被认为是过期的。这是一种保守的方法，可以保留最近的缓存以及可能仍然有用的历史数据缓存。
     * <p>
     * 为了获得更多控制，请使用 {@link #deleteCacheFilesOlderThan(Duration)} 或
     * {@link #deleteAllCacheFiles()}。
     *
     * @return 已删除的文件数量
     */
    public int deleteStaleCacheFiles() {
        return deleteStaleCacheFiles(Duration.ofDays(30));
    }

    /**
     * 删除超过指定年龄的过时缓存文件。如果文件的年龄超过指定年龄，则视为过时文件。文件通过源名称前缀来标识（例如，“Coinbase-”、“YahooFinance-”）。
     *
     * @param maxAge 需要保留的文件的最大年龄（超过此年龄的文件将被删除）
     * @return 已删除的文件数量
     */
    public int deleteStaleCacheFiles(Duration maxAge) {
        return deleteCacheFilesOlderThan(maxAge);
    }
}
