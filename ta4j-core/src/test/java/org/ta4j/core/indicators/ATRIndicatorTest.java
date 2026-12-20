/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.ExternalIndicatorTest;
import org.ta4j.core.Indicator;
import org.ta4j.core.TestUtils;
import org.ta4j.core.TraceTestLogger;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.helpers.TRIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class ATRIndicatorTest extends AbstractIndicatorTest<BarSeries, Num> {

    private final ExternalIndicatorTest xls;

    public ATRIndicatorTest(NumFactory numFactory) {
        super((data, params) -> new ATRIndicator(data, (int) params[0]), numFactory);
        xls = new XLSIndicatorTest(this.getClass(), "ATR.xls", 7, numFactory);
    }

    @Test
    public void periodFourteenContinuesOnAWindowShorterThanWarmUp() {
        BarSeries moving = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        moving.setMaximumBarCount(4);
        BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        ATRIndicator indicator = new ATRIndicator(moving, 14);
        ATRIndicator reference = new ATRIndicator(unbounded, 14);
        TraceTestLogger capture = new TraceTestLogger();
        capture.open();
        try {
            for (int index = 0; index <= 20; index++) {
                int close = index < 14 ? 100 + index : index == 14 ? 109 : index == 15 ? 111 : 94 + index;
                moving.barBuilder().closePrice(close).highPrice(close + 1).lowPrice(close - 1).add();
                unbounded.barBuilder().closePrice(close).highPrice(close + 1).lowPrice(close - 1).add();
                Num actual = indicator.getValue(index);
                Num expected = reference.getValue(index);
                if (index < 14) {
                    assertTrue(actual.isNaN());
                } else {
                    assertNumEquals(expected, actual);
                }
                if (index == 14) {
                    assertNumEquals(5, actual);
                } else if (index == 15) {
                    assertNumEquals(34d / 7, actual);
                } else if (index == 16) {
                    assertNumEquals(228d / 49, actual);
                }
            }
        } finally {
            capture.close();
        }
    }

    @Test
    public void testDummy() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        var now = Instant.now();
        series.addBar(series.barBuilder()
                .endTime(now.minusSeconds(5))
                .openPrice(8)
                .closePrice(12)
                .highPrice(15)
                .lowPrice(8)
                .amount(0)
                .volume(0)
                .build());
        series.barBuilder()
                .endTime(now.minusSeconds(4))
                .openPrice(6)
                .closePrice(8)
                .highPrice(11)
                .lowPrice(6)
                .volume(0)
                .amount(0)
                .trades(0)
                .add();
        series.barBuilder()
                .endTime(now.minusSeconds(3))
                .openPrice(14)
                .closePrice(15)
                .highPrice(17)
                .lowPrice(14)
                .volume(0)
                .amount(0)
                .trades(0)
                .add();
        series.barBuilder()
                .endTime(now.minusSeconds(2))
                .openPrice(14)
                .closePrice(15)
                .highPrice(17)
                .lowPrice(14)
                .volume(0)
                .amount(0)
                .trades(0)
                .add();
        series.barBuilder()
                .endTime(now.minusSeconds(1))
                .openPrice(0)
                .closePrice(0)
                .highPrice(0)
                .lowPrice(0)
                .volume(0)
                .amount(0)
                .trades(0)
                .add();
        Indicator<Num> indicator = getIndicator(series, 3);

        // 当 barCount=3 时，不稳定期为 3，因此索引 0、1、2 的返回值分别为 NaN
        assertTrue(Double.isNaN(indicator.getValue(0).doubleValue()));
        assertTrue(Double.isNaN(indicator.getValue(1).doubleValue()));
        assertTrue(Double.isNaN(indicator.getValue(2).doubleValue()));

        // 索引 3 是不稳定期后的第一个有效值——初始值等于当前 TR 值
        // TR 在索引 3 处的值为 max(15-14, |15-15|, |15-15|) = 1，但我们需要检查实际值
        // TR 值
        Num value3 = indicator.getValue(3);
        assertFalse(Double.isNaN(value3.doubleValue()));

        // 索引 4 应继续正常的 MMA 计算
        assertEquals(15d / 3 + (1 - 1d / 3) * value3.doubleValue(), indicator.getValue(4).doubleValue(),
                TestUtils.GENERAL_OFFSET);
    }

    @Test
    public void testXls() throws Exception {
        BarSeries xlsSeries = xls.getSeries();
        Indicator<Num> indicator;

        indicator = getIndicator(xlsSeries, 1);
        // 当 barCount=1 时，不稳定期为 1，因此索引 0 返回的值将等于
        // NaN。不稳定期后的初始值将等于当前趋势值，因此这些值与用旧方式计算得到的外部数据会有所不同。只需检查最终值，它应该会收敛。
        assertEquals(4.8, indicator.getValue(indicator.getBarSeries().getEndIndex()).doubleValue(),
                TestUtils.GENERAL_OFFSET);

        indicator = getIndicator(xlsSeries, 3);
        // 当 barCount=3 时，不稳定期为 3，因此索引 0-2 在不稳定期后的返回值最初会有所不同，但最终应趋于一致。只需检查结束值即可。
        assertEquals(7.4225, indicator.getValue(indicator.getBarSeries().getEndIndex()).doubleValue(),
                TestUtils.GENERAL_OFFSET);

        indicator = getIndicator(xlsSeries, 13);
        // 当 barCount=13 时，不稳定期为 13，因此索引 0-12 在不稳定期后的返回值最初会有所不同，但最终应趋于一致。只需检查结束值即可。
        assertEquals(8.8082, indicator.getValue(indicator.getBarSeries().getEndIndex()).doubleValue(),
                TestUtils.GENERAL_OFFSET);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void serializationRoundTrip() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withDefaultData().build();
        ATRIndicator indicator = new ATRIndicator(series, 5);

        String json = indicator.toJson();
        Indicator<Num> restored = (Indicator<Num>) Indicator.fromJson(series, json);

        assertEquals(indicator.toDescriptor(), restored.toDescriptor());
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            assertNumEquals(indicator.getValue(i), restored.getValue(i));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void customTrueRangeSerializationRoundTripPreservesSource() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().openPrice(8).closePrice(12).highPrice(15).lowPrice(8).add();
        series.barBuilder().openPrice(6).closePrice(8).highPrice(11).lowPrice(6).add();
        series.barBuilder().openPrice(14).closePrice(15).highPrice(17).lowPrice(14).add();
        series.barBuilder().openPrice(15).closePrice(16).highPrice(18).lowPrice(15).add();
        series.barBuilder().openPrice(13).closePrice(14).highPrice(17).lowPrice(13).add();
        series.barBuilder().openPrice(16).closePrice(18).highPrice(19).lowPrice(16).add();
        Indicator<Num> delayedClose = new SMAIndicator(new ClosePriceIndicator(series), 2);
        TRIndicator trueRange = new TRIndicator(new HighPriceIndicator(series), new LowPriceIndicator(series),
                delayedClose);
        ATRIndicator indicator = new ATRIndicator(trueRange, 3);
        ATRIndicator defaultIndicator = new ATRIndicator(series, 3);

        String json = indicator.toJson();
        Indicator<Num> restored = (Indicator<Num>) Indicator.fromJson(series, json);

        assertFalse(indicator.getValue(5).isEqual(defaultIndicator.getValue(5)));
        assertEquals(indicator.toDescriptor(), restored.toDescriptor());
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            assertNumEquals(indicator.getValue(i), restored.getValue(i));
        }
    }

    @Test
    public void getTRIndicatorReturnsIndependentHelper() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withDefaultData().build();
        ATRIndicator indicator = new ATRIndicator(series, 3);

        TRIndicator first = indicator.getTRIndicator();
        TRIndicator second = indicator.getTRIndicator();

        assertNotSame(first, second);
        assertTrue(IndicatorUtils.isSameSeries(series, first.getBarSeries()));
        assertNumEquals(first.getValue(series.getEndIndex()), second.getValue(series.getEndIndex()));
    }

    @Test
    public void customTrueRangeUnstableBarsAreRetained() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().openPrice(8).closePrice(12).highPrice(15).lowPrice(8).add();
        series.barBuilder().openPrice(6).closePrice(8).highPrice(11).lowPrice(6).add();
        series.barBuilder().openPrice(14).closePrice(15).highPrice(17).lowPrice(14).add();
        series.barBuilder().openPrice(15).closePrice(16).highPrice(18).lowPrice(15).add();
        series.barBuilder().openPrice(13).closePrice(14).highPrice(17).lowPrice(13).add();
        series.barBuilder().openPrice(16).closePrice(18).highPrice(19).lowPrice(16).add();
        Indicator<Num> delayedClose = new SMAIndicator(new ClosePriceIndicator(series), 2);
        TRIndicator trueRange = new TRIndicator(new HighPriceIndicator(series), new LowPriceIndicator(series),
                delayedClose);

        ATRIndicator indicator = new ATRIndicator(trueRange, 3);

        assertEquals(5, indicator.getCountOfUnstableBars());
        assertTrue(Num.isNaNOrNull(indicator.getValue(4)));
        assertFalse(Num.isNaNOrNull(indicator.getValue(5)));
    }

    @Test
    public void headAdvanceKeepsAverageTrueRangeChainWhileFreshIndicatorReseedsAtRetainedHead() {
        // 保留的平均真实波幅包含全部历史数据（#1666）：窗口起点前移会保留这些数据，而不是从第一个被保留的 K 线开始重建。
        // 只有没有缓存的前身指标的指标，在头部重新播种，此时第一个保留的真实波幅会失去之前的收盘价。
        BarSeries series = steppedSeries();
        BarSeries unbounded = steppedSeries();
        ATRIndicator atr = new ATRIndicator(series, 2);
        atr.getValue(5);

        series.setMaximumBarCount(3);
        assertEquals(3, series.getBeginIndex());

        ATRIndicator reference = new ATRIndicator(unbounded, 2);
        for (int i = 3; i <= 5; i++) {
            assertNumEquals(reference.getValue(i), atr.getValue(i));
        }
        assertNumEquals(10, atr.getValue(3));

        ATRIndicator fresh = new ATRIndicator(series, 2);
        assertTrue(fresh.getValue(3).isNaN());
        assertTrue(fresh.getValue(4).isNaN());
        assertNumEquals(10, fresh.getValue(5));
    }

    private BarSeries steppedSeries() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i <= 5; i++) {
            int price = i * 10;
            series.barBuilder().openPrice(price).closePrice(price).highPrice(price).lowPrice(price - 3).add();
        }
        return series;
    }

    @Test
    public void headAdvanceContinuesChainAboveItsOwnUnstableFloor() {
        // 交替的真实波幅使得平滑值能够反映链条起始的位置。在窗口起点前移之后，追加的 K
        // 线必须扩展由保留的完整历史链（与无限制序列相匹配），而不是从保留的头部重建的链。
        BarSeries series = alternatingSeries(19);
        BarSeries unbounded = alternatingSeries(19);
        ATRIndicator atr = new ATRIndicator(series, 2);
        atr.getValue(19);

        series.setMaximumBarCount(6);
        assertEquals(14, series.getBeginIndex());
        addAlternatingBar(series, 20);
        addAlternatingBar(unbounded, 20);

        ATRIndicator reference = new ATRIndicator(unbounded, 2);
        ATRIndicator fresh = new ATRIndicator(series, 2);
        for (int i = 15; i <= 20; i++) {
            assertNumEquals(reference.getValue(i), atr.getValue(i));
        }
        // 一个新的指标种子位于保留的头部（第 15 根线），并从那里开始升温，因此第 17 根线时该指标的第一个稳定值是该根线的真实波幅。
        assertNumEquals(17, fresh.getValue(17));
        assertFalse(atr.getValue(17).isEqual(fresh.getValue(17)));
    }

    private BarSeries alternatingSeries(int lastIndex) {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i <= lastIndex; i++) {
            addAlternatingBar(series, i);
        }
        return series;
    }

    private static void addAlternatingBar(BarSeries series, int i) {
        int closePrice = i * 10 + 5 * (i % 2);
        series.barBuilder()
                .openPrice(closePrice)
                .closePrice(closePrice)
                .highPrice(closePrice + 2)
                .lowPrice(closePrice - 2)
                .add();
    }
}
