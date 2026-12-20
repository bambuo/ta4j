/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.ta4j.core.TestUtils.*;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.CsvTestUtils;
import org.ta4j.core.Indicator;
import org.ta4j.core.TraceTestLogger;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.StochasticIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class SMMAIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    public SMMAIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void smmaIndicatorTest() {

        MockIndicator mock = CsvTestUtils.getCsvFile(SMMAIndicatorTest.class, "SMMA.csv", numFactory);

        BarSeries barSeries = mock.getBarSeries();

        SMMAIndicator ma = new SMMAIndicator(new ClosePriceIndicator(barSeries), 10);

        for (int i = 0; i < barSeries.getBarCount(); i++) {

            Num expected = mock.getValue(i);
            Num value = ma.getValue(i);

            assertNumEquals(expected.doubleValue(), value);

        }
    }

    @Test
    public void headAdvanceRebuildsChainedAverageFromRetainedHead() {
        TraceTestLogger capture = new TraceTestLogger();
        capture.open();
        try {
            // SMMA 会将每个值与其前一个值相连，因此当链因窗口起点前移而断裂时，递归过程必须重新从第一个保留的 K
            // 线处开始，而不是回溯到已移除的历史记录中。随机源在窗口起点前移时会将整个缓存数据丢弃（在保留的头部处变为零范围），这一变化会传播到 SMMA，并迫使……
            // 必须重新构建，以便基础情况能够正确启动。
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            series.barBuilder().openPrice(0).closePrice(0).highPrice(0).lowPrice(0).add();
            series.barBuilder().openPrice(50).closePrice(50).highPrice(50).lowPrice(0).add();
            series.barBuilder().openPrice(0).closePrice(0).highPrice(0).lowPrice(0).add();
            series.barBuilder().openPrice(50).closePrice(50).highPrice(50).lowPrice(0).add();
            series.barBuilder().openPrice(0).closePrice(0).highPrice(0).lowPrice(0).add();
            series.barBuilder().openPrice(50).closePrice(50).highPrice(50).lowPrice(0).add();
            StochasticIndicator stochastic = new StochasticIndicator(new ClosePriceIndicator(series), 3);
            SMMAIndicator smma = new SMMAIndicator(stochastic, 2);
            smma.getValue(5);

            series.setMaximumBarCount(3);
            assertEquals(3, series.getBeginIndex());

            // 重新锚定的链种子在第一个保留的源值（0，被移除的 K 线会留下一个零随机范围）处开始，并继续向前推进：
            // (0 * 1 + 0) / 2 = 0，那么 (0 * 1 + 100) / 2 = 50。前缀链
            // 将继续保留在上涨前计算得到的过时的 NaN 值。
            assertNumEquals(0, smma.getValue(3));
            assertNumEquals(0, smma.getValue(4));
            assertNumEquals(50, smma.getValue(5));
        } finally {
            capture.close();
        }
    }

    @Test
    public void headAdvanceKeepsRetainedChainWhileFreshIndicatorReseedsAtRetainedHead() {
        // 保留的 SMMA 值是完整历史数据（#1666），因此会出现窗口起点前移
        // 保留它们；仅作为一个指标，在第一个被保留的 K 线（第 14 条中的 140）上不包含缓存的前身种子。
        BarSeries series = rampSeries();
        BarSeries unbounded = rampSeries();
        SMMAIndicator smma = new SMMAIndicator(new ClosePriceIndicator(series), 2);
        smma.getValue(19);

        series.setMaximumBarCount(6);
        assertEquals(14, series.getBeginIndex());

        SMMAIndicator reference = new SMMAIndicator(new ClosePriceIndicator(unbounded), 2);
        for (int i = 14; i <= 19; i++) {
            assertNumEquals(reference.getValue(i), smma.getValue(i));
        }
        // 一个已删除的索引对应着第一个可用的 K 线的保留值。
        assertNumEquals(smma.getValue(14), smma.getValue(13));

        SMMAIndicator fresh = new SMMAIndicator(new ClosePriceIndicator(series), 2);
        assertNumEquals(140, fresh.getValue(14));
        assertNumEquals(145, fresh.getValue(15));
    }

    @Test
    public void emptySeriesReturnsNaNWithoutRecursing() {
        BarSeries empty = new MockBarSeriesBuilder().withNumFactory(numFactory).build();

        assertThat(new SMMAIndicator(new ClosePriceIndicator(empty), 3).getValue(0).isNaN()).isTrue();
    }

    @Test
    public void readRecomputesWhenHeadAdvancesMidRead() {
        HeadAdvancingSource.assertReadRecomputesAfterMidReadHeadAdvance(numFactory,
                source -> new SMMAIndicator(source, 3));
    }

    private BarSeries rampSeries() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i <= 19; i++) {
            series.barBuilder().openPrice(i * 10).closePrice(i * 10).highPrice(i * 10).lowPrice(i * 10).add();
        }
        return series;
    }

}
