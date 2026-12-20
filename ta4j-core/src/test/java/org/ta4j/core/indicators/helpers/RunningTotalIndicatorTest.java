/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;

import java.math.MathContext;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class RunningTotalIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private BarSeries data;

    public RunningTotalIndicatorTest(NumFactory numFactory) {
        super((data, params) -> new RunningTotalIndicator(data, (int) params[0]), numFactory);
    }

    @BeforeEach
    public void setUp() {
        data = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5).build();
    }

    @Test
    public void calculate() {
        Indicator<Num> runningTotal = getIndicator(new ClosePriceIndicator(data), 3);
        double[] expected = new double[] { 1.0, 3.0, 6.0, 9.0, 12.0 };
        for (int i = 0; i < expected.length; i++) {
            assertNumEquals(expected[i], runningTotal.getValue(i));
        }
    }

    @Test
    public void recomputesAfterMidSeriesReplace() {
        BaseBarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5).build();
        RunningTotalIndicator runningTotal = new RunningTotalIndicator(new ClosePriceIndicator(series), 3);

        assertNumEquals(12, runningTotal.getValue(4));

        series.replaceBar(2, series.barBuilder().openPrice(2).highPrice(10).lowPrice(2).closePrice(10).build());
        series.addBar(series.barBuilder().openPrice(6).highPrice(6).lowPrice(6).closePrice(6).build());

        // 窗口[3..5] = 收盘价 4 + 5 + 6，不是过时的部分总和
        assertNumEquals(15, runningTotal.getValue(5));
    }

    @Test
    public void fastPathSurvivesAppendOnlyGrowth() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5).build();
        RunningTotalIndicator runningTotal = new RunningTotalIndicator(new ClosePriceIndicator(series), 3);

        assertNumEquals(9, runningTotal.getValue(3));

        series.addBar(series.barBuilder().openPrice(6).highPrice(6).lowPrice(6).closePrice(6).build());
        assertNumEquals(12, runningTotal.getValue(4));

        series.addBar(series.barBuilder().openPrice(7).highPrice(7).lowPrice(7).closePrice(7).build());
        assertNumEquals(15, runningTotal.getValue(5));
    }

    @Test
    public void fastPathExcludesEvictedBars() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3)
                .withMaxBarCount(3)
                .build();
        RunningTotalIndicator runningTotal = new RunningTotalIndicator(new ClosePriceIndicator(series), 3);

        // 使用顺序访问方式对缓存的部分和进行初始化。
        assertNumEquals(1, runningTotal.getValue(0));
        assertNumEquals(3, runningTotal.getValue(1));
        assertNumEquals(6, runningTotal.getValue(2));

        // 追加操作会移除标记为“bar 0”的 K 线，而不会干扰历史版本的记录。因此，缓存的累计值 6（仍包含被移除的 1 号 K
        // 线）不得再次被用作新窗口的基础数据。
        series.addBar(series.barBuilder().openPrice(4).highPrice(4).lowPrice(4).closePrice(4).build());
        assertNumEquals(9, runningTotal.getValue(3));
    }

    @Test
    public void anchorsAtBeginIndexAfterRemoval() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4)
                .withMaxBarCount(3)
                .build();
        RunningTotalIndicator runningTotal = new RunningTotalIndicator(new ClosePriceIndicator(series), 2);

        // 剩余的收盘价在索引 1..3 处为[2, 3, 4]
        assertNumEquals(2, runningTotal.getValue(1));
        assertNumEquals(5, runningTotal.getValue(2));
        assertNumEquals(7, runningTotal.getValue(3));
    }

    @Test
    public void rescansAtMaximumIndex() {
        assertMaximumIndexWindow(DecimalNumFactory.getInstance(new MathContext(1)), 1, 1, 1);
        assertMaximumIndexWindow(DoubleNumFactory.getInstance(), 1e16, 1, 1);
    }

    private static void assertMaximumIndexWindow(NumFactory factory, double first, double second, double third) {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(factory).withData(first, second, third).build();
        BarSeries series = new BaseBarSeriesBuilder().withNumFactory(factory)
                .withBars(source.getBarData())
                .withBeginIndex(Integer.MAX_VALUE - 2)
                .build();
        RunningTotalIndicator total = new RunningTotalIndicator(new ClosePriceIndicator(series), 2);
        assertNumEquals(2, total.getValue(Integer.MAX_VALUE));
    }

    @Test
    public void recoversWhenInvalidValueLeavesWindow() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4).build();
        FixedIndicator<Num> base = new FixedIndicator<>(series, numOf(1), NaN.NaN, numOf(3), numOf(4));
        RunningTotalIndicator runningTotal = new RunningTotalIndicator(base, 2);

        assertTrue(runningTotal.getValue(1).isNaN());
        assertTrue(runningTotal.getValue(2).isNaN());
        assertNumEquals(7, runningTotal.getValue(3));
    }

    @Test
    public void recoversSmallContributionsWhenOpposingLargeValuesCancel() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5, 6).build();
        FixedIndicator<Num> base = new FixedIndicator<>(series, numOf(1e16), numOf(1), numOf(1), numOf(-1e16),
                numOf(1e16 + 10), numOf(0));
        RunningTotalIndicator total = new RunningTotalIndicator(base, 4);

        total.getValue(3);
        assertNumEquals(12, total.getValue(4));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void serializationRoundTrip() {
        Indicator<Num> base = new ClosePriceIndicator(data);
        RunningTotalIndicator indicator = new RunningTotalIndicator(base, 3);

        String json = indicator.toJson();
        Indicator<Num> restored = (Indicator<Num>) Indicator.fromJson(data, json);

        assertEquals(indicator.toDescriptor(), restored.toDescriptor());
        for (int i = data.getBeginIndex(); i <= data.getEndIndex(); i++) {
            assertNumEquals(indicator.getValue(i), restored.getValue(i));
        }
    }

    @Test
    public void transientSourceValueDoesNotCorruptThePartialSum() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(0, 0, 0, 0, 0, 1, 0, 0)
                .build();
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        AtomicInteger transientReads = new AtomicInteger(1);
        CachedIndicator<Num> flaky = new CachedIndicator<>(series) {
            @Override
            protected Num calculate(int index) {
                if (index == 5 && transientReads.getAndDecrement() > 0) {
                    markResultTransient();
                    return NaN.NaN;
                }
                return close.getValue(index);
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        RunningTotalIndicator total = new RunningTotalIndicator(new HighestValueIndicator(flaky, 2), 1);
        RunningTotalIndicator clean = new RunningTotalIndicator(new HighestValueIndicator(close, 2), 1);

        total.getValue(4);
        total.getValue(5);

        assertNumEquals(clean.getValue(6), total.getValue(6));
        assertNumEquals(clean.getValue(5), total.getValue(5));
    }
}
