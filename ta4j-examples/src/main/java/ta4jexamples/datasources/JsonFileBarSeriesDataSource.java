/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.stream.JsonReader;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import ta4jexamples.datasources.file.AbstractFileBarSeriesDataSource;
import ta4jexamples.datasources.json.AdaptiveBarSeriesTypeAdapter;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

/**
 * 一个可以适应不同 JSON 格式的 BarSeries 对象的数据源。 此类提供了从 JSON 格式加载 BarSeries
 * 数据的方法，特别支持多种交易所格式，如 Binance 和 Coinbase。它使用 Gson 以及自定义的 TypeAdapter
 * 来处理反序列化过程。数据来源可以来自 InputStream 或文件路径。
 * <p>
 * 实现 {@link BarSeriesDataSource} 功能，以支持通过 ticker、间隔和日期范围进行领域驱动加载。在类路径中搜索符合指定条件的
 * JSON 文件。
 *
 * @since 0.19
 */
public class JsonFileBarSeriesDataSource extends AbstractFileBarSeriesDataSource {
    private static final Gson TYPEADAPTER_GSON = new GsonBuilder()
            .registerTypeAdapter(BarSeries.class, new AdaptiveBarSeriesTypeAdapter())
            .create();
    private static final Logger LOG = LogManager.getLogger(JsonFileBarSeriesDataSource.class);

    /**
     * 创建一个新的 JsonFileBarSeriesDataSource，不添加源前缀。
     */
    public JsonFileBarSeriesDataSource() {
        super("");
    }

    /**
     * 为了与静态方法调用兼容，提供了默认实例。在从静态方法迁移到实例方法时，应使用此实例。
     */
    public static final JsonFileBarSeriesDataSource DEFAULT_INSTANCE = new JsonFileBarSeriesDataSource();

    @Override
    protected String getFileExtension() {
        return "json";
    }

    @Override
    protected BarSeries searchAndLoadFile(String ticker, String intervalStr, String sourcePrefix,
            String startDateTimeStr, String endDateTimeStr, String startDateStr, String endDateStr, Duration interval,
            Instant start, Instant end) {
        // 尝试使用交易所前缀（如 Coinbase-、Binance-）。注意：所有分支必须调用
        // filterSeriesByDateRange()，以确保数据仅过滤到所请求的日期范围内，即使文件包含更广泛的日期范围也是如此。
        String[] exchangePrefixes = { "Coinbase-", "Binance-" };
        for (String exchange : exchangePrefixes) {
            // 采用适合间隔格式的精确模式：
            // {Exchange}-{ticker}-{interval}-{startDateTime}_{endDateTime}.json
            String pattern = exchange + ticker.toUpperCase() + "-" + intervalStr + "-" + startDateTimeStr + "_"
                    + endDateTimeStr + ".json";
            BarSeries series = loadFromSource(pattern);
            if (series != null && !series.isEmpty()) {
                return filterSeriesByDateRange(series, start, end);
            }

            // 对现有文件采用仅日期格式注意：仅日期格式可能与日期范围更广的文件相匹配，因此需要进行过滤处理
            String patternDateOnly = exchange + ticker.toUpperCase() + "-" + intervalStr + "-" + startDateStr + "_"
                    + endDateStr + ".json";
            series = loadFromSource(patternDateOnly);
            if (series != null && !series.isEmpty()) {
                return filterSeriesByDateRange(series, start, end);
            }
        }

        // 不要使用交换前缀，作为通用 JSON 文件的回退选项
        String pattern = ticker.toUpperCase() + "-" + intervalStr + "-" + startDateTimeStr + "_" + endDateTimeStr
                + ".json";
        BarSeries series = loadFromSource(pattern);
        if (series != null && !series.isEmpty()) {
            return filterSeriesByDateRange(series, start, end);
        }

        // 采用仅日期格式注意：仅日期格式可能与日期范围更广的文件相匹配，因此需要进行筛选
        String patternDateOnly = ticker.toUpperCase() + "-" + intervalStr + "-" + startDateStr + "_" + endDateStr
                + ".json";
        series = loadFromSource(patternDateOnly);
        if (series != null && !series.isEmpty()) {
            return filterSeriesByDateRange(series, start, end);
        }

        return null;
    }

    @Override
    public BarSeries loadSeries(String source) {
        return loadFromSource(source);
    }

    @Override
    public BarSeries loadSeries(InputStream inputStream) {
        return loadFromStream(inputStream);
    }

    /**
     * 从文件加载数据的内部实现
     */
    private BarSeries loadFromSource(String source) {
        if (source == null || source.trim().isEmpty()) {
            return null;
        }
        try (FileInputStream fis = new FileInputStream(source)) {
            return loadFromStream(fis);
        } catch (UncheckedIOException e) {
            // 一个本地文件存在但读取过程中出现失败，属于I/O 故障；
            // 保留该分类，而不是将其隐藏为缺失项。
            LOG.debug("Unable to read bars from JSON file: {}", source, e);
            throw e;
        } catch (Exception e) {
            // 尝试作为类路径资源
            InputStream resourceStream = JsonFileBarSeriesDataSource.class.getClassLoader().getResourceAsStream(source);
            if (resourceStream != null) {
                try (resourceStream) {
                    return loadFromStream(resourceStream);
                } catch (UncheckedIOException resourceIoFailure) {
                    throw resourceIoFailure;
                } catch (Exception resourceException) {
                    LOG.debug("Unable to load bars from classpath resource: {}", source, resourceException);
                    return null;
                }
            }
            LOG.debug("Unable to load bars from file: {}", source, e);
            return null;
        }
    }

    /**
     * 从 InputStream 加载的内部实现。
     * <p>
     * 根据接口协议，此方法会完全消耗流资源，但不会关闭它。调用方有责任关闭该流。
     */
    private BarSeries loadFromStream(InputStream inputStream) {
        if (inputStream == null) {
            LOG.debug("Input stream is null, returning null");
            return null;
        }

        // 将流完全读取到字符串中，而不关闭它。这确保了我们完全消耗了流，同时遵守了调用者负责关闭流的约定。
        String jsonContent;
        try {
            jsonContent = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.debug("Unable to read from input stream", e);
            throw new UncheckedIOException("Unable to read bar data from input stream.", e);
        }

        // 解析字符串中的 JSON 内容
        try (JsonReader reader = new JsonReader(new java.io.StringReader(jsonContent))) {
            return TYPEADAPTER_GSON.fromJson(reader, BarSeries.class);
        } catch (Exception e) {
            LOG.debug("Unable to load bars from JSON using TypeAdapter", e);
            return null;
        }
    }
}
