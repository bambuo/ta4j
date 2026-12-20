/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources.file;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import ta4jexamples.datasources.BarSeriesDataSource;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * 基于文件式 BarSeries 数据源的抽象基类。
 * <p>
 * 此类为基于文件的数据源提供了通用基础设施，包括：
 * <ul>
 * <li>关于符号、间隔和日期范围的参数验证</li>
 * <li>根据间隔和日期范围构建文件名模式</li>
 * <li>日期范围筛选用于 BarSeries</li>
 * <li>DateTimeFormatter 用于文件格式化的工具</li>
 * </ul>
 * <p>
 * 子类应实现与文件格式相关的逻辑，例如：
 * <ul>
 * <li>加载和解析文件（CSV、JSON 等格式）</li>
 * <li>使用特定格式的模式进行文件搜索</li>
 * <li>特定格式的数据转换</li>
 * </ul>
 * <p>
 * <strong>示例用法：</strong>
 *
 * <pre>
 * public class MyFileDataSource extends AbstractFileBarSeriesDataSource {
 *     public MyFileDataSource() {
 *         super("MySource");
 *     }
 *
 *     // 实现特定格式加载的抽象方法
 * }
 * </pre>
 *
 * @since 0.20
 */
public abstract class AbstractFileBarSeriesDataSource implements BarSeriesDataSource {

    private static final Logger LOG = LogManager.getLogger(AbstractFileBarSeriesDataSource.class);

    /**
     * 文件名日期格式：yyyyMMdd
     */
    protected static final DateTimeFormatter FILENAME_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");

    /**
     * 文件名中的日期时间格式，包含小时：yyyyMMddHH。
     */
    protected static final DateTimeFormatter FILENAME_DATETIME_HOUR_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHH");

    /**
     * 文件名的时间格式，分钟部分：yyyyMMddHHmm
     */
    protected static final DateTimeFormatter FILENAME_DATETIME_MINUTE_FORMAT = DateTimeFormatter
            .ofPattern("yyyyMMddHHmm");

    private final String sourceName;

    /**
     * 创建一个新的 AbstractFileBarSeriesDataSource，使用指定的源名称。
     *
     * @param sourceName 构建文件搜索模式的源名称（例如，“Bitstamp”、“Coinbase”）。如果为无前缀的通用源，则使用空字符串。
     */
    protected AbstractFileBarSeriesDataSource(String sourceName) {
        this.sourceName = sourceName != null ? sourceName : "";
    }

    @Override
    public String getSourceName() {
        return sourceName;
    }

    @Override
    public BarSeries loadSeries(String ticker, Duration interval, Instant start, Instant end) {
        validateParameters(ticker, interval, start, end);

        // 构建用于文件名匹配的搜索模式标准模式：
        // {sourcePrefix}{ticker}-{interval}-{startDateTime}_{endDateTime}.{extension}
        // DateTime 格式取决于间隔：分钟 -> HHmm，小时 -> HH，天数 ->
        // 仅日期。
        DateTimeFormatter dateTimeFormatter = getDateTimeFormatterForInterval(interval);
        String startDateTimeStr = start.atZone(ZoneOffset.UTC).format(dateTimeFormatter);
        String endDateTimeStr = end.atZone(ZoneOffset.UTC).format(dateTimeFormatter);

        // 另外，还需要准备仅日期格式的文件，因为现有文件使用的是这种格式。
        String startDateStr = start.atZone(ZoneOffset.UTC).format(FILENAME_DATE_FORMAT);
        String endDateStr = end.atZone(ZoneOffset.UTC).format(FILENAME_DATE_FORMAT);

        String intervalStr = formatIntervalForFilename(interval);
        String sourcePrefix = sourceName.isEmpty() ? "" : sourceName + "-";

        // 代表特定格式的文件搜索，用于子类的委托
        BarSeries series = searchAndLoadFile(ticker, intervalStr, sourcePrefix, startDateTimeStr, endDateTimeStr,
                startDateStr, endDateStr, interval, start, end);

        if (series != null && !series.isEmpty()) {
            return series;
        }

        LOG.debug("No {} file found matching ticker: {}, interval: {}, date range: {} to {}", getFileExtension(),
                ticker, interval, start, end);
        return null;
    }

    /**
     * 验证加载序列所需的参数是否正确。
     *
     * @param ticker   股票代码
     * @param interval K 线间隔
     * @param start    开始日期/时间
     * @param end      结束日期/时间
     * @throws IllegalArgumentException 如果任何参数无效
     */
    protected void validateParameters(String ticker, Duration interval, Instant start, Instant end) {
        if (ticker == null || ticker.trim().isEmpty()) {
            throw new IllegalArgumentException("Ticker cannot be null or empty");
        }
        if (ticker.contains("..") || ticker.contains("/") || ticker.contains("\\")) {
            throw new IllegalArgumentException("Ticker contains invalid path characters");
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
    }

    /**
     * 搜索并加载与指定模式匹配的文件。子类应实现此方法，以处理特定格式的文件搜索逻辑。
     * <p>
     * 该方法由 {@link #loadSeries(String, Duration, Instant, Instant)}
     * 调用，传入预格式化的日期字符串和间隔字符串。子类应尝试多种模式（精确匹配、仅日期格式、更宽泛的模式），并返回第一个匹配的文件。
     *
     * @param ticker           股票代码（已验证）
     * @param intervalStr      格式化后的时间间隔字符串（例如，“PT1D”、“PT5M”）
     * @param sourcePrefix     使用源前缀（例如“Bitstamp-”，或空字符串）
     * @param startDateTimeStr 格式化后的开始时间字符串
     * @param endDateTimeStr   格式化后的结束日期时间字符串
     * @param startDateStr     格式化后的开始日期字符串（仅日期格式）
     * @param endDateStr       格式化后的结束日期字符串（仅日期）
     * @param interval         间隔持续时间
     * @param start            开始日期/时间
     * @param end              结束日期/时间
     * @return 加载的 BarSeries，如果未找到匹配的文件则为空
     */
    protected abstract BarSeries searchAndLoadFile(String ticker, String intervalStr, String sourcePrefix,
            String startDateTimeStr, String endDateTimeStr, String startDateStr, String endDateStr, Duration interval,
            Instant start, Instant end);

    /**
     * 返回此数据源的文件扩展名（不包括点）。用于日志消息和文件模式构建。
     *
     * @return 文件扩展名（例如，“csv”、“json”）。
     */
    protected abstract String getFileExtension();

    /**
     * 根据时间间隔，确定适用于文件名日期时间格式化的
     * DateTimeFormatter。对于分钟级时间间隔，包括小时和分钟；对于小时级时间间隔，仅包括小时；对于日级时间间隔，仅使用日期。
     *
     * @param interval K 线间隔
     * @return 相应的 DateTimeFormatter
     */
    protected DateTimeFormatter getDateTimeFormatterForInterval(Duration interval) {
        long seconds = interval.getSeconds();
        if (seconds < 3600) {
            // 时间间隔以分钟或秒为单位——包括小时和分钟
            return FILENAME_DATETIME_MINUTE_FORMAT;
        } else if (seconds < 86400) {
            // 间隔以小时为单位——包含小时数
            return FILENAME_DATETIME_HOUR_FORMAT;
        } else {
            // 间隔以天或更长的时间为单位 - 仅日期
            return FILENAME_DATE_FORMAT;
        }
    }

    /**
     * 将期限格式化为 ISO 8601 的间隔字符串，用于文件名中。
     *
     * @param interval 格式化所需时间
     * @return ISO 8601 持续时间字符串（例如："PT1D"、"PT5M"、"PT1H"）
     */
    protected String formatIntervalForFilename(Duration interval) {
        long seconds = interval.getSeconds();
        if (seconds % 86400 == 0) {
            return "PT" + (seconds / 86400) + "D";
        } else if (seconds % 3600 == 0) {
            return "PT" + (seconds / 3600) + "H";
        } else if (seconds % 60 == 0) {
            return "PT" + (seconds / 60) + "M";
        } else {
            return "PT" + seconds + "S";
        }
    }

    /**
     * 筛选出 BarSeries 中仅包含指定日期范围内的 K 线数据。
     *
     * @param series 要过滤的序列
     * @param start  起始日期（含）
     * @param end    结束日期（包含）
     * @return 在指定日期范围内仅包含 K 线的新 BarSeries 对象，如果没有 K 线匹配，则输出 null。
     */
    protected BarSeries filterSeriesByDateRange(BarSeries series, Instant start, Instant end) {
        if (series == null || series.isEmpty()) {
            return null;
        }

        var filteredSeries = new BaseBarSeriesBuilder().withName(series.getName()).build();
        for (int i = 0; i < series.getBarCount(); i++) {
            var bar = series.getBar(i);
            Instant barEnd = bar.getEndTime();
            if (!barEnd.isBefore(start) && !barEnd.isAfter(end)) {
                filteredSeries.addBar(bar);
            }
        }

        return filteredSeries.isEmpty() ? null : filteredSeries;
    }
}
