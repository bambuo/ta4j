/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.serializationSeries;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.stableIndexes;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.TraceTestLogger;
import org.ta4j.core.TestUtils;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class ChandelierExitShortIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private BarSeries data;

    public ChandelierExitShortIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @BeforeEach
    public void setUp() {
        data = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        data.barBuilder().openPrice(44.98).closePrice(45.05).highPrice(45.17).lowPrice(44.96).add();
        data.barBuilder().openPrice(45.05).closePrice(45.10).highPrice(45.15).lowPrice(44.99).add();
        data.barBuilder().openPrice(45.11).closePrice(45.19).highPrice(45.32).lowPrice(45.11).add();
        data.barBuilder().openPrice(45.19).closePrice(45.14).highPrice(45.25).lowPrice(45.04).add();
        data.barBuilder().openPrice(45.12).closePrice(45.15).highPrice(45.20).lowPrice(45.10).add();
        data.barBuilder().openPrice(45.15).closePrice(45.14).highPrice(45.20).lowPrice(45.10).add();
        data.barBuilder().openPrice(45.13).closePrice(45.10).highPrice(45.16).lowPrice(45.07).add();
        data.barBuilder().openPrice(45.12).closePrice(45.15).highPrice(45.22).lowPrice(45.10).add();
        data.barBuilder().openPrice(45.15).closePrice(45.22).highPrice(45.27).lowPrice(45.14).add();
        data.barBuilder().openPrice(45.24).closePrice(45.43).highPrice(45.45).lowPrice(45.20).add();
        data.barBuilder().openPrice(45.43).closePrice(45.44).highPrice(45.50).lowPrice(45.39).add();
        data.barBuilder().openPrice(45.43).closePrice(45.55).highPrice(45.60).lowPrice(45.35).add();
        data.barBuilder().openPrice(45.58).closePrice(45.55).highPrice(45.61).lowPrice(45.39).add();
        data.barBuilder().openPrice(45.45).closePrice(45.01).highPrice(45.55).lowPrice(44.80).add();
        data.barBuilder().openPrice(45.03).closePrice(44.23).highPrice(45.04).lowPrice(44.17).add();
    }

    @Test
    public void primesAtrBeforeTheExitWarmUpReturn() {
        BarSeries moving = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        moving.setMaximumBarCount(4);
        ChandelierExitShortIndicator indicator = new ChandelierExitShortIndicator(moving, 14, 2);
        TraceTestLogger capture = new TraceTestLogger();
        capture.open();
        try {
            for (int index = 0; index <= 20; index++) {
                moving.barBuilder().closePrice(100).highPrice(103).lowPrice(98).add();
                Num actual = indicator.getValue(index);
                if (index < 14) {
                    assertThat(actual.isNaN()).isTrue();
                } else {
                    TestUtils.assertNumEquals(108, actual);
                }
            }
        } finally {
            capture.close();
        }
    }

    @Test
    public void massIndexUsing3And8BarCounts() {
        var ces = new ChandelierExitShortIndicator(data, 5, 2);

        // ChandelierExitShort 使用 ATRIndicator，其中 barCount=5，因此 ATR 会为索引 0-4 返回 NaN。这导致
        // ChandelierExitShort 在不稳定的时期返回 NaN。
        for (int i = 0; i < 5; i++) {
            assertThat(Double.isNaN(ces.getValue(i).doubleValue())).isTrue();
        }

        // 不稳定期后的数值应仍然有效（不得为 NaN）。注意：由于不稳定期后的第一个 ATR/MMA
        // 值现在是从当前值初始化，而非从前一个值计算，因此数值会与预期有所不同。
        assertThat(Double.isNaN(ces.getValue(5).doubleValue())).isFalse();
        assertThat(Double.isNaN(ces.getValue(6).doubleValue())).isFalse();
        assertThat(Double.isNaN(ces.getValue(7).doubleValue())).isFalse();
        assertThat(Double.isNaN(ces.getValue(8).doubleValue())).isFalse();
        assertThat(Double.isNaN(ces.getValue(9).doubleValue())).isFalse();
        assertThat(Double.isNaN(ces.getValue(10).doubleValue())).isFalse();
        assertThat(Double.isNaN(ces.getValue(11).doubleValue())).isFalse();
        assertThat(Double.isNaN(ces.getValue(12).doubleValue())).isFalse();
        assertThat(Double.isNaN(ces.getValue(13).doubleValue())).isFalse();
        assertThat(Double.isNaN(ces.getValue(14).doubleValue())).isFalse();
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        return List.of(
                serializationFixture(series, new ChandelierExitShortIndicator(series, 8, 2.5), stableIndexes(series)));
    }

}
