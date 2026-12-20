/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.regime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.ta4j.core.indicators.regime.RegimeTestSeries.assertClose;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class EfficiencyDecayIndicatorTest extends AbstractIndicatorTest<EfficiencyDecayIndicator, Num> {

    public EfficiencyDecayIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    /**
     * 上升趋势中，K 线为+1（1 到 20 号位置），然后出现+1/-0.5 的波动（21 到 30 号位置），之后是明显的下降趋势，K 线为-1（31 到
     * 45 号位置）。
     */
    private static double[] trendChopReversal() {
        double[] prices = new double[46];
        prices[0] = 100;
        for (int i = 1; i < prices.length; i++) {
            double move = i <= 20 ? 1 : i <= 30 ? (i % 2 == 1 ? 1 : -0.5) : -1;
            prices[i] = prices[i - 1] + move;
        }
        return prices;
    }

    @Test
    public void cleanTrendHasNoDecayAndChopDecaysAgainstThePeak() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(trendChopReversal()).build();
        EfficiencyDecayIndicator decay = new EfficiencyDecayIndicator(new ClosePriceIndicator(series), 5);

        assertThat(decay.getCountOfUnstableBars()).isEqualTo(5);
        assertThat(decay.getValue(4).isNaN()).isTrue();
        assertClose(0, decay.getValue(5), 1e-12);
        assertClose(0, decay.getValue(20), 1e-12);
        // K 线 25 个窗口的变动：+1 -0.5 +1 -0.5 +1 -> 异常值 = 2 / 4。
        assertClose(0.5, decay.efficiencyRatio(25), 1e-12);
        assertClose(1, decay.peakEfficiencyRatio(25), 1e-12);
        assertClose(0.5, decay.getValue(25), 1e-12);
        // K 线 26 条数据的变化： -0.5 +1 -0.5 +1 -0.5 -> 极差 = 0.5 / 3.5。
        assertClose(1 - 1.0 / 7, decay.getValue(26), 1e-12);
    }

    @Test
    public void directionFlipRestartsThePeak() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(trendChopReversal()).build();
        EfficiencyDecayIndicator decay = new EfficiencyDecayIndicator(new ClosePriceIndicator(series), 5);

        // 第 31 根 K 线在类似于第 26 根 K 线的位置收盘：没有方向，因此数值无法确定。
        assertThat(decay.getValue(31).isNaN()).isTrue();
        // 从第 32 根 K 线开始，5 根 K 线的变化是向下的：一个新的趋势的峰值就始于此处。
        assertClose(0, decay.getValue(32), 1e-12);
        assertClose(0, decay.getValue(40), 1e-12);
        assertClose(1, decay.peakEfficiencyRatio(40), 1e-12);
    }

    @Test
    public void undefinedPriceIsNaNWhileInTheWindowAndThePeakRestartsAfterIt() {
        // 清洁趋势为+1，持续到第 19 条线，第 20 条线是一个未定义的线，然后是+1/-0.5 的波动。
        double[] closes = new double[36];
        closes[0] = 100;
        for (int i = 1; i < 20; i++) {
            closes[i] = closes[i - 1] + 1;
        }
        closes[20] = Double.NaN;
        closes[21] = 121;
        for (int i = 22; i < closes.length; i++) {
            closes[i] = closes[i - 1] + (i % 2 == 0 ? 1 : -0.5);
        }
        BarSeries series = RegimeTestSeries.fromCloses(numFactory, closes);
        EfficiencyDecayIndicator decay = new EfficiencyDecayIndicator(new ClosePriceIndicator(series), 5);

        assertClose(0, decay.getValue(19), 1e-12);
        for (int i = 20; i <= 25; i++) {
            assertThat(decay.getValue(i).isNaN()).as("NaN at %s", i).isTrue();
        }
        // K 线第 26 条窗口的移动：+1 -0.5 +1 -0.5 +1 -> 异常值=0.5。1 的缺口前峰值
        // 被忽略了，因此新的周期从自身的峰值开始。
        assertClose(0.5, decay.peakEfficiencyRatio(26), 1e-12);
        assertClose(0, decay.getValue(26), 1e-12);
        // K 线 27 的窗口移动： -0.5 +1 -0.5 +1 -0.5 -> 收益率为 1/7，对比 0.5 的峰值。
        assertClose(1 - 2.0 / 7, decay.getValue(27), 1e-12);
    }

    @Test
    public void boundedSeriesCarriesThePeakAcrossHeadAdvances() {
        double[] closes = trendChopReversal();
        BarSeries unboundedSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(closes).build();
        EfficiencyDecayIndicator unbounded = new EfficiencyDecayIndicator(new ClosePriceIndicator(unboundedSeries), 5);

        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.setMaximumBarCount(6);
        EfficiencyDecayIndicator bounded = new EfficiencyDecayIndicator(new ClosePriceIndicator(series), 5);
        for (int i = 0; i < closes.length; i++) {
            series.barBuilder().closePrice(closes[i]).add();
            Num expected = unbounded.getValue(i);
            Num actual = bounded.getValue(i);
            if (expected.isNaN()) {
                assertThat(actual.isNaN()).as("NaN at %s", i).isTrue();
            } else {
                assertClose(expected.doubleValue(), actual, 1e-12);
            }
        }
    }

    @Test
    public void appendingBarsNeverChangesPastValues() {
        double[] logPrices = RegimeTestSeries.cumulate(RegimeTestSeries.gaussianReturns(17L, 120, 0.01));
        RegimeTestSeries.assertNoLookAhead(logPrices, 70,
                series -> new EfficiencyDecayIndicator(new ClosePriceIndicator(series), 10));
    }

    @Test
    public void rejectsInvalidConfiguration() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
        assertThrows(IllegalArgumentException.class,
                () -> new EfficiencyDecayIndicator(new ClosePriceIndicator(series), 0));
    }

    @Test
    public void roundTripsThroughSerialization() {
        BarSeries series = IndicatorSerializationRoundTripTestSupport.serializationSeries(numFactory);
        IndicatorSerializationRoundTripTestSupport.assertIndicatorRoundTrips(series,
                new EfficiencyDecayIndicator(new ClosePriceIndicator(series), 20), 150, 159);
    }
}
