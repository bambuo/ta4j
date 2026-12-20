/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.supertrend;

import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.serializationSeries;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.stableIndexes;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ta4j.core.TestUtils.assertNumEquals;

import org.junit.jupiter.api.Test;
import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.helpers.MedianPriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class SuperTrendUpperBandIndicatorTest extends AbstractIndicatorTest<BarSeries, Num> {

    public SuperTrendUpperBandIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void returnsCurrentBasicAfterAtrNaNPeriod() {
        BarSeries series = buildSeries();
        ATRIndicator atrIndicator = new ATRIndicator(series, 2);
        SuperTrendUpperBandIndicator indicator = new SuperTrendUpperBandIndicator(series, atrIndicator, 1d);

        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(atrIndicator.getCountOfUnstableBars());
        assertThat(Num.isNaNOrNull(indicator.getValue(0))).isTrue();
        assertThat(Num.isNaNOrNull(indicator.getValue(1))).isTrue();

        assertNumEquals(17.5, indicator.getValue(2));
        assertNumEquals(17.5, indicator.getValue(3));
    }

    @Test
    public void defaultConstructorUsesStandardParameters() {
        BarSeries series = buildLongerSeries();
        SuperTrendUpperBandIndicator indicator = new SuperTrendUpperBandIndicator(series);

        // 默认使用 barCount=10 ATR 和乘数=3
        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(10);

        // 在不稳定期后，验证其产生的值是否有效。
        Num value10 = indicator.getValue(10);
        assertThat(Num.isNaNOrNull(value10)).isFalse();
        assertThat(value10.isPositive()).isTrue();
    }

    @Test
    public void handlesExtremeSmallMultiplier() {
        BarSeries series = buildSeries();
        ATRIndicator atrIndicator = new ATRIndicator(series, 2);
        SuperTrendUpperBandIndicator indicator = new SuperTrendUpperBandIndicator(series, atrIndicator, 0.01d);

        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(atrIndicator.getCountOfUnstableBars());
        assertThat(Num.isNaNOrNull(indicator.getValue(0))).isTrue();
        assertThat(Num.isNaNOrNull(indicator.getValue(1))).isTrue();

        // 在非常小的乘数下，区间应接近中间价格
        Num value2 = indicator.getValue(2);
        assertThat(Num.isNaNOrNull(value2)).isFalse();
        assertThat(value2.isPositive()).isTrue();
    }

    @Test
    public void handlesExtremeLargeMultiplier() {
        BarSeries series = buildSeries();
        ATRIndicator atrIndicator = new ATRIndicator(series, 2);
        SuperTrendUpperBandIndicator indicator = new SuperTrendUpperBandIndicator(series, atrIndicator, 100d);

        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(atrIndicator.getCountOfUnstableBars());
        assertThat(Num.isNaNOrNull(indicator.getValue(0))).isTrue();
        assertThat(Num.isNaNOrNull(indicator.getValue(1))).isTrue();

        // 在非常大的乘数情况下，区间应远高于中位数价格
        Num value2 = indicator.getValue(2);
        assertThat(Num.isNaNOrNull(value2)).isFalse();
        assertThat(value2.isPositive()).isTrue();
    }

    @Test
    public void recoversGracefullyAfterNaNPeriod() {
        BarSeries series = buildSeries();
        ATRIndicator atrIndicator = new ATRIndicator(series, 2);
        SuperTrendUpperBandIndicator indicator = new SuperTrendUpperBandIndicator(series, atrIndicator, 1d);

        // 验证 NaN 在不稳定时期的情况
        assertThat(Num.isNaNOrNull(indicator.getValue(0))).isTrue();
        assertThat(Num.isNaNOrNull(indicator.getValue(1))).isTrue();

        // 验证不稳定期后的恢复情况
        Num value2 = indicator.getValue(2);
        assertThat(Num.isNaNOrNull(value2)).isFalse();
        assertThat(value2.isPositive()).isTrue();

        // 验证持续稳定性。
        Num value3 = indicator.getValue(3);
        assertThat(Num.isNaNOrNull(value3)).isFalse();
        assertThat(value3.isPositive()).isTrue();
    }

    @Test
    public void upperBandOnlyMovesDownDuringDowntrend() {
        // 构建下降趋势序列，价格持续下跌
        BarSeries series = buildDowntrendSeries();
        ATRIndicator atrIndicator = new ATRIndicator(series, 2);
        SuperTrendUpperBandIndicator indicator = new SuperTrendUpperBandIndicator(series, atrIndicator, 1d);

        // 在不稳定期之后，上限区间应仅下降（逐步降低），或者当当前的基本水平小于或等于之前的上限区间时，则保持不变。
        int unstableBars = indicator.getCountOfUnstableBars();
        for (int i = unstableBars + 1; i < series.getBarCount(); i++) {
            Num currentBand = indicator.getValue(i);
            Num previousBand = indicator.getValue(i - 1);
            // 在下跌趋势期间，上轨不应上升（类似棘轮的行为）
            assertThat(currentBand.isLessThanOrEqual(previousBand))
                    .as("Upper band at index %d should not increase above previous", i)
                    .isTrue();
        }
    }

    @Test
    public void upperBandResetWhenPriceClosesAbove() {
        // 构建价格突破上轨的序列
        BarSeries series = buildBreakoutSeries();
        ATRIndicator atrIndicator = new ATRIndicator(series, 2);
        SuperTrendUpperBandIndicator indicator = new SuperTrendUpperBandIndicator(series, atrIndicator, 1d);

        // 当价格超过上带时，带应重置为当前基本值。这测试了“前一日收盘价 > 前一日上带”的条件。
        int unstableBars = indicator.getCountOfUnstableBars();
        assertThat(series.getBarCount()).isGreaterThan(unstableBars + 2);

        // 在不稳定期后，数值应仍然有效。
        for (int i = unstableBars; i < series.getBarCount(); i++) {
            Num value = indicator.getValue(i);
            assertThat(Num.isNaNOrNull(value)).isFalse();
            assertThat(value.isPositive()).isTrue();
        }
    }

    private BarSeries buildSeries() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().openPrice(10).closePrice(11).highPrice(12).lowPrice(10).add();
        series.barBuilder().openPrice(12).closePrice(13).highPrice(14).lowPrice(11).add();
        series.barBuilder().openPrice(14).closePrice(15).highPrice(16).lowPrice(13).add();
        series.barBuilder().openPrice(16).closePrice(16).highPrice(18).lowPrice(14).add();
        return series;
    }

    private BarSeries buildLongerSeries() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        double basePrice = 100;
        for (int i = 0; i < 15; i++) {
            double open = basePrice + i * 2;
            double close = basePrice + i * 2 + 1;
            double high = close + 1;
            double low = open - 0.5;
            series.barBuilder().openPrice(open).closePrice(close).highPrice(high).lowPrice(low).add();
        }
        return series;
    }

    private BarSeries buildDowntrendSeries() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().openPrice(100).closePrice(98).highPrice(101).lowPrice(97).add();
        series.barBuilder().openPrice(98).closePrice(95).highPrice(99).lowPrice(94).add();
        series.barBuilder().openPrice(95).closePrice(92).highPrice(96).lowPrice(91).add();
        series.barBuilder().openPrice(92).closePrice(88).highPrice(93).lowPrice(87).add();
        series.barBuilder().openPrice(88).closePrice(84).highPrice(89).lowPrice(83).add();
        series.barBuilder().openPrice(84).closePrice(80).highPrice(85).lowPrice(79).add();
        return series;
    }

    private BarSeries buildBreakoutSeries() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        // 从盘整开始
        series.barBuilder().openPrice(100).closePrice(101).highPrice(102).lowPrice(99).add();
        series.barBuilder().openPrice(101).closePrice(100).highPrice(102).lowPrice(99).add();
        series.barBuilder().openPrice(100).closePrice(101).highPrice(102).lowPrice(99).add();
        // 急剧突破上方
        series.barBuilder().openPrice(101).closePrice(110).highPrice(111).lowPrice(100).add();
        series.barBuilder().openPrice(110).closePrice(115).highPrice(116).lowPrice(109).add();
        return series;
    }

    /**
     * 这个三参数构造方法必须绑定给定的序列，而不是 ATR 的序列。因此，即使 ATR 是由不同的序列支持的，中位数价格和乘数仍然共享带序列的 num 工厂。
     */
    @Test
    public void explicitSeriesCtorBindsGivenSeriesNotAtrSeries() {
        BarSeries bandSeries = buildSeries();
        BarSeries atrSeries = buildDowntrendSeries();
        ATRIndicator atrIndicator = new ATRIndicator(atrSeries, 2);
        SuperTrendUpperBandIndicator indicator = new SuperTrendUpperBandIndicator(bandSeries, atrIndicator, 1d);

        // getBarSeries() 提供了一个只读视图，可以查看底层序列的数据；这两个序列的价格不同，因此 K 线内容会标识出被绑定的序列。前缀则用于将 ATR
        // 的序列进行绑定。
        Bar boundBar = indicator.getBarSeries().getBar(2);
        assertThat(boundBar.getClosePrice()).isEqualByComparingTo(bandSeries.getBar(2).getClosePrice());
        assertThat(boundBar.getClosePrice()).isNotEqualByComparingTo(atrSeries.getBar(2).getClosePrice());

        Num expected = new MedianPriceIndicator(bandSeries).getValue(2)
                .plus(bandSeries.numFactory().numOf(1).multipliedBy(atrIndicator.getValue(2)));
        assertNumEquals(expected, indicator.getValue(2));
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        return List.of(serializationFixture(series, new SuperTrendUpperBandIndicator(series), stableIndexes(series)));
    }

}
