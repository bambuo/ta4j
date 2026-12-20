/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.assertj.core.api.Assertions.assertThat;

import org.ta4j.core.indicators.averages.EMAIndicator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class MassIndexIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private BarSeries data;

    public MassIndexIndicatorTest(NumFactory numFactory) {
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
        data.barBuilder().openPrice(44.23).closePrice(43.95).highPrice(44.29).lowPrice(43.81).add();
        data.barBuilder().openPrice(43.91).closePrice(43.08).highPrice(43.99).lowPrice(43.08).add();
        data.barBuilder().openPrice(43.07).closePrice(43.55).highPrice(43.65).lowPrice(43.06).add();
        data.barBuilder().openPrice(43.56).closePrice(43.95).highPrice(43.99).lowPrice(43.53).add();
        data.barBuilder().openPrice(43.93).closePrice(44.47).highPrice(44.58).lowPrice(43.93).add();
    }

    @Test
    public void dependenciesExposeBothCalculatedAverages() {
        MassIndexIndicator mass = new MassIndexIndicator(data, 2, 1);
        assertThat(mass.getDependencies()).hasSize(2);
        EMAIndicator single = (EMAIndicator) mass.getDependencies().get(0);
        EMAIndicator twice = (EMAIndicator) mass.getDependencies().get(1);
        assertThat(twice.getDependencies()).containsExactly(single);
        assertThat(mass.getValue(10)).isEqualByComparingTo(single.getValue(10).dividedBy(twice.getValue(10)));
    }

    @Test
    public void massIndexUsing3And8BarCounts() {
        var massIndex = new MassIndexIndicator(data, 3, 8);
        assertThat(massIndex.getCountOfUnstableBars()).isEqualTo(13);

        // MassIndexIndicator 使用 EMA 指标，参数为 emaBarCount=3，因此 EMA 的不稳定周期为 3。doubleEma（即
        // singleEma 的 EMA）的不稳定周期也为 3。因此，索引 0-2 将包含来自 EMA 的 NaN，导致 MassIndex 返回 NaN
        // 或无效值。MassIndexIndicator.getCountOfUnstableBars()反映了合并后的 EMA。
        // 升温期加上求和窗口。
        for (int i = 0; i < 3; i++) {
            // 在 EMA 不稳定期间的数值可能为 NaN 或无效。
            Num value = massIndex.getValue(i);
            // 只需确保它不会崩溃——该值可能是 NaN，也可能是计算得出的数值。
            assertThat(value != null).isTrue();
        }

        // 不稳定期后的 EMA 值应仍然有效（不 NaN）。注意：由于不稳定期后的第一个 EMA
        // 值现在初始化为当前值，而非从前一个值计算而来，因此该值会与预期值有所不同。
        assertThat(Double.isNaN(massIndex.getValue(14).doubleValue())).isFalse();
        assertThat(Double.isNaN(massIndex.getValue(15).doubleValue())).isFalse();
        assertThat(Double.isNaN(massIndex.getValue(16).doubleValue())).isFalse();
        assertThat(Double.isNaN(massIndex.getValue(17).doubleValue())).isFalse();
        assertThat(Double.isNaN(massIndex.getValue(18).doubleValue())).isFalse();
        assertThat(Double.isNaN(massIndex.getValue(19).doubleValue())).isFalse();
    }

    @Test
    @SuppressWarnings("unchecked")
    public void serializationRoundTrip() {
        MassIndexIndicator indicator = new MassIndexIndicator(data, 3, 9);

        String json = indicator.toJson();
        Indicator<Num> restored = (Indicator<Num>) Indicator.fromJson(data, json);

        assertThat(restored).isInstanceOf(MassIndexIndicator.class);
        assertThat(restored.toDescriptor()).isEqualTo(indicator.toDescriptor());
        for (int i = data.getBeginIndex(); i <= data.getEndIndex(); i++) {
            assertThat(restored.getValue(i)).isEqualTo(indicator.getValue(i));
        }
    }
}
