/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.barSeries;

import java.time.Duration;
import java.time.Instant;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNumFactory;

public class BuildBarSeries {
    private static final Logger LOG = LogManager.getLogger(BuildBarSeries.class);

    /**
     * 调用不同的函数，以展示如何创建 BaseBarSeries 以及如何添加 K 线。
     *
     * @param args 命令行参数（被忽略）
     */
    public static void main(String[] args) {
        BarSeries a = buildAndAddData();
        LOG.debug("a: {}", a.getBar(0).getClosePrice().getName());
        a = buildAndAddData();
        LOG.debug("a: {}", a.getBar(0).getClosePrice().getName());
        BarSeries b = buildWithDouble();
        BarSeries c = buildWithBigDecimal();
        BarSeries d = buildManually();
        BarSeries e = buildManuallyDoubleNum();
        BarSeries f = buildManuallyAndAddBarManually();
        LOG.debug("b: {}", b.getBarCount());
        LOG.debug("c: {}", c.getBarCount());
        LOG.debug("d: {}", d.getBarCount());
        LOG.debug("e: {}", e.getBarCount());
        LOG.debug("f: {}", f.getBarCount());
    }

    private static BarSeries buildAndAddData() {
        var series = new BaseBarSeriesBuilder().withName("mySeries").build();

        var endTime = Instant.now();
        // 即时 endTime，数字 openPrice，数字 highPrice，数字 lowPrice，数字 closePrice，成交量
        addBars(series, endTime);

        return series;
    }

    private static void addBars(final BarSeries series, final Instant endTime) {
        series.addBar(series.barBuilder()
                .timePeriod(Duration.ofDays(1))
                .endTime(endTime)
                .openPrice(105.42)
                .highPrice(112.99)
                .lowPrice(104.01)
                .closePrice(111.42)
                .volume(1337)
                .build());
        series.addBar(series.barBuilder()
                .timePeriod(Duration.ofDays(1))
                .endTime(endTime.plus(Duration.ofDays(1)))
                .openPrice(111.43)
                .highPrice(112.83)
                .lowPrice(107.77)
                .closePrice(107.99)
                .volume(1234)
                .build());
        series.addBar(series.barBuilder()
                .timePeriod(Duration.ofDays(1))
                .endTime(endTime.plus(Duration.ofDays(2)))
                .openPrice(107.90)
                .highPrice(117.50)
                .lowPrice(107.90)
                .closePrice(115.42)
                .volume(4242)
                .build());
    }

    private static BarSeries buildWithDouble() {
        var series = new BaseBarSeriesBuilder().withName("mySeries")
                .withNumFactory(DoubleNumFactory.getInstance())
                .build();

        var endTime = Instant.now();
        addBars(series, endTime);

        return series;
    }

    private static BarSeries buildWithBigDecimal() {
        var series = new BaseBarSeriesBuilder().withName("mySeries")
                .withNumFactory(DecimalNumFactory.getInstance())
                .build();

        var endTime = Instant.now();
        addBars(series, endTime);
        // ...

        return series;
    }

    private static BarSeries buildManually() {
        var series = new BaseBarSeriesBuilder().withName("mySeries").build(); // 使用 BigDecimalNum

        var endTime = Instant.now();
        addBars(series, endTime);
        // ...

        return series;
    }

    private static BarSeries buildManuallyDoubleNum() {
        var series = new BaseBarSeriesBuilder().withName("mySeries")
                .withNumFactory(DoubleNumFactory.getInstance())
                .build();
        var endTime = Instant.now();
        addBars(series, endTime);
        // ...

        return series;
    }

    private static BarSeries buildManuallyAndAddBarManually() {
        var series = new BaseBarSeriesBuilder().withName("mySeries")
                .withNumFactory(DoubleNumFactory.getInstance())
                .build();

        // 创建 K 线并将其添加到系列中。这些 K 线与系列具有相同的 Num 类型。
        var endTime = Instant.now();
        Bar b1 = series.barBuilder()
                .timePeriod(Duration.ofDays(1))
                .endTime(endTime)
                .openPrice(105.42)
                .highPrice(112.99)
                .lowPrice(104.01)
                .closePrice(111.42)
                .volume(1337.0)
                .build();
        Bar b2 = series.barBuilder()
                .timePeriod(Duration.ofDays(1))
                .endTime(endTime.plus(Duration.ofDays(1)))
                .openPrice(111.43)
                .highPrice(112.83)
                .lowPrice(107.77)
                .closePrice(107.99)
                .volume(1234.0)
                .build();
        Bar b3 = series.barBuilder()
                .timePeriod(Duration.ofDays(1))
                .endTime(endTime.plus(Duration.ofDays(2)))
                .openPrice(107.90)
                .highPrice(117.50)
                .lowPrice(107.90)
                .closePrice(115.42)
                .volume(4242.0)
                .build();
        // ...

        series.addBar(b1);
        series.addBar(b2);
        series.addBar(b3);

        return series;
    }
}
