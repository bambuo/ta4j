/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.regime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.ta4j.core.indicators.regime.RegimeTestSeries.assertClose;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.DoubleNumFactory;

public class StandardizedReturnIndicatorTest {

    @Test
    public void dividesEachReturnByThePrecedingVolatility() {
        // 先出现四个正负 1%的 K 线，然后是一个 5%的剧烈波动。
        double[] logPrices = RegimeTestSeries
                .cumulate(RegimeTestSeries.concat(RegimeTestSeries.alternatingReturns(4, 0.01), new double[] { 0.05 }));
        BarSeries series = RegimeTestSeries.fromLogPrices(DoubleNumFactory.getInstance(), logPrices);
        StandardizedReturnIndicator standardized = new StandardizedReturnIndicator(new ClosePriceIndicator(series), 3);

        assertThat(standardized.getCountOfUnstableBars()).isEqualTo(4);
        assertThat(standardized.getValue(3).isNaN()).isTrue();
        assertClose(-1, standardized.getValue(4), 1e-9);
        // 这种冲击与之前 1%的波动率相比，其影响并不显著。
        assertClose(5, standardized.getValue(5), 1e-9);
    }

    @Test
    public void appendingBarsNeverChangesPastValues() {
        double[] logPrices = RegimeTestSeries.cumulate(RegimeTestSeries.gaussianReturns(37L, 100, 0.01));
        RegimeTestSeries.assertNoLookAhead(logPrices, 60,
                series -> new StandardizedReturnIndicator(new ClosePriceIndicator(series), 20));
    }

    @Test
    public void rejectsInvalidConfiguration() {
        BarSeries series = RegimeTestSeries.fromLogPrices(DoubleNumFactory.getInstance(), new double[] { 0, 0 });
        assertThrows(IllegalArgumentException.class,
                () -> new StandardizedReturnIndicator(new ClosePriceIndicator(series), 1));
    }

    @Test
    public void roundTripsThroughSerialization() {
        BarSeries series = IndicatorSerializationRoundTripTestSupport
                .serializationSeries(DoubleNumFactory.getInstance());
        IndicatorSerializationRoundTripTestSupport.assertIndicatorRoundTrips(series,
                new StandardizedReturnIndicator(new ClosePriceIndicator(series), 60), 150, 159);
    }
}
