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

public class BearishHaramiIndicatorTest extends AbstractIndicatorTest<Indicator<Boolean>, Num> {

    public BearishHaramiIndicatorTest(NumFactory numFactory) {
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

    // 5 条基线 K 线，其体部长度为 10（开盘价 0，收盘价 10），随后出现一个较长的看涨体部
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
        BearishHaramiIndicator indicator = new BearishHaramiIndicator(haramiSeries(5, 25, 22, 20));
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void shouldCountUnstableBars() {
        BearishHaramiIndicator indicator = new BearishHaramiIndicator(haramiSeries(5, 25, 22, 20));
        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(6);
    }

    @Test
    public void shouldReturnFalseBeforeStableBoundary() {
        BearishHaramiIndicator indicator = new BearishHaramiIndicator(haramiSeries(5, 25, 22, 20));
        for (int i = 0; i < 6; i++) {
            assertThat(indicator.getValue(i)).isFalse();
        }
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void shouldNotDetectPatternWhenPreviousCandleIsBearish() {
        BearishHaramiIndicator indicator = new BearishHaramiIndicator(haramiSeries(25, 5, 22, 20));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldTreatSignedZeroContainmentAsInclusive() {
        // 基线数值为 9，因此之前的数值 10 也被算作一个完整的数据点。
        // 看涨的前一实体[0.0, 10]和看跌的当前实体[-0.0, 2]在数值上相交于零点：包含关系意味着无论 num factory
        // 如何，符号位都不能破坏这一关系。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 9);
        }
        addBar(series, 0.0, 10);
        addBar(series, 2, -0.0);
        assertThat(new BearishHaramiIndicator(series).getValue(6)).isTrue();

        // 控制：在真正不同的非零水平上进行控制。
        BarSeries control = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(control, 0, 9);
        }
        addBar(control, 0.0, 10);
        addBar(control, 2, 1);
        assertThat(new BearishHaramiIndicator(control).getValue(6)).isTrue();
    }

    @Test
    public void shouldNotDetectPatternWhenPreviousBodyIsNotLong() {
        // 前实体与之前的平均实体完全一致（10）：严格大于要求
        BearishHaramiIndicator indicator = new BearishHaramiIndicator(haramiSeries(5, 15, 22, 20));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenCurrentBodyIsNotShort() {
        // 当前实体长度正好为之前平均实体长度的一半（6）：严格小于要求
        BearishHaramiIndicator indicator = new BearishHaramiIndicator(haramiSeries(5, 25, 25, 19));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenCurrentBodyTopExceedsPreviousTop() {
        BearishHaramiIndicator indicator = new BearishHaramiIndicator(haramiSeries(5, 25, 28, 26));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenCurrentBodyBottomIsBelowPreviousBottom() {
        BearishHaramiIndicator indicator = new BearishHaramiIndicator(haramiSeries(5, 25, 5, 3));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldDetectPatternWhenCurrentBodySharesPreviousEndpoint() {
        // 包含边界，当前 bodyTop 等于前一个值
        BearishHaramiIndicator indicator = new BearishHaramiIndicator(haramiSeries(5, 25, 25, 23));
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void shouldNotDetectPatternWhenSecondCandleIsNotBearish() {
        // 反转颜色是合约的一部分：第二根 K 线必须是下跌的，与第一根 K 线相反
        BearishHaramiIndicator indicator = new BearishHaramiIndicator(haramiSeries(5, 25, 20, 22));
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
        addBar(downtrend, 5, 25);
        addBar(downtrend, 22, 20);
        addBar(uptrend, 5, 25);
        addBar(uptrend, 22, 20);
        // 第 0 至 5 根 K 线位于模式窗口之外（11, 12），并且处于阈值位置。
        // 基线窗口[6..10]和[7..11]；调整这些参数并不重要。
        assertThat(new BearishHaramiIndicator(downtrend).getValue(12)).isTrue();
        assertThat(new BearishHaramiIndicator(uptrend).getValue(12)).isTrue();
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
        addBar(series, 5, 25); // 之前的指数值为 15
        addBar(series, 22, 20); // 当前索引位置 16
        for (int i = 0; i < 7; i++) {
            addBar(series, 0, 10);
        }
        series.setMaximumBarCount(14); // beginIndex 上升至 10
        BearishHaramiIndicator indicator = new BearishHaramiIndicator(series);
        assertThat(indicator.getValue(15)).isFalse();
        assertThat(indicator.getValue(16)).isTrue();
    }

    @Test
    public void shouldRespectCustomAveragePeriod() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBar(series, 0, 10);
        addBar(series, 0, 10);
        addBar(series, 0, 10);
        addBar(series, 5, 25); // 之前的指数位置 3
        addBar(series, 22, 20); // 当前索引为 4
        BearishHaramiIndicator indicator = new BearishHaramiIndicator(series, 3);
        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(4);
        assertThat(indicator.getValue(3)).isFalse();
        assertThat(indicator.getValue(4)).isTrue();
    }

    @Test
    public void shouldRejectInvalidConstructorArguments() {
        assertThrows(NullPointerException.class, () -> new BearishHaramiIndicator(null));
        assertThrows(IllegalArgumentException.class, () -> new BearishHaramiIndicator(haramiSeries(5, 25, 22, 20), 0));
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        return List.of(serializationFixture(series, new BearishHaramiIndicator(series), stableIndexes(series)),
                serializationFixture(series, new BearishHaramiIndicator(series, 3), stableIndexes(series)));
    }
}
