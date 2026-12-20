/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DoubleNumFactory;

/**
 * CF-453 性能要求的回归工具：在超过 100,000 根 K 线中，有大约 1,000 个预测事件和 1,000
 * 个参考事件，这些事件被评估为一个终端范围以及一个 200 根 K 线的指标的每个滚动窗口。
 *
 * <p>
 * 这并非一种简单的时钟断言：它能够在大规模情况下验证结果的正确性，并记录日志中的提取/匹配时间。通过 {@code benchmark}
 * 标签，该功能被排除在默认和完全功能之外。
 */
@Tag("benchmark")
class EventSynchronizationBenchmarkTest {

    private static final Logger LOG = LogManager.getLogger(EventSynchronizationBenchmarkTest.class);

    private static final int BARS = 100_000;
    private static final int EVENT_STRIDE = 100;

    private BarSeries sineSeries() {
        double[] closes = new double[BARS];
        for (int i = 0; i < BARS; i++) {
            closes[i] = 1000.0 + 100.0 * Math.sin(i / 97.0);
        }
        return new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance()).withData(closes).build();
    }

    private Indicator<Boolean> eventsAt(BarSeries series, int stride) {
        return new AbstractIndicator<Boolean>(series) {
            @Override
            public Boolean getValue(int index) {
                return index % stride == 0;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
    }

    @Test
    void evaluatesSparseEventsOverHundredThousandBarsAsOneRange() {
        BarSeries series = sineSeries();
        for (int window : new int[] { 0, 3, 10 }) {
            long start = System.nanoTime();
            EventSynchronizationResult result = EventSynchronizationSupport.synchronize(
                    EventSignals.fromPredicate(series, 0, i -> i % EVENT_STRIDE == 0),
                    EventSignals.fromPredicate(series, 0, i -> i % EVENT_STRIDE == (window == 0 ? 0 : 2)), 0, BARS - 1,
                    window, window);
            long elapsedMs = (System.nanoTime() - start) / 1_000_000;
            assertEquals(BARS / EVENT_STRIDE, result.matchedCount());
            LOG.info(
                    "event-sync benchmark (one range): window {} -> {} ms, {} matches, {} + {} unmatched, mean |offset| {}",
                    window, elapsedMs, result.matchedCount(), result.unmatchedPredictedIndexes().size(),
                    result.unmatchedReferenceIndexes().size(), result.meanAbsoluteOffset());
        }
    }

    @Test
    void evaluatesEveryRollingWindowAcrossHundredThousandBars() {
        BarSeries series = sineSeries();
        Indicator<Boolean> predicted = eventsAt(series, EVENT_STRIDE);
        Indicator<Boolean> reference = eventsAt(series, EVENT_STRIDE);
        EventSynchronizationIndicator indicator = new EventSynchronizationIndicator(predicted, reference, 200, 0, 0);

        // 每 200 根 K 线窗口内，两个完全一致的 stride-100 数据流同时出现时，该窗口内必须包含来自双方的数据，并且得分必须恰好为 1.0。
        long start = System.nanoTime();
        for (int i = 0; i < BARS; i++) {
            indicator.getValue(i);
        }
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        assertEquals(1.0, indicator.getValue(50_000).doubleValue(), 1e-12);
        assertEquals(1.0, indicator.getValue(BARS - 1).doubleValue(), 1e-12);
        EventSynchronizationIndicator.Result terminal = indicator.getResult(BARS - 1);
        assertEquals(2, terminal.matchedCount());
        assertEquals(0, terminal.falsePositives());
        assertEquals(0, terminal.falseNegatives());
        LOG.info("event-sync benchmark (every index): {} bars, 200-bar window -> {} ms total, terminal window {}", BARS,
                elapsedMs, terminal);
    }

    @Test
    void exactCapOneSidedWindowFailsAtTheCacheGuard() {
        // 将 MAX_MATCHING_CELLS 事件存储在一个流中需要
        // 8,000,001 个对齐单元格；缓存保护机制必须拒绝进行追加操作，而不是让匹配器自身的边界在之后触发。
        int endIndex = 8_000_000;
        BarSeries base = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(1d, 2d, 3d)
                .build();
        BaseBarSeries proxy = new BaseBarSeries(base.getName(), base.getBarData()) {
            @Override
            public int getBeginIndex() {
                return 0;
            }

            @Override
            public int getEndIndex() {
                return endIndex;
            }
        };
        Indicator<Boolean> predictedEverywhere = new AbstractIndicator<Boolean>(proxy) {
            @Override
            public Boolean getValue(int index) {
                return true;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        Indicator<Boolean> referenceNowhere = new AbstractIndicator<Boolean>(proxy) {
            @Override
            public Boolean getValue(int index) {
                return false;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        EventSynchronizationIndicator indicator = new EventSynchronizationIndicator(predictedEverywhere,
                referenceNowhere, endIndex, 0, 0);
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                () -> indicator.getResult(endIndex));
        assertTrue(thrown.getMessage().startsWith("event count exceeds"));
    }

    @Test
    void oneSidedWindowMayHoldEventsUpToTheMatcherCellCap() {
        // 单边对齐需要（predictedCount + 1）*（referenceCount +
        // 1）个单元格，因此，其事件仅在窗口中的流，合法可容纳的最大单元格数减去 1 个事件，即 8,000,000
        // 个单元格。缓存的增长必须限制在这个上限内，而不是突破 4,194,304 个条目的前两个幂次方的翻倍上限。
        // 被标记为基准的拥有者，因为它会扫描八百万个索引。
        // 对于单边窗口，正好是合法的最大值：
        // MAX_MATCHING_CELLS - 1 事件需要 (计数 + 1) * 1 = 8,000,000 个单元格。
        int endIndex = 7_999_999;
        BarSeries base = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance()).withData(1d).build();
        BaseBarSeries proxy = new BaseBarSeries(base.getName(), base.getBarData()) {
            @Override
            public int getBeginIndex() {
                return 0;
            }

            @Override
            public int getEndIndex() {
                return endIndex;
            }
        };
        Indicator<Boolean> predictedEverywhere = new AbstractIndicator<Boolean>(proxy) {
            @Override
            public Boolean getValue(int index) {
                return true;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        Indicator<Boolean> referenceNowhere = new AbstractIndicator<Boolean>(proxy) {
            @Override
            public Boolean getValue(int index) {
                return false;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };

        EventSynchronizationIndicator indicator = new EventSynchronizationIndicator(predictedEverywhere,
                referenceNowhere, endIndex, 0, 0);
        EventSynchronizationIndicator.Result r = indicator.getResult(endIndex);
        assertTrue(r.windowAvailable());
        assertEquals(endIndex, r.predictedCount());
        assertEquals(0, r.referenceCount());
        assertEquals(0, r.matchedCount());
    }
}
