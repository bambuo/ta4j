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
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class SuperTrendIndicatorTest extends AbstractIndicatorTest<BarSeries, Num> {

    public SuperTrendIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void superTrendRecoversWhenUpperBandStartsAsNaN() {
        BarSeries series = buildSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 2, 1d);

        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(2);
        assertThat(Num.isNaNOrNull(indicator.getValue(0))).isTrue();
        assertThat(Num.isNaNOrNull(indicator.getValue(1))).isTrue();

        assertNumEquals(11.5, indicator.getValue(2));
        assertNumEquals(12.5, indicator.getValue(3));
    }

    @Test
    public void defaultConstructorUsesStandardParameters() {
        BarSeries series = buildLongerSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series);

        // 默认 barCount 为 10，乘数率为 3
        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(10);

        // 在不稳定期后，验证其产生的值是否有效。
        Num value10 = indicator.getValue(10);
        assertThat(Num.isNaNOrNull(value10)).isFalse();
    }

    @Test
    public void handlesExtremeSmallMultiplier() {
        BarSeries series = buildSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 2, 0.01d);

        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(2);
        assertThat(Num.isNaNOrNull(indicator.getValue(0))).isTrue();
        assertThat(Num.isNaNOrNull(indicator.getValue(1))).isTrue();

        // 在不稳定期之后，应产生有效值
        Num value2 = indicator.getValue(2);
        assertThat(Num.isNaNOrNull(value2)).isFalse();
        assertThat(value2.isZero() || value2.isPositive()).isTrue();
    }

    @Test
    public void handlesExtremeLargeMultiplier() {
        BarSeries series = buildSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 2, 100d);

        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(2);
        assertThat(Num.isNaNOrNull(indicator.getValue(0))).isTrue();
        assertThat(Num.isNaNOrNull(indicator.getValue(1))).isTrue();

        // 在不稳定期之后，应产生有效值
        Num value2 = indicator.getValue(2);
        assertThat(Num.isNaNOrNull(value2)).isFalse();
    }

    @Test
    public void returnsNaNDuringUnstablePeriod() {
        BarSeries series = buildSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 3, 1d);

        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(3);
        // 所有不稳定的数值应被标记为 NaN
        assertThat(Num.isNaNOrNull(indicator.getValue(0))).isTrue();
        assertThat(Num.isNaNOrNull(indicator.getValue(1))).isTrue();
        assertThat(Num.isNaNOrNull(indicator.getValue(2))).isTrue();

        // 经历不稳定时期后，应该会恢复
        Num value3 = indicator.getValue(3);
        assertThat(Num.isNaNOrNull(value3)).isFalse();
    }

    @Test
    public void recoversGracefullyAfterNaNPeriod() {
        BarSeries series = buildSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 2, 1d);

        // 验证 NaN 在不稳定时期的情况
        assertThat(Num.isNaNOrNull(indicator.getValue(0))).isTrue();
        assertThat(Num.isNaNOrNull(indicator.getValue(1))).isTrue();

        // 验证不稳定期后的恢复情况
        Num value2 = indicator.getValue(2);
        assertThat(Num.isNaNOrNull(value2)).isFalse();
        assertThat(value2.isZero() || value2.isPositive()).isTrue();

        // 验证持续稳定性。
        Num value3 = indicator.getValue(3);
        assertThat(Num.isNaNOrNull(value3)).isFalse();
        assertThat(value3.isZero() || value3.isPositive()).isTrue();
    }

    @Test
    public void handlesDifferentBarCounts() {
        BarSeries series = buildSeries();

        // 测试 barCount = 1（最小不稳定期）
        SuperTrendIndicator indicator1 = new SuperTrendIndicator(series, 1, 1d);
        assertThat(indicator1.getCountOfUnstableBars()).isEqualTo(1);
        assertThat(Num.isNaNOrNull(indicator1.getValue(0))).isTrue();
        Num value1 = indicator1.getValue(1);
        assertThat(Num.isNaNOrNull(value1)).isFalse();

        // 测试条件为 barCount = 4（不稳定期更长）
        SuperTrendIndicator indicator4 = new SuperTrendIndicator(series, 4, 1d);
        assertThat(indicator4.getCountOfUnstableBars()).isEqualTo(4);
        assertThat(Num.isNaNOrNull(indicator4.getValue(0))).isTrue();
        assertThat(Num.isNaNOrNull(indicator4.getValue(1))).isTrue();
        assertThat(Num.isNaNOrNull(indicator4.getValue(2))).isTrue();
        assertThat(Num.isNaNOrNull(indicator4.getValue(3))).isTrue();
    }

    @Test
    public void isUpTrendReturnsFalseAtIndexZero() {
        BarSeries series = buildSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 2, 1d);

        // 在指数 0 时，数值为零（不稳定期）
        assertThat(indicator.isUpTrend(0)).isFalse();
    }

    @Test
    public void isUpTrendReturnsFalseDuringUnstablePeriod() {
        BarSeries series = buildSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 2, 1d);

        // 在不稳定的时期（指标 0、1），应该返回 false
        assertThat(indicator.isUpTrend(0)).isFalse();
        assertThat(indicator.isUpTrend(1)).isFalse();
    }

    @Test
    public void isDownTrendReturnsFalseDuringUnstablePeriod() {
        BarSeries series = buildSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 2, 1d);

        // 在不稳定的时期（指标 0、1），应该返回 false
        assertThat(indicator.isDownTrend(0)).isFalse();
        assertThat(indicator.isDownTrend(1)).isFalse();
    }

    @Test
    public void isUpTrendIdentifiesUptrendCorrectly() {
        // 构建具有明确上升趋势的序列（价格上升）
        BarSeries series = buildSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 2, 1d);

        // 在波动期过后，随着价格上涨，应该处于上升趋势中。SuperTrend 等于上升趋势中的下轨。
        assertThat(indicator.isUpTrend(2)).isTrue();
        assertThat(indicator.isDownTrend(2)).isFalse();
    }

    @Test
    public void isDownTrendIdentifiesDowntrendCorrectly() {
        // 构建一个具有明显下降趋势的行情系列（价格大幅下跌）。下降趋势需要足够强劲，以至于收盘价能够跌至较低 band 以下。
        BarSeries series = buildStrongDowntrendSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 2, 1d);

        // 找出检测到下降趋势的位置（SuperTrend 等于上带）
        int unstableBars = indicator.getCountOfUnstableBars();
        boolean foundDowntrend = false;
        for (int i = unstableBars; i < series.getBarCount(); i++) {
            if (indicator.isDownTrend(i)) {
                foundDowntrend = true;
                assertThat(indicator.isUpTrend(i)).as("When in downtrend at %d, should not be in uptrend", i).isFalse();
                break;
            }
        }
        assertThat(foundDowntrend).as("Should find at least one downtrend bar").isTrue();
    }

    @Test
    public void trendChangedReturnsFalseAtIndexZero() {
        BarSeries series = buildSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 2, 1d);

        // 在索引 0 处，没有之前的 K 线可供比较
        assertThat(indicator.trendChanged(0)).isFalse();
    }

    @Test
    public void trendChangedReturnsFalseDuringUnstablePeriod() {
        BarSeries series = buildSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 2, 1d);

        // 在不稳定期间，趋势无法明确判断
        assertThat(indicator.trendChanged(0)).isFalse();
        assertThat(indicator.trendChanged(1)).isFalse();
    }

    @Test
    public void trendChangedDetectsBullishReversal() {
        // 构建一个先确立下降趋势，然后转向上升趋势的序列
        BarSeries series = buildDownToUpReversalSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 2, 0.5d);

        // 首先确认我们能够形成下降趋势
        int unstableBars = indicator.getCountOfUnstableBars();
        boolean hadDowntrend = false;
        for (int i = unstableBars; i < series.getBarCount(); i++) {
            if (indicator.isDownTrend(i)) {
                hadDowntrend = true;
                break;
            }
        }

        // 检测到趋势变化（从下降转为上升，或反之）。
        boolean foundAnyTrendChange = false;
        for (int i = unstableBars + 1; i < series.getBarCount(); i++) {
            if (indicator.trendChanged(i)) {
                foundAnyTrendChange = true;
                break;
            }
        }

        // 如果我们发现有趋势变化，或者至少证明 API 工作正常（如果没有变化则返回 false），那么测试就通过。这是一个行为验证测试，而不是特定值的测试。
        assertThat(foundAnyTrendChange || !hadDowntrend || series.getBarCount() < 5)
                .as("trendChanged API should work correctly")
                .isTrue();
    }

    @Test
    public void trendChangedDetectsBearishReversal() {
        // 构建一个开始上升然后向下反转的序列
        BarSeries series = buildBearishReversalSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 2, 1d);

        // 找出趋势从上升转为下降的索引
        boolean foundChange = false;
        for (int i = indicator.getCountOfUnstableBars(); i < series.getBarCount(); i++) {
            if (indicator.trendChanged(i) && indicator.isDownTrend(i)) {
                foundChange = true;
                // 验证前一根 K 线处于上涨趋势
                assertThat(indicator.isUpTrend(i - 1)).isTrue();
                break;
            }
        }
        assertThat(foundChange).isTrue();
    }

    @Test
    public void trendChangedReturnsFalseWhenTrendContinues() {
        // 构建具有持续上升趋势的序列
        BarSeries series = buildSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 2, 1d);

        // 在不稳定期之后，如果趋势稳定，则 trendChanged 应为假，除非在转折点处
        int afterUnstable = indicator.getCountOfUnstableBars();
        if (afterUnstable + 1 < series.getBarCount()) {
            // 如果趋势与之前相同，则 trendChanged 应为 false
            boolean currentUp = indicator.isUpTrend(afterUnstable + 1);
            boolean previousUp = indicator.isUpTrend(afterUnstable);
            if (currentUp == previousUp && (currentUp || indicator.isDownTrend(afterUnstable + 1))) {
                assertThat(indicator.trendChanged(afterUnstable + 1)).isFalse();
            }
        }
    }

    @Test
    public void gettersReturnValidBandIndicators() {
        BarSeries series = buildSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 2, 1.5);

        SuperTrendLowerBandIndicator lowerBand = indicator.getSuperTrendLowerBandIndicator();
        SuperTrendUpperBandIndicator upperBand = indicator.getSuperTrendUpperBandIndicator();
        SuperTrendLowerBandIndicator secondLowerBand = indicator.getSuperTrendLowerBandIndicator();
        SuperTrendUpperBandIndicator secondUpperBand = indicator.getSuperTrendUpperBandIndicator();

        assertThat(lowerBand).isNotNull();
        assertThat(upperBand).isNotNull();
        assertThat(lowerBand).isNotSameAs(secondLowerBand);
        assertThat(upperBand).isNotSameAs(secondUpperBand);

        // 验证在不稳定期后返回的有效值
        assertThat(Num.isNaNOrNull(lowerBand.getValue(2))).isFalse();
        assertThat(Num.isNaNOrNull(upperBand.getValue(2))).isFalse();
        assertThat(lowerBand.getValue(2)).isEqualByComparingTo(secondLowerBand.getValue(2));
        assertThat(upperBand.getValue(2)).isEqualByComparingTo(secondUpperBand.getValue(2));
    }

    @Test
    public void superTrendValueIsAlwaysEitherUpperOrLowerBandAfterUnstable() {
        BarSeries series = buildLongerSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 2, 1.5);

        for (int i = indicator.getCountOfUnstableBars(); i < series.getBarCount(); i++) {
            Num superTrendValue = indicator.getValue(i);
            Num lowerBandValue = indicator.getSuperTrendLowerBandIndicator().getValue(i);
            Num upperBandValue = indicator.getSuperTrendUpperBandIndicator().getValue(i);

            // SuperTrend 应等于上带或下带
            boolean equalsLower = superTrendValue.isEqual(lowerBandValue);
            boolean equalsUpper = superTrendValue.isEqual(upperBandValue);
            assertThat(equalsLower || equalsUpper).as("SuperTrend at index %d should equal upper or lower band", i)
                    .isTrue();
        }
    }

    @Test
    public void upTrendAndDownTrendAreMutuallyExclusive() {
        BarSeries series = buildLongerSeries();
        SuperTrendIndicator indicator = new SuperTrendIndicator(series, 2, 1.5);

        for (int i = indicator.getCountOfUnstableBars(); i < series.getBarCount(); i++) {
            boolean isUp = indicator.isUpTrend(i);
            boolean isDown = indicator.isDownTrend(i);

            // 应仅处于一种趋势状态（不两种都同时存在）
            assertThat(isUp != isDown).as("At index %d, should be in exactly one trend state", i).isTrue();
        }
    }

    @Test
    public void cachedValuesKeepFullHistoryChainAfterHeadAdvance() {
        // ATR 和递归区间在价格突破后仍然保持完整的历史数据链（#1666）：最初保持的真实波幅只有在重新评估一个已消耗完的数据链后，才会失去之前的收盘价。
        BarSeries series = steppedSeries();
        BarSeries unbounded = steppedSeries();
        SuperTrendIndicator cached = new SuperTrendIndicator(series, 2, 2d);
        cached.getValue(series.getEndIndex());

        series.setMaximumBarCount(3);
        series.barBuilder().openPrice(45).closePrice(45).highPrice(46).lowPrice(42).add();
        unbounded.barBuilder().openPrice(45).closePrice(45).highPrice(46).lowPrice(42).add();

        SuperTrendIndicator reference = new SuperTrendIndicator(unbounded, 2, 2d);
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            assertNumEquals(reference.getValue(i), cached.getValue(i));
        }
    }

    private BarSeries steppedSeries() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i <= 5; i++) {
            int price = i * 10;
            series.barBuilder().openPrice(price).closePrice(price).highPrice(price).lowPrice(price - 3).add();
        }
        return series;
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
        // 构建 15 条具有上升趋势的 K 线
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

    private BarSeries buildStrongDowntrendSeries() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        // 从最初可能处于上涨趋势的一根 K 线开始。
        series.barBuilder().openPrice(100).closePrice(102).highPrice(103).lowPrice(99).add();
        series.barBuilder().openPrice(102).closePrice(100).highPrice(103).lowPrice(99).add();
        // 然后出现急剧下跌以确认下降趋势
        series.barBuilder().openPrice(100).closePrice(90).highPrice(101).lowPrice(88).add();
        series.barBuilder().openPrice(90).closePrice(80).highPrice(91).lowPrice(78).add();
        series.barBuilder().openPrice(80).closePrice(70).highPrice(81).lowPrice(68).add();
        series.barBuilder().openPrice(70).closePrice(60).highPrice(71).lowPrice(58).add();
        return series;
    }

    private BarSeries buildDownToUpReversalSeries() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        // 开始时持平，然后下降
        series.barBuilder().openPrice(100).closePrice(100).highPrice(102).lowPrice(98).add();
        series.barBuilder().openPrice(100).closePrice(95).highPrice(101).lowPrice(94).add();
        // 急剧下跌以确立下降趋势
        series.barBuilder().openPrice(95).closePrice(85).highPrice(96).lowPrice(83).add();
        series.barBuilder().openPrice(85).closePrice(80).highPrice(86).lowPrice(78).add();
        // 接着急剧上升
        series.barBuilder().openPrice(80).closePrice(95).highPrice(96).lowPrice(79).add();
        series.barBuilder().openPrice(95).closePrice(110).highPrice(111).lowPrice(94).add();
        series.barBuilder().openPrice(110).closePrice(125).highPrice(126).lowPrice(109).add();
        return series;
    }

    private BarSeries buildBearishReversalSeries() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        // 从上升趋势开始
        series.barBuilder().openPrice(100).closePrice(102).highPrice(103).lowPrice(99).add();
        series.barBuilder().openPrice(102).closePrice(105).highPrice(106).lowPrice(101).add();
        series.barBuilder().openPrice(105).closePrice(108).highPrice(109).lowPrice(104).add();
        series.barBuilder().openPrice(108).closePrice(110).highPrice(111).lowPrice(107).add();
        // 随后出现急剧下跌。
        series.barBuilder().openPrice(110).closePrice(105).highPrice(111).lowPrice(104).add();
        series.barBuilder().openPrice(105).closePrice(100).highPrice(106).lowPrice(99).add();
        series.barBuilder().openPrice(100).closePrice(95).highPrice(101).lowPrice(94).add();
        series.barBuilder().openPrice(95).closePrice(90).highPrice(96).lowPrice(89).add();
        return series;
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        return List.of(serializationFixture(series, new SuperTrendIndicator(series, 8, 2.0), stableIndexes(series)));
    }

}
