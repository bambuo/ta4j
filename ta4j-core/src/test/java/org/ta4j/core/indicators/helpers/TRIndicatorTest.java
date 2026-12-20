/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.TraceTestLogger;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class TRIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    public TRIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void startsCurrentAndLaggedRecursiveInputsBeforeWarmUpEnds() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.setMaximumBarCount(2);
        TRIndicator range = new TRIndicator(new EMAIndicator(new HighPriceIndicator(series), 3),
                new EMAIndicator(new LowPriceIndicator(series), 3),
                new EMAIndicator(new ClosePriceIndicator(series), 3));
        TraceTestLogger capture = new TraceTestLogger();
        capture.open();
        try {
            for (int index = 0; index < 12; index++) {
                series.barBuilder().highPrice(12).lowPrice(10).closePrice(11).add();
                Num value = range.getValue(index);
                if (index < 4) {
                    assertTrue(value.isNaN());
                } else {
                    assertNumEquals(2, value);
                }
            }
        } finally {
            capture.close();
        }
    }

    @Test
    public void getValue() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().openPrice(8).closePrice(12).highPrice(15).lowPrice(8).add();
        series.barBuilder().openPrice(6).closePrice(8).highPrice(11).lowPrice(6).add();
        series.barBuilder().openPrice(14).closePrice(15).highPrice(17).lowPrice(14).add();
        series.barBuilder().openPrice(14).closePrice(15).highPrice(17).lowPrice(14).add();
        series.barBuilder().openPrice(0).closePrice(0).highPrice(0).lowPrice(0).add();

        TRIndicator tr = new TRIndicator(series);

        assertNumEquals(7, tr.getValue(0));
        assertNumEquals(6, tr.getValue(1));
        assertNumEquals(9, tr.getValue(2));
        assertNumEquals(3, tr.getValue(3));
        assertNumEquals(15, tr.getValue(4));
    }

    @Test
    public void unstableBarsStartImmediatelyWhenCloseHasNoWarmup() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().openPrice(8).closePrice(12).highPrice(15).lowPrice(8).add();

        TRIndicator tr = new TRIndicator(series);

        assertEquals(0, tr.getCountOfUnstableBars());
        assertFalse(Num.isNaNOrNull(tr.getValue(0)));
    }

    @Test
    public void unstableBarsIncludeCloseIndicatorWarmupPlusLookback() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().openPrice(8).closePrice(12).highPrice(15).lowPrice(8).add();
        series.barBuilder().openPrice(6).closePrice(8).highPrice(11).lowPrice(6).add();
        series.barBuilder().openPrice(14).closePrice(15).highPrice(17).lowPrice(14).add();

        Indicator<Num> closeWithWarmup = new SMAIndicator(new ClosePriceIndicator(series), 2);
        TRIndicator tr = new TRIndicator(new HighPriceIndicator(series), new LowPriceIndicator(series),
                closeWithWarmup);

        assertEquals(closeWithWarmup.getCountOfUnstableBars() + 1, tr.getCountOfUnstableBars());
    }

    @Test
    public void calculatesFromProvidedPriceIndicators() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().openPrice(8).closePrice(12).highPrice(15).lowPrice(8).add();
        series.barBuilder().openPrice(6).closePrice(8).highPrice(11).lowPrice(6).add();
        series.barBuilder().openPrice(14).closePrice(15).highPrice(17).lowPrice(14).add();
        series.barBuilder().openPrice(14).closePrice(15).highPrice(17).lowPrice(14).add();
        series.barBuilder().openPrice(0).closePrice(0).highPrice(0).lowPrice(0).add();

        TRIndicator tr = new TRIndicator(new HighPriceIndicator(series), new LowPriceIndicator(series),
                new ClosePriceIndicator(series));

        assertNumEquals(7, tr.getValue(0));
        assertNumEquals(6, tr.getValue(1));
        assertNumEquals(9, tr.getValue(2));
        assertNumEquals(3, tr.getValue(3));
        assertNumEquals(15, tr.getValue(4));
    }

    @Test
    public void throwsForMismatchedSeries() {
        BarSeries firstSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3).build();
        BarSeries secondSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3).build();

        assertThrows(IllegalArgumentException.class, () -> new TRIndicator(new HighPriceIndicator(firstSeries),
                new LowPriceIndicator(firstSeries), new ClosePriceIndicator(secondSeries)));
    }

    @Test
    public void accountsForPreviousCloseLookbackInUnstableBars() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().openPrice(8).closePrice(12).highPrice(15).lowPrice(8).add();
        series.barBuilder().openPrice(6).closePrice(8).highPrice(11).lowPrice(6).add();
        series.barBuilder().openPrice(14).closePrice(15).highPrice(17).lowPrice(14).add();

        Indicator<Num> delayedClose = new SMAIndicator(new ClosePriceIndicator(series), 2);
        TRIndicator tr = new TRIndicator(new HighPriceIndicator(series), new LowPriceIndicator(series), delayedClose);

        assertEquals(2, tr.getCountOfUnstableBars());
        assertTrue(Num.isNaNOrNull(tr.getValue(1)));
        assertNumEquals(7, tr.getValue(2));
    }

    @Test
    public void firstRetainedValueRecomputedAfterHeadAdvance() {
        // 第一个保留索引处的真实距离是通过以下方法计算得出的：
        // 在上涨之前，先查看之前的收盘价；上涨之后，该收盘价已经消失，因此必须重新计算价格，使其只显示高点和低点，并与新的指标相匹配。
        // 具有三个单位低 K 线的平开/收市形态：每个真实区间是指 10 单位的收市涨幅，而不是 3
        // 单位的高位与低位的差距，因此在窗口起点前移后，第一个保留的真实区间必须变为
        // 高差=3，而不是之前的 10。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().openPrice(0).closePrice(0).highPrice(0).lowPrice(-3).add();
        series.barBuilder().openPrice(10).closePrice(10).highPrice(10).lowPrice(7).add();
        series.barBuilder().openPrice(20).closePrice(20).highPrice(20).lowPrice(17).add();
        series.barBuilder().openPrice(30).closePrice(30).highPrice(30).lowPrice(27).add();
        series.barBuilder().openPrice(40).closePrice(40).highPrice(40).lowPrice(37).add();
        series.barBuilder().openPrice(50).closePrice(50).highPrice(50).lowPrice(47).add();
        TRIndicator tr = new TRIndicator(series);
        assertNumEquals(10, tr.getValue(3));

        series.setMaximumBarCount(3);
        assertEquals(3, series.getBeginIndex());

        TRIndicator fresh = new TRIndicator(series);
        for (int i = 3; i <= 5; i++) {
            assertNumEquals(fresh.getValue(i), tr.getValue(i));
        }
    }
}
