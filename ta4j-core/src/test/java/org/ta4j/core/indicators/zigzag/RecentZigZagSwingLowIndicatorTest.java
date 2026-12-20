/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.zigzag;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.StochasticIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.OpenPriceIndicator;
import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class RecentZigZagSwingLowIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private BarSeries series;
    private final Num reversalThreshold = numOf(5.0);

    public RecentZigZagSwingLowIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @BeforeEach
    public void setUp() {
        series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
    }

    @Test
    public void shouldReturnNaNWhenNoSwingLowConfirmed() {
        // 价格：100，98，97
        series.barBuilder().closePrice(100).add();
        series.barBuilder().closePrice(98).add();
        series.barBuilder().closePrice(97).add();

        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final RecentZigZagSwingLowIndicator indicator = new RecentZigZagSwingLowIndicator(stateIndicator, price);

        assertThat(indicator.getValue(0).isNaN()).isTrue();
        assertThat(indicator.getValue(1).isNaN()).isTrue();
        assertThat(indicator.getValue(2).isNaN()).isTrue();
        assertThat(indicator.getLatestSwingLowIndex(2)).isEqualTo(-1);
    }

    @Test
    public void shouldReturnMostRecentSwingLowPrice() {
        // 价格：100, 95, 90（低点），92, 97（反转≥5）
        series.barBuilder().closePrice(100).add();
        series.barBuilder().closePrice(95).add();
        series.barBuilder().closePrice(90).add(); // 低
        series.barBuilder().closePrice(92).add();
        series.barBuilder().closePrice(97).add(); // 逆转：97 - 90 = 7 >= 5

        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final RecentZigZagSwingLowIndicator indicator = new RecentZigZagSwingLowIndicator(stateIndicator, price);

        assertThat(indicator.getValue(0).isNaN()).isTrue();
        assertThat(indicator.getValue(1).isNaN()).isTrue();
        assertThat(indicator.getValue(2).isNaN()).isTrue();
        assertThat(indicator.getValue(3).isNaN()).isTrue();
        assertThat(indicator.getValue(4)).isEqualByComparingTo(numOf(90));
        assertThat(indicator.getLatestSwingLowIndex(4)).isEqualTo(2);
    }

    @Test
    public void rebuildsFromRebaseliningStateAfterSeriesHeadAdvances() {
        // 当保留窗口从索引 2 开始时，Stochastic reversal 输入的数值从 101 变为 1。此时状态确认低点位于
        // 80，因此该缓存应遵循状态基准线，而不是保留 NaN。
        series.barBuilder().openPrice(100).closePrice(0).add();
        series.barBuilder().openPrice(90).closePrice(50).add();
        series.barBuilder().openPrice(90).closePrice(50).add();
        series.barBuilder().openPrice(80).closePrice(50).add();
        series.barBuilder().openPrice(90).closePrice(50).add();

        final Indicator<Num> price = new OpenPriceIndicator(series);
        final Indicator<Num> reversalAmount = BinaryOperationIndicator
                .sum(new StochasticIndicator(new ClosePriceIndicator(series), 3), 1);
        final ZigZagStateIndicator state = new ZigZagStateIndicator(price, reversalAmount);
        final RecentZigZagSwingLowIndicator indicator = new RecentZigZagSwingLowIndicator(state, price);

        assertThat(indicator.getValue(4).isNaN()).isTrue();

        series.setMaximumBarCount(3);
        assertThat(series.getBeginIndex()).isEqualTo(2);

        assertThat(indicator.getLatestSwingLowIndex(4)).isEqualTo(3);

        assertThat(indicator.getValue(4)).isEqualByComparingTo(numOf(80));
    }

    @Test
    public void shouldTrackLatestSwingLowThroughMultipleSwingPoints() {
        // 价格：100, 90（低 1），95, 105, 85（低 2），90
        series.barBuilder().closePrice(100).add();
        series.barBuilder().closePrice(90).add(); // 低 1
        series.barBuilder().closePrice(95).add(); // 逆转：95 - 90 = 5 >= 5
        series.barBuilder().closePrice(105).add(); // 逆转：105 - 95 = 10 >= 5
        series.barBuilder().closePrice(85).add(); // 低 2
        series.barBuilder().closePrice(90).add(); // 逆转：90 - 85 = 5 >= 5

        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final RecentZigZagSwingLowIndicator indicator = new RecentZigZagSwingLowIndicator(stateIndicator, price);

        assertThat(indicator.getValue(2)).isEqualByComparingTo(numOf(90)); // 第一波下跌低点
        assertThat(indicator.getLatestSwingLowIndex(2)).isEqualTo(1);
        assertThat(indicator.getValue(3)).isEqualByComparingTo(numOf(90)); // 仍处于第一次下跌的低点
        assertThat(indicator.getValue(5)).isEqualByComparingTo(numOf(85)); // 第二波低点
        assertThat(indicator.getLatestSwingLowIndex(5)).isEqualTo(4);
    }

    @Test
    public void shouldWorkWithLowPriceIndicator() {
        // 低价格：100，95，90，92，97
        series.barBuilder().lowPrice(100).closePrice(100).add();
        series.barBuilder().lowPrice(95).closePrice(95).add();
        series.barBuilder().lowPrice(90).closePrice(90).add();
        series.barBuilder().lowPrice(92).closePrice(92).add();
        series.barBuilder().lowPrice(97).closePrice(97).add();

        final Indicator<Num> price = new LowPriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final RecentZigZagSwingLowIndicator indicator = new RecentZigZagSwingLowIndicator(stateIndicator, price);

        assertThat(indicator.getValue(4)).isEqualByComparingTo(numOf(90));
        assertThat(indicator.getLatestSwingLowIndex(4)).isEqualTo(2);
    }

    @Test
    public void shouldDeriveLowPriceFromState() {
        series.barBuilder().highPrice(101).lowPrice(100).closePrice(100.5).add();
        series.barBuilder().highPrice(95).lowPrice(90).closePrice(91).add();
        series.barBuilder().highPrice(98).lowPrice(92).closePrice(97).add();

        final Indicator<Num> high = new HighPriceIndicator(series);
        final Indicator<Num> low = new LowPriceIndicator(series);
        final ZigZagStateIndicator state = new ZigZagStateIndicator(high, low, 5);
        final RecentZigZagSwingLowIndicator derived = new RecentZigZagSwingLowIndicator(state);
        final RecentZigZagSwingLowIndicator explicit = new RecentZigZagSwingLowIndicator(state, low);

        assertThat(derived.getValue(2)).isEqualByComparingTo(explicit.getValue(2));
        assertThat(derived.getPriceIndicator()).isSameAs(low);
    }

    @Test
    public void shouldReturnLatestSwingLowIndex() {
        // 价格：100，90（低），95
        series.barBuilder().closePrice(100).add();
        series.barBuilder().closePrice(90).add(); // 低
        series.barBuilder().closePrice(95).add(); // 反转

        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final RecentZigZagSwingLowIndicator indicator = new RecentZigZagSwingLowIndicator(stateIndicator, price);

        assertThat(indicator.getLatestSwingLowIndex(0)).isEqualTo(-1);
        assertThat(indicator.getLatestSwingLowIndex(1)).isEqualTo(-1);
        assertThat(indicator.getLatestSwingLowIndex(2)).isEqualTo(1);
    }

    @Test
    public void shouldReturnZeroUnstableBars() {
        series.barBuilder().closePrice(100).add();
        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final RecentZigZagSwingLowIndicator indicator = new RecentZigZagSwingLowIndicator(stateIndicator, price);

        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(0);
    }

    @Test
    public void shouldHandleMultipleSwingLowsCorrectly() {
        // 价格：100、90（低 1）、95、80（低 2）、85、70（低 3）、75
        series.barBuilder().closePrice(100).add();
        series.barBuilder().closePrice(90).add(); // 低 1
        series.barBuilder().closePrice(95).add(); // 反转
        series.barBuilder().closePrice(80).add(); // 低 2
        series.barBuilder().closePrice(85).add(); // 反转
        series.barBuilder().closePrice(70).add(); // 低 3
        series.barBuilder().closePrice(75).add(); // 反转

        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final RecentZigZagSwingLowIndicator indicator = new RecentZigZagSwingLowIndicator(stateIndicator, price);

        assertThat(indicator.getValue(2)).isEqualByComparingTo(numOf(90)); // 第一波下跌低点
        assertThat(indicator.getValue(4)).isEqualByComparingTo(numOf(80)); // 第二波低点
        assertThat(indicator.getValue(6)).isEqualByComparingTo(numOf(70)); // 第三个低点
        assertThat(indicator.getLatestSwingLowIndex(6)).isEqualTo(5);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void shouldRoundTripSerializeAndDeserialize() {
        series.barBuilder().closePrice(100).add();
        series.barBuilder().closePrice(95).add();
        series.barBuilder().closePrice(90).add();
        series.barBuilder().closePrice(92).add();
        series.barBuilder().closePrice(97).add();

        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final RecentZigZagSwingLowIndicator original = new RecentZigZagSwingLowIndicator(stateIndicator, price);

        // 使用指标填充状态字段
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            original.getValue(i);
        }

        final String json = original.toJson();
        final Indicator<Num> restored = (Indicator<Num>) Indicator.fromJson(series, json);

        assertThat(restored).isInstanceOf(RecentZigZagSwingLowIndicator.class);
        assertThat(restored.toDescriptor()).isEqualTo(original.toDescriptor());

        // 验证恢复的指标能够产生相同的数值
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            assertThat(restored.getValue(i)).isEqualByComparingTo(original.getValue(i));
        }
    }
}
