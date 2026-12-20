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

public class ThreeBlackCrowsIndicatorTest extends AbstractIndicatorTest<Indicator<Boolean>, Num> {

    /** K 线形态的索引分布：索引 0 至 8 用作基准，索引 9 为阳线，索引 10 至 12 构成三只乌鸦形态。 */
    private static final int PATTERN_INDEX = 12;

    public ThreeBlackCrowsIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void matchesValidThreeBlackCrows() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 9);
        addBar(series, 19, 22, 23, 19); // 索引 9：白色 K 线，区间 4 将乌鸦阈值保持在 0.4
        addBar(series, 21, 18, 21, 17.9); // 索引 10：第一个乌鸦，下影线 0.1
        addBar(series, 20.5, 17, 20.5, 16.95); // 索引 11：第二次下跌
        addBar(series, 19, 16, 19, 15.9); // 指数 12：第三次下跌

        assertTrue(new ThreeBlackCrowsIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void whiteCandleMustBeBullish() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 9);
        addBar(series, 22, 19, 23, 18); // 索引 9：将应为阳线的 K 线改为阴线
        addBar(series, 21, 18, 21, 17.9);
        addBar(series, 20.5, 17, 20.5, 16.95);
        addBar(series, 19, 16, 19, 15.9);

        assertFalse(new ThreeBlackCrowsIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void firstCrowMustBeBearish() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 9);
        addBar(series, 19, 22, 23, 19);
        addBar(series, 18, 21, 22, 17.5); // 索引 10：第一波上涨，看涨
        addBar(series, 20.5, 17, 20.5, 16.95);
        addBar(series, 19, 16, 19, 15.9);

        assertFalse(new ThreeBlackCrowsIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void firstCrowMustHaveShortLowerShadow() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 9);
        addBar(series, 19, 22, 23, 19);
        addBar(series, 21, 18, 21, 17); // 索引 10：下影线 1.0，高于 0.1 x 4.0
        addBar(series, 20.5, 17, 20.5, 16.95);
        addBar(series, 19, 16, 19, 15.9);

        assertFalse(new ThreeBlackCrowsIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void firstCrowOpenBoundaryIsStrict() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 9);
        addBar(series, 19, 22, 23, 19);
        addBar(series, 23, 18, 23, 17.9); // 索引 10：开盘价正好位于白色高点 23
        addBar(series, 20.5, 17, 20.5, 16.95);
        addBar(series, 19, 16, 19, 15.9);

        assertFalse(new ThreeBlackCrowsIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void secondCrowOpenMustBeInsidePreviousBody() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 9);
        addBar(series, 19, 22, 23, 19);
        addBar(series, 21, 18, 21, 17.9);
        addBar(series, 22, 17, 22, 16.95); // 索引 11：开盘价高于前一日开盘价 21
        addBar(series, 19, 16, 19, 15.9);

        assertFalse(new ThreeBlackCrowsIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void secondCrowCloseMustDecline() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 9);
        addBar(series, 19, 22, 23, 19);
        addBar(series, 21, 18, 21, 17.9);
        addBar(series, 20.5, 18.5, 20.5, 16.95); // 索引 11：收盘价不低于 18
        addBar(series, 19, 16, 19, 15.9);

        assertFalse(new ThreeBlackCrowsIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdCrowOpenMustBeInsidePreviousBody() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 9);
        addBar(series, 19, 22, 23, 19);
        addBar(series, 21, 18, 21, 17.9);
        addBar(series, 20.5, 17, 20.5, 16.95);
        addBar(series, 16.5, 16, 16.5, 15.9); // 索引 12：开盘价低于前一日收盘价 17

        assertFalse(new ThreeBlackCrowsIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdCrowCloseMustDecline() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 9);
        addBar(series, 19, 22, 23, 19);
        addBar(series, 21, 18, 21, 17.9);
        addBar(series, 20.5, 17, 20.5, 16.95);
        addBar(series, 19, 17.5, 19, 15.9); // 索引 12：收盘价不低于 17

        assertFalse(new ThreeBlackCrowsIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void shortShadowBoundaryIsInclusive() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 9);
        addBar(series, 19, 22, 23, 19);
        addBar(series, 21, 18, 21, 17.6); // 索引 10：下影线恰好为 0.4 = 0.1 x 范围 4
        addBar(series, 20.5, 17, 20.5, 16.95);
        addBar(series, 19, 16, 19, 15.9);

        assertTrue(new ThreeBlackCrowsIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void contextBeforeBaselineDoesNotChangeResult() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 50, 100, 120, 40); // 自由上下文：外部模式与基线窗口
        }
        addBaselineBars(series, 4);
        addBar(series, 19, 22, 23, 19);
        addBar(series, 21, 18, 21, 17.9);
        addBar(series, 20.5, 17, 20.5, 16.95);
        addBar(series, 19, 16, 19, 15.9);

        assertTrue(new ThreeBlackCrowsIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void contextAfterPatternDoesNotChangeResult() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 9);
        addBar(series, 19, 22, 23, 19);
        addBar(series, 21, 18, 21, 17.9);
        addBar(series, 20.5, 17, 20.5, 16.95);
        addBar(series, 19, 16, 19, 15.9);
        addBar(series, 50, 100, 120, 40); // 超出模式窗口

        assertTrue(new ThreeBlackCrowsIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void falseBeforeWarmUpBoundaryAndTrueAtBoundary() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 5);
        addBar(series, 19, 22, 23, 19); // 索引 5：白色
        addBar(series, 21, 18, 21, 17.9); // index 6: 第一个乌鸦
        addBar(series, 20.5, 17, 20.5, 16.95); // 索引 7：第二次下跌
        addBar(series, 19, 16, 19, 15.9); // index 8: 第三个乌鸦

        ThreeBlackCrowsIndicator indicator = new ThreeBlackCrowsIndicator(series);
        assertEquals(7, indicator.getCountOfUnstableBars());
        for (int i = 0; i < indicator.getCountOfUnstableBars(); i++) {
            assertFalse(indicator.getValue(i), "expected false at " + i);
        }
        assertFalse(indicator.getValue(7)); // 警戒线已释放，但 4 点的白色 K 线使得这一判断不成立
        assertTrue(indicator.getValue(8));
    }

    @Test
    public void matchesWithNonZeroBeginIndexAtWarmUpBoundary() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10); // 指数范围 0-9，被驱逐
        addBaselineBars(series, 5); // 索引 10-14：保留序列的基线
        addBar(series, 19, 22, 23, 19); // 索引 15：白色
        addBar(series, 21, 18, 21, 17.9); // 索引 16：第一次上涨
        addBar(series, 20.5, 17, 20.5, 16.95); // index 17: 第二个乌鸦
        addBar(series, 19, 16, 19, 15.9); // 索引 18：第三个乌鸦
        addBaselineBars(series, 2);
        series.setMaximumBarCount(10);

        ThreeBlackCrowsIndicator indicator = new ThreeBlackCrowsIndicator(series);
        assertFalse(indicator.getValue(17));
        assertTrue(indicator.getValue(18));
    }

    @Test
    public void rejectsInvalidAveragePeriod() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        assertThrows(IllegalArgumentException.class, () -> new ThreeBlackCrowsIndicator(series, 0));
    }

    @Test
    public void nonFiniteShadowIsNotCrows() {
        DoubleNumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).build();
        addBaselineBars(series, 9);
        addBar(series, 19, 22, 23, 19); // 索引 9：白色
        addBar(series, 21, 18, 21, 17.9); // 索引 10：首次上涨
        addBar(series, 20.5, 17, 20.5, 16.95); // 索引 11：第二个 crow
        series.addBar(new NonFiniteBar(series.getBar(series.getEndIndex()).getEndTime(), doubleFactory.numOf(19),
                doubleFactory.numOf(19), doubleFactory.numOf(Double.NaN), doubleFactory.numOf(16))); // 索引 12：第三
                                                                                                     // NaN 低

        assertFalse(new ThreeBlackCrowsIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void nonFiniteLeadingWhiteCandleIsNotCrows() {
        DoubleNumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).build();
        addBaselineBars(series, 9);
        series.addBar(new NonFiniteBar(series.getBar(series.getEndIndex()).getEndTime().minus(Duration.ofHours(12)),
                doubleFactory.numOf(Double.NEGATIVE_INFINITY), doubleFactory.numOf(23), doubleFactory.numOf(19),
                doubleFactory.numOf(22))); // 索引 9：白色 K 线，开盘价无限大，但收盘价、最高价和最低价有限
        addBar(series, 21, 18, 21, 17.9); // 索引 10：首次上涨
        addBar(series, 20.5, 17, 20.5, 16.95); // 索引 11：第二个 crow
        addBar(series, 19, 16, 19, 15.9); // 索引 12：第三个乌鸦

        assertFalse(new ThreeBlackCrowsIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void nullLowOnCrowIsNotCrowsRatherThanThrowing() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 9);
        addBar(series, 19, 22, 23, 19); // index 9: 白色 K 线
        addBar(series, 21, 18, 21, 17.9); // 索引 10：首次上涨
        addBar(series, 20.5, 17, 20.5, 16.95); // 索引 11：第二个 crow
        // 索引 12：第三个乌鸦没有低端点；下影指标将在非有限保护区间之前引用空低点。
        series.barBuilder().openPrice(19).closePrice(16).highPrice(19).lowPrice((Num) null).add();

        assertFalse(new ThreeBlackCrowsIndicator(series).getValue(PATTERN_INDEX));
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        return List.of(serializationFixture(series, new ThreeBlackCrowsIndicator(series), stableIndexes(series)),
                serializationFixture(series, new ThreeBlackCrowsIndicator(series, 3), stableIndexes(series)));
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
