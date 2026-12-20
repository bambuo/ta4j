/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.serializationSeries;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.stableIndexes;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.NonFiniteBar;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class BullishKickerIndicatorTest extends AbstractIndicatorTest<Indicator<Boolean>, Num> {

    public BullishKickerIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    private static void addBar(BarSeries series, double open, double close, double high, double low) {
        series.barBuilder().openPrice(open).closePrice(close).highPrice(high).lowPrice(low).add();
    }

    // 5 个基线 K 线，主体长度为 10，范围也为 10（开盘价 0，收盘价 10）。接着是一个位于 5 位置的阴线 K 线，其主体长度为
    // 20，没有下影线。最后是一个位于 6 位置的阳线 K 线，其主体长度为 16。
    // 阴影为 0.5 时，缺口严格高于该值；第一个稳定指数为 6。
    private BarSeries kickerSeries(double prevOpen, double prevClose, double prevHigh, double prevLow, double currOpen,
            double currClose, double currHigh, double currLow) {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        addBar(series, prevOpen, prevClose, prevHigh, prevLow);
        addBar(series, currOpen, currClose, currHigh, currLow);
        return series;
    }

    @Test
    public void shouldDetectPatternWhenAllConditionsAreSatisfied() {
        BullishKickerIndicator indicator = new BullishKickerIndicator(kickerSeries(25, 5, 25, 5, 30, 46, 46.5, 29.5));
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void shouldCountUnstableBars() {
        BullishKickerIndicator indicator = new BullishKickerIndicator(kickerSeries(25, 5, 25, 5, 30, 46, 46.5, 29.5));
        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(6);
    }

    @Test
    public void shouldReturnFalseBeforeStableBoundary() {
        BullishKickerIndicator indicator = new BullishKickerIndicator(kickerSeries(25, 5, 25, 5, 30, 46, 46.5, 29.5));
        for (int i = 0; i < 6; i++) {
            assertThat(indicator.getValue(i)).isFalse();
        }
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void shouldNotDetectPatternWhenPreviousCandleIsBullish() {
        BullishKickerIndicator indicator = new BullishKickerIndicator(
                kickerSeries(5, 25, 25.5, 4.5, 30, 46, 46.5, 29.5));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenPreviousBodyIsNotLong() {
        // 前实体与之前的平均实体完全一致（10）：严格大于要求
        BullishKickerIndicator indicator = new BullishKickerIndicator(kickerSeries(15, 5, 15, 5, 30, 46, 46.5, 29.5));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenPreviousUpperShadowIsNotShort() {
        BullishKickerIndicator indicator = new BullishKickerIndicator(kickerSeries(25, 5, 27, 5, 30, 46, 46.5, 29.5));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenPreviousLowerShadowIsNotShort() {
        BullishKickerIndicator indicator = new BullishKickerIndicator(kickerSeries(25, 5, 25, 3, 30, 46, 46.5, 29.5));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenCurrentCandleIsBearish() {
        BullishKickerIndicator indicator = new BullishKickerIndicator(kickerSeries(25, 5, 25, 5, 46, 30, 46.5, 29.5));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenCurrentBodyIsNotLong() {
        // 当前实体正好位于之前的平均实体位置（12）：严格大于要求
        BullishKickerIndicator indicator = new BullishKickerIndicator(kickerSeries(25, 5, 25, 5, 30, 42, 42.5, 29.5));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenCurrentUpperShadowIsNotShort() {
        BullishKickerIndicator indicator = new BullishKickerIndicator(kickerSeries(25, 5, 25, 5, 30, 46, 48, 29.5));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenBodyGapIsNotStrict() {
        // 第二个 bodyBottom（25）等于第一个 bodyTop（25）：严格大于要求的阈值
        BullishKickerIndicator indicator = new BullishKickerIndicator(kickerSeries(25, 5, 25, 5, 25, 41, 41.5, 24.5));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenZeroEndpointsDifferOnlyInSign() {
        // DoubleNum 订单 -0.0 以下 +0.0；两个数值为零的体端点不得出现明显的间隙。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 5, 5, 0);
        }
        addBar(series, -0.0, -10, -0.0, -10);
        addBar(series, 0.0, 10, 10, 0.0);
        BullishKickerIndicator indicator = new BullishKickerIndicator(series);
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldDetectPatternWhenOnlyOneEndpointIsZero() {
        // 零保护不得拒绝那些仅有一个端点的数值为零的真实间隙。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 5, 5, 0);
        }
        addBar(series, -0.0, -10, -0.0, -10);
        addBar(series, 2, 10, 10, 2);
        BullishKickerIndicator indicator = new BullishKickerIndicator(series);
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void contextOutsidePatternAndBaselineWindowsDoesNotChangeResult() {
        BarSeries downtrend = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        BarSeries uptrend = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 6; i++) {
            addBar(downtrend, 60 - i, 52 - i, 61 - i, 51 - i);
            addBar(uptrend, i, i + 8, i + 10, i);
        }
        for (int i = 0; i < 5; i++) {
            addBar(downtrend, 0, 10, 10, 0);
            addBar(uptrend, 0, 10, 10, 0);
        }
        addBar(downtrend, 25, 5, 25, 5);
        addBar(downtrend, 30, 46, 46.5, 29.5);
        addBar(uptrend, 25, 5, 25, 5);
        addBar(uptrend, 30, 46, 46.5, 29.5);
        // 第 0 至 5 根 K 线位于模式窗口之外（11, 12），并且处于阈值位置。
        // 基线窗口[6..10]和[7..11]；调整这些参数并不重要。
        assertThat(new BullishKickerIndicator(downtrend).getValue(12)).isTrue();
        assertThat(new BullishKickerIndicator(uptrend).getValue(12)).isTrue();
    }

    @Test
    public void rollingSeriesAdvancesBeginIndexWithoutChangingBoundary() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 10; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 10, 10, 0); // 基线在 10..14
        }
        addBar(series, 25, 5, 25, 5); // 之前的指数值为 15
        addBar(series, 30, 46, 46.5, 29.5); // 当前索引位置 16
        for (int i = 0; i < 7; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        series.setMaximumBarCount(14); // beginIndex 上升至 10
        BullishKickerIndicator indicator = new BullishKickerIndicator(series);
        assertThat(indicator.getValue(15)).isFalse();
        assertThat(indicator.getValue(16)).isTrue();
    }

    @Test
    public void cachedMatchIsInvalidatedWhenBaselineWindowRollsPast() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 10; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 10, 10, 0); // 基线在 10..14
        }
        addBar(series, 25, 5, 25, 5); // 之前的指数值为 15
        addBar(series, 30, 46, 46.5, 29.5); // 当前索引位置 16
        for (int i = 0; i < 7; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        BullishKickerIndicator indicator = new BullishKickerIndicator(series);
        assertThat(indicator.getValue(16)).isTrue();
        series.setMaximumBarCount(9); // beginIndex 突破基线窗口
        assertThat(indicator.getValue(16)).isFalse();
    }

    @Test
    public void shouldRespectCustomAveragePeriod() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBar(series, 0, 10, 10, 0);
        addBar(series, 0, 10, 10, 0);
        addBar(series, 0, 10, 10, 0);
        addBar(series, 25, 5, 25, 5); // 之前的指数位置 3
        addBar(series, 30, 46, 46.5, 29.5); // 当前索引为 4
        BullishKickerIndicator indicator = new BullishKickerIndicator(series, 3);
        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(4);
        assertThat(indicator.getValue(3)).isFalse();
        assertThat(indicator.getValue(4)).isTrue();
    }

    @Test
    public void shouldRejectInvalidConstructorArguments() {
        assertThrows(NullPointerException.class, () -> new BullishKickerIndicator(null));
        assertThrows(IllegalArgumentException.class,
                () -> new BullishKickerIndicator(kickerSeries(25, 5, 25, 5, 30, 46, 46.5, 29.5), 0));
    }

    @Test
    public void nonFiniteShadowsAreNotAKicker() {
        // NaN 影线绝不能被视为可以忽略的：在进行任何间隙比较之前，必须完成曲面确认。
        DoubleNumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        addBar(series, 25, 5, 25, 5); // 5 点的熊旗形态
        series.addBar(new NonFiniteBar(series.getBar(series.getEndIndex()).getEndTime().minus(Duration.ofHours(12)),
                doubleFactory.numOf(30), doubleFactory.numOf(Double.NaN), doubleFactory.numOf(29.5),
                doubleFactory.numOf(46)));

        assertThat(new BullishKickerIndicator(series).getValue(6)).isFalse();
    }

    @Test
    public void nullHighBarIsNotAKickerRatherThanThrowing() {
        // 一个没有最高价的 K 线就没有上影几何形状；影线指标会引用空值。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 7; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        series.barBuilder().openPrice(25).closePrice(5).highPrice((Num) null).lowPrice(5).add();
        series.barBuilder().openPrice(30).closePrice(46).highPrice(46.5).lowPrice(29.5).add();

        assertThat(new BullishKickerIndicator(series).getValue(8)).isFalse();
    }

    @Test
    public void nullOpenOnPreviousBarIsNotAKickerRatherThanThrowing() {
        // 一个没有开盘价的 K 线没有具体的几何形状；影线指标会在非有限区间之前引用空端点的数值。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 7; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        series.barBuilder().openPrice((Num) null).closePrice(5).highPrice(25).lowPrice(5).add();
        series.barBuilder().openPrice(30).closePrice(46).highPrice(46.5).lowPrice(29.5).add();

        assertThat(new BullishKickerIndicator(series).getValue(8)).isFalse();
    }

    @Test
    public void nullCloseOnCurrentBarIsNotAKickerRatherThanThrowing() {
        // 一个没有收盘价的 K 线没有具体的几何形状；影线指标会在非有限区间之前引用空端点的数值。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 7; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        series.barBuilder().openPrice(25).closePrice(5).highPrice(25).lowPrice(5).add();
        series.barBuilder().openPrice(30).closePrice((Num) null).highPrice(46.5).lowPrice(29.5).add();

        assertThat(new BullishKickerIndicator(series).getValue(8)).isFalse();
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        return List.of(serializationFixture(series, new BullishKickerIndicator(series), stableIndexes(series)),
                serializationFixture(series, new BullishKickerIndicator(series, 3), stableIndexes(series)));
    }
}
