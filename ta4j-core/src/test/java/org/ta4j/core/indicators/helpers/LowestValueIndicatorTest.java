/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.ta4j.core.TestUtils.assertNumEquals;
import static org.ta4j.core.num.NaN.NaN;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class LowestValueIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private BarSeries data;

    public LowestValueIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @BeforeEach
    public void setUp() {
        data = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 3, 4, 5, 6, 4, 3, 2, 4, 3, 1)
                .build();
    }

    @Test
    public void lowestValueIndicatorUsingBarCount5UsingClosePrice() {
        LowestValueIndicator lowestValue = new LowestValueIndicator(new ClosePriceIndicator(data), 5);
        assertNumEquals("1.0", lowestValue.getValue(1));
        assertNumEquals("1.0", lowestValue.getValue(2));
        assertNumEquals("1.0", lowestValue.getValue(3));
        assertNumEquals("1.0", lowestValue.getValue(4));
        assertNumEquals("2.0", lowestValue.getValue(5));
        assertNumEquals("3.0", lowestValue.getValue(6));
        assertNumEquals("3.0", lowestValue.getValue(7));
        assertNumEquals("3.0", lowestValue.getValue(8));
        assertNumEquals("3.0", lowestValue.getValue(9));
        assertNumEquals("2.0", lowestValue.getValue(10));
        assertNumEquals("2.0", lowestValue.getValue(11));
        assertNumEquals("2.0", lowestValue.getValue(12));
    }

    @Test
    public void lowestValueIndicatorValueShouldBeEqualsToFirstDataValue() {
        LowestValueIndicator lowestValue = new LowestValueIndicator(new ClosePriceIndicator(data), 5);
        assertNumEquals("1.0", lowestValue.getValue(0));
    }

    @Test
    public void lowestValueIndicatorWhenBarCountIsGreaterThanIndex() {
        LowestValueIndicator lowestValue = new LowestValueIndicator(new ClosePriceIndicator(data), 500);
        assertNumEquals("1.0", lowestValue.getValue(12));
    }

    @Test
    public void outOfOrderEvaluation() {
        LowestValueIndicator lowestValue = new LowestValueIndicator(new ClosePriceIndicator(data), 5);
        // 在指数 10 处直接评估出局。
        assertNumEquals("2.0", lowestValue.getValue(10));
        assertNumEquals("3.0", lowestValue.getValue(6));
    }

    @Test
    public void slidingWindowEdgeCases() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10, 8, 12, 14, 15, 5).build();
        LowestValueIndicator lowestValue = new LowestValueIndicator(new ClosePriceIndicator(series), 3);

        assertNumEquals("10.0", lowestValue.getValue(0));
        assertNumEquals("8.0", lowestValue.getValue(1));
        // 索引 2: [10, 8, 12] -> 最小值 = 8（移除的元素索引 0 的值为 10，大于 prevMin 8）
        assertNumEquals("8.0", lowestValue.getValue(2));
        // 索引 3：[8, 12, 14] -> 最小值 = 8（已移除元素的索引 0 对应值应为 10，剩余）
        // 窗口包含 8)
        assertNumEquals("8.0", lowestValue.getValue(3));
        // 索引 4：[12, 14, 15] -> 最小值 = 12（已移除元素的索引 1 对应位置的实际值为 8，即 prevMin）
        // 8，重新计算）
        assertNumEquals("12.0", lowestValue.getValue(4));
        // 索引 5: [14, 15, 5] -> 最小值 = 5（当前值 5 小于 prevMin 12）
        assertNumEquals("5.0", lowestValue.getValue(5));
    }

    @Test
    public void historicalReplacementUpdatesAndExpiresExtremum() {
        var series = (BaseBarSeries) data;
        var lowest = new LowestValueIndicator(new ClosePriceIndicator(series), 4);
        for (int i = 0; i <= 3; i++) {
            lowest.getValue(i);
        }

        var original = series.getBar(1);
        series.replaceBar(1,
                series.barBuilder()
                        .timePeriod(original.getTimePeriod())
                        .endTime(original.getEndTime())
                        .openPrice(-20)
                        .highPrice(-20)
                        .lowPrice(-20)
                        .closePrice(-20)
                        .volume(original.getVolume())
                        .build());

        assertNumEquals(-20, lowest.getValue(4));
        assertNumEquals(3, lowest.getValue(5));
    }

    @Test
    public void withRemovedBars() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10, 20, 5, 8, 12, 15).build();
        series.setMaximumBarCount(4);

        LowestValueIndicator lowestValue = new LowestValueIndicator(new ClosePriceIndicator(series), 3);
        // 索引 5 的窗口为[3..5]，数值为[8, 12, 15]，最低值为 8.0
        assertNumEquals("8.0", lowestValue.getValue(series.getEndIndex()));
    }

    @Test
    public void onlyNaNValues() {
        BaseBarSeries series = new MockBarSeriesBuilder().withName("NaN test").withNumFactory(numFactory).build();
        for (long i = 0; i <= 10000; i++) {
            series.barBuilder().openPrice(NaN).closePrice(NaN).highPrice(NaN).lowPrice(NaN).add();
        }

        LowestValueIndicator lowestValue = new LowestValueIndicator(new ClosePriceIndicator(series), 5);
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            assertEquals(NaN.toString(), lowestValue.getValue(i).toString());
        }
    }

    @Test
    public void naNValuesInIntervall() {
        BaseBarSeries series = new MockBarSeriesBuilder().withName("NaN test").withNumFactory(numFactory).build();
        for (long i = 0; i <= 10; i++) {
            series.barBuilder().openPrice(NaN).closePrice(NaN).highPrice(NaN).lowPrice(NaN).add();
        }

        var lowestValue = new LowestValueIndicator(new ClosePriceIndicator(series), 2);
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            if (i % 2 != 0) {
                assertEquals(series.getBar(i - 1).getClosePrice().toString(), lowestValue.getValue(i).toString());
            } else
                assertEquals(series.getBar(Math.max(0, i - 1)).getClosePrice().toString(),
                        lowestValue.getValue(i).toString());
        }
    }
}
