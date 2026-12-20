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

public class MorningStarIndicatorTest extends AbstractIndicatorTest<Indicator<Boolean>, Num> {

    /**
     * K 线形态的索引分布：第 0 至 9 根用于自适应基准，第 10 至 12 根构成形态。
     */
    private static final int PATTERN_INDEX = 12;

    public MorningStarIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void matchesValidMorningStar() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19); // 第一根 K 线：看跌长阳线
        addBar(series, 18, 18.5, 19, 17); // 星号：短体，真实体下降
        addBar(series, 19, 26, 27, 18); // 第三点：上涨收盘时，穿透率应超过 50%（即 25）

        assertTrue(new MorningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void nonFiniteThirdCandleDoesNotMatch() {
        NumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19); // 第一根 K 线：看跌长阳线
        addBar(series, 18, 18.5, 19, 17); // 星号：短体，真实体下降
        // 第三根 K 线呈现上涨趋势，其最终收盘价达到了穿透阈值，但其开盘价为负无穷：数据未定义。
        addBar(series, Double.NEGATIVE_INFINITY, 26, 27, Double.NEGATIVE_INFINITY);

        assertFalse(new MorningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void penetrationLevelStaysFiniteWhenFirstBodyOverflows() {
        // A DoubleNum 的下跌第一根 K 线的从 MAX 到-MAX/2 的高度为 1.5 *
        // MAX，其实体部分无限延伸至正无穷。穿透水平必须出现在有限的中点 MAX/4 处。
        // DecimalNum 不会溢出，因此此测试仅适用于 DoubleNum。
        NumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).build();
        addBaselineBars(series, 5);
        addBar(series, Double.MAX_VALUE, -Double.MAX_VALUE / 2, Double.MAX_VALUE, -Double.MAX_VALUE / 2);
        addBar(series, -0.75 * Double.MAX_VALUE, -0.75 * Double.MAX_VALUE + 1, -0.75 * Double.MAX_VALUE + 1,
                -0.75 * Double.MAX_VALUE);
        addBar(series, Double.MAX_VALUE / 8, Double.MAX_VALUE / 2, Double.MAX_VALUE / 2, Double.MAX_VALUE / 8);

        assertTrue(new MorningStarIndicator(series, 1, 0.5).getValue(7));
    }

    @Test
    public void firstBarMustBeBearish() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 20, 30, 31, 19); // 第一根为阳线
        addBar(series, 18, 18.5, 19, 17);
        addBar(series, 19, 26, 27, 18);

        assertFalse(new MorningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void firstBarMustHaveLongBody() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 21, 20, 22, 19); // 第一：主体部分 1，不高于主体部分 2 的平均水平
        addBar(series, 18, 18.5, 19, 17);
        addBar(series, 19, 26, 27, 18);

        assertFalse(new MorningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void starMustHaveShortBody() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 17, 18.8, 19, 16.5); // 星级：主体长度为 1.8，短主体阈值也为 1.8
        addBar(series, 19, 26, 27, 18);

        assertFalse(new MorningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void starBodyMustGapStrictlyBelowFirstBody() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 20, 20.5, 21, 19.5); // star: 实体上沿位于 20.5，不低于第一个体形态的底部 20
        addBar(series, 19, 26, 27, 18);

        assertFalse(new MorningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void starGapBoundaryIsStrict() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 19.5, 20, 20.5, 19); // 星形：实实体上沿部正好位于第一个实体的底部，20
        addBar(series, 19, 26, 27, 18);

        assertFalse(new MorningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdBarMustBeBullish() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 18, 18.5, 19, 17);
        addBar(series, 27, 26, 28, 25); // 第三期：看跌，收盘价为 26

        assertFalse(new MorningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void signedZeroEndpointsDoNotFormAStrictGap() {
        // 第一个实体的底部为+0.0，而星形的实实体上沿部为-0.0：
        // 数值上相等的端点不得满足严格的实体间隙，否则 DoubleNum 会接受这种排序方式。
        // -0.0 低于 +0.0
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 5, 0.0, 6, -1); // 首先：看跌趋势，实体下沿+0.0
        addBar(series, -1, -0.0, 0.5, -2); // 起始：阴线，实实体上沿部 -0.0
        addBar(series, 1, 6, 7, 0); // 第三：上涨趋势，当价格高于该水平时进行长空交易。

        assertFalse(new MorningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void signedZeroPenetrationBoundaryIsInclusive() {
        // 第一个实体的底部-5 和实体 10 恰好在+0.0 处与默认的 50%穿透点相交，因此以-0.0 结束的看涨第三根 K 线仍然满足包含性边界条件，否则
        // DoubleNum 会拒绝这个订单，因为订单的起始价格低于+0.0。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 5, -5, 6, -6); // 第一个：空头多头持仓，实体下沿-5
        addBar(series, -6.5, -6, -5.5, -7); // 星线：短期，实体向下波动
        addBar(series, -21, -0.0, 0.0, -22); // 第三：看涨的多头持仓成交价为-0.0

        assertTrue(new MorningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdCloseBelowPenetrationLevelFails() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 18, 18.5, 19, 17);
        addBar(series, 19, 24.9, 27, 18); // 第三：收盘价低于穿透水平 25

        assertFalse(new MorningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdBarMustHaveLongBody() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19); // 第一根 K 线：看跌长阳线
        addBar(series, 18, 18.5, 19, 17); // 星号：短体，真实体下降
        addBar(series, 24.5, 25, 26, 24); // 第三：看涨，收盘点位于支撑位，实体长度小于 0.5，低于基准值 2

        assertFalse(new MorningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void thirdCloseExactlyAtPenetrationLevelMatches() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 18, 18.5, 19, 17);
        addBar(series, 19, 25, 27, 18); // 第三：收盘价恰好位于 25%的穿透水平。

        assertTrue(new MorningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void customPenetrationBoundaryUsesFactoryArithmetic() {
        NumFactory highPrecisionFactory = DecimalNumFactory.getInstance(34);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(highPrecisionFactory).build();
        for (int i = 0; i < 3; i++) {
            addBar(series, 1, 1.2, 1.3, 0.9);
        }
        addBar(series, 1.3, 0.3, 1.4, 0.2); // 第一根 K 线：看跌长阳线
        addBar(series, 0.1, 0.2, 0.25, 0.05); // 星号：短体，真实体下降
        addBar(series, 0.5, 1.0, 1.1, 0.4); // 第三：以 70%的穿透位垒为高点收盘

        assertTrue(new MorningStarIndicator(series, 3, 0.7).getValue(5));
    }

    @Test
    public void contextBeforeBaselineDoesNotChangeResult() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 50, 100, 120, 40); // 自由上下文：外部模式与基线窗口
        }
        addBaselineBars(series, 5);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 18, 18.5, 19, 17);
        addBar(series, 19, 26, 27, 18);

        assertTrue(new MorningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void contextAfterPatternDoesNotChangeResult() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 10);
        addBar(series, 30, 20, 31, 19);
        addBar(series, 18, 18.5, 19, 17);
        addBar(series, 19, 26, 27, 18);
        addBar(series, 50, 100, 120, 40); // 超出模式窗口

        assertTrue(new MorningStarIndicator(series).getValue(PATTERN_INDEX));
    }

    @Test
    public void falseBeforeWarmUpBoundaryAndTrueAtBoundary() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 5);
        addBar(series, 30, 20, 31, 19); // 索引 5：第一个
        addBar(series, 18, 18.5, 19, 17); // 索引 6：明星
        addBar(series, 19, 26, 27, 18); // 索引 7：第三个

        MorningStarIndicator indicator = new MorningStarIndicator(series);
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
        addBar(series, 18, 18.5, 19, 17); // 索引 16：明星
        addBar(series, 19, 26, 27, 18); // 索引 17：第三个
        addBaselineBars(series, 2);
        series.setMaximumBarCount(10);

        MorningStarIndicator indicator = new MorningStarIndicator(series);
        assertFalse(indicator.getValue(16));
        assertTrue(indicator.getValue(17));
    }

    @Test
    public void customPenetrationShiftsPenetrationLevel() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBaselineBars(series, 3);
        addBar(series, 25, 20, 26, 19); // 索引 3：首先，body 5 -> level 25，穿透度 1.0
        addBar(series, 18, 18.5, 19, 17); // 索引 4：明星
        addBar(series, 24, 24.5, 25.5, 23); // 索引 5：第三，整体水平低于 24.5，比基准水平低 25 个单位

        MorningStarIndicator indicator = new MorningStarIndicator(series, 3, 1.0);
        assertFalse(indicator.getValue(5));

        addBar(series, 25, 20, 26, 19); // 索引 6：新窗口的起始点
        addBar(series, 18, 18.5, 19, 17); // 索引 7：明星
        addBar(series, 23.5, 26, 27, 23); // 索引 8：第三，实体指数高于基线平均值 2.5，且高于 25 的水平
        assertTrue(indicator.getValue(8));
    }

    @Test
    public void rejectsInvalidAveragePeriod() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        assertThrows(IllegalArgumentException.class, () -> new MorningStarIndicator(series, 0, 0.5));
    }

    @Test
    public void rejectsInvalidPenetration() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        assertThrows(IllegalArgumentException.class, () -> new MorningStarIndicator(series, 5, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new MorningStarIndicator(series, 5, 0));
        assertThrows(IllegalArgumentException.class, () -> new MorningStarIndicator(series, 5, -0.5));
        assertThrows(IllegalArgumentException.class, () -> new MorningStarIndicator(series, 5, 1.5));
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        return List.of(serializationFixture(series, new MorningStarIndicator(series), stableIndexes(series)),
                serializationFixture(series, new MorningStarIndicator(series, 3, 0.75), stableIndexes(series)));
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
