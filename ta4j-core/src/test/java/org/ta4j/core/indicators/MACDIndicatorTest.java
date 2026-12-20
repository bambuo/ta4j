/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class MACDIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    public MACDIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    private BarSeries data;

    @BeforeEach
    public void setUp() {
        data = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(37.08, 36.7, 36.11, 35.85, 35.71, 36.04, 36.41, 37.67, 38.01, 37.79, 36.83, 37.10, 38.01,
                        38.50, 38.99)
                .build();
    }

    @Test
    public void dependenciesExposeTheCalculatedAverages() {
        ClosePriceIndicator close = new ClosePriceIndicator(data);
        MACDIndicator macd = new MACDIndicator(close, 2, 3);
        assertThat(macd.getDependencies()).hasSize(2);
        EMAIndicator shortEma = (EMAIndicator) macd.getDependencies().get(0);
        EMAIndicator longEma = (EMAIndicator) macd.getDependencies().get(1);
        assertThat(shortEma.getBarCount()).isEqualTo(2);
        assertThat(longEma.getBarCount()).isEqualTo(3);
        assertThat(shortEma.getDependencies()).containsExactly(close);
        assertThat(longEma.getDependencies()).containsExactly(close);
        assertThat(macd.getValue(10)).isEqualByComparingTo(shortEma.getValue(10).minus(longEma.getValue(10)));
        assertThat(macd.getShortTermEma()).isNotSameAs(shortEma);
        assertThat(macd.getLongTermEma()).isNotSameAs(longEma);
    }

    @Test
    public void throwsErrorOnIllegalArguments() {
        assertThrows(IllegalArgumentException.class, () -> {
            new MACDIndicator(new ClosePriceIndicator(data), 10, 5);
        });
    }

    @Test
    public void macdUsingPeriod5And10() {
        var macdIndicator = new MACDIndicator(new ClosePriceIndicator(data), 5, 10);

        // MACD 不稳定期的数值为 slowPeriod（10），因此索引 0-9 的返回值应为 NaN，因为在不稳定期间，慢速的 EMA 的返回值应为 NaN
        for (int i = 0; i < 10; i++) {
            assertThat(Double.isNaN(macdIndicator.getValue(i).doubleValue())).isTrue();
        }

        // 不稳定期后的数值应仍然有效（不得为 NaN）。注意：数值会与预期不同，因为不稳定期后的第一个移动平均线现在是从当前值初始化，而不是从前的值计算而来。
        assertThat(Double.isNaN(macdIndicator.getValue(10).doubleValue())).isFalse();

        // 短 EMA 周期（周期 5）：不稳定周期为 5，因此索引 0-4 为 NaN，索引 5+为有效值
        assertThat(Double.isNaN(macdIndicator.getShortTermEma().getValue(4).doubleValue())).isTrue();
        assertThat(Double.isNaN(macdIndicator.getShortTermEma().getValue(5).doubleValue())).isFalse();

        // 长 EMA 周期（周期 10）：不稳定期为 10，因此索引 0-9 的值为 NaN，索引 10+则有效
        assertThat(Double.isNaN(macdIndicator.getLongTermEma().getValue(9).doubleValue())).isTrue();
        assertThat(Double.isNaN(macdIndicator.getLongTermEma().getValue(10).doubleValue())).isFalse();
    }

    @Test
    public void emaGettersReturnIndependentHelpers() {
        MACDIndicator macdIndicator = new MACDIndicator(new ClosePriceIndicator(data), 5, 10);

        EMAIndicator firstShort = macdIndicator.getShortTermEma();
        EMAIndicator secondShort = macdIndicator.getShortTermEma();
        EMAIndicator firstLong = macdIndicator.getLongTermEma();
        EMAIndicator secondLong = macdIndicator.getLongTermEma();

        assertThat(firstShort).isNotSameAs(secondShort);
        assertThat(firstLong).isNotSameAs(secondLong);
        assertThat(firstShort.getBarCount()).isEqualTo(5);
        assertThat(firstLong.getBarCount()).isEqualTo(10);
        assertThat(firstShort.getValue(10)).isEqualByComparingTo(secondShort.getValue(10));
        assertThat(firstLong.getValue(10)).isEqualByComparingTo(secondLong.getValue(10));
    }
}
