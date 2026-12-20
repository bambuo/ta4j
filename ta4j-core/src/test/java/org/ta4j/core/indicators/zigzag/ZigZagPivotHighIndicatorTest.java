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

public class ZigZagPivotHighIndicatorTest extends AbstractIndicatorTest<Indicator<Boolean>, Boolean> {

    private BarSeries series;
    private final Num reversalThreshold = numOf(5.0);

    public ZigZagPivotHighIndicatorTest(NumFactory numFactory) {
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
        final ZigZagPivotHighIndicator indicator = new ZigZagPivotHighIndicator(stateIndicator);

        assertThat(indicator.getValue(0)).isFalse();
    }

    @Test
    public void shouldReturnTrueWhenSwingHighIsConfirmed() {
        // 价格：100、105、110（最高价）、108、103（反转幅度≥5）
        series.barBuilder().closePrice(100).add();
        series.barBuilder().closePrice(105).add();
        series.barBuilder().closePrice(110).add(); // 高点
        series.barBuilder().closePrice(108).add();
        series.barBuilder().closePrice(103).add(); // 逆转：110 - 103 = 7 >= 5

        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final ZigZagPivotHighIndicator indicator = new ZigZagPivotHighIndicator(stateIndicator);

        assertThat(indicator.getValue(0)).isFalse();
        assertThat(indicator.getValue(1)).isFalse();
        assertThat(indicator.getValue(2)).isFalse();
        assertThat(indicator.getValue(3)).isFalse();
        assertThat(indicator.getValue(4)).isTrue(); // 在索引 4 处确认了较高的波动
    }

    @Test
    public void shouldReturnFalseWhenNoNewSwingHigh() {
        // 价格：100、105、110（高点）、108、103（反转）、104、105
        series.barBuilder().closePrice(100).add();
        series.barBuilder().closePrice(105).add();
        series.barBuilder().closePrice(110).add();
        series.barBuilder().closePrice(108).add();
        series.barBuilder().closePrice(103).add(); // 确认了波动高点
        series.barBuilder().closePrice(104).add();
        series.barBuilder().closePrice(105).add();

        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final ZigZagPivotHighIndicator indicator = new ZigZagPivotHighIndicator(stateIndicator);

        assertThat(indicator.getValue(4)).isTrue(); // 确认了波动高点
        assertThat(indicator.getValue(5)).isFalse(); // 没有新的高点
        assertThat(indicator.getValue(6)).isFalse(); // 没有新的高点
    }

    @Test
    public void shouldReturnTrueForMultipleSwingHighs() {
        // 价格：100, 110（高点 1），105, 95, 115（高点 2），110
        series.barBuilder().closePrice(100).add();
        series.barBuilder().closePrice(110).add(); // 最高价 1
        series.barBuilder().closePrice(105).add(); // 逆转：110 - 105 = 5 >= 5
        series.barBuilder().closePrice(95).add(); // 逆转：105 - 95 = 10 >= 5
        series.barBuilder().closePrice(115).add(); // 最高价 2
        series.barBuilder().closePrice(110).add(); // 逆转：115 - 110 = 5 >= 5

        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final ZigZagPivotHighIndicator indicator = new ZigZagPivotHighIndicator(stateIndicator);

        assertThat(indicator.getValue(2)).isTrue(); // 首次上涨高点得到确认
        assertThat(indicator.getValue(3)).isFalse(); // 确认了低波段拐点，而非高波段拐点。
        assertThat(indicator.getValue(5)).isTrue(); // 第二波高点得到确认
    }

    @Test
    public void shouldReturnLatestSwingHighIndex() {
        // 价格：100, 110（最高价），105
        series.barBuilder().closePrice(100).add();
        series.barBuilder().closePrice(110).add(); // 高点
        series.barBuilder().closePrice(105).add(); // 反转

        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final ZigZagPivotHighIndicator indicator = new ZigZagPivotHighIndicator(stateIndicator);

        assertThat(indicator.getLatestSwingHighIndex(0)).isEqualTo(-1);
        assertThat(indicator.getLatestSwingHighIndex(1)).isEqualTo(-1);
        assertThat(indicator.getLatestSwingHighIndex(2)).isEqualTo(1);
        assertThat(indicator.getLatestSwingHighIndex(2)).isEqualTo(1); // 仍为 1
    }

    @Test
    public void shouldReturnFalseWhenReversalThresholdNotMet() {
        // 价格：100，110（高点），108，107（反转：110 - 107 = 3 < 5）
        series.barBuilder().closePrice(100).add();
        series.barBuilder().closePrice(110).add();
        series.barBuilder().closePrice(108).add();
        series.barBuilder().closePrice(107).add();

        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final ZigZagPivotHighIndicator indicator = new ZigZagPivotHighIndicator(stateIndicator);

        assertThat(indicator.getValue(3)).isFalse(); // 未确认新高
        assertThat(indicator.getLatestSwingHighIndex(3)).isEqualTo(-1);
    }

    @Test
    public void shouldReturnZeroUnstableBars() {
        series.barBuilder().closePrice(100).add();
        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final ZigZagPivotHighIndicator indicator = new ZigZagPivotHighIndicator(stateIndicator);

        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(0);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void shouldRoundTripSerializeAndDeserialize() {
        series.barBuilder().closePrice(100).add();
        series.barBuilder().closePrice(105).add();
        series.barBuilder().closePrice(110).add();
        series.barBuilder().closePrice(108).add();
        series.barBuilder().closePrice(103).add();

        final Indicator<Num> price = new ClosePriceIndicator(series);
        final Indicator<Num> threshold = new ConstantIndicator<>(series, reversalThreshold);
        final ZigZagStateIndicator stateIndicator = new ZigZagStateIndicator(price, threshold);
        final ZigZagPivotHighIndicator original = new ZigZagPivotHighIndicator(stateIndicator);

        // 使用指标填充状态字段
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            original.getValue(i);
        }

        final String json = original.toJson();
        final Indicator<Boolean> restored = (Indicator<Boolean>) Indicator.fromJson(series, json);

        assertThat(restored).isInstanceOf(ZigZagPivotHighIndicator.class);
        assertThat(restored.toDescriptor()).isEqualTo(original.toDescriptor());

        // 验证恢复的指标能够产生相同的数值
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            assertThat(restored.getValue(i)).isEqualTo(original.getValue(i));
        }
    }
}
