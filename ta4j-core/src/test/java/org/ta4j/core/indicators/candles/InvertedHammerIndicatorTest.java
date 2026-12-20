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

public class InvertedHammerIndicatorTest extends AbstractIndicatorTest<Indicator<Boolean>, Num> {

    public InvertedHammerIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void detectsInvertedHammerWithDefaults() {
        // 五个实体 K 线，每根 K 线的 10/范围部分各为 10，这样形成的实体阈值就是
        // 0.5 * 10 = 5，一个阴影阈值等于 2.0 * 10 = 20，以及一个范围阈值
        // 0.1 * 10 = 1 体 1，上影 21，下影 0，开盘价
        // 严格低于前一交易日的收盘价 10: 倒锤形态。
        BarSeries series = invertedHammerSeries(5, 1.0, 21, 0, 9.9);
        InvertedHammerIndicator indicator = new InvertedHammerIndicator(series);

        assertFalse(indicator.getValue(4));
        assertTrue(indicator.getValue(5));
    }

    @Test
    public void bodyBoundaryIsStrict() {
        assertTrue(new InvertedHammerIndicator(invertedHammerSeries(5, 4.9, 21, 0, 9.9)).getValue(5));
        assertFalse(new InvertedHammerIndicator(invertedHammerSeries(5, 5.0, 21, 0, 9.9)).getValue(5));
        assertFalse(new InvertedHammerIndicator(invertedHammerSeries(5, 6.0, 21, 0, 9.9)).getValue(5));
    }

    @Test
    public void upperShadowBoundaryIsStrict() {
        assertTrue(new InvertedHammerIndicator(invertedHammerSeries(5, 1.0, 21, 0, 9.9)).getValue(5));
        assertFalse(new InvertedHammerIndicator(invertedHammerSeries(5, 1.0, 20, 0, 9.9)).getValue(5));
        assertFalse(new InvertedHammerIndicator(invertedHammerSeries(5, 1.0, 19, 0, 9.9)).getValue(5));
    }

    @Test
    public void lowerShadowBoundaryIsInclusive() {
        assertTrue(new InvertedHammerIndicator(invertedHammerSeries(5, 1.0, 21, 1.0, 9.9)).getValue(5));
        assertFalse(new InvertedHammerIndicator(invertedHammerSeries(5, 1.0, 21, 1.01, 9.9)).getValue(5));
    }

    @Test
    public void gapBoundaryIsStrict() {
        assertTrue(new InvertedHammerIndicator(invertedHammerSeries(5, 1.0, 21, 0, 9.9)).getValue(5));
        assertFalse(new InvertedHammerIndicator(invertedHammerSeries(5, 1.0, 21, 0, 10.0)).getValue(5));
        assertFalse(new InvertedHammerIndicator(invertedHammerSeries(5, 1.0, 21, 0, 10.1)).getValue(5));
    }

    @Test
    public void signedZeroOpenAgainstZeroPriorCloseIsNotAGapDown() {
        // DoubleNum 订单的成交价格为-0.0，低于 0.0，因此开盘价为-0.0，针对的是
        // 先关闭+0.0 会被误读为下跌的缺口；价格必须保持相等，不能有任何差异。
        BarSeries equalZeros = zeroCloseBaseline();
        equalZeros.barBuilder().openPrice(-0.0).closePrice(1.0).highPrice(22.0).lowPrice(-0.0).add();
        assertFalse(new InvertedHammerIndicator(equalZeros).getValue(5));

        // 控制：真正的低开是需要的向下突破。
        BarSeries genuineGap = zeroCloseBaseline();
        genuineGap.barBuilder().openPrice(-0.5).closePrice(1.0).highPrice(22.0).lowPrice(-0.5).add();
        assertTrue(new InvertedHammerIndicator(genuineGap).getValue(5));
    }

    @Test
    public void customAveragePeriodShiftsWarmUpBoundary() {
        BarSeries series = invertedHammerSeries(3, 1.0, 21, 0, 9.9);
        InvertedHammerIndicator indicator = new InvertedHammerIndicator(series, 3);
        assertEquals(3, indicator.getCountOfUnstableBars());

        assertFalse(indicator.getValue(2));
        assertTrue(indicator.getValue(3));
    }

    @Test
    public void rejectsAveragePeriodBelowOne() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();

        assertThrows(IllegalArgumentException.class, () -> new InvertedHammerIndicator(series, 0));
    }

    @Test

    public void nonFinitePriorCloseIsNotAnInvertedHammer() {
        DoubleNumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).build();
        for (int i = 0; i < 4; i++) {
            addBar(series, 10, 0, 0);
        }
        series.addBar(new NonFiniteBar(series.getBar(series.getEndIndex()).getEndTime().minus(Duration.ofHours(12)),
                doubleFactory.numOf(0), doubleFactory.numOf(Double.POSITIVE_INFINITY), doubleFactory.numOf(0),
                doubleFactory.numOf(Double.POSITIVE_INFINITY)));
        addInvertedHammerBar(series, 1.0, 21, 0, 9.9);

        assertFalse(new InvertedHammerIndicator(series).getValue(5));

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
        addInvertedHammerBar(control, 1.0, 21, 0, 9.9);

        BarSeries varied = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBar(varied, 50, 10, 10);
        addBar(varied, 2, 4, 22);
        addBar(varied, 99, 2, 9);
        for (int i = 0; i < 3; i++) {
            addBar(varied, 10, 0, 0);
        }
        addInvertedHammerBar(varied, 1.0, 21, 0, 9.9);

        InvertedHammerIndicator controlIndicator = new InvertedHammerIndicator(control, 3);
        InvertedHammerIndicator variedIndicator = new InvertedHammerIndicator(varied, 3);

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
        addInvertedHammerBar(series, 1.0, 21, 0, 9.9);
        for (int i = 0; i < 4; i++) {
            addBar(series, 10, 0, 0);
        }
        series.setMaximumBarCount(10);

        InvertedHammerIndicator indicator = new InvertedHammerIndicator(series);

        assertEquals(10, series.getBeginIndex());
        assertFalse(indicator.getValue(14));
        assertTrue(indicator.getValue(15));
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        return List.of(serializationFixture(series, new InvertedHammerIndicator(series), stableIndexes(series)),
                serializationFixture(series, new InvertedHammerIndicator(series, 5), stableIndexes(series)));
    }

    /**
     * 构建 {@code period} 实体长度和振幅均为 10 的基线 K 线（之前收盘价为
     * 10），随后出现一个具有给定实体、上影线、下影线以及开盘价的模式 K 线（该模式 K 线为看涨形态：收盘价等于开盘价加上实体）。
     */
    private BarSeries invertedHammerSeries(int period, double body, double upperShadow, double lowerShadow,
            double open) {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < period; i++) {
            addBar(series, 10, 0, 0);
        }
        final double close = open + body;
        final double high = close + upperShadow;
        final double low = open - lowerShadow;
        series.barBuilder().openPrice(open).closePrice(close).highPrice(high).lowPrice(low).add();
        return series;
    }

    private void addInvertedHammerBar(BarSeries series, double body, double upperShadow, double lowerShadow,
            double open) {
        final double close = open + body;
        final double high = close + upperShadow;
        final double low = open - lowerShadow;
        series.barBuilder().openPrice(open).closePrice(close).highPrice(high).lowPrice(low).add();
    }

    private void addBar(BarSeries series, double body, double upperShadow, double lowerShadow) {
        final double open = 0;
        final double close = body;
        final double high = close + upperShadow;
        final double low = open - lowerShadow;
        series.barBuilder().openPrice(open).closePrice(close).highPrice(high).lowPrice(low).add();
    }

    /**
     * 构建五根阳线，每根阳线的长度分别为 10/范围 10，收盘价为+0.0。
     */
    private BarSeries zeroCloseBaseline() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            series.barBuilder().openPrice(-10).closePrice(0.0).highPrice(0.0).lowPrice(-10).add();
        }
        return series;
    }
}
