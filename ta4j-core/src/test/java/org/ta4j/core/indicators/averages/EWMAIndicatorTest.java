/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.ta4j.core.TestUtils.assertNumEquals;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class EWMAIndicatorTest extends AbstractIndicatorTest<MockIndicator, Num> {

    public EWMAIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void initializesFromSimpleAverageThenAppliesDecay() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4).build();
        MockIndicator indicator = new MockIndicator(series, 0, numOf(1), numOf(3), numOf(5), numOf(7));
        EWMAIndicator ewma = new EWMAIndicator(indicator, 3, 0.5);

        assertTrue(ewma.getValue(1).isNaN());
        assertNumEquals(3, ewma.getValue(2));
        assertNumEquals(5, ewma.getValue(3));
    }

    @Test
    public void oneBarWindowSeedsAtTheFirstAddressableBar() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3).build();
        MockIndicator indicator = new MockIndicator(series, 0, numOf(1), numOf(2), numOf(3));
        EWMAIndicator ewma = new EWMAIndicator(indicator, 1, 0.5);

        assertEquals(0, ewma.getCountOfUnstableBars());
        assertNumEquals(1, ewma.getValue(0));
        assertNumEquals(1.5, ewma.getValue(1));
        assertNumEquals(2.25, ewma.getValue(2));
    }

    @Test
    public void includesSourceUnstableBars() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3).build();
        MockIndicator indicator = new MockIndicator(series, 2, numOf(1), numOf(3), numOf(5));
        EWMAIndicator ewma = new EWMAIndicator(indicator, 3, 0.5);

        assertEquals(4, ewma.getCountOfUnstableBars());
    }

    @Test
    public void retainedValuesSurvivePruningWhileFreshIndicatorReseedsAtRetainedHead() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 3, 5).build();
        MockIndicator indicator = new MockIndicator(series, 0, numOf(1), numOf(3), numOf(5));
        EWMAIndicator ewma = new EWMAIndicator(indicator, 2, 0.5);

        assertNumEquals(2, ewma.getValue(1));
        assertNumEquals(3.5, ewma.getValue(2));

        series.setMaximumBarCount(2);

        // 保留的值是指完整的历史数据值（#1666）：无论以何种访问顺序，都不会从保留的头部重建这些值。
        assertNumEquals(3.5, ewma.getValue(2));
        assertNumEquals(2, ewma.getValue(1));

        // 如果没有缓存的前导数据，链将在保留的[3, 5]位置重新初始化，即使先读取了后面的索引，系统仍会进行预热。
        EWMAIndicator fresh = new EWMAIndicator(indicator, 2, 0.5);
        assertNumEquals(4, fresh.getValue(2));
        assertTrue(fresh.getValue(1).isNaN());
    }

    @Test
    public void seedWindowLongerThanRetainedWindowIsNaN() {
        // 种子平均值等于 barCount 源值。链每读取一根 K 线时，都会进行相关处理。
        // 在修剪掉前几根 K 线后，其种子索引应保持不变；不应使用从被移除的 K 线中映射得到的值作为平均值。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.setMaximumBarCount(3);
        EWMAIndicator ewma = new EWMAIndicator(new ClosePriceIndicator(series), 4, 0.5);
        for (int i = 0; i < 8; i++) {
            series.barBuilder().closePrice(1 + 2 * i).add();
            assertTrue(ewma.getValue(i).isNaN());
        }
    }
}
