/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.ta4j.core.TestUtils.assertNumEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.TraceTestLogger;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class PercentRankIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private PercentRankIndicator percentRank;
    private BarSeries barSeries;

    public PercentRankIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @BeforeEach
    public void setUp() {
        barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withDefaultData().build();
    }

    @Test
    public void startsRecursiveSourceBeforeRankWarmUpEnds() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.setMaximumBarCount(5);
        PercentRankIndicator rank = new PercentRankIndicator(new EMAIndicator(new ClosePriceIndicator(series), 3), 8);
        TraceTestLogger capture = new TraceTestLogger();
        capture.open();
        try {
            for (int index = 0; index <= 10; index++) {
                series.barBuilder().closePrice(index == 3 ? 100 : index == 10 ? 10.05 : 10).add();
                Num value = rank.getValue(index);
                if (index < 10) {
                    assertThat(value.isNaN()).isTrue();
                } else {
                    // 原始最高点使平均值保持在索引 10 处
                    assertNumEquals(0, value);
                }
            }
        } finally {
            capture.close();
        }
    }

    @Test
    public void constructorThrowsExceptionForInvalidPeriod() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        assertThrows(IllegalArgumentException.class, () -> new PercentRankIndicator(closePrice, 0));
        assertThrows(IllegalArgumentException.class, () -> new PercentRankIndicator(closePrice, -1));
    }

    @Test
    public void returnsNaNForUnstableBars() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        percentRank = new PercentRankIndicator(closePrice, 5);

        int unstableBars = percentRank.getCountOfUnstableBars();
        // 不稳定期：0（基础数据）+ 5（周期）- 1 = 4
        assertThat(unstableBars).isEqualTo(4);

        // 在不稳定时期之前的所有指数应返回 NaN
        for (int i = 0; i < unstableBars; i++) {
            assertThat(percentRank.getValue(i).isNaN()).isTrue();
        }
    }

    @Test
    public void calculatesPercentRankForAscendingValues() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
                .build();
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        percentRank = new PercentRankIndicator(closePrice, 5);

        int unstableBars = percentRank.getCountOfUnstableBars();
        // 不稳定期：0 + 5 - 1 = 4（索引 0-3）
        assertThat(unstableBars).isEqualTo(4);

        // 在不稳定时期，应返回 NaN
        for (int i = 0; i < unstableBars; i++) {
            assertThat(percentRank.getValue(i).isNaN()).isTrue();
        }

        // 在索引 5 处，值为 6。窗口：[1, 2, 3, 4, 5]（索引 0-4）
        // 所有 5 个值都小于 6，因此百分比排名 = 100%
        Num value = percentRank.getValue(5);
        assertNumEquals(100, value);
    }

    @Test
    public void calculatesPercentRankForDescendingValues() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10, 9, 8, 7, 6, 5, 4, 3, 2, 1)
                .build();
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        percentRank = new PercentRankIndicator(closePrice, 5);

        int unstableBars = percentRank.getCountOfUnstableBars();
        // 不稳定期：0 + 5 - 1 = 4（索引 0-3）
        assertThat(unstableBars).isEqualTo(4);

        // 在索引 5 处，值为 5。窗口范围：[10, 9, 8, 7, 6]（索引 0-4）
        // 所有 5 个值都大于 5，因此百分比等级为 0%。
        Num value = percentRank.getValue(5);
        assertNumEquals(0, value);
    }

    @Test
    public void calculatesPercentRankForMixedValues() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10, 11, 9, 12, 11, 10, 13, 12, 11, 10)
                .build();
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        percentRank = new PercentRankIndicator(closePrice, 5);

        int unstableBars = percentRank.getCountOfUnstableBars();
        // 不稳定期：0 + 5 - 1 = 4（索引 0-3）
        assertThat(unstableBars).isEqualTo(4);

        // 在索引 5 处，值为 10。窗口范围：[10, 11, 9, 12, 11]（索引 0-4）。值小于 10 的：[9]（1 个值）
        // 百分比排名 = 1/5 * 100 = 20%
        Num value = percentRank.getValue(5);
        assertNumEquals(20, value);
    }

    @Test
    public void calculatesPercentRankWhenAllValuesEqual() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(5, 5, 5, 5, 5, 5, 5).build();
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        percentRank = new PercentRankIndicator(closePrice, 5);

        int unstableBars = percentRank.getCountOfUnstableBars();
        // 不稳定期：0 + 5 - 1 = 4（索引 0-3）
        assertThat(unstableBars).isEqualTo(4);

        // 在索引 5 处，值为 5。窗口：[5, 5, 5, 5, 5]（索引 0-4）
        // 没有数值小于 5，因此百分比排名 = 0%
        Num value = percentRank.getValue(5);
        assertNumEquals(0, value);
    }

    @Test
    public void calculatesPercentRankForMiddleValue() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 5, 3, 7, 8, 9, 10)
                .build();
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        percentRank = new PercentRankIndicator(closePrice, 5);

        int unstableBars = percentRank.getCountOfUnstableBars();
        // 不稳定期：0 + 5 - 1 = 4（索引 0-3）
        assertThat(unstableBars).isEqualTo(4);

        // 在索引 5 处，值为 3。窗口：[1, 2, 3, 4, 5]（索引 0-4）。值小于 3 的：[1, 2]（2 个值）
        // 百分比排名 = 2/5 * 100 = 40%
        Num value = percentRank.getValue(5);
        assertNumEquals(40, value);
    }

    @Test
    public void returnsValidValuesForNormalData() {
        // 测试正常数据是否能产生有效的结果（非 NaN）
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5, 3, 7).build();
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        percentRank = new PercentRankIndicator(closePrice, 5);

        int unstableBars = percentRank.getCountOfUnstableBars();
        // 不稳定期：0 + 5 - 1 = 4（索引 0-3）
        assertThat(unstableBars).isEqualTo(4);

        // 在不稳定期之后，数值应该是有效的（不设为 NaN）。
        for (int i = unstableBars; i < series.getBarCount(); i++) {
            Num value = percentRank.getValue(i);
            assertThat(value.isNaN()).isFalse();
        }

        // 在索引 5 处，值为 3。窗口：[1, 2, 3, 4, 5]（索引 0-4）。值小于 3 的：[1, 2]（2 个值）
        // 百分比排名 = 2/5 * 100 = 40%
        Num value = percentRank.getValue(5);
        assertNumEquals(40, value);
    }

    @Test
    public void returnsValidValuesWithVaryingData() {
        // 测试不同数据是否能产生有效的（非 NaN）结果
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10, 8, 12, 9, 11, 5, 7)
                .build();
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        percentRank = new PercentRankIndicator(closePrice, 5);

        int unstableBars = percentRank.getCountOfUnstableBars();
        // 不稳定期：0 + 5 - 1 = 4（索引 0-3）
        assertThat(unstableBars).isEqualTo(4);

        // 在索引 5 处，值为 5。窗口：[10, 8, 12, 9, 11]（索引 0-4）。小于 5 的值：[]（0 个值）。
        // 百分比排名 = 0/5 * 100 = 0%
        Num value = percentRank.getValue(5);
        assertThat(value.isNaN()).isFalse();
        assertNumEquals(0, value);
    }

    @Test
    public void handlesWindowAtSeriesBeginning() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11)
                .build();
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        percentRank = new PercentRankIndicator(closePrice, 10);

        int unstableBars = percentRank.getCountOfUnstableBars();
        // 不稳定期：0 + 10 - 1 = 9（索引 0-8）
        assertThat(unstableBars).isEqualTo(9);

        // 在不稳定时期，应返回 NaN
        for (int i = 0; i < unstableBars; i++) {
            assertThat(percentRank.getValue(i).isNaN()).isTrue();
        }

        // 周期为 10，但在索引 9 处，我们有足够的数据。索引 9 处的值为 10。窗口范围：[1, 2, 3, 4, 5, 6, 7, 8, 9]（索引
        // 0-8）。小于 10 的值有：[1, 2, 3, 4, 5, 6, 7, 8, 9]（9 个值）。
        // 百分比排名 = 9/9 * 100 = 100%
        Num value = percentRank.getValue(9);
        assertNumEquals(100, value);
    }

    @Test
    public void returnsCorrectUnstableBarsCount() {
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        // ClosePriceIndicator 具有不稳定的周期 0，因此公式为：0 + 周期 - 1
        percentRank = new PercentRankIndicator(closePrice, 5);
        assertThat(percentRank.getCountOfUnstableBars()).isEqualTo(4); // 0 + 5 - 1

        percentRank = new PercentRankIndicator(closePrice, 10);
        assertThat(percentRank.getCountOfUnstableBars()).isEqualTo(9); // 0 + 10 - 1
    }

    @Test
    public void returnsCorrectUnstableBarsCountWithUnderlyingIndicatorUnstablePeriod() {
        // 测试该 PercentRankIndicator 是否能够正确反映底层指标的不稳定期
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        // DifferenceIndicator 有一个不稳定的时期 1
        DifferenceIndicator diffIndicator = new DifferenceIndicator(closePrice);
        percentRank = new PercentRankIndicator(diffIndicator, 5);
        // 应计算为：1（基础值）+ 5（周期数）- 1 = 5
        assertThat(percentRank.getCountOfUnstableBars()).isEqualTo(5);

        percentRank = new PercentRankIndicator(diffIndicator, 10);
        // 应该是：1（基础值）+ 10（周期）- 1 = 10
        assertThat(percentRank.getCountOfUnstableBars()).isEqualTo(10);
    }

    @Test
    public void calculatesPercentRankWithPeriodOne() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5).build();
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        percentRank = new PercentRankIndicator(closePrice, 1);

        int unstableBars = percentRank.getCountOfUnstableBars();
        // 不稳定期：0 + 1 - 1 = 0（没有不稳定期）
        assertThat(unstableBars).isEqualTo(0);

        // 在索引 1 处，值为 2。窗口：[1]（索引 0）。小于 2 的值有：[1]（1 个值）。
        // 百分比等级 = 1/1 * 100 = 100%
        Num value = percentRank.getValue(1);
        assertNumEquals(100, value);

        // 在索引 2 处，值为 3 的条目位于窗口：[2]（索引 1）中。小于 3 的条目有：[2]（1 个条目）。
        // 百分比等级 = 1/1 * 100 = 100%
        value = percentRank.getValue(2);
        assertNumEquals(100, value);
    }

    @Test
    public void calculatesPercentRankForDifferenceIndicator() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10, 11, 9, 12, 11, 10, 13)
                .build();
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        DifferenceIndicator priceChange = new DifferenceIndicator(closePrice);
        percentRank = new PercentRankIndicator(priceChange, 3);

        // 在指数 4 处，价格变化为 11 - 12 = -1
        // 窗口：[11-10=1, 9-11=-2, 12-9=3]（索引 1-3）
        // 数值小于-1 的情况：[-2]（1 个数值）
        // 百分比排名 = 1/3 * 100 = 33.33%
        Num value = percentRank.getValue(4);
        Num expected = numFactory.numOf(100).dividedBy(numFactory.numOf(3));
        assertNumEquals(expected, value, 1e-12);
    }

    @Test
    public void excludesUnstablePeriodValuesFromUnderlyingIndicator() {
        // 此测试用于验证，在计算窗口期间，PercentRankIndicator 是否能够正确地排除基础指标不稳定时期内的数值。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10, 11, 9, 12, 11, 10, 13)
                .build();
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        DifferenceIndicator priceChange = new DifferenceIndicator(closePrice);
        // DifferenceIndicator 有一个不稳定的周期，长度为 1，因此索引 0 会返回 NaN
        percentRank = new PercentRankIndicator(priceChange, 5);

        int unstableBars = percentRank.getCountOfUnstableBars();
        // 不稳定期：1（基础值）+ 5（周期）- 1 = 5（索引 0-4）
        assertThat(unstableBars).isEqualTo(5);

        // 在不稳定时期，应返回 NaN
        for (int i = 0; i < unstableBars; i++) {
            assertThat(percentRank.getValue(i).isNaN()).isTrue();
        }

        // 在不稳定的时期之后，索引 5 处的价格变化为 10 - 11 = -1
        // 在修复后：startIndex = max(0+1, 5-5) = max(1, 0) = 1
        // 窗口：[11-10=1, 9-11=-2, 12-9=3, 11-12=-1]（索引 1-4）
        // 数值小于-1 的情况：[-2]（1 个数值）
        // 百分比排名 = 1/4 * 100 = 25%
        Num value = percentRank.getValue(5);
        Num expected = numFactory.numOf(100).dividedBy(numFactory.numOf(4));
        assertNumEquals(expected, value);
    }

    @Test
    public void returnsNaNDuringUnstablePeriod() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20)
                .build();
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        percentRank = new PercentRankIndicator(closePrice, 5);

        int unstableBars = percentRank.getCountOfUnstableBars();
        // 不稳定期：0 + 5 - 1 = 4
        assertThat(unstableBars).isEqualTo(4);

        // 在不稳定时期之前的所有指数应返回 NaN
        for (int i = 0; i < unstableBars; i++) {
            assertThat(percentRank.getValue(i).isNaN()).isTrue();
        }
    }
}
