/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.renko;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;

public class RenkoCounterTest {

    /**
     * 在驱逐之后，计数器必须从保留的起始索引开始重新构建数据，而不是从被驱逐的区域回溯到索引 0。对被驱逐的 K
     * 线数据的读取会观察到被固定的初始价格，并将每个有界序列的追加操作转换为对整个数据流历史记录的重新构建。
     */
    @Test
    public void rebuildAfterEvictionStaysWithinRetainedWindow() {
        var series = new MockBarSeriesBuilder().withData(100, 100.4, 100.9, 101.6, 101.2, 101.8).build();
        var counting = new CountingClosePriceIndicator(series);
        var counter = new RenkoCounter(counting, series.numFactory().numOf(0.5));

        for (int i = 0; i <= series.getEndIndex(); i++) {
            counter.stateAt(i);
        }

        series.setMaximumBarCount(3);
        counting.requestedIndices.clear();
        counter.stateAt(series.getEndIndex());

        int beginIndex = series.getBeginIndex();
        assertTrue(counting.requestedIndices.stream().allMatch(i -> i >= beginIndex),
                "evicted indices were read: " + counting.requestedIndices);

        var fresh = new RenkoCounter(new ClosePriceIndicator(series), series.numFactory().numOf(0.5));
        for (int i = beginIndex; i <= series.getEndIndex(); i++) {
            var expected = fresh.stateAt(i);
            var actual = counter.stateAt(i);
            assertEquals(expected.getConsecutiveUp(), actual.getConsecutiveUp(), "consecutive up bricks at index " + i);
            assertEquals(expected.getConsecutiveDown(), actual.getConsecutiveDown(),
                    "consecutive down bricks at index " + i);
        }
    }

    private static final class CountingClosePriceIndicator extends ClosePriceIndicator {

        private final List<Integer> requestedIndices = new ArrayList<>();

        private CountingClosePriceIndicator(BarSeries series) {
            super(series);
        }

        @Override
        public Num getValue(int index) {
            requestedIndices.add(index);
            return super.getValue(index);
        }
    }
}
