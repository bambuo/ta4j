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

import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class BullishMarubozuIndicatorTest extends AbstractIndicatorTest<Indicator<Boolean>, Num> {

    public BullishMarubozuIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void detectsBullishMarubozuWithDefaults() {
        // 五个实体中有 10 根 K 线的基线，其之前的平均实体为 10，因此，一个严格高于 10 且没有影线的实体符合该模式。
        BarSeries series = marubozuSeries(5, 10.1, 0, 0, true);
        BullishMarubozuIndicator indicator = new BullishMarubozuIndicator(series);

        assertFalse(indicator.getValue(4));
        assertTrue(indicator.getValue(5));
    }

    @Test
    public void bodyBoundaryIsStrict() {
        assertTrue(new BullishMarubozuIndicator(marubozuSeries(5, 10.1, 0, 0, true)).getValue(5));
        assertFalse(new BullishMarubozuIndicator(marubozuSeries(5, 10.0, 0, 0, true)).getValue(5));
        assertFalse(new BullishMarubozuIndicator(marubozuSeries(5, 9.9, 0, 0, true)).getValue(5));
    }

    @Test
    public void overflowingBaselineAveragesStillQualify() {
        // 两根基线 K 线，其实体为 0.75 * Double.MAX_VALUE，超出
        // DoubleNum 直接求和的 SMA 累积值；采用先除后加的方法可以保持平均值的稳定性，因此 MAX_VALUE 形态仍然符合长阳短阴的特征。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        final double baselineBody = 0.75 * Double.MAX_VALUE;
        addBar(series, baselineBody, 0, 0);
        addBar(series, baselineBody, 0, 0);
        addBar(series, Double.MAX_VALUE, 0, 0);
        BullishMarubozuIndicator indicator = new BullishMarubozuIndicator(series, 2);

        assertTrue(indicator.getValue(2));
    }

    @Test
    public void doesNotTriggerForBearishCandle() {
        assertFalse(new BullishMarubozuIndicator(marubozuSeries(5, 10.1, 0, 0, false)).getValue(5));
    }

    @Test
    public void shadowBoundaryIsInclusive() {
        assertTrue(new BullishMarubozuIndicator(marubozuSeries(5, 10.1, 1.0, 1.0, true)).getValue(5));
        assertFalse(new BullishMarubozuIndicator(marubozuSeries(5, 10.1, 1.01, 0, true)).getValue(5));
        assertFalse(new BullishMarubozuIndicator(marubozuSeries(5, 10.1, 0, 1.01, true)).getValue(5));
    }

    @Test
    public void customAveragePeriodShiftsWarmUpBoundary() {
        BarSeries series = marubozuSeries(3, 10.1, 0, 0, true);
        BullishMarubozuIndicator indicator = new BullishMarubozuIndicator(series, 3);
        assertEquals(3, indicator.getCountOfUnstableBars());

        assertFalse(indicator.getValue(2));
        assertTrue(indicator.getValue(3));
    }

    @Test
    public void customThresholdsUseBodyRelativeShadowRatios() {
        BarSeries series = marubozuSeries(5, 10.1, 0.75, 0.75, true);

        BullishMarubozuIndicator relaxed = new BullishMarubozuIndicator(series, 5, 1.0, 0.1, 0.1);
        BullishMarubozuIndicator strict = new BullishMarubozuIndicator(series, 5, 1.0, 0.05, 0.05);

        assertTrue(relaxed.getValue(5));
        assertFalse(strict.getValue(5));
    }

    @Test
    public void rejectsInvalidCustomThresholds() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();

        assertThrows(IllegalArgumentException.class, () -> new BullishMarubozuIndicator(series, 5, 0, 0.1, 0.1));
        assertThrows(IllegalArgumentException.class,
                () -> new BullishMarubozuIndicator(series, 5, Double.NaN, 0.1, 0.1));
        assertThrows(IllegalArgumentException.class, () -> new BullishMarubozuIndicator(series, 5, 1, -0.1, 0.1));
        assertThrows(IllegalArgumentException.class,
                () -> new BullishMarubozuIndicator(series, 5, 1, 0.1, Double.POSITIVE_INFINITY));
    }

    @Test
    public void rejectsAveragePeriodBelowOne() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();

        assertThrows(IllegalArgumentException.class, () -> new BullishMarubozuIndicator(series, 0));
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
        addBar(control, 10.1, 0, 0);

        BarSeries varied = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBar(varied, 50, 10, 10);
        addBar(varied, 2, 4, 22);
        addBar(varied, 99, 2, 9);
        for (int i = 0; i < 3; i++) {
            addBar(varied, 10, 0, 0);
        }
        addBar(varied, 10.1, 0, 0);

        BullishMarubozuIndicator controlIndicator = new BullishMarubozuIndicator(control, 3);
        BullishMarubozuIndicator variedIndicator = new BullishMarubozuIndicator(varied, 3);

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
        addBar(series, 10.1, 0, 0);
        for (int i = 0; i < 4; i++) {
            addBar(series, 10, 0, 0);
        }
        series.setMaximumBarCount(10);

        BullishMarubozuIndicator indicator = new BullishMarubozuIndicator(series);

        assertEquals(10, series.getBeginIndex());
        assertFalse(indicator.getValue(14));
        assertTrue(indicator.getValue(15));
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        return List.of(serializationFixture(series, new BullishMarubozuIndicator(series), stableIndexes(series)),
                serializationFixture(series, new BullishMarubozuIndicator(series, 5), stableIndexes(series)),
                serializationFixture(series, new BullishMarubozuIndicator(series, 5, 1.0, 0.1, 0.1),
                        stableIndexes(series)));
    }

    /**
     * 构建 {@code period} 个主体为 10 的 K 线，随后是一个具有给定主体、影线和方向的模式 K
     * 线（对于看涨行情，为开盘价/收盘价的比值；对于看跌行情，为开盘价/收盘价的比值）。
     */
    private BarSeries marubozuSeries(int period, double body, double upperShadow, double lowerShadow, boolean bullish) {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < period; i++) {
            addBar(series, 10, 0, 0);
        }
        final double open = bullish ? 0 : body;
        final double close = bullish ? body : 0;
        final double high = Math.max(open, close) + upperShadow;
        final double low = Math.min(open, close) - lowerShadow;
        series.barBuilder().openPrice(open).closePrice(close).highPrice(high).lowPrice(low).add();
        return series;
    }

    private void addBar(BarSeries series, double body, double upperShadow, double lowerShadow) {
        final double open = 0;
        final double close = body;
        final double high = close + upperShadow;
        final double low = open - lowerShadow;
        series.barBuilder().openPrice(open).closePrice(close).highPrice(high).lowPrice(low).add();
    }
}
