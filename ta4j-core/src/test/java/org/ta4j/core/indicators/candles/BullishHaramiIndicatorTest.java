/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.serializationSeries;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.stableIndexes;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class BullishHaramiIndicatorTest extends AbstractIndicatorTest<Indicator<Boolean>, Num> {

    public BullishHaramiIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    private static void addBar(BarSeries series, double open, double close) {
        series.barBuilder()
                .openPrice(open)
                .closePrice(close)
                .highPrice(Math.max(open, close))
                .lowPrice(Math.min(open, close))
                .add();
    }

    // 5 条基线 K 线，其体部长度为 10（开盘价 0，收盘价 10），随后出现一个较长的看跌体部
    // (prevOpen, prevClose)位于 5 处，短体部分(currOpen, currClose)位于 6 处；
    // 在默认周期下，第一个稳定索引为 6。
    private BarSeries haramiSeries(double prevOpen, double prevClose, double currOpen, double currClose) {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 10);
        }
        addBar(series, prevOpen, prevClose);
        addBar(series, currOpen, currClose);
        return series;
    }

    @Test
    public void shouldDetectPatternWhenAllConditionsAreSatisfied() {
        BullishHaramiIndicator indicator = new BullishHaramiIndicator(haramiSeries(25, 5, 20, 22));
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void shouldCountUnstableBars() {
        BullishHaramiIndicator indicator = new BullishHaramiIndicator(haramiSeries(25, 5, 20, 22));
        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(6);
    }

    @Test
    public void shouldReturnFalseBeforeStableBoundary() {
        BullishHaramiIndicator indicator = new BullishHaramiIndicator(haramiSeries(25, 5, 20, 22));
        for (int i = 0; i < 6; i++) {
            assertThat(indicator.getValue(i)).isFalse();
        }
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void shouldNotDetectPatternWhenPreviousCandleIsBullish() {
        BullishHaramiIndicator indicator = new BullishHaramiIndicator(haramiSeries(5, 25, 20, 22));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldTreatSignedZeroContainmentAsInclusive() {
        // 基线数值为 9，因此之前的数值 10 也被算作一个完整的数据点。
        // 阴线前的实体部分在[0.0, 10]区间，而阳线当前部分的实体在[-0.0, 2]区间。这两个部分的底部在数值上为零：包含关系，因此无论 num
        // 工厂如何设置，符号位都不能破坏这一关系。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 9);
        }
        addBar(series, 10, +0.0);
        addBar(series, -0.0, 2);
        assertThat(new BullishHaramiIndicator(series).getValue(6)).isTrue();

        // 控制：在真正不同的非零水平上进行控制。
        BarSeries control = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(control, 0, 9);
        }
        addBar(control, 10, 0.0);
        addBar(control, 1, 2);
        assertThat(new BullishHaramiIndicator(control).getValue(6)).isTrue();
    }

    @Test
    public void shouldNotDetectPatternWhenPreviousBodyIsNotLong() {
        // 前实体与之前的平均实体完全一致（10）：严格大于要求
        BullishHaramiIndicator indicator = new BullishHaramiIndicator(haramiSeries(15, 5, 20, 22));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenCurrentBodyIsNotShort() {
        // 当前实体长度正好为之前平均实体长度的一半（6）：严格小于要求
        BullishHaramiIndicator indicator = new BullishHaramiIndicator(haramiSeries(25, 5, 19, 25));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenCurrentBodyTopExceedsPreviousTop() {
        BullishHaramiIndicator indicator = new BullishHaramiIndicator(haramiSeries(25, 5, 26, 28));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenCurrentBodyBottomIsBelowPreviousBottom() {
        BullishHaramiIndicator indicator = new BullishHaramiIndicator(haramiSeries(25, 5, 3, 5));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldDetectPatternWhenCurrentBodySharesPreviousEndpoint() {
        // 包含边界，当前 bodyTop 等于前一个值
        BullishHaramiIndicator indicator = new BullishHaramiIndicator(haramiSeries(25, 5, 23, 25));
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void shouldNotDetectPatternWhenSecondCandleIsNotBullish() {
        // 反转颜色是合约的一部分：第二根 K 线必须是上涨的，与第一个相反。
        BullishHaramiIndicator indicator = new BullishHaramiIndicator(haramiSeries(25, 5, 22, 20));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void contextOutsidePatternAndBaselineWindowsDoesNotChangeResult() {
        BarSeries downtrend = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        BarSeries uptrend = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 6; i++) {
            addBar(downtrend, 60 - i, 52 - i);
            addBar(uptrend, i, i + 8);
        }
        for (int i = 0; i < 5; i++) {
            addBar(downtrend, 0, 10);
            addBar(uptrend, 0, 10);
        }
        addBar(downtrend, 25, 5);
        addBar(downtrend, 20, 22);
        addBar(uptrend, 25, 5);
        addBar(uptrend, 20, 22);
        // 第 0 至 5 根 K 线位于模式窗口之外（11, 12），并且处于阈值位置。
        // 基线窗口[6..10]和[7..11]；调整这些参数并不重要。
        assertThat(new BullishHaramiIndicator(downtrend).getValue(12)).isTrue();
        assertThat(new BullishHaramiIndicator(uptrend).getValue(12)).isTrue();
    }

    @Test
    public void rollingSeriesAdvancesBeginIndexWithoutChangingBoundary() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 10; i++) {
            addBar(series, 0, 10);
        }
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 10); // 基线在 10..14
        }
        addBar(series, 25, 5); // 之前的指数值为 15
        addBar(series, 20, 22); // 当前索引位置 16
        for (int i = 0; i < 7; i++) {
            addBar(series, 0, 10);
        }
        series.setMaximumBarCount(14); // beginIndex 上升至 10
        BullishHaramiIndicator indicator = new BullishHaramiIndicator(series);
        assertThat(indicator.getValue(15)).isFalse();
        assertThat(indicator.getValue(16)).isTrue();
    }

    @Test
    public void cachedMatchIsInvalidatedWhenBaselineWindowRollsPast() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 10; i++) {
            addBar(series, 0, 10);
        }
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 10); // 基线在 10..14
        }
        addBar(series, 25, 5); // 之前的指数值为 15
        addBar(series, 20, 22); // 当前索引位置 16
        for (int i = 0; i < 7; i++) {
            addBar(series, 0, 10);
        }
        BullishHaramiIndicator indicator = new BullishHaramiIndicator(series);
        assertThat(indicator.getValue(16)).isTrue();
        series.setMaximumBarCount(9); // beginIndex 突破基线窗口
        assertThat(indicator.getValue(16)).isFalse();
    }

    @Test
    public void shouldRespectCustomAveragePeriod() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBar(series, 0, 10);
        addBar(series, 0, 10);
        addBar(series, 0, 10);
        addBar(series, 25, 5); // 之前的指数位置 3
        addBar(series, 20, 22); // 当前索引为 4
        BullishHaramiIndicator indicator = new BullishHaramiIndicator(series, 3);
        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(4);
        assertThat(indicator.getValue(3)).isFalse();
        assertThat(indicator.getValue(4)).isTrue();
    }

    @Test
    public void shouldRejectInvalidConstructorArguments() {
        assertThrows(NullPointerException.class, () -> new BullishHaramiIndicator(null));
        assertThrows(IllegalArgumentException.class, () -> new BullishHaramiIndicator(haramiSeries(25, 5, 20, 22), 0));
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        return List.of(serializationFixture(series, new BullishHaramiIndicator(series), stableIndexes(series)),
                serializationFixture(series, new BullishHaramiIndicator(series, 3), stableIndexes(series)));
    }
}
