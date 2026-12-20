/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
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

public class HangingManIndicatorTest extends AbstractIndicatorTest<Indicator<Boolean>, Num> {

    public HangingManIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void detectsHangingManWithDefaults() {
        // 五个实体 K 线，每根 K 线的 10/范围部分各为 10，这样形成的实体阈值就是
        // 0.5 * 10 = 5，一个阴影阈值等于 2.0 * 10 = 20，以及一个范围阈值
        // 0.1 * 10 = 1 实体 1，下影线 21，上影线 0，实实体上沿部相等
        // 至前一个高点 10：倒V 形态
        BarSeries series = hangingManSeries(5, 1.0, 0, 21, 10);
        HangingManIndicator indicator = new HangingManIndicator(series);

        assertFalse(indicator.getValue(4));
        assertTrue(indicator.getValue(5));
    }

    @Test
    public void bodyBoundaryIsStrict() {
        assertTrue(new HangingManIndicator(hangingManSeries(5, 4.9, 0, 21, 10)).getValue(5));
        assertFalse(new HangingManIndicator(hangingManSeries(5, 5.0, 0, 21, 10)).getValue(5));
        assertFalse(new HangingManIndicator(hangingManSeries(5, 6.0, 0, 21, 10)).getValue(5));
    }

    @Test
    public void lowerShadowBoundaryIsStrict() {
        assertTrue(new HangingManIndicator(hangingManSeries(5, 1.0, 0, 21, 10)).getValue(5));
        assertFalse(new HangingManIndicator(hangingManSeries(5, 1.0, 0, 20, 10)).getValue(5));
        assertFalse(new HangingManIndicator(hangingManSeries(5, 1.0, 0, 19, 10)).getValue(5));
    }

    @Test
    public void upperShadowBoundaryIsInclusive() {
        assertTrue(new HangingManIndicator(hangingManSeries(5, 1.0, 1.0, 21, 10)).getValue(5));
        assertFalse(new HangingManIndicator(hangingManSeries(5, 1.0, 1.01, 21, 10)).getValue(5));
    }

    @Test
    public void bodyTopNearBoundaryIsInclusive() {
        assertTrue(new HangingManIndicator(hangingManSeries(5, 1.0, 0, 21, 11.0)).getValue(5));
        assertFalse(new HangingManIndicator(hangingManSeries(5, 1.0, 0, 21, 12.0)).getValue(5));
    }

    @Test
    public void customAveragePeriodShiftsWarmUpBoundary() {
        BarSeries series = hangingManSeries(3, 1.0, 0, 21, 10);
        HangingManIndicator indicator = new HangingManIndicator(series, 3);
        assertEquals(3, indicator.getCountOfUnstableBars());

        assertFalse(indicator.getValue(2));
        assertTrue(indicator.getValue(3));
    }

    @Test
    public void rejectsAveragePeriodBelowOne() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();

        assertThrows(IllegalArgumentException.class, () -> new HangingManIndicator(series, 0));
    }

    @Test
    public void nonFinitePriorHighIsNotAHangingMan() {
        DoubleNumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).build();
        for (int i = 0; i < 4; i++) {
            addBar(series, 10, 0, 0);
        }
        series.addBar(new NonFiniteBar(series.getBar(series.getEndIndex()).getEndTime().minus(Duration.ofHours(12)),
                doubleFactory.numOf(0), doubleFactory.numOf(Double.NaN), doubleFactory.numOf(0),
                doubleFactory.numOf(10)));
        addHangingManBar(series, 1.0, 0, 21, 10);

        assertFalse(new HangingManIndicator(series).getValue(5));
    }

    @Test
    public void nullOpenIsNotAHangingMan() {
        // K 线实现可能会显示空开价；之前的近似检查不应因此出现崩溃问题，也不应将该 K 线图归类。
        DoubleNumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 10, 0, 0);
        }
        series.addBar(new NonFiniteBar(series.getBar(series.getEndIndex()).getEndTime().minus(Duration.ofHours(12)),
                null, doubleFactory.numOf(10), doubleFactory.numOf(0), doubleFactory.numOf(0)));

        assertFalse(new HangingManIndicator(series).getValue(5));
    }

    @Test
    public void contextBeforeBaselineWindowDoesNotChangeResult() {
        // 在索引 6 出现的 3 周期 K 线形态中，基期窗口为[3, 5]，因此索引 3 之前的 K 线不应影响结果。
        BarSeries control = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 3; i++) {
            addBar(control, 10, 0, 0);
        }
        for (int i = 0; i < 3; i++) {
            addBar(control, 10, 0, 0);
        }
        addHangingManBar(control, 1.0, 0, 21, 10);

        BarSeries varied = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBar(varied, 50, 10, 10);
        addBar(varied, 2, 4, 22);
        addBar(varied, 99, 2, 9);
        for (int i = 0; i < 3; i++) {
            addBar(varied, 10, 0, 0);
        }
        addHangingManBar(varied, 1.0, 0, 21, 10);

        HangingManIndicator controlIndicator = new HangingManIndicator(control, 3);
        HangingManIndicator variedIndicator = new HangingManIndicator(varied, 3);

        assertTrue(controlIndicator.getValue(6));
        assertTrue(variedIndicator.getValue(6));
    }

    @Test
    public void rollingSeriesWithNonzeroBeginIndex() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 10; i++) {
            addBar(series, 10, 0, 0);
        }
        for (int i = 0; i < 5; i++) {
            addBar(series, 10, 0, 0);
        }
        addHangingManBar(series, 1.0, 0, 21, 10);
        for (int i = 0; i < 4; i++) {
            addBar(series, 10, 0, 0);
        }
        series.setMaximumBarCount(10);

        HangingManIndicator indicator = new HangingManIndicator(series);

        assertEquals(10, series.getBeginIndex());
        assertFalse(indicator.getValue(14));
        assertTrue(indicator.getValue(15));
    }

    @Test
    public void nearBaselineOverflowDoesNotAcceptFarBodyTop() {
        // 上一个周期的第 1 根 K 线，持续时间为 2 * 双倍时间。MAX_VALUE
        // 的溢出使得恢复后的全尺度前平均范围无限延伸，这使得全尺度的接近检查变得微不足道，从而错误地接受了这一结果
        // 实实体上沿部呈倒挂形态；半比例比较结果必须拒绝这一情况。
        final double max = Double.MAX_VALUE;
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().openPrice(0.5 * max).closePrice(0.4 * max).highPrice(max).lowPrice(-max).add();
        series.barBuilder().openPrice(0.48 * max).closePrice(0.5 * max).highPrice(0.58 * max).lowPrice(0.1 * max).add();

        HangingManIndicator hangingMan = new HangingManIndicator(series, 1);

        assertFalse(hangingMan.getValue(1));
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        return List.of(serializationFixture(series, new HangingManIndicator(series), stableIndexes(series)),
                serializationFixture(series, new HangingManIndicator(series, 5), stableIndexes(series)));
    }

    /**
     * 构建 {@code period} 实体长度和振幅均为 10 的基线 K 线（之前的高点为 10），随后出现一个具有给定实体、上影、下影和实体上沿的模式
     * K 线（该形态为阴线：开盘价等于实体上沿）。
     */
    private BarSeries hangingManSeries(int period, double body, double upperShadow, double lowerShadow,
            double bodyTop) {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < period; i++) {
            addBar(series, 10, 0, 0);
        }
        final double open = bodyTop;
        final double close = bodyTop - body;
        final double high = open + upperShadow;
        final double low = close - lowerShadow;
        series.barBuilder().openPrice(open).closePrice(close).highPrice(high).lowPrice(low).add();
        return series;
    }

    private void addHangingManBar(BarSeries series, double body, double upperShadow, double lowerShadow,
            double bodyTop) {
        final double open = bodyTop;
        final double close = bodyTop - body;
        final double high = open + upperShadow;
        final double low = close - lowerShadow;
        series.barBuilder().openPrice(open).closePrice(close).highPrice(high).lowPrice(low).add();
    }

    private void addBar(BarSeries series, double body, double upperShadow, double lowerShadow) {
        final double open = 0;
        final double close = body;
        final double high = close + upperShadow;
        final double low = open - lowerShadow;
        series.barBuilder().openPrice(open).closePrice(close).highPrice(high).lowPrice(low).add();
    }
}
