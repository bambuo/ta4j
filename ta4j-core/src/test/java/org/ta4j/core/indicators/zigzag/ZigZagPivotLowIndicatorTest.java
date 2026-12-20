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
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class ZigZagPivotLowIndicatorTest extends AbstractIndicatorTest<Indicator<Boolean>, Boolean> {

    private BarSeries series;
    private final Num reversalThreshold = numOf(5.0);

    public ZigZagPivotLowIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @BeforeEach
    public void setUp() {
        series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
    }

    @Test
    public void shouldReturnFalseAtFirstBar() {
        series.barBuilder().closePrice(100).add();
        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final ZigZagPivotLowIndicator indicator = new ZigZagPivotLowIndicator(stateIndicator);

        assertThat(indicator.getValue(0)).isFalse();
    }

    @Test
    public void shouldReturnTrueWhenSwingLowIsConfirmed() {
        // 价格：100, 95, 90（低点），92, 97（反转≥5）
        series.barBuilder().closePrice(100).add();
        series.barBuilder().closePrice(95).add();
        series.barBuilder().closePrice(90).add(); // 低
        series.barBuilder().closePrice(92).add();
        series.barBuilder().closePrice(97).add(); // 逆转：97 - 90 = 7 >= 5

        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final ZigZagPivotLowIndicator indicator = new ZigZagPivotLowIndicator(stateIndicator);

        assertThat(indicator.getValue(0)).isFalse();
        assertThat(indicator.getValue(1)).isFalse();
        assertThat(indicator.getValue(2)).isFalse();
        assertThat(indicator.getValue(3)).isFalse();
        assertThat(indicator.getValue(4)).isTrue(); // 在索引 4 处确认了低点
    }

    @Test
    public void shouldReturnFalseWhenNoNewSwingLow() {
        // 价格：100、95、90（低点）、92、97（反转）、96、95
        series.barBuilder().closePrice(100).add();
        series.barBuilder().closePrice(95).add();
        series.barBuilder().closePrice(90).add();
        series.barBuilder().closePrice(92).add();
        series.barBuilder().closePrice(97).add(); // 确认了低波幅
        series.barBuilder().closePrice(96).add();
        series.barBuilder().closePrice(95).add();

        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final ZigZagPivotLowIndicator indicator = new ZigZagPivotLowIndicator(stateIndicator);

        assertThat(indicator.getValue(4)).isTrue(); // 确认了低波幅
        assertThat(indicator.getValue(5)).isFalse(); // 没有新的波低点
        assertThat(indicator.getValue(6)).isFalse(); // 没有新的波低点
    }

    @Test
    public void shouldReturnTrueForMultipleSwingLows() {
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
        final ZigZagPivotLowIndicator indicator = new ZigZagPivotLowIndicator(stateIndicator);

        assertThat(indicator.getValue(2)).isTrue(); // 首次低点已确认
        assertThat(indicator.getValue(3)).isFalse(); // 确认了高波段拐点，而非低波段拐点。
        assertThat(indicator.getValue(5)).isTrue(); // 第二次低点已确认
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
        final ZigZagPivotLowIndicator indicator = new ZigZagPivotLowIndicator(stateIndicator);

        assertThat(indicator.getLatestSwingLowIndex(0)).isEqualTo(-1);
        assertThat(indicator.getLatestSwingLowIndex(1)).isEqualTo(-1);
        assertThat(indicator.getLatestSwingLowIndex(2)).isEqualTo(1);
        assertThat(indicator.getLatestSwingLowIndex(2)).isEqualTo(1); // 仍为 1
    }

    @Test
    public void shouldReturnFalseWhenReversalThresholdNotMet() {
        // 价格：100，90（低），92，93（反转：93 - 90 = 3 < 5）
        series.barBuilder().closePrice(100).add();
        series.barBuilder().closePrice(90).add();
        series.barBuilder().closePrice(92).add();
        series.barBuilder().closePrice(93).add();

        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final ZigZagPivotLowIndicator indicator = new ZigZagPivotLowIndicator(stateIndicator);

        assertThat(indicator.getValue(3)).isFalse(); // 未确认下跌低点
        assertThat(indicator.getLatestSwingLowIndex(3)).isEqualTo(-1);
    }

    @Test
    public void shouldReturnZeroUnstableBars() {
        series.barBuilder().closePrice(100).add();
        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final ZigZagPivotLowIndicator indicator = new ZigZagPivotLowIndicator(stateIndicator);

        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(0);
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
        final ZigZagPivotLowIndicator original = new ZigZagPivotLowIndicator(stateIndicator);

        // 使用指标填充状态字段
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            original.getValue(i);
        }

        final String json = original.toJson();
        final Indicator<Boolean> restored = (Indicator<Boolean>) Indicator.fromJson(series, json);

        assertThat(restored).isInstanceOf(ZigZagPivotLowIndicator.class);
        assertThat(restored.toDescriptor()).isEqualTo(original.toDescriptor());

        // 验证恢复的指标能够产生相同的数值
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            assertThat(restored.getValue(i)).isEqualTo(original.getValue(i));
        }
    }
}
