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
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class EveningStarIndicatorTest extends AbstractIndicatorTest<Indicator<Boolean>, Num> {

    /**
     * K 线形态的索引分布：第 0 至 9 根用于自适应基准，第 10 至 12 根构成形态。
     */
    private static final int PATTERN_INDEX = 12;

    public EveningStarIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void matchesValidEveningStar() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 20, 30, 31, 19); // 第一根 K 线：看涨长阳线
        addBar(series, 31, 31.5, 32, 30.5); // 星号：短体，真实体向上突破
        addBar(series, 28, 24, 29, 23); // 第三根为长阴线（4 > 基线 3.3），收盘价低于 50%的穿透水平（25）

        assertTrue(new EveningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void nonFiniteThirdCandleDoesNotMatch() {
        NumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 20, 30, 31, 19); // 第一根 K 线：看涨长阳线
        addBar(series, 31, 31.5, 32, 30.5); // 星号：短体，真实体向上突破
        // 第三根 K 线是下跌的，其最终收盘价达到了穿透阈值，但其开盘价为正无穷大：数据未定义。
        addBar(series, Double.POSITIVE_INFINITY, 24, Double.POSITIVE_INFINITY, 23);

        assertFalse(new EveningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void penetrationLevelStaysFiniteWhenFirstBodyOverflows() {
        // A DoubleNum 从-MAX 到 MAX/2 的第一个上涨 K 线，其实体大小为 1.5 * MAX，并超过正无穷。穿透水平必须保持在有限的中点
        // MAX/4。
        // DecimalNum 不会溢出，因此此测试仅适用于 DoubleNum。
        NumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).build();
        addBaselineBars(series, 5);
        addBar(series, -Double.MAX_VALUE, Double.MAX_VALUE / 2, Double.MAX_VALUE / 2, -Double.MAX_VALUE);
        addBar(series, 0.75 * Double.MAX_VALUE, 0.75 * Double.MAX_VALUE - 1, 0.75 * Double.MAX_VALUE,
                0.75 * Double.MAX_VALUE - 1);
        addBar(series, Double.MAX_VALUE / 8, -Double.MAX_VALUE / 2, Double.MAX_VALUE / 8, -Double.MAX_VALUE / 2);

        assertTrue(new EveningStarIndicator(series, 1, 0.5).getValue(7));
    }

    @Test
    public void thirdBarMustHaveLongBody() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 20, 30, 31, 19); // 第一根 K 线：看涨长阳线
        addBar(series, 31, 31.5, 32, 30.5); // 星号：短体，真实体向上突破
        addBar(series, 25, 24.5, 26, 24); // 第三：熊势，收盘位于支撑位下方，实体长度小于 0.5，低于基准线 2

        assertFalse(new EveningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void firstBarMustBeBullish() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19); // 第一根为阴线
        addBar(series, 31, 31.5, 32, 30.5);
        addBar(series, 26, 24, 27, 23);

        assertFalse(new EveningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void firstBarMustHaveLongBody() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 21, 20, 22, 19); // 第一：主体部分 1，不高于主体部分 2 的平均水平
        addBar(series, 31, 31.5, 32, 30.5);
        addBar(series, 26, 24, 27, 23);

        assertFalse(new EveningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void starMustHaveShortBody() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 20, 30, 31, 19);
        addBar(series, 31.2, 33, 33.5, 30.5); // 星级：主体长度为 1.8，短主体阈值也为 1.8
        addBar(series, 26, 24, 27, 23);

        assertFalse(new EveningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void starBodyMustGapStrictlyAboveFirstBody() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 20, 30, 31, 19);
        addBar(series, 30, 30.5, 31, 29.5); // 星号：主体底部 30，不高于第一个主实体上沿部 30
        addBar(series, 26, 24, 27, 23);

        assertFalse(new EveningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void starGapBoundaryIsStrict() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 20, 30, 31, 19);
        addBar(series, 29.5, 30, 30.5, 29); // 星形：实体下沿正好位于第一个实体的顶部，30
        addBar(series, 26, 24, 27, 23);

        assertFalse(new EveningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdBarMustBeBearish() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 20, 30, 31, 19);
        addBar(series, 31, 31.5, 32, 30.5);
        addBar(series, 20, 24, 25, 19.5); // 第三期：看涨，收盘价为 24

        assertFalse(new EveningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void signedZeroEndpointsDoNotFormAStrictGap() {
        // 第一个实体的顶部是-0.0，而星形的底部是+0.0：
        // 数值上相等的端点不得满足严格的实体间隙，否则 DoubleNum 会接受这种排序方式。
        // +0.0 高于 -0.0
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, -5, -0.0, 1, -6); // 第一根为长阳线，实实体上沿部为-0.0
        addBar(series, 0.0, 1, 2, -1); // 星级：短期，底部 +0.0
        addBar(series, 1, -6, 2, -7); // 第三：下跌趋势，当价格低于该水平时进行长空交易。

        assertFalse(new EveningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdCloseAbovePenetrationLevelFails() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 20, 30, 31, 19);
        addBar(series, 31, 31.5, 32, 30.5);
        addBar(series, 27, 25.5, 28, 24.5); // 第三：收盘价高于穿透水平 25

        assertFalse(new EveningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdCloseExactlyAtPenetrationLevelMatches() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 20, 30, 31, 19);
        addBar(series, 31, 31.5, 32, 30.5);
        addBar(series, 29, 25, 30, 24); // 第三：收盘价恰好位于 25%的穿透水平。

        assertTrue(new EveningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void customPenetrationBoundaryUsesFactoryArithmetic() {
        NumFactory highPrecisionFactory = DecimalNumFactory.getInstance(34);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(highPrecisionFactory).build();
        for (int i = 0; i < 3; i++) {
            addBar(series, 1, 1.2, 1.3, 0.9);
        }
        addBar(series, 0.3, 1.3, 1.4, 0.2); // 第一根 K 线：看涨长阳线
        addBar(series, 1.4, 1.5, 1.55, 1.35); // 星号：短体，真实体向上突破
        addBar(series, 1.2, 0.4, 1.3, 0.3); // 第三：以 90%的穿透位垒为低点收盘

        assertTrue(new EveningStarIndicator(series, 3, 0.9).getValue(5));
    }

    @Test
    public void contextBeforeBaselineDoesNotChangeResult() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 50, 100, 120, 40); // 自由上下文：外部模式与基线窗口
        }
        addBaselineBars(series, 5);
        addBar(series, 20, 30, 31, 19);
        addBar(series, 31, 31.5, 32, 30.5);
        addBar(series, 28, 24, 29, 23);

        assertTrue(new EveningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void contextAfterPatternDoesNotChangeResult() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 20, 30, 31, 19);
        addBar(series, 31, 31.5, 32, 30.5);
        addBar(series, 28, 24, 29, 23);
        addBar(series, 50, 100, 120, 40); // 超出模式窗口

        assertTrue(new EveningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void falseBeforeWarmUpBoundaryAndTrueAtBoundary() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 5);
        addBar(series, 20, 30, 31, 19); // 索引 5：第一个
        addBar(series, 31, 31.5, 32, 30.5); // 索引 6：明星
        addBar(series, 28, 24, 29, 23); // 索引 7：第三个

        EveningStarIndicator indicator = new EveningStarIndicator(series);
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
        addBar(series, 20, 30, 31, 19); // 索引 15：第一个
        addBar(series, 31, 31.5, 32, 30.5); // 索引 16：明星
        addBar(series, 28, 24, 29, 23); // 索引 17：第三个
        addBaselineBars(series, 2);
        series.setMaximumBarCount(10);

        EveningStarIndicator indicator = new EveningStarIndicator(series);
        assertFalse(indicator.getValue(16));
        assertTrue(indicator.getValue(17));
    }

    @Test
    public void customPenetrationShiftsPenetrationLevel() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 3);
        addBar(series, 20, 25, 26, 19); // 索引 3：首先，body 5 -> 级别 20，穿透度 1.0
        addBar(series, 31, 31.5, 32, 30.5); // 索引 4：明星
        addBar(series, 21, 20.5, 22, 20); // 索引 5：第三，整体水平高于 20.5，而标准水平为 20。

        EveningStarIndicator indicator = new EveningStarIndicator(series, 3, 1.0);
        assertFalse(indicator.getValue(5));

        addBar(series, 20, 25, 26, 19); // 索引 6：新窗口的起始点
        addBar(series, 31, 31.5, 32, 30.5); // 索引 7：明星
        addBar(series, 22.5, 19.5, 23, 19); // 索引 8：第三，主体高于基线平均值 3，低于 20 级别
        assertTrue(indicator.getValue(8));
    }

    @Test
    public void rejectsInvalidAveragePeriod() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        assertThrows(IllegalArgumentException.class, () -> new EveningStarIndicator(series, 0, 0.5));
    }

    @Test
    public void rejectsInvalidPenetration() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        assertThrows(IllegalArgumentException.class, () -> new EveningStarIndicator(series, 5, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new EveningStarIndicator(series, 5, 0));
        assertThrows(IllegalArgumentException.class, () -> new EveningStarIndicator(series, 5, -0.5));
        assertThrows(IllegalArgumentException.class, () -> new EveningStarIndicator(series, 5, 1.5));
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        return List.of(serializationFixture(series, new EveningStarIndicator(series), stableIndexes(series)),
                serializationFixture(series, new EveningStarIndicator(series, 3, 0.75), stableIndexes(series)));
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
