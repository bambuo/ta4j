/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ta4j.core.num.NaN.NaN;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

import java.util.Arrays;

public class SwingPointMarkerIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    public SwingPointMarkerIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void shouldReturnPriceOnlyAtSwingIndexes() {
        final var series = seriesFromCloses(1, 2, 3, 4, 5, 6, 7);
        final int[] latestSwingIndexes = { -1, -1, 2, 2, 2, 5, 5 };
        final var swingIndicator = new FixedSwingIndicator(new ClosePriceIndicator(series), latestSwingIndexes);
        final var markerIndicator = new SwingPointMarkerIndicator(series, swingIndicator);

        assertThat(markerIndicator.getSwingPointIndexes()).containsExactlyInAnyOrder(2, 5);
        assertThat(markerIndicator.getValue(2)).isEqualByComparingTo(numOf(3));
        assertThat(markerIndicator.getValue(3)).isEqualByComparingTo(NaN);
        assertThat(markerIndicator.getValue(5)).isEqualByComparingTo(numOf(6));
        assertThat(markerIndicator.getValue(6)).isEqualByComparingTo(NaN);
    }

    @Test
    public void shouldDetectNewSwingPointsDynamically() {
        // 创建具有逐步发现的波段点的序列。波段点：索引 2（值 3）和索引 5（值 6）
        final var series = seriesFromCloses(1, 2, 3, 4, 5, 6, 7);
        final int[] latestSwingIndexes = { -1, -1, 2, 2, 2, 5, 5 };
        final var swingIndicator = new FixedSwingIndicator(new ClosePriceIndicator(series), latestSwingIndexes);
        final var markerIndicator = new SwingPointMarkerIndicator(series, swingIndicator);

        // 验证 getSwingPointIndexes()是否动态查询了波段指标
        assertThat(markerIndicator.getSwingPointIndexes()).containsExactlyInAnyOrder(2, 5);

        // 验证 calculate() 函数是否动态检查某个索引是否为 Swing 点
        // 索引 2：getLatestSwingIndex(2) == 2，因此这是一个 Swing 点
        assertThat(markerIndicator.getValue(2)).isEqualByComparingTo(numOf(3));
        // 索引 3：getLatestSwingIndex(3) == 2，因此这不是一个转折点
        assertThat(markerIndicator.getValue(3)).isEqualByComparingTo(NaN);
        // 索引 5：getLatestSwingIndex(5) == 5，因此这是一个 Swing 点
        assertThat(markerIndicator.getValue(5)).isEqualByComparingTo(numOf(6));
        // 索引 6：getLatestSwingIndex(6) == 5，因此这不是一个转折点
        assertThat(markerIndicator.getValue(6)).isEqualByComparingTo(NaN);
    }

    @Test
    public void shouldReturnPriceValuesForAllSwingPointsIncludingEarlierOnes() {
        // 此测试旨在验证对漏洞的修复效果，该漏洞会导致之前的波段拐点返回 NaN，而不是其实际价格值。修复后的代码使用
        // getSwingPointIndexesUpTo(index).contains(index)而不是……
        // getLatestSwingIndex(索引) == 用于正确识别所有波段拐点的索引。
        //
        // 创建具有多个波段点的序列：索引 2、5 和 8；数值分别为 1、2、3、4、5、6、7、8、9。波段点位置如下：索引 2（数值 3），索引 5（数值
        // 6），索引 8（数值 9）。
        final var series = seriesFromCloses(1, 2, 3, 4, 5, 6, 7, 8, 9);
        final int[] latestSwingIndexes = { -1, -1, 2, 2, 2, 5, 5, 5, 8 };
        final var swingIndicator = new FixedSwingIndicator(new ClosePriceIndicator(series), latestSwingIndexes);
        final var markerIndicator = new SwingPointMarkerIndicator(series, swingIndicator);

        // 验证所有波段拐点均已识别。
        assertThat(markerIndicator.getSwingPointIndexes()).containsExactlyInAnyOrder(2, 5, 8);

        // 在确认索引 8 之后，请验证之前的波段拐点是否仍然能够返回正确的价格值。这是关键测试——旧的实现方式
        // 使用 getLatestSwingIndex(index) == index 对于索引 8 是可行的，但我们需要
        // 需要确保它能适用于所有波段拐点，包括更早的波段拐点。
        assertThat(markerIndicator.getValue(2)).isEqualByComparingTo(numOf(3));
        assertThat(markerIndicator.getValue(5)).isEqualByComparingTo(numOf(6));
        assertThat(markerIndicator.getValue(8)).isEqualByComparingTo(numOf(9));

        // 验证非波段拐点返回 NaN
        assertThat(markerIndicator.getValue(0)).isEqualByComparingTo(NaN);
        assertThat(markerIndicator.getValue(1)).isEqualByComparingTo(NaN);
        assertThat(markerIndicator.getValue(3)).isEqualByComparingTo(NaN);
        assertThat(markerIndicator.getValue(4)).isEqualByComparingTo(NaN);
        assertThat(markerIndicator.getValue(6)).isEqualByComparingTo(NaN);
        assertThat(markerIndicator.getValue(7)).isEqualByComparingTo(NaN);
    }

    @Test
    public void shouldExposeUnderlyingSwingAndPriceIndicators() {
        final var series = seriesFromCloses(1, 2, 3, 4, 5);
        final int[] latestSwingIndexes = { -1, -1, 2, 2, 2 };
        final var priceIndicator = new ClosePriceIndicator(series);
        final var swingIndicator = new FixedSwingIndicator(priceIndicator, latestSwingIndexes);
        final var markerIndicator = new SwingPointMarkerIndicator(series, swingIndicator);

        assertThat(markerIndicator.getSwingIndicator()).isSameAs(swingIndicator);
        assertThat(markerIndicator.getPriceIndicator()).isSameAs(priceIndicator);
    }

    private BarSeries seriesFromCloses(double... closes) {
        final var seriesBuilder = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (double close : closes) {
            seriesBuilder.barBuilder().openPrice(close).closePrice(close).highPrice(close).lowPrice(close).add();
        }
        return seriesBuilder;
    }

    private static final class FixedSwingIndicator extends AbstractRecentSwingIndicator {

        private final int[] latestSwingIndexes;

        private FixedSwingIndicator(Indicator<Num> priceIndicator, int[] latestSwingIndexes) {
            super(priceIndicator, 0);
            this.latestSwingIndexes = Arrays.copyOf(latestSwingIndexes, latestSwingIndexes.length);
        }

        @Override
        protected int detectLatestSwingIndex(int index) {
            if (index < 0) {
                return -1;
            }
            if (index >= latestSwingIndexes.length) {
                return latestSwingIndexes[latestSwingIndexes.length - 1];
            }
            return latestSwingIndexes[index];
        }
    }
}
