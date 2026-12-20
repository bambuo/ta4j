/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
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
import org.ta4j.core.mocks.NonFiniteBar;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class ThreeInsideUpIndicatorTest extends AbstractIndicatorTest<Indicator<Boolean>, Num> {

    /**
     * K 线形态的索引分布：第 0 至 9 根用于自适应基准，第 10 至 12 根构成形态。
     */
    private static final int PATTERN_INDEX = 12;

    public ThreeInsideUpIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void matchesValidThreeInsideUp() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19); // 第一根 K 线：看跌长阳线
        addBar(series, 22, 22.5, 23, 21.5); // 第二：第一个主体内的短周期
        addBar(series, 29, 33, 34, 28); // 第三点：上涨收盘时，距离开盘价的距离应超过 30%

        assertTrue(new ThreeInsideUpIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void customAveragePeriodGatesPatternOnExtendedBaseline() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 22, 22.5, 23, 21.5);
        addBar(series, 29, 33, 34, 28);

        assertTrue(new ThreeInsideUpIndicator(series, CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD)
                .getValue(PATTERN_INDEX));
        // 在索引为 11 时，一个包含 20 根 K 线的基线无法在“哈里姆”形态之后完成，因此，延长的周期会抑制原本应该出现的匹配模式。
        assertFalse(new ThreeInsideUpIndicator(series, 20).getValue(PATTERN_INDEX));
    }

    @Test
    public void firstBarMustBeBearish() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 20, 30, 31, 19); // 第一根为阳线
        addBar(series, 22, 22.5, 23, 21.5);
        addBar(series, 29, 33, 34, 28);

        assertFalse(new ThreeInsideUpIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void firstBarMustHaveLongBody() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 21, 20, 22, 19); // 第一：主体部分 1，不高于主体部分 2 的平均水平
        addBar(series, 22, 22.5, 23, 21.5);
        addBar(series, 29, 33, 34, 28);

        assertFalse(new ThreeInsideUpIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void secondBarMustHaveShortBody() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 22, 25, 25.5, 21.5); // 第二行：实体长度 3，短实体阈值 1.8
        addBar(series, 29, 33, 34, 28);

        assertFalse(new ThreeInsideUpIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void secondBarMustBeInsideFirstBody() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 31, 31.5, 32, 30.5); // 秒：第一根阳线之外的阴线部分 [20, 30]
        addBar(series, 29, 33, 34, 28);

        assertFalse(new ThreeInsideUpIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdCloseBoundaryIsStrict() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 22, 22.5, 23, 21.5);
        addBar(series, 29, 30, 30.5, 28.5); // 第三：收盘价正好等于第一天的开盘价 30

        assertFalse(new ThreeInsideUpIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdCloseJustBeyondFirstOpenMatches() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 22, 22.5, 23, 21.5);
        addBar(series, 29, 30.01, 31, 28.5); // 第三：收盘价略高于第一天的开盘价 30

        assertTrue(new ThreeInsideUpIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdBarMustBeBullish() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 22, 22.5, 23, 21.5);
        addBar(series, 34, 31, 35, 30); // 第三：以第一开盘价 30%的位垒为低点收盘，但收盘仍高于该位垒

        assertFalse(new ThreeInsideUpIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdCloseBelowFirstOpenFails() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 22, 22.5, 23, 21.5);
        addBar(series, 28.5, 29.5, 30, 28); // 第三：收盘价低于首次开盘价 30 个单位

        assertFalse(new ThreeInsideUpIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdBarWithNonFiniteOpenDoesNotMatch() {
        DoubleNumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 22, 22.5, 23, 21.5);
        series.addBar(
                new NonFiniteBar(series.getBar(series.getEndIndex()).getEndTime(), doubleFactory.numOf(Double.NaN),
                        doubleFactory.numOf(34), doubleFactory.numOf(28), doubleFactory.numOf(33))); // 第三：NaN 开盘价

        assertFalse(new ThreeInsideUpIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdBarWithNonFiniteCloseDoesNotMatch() {
        DoubleNumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 22, 22.5, 23, 21.5);
        series.addBar(new NonFiniteBar(series.getBar(series.getEndIndex()).getEndTime(), doubleFactory.numOf(29),
                doubleFactory.numOf(34), doubleFactory.numOf(28), doubleFactory.numOf(Double.NaN))); // 第三：NaN 收盘

        assertFalse(new ThreeInsideUpIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void contextBeforeBaselineDoesNotChangeResult() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 50, 100, 120, 40); // 自由上下文：外部模式与基线窗口
        }
        addBaselineBars(series, 5);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 22, 22.5, 23, 21.5);
        addBar(series, 29, 33, 34, 28);

        assertTrue(new ThreeInsideUpIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void contextAfterPatternDoesNotChangeResult() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 22, 22.5, 23, 21.5);
        addBar(series, 29, 33, 34, 28);
        addBar(series, 50, 100, 120, 40); // 超出模式窗口

        assertTrue(new ThreeInsideUpIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void falseBeforeWarmUpBoundaryAndTrueAtBoundary() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 5);
        addBar(series, 30, 20, 31, 19); // 索引 5：第一个
        addBar(series, 22, 22.5, 23, 21.5); // 索引 6：第二低点
        addBar(series, 29, 33, 34, 28); // 索引 7：第三个

        ThreeInsideUpIndicator indicator = new ThreeInsideUpIndicator(series);
        assertEquals(7, indicator.getCountOfUnstableBars());
        for (int i = 0; i < indicator.getCountOfUnstableBars(); i++) {
            assertFalse(indicator.getValue(i), "expected false at " + i);
        }
        assertTrue(indicator.getValue(7));
    }

    @Test
    public void matchesWithNonZeroBeginIndexAtWarmUpBoundary() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10); // 指数范围 0-9，被驱逐
        addBaselineBars(series, 5); // 索引 10-14：保留序列的基线
        addBar(series, 30, 20, 31, 19); // 索引 15：第一个
        addBar(series, 22, 22.5, 23, 21.5); // 索引 16：第二
        addBar(series, 29, 33, 34, 28); // 索引 17：第三个
        addBaselineBars(series, 2);
        series.setMaximumBarCount(10);

        ThreeInsideUpIndicator indicator = new ThreeInsideUpIndicator(series);
        assertFalse(indicator.getValue(16));
        assertTrue(indicator.getValue(17));
    }

    @Test
    public void cachedMatchIsInvalidatedWhenBaselineWindowRollsPast() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 15; i++) {
            addBar(series, 0, 10, 10, 0); // 基线数据在 10..14 之间
        }
        addBar(series, 25, 5, 25, 5); // 第一个出现在索引 15 处
        addBar(series, 20, 22, 22, 20); // 索引 16 处的秒数
        addBar(series, 23, 26, 26, 23); // 第三个出现在索引 17 处
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        ThreeInsideUpIndicator indicator = new ThreeInsideUpIndicator(series);
        assertTrue(indicator.getValue(17));
        series.setMaximumBarCount(9); // beginIndex 突破基线窗口
        assertFalse(indicator.getValue(17));
    }

    @Test
    public void rejectsInvalidAveragePeriod() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        assertThrows(IllegalArgumentException.class, () -> new ThreeInsideUpIndicator(series, 0));
    }

    @Test
    public void nestedHaramiSharesTheInternedThresholdSupport() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 3);
        ThreeInsideUpIndicator indicator = new ThreeInsideUpIndicator(series, 3);

        assertSame(CandleThresholdSupport.forSeries(series, 3), indicator.harami.thresholds);
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        return List.of(serializationFixture(series, new ThreeInsideUpIndicator(series), stableIndexes(series)),
                serializationFixture(series, new ThreeInsideUpIndicator(series, 3), stableIndexes(series)));
    }

    private void addBaselineBars(BarSeries series, int count) {
        for (int i = 0; i < count; i++) {
            addBar(series, 10, 12, 13, 9); // 看涨，阳线 2，区间 4
        }
    }

    private void addBar(BarSeries series, double open, double close, double high, double low) {
        series.barBuilder().openPrice(open).closePrice(close).highPrice(high).lowPrice(low).add();
    }
}
