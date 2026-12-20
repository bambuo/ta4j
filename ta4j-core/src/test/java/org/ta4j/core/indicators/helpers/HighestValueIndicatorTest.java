/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.ta4j.core.TestUtils.assertNumEquals;
import static org.ta4j.core.num.NaN.NaN;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class HighestValueIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private BarSeries data;

    public HighestValueIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @BeforeEach
    public void setUp() {
        data = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 3, 4, 5, 6, 4, 3, 3, 4, 3, 2)
                .build();
    }

    @Test
    public void highestValueUsingBarCount5UsingClosePrice() {
        var highestValue = new HighestValueIndicator(new ClosePriceIndicator(data), 5);

        assertNumEquals("4.0", highestValue.getValue(4));
        assertNumEquals("4.0", highestValue.getValue(5));
        assertNumEquals("5.0", highestValue.getValue(6));
        assertNumEquals("6.0", highestValue.getValue(7));
        assertNumEquals("6.0", highestValue.getValue(8));
        assertNumEquals("6.0", highestValue.getValue(9));
        assertNumEquals("6.0", highestValue.getValue(10));
        assertNumEquals("6.0", highestValue.getValue(11));
        assertNumEquals("4.0", highestValue.getValue(12));
    }

    @Test
    public void firstHighestValueIndicatorValueShouldBeEqualsToFirstDataValue() {
        var highestValue = new HighestValueIndicator(new ClosePriceIndicator(data), 5);
        assertNumEquals("1.0", highestValue.getValue(0));
    }

    @Test
    public void highestValueIndicatorWhenBarCountIsGreaterThanIndex() {
        var highestValue = new HighestValueIndicator(new ClosePriceIndicator(data), 500);
        assertNumEquals("6.0", highestValue.getValue(12));
    }

    @Test
    public void outOfOrderEvaluation() {
        HighestValueIndicator highestValue = new HighestValueIndicator(new ClosePriceIndicator(data), 5);
        // 在指数 10 处直接评估出局。
        assertNumEquals("6.0", highestValue.getValue(10));
        assertNumEquals("5.0", highestValue.getValue(6));
    }

    @Test
    public void slidingWindowEdgeCases() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(5, 12, 8, 6, 4, 20).build();
        HighestValueIndicator highestValue = new HighestValueIndicator(new ClosePriceIndicator(series), 3);

        assertNumEquals("5.0", highestValue.getValue(0));
        assertNumEquals("12.0", highestValue.getValue(1));
        // 索引 2：[5, 12, 8] -> 最大值 = 12
        assertNumEquals("12.0", highestValue.getValue(2));
        // 索引 3: [12, 8, 6] -> 最大值 = 12（已丢弃的元素索引 0 对应的值为 5，小于 prevMax 12）
        assertNumEquals("12.0", highestValue.getValue(3));
        // 索引 4：[8, 6, 4] -> 最大值 = 8（已删除元素的索引 1 对应 12 == prevMax 12，
        // 重新计算)
        assertNumEquals("8.0", highestValue.getValue(4));
        // 索引 5: [6, 4, 20] -> 最大值 = 20 (当前值 20 大于 prevMax 8)
        assertNumEquals("20.0", highestValue.getValue(5));
    }

    @Test
    public void historicalReplacementUpdatesAndExpiresExtremum() {
        var series = (BaseBarSeries) data;
        var highest = new HighestValueIndicator(new ClosePriceIndicator(series), 4);
        for (int i = 0; i <= 3; i++) {
            highest.getValue(i);
        }

        var original = series.getBar(1);
        series.replaceBar(1,
                series.barBuilder()
                        .timePeriod(original.getTimePeriod())
                        .endTime(original.getEndTime())
                        .openPrice(20)
                        .highPrice(20)
                        .lowPrice(20)
                        .closePrice(20)
                        .volume(original.getVolume())
                        .build());

        assertNumEquals(20, highest.getValue(4));
        assertNumEquals(4, highest.getValue(5));
    }

    @Test
    public void withRemovedBars() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10, 20, 5, 8, 12, 15).build();
        series.setMaximumBarCount(4);

        HighestValueIndicator highestValue = new HighestValueIndicator(new ClosePriceIndicator(series), 3);
        assertNumEquals("15.0", highestValue.getValue(series.getEndIndex()));
    }

    @Test
    public void onlyNaNValues() {
        var series = new MockBarSeriesBuilder().withName("NaN test").build();
        var now = Instant.now();
        for (long i = 0; i <= 10000; i++) {
            series.barBuilder()
                    .endTime(now.plus(Duration.ofDays(i)))
                    .openPrice(NaN)
                    .closePrice(NaN)
                    .highPrice(NaN)
                    .lowPrice(NaN)
                    .volume(NaN)
                    .add();
        }

        var highestValue = new HighestValueIndicator(new ClosePriceIndicator(series), 5);
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            assertEquals(NaN.toString(), highestValue.getValue(i).toString());
        }
    }

    @Test
    public void naNValuesInIntervall() {
        var series = new MockBarSeriesBuilder().withName("NaN test").build();
        var now = Instant.now();
        for (long i = 0; i <= 10; i++) { // (0, NaN, 2, NaN, 3, NaN, 4, NaN, 5, ...)
            Num closePrice = i % 2 == 0 ? series.numFactory().numOf(i) : NaN;
            series.barBuilder()
                    .endTime(now.plus(Duration.ofDays(i)))
                    .openPrice(NaN)
                    .closePrice(closePrice)
                    .highPrice(NaN)
                    .lowPrice(NaN)
                    .volume(NaN)
                    .add();
        }

        HighestValueIndicator highestValue = new HighestValueIndicator(new ClosePriceIndicator(series), 2);

        // 索引是（index, index-1）中最大的一个
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            if (i % 2 != 0) // current 为 NaN，取前一次的数值作为最高值
                assertEquals(series.getBar(i - 1).getClosePrice().toString(), highestValue.getValue(i).toString());
            else // 当前值不是 NaN，而是前一个值，取当前值
                assertEquals(series.getBar(i).getClosePrice().toString(), highestValue.getValue(i).toString());
        }
    }
}
