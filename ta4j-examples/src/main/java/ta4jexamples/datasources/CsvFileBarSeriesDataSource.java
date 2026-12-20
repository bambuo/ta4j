/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources;

import com.opencsv.CSVParserBuilder;
import com.opencsv.CSVReader;
import com.opencsv.CSVReaderBuilder;
import com.opencsv.exceptions.CsvException;
import com.opencsv.exceptions.CsvMalformedLineException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import ta4jexamples.datasources.file.AbstractFileBarSeriesDataSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * 这个类从包含 K 线的 CSV 文件中构建 Ta4j K 线序列。
 * <p>
 * 实现 {@link BarSeriesDataSource} 功能，以支持通过 ticker、间隔和日期范围进行领域驱动加载。在类路径中搜索符合指定条件的
 * CSV 文件。
 */
public class CsvFileBarSeriesDataSource extends AbstractFileBarSeriesDataSource {

    private static final Logger LOG = LogManager.getLogger(CsvFileBarSeriesDataSource.class);
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final String DEFAULT_APPLE_BAR_FILE = "AAPL-PT1D-20130102_20131231.csv";

    /**
     * 创建一个新的 CsvFileBarSeriesDataSource，不添加源前缀。
     */
    public CsvFileBarSeriesDataSource() {
        super("");
    }

    @Override
    protected String getFileExtension() {
        return "csv";
    }

    @Override
    protected BarSeries searchAndLoadFile(String ticker, String intervalStr, String sourcePrefix,
            String startDateTimeStr, String endDateTimeStr, String startDateStr, String endDateStr, Duration interval,
            Instant start, Instant end) {
        // 采用适合间隔格式的精确模式：
        // {ticker}-{interval}-{startDateTime}_{endDateTime}.csv
        String exactPattern = ticker.toUpperCase() + "-" + intervalStr + "-" + startDateTimeStr + "_" + endDateTimeStr
                + ".csv";
        BarSeries series = loadCsvSeries(exactPattern);
        if (series != null && !series.isEmpty()) {
            return series;
        }

        // 对于现有文件， fallback 至仅日期格式。
        String exactPatternDateOnly = ticker.toUpperCase() + "-" + intervalStr + "-" + startDateStr + "_" + endDateStr
                + ".csv";
        series = loadCsvSeries(exactPatternDateOnly);
        if (series != null && !series.isEmpty()) {
            return series;
        }

        // 尝试更通用的格式：{ticker}-*-{startDateTime}_*.csv
        String broaderPattern = ticker.toUpperCase() + "-*-" + startDateTimeStr + "_*.csv";
        series = searchAndLoadCsvFile(broaderPattern, start, end);
        if (series != null && !series.isEmpty()) {
            return series;
        }

        // 则采用仅日期格式来处理更广泛的数据模式
        String broaderPatternDateOnly = ticker.toUpperCase() + "-*-" + startDateStr + "_*.csv";
        series = searchAndLoadCsvFile(broaderPatternDateOnly, start, end);
        if (series != null && !series.isEmpty()) {
            return series;
        }

        // 尝试更广泛的范围：{ticker}-*.csv（然后按日期范围进行筛选）
        String broadestPattern = ticker.toUpperCase() + "-*.csv";
        series = searchAndLoadCsvFile(broadestPattern, start, end);
        if (series != null && !series.isEmpty()) {
            return filterSeriesByDateRange(series, start, end);
        }

        return null;
    }

    @Override
    public BarSeries loadSeries(String source) {
        if (source == null || source.trim().isEmpty()) {
            throw new IllegalArgumentException("Source cannot be null or empty");
        }
        return loadCsvSeries(source);
    }

    /**
     * 搜索与模式匹配的 CSV 文件，如果找到则加载它。
     *
     * @param pattern 要搜索的文件名模式（支持通配符）。
     * @param start   起始日期（用于验证）
     * @param end     结束日期（用于验证）
     * @return 加载的 BarSeries，如果未找到则输出 null
     */
    private BarSeries searchAndLoadCsvFile(String pattern, Instant start, Instant end) {
        // 尝试使用资源中的直接模式匹配
        if (!pattern.contains("*")) {
            return loadCsvSeries(pattern);
        }

        // 使用通配符计数以确定替换策略
        long wildcardCount = pattern.chars().filter(ch -> ch == '*').count();

        if (wildcardCount == 1) {
            // 使用单一的通配符：尝试常见的间隔值
            String[] intervalVariations = { "PT1D", "PT5M", "PT1H", "" };
            for (String interval : intervalVariations) {
                String variation = pattern.replaceFirst("\\*", interval);
                BarSeries series = loadCsvSeries(variation);
                if (series != null && !series.isEmpty()) {
                    return series;
                }
            }
        } else if (wildcardCount >= 2) {
            // 多个通配符：将第一个（区间）替换为常见值，将第二个（结束日期）替换为参数中的实际结束日期
            String[] intervalVariations = { "PT1D", "PT5M", "PT1H" };
            // 在日期仅表示形式与日期时间表示形式中，均指定格式结束日期。
            String endDateStr = end.atZone(ZoneOffset.UTC).format(FILENAME_DATE_FORMAT);
            String endDateTimeStr = end.atZone(ZoneOffset.UTC)
                    .format(getDateTimeFormatterForInterval(Duration.ofDays(1)));

            for (String interval : intervalVariations) {
                // 将第一个通配符替换为区间，第二个通配符替换为结束日期（仅日期格式）
                String variation = pattern.replaceFirst("\\*", interval).replaceFirst("\\*", endDateStr);
                BarSeries series = loadCsvSeries(variation);
                if (series != null && !series.isEmpty()) {
                    return series;
                }
                // 同时尝试使用具有小时部分的日期时间格式来处理结束日期。
                variation = pattern.replaceFirst("\\*", interval).replaceFirst("\\*", endDateTimeStr);
                series = loadCsvSeries(variation);
                if (series != null && !series.isEmpty()) {
                    return series;
                }
            }
        }

        return null;
    }

    /**
     * 从默认的 CSV 文件中加载一根 K 线序列。
     *
     * @return 从默认 CSV 文件加载的 K 线序列
     */
    public static BarSeries loadSeriesFromFile() {
        return loadSeriesFromFile(DEFAULT_APPLE_BAR_FILE);
    }

    /**
     * 从指定的 CSV 文件中加载一根 K 线序列。这是一种便捷的方法，其操作由 {@link #loadCsvSeries(String)} 负责。
     *
     * @param csvFile 包含 K 线数据文件的路径
     * @return 从指定的 CSV 文件加载的 K 线序列数据
     */
    public static BarSeries loadSeriesFromFile(String csvFile) {
        return loadCsvSeries(csvFile);
    }

    /**
     * 从指定的 CSV 文件中加载一根 K 线序列。该 CSV 文件应包含以下列的每日股市数据：
     * 日期（{@code yyyy-MM-dd}）、开盘价、最高价、最低价、收盘价和成交量。空行将被忽略，而格式错误的数据行将在 WARN
     * 日志中记录并跳过。无效的 UTF-8 字节将被替换而不是拒绝处理，因此仍然可以加载非 UTF-8 头文件。
     *
     * @param filename 要加载的 CSV 文件的名称
     * @return 从指定的 CSV 文件加载的包含股票数据的 K 线序列，如果找不到该文件、没有有效行或 CSV 语法无效，则结果为空。
     * @throws UncheckedIOException 如果文件存在但无法完整读取
     */
    public static BarSeries loadCsvSeries(String filename) {
        return loadCsvSeries(filename, null, false);
    }

    /**
     * 加载像 {@link #loadCsvSeries(String)} 这样的每日 CSV
     * 数据，但如果任何数据行格式错误，则会拒绝整个输入数据，而不是跳过该行。 允许存在空白行以及非 UTF-8 编码的头部字节。
     *
     * @param filename 要加载的 CSV 文件的名称
     * @return 加载的系列，或者如果文件未找到、没有有效行、具有无效的 CSV 语法，或者数据行格式错误，则结果为空
     * @throws UncheckedIOException 如果文件存在但无法完整读取
     * @since 0.29.1
     */
    public static BarSeries loadCsvSeriesStrict(String filename) {
        return loadCsvSeries(filename, null, true);
    }

    /**
     * 加载一个 CSV 文件，将相对本地路径与 {@code workingDirectory}（当为 null 时，即工作目录）进行解析。
     */
    static BarSeries loadCsvSeries(String filename, Path workingDirectory) {
        return loadCsvSeries(filename, workingDirectory, false);
    }

    private static BarSeries loadCsvSeries(String filename, Path workingDirectory, boolean strict) {
        InputStream stream = null;
        String seriesName = filename;
        Path localPath = null;
        try {
            localPath = workingDirectory == null ? Path.of(filename) : workingDirectory.resolve(filename);
        } catch (InvalidPathException exception) {
            LOG.debug("CSV filename is not a valid local path; trying the classpath: {}", filename, exception);
        }
        // 类路径资源具有优先级，因此通过相对名称加载打包示例数据的现有调用者不会被无提示地重定向到同名本地文件。本地文件（通常是来自 CLI
        // 的绝对路径）是备选方案。
        stream = CsvFileBarSeriesDataSource.class.getClassLoader().getResourceAsStream(filename);
        if (stream == null && localPath != null && Files.isRegularFile(localPath)) {
            try {
                stream = Files.newInputStream(localPath);
                Path fileName = localPath.getFileName();
                seriesName = fileName == null ? localPath.toString() : fileName.toString();
            } catch (IOException e) {
                throw new UncheckedIOException("Unable to open CSV file " + filename + ".", e);
            }
        }

        if (stream == null) {
            LOG.debug("CSV file not found in filesystem or classpath: {}", filename);
            return null;
        }

        BaseBarSeriesBuilder seriesBuilder = new BaseBarSeriesBuilder().withName(seriesName);
        BarSeries series = seriesBuilder.build();

        InputStream resolvedStream = stream;
        int row = 1;
        try (resolvedStream) {
            try (InputStreamReader reader = new InputStreamReader(resolvedStream, StandardCharsets.UTF_8)) {
                try (CSVReader csvReader = new CSVReaderBuilder(reader)
                        .withCSVParser(new CSVParserBuilder().withSeparator(',').build())
                        .withSkipLines(1)
                        .build()) {
                    String[] line;
                    while ((line = csvReader.readNext()) != null) {
                        row++;
                        if (line.length == 1 && line[0].isBlank()) {
                            continue;
                        }
                        try {
                            Instant date = LocalDate.parse(line[0], DATE_FORMAT)
                                    .atStartOfDay(ZoneOffset.UTC)
                                    .toInstant();
                            double open = Double.parseDouble(line[1]);
                            double high = Double.parseDouble(line[2]);
                            double low = Double.parseDouble(line[3]);
                            double close = Double.parseDouble(line[4]);
                            double volume = Double.parseDouble(line[5]);

                            series.barBuilder()
                                    .timePeriod(Duration.ofDays(1))
                                    .endTime(date)
                                    .openPrice(open)
                                    .closePrice(close)
                                    .highPrice(high)
                                    .lowPrice(low)
                                    .volume(volume)
                                    .amount(0)
                                    .add();
                        } catch (IllegalArgumentException | java.time.format.DateTimeParseException
                                | ArrayIndexOutOfBoundsException e) {
                            LOG.warn("Unable to parse CSV {} row {} as 'yyyy-MM-dd,open,high,low,close,volume': {}",
                                    filename, row, e.getMessage() == null ? "invalid number" : e.getMessage());
                            if (strict) {
                                return null;
                            }
                        }
                    }
                } catch (CsvException | CsvMalformedLineException e) {
                    LOG.warn("Unable to load bars from CSV {}: invalid CSV at row {}: {}", filename, row + 1,
                            e.getMessage());
                    return null;
                }
            }
        } catch (IOException ioe) {
            throw new UncheckedIOException("Unable to read CSV data from " + filename + ".", ioe);
        }
        return series.isEmpty() ? null : series;
    }

    public static void main(String[] args) {
        BarSeries series = CsvFileBarSeriesDataSource.loadSeriesFromFile();

        LOG.debug("Series: {} ({})", series.getName(), series.getSeriesPeriodDescription());
        LOG.debug("Number of bars: {}", series.getBarCount());
        if (series.isEmpty()) {
            LOG.warn("Series is empty - no bars loaded from CSV file. Skipping first bar details.");
        } else {
            LOG.debug("First bar: \n\tVolume: {}\n\tOpen price: {}\n\tClose price: {}", series.getBar(0).getVolume(),
                    series.getBar(0).getOpenPrice(), series.getBar(0).getClosePrice());
        }
    }
}
