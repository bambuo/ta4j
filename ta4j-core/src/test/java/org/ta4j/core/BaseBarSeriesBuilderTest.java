/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.ta4j.core.TestUtils.assertNumEquals;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.bars.TimeBarBuilder;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class BaseBarSeriesBuilderTest extends AbstractIndicatorTest<BarSeries, Num> {

    public BaseBarSeriesBuilderTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void testBuildBigDecimal() {

        final Instant beginTime = Instant.parse("2014-06-25T00:00:00Z");
        final Instant endTime = Instant.parse("2014-06-25T01:00:00Z");
        final Duration duration = Duration.between(beginTime, endTime);

        final var series = new BaseBarSeriesBuilder().withNumFactory(numFactory).build();
        final var bar = series.barBuilder()
                .timePeriod(duration)
                .endTime(endTime)
                .openPrice(BigDecimal.valueOf(101.0))
                .highPrice(BigDecimal.valueOf(103))
                .lowPrice(BigDecimal.valueOf(100))
                .closePrice(BigDecimal.valueOf(102))
                .trades(4)
                .volume(BigDecimal.valueOf(40))
                .amount(BigDecimal.valueOf(4020))
                .build();

        assertEquals(duration, bar.getTimePeriod());
        assertEquals(beginTime, bar.getBeginTime());
        assertEquals(endTime, bar.getEndTime());
        assertNumEquals(numOf(101.0), bar.getOpenPrice());
        assertNumEquals(numOf(103), bar.getHighPrice());
        assertNumEquals(numOf(100), bar.getLowPrice());
        assertNumEquals(numOf(102), bar.getClosePrice());
        assertEquals(4, bar.getTrades());
        assertNumEquals(numOf(40), bar.getVolume());
        assertNumEquals(numOf(4020), bar.getAmount());
    }

    @Test
    public void testBuildWithBars() {

        // 当我们创建一个带有预定义 K 线序列时，需要确保该序列的 NumFactory 和 K 线的 NumFactory 保持一致。

        final NumFactory doubleNumFactory = DoubleNumFactory.getInstance();

        final Instant beginTime = Instant.parse("2014-06-25T00:00:00Z");
        final Instant endTime = Instant.parse("2014-06-25T01:00:00Z");
        final Duration duration = Duration.between(beginTime, endTime);

        // 我们构建以 DoubleNumFactory 为开头的 K 线图
        final var bar1 = new TimeBarBuilder(doubleNumFactory).timePeriod(duration)
                .endTime(endTime)
                .openPrice(BigDecimal.valueOf(101.0))
                .highPrice(BigDecimal.valueOf(103))
                .lowPrice(BigDecimal.valueOf(100))
                .closePrice(BigDecimal.valueOf(102))
                .trades(4)
                .volume(BigDecimal.valueOf(40))
                .amount(BigDecimal.valueOf(4020))
                .build();

        final var bars = new ArrayList<Bar>();
        bars.add(bar1);

        // 用户未分配 numFactory，因此请使用 K 线的 numFactory 而不是默认值。
        final var series = new BaseBarSeriesBuilder().withBars(bars).build();

        // 我们为系列添加了另一个带有 NumFactory 标记的 K 线
        final var bar2 = series.barBuilder()
                .timePeriod(duration)
                .endTime(endTime.plus(duration))
                .openPrice(BigDecimal.valueOf(101.0))
                .highPrice(BigDecimal.valueOf(103))
                .lowPrice(BigDecimal.valueOf(100))
                .closePrice(BigDecimal.valueOf(102))
                .trades(4)
                .volume(BigDecimal.valueOf(40))
                .amount(BigDecimal.valueOf(4020))
                .build();

        series.addBar(bar2);

        assertEquals(2, series.getBarCount());

        assertEquals(doubleNumFactory, series.numFactory());
        assertEquals(doubleNumFactory, bar1.getClosePrice().getNumFactory());
        assertEquals(doubleNumFactory, bar2.getClosePrice().getNumFactory());
    }

    @Test
    public void testWithBeginIndexPreservesAbsoluteIndexesAndSubSeriesOffset() {
        final NumFactory factory = DoubleNumFactory.getInstance();
        final Duration duration = Duration.ofMinutes(1);
        final Instant firstEnd = Instant.parse("2026-01-01T00:01:00Z");
        final var bars = new ArrayList<Bar>();
        for (int i = 0; i < 4; i++) {
            bars.add(new TimeBarBuilder(factory).timePeriod(duration)
                    .endTime(firstEnd.plus(duration.multipliedBy(i)))
                    .closePrice(100 + i)
                    .build());
        }

        BaseBarSeries series = new BaseBarSeriesBuilder().withBars(bars).withBeginIndex(50).build();
        BarSeries subSeries = series.getSubSeries(51, 54);
        BarSeries clampedSubSeries = series.getSubSeries(0, 52);

        assertEquals(50, series.getBeginIndex());
        assertEquals(53, series.getEndIndex());
        assertEquals(50, series.getRemovedBarsCount());
        assertEquals(51, subSeries.getBeginIndex());
        assertEquals(53, subSeries.getEndIndex());
        assertEquals(series.getBar(51), subSeries.getBar(51));
        assertEquals(50, clampedSubSeries.getBeginIndex());
        assertEquals(51, clampedSubSeries.getEndIndex());
        assertEquals(series.getBar(50), clampedSubSeries.getBar(50));
    }

    @Test
    public void testWithBeginIndexSupportsIntegerMaximumWithoutWrapping() {
        final NumFactory factory = DoubleNumFactory.getInstance();
        final Bar first = new TimeBarBuilder(factory).timePeriod(Duration.ofMinutes(1))
                .endTime(Instant.parse("2026-01-01T00:01:00Z"))
                .closePrice(1)
                .build();
        final Bar second = new TimeBarBuilder(factory).timePeriod(Duration.ofMinutes(1))
                .endTime(Instant.parse("2026-01-01T00:02:00Z"))
                .closePrice(2)
                .build();

        BaseBarSeries series = new BaseBarSeriesBuilder().withBars(List.of(first))
                .withBeginIndex(Integer.MAX_VALUE)
                .build();

        assertEquals(Integer.MAX_VALUE, series.getBeginIndex());
        assertEquals(Integer.MAX_VALUE, series.getEndIndex());
        assertThrows(ArithmeticException.class, () -> series.addBar(second));
        assertEquals(1, series.getBarCount());
        assertThrows(ArithmeticException.class,
                () -> new BaseBarSeriesBuilder().withBars(List.of(first, second))
                        .withBeginIndex(Integer.MAX_VALUE)
                        .build());
    }

    @Test
    public void testSubSeriesOfSeriesEndingAtIntegerMaximumDoesNotWrap() {
        final NumFactory factory = DoubleNumFactory.getInstance();
        final Bar first = new TimeBarBuilder(factory).timePeriod(Duration.ofMinutes(1))
                .endTime(Instant.parse("2026-01-01T00:01:00Z"))
                .closePrice(1)
                .build();
        final Bar second = new TimeBarBuilder(factory).timePeriod(Duration.ofMinutes(1))
                .endTime(Instant.parse("2026-01-01T00:02:00Z"))
                .closePrice(2)
                .build();
        BaseBarSeries series = new BaseBarSeriesBuilder().withBars(List.of(first, second))
                .withBeginIndex(Integer.MAX_VALUE - 1)
                .build();
        ConcurrentBarSeries concurrent = new ConcurrentBarSeriesBuilder().withBars(List.of(first, second))
                .withNumFactory(factory)
                .withBeginIndex(Integer.MAX_VALUE - 1)
                .build();

        BarSeries head = series.getSubSeries(Integer.MAX_VALUE - 1, Integer.MAX_VALUE);
        BarSeries concurrentHead = concurrent.getSubSeries(Integer.MAX_VALUE - 1, Integer.MAX_VALUE);

        assertEquals(1, head.getBarCount());
        assertEquals(Integer.MAX_VALUE - 1, head.getBeginIndex());
        assertSame(first, head.getBar(Integer.MAX_VALUE - 1));
        assertEquals(1, concurrentHead.getBarCount());
        assertEquals(Integer.MAX_VALUE - 1, concurrentHead.getBeginIndex());
    }

    @Test
    public void testWithBeginIndexRejectsNegativeValues() {
        assertThrows(IllegalArgumentException.class, () -> new BaseBarSeriesBuilder().withBeginIndex(-1));
    }

    @Test
    public void testClearRestoredSeriesResetsInitialIndex() {
        List<Bar> bars = List.of(new TimeBarBuilder(DoubleNumFactory.getInstance()).timePeriod(Duration.ofMinutes(1))
                .endTime(Instant.parse("2026-01-01T00:01:00Z"))
                .closePrice(1)
                .build());
        BaseBarSeries series = new BaseBarSeriesBuilder().withBars(bars).withBeginIndex(40).withMaxBarCount(10).build();

        series.clear();
        series.addBar(new TimeBarBuilder(series.numFactory()).timePeriod(Duration.ofMinutes(1))
                .endTime(Instant.parse("2026-01-01T00:02:00Z"))
                .closePrice(2)
                .build());

        assertEquals(0, series.getBeginIndex());
        assertEquals(0, series.getEndIndex());
        assertEquals(10, series.getMaximumBarCount());
    }

    @Test
    public void testWithBarsCopiesInputList() {
        NumFactory doubleNumFactory = DoubleNumFactory.getInstance();
        Instant beginTime = Instant.parse("2014-06-25T00:00:00Z");
        Instant endTime = Instant.parse("2014-06-25T01:00:00Z");
        Duration duration = Duration.between(beginTime, endTime);
        Bar bar = new TimeBarBuilder(doubleNumFactory).timePeriod(duration)
                .endTime(endTime)
                .openPrice(BigDecimal.valueOf(101.0))
                .highPrice(BigDecimal.valueOf(103))
                .lowPrice(BigDecimal.valueOf(100))
                .closePrice(BigDecimal.valueOf(102))
                .trades(4)
                .volume(BigDecimal.valueOf(40))
                .amount(BigDecimal.valueOf(4020))
                .build();
        ArrayList<Bar> bars = new ArrayList<>();
        bars.add(bar);

        BaseBarSeriesBuilder builder = new BaseBarSeriesBuilder().withBars(bars);
        bars.clear();
        BaseBarSeries series = builder.build();

        assertEquals(1, series.getBarCount());
        assertEquals(bar, series.getBar(0));
    }

    @Test
    @SuppressWarnings("unused")
    public void testBuildWithBarsAndWithNumFactory() {
        assertThrows(IllegalArgumentException.class, () -> {

            // 当我们创建一个带有预定义 K 线序列时，需要确保该序列的 NumFactory 和 K 线的 NumFactory 保持一致。

            final NumFactory doubleNumFactory = DoubleNumFactory.getInstance();
            final NumFactory decimalNumFactory = DecimalNumFactory.getInstance();

            final Instant beginTime = Instant.parse("2014-06-25T00:00:00Z");
            final Instant endTime = Instant.parse("2014-06-25T01:00:00Z");
            final Duration duration = Duration.between(beginTime, endTime);

            // 我们构建以 DoubleNumFactory 为开头的 K 线图
            final var bar1 = new TimeBarBuilder(doubleNumFactory).timePeriod(duration)
                    .endTime(endTime)
                    .openPrice(BigDecimal.valueOf(101.0))
                    .highPrice(BigDecimal.valueOf(103))
                    .lowPrice(BigDecimal.valueOf(100))
                    .closePrice(BigDecimal.valueOf(102))
                    .trades(4)
                    .volume(BigDecimal.valueOf(40))
                    .amount(BigDecimal.valueOf(4020))
                    .build();

            final var bars = new ArrayList<Bar>();
            bars.add(bar1);

            // 用户明确将 DecimalNumFactory 分配给该系列，但 K 线却使用 DoubleNumFactory，因此会抛出异常。
            final var series = new BaseBarSeriesBuilder().withNumFactory(decimalNumFactory).withBars(bars).build();
        });
    }

    @Test
    @SuppressWarnings("unused")
    public void testBuildWithBarsWithDifferentNumFactory() {
        assertThrows(IllegalArgumentException.class, () -> {

            // 当我们创建具有预定义 K 线序列时，需要确保所有 K 线的 NumFactory 值相同。

            final NumFactory doubleNumFactory = DoubleNumFactory.getInstance();
            final NumFactory decimalNumFactory = DecimalNumFactory.getInstance();

            final Instant beginTime = Instant.parse("2014-06-25T00:00:00Z");
            final Instant endTime = Instant.parse("2014-06-25T01:00:00Z");
            final Duration duration = Duration.between(beginTime, endTime);

            // 我们构建以 DoubleNumFactory 为开头的 K 线图
            final var bar1 = new TimeBarBuilder(doubleNumFactory).timePeriod(duration)
                    .endTime(endTime)
                    .openPrice(BigDecimal.valueOf(101.0))
                    .highPrice(BigDecimal.valueOf(103))
                    .lowPrice(BigDecimal.valueOf(100))
                    .closePrice(BigDecimal.valueOf(102))
                    .trades(4)
                    .volume(BigDecimal.valueOf(40))
                    .amount(BigDecimal.valueOf(4020))
                    .build();

            // 我们构建以 DecimalNumFactory 为开头的 K 线图
            final var bar2 = new TimeBarBuilder(decimalNumFactory).timePeriod(duration)
                    .endTime(endTime)
                    .openPrice(BigDecimal.valueOf(101.0))
                    .highPrice(BigDecimal.valueOf(103))
                    .lowPrice(BigDecimal.valueOf(100))
                    .closePrice(BigDecimal.valueOf(102))
                    .trades(4)
                    .volume(BigDecimal.valueOf(40))
                    .amount(BigDecimal.valueOf(4020))
                    .build();

            final var bars = new ArrayList<Bar>();
            bars.add(bar1);
            bars.add(bar2);

            // bar1 和 bar2 的 numFactories 不同，因此会抛出异常。
            final var series = new BaseBarSeriesBuilder().withBars(bars).build();
        });
    }
}
