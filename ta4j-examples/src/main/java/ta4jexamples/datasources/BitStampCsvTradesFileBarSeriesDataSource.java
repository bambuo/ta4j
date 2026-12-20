/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.num.Num;
import ta4jexamples.datasources.file.AbstractFileBarSeriesDataSource;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.ListIterator;

/**
 * 这个类从包含交易数据的 Bitstamp CSV 文件中构建 Ta4j K
 * 线序列。它读取交易级别的数据（时间戳、价格、成交量），并将这些数据汇总为适合技术分析的 OHLCV K 线。
 * <p>
 * 实现 {@link BarSeriesDataSource} 功能，以支持通过 ticker、间隔和日期范围进行领域驱动加载。在类路径中搜索符合指定条件的
 * Bitstamp CSV 文件。
 */
public class BitStampCsvTradesFileBarSeriesDataSource extends AbstractFileBarSeriesDataSource {

    private static final Logger LOG = LogManager.getLogger(BitStampCsvTradesFileBarSeriesDataSource.class);

    private static final String DEFAULT_BITSTAMP_FILE = "Bitstamp-BTC-USD-PT5M-20131125_20131201.csv";

    /**
     * 创建一个新的 BitStampCsvTradesFileBarSeriesDataSource，源名称为“Bitstamp”。
     */
    public BitStampCsvTradesFileBarSeriesDataSource() {
        super("Bitstamp");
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
        // {sourceName}-{ticker}-{interval}-{startDateTime}_{endDateTime}.csv
        String exactPattern = sourcePrefix + ticker.toUpperCase() + "-" + intervalStr + "-" + startDateTimeStr + "_"
                + endDateTimeStr + ".csv";
        BarSeries series = loadBitstampSeries(exactPattern);
        if (series != null && !series.isEmpty()) {
            return filterAndAggregateSeries(series, interval, start, end);
        }

        // 为了与现有文件保持向后兼容性，会 fallback 到仅显示日期的格式。
        String exactPatternDateOnly = sourcePrefix + ticker.toUpperCase() + "-" + intervalStr + "-" + startDateStr + "_"
                + endDateStr + ".csv";
        series = loadBitstampSeries(exactPatternDateOnly);
        if (series != null && !series.isEmpty()) {
            return filterAndAggregateSeries(series, interval, start, end);
        }

        // 尝试更通用的格式：{sourceName}-{ticker}-*-{startDateTime}_*.csv
        String broaderPattern = sourcePrefix + ticker.toUpperCase() + "-*-" + startDateTimeStr + "_*.csv";
        series = searchAndLoadBitstampFile(broaderPattern, interval, start, end);
        if (series != null && !series.isEmpty()) {
            return series;
        }

        // 则采用仅日期格式来处理更广泛的数据模式
        String broaderPatternDateOnly = sourcePrefix + ticker.toUpperCase() + "-*-" + startDateStr + "_*.csv";
        series = searchAndLoadBitstampFile(broaderPatternDateOnly, interval, start, end);
        if (series != null && !series.isEmpty()) {
            return series;
        }

        // 尝试更宽泛的匹配方式：{sourceName}-{ticker}-*.csv（然后按日期范围进行筛选）
        String broadestPattern = sourcePrefix + ticker.toUpperCase() + "-*.csv";
        series = searchAndLoadBitstampFile(broadestPattern, interval, start, end);
        if (series != null && !series.isEmpty()) {
            return series;
        }

        return null;
    }

    @Override
    public BarSeries loadSeries(String source) {
        if (source == null || source.trim().isEmpty()) {
            throw new IllegalArgumentException("Source cannot be null or empty");
        }
        return loadBitstampSeries(source);
    }

    /**
     * 搜索与模式匹配的 Bitstamp CSV 文件，并在找到后加载它。
     *
     * @param pattern  要搜索的文件名模式（支持通配符）。
     * @param interval 所需的 K 线间隔
     * @param start    开始日期
     * @param end      结束日期
     * @return 已加载并过滤的 BarSeries，如果未找到则为空
     */
    private BarSeries searchAndLoadBitstampFile(String pattern, Duration interval, Instant start, Instant end) {
        // 尝试使用资源中的直接模式匹配
        if (!pattern.contains("*")) {
            BarSeries series = loadBitstampSeries(pattern);
            if (series != null && !series.isEmpty()) {
                return filterAndAggregateSeries(series, interval, start, end);
            }
        }

        // 对于通配符模式，尝试常见的变体
        String[] variations = { pattern.replace("*", "PT5M"), pattern.replace("*", "PT1D") };
        for (String variation : variations) {
            BarSeries series = loadBitstampSeries(variation);
            if (series != null && !series.isEmpty()) {
                return filterAndAggregateSeries(series, interval, start, end);
            }
        }
        return null;
    }

    /**
     * 过滤出特定日期范围内的数据，并以指定的间隔进行重新聚合。
     *
     * @param series   要过滤和聚合的数据序列
     * @param interval 所需的 K 线间隔
     * @param start    起始日期（含）
     * @param end      结束日期（包含）
     * @return 在指定日期范围和间隔内包含 K 线的新的 BarSeries，如果没有 K 线匹配，则为空。
     */
    private BarSeries filterAndAggregateSeries(BarSeries series, Duration interval, Instant start, Instant end) {
        if (series == null || series.isEmpty()) {
            return null;
        }

        // 筛选在指定日期范围内的交易，并以新的时间间隔进行重新汇总。这是一个简化的实现方式——实际上，您希望从原始交易数据中重新进行汇总。
        var filteredSeries = new BaseBarSeriesBuilder().withName(series.getName()).build();
        int barsInDateRange = 0;
        int barsWithMatchingInterval = 0;
        Duration actualInterval = null;

        for (int i = 0; i < series.getBarCount(); i++) {
            var bar = series.getBar(i);
            Instant barEnd = bar.getEndTime();
            if (!barEnd.isBefore(start) && !barEnd.isAfter(end)) {
                barsInDateRange++;
                if (actualInterval == null) {
                    actualInterval = bar.getTimePeriod();
                }
                // 如果时间间隔匹配，则直接添加；否则需要重新汇总。
                if (bar.getTimePeriod().equals(interval)) {
                    barsWithMatchingInterval++;
                    filteredSeries.addBar(bar);
                }
            }
        }

        // 如果日期范围内存在 K 线但间隔不匹配，则记录警告
        if (barsInDateRange > 0 && barsWithMatchingInterval == 0 && actualInterval != null) {
            LOG.warn(
                    "Found {} bars within date range [{} to {}], but bar interval ({}) does not match requested interval ({}). "
                            + "Re-aggregation from original trade data is required but not implemented. Returning null.",
                    barsInDateRange, start, end, actualInterval, interval);
        }

        return filteredSeries.isEmpty() ? null : filteredSeries;
    }

    /**
     * 从默认的 Bitstamp CSV 文件中加载一根 K 线序列。该方法从包含 Bitstamp 交易所交易数据的 CSV
     * 文件中读取交易数据，并将其转换为适合技术分析的 K 线序列格式。
     *
     * @return 来自 Bitstamp（比特币交易所）的 K 线序列交易
     */
    public static BarSeries loadBitstampSeries() {
        return loadBitstampSeries(DEFAULT_BITSTAMP_FILE);
    }

    /**
     * 从指定的 Bitstamp CSV 文件中加载一根 K 线序列。该方法从包含 Bitstamp 交易所交易数据的 CSV
     * 文件中读取交易数据，并将其转换为适合技术分析的 K 线序列格式。
     *
     * @param bitstampCsvFile 包含 Bitstamp 交易数据的 CSV 文件的路径。
     * @return 由 Bitstamp 交易数据构建的 K 线序列。
     */
    public static BarSeries loadBitstampSeries(String bitstampCsvFile) {

        // 读取 CSV 文件中的所有行
        InputStream stream = BitStampCsvTradesFileBarSeriesDataSource.class.getClassLoader()
                .getResourceAsStream(bitstampCsvFile);
        List<String[]> lines = null;
        if (stream == null) {
            LOG.debug("CSV file not found in classpath: {}", bitstampCsvFile);
            return null;
        }
        try (final var csvReader = new com.opencsv.CSVReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            lines = csvReader.readAll();
            lines.remove(0); // 移除标题行
        } catch (Exception ioe) {
            LOG.error("Unable to load trades from CSV", ioe);
        }

        var series = new BaseBarSeriesBuilder().withName(bitstampCsvFile).build();
        if ((lines != null) && !lines.isEmpty()) {

            // 获取第一笔和最后一笔交易的时间戳
            Instant beginTime = null;
            Instant endTime = null;
            try {
                beginTime = Instant.ofEpochMilli(Long.parseLong(lines.get(0)[0]) * 1000);
                endTime = Instant.ofEpochMilli(Long.parseLong(lines.get(lines.size() - 1)[0]) * 1000);
            } catch (NumberFormatException nfe) {
                LOG.error("Invalid trade timestamp format in CSV: {}", nfe.getMessage());
                return null;
            }
            if (beginTime.isAfter(endTime)) {
                beginTime = endTime;
                // 由于 CSV 文件中的最新交易记录位于文件顶部，我们将列表反向排列，以便正确获取 List<Bar>。
                Collections.reverse(lines);
            }
            // 构建包含多根 K 线的列表（默认 5 分钟间隔）。
            buildSeries(series, beginTime, endTime, 300, lines);
        }

        return series.isEmpty() ? null : series;
    }

    /**
     * 从 CSV 数据中构建填充好的 K 线列表。
     *
     * @param beginTime 整个时期的开始时间
     * @param endTime   整个时期的结束时间。
     * @param duration  K 线持续时间（以秒为单位）
     * @param lines     CSVReader.readAll()返回的 CSV 数据
     */
    private static void buildSeries(BarSeries series, Instant beginTime, Instant endTime, int duration,
            List<String[]> lines) {

        Duration barDuration = Duration.ofSeconds(duration);
        Instant barEndTime = beginTime;
        ListIterator<String[]> iterator = lines.listIterator();
        // 交易数据的行数
        do {
            // 构建 K 线
            barEndTime = barEndTime.plus(barDuration);
            var bar = series.barBuilder().timePeriod(barDuration).endTime(barEndTime).volume(0).amount(0).build();
            do {
                // 获得交易
                String[] tradeLine = iterator.next();
                Instant tradeTimeStamp;
                try {
                    tradeTimeStamp = Instant.ofEpochMilli(Long.parseLong(tradeLine[0]) * 1000);
                } catch (NumberFormatException nfe) {
                    LOG.warn("Invalid trade timestamp format in CSV line, skipping trade: {}",
                            tradeLine.length > 0 ? tradeLine[0] : "empty line", nfe);
                    continue;
                }
                // 如果交易发生在 K 线期间
                if (bar.inPeriod(tradeTimeStamp)) {
                    // 将交易添加到 K 线中
                    Num tradePrice;
                    Num tradeVolume;
                    try {
                        tradePrice = series.numFactory().numOf(Double.parseDouble(tradeLine[1]));
                        tradeVolume = series.numFactory().numOf(Double.parseDouble(tradeLine[2]));
                    } catch (NumberFormatException nfe) {
                        LOG.warn(
                                "Invalid trade price or volume format in CSV line, skipping trade: price={}, volume={}",
                                tradeLine.length > 1 ? tradeLine[1] : "missing",
                                tradeLine.length > 2 ? tradeLine[2] : "missing", nfe);
                        continue;
                    }
                    bar.addTrade(tradeVolume, tradePrice);
                } else {
                    // 交易发生在 K 线结束之后，进入下一根 K 线，但保持相同的交易状态（不增加计数器）。这个中断将在内部“while”循环之后发生，跳过计数器的增加。
                    break;
                }
            } while (iterator.hasNext());
            // 如果某根 K 线中有交易记录，请将其添加到 K 线列表中。这就是价格突破后下跌的位置。
            if (bar.getTrades() > 0) {
                series.addBar(bar);
            }
        } while (barEndTime.isBefore(endTime));
    }

    public static void main(String[] args) {
        BarSeries series = BitStampCsvTradesFileBarSeriesDataSource.loadBitstampSeries();

        LOG.debug("Series: {} ({})", series.getName(), series.getSeriesPeriodDescription());
        LOG.debug("Number of bars: {}", series.getBarCount());
        LOG.debug("First bar: \n\tVolume: {}\n\tNumber of trades: {}\n\tClose price: {}", series.getBar(0).getVolume(),
                series.getBar(0).getTrades(), series.getBar(0).getClosePrice());
    }
}
