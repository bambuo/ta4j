/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.ta4j.core.TestUtils.assertNumEquals;

import java.util.function.Function;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 在选定的索引首次被读取时，关闭价格源会将其有界序列中的 K 线追加到序列中，因此，在依赖递归平均值的计算过程中，序列的头部会向前移动。
 */
final class HeadAdvancingSource extends AbstractIndicator<Num> {

    private final BarSeries series;
    private final ClosePriceIndicator closePrice;
    private final int triggerIndex;
    private final int[] appendedCloses;
    private boolean triggered;

    private HeadAdvancingSource(BarSeries series, int triggerIndex, int... appendedCloses) {
        super(series);
        this.series = series;
        this.closePrice = new ClosePriceIndicator(series);
        this.triggerIndex = triggerIndex;
        this.appendedCloses = appendedCloses;
    }

    @Override
    public Num getValue(int index) {
        if (index == triggerIndex && !triggered) {
            triggered = true;
            for (int close : appendedCloses) {
                series.barBuilder().closePrice(close).add();
            }
        }
        return closePrice.getValue(index);
    }

    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }

    /**
     * 读取一个五根柱子窗口内的平均值，该窗口包含第 6 到第 10 根柱子。当读取第 8 根柱子时，其来源部分会多出三根柱子，并在读取过程中将指针移动到第 9
     * 根柱子。在计算第 8
     * 根柱子的数值之前，该柱子会被移除，因此没有后续数据可以延续到该柱子。读取的数据以及所有保留的数值必须与新的平均值保持一致，而来自已移除柱子的任何数值都不应被计算在内。
     *
     * @param numFactory 数值工厂
     * @param average    从其来源创建平均数值
     */
    static void assertReadRecomputesAfterMidReadHeadAdvance(NumFactory numFactory,
            Function<Indicator<Num>, Indicator<Num>> average) {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.setMaximumBarCount(5);
        for (int i = 0; i <= 10; i++) {
            series.barBuilder().closePrice(10 + (i * 7) % 5).add();
        }
        Indicator<Num> raced = average.apply(new HeadAdvancingSource(series, 8, 30, 12, 25));

        Num racedRead = raced.getValue(10);

        Indicator<Num> fresh = average.apply(new ClosePriceIndicator(series));
        assertEquals(9, series.getBeginIndex());
        assertNumEquals(fresh.getValue(10), racedRead);
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            assertNumEquals(fresh.getValue(i), raced.getValue(i));
        }
    }
}
