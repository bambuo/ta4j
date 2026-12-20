/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.ta4j.core.num.NaN.NaN;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.supportresistance.BounceCountResistanceIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class BounceCountResistanceIndicatorTest extends AbstractIndicatorTest<BounceCountResistanceIndicator, Num> {

    /**
     * 创建一个新的 BounceCountResistanceIndicatorTest 实例。
     */
    public BounceCountResistanceIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    /**
     * 验证在反弹计数相等时，更倾向于选择更高的阻力位。
     */
    @Test
    public void shouldPreferHigherResistanceWhenBounceCountsTie() {
        BarSeries series = buildSeries(5.0, 6.0, 5.0, 7.0, 5.0);
        var indicator = new BounceCountResistanceIndicator(series, numOf(0));

        assertThat(indicator.getValue(4)).as("ties should favour higher resistance bucket")
                .isEqualByComparingTo(numOf(7));
        assertThat(indicator.getBounceIndex(4)).isEqualTo(3);
    }

    /**
     * 验证该群体的抵抗在桶大小范围内能够反弹。
     */
    @Test
    public void shouldGroupResistanceBouncesWithinBucketSize() {
        BarSeries series = buildSeries(10.0, 10.6, 10.9, 10.4, 10.8, 10.2, 10.6);
        var indicator = new BounceCountResistanceIndicator(series, numOf(0.5));

        assertThat(indicator.getValue(6).doubleValue()).as("resistance average within bucket")
                .isCloseTo(10.85, within(1e-6));
        assertThat(indicator.getBounceIndex(6)).isEqualTo(4);
    }

    /**
     * 验证在趋势开始后窗口启动时，计数是否会反弹。
     */
    @Test
    public void shouldCountBounceWhenWindowStartsAfterTrend() {
        BarSeries series = buildSeries(3.0, 4.0, 5.0, 4.0);
        var indicator = new BounceCountResistanceIndicator(new ClosePriceIndicator(series), 2, numOf(0));

        assertThat(indicator.getValue(3)).as("bounce within truncated window").isEqualByComparingTo(numOf(5));
        assertThat(indicator.getBounceIndex(3)).isEqualTo(2);
    }

    /**
     * 验证是否忽略窗口之外的反弹情况。
     */
    @Test
    public void shouldIgnoreBouncesOutsideWindow() {
        BarSeries series = buildSeries(3.0, 4.0, 3.0, 2.0);
        var indicator = new BounceCountResistanceIndicator(new ClosePriceIndicator(series), 2, numOf(0.1));

        assertThat(indicator.getValue(3)).isEqualByComparingTo(NaN);
        assertThat(indicator.getBounceIndex(3)).isEqualTo(-1);
    }

    /**
     * 验证未出现反弹时返回 NaN。
     */
    @Test
    public void shouldReturnNaNWhenNoBounceExists() {
        BarSeries series = buildSeries(4.0, 3.5, 3.0, 2.5);
        var indicator = new BounceCountResistanceIndicator(series, numOf(0.2));

        assertThat(indicator.getValue(3)).isEqualByComparingTo(NaN);
        assertThat(indicator.getBounceIndex(3)).isEqualTo(-1);
    }

    /**
     * 验证往返序列化与反序列化功能是否正常。
     */
    @Test
    public void shouldRoundTripSerializeAndDeserialize() {
        BarSeries series = buildSeries(5.0, 6.0, 5.0, 7.0, 5.0);
        var indicator = new BounceCountResistanceIndicator(series, numOf(0.1));

        String json = indicator.toJson();
        Indicator<?> restored = Indicator.fromJson(series, json);

        assertThat(restored).isInstanceOf(BounceCountResistanceIndicator.class);
        var restoredIndicator = (BounceCountResistanceIndicator) restored;
        assertThat(restoredIndicator.toDescriptor()).isEqualTo(indicator.toDescriptor());
        int index = series.getEndIndex();
        assertThat(restoredIndicator.getValue(index)).isEqualByComparingTo(indicator.getValue(index));
        assertThat(restoredIndicator.getBounceIndex(index)).isEqualTo(indicator.getBounceIndex(index));
        assertThat(restoredIndicator.getCountOfUnstableBars()).isEqualTo(indicator.getCountOfUnstableBars());
    }

    /**
     * 验证不稳定的 K 线包含输入的预热期和回溯期。
     */
    @Test
    public void unstableBarsIncludeInputWarmupAndLookback() {
        BarSeries series = buildSeries(2.0, 3.0, 2.0, 3.0, 2.0, 3.0, 2.0);
        MockIndicator price = new MockIndicator(series, 3, numOf(2), numOf(3), numOf(2), numOf(3), numOf(2), numOf(3),
                numOf(2));
        BounceCountResistanceIndicator indicator = new BounceCountResistanceIndicator(price, 2, numOf(0.1));

        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(4);
        assertThat(indicator.getValue(3).isNaN()).isTrue();
        assertThat(indicator.getValue(4).isNaN()).isFalse();
    }

    /**
     * 构建系列。
     */
    private BarSeries buildSeries(double... closes) {
        MockBarSeriesBuilder builder = new MockBarSeriesBuilder().withNumFactory(numFactory);
        BarSeries series = builder.build();
        for (double close : closes) {
            series.barBuilder().closePrice(close).openPrice(close).highPrice(close).lowPrice(close).volume(1).add();
        }
        return series;
    }
}
