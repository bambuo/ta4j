/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.serializationSeries;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.stableIndexes;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.ExternalIndicatorTest;
import org.ta4j.core.Indicator;
import org.ta4j.core.TraceTestLogger;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.ta4j.core.TestUtils.assertNumEquals;

public class StochasticRSIIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {
    private final ExternalIndicatorTest xls;
    private BarSeries data;

    public StochasticRSIIndicatorTest(NumFactory numFactory) {
        super((data, params) -> new StochasticRSIIndicator(data, (int) params[0]), numFactory);
        xls = new XLSIndicatorTest(this.getClass(), "AAPL_StochRSI.xls", 15, numFactory);
    }

    @Test
    public void xlsTest() throws Exception {
        BarSeries xlsSeries = xls.getSeries();
        Indicator<Num> xlsClose = new ClosePriceIndicator(xlsSeries);
        Indicator<Num> actualIndicator;

        actualIndicator = getIndicator(xlsClose, 14);
        assertNumEquals(52.23449323656383, actualIndicator.getValue(actualIndicator.getBarSeries().getEndIndex() - 1));
    }

    @BeforeEach
    public void setUp() {
        data = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(50.45, 50.30, 50.20, 50.15, 50.05, 50.06, 50.10, 50.08, 50.03, 50.07, 50.01, 50.14, 50.22,
                        50.43, 50.50, 50.56, 50.52, 50.70, 50.55, 50.62, 50.90, 50.82, 50.86, 51.20, 51.30, 51.10,
                        51.25, 51.35)
                .build();
    }

    @Test
    public void primesRsiWhilePreservingRetainedWindowStochasticSemantics() {
        TraceTestLogger capture = new TraceTestLogger();
        capture.open();
        try {
            BarSeries bounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            bounded.setMaximumBarCount(2);
            var actual = new StochasticRSIIndicator(bounded, 3);
            var rsi = new RSIIndicator(new ClosePriceIndicator(unbounded), 3);
            Num previous = NaN.NaN;
            for (int i = 0; i < 24; i++) {
                int close = 100 + i * (i % 2 == 0 ? 1 : -1);
                bounded.barBuilder().closePrice(close).add();
                unbounded.barBuilder().closePrice(close).add();
                Num current = rsi.getValue(i);
                Num value = actual.getValue(i);
                if (i < actual.getCountOfUnstableBars()) {
                    assertThat(value.isNaN()).isTrue();
                } else {
                    Num low = current.min(previous);
                    Num high = current.max(previous);
                    Num expected = current.minus(low).dividedBy(high.minus(low)).multipliedBy(numFactory.hundred());
                    assertThat(expected.isNaN()).isFalse();
                    assertNumEquals(expected, value);
                }
                previous = current;
            }
        } finally {
            capture.close();
        }
    }

    @Test
    public void stochasticRSI() {
        var subject = new StochasticRSIIndicator(data, 14);
        int unstableBars = subject.getCountOfUnstableBars();
        assertThat(unstableBars).isEqualTo(27);
        for (int i = 0; i < unstableBars; i++) {
            assertThat(Num.isNaNOrNull(subject.getValue(i))).isTrue();
        }

        assertThat(Num.isNaNOrNull(subject.getValue(unstableBars))).isFalse();
    }

    @Test
    public void testStochasticRSIWithClearMinMax() {
        // 测试数据：3 个周期内的 RSI 值将呈现[100, 0, 100, 0]
        data = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10, 15, 10, 15, 10, 15, 10).build();
        var subject = new StochasticRSIIndicator(data, 3);

        int unstableBars = subject.getCountOfUnstableBars();
        for (int i = 0; i < unstableBars; i++) {
            assertThat(Num.isNaNOrNull(subject.getValue(i))).isTrue();
        }
        assertThat(Num.isNaNOrNull(subject.getValue(unstableBars))).isFalse();
    }

    @Test
    public void testStochasticRSIWithEqualMinMax() {
        // 测试数据：RSI 值在 3 个周期内均保持在[100, 100, 100]。稳定的平稳区间属于中性区间，而其上升过程中的数值则保持在 NaN。
        data = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10, 20, 20, 20, 20, 20).build();
        var subject = new StochasticRSIIndicator(data, 3);

        int unstableBars = subject.getCountOfUnstableBars();
        for (int i = 0; i < unstableBars; i++) {
            assertThat(Num.isNaNOrNull(subject.getValue(i))).isTrue();
        }
        for (int i = unstableBars; i < data.getBarCount(); i++) {
            assertThat(subject.getValue(i)).isEqualByComparingTo(numFactory.zero());
        }
    }

    @Test
    public void testCalculateReturnsNaNForIndicesWithinUnstablePeriod() {
        int barCount = 14;
        Indicator<Num> subject = new StochasticRSIIndicator(new ClosePriceIndicator(data), barCount);

        int unstableBars = subject.getCountOfUnstableBars();
        for (int i = 0; i < unstableBars; i++) {
            assertEquals(NaN.NaN, subject.getValue(i));
        }
    }

    @Test
    public void testGetCountOfUnstableBarsMatchesBarCount() {
        int barCount = 5;
        Indicator<Num> subject = new StochasticRSIIndicator(new RSIIndicator(new ClosePriceIndicator(data), barCount),
                barCount);

        assertEquals(barCount + barCount - 1, subject.getCountOfUnstableBars());
    }

    @Test
    public void recomputesAfterSeriesHeadAdvances() {
        // 当价格走势开始呈现平坦状态时，交替形态会使 RSI
        // 进入短期精确相等区间。零区间的延续过程会在价格上升之前就为该区间设定一个数值。在价格上升之后，低于起始点的 RSI
        // 值会使反弹区间完全平坦，因此基本情况会回到零，整个延续过程也会如此。
        // 链条必须重新构建。存活下来的部分会持续返还预先垫付的价值。
        final var closes = new double[30];
        for (int i = 0; i < 8; i++) {
            closes[i] = 10 + (i % 2);
        }
        for (int i = 8; i < closes.length; i++) {
            closes[i] = 11;
        }
        final BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(closes).build();
        final var indicator = new StochasticRSIIndicator(new ClosePriceIndicator(series), 3);

        Num before = indicator.getValue(12);
        assertThat(Num.isNaNOrNull(before)).isFalse();

        series.setMaximumBarCount(23);
        assertThat(series.getBeginIndex()).isEqualTo(7);

        Num after = indicator.getValue(12);
        assertThat(Num.isNaNOrNull(after)).isFalse();
        assertThat(after).isNotEqualByComparingTo(before);
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        ClosePriceIndicator close = new ClosePriceIndicator(series);

        return List.of(serializationFixture(series, new StochasticRSIIndicator(close, 5), stableIndexes(series)));
    }

}
