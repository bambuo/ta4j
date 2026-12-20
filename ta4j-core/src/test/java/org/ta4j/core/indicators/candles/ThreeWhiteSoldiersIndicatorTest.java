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
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.NonFiniteBar;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class ThreeWhiteSoldiersIndicatorTest extends AbstractIndicatorTest<Indicator<Boolean>, Num> {

    /**
     * K 线形态的索引分布：第 0 至 9 根用于自适应基准，第 10 至 12 根构成形态。
     */
    private static final int PATTERN_INDEX = 12;

    public ThreeWhiteSoldiersIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void matchesValidThreeWhiteSoldiers() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 15, 18, 18, 14.9); // index 10: 第一个士兵
        addBar(series, 16.5, 20, 20, 16); // 索引 11：第二士兵，开盘价位于第一波上涨区间之内
        addBar(series, 18, 22, 22, 17.9); // 索引 12：第三名士兵，开盘位于第二实体内部

        assertTrue(new ThreeWhiteSoldiersIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void firstSoldierMustBeBullish() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 15, 14, 15.2, 13.8); // 索引 10：第一名士兵，熊势，上影较短
        addBar(series, 14.5, 16.5, 16.5, 14); // 开盘价在第一个交易区间内[14, 15]
        addBar(series, 15.5, 17, 17, 15.1); // 开盘价在第二个区间[14.5, 16.5]内

        assertFalse(new ThreeWhiteSoldiersIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void firstSoldierMustHaveShortUpperShadow() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 15, 18, 19, 14.9); // 索引 10：上影线 1.0，高于 0.1 x 4.0
        addBar(series, 16.5, 20, 20, 16);
        addBar(series, 18, 22, 22, 17.9);

        assertFalse(new ThreeWhiteSoldiersIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void secondSoldierOpenMustBeInsideFirstBody() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 15, 18, 18, 14.9);
        addBar(series, 18.5, 20, 20, 16); // 索引 11：开盘价高于第一个交易日的较高点 18
        addBar(series, 18, 22, 22, 17.9);

        assertFalse(new ThreeWhiteSoldiersIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void secondSoldierCloseMustAdvance() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 15, 18, 18, 14.9);
        addBar(series, 16.5, 17.5, 17.5, 16); // 索引 11：收盘价不超过 18
        addBar(series, 17, 17.8, 17.8, 16.9); // 开盘价在第二个区间[16.5, 17.5]内

        assertFalse(new ThreeWhiteSoldiersIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdSoldierOpenMustBeInsideSecondBody() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 15, 18, 18, 14.9);
        addBar(series, 16.5, 20, 20, 16);
        addBar(series, 20.5, 22, 22, 17.9); // 索引 12：开盘价高于第二波体高点的 20 倍

        assertFalse(new ThreeWhiteSoldiersIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdSoldierCloseMustAdvance() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 15, 18, 18, 14.9);
        addBar(series, 16.5, 20, 20, 16);
        addBar(series, 18, 19.5, 19.5, 17.9); // 索引 12：收盘价不超过 20

        assertFalse(new ThreeWhiteSoldiersIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdSoldierMustHaveShortUpperShadow() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 15, 18, 18, 14.9);
        addBar(series, 16.5, 20, 20, 16);
        addBar(series, 18, 22, 22.6, 17.9); // index 12: 上影长度达到 0.6，超过 0.372 的阈值

        assertFalse(new ThreeWhiteSoldiersIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void shortShadowBoundaryIsInclusive() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 15, 18, 18.4, 14.9); // 索引 10：上影长度恰好为 0.4，即 0.1 x 范围 4
        addBar(series, 16.5, 20, 20, 16);
        addBar(series, 18, 22, 22, 17.9);

        assertTrue(new ThreeWhiteSoldiersIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void signedZeroOpenAtBodyBottomCountsAsContainment() {
        // 第一个主体的底部为+0.0，第二个主体从-0.0 开始：
        // 数值相等的端点必须被视为包含关系，否则 DoubleNum 会拒绝这种排序，因为-0.0 会排在+0.0 的下方。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 0.0, 5, 5, -0.0); // 索引 10：第一名士兵，实体下沿 +0.0
        addBar(series, -0.0, 6, 6, -1); // 索引 11：第二个士兵的开启价格为 -0.0
        addBar(series, 0.5, 7, 7, 0); // 指数 12：第三支线位于第二实体内

        assertTrue(new ThreeWhiteSoldiersIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void openContainmentBoundaryIsInclusive() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 15, 18, 18, 14.9);
        addBar(series, 16.5, 20, 20, 16); // 索引 11：开盘价位于第一波体内部
        addBar(series, 16.5, 22, 22, 16.5); // 索引 12：第三，开盘价正好位于第二波下跌的低点 16.5 处。

        assertTrue(new ThreeWhiteSoldiersIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void contextBeforeBaselineDoesNotChangeResult() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 50, 100, 120, 40); // 自由上下文：外部模式与基线窗口
        }
        addBaselineBars(series, 5);
        addBar(series, 15, 18, 18, 14.9);
        addBar(series, 16.5, 20, 20, 16);
        addBar(series, 18, 22, 22, 17.9);

        assertTrue(new ThreeWhiteSoldiersIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void contextAfterPatternDoesNotChangeResult() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 15, 18, 18, 14.9);
        addBar(series, 16.5, 20, 20, 16);
        addBar(series, 18, 22, 22, 17.9);
        addBar(series, 50, 100, 120, 40); // 超出模式窗口

        assertTrue(new ThreeWhiteSoldiersIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void falseBeforeWarmUpBoundaryAndTrueAtBoundary() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 5);
        addBar(series, 15, 18, 18, 14.9); // 索引 5：第一名士兵
        addBar(series, 16.5, 20, 20, 16); // 索引 6：第二名士兵
        addBar(series, 18, 22, 22, 17.9); // 索引 7：第三名士兵

        ThreeWhiteSoldiersIndicator indicator = new ThreeWhiteSoldiersIndicator(series);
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
        addBar(series, 15, 18, 18, 14.9); // 索引 15：第一名士兵
        addBar(series, 16.5, 20, 20, 16); // 索引 16：第二名士兵
        addBar(series, 18, 22, 22, 17.9); // 索引 17：第三名士兵
        addBaselineBars(series, 2);
        series.setMaximumBarCount(10);

        ThreeWhiteSoldiersIndicator indicator = new ThreeWhiteSoldiersIndicator(series);
        assertFalse(indicator.getValue(16));
        assertTrue(indicator.getValue(17));
    }

    @Test
    public void rejectsInvalidAveragePeriod() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        assertThrows(IllegalArgumentException.class, () -> new ThreeWhiteSoldiersIndicator(series, 0));
    }

    @Test
    public void nonFiniteShadowIsNotSoldiers() {
        DoubleNumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 15, 18, 18, 14.9);
        addBar(series, 16.5, 20, 20, 16);
        series.addBar(new NonFiniteBar(series.getBar(series.getEndIndex()).getEndTime(), doubleFactory.numOf(18),
                doubleFactory.numOf(Double.NaN), doubleFactory.numOf(17.9), doubleFactory.numOf(22))); // 索引 12：
                                                                                                       // 第 NaN 高的第三名士兵

        assertFalse(new ThreeWhiteSoldiersIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void nonFiniteFirstSoldierOpenIsNotSoldiers() {
        DoubleNumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).build();
        addBaselineBars(series, 10);
        series.addBar(new NonFiniteBar(series.getBar(series.getEndIndex()).getEndTime().minus(Duration.ofHours(12)),
                doubleFactory.numOf(Double.NEGATIVE_INFINITY), doubleFactory.numOf(18), doubleFactory.numOf(14.9),
                doubleFactory.numOf(18))); // 索引 10：第一个具有无限开仓的士兵
        addBar(series, 16.5, 20, 20, 16);
        addBar(series, 18, 22, 22, 17.9);

        assertFalse(new ThreeWhiteSoldiersIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void nullHighOnSoldierIsNotSoldiersRatherThanThrowing() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 15, 18, 18, 14.9); // index 10: 第一个士兵
        addBar(series, 16.5, 20, 20, 16); // 索引 11：第二名士兵
        // 索引 12：第三名士兵没有高端点；上影指标将在非有限保护区内引用空高。
        series.barBuilder().openPrice(18).closePrice(22).highPrice((Num) null).lowPrice(17.9).add();

        assertFalse(new ThreeWhiteSoldiersIndicator(series).getValue(PATTERN_INDEX));
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        return List.of(serializationFixture(series, new ThreeWhiteSoldiersIndicator(series), stableIndexes(series)),
                serializationFixture(series, new ThreeWhiteSoldiersIndicator(series, 3), stableIndexes(series)));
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
