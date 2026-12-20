/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ta4j.core.TestUtils.assertNumEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class BandIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private BarSeries series;

    /**
     * 创建一个新的 BandIndicatorTest 实例。
     */
    public BandIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    /**
     * 初始化这些场景中使用的测试夹具。
     */
    @BeforeEach
    public void setUp() {
        series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().closePrice(10).openPrice(10).highPrice(10).lowPrice(10).volume(1).add();
        series.barBuilder().closePrice(12).openPrice(12).highPrice(12).lowPrice(12).volume(1).add();
    }

    /**
     * 验证计算上下带的范围。
     */
    @Test
    public void shouldComputeUpperAndLowerBands() {
        var middle = new ClosePriceIndicator(series);
        var width = new ConstantIndicator<>(series, numFactory.numOf("0.5"));

        var upper = new BandIndicator(middle, width, 2, BandIndicator.BandType.UPPER);
        var lower = new BandIndicator(middle, width, 2, BandIndicator.BandType.LOWER);

        assertThat(upper.getCountOfUnstableBars()).isEqualTo(0);
        assertThat(lower.getCountOfUnstableBars()).isEqualTo(0);
        assertNumEquals(11.0, upper.getValue(0));
        assertNumEquals(9.0, lower.getValue(0));
        assertNumEquals(13.0, upper.getValue(1));
        assertNumEquals(11.0, lower.getValue(1));
    }

    /**
     * 验证输入中的 NaN 会传播到结果。
     */
    @Test
    public void shouldPropagateNaNFromInputs() {
        var middle = new ClosePriceIndicator(series);
        var width = new ConstantIndicator<>(series, NaN.NaN);
        var upper = new BandIndicator(middle, width, 2, BandIndicator.BandType.UPPER);

        assertThat(upper.getValue(0).isNaN()).isTrue();
    }

    /**
     * 验证往返序列化与反序列化功能是否正常。
     */
    @Test
    public void shouldRoundTripSerializeAndDeserialize() {
        var middle = new ClosePriceIndicator(series);
        var width = new ConstantIndicator<>(series, numFactory.numOf(1));
        var upper = new BandIndicator(middle, width, 2, BandIndicator.BandType.UPPER);

        String json = upper.toJson();
        Indicator<?> restored = Indicator.fromJson(series, json);

        assertThat(restored).isInstanceOf(BandIndicator.class);
        assertThat(restored.toDescriptor()).isEqualTo(upper.toDescriptor());
        assertThat(restored.getCountOfUnstableBars()).isEqualTo(upper.getCountOfUnstableBars());
        @SuppressWarnings("unchecked")
        Indicator<Num> restoredIndicator = (Indicator<Num>) restored;
        assertThat(restoredIndicator.getValue(1)).isEqualByComparingTo(upper.getValue(1));
    }
}
