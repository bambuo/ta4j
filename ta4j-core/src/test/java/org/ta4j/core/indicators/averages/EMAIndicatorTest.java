/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;
import static org.ta4j.core.num.NaN.NaN;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.ExternalIndicatorTest;
import org.ta4j.core.Indicator;
import org.ta4j.core.TestUtils;
import org.ta4j.core.TraceTestLogger;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.XLSIndicatorTest;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.LogReturnIndicator;
import org.ta4j.core.indicators.helpers.TRIndicator;
import org.ta4j.core.indicators.numeric.UnaryOperationIndicator;
import org.ta4j.core.indicators.volume.OnBalanceVolumeIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public class EMAIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private final ExternalIndicatorTest xls;

    public EMAIndicatorTest(NumFactory numFactory) {
        super((data, params) -> new EMAIndicator(data, (int) params[0]), numFactory);
        xls = new XLSIndicatorTest(this.getClass(), "EMA.xls", 6, numFactory);
    }

    private BarSeries data;

    @BeforeEach
    public void setUp() {
        data = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(64.75, 63.79, 63.73, 63.73, 63.55, 63.19, 63.91, 63.85, 62.95, 63.37, 61.33, 61.51)
                .build();
    }

    @Test
    public void dependentReseedsWhenRecursiveSourceLosesItsBridge() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        EMAIndicator actual = new EMAIndicator(new OnBalanceVolumeIndicator(series), 2);
        for (int index = 0; index < 6; index++) {
            series.barBuilder().closePrice(10 + index).volume(10).add();
            actual.getValue(index);
        }
        series.setMaximumBarCount(1);
        series.barBuilder().closePrice(20).volume(10).add();
        EMAIndicator fresh = new EMAIndicator(new OnBalanceVolumeIndicator(series), 2);
        assertNumEquals(fresh.getValue(series.getEndIndex()), actual.getValue(series.getEndIndex()));
        assertTrue(actual.getValue(series.getEndIndex()).isNaN());
    }

    @Test
    public void removedReadPreservesCachedTerminalHeadWithoutSourceLookback() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        EMAIndicator actual = new EMAIndicator(new LogReturnIndicator(series), 2);
        for (int index = 0; index < 6; index++) {
            series.barBuilder().closePrice(10 + index * index).add();
            actual.getValue(index);
        }
        Num consumed = actual.getValue(series.getEndIndex());
        series.setMaximumBarCount(1);
        assertNumEquals(consumed, actual.getValue(series.getBeginIndex()));
        assertNumEquals(consumed, actual.getValue(0));
        assertNumEquals(consumed, actual.getValue(series.getBeginIndex()));
    }

    @Test
    public void removedIndexReadContinuesRetainedPredecessorChainInsteadOfReseeding() {
        BarSeries moving = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        moving.setMaximumBarCount(2);
        EMAIndicator actual = new EMAIndicator(new ClosePriceIndicator(moving), 2);
        EMAIndicator expected = new EMAIndicator(new ClosePriceIndicator(unbounded), 2);
        for (int index = 0; index < 6; index++) {
            moving.barBuilder().closePrice(10 + index * 7 % 11).add();
            unbounded.barBuilder().closePrice(10 + index * 7 % 11).add();
            assertNumEquals(expected.getValue(index), actual.getValue(index));
        }
        for (int index = 6; index < 8; index++) {
            moving.barBuilder().closePrice(10 + index * 7 % 11).add();
            unbounded.barBuilder().closePrice(10 + index * 7 % 11).add();
        }

        assertEquals(6, moving.getBeginIndex());
        // 被移除的读取操作指向了保留的头部，该头部继续来自缓存的前一个元素，并且不得重新启动实时链的预热过程。
        assertNumEquals(expected.getValue(6), actual.getValue(0));
        assertNumEquals(expected.getValue(7), actual.getValue(7));
        moving.barBuilder().closePrice(17).add();
        unbounded.barBuilder().closePrice(17).add();
        assertNumEquals(expected.getValue(8), actual.getValue(8));
    }

    @Test
    public void firstValueShouldBeNaNDuringUnstablePeriod() {
        Indicator<Num> indicator = getIndicator(new ClosePriceIndicator(data), 1);
        // 当 barCount=1 时，不稳定期为 1，因此索引 0 应返回 NaN。
        assertThat(Double.isNaN(indicator.getValue(0).doubleValue())).isTrue();
    }

    @Test
    public void movingSeriesContinuesRecurrenceAcrossHeadAdvances() {
        // #1666：一个动态序列在每次追加时都会添加一根 K 线。每个添加的 K
        // 线必须延续缓存中的重复周期，因此实时数据和历史数据显示的是一个无限制的序列，而不是从保留的头部重建的链条。
        double[] closes = { 10, 13, 9, 15, 11, 17, 12, 19, 14, 21, 13, 18 };
        BarSeries moving = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        moving.setMaximumBarCount(4);
        BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        EMAIndicator ema = new EMAIndicator(new ClosePriceIndicator(moving), 3);
        EMAIndicator reference = new EMAIndicator(new ClosePriceIndicator(unbounded), 3);
        for (int i = 0; i < closes.length; i++) {
            moving.barBuilder().closePrice(closes[i]).add();
            unbounded.barBuilder().closePrice(closes[i]).add();
            assertNumEquals(reference.getValue(i), ema.getValue(i));
        }
        assertEquals(8, moving.getBeginIndex());
        for (int i = moving.getBeginIndex(); i <= moving.getEndIndex(); i++) {
            assertNumEquals(reference.getValue(i), ema.getValue(i));
        }

        // 如果没有缓存的前代数据，链会在保留的头部重新启动，并从那里开始预热。
        EMAIndicator fresh = new EMAIndicator(new ClosePriceIndicator(moving), 3);
        assertTrue(fresh.getValue(10).isNaN());
        assertNumEquals(18, fresh.getValue(11));
    }

    @Test
    public void nestedRecursiveSourceWarmsUpBeforeItsInputsLeaveTheWindow() {
        BarSeries moving = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        moving.setMaximumBarCount(3);
        BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        EMAIndicator actual = new EMAIndicator(new RSIIndicator(new ClosePriceIndicator(moving), 3), 3);
        EMAIndicator reference = new EMAIndicator(new RSIIndicator(new ClosePriceIndicator(unbounded), 3), 3);
        int[] closes = { 10, 13, 9, 15, 11, 17, 12, 19 };
        for (int index = 0; index < closes.length; index++) {
            moving.barBuilder().closePrice(closes[index]).add();
            unbounded.barBuilder().closePrice(closes[index]).add();
            assertNumEquals(reference.getValue(index), actual.getValue(index));
        }
    }

    @Test
    public void twoBarWindowContinuesChainFromFormerTerminalValue() {
        TraceTestLogger capture = new TraceTestLogger();
        capture.open();
        try {
            // 在有两个保留的 K 线的情况下，每个附加 K 线的前身是前一个终止 K 线。其数值必须在附加过程中保持不变，否则在之前的 K
            // 线离开窗口后，链条将不得不重新计算该 K 线的数值，并在每根 K 线上重新生成。
            BarSeries moving = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            moving.setMaximumBarCount(2);
            BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            EMAIndicator ema = new EMAIndicator(new ClosePriceIndicator(moving), 3);
            EMAIndicator reference = new EMAIndicator(new ClosePriceIndicator(unbounded), 3);
            for (int i = 0; i < 10; i++) {
                moving.barBuilder().closePrice(10 + 3 * (i % 3)).add();
                unbounded.barBuilder().closePrice(10 + 3 * (i % 3)).add();
                assertNumEquals(reference.getValue(i), ema.getValue(i));
            }
            assertThat(ema.getValue(9).isNaN()).isFalse();
        } finally {
            capture.close();
        }
    }

    @Test
    public void oneBarWindowRetainsThePredecessorWithoutReseedingEveryAppend() {
        BarSeries moving = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        moving.setMaximumBarCount(1);
        EMAIndicator indicator = new EMAIndicator(new ClosePriceIndicator(moving), 3);
        TraceTestLogger capture = new TraceTestLogger();
        capture.open();
        try {
            for (int index = 0; index < 8; index++) {
                moving.barBuilder().closePrice(10 + index).add();
                Num actual = indicator.getValue(index);
                if (index < 3) {
                    assertTrue(actual.isNaN());
                } else if (index == 3) {
                    assertNumEquals(13, actual);
                } else if (index == 7) {
                    assertNumEquals(16.0625, actual);
                }
            }
            moving.getLastBar().addPrice(numFactory.numOf(27));
            assertNumEquals(21.0625, indicator.getValue(7));
        } finally {
            capture.close();
        }
    }

    @Test
    public void oneBarWindowPreservesWarmUpAndConsumedHistory() {
        BarSeries moving = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        moving.setMaximumBarCount(1);
        BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        EMAIndicator actual = new EMAIndicator(new ClosePriceIndicator(moving), 3);
        EMAIndicator expected = new EMAIndicator(new ClosePriceIndicator(unbounded), 3);
        assertEquals(3, actual.getCountOfUnstableBars());
        for (int index = 0; index < 8; index++) {
            moving.barBuilder().closePrice(10 + index * 7 % 11).add();
            unbounded.barBuilder().closePrice(10 + index * 7 % 11).add();
            assertNumEquals(expected.getValue(index), actual.getValue(index));
            moving.getLastBar().addPrice(numOf(20 + index));
            unbounded.getLastBar().addPrice(numOf(20 + index));
            assertNumEquals(expected.getValue(index), actual.getValue(index));
            assertNumEquals(actual.getValue(index), actual.getValue(-1));
        }
        assertTrue(new EMAIndicator(new ClosePriceIndicator(moving), 3).getValue(7).isNaN());
    }

    @Test
    public void warmedRecursiveSourceContinuesBelowItsInitialWarmUpCapacity() {
        BarSeries bounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        EMAIndicator actual = new EMAIndicator(new EMAIndicator(new ClosePriceIndicator(bounded), 4), 2);
        EMAIndicator expected = new EMAIndicator(new EMAIndicator(new ClosePriceIndicator(unbounded), 4), 2);
        for (int index = 0; index < 10; index++) {
            bounded.barBuilder().closePrice(100 + index * 7 % 19).add();
            unbounded.barBuilder().closePrice(100 + index * 7 % 19).add();
            assertNumEquals(expected.getValue(index), actual.getValue(index));
        }
        bounded.setMaximumBarCount(1);
        assertNumEquals(expected.getValue(9), actual.getValue(9));
        bounded.barBuilder().closePrice(123).add();
        unbounded.barBuilder().closePrice(123).add();
        assertNumEquals(expected.getValue(10), actual.getValue(10));
    }

    @Test
    public void retainedHeadEditReseedsWhenSourceLookbackWasRemoved() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.setMaximumBarCount(3);
        EMAIndicator actual = new EMAIndicator(new LogReturnIndicator(series), 2);
        for (int index = 0; index < 8; index++) {
            series.barBuilder().closePrice(100 + index * 7 % 19).add();
            actual.getValue(index);
        }
        series.getBar(series.getBeginIndex()).addPrice(numOf(150));
        EMAIndicator fresh = new EMAIndicator(new LogReturnIndicator(series), 2);
        assertNumEquals(fresh.getValue(7), actual.getValue(7));
        series.barBuilder().closePrice(127).add();
        assertNumEquals(fresh.getValue(8), actual.getValue(8));
    }

    @Test
    public void retainedHeadEditReseedsWhenSourceCacheFloorExceedsItsWarmUp() {
        for (boolean wrapped : List.of(false, true)) {
            for (boolean observeHeadAdvance : List.of(false, true)) {
                BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
                series.setMaximumBarCount(3);
                Indicator<Num> source = new TRIndicator(series);
                EMAIndicator actual = new EMAIndicator(wrapped ? UnaryOperationIndicator.abs(source) : source, 2);
                for (int index = 0; index < 8; index++) {
                    double close = 100 + index * 7 % 19;
                    series.barBuilder()
                            .openPrice(close)
                            .highPrice(close + 1)
                            .lowPrice(close - 1)
                            .closePrice(close)
                            .add();
                    actual.getValue(index);
                }
                series.barBuilder().openPrice(127).highPrice(128).lowPrice(126).closePrice(127).add();
                if (observeHeadAdvance) {
                    actual.getValue(8);
                }
                series.getBar(series.getBeginIndex()).addPrice(numOf(150));
                Indicator<Num> freshSource = new TRIndicator(series);
                EMAIndicator fresh = new EMAIndicator(wrapped ? UnaryOperationIndicator.abs(freshSource) : freshSource,
                        2);
                assertNumEquals(fresh.getValue(8), actual.getValue(8));
                series.barBuilder().openPrice(115).highPrice(116).lowPrice(114).closePrice(115).add();
                assertNumEquals(fresh.getValue(9), actual.getValue(9));
            }
        }
    }

    @Test
    public void retainedInteriorEditReseedsOnlyBelowSourceCacheFloor() {
        for (int changedOffset : List.of(1, 3, 4)) {
            for (boolean wrapped : List.of(false, true)) {
                for (boolean observeHeadAdvance : List.of(false, true)) {
                    BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
                    BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
                    Indicator<Num> source = new SMAIndicator(new ClosePriceIndicator(series), 5);
                    EMAIndicator actual = new EMAIndicator(wrapped ? UnaryOperationIndicator.abs(source) : source, 2);
                    for (int index = 0; index < 12; index++) {
                        double close = 100 + index * 7 % 19;
                        series.barBuilder().closePrice(close).add();
                        unbounded.barBuilder().closePrice(close).add();
                        actual.getValue(index);
                    }
                    series.setMaximumBarCount(7);
                    if (observeHeadAdvance) {
                        actual.getValue(11);
                    }
                    int changedIndex = series.getBeginIndex() + changedOffset;
                    series.getBar(changedIndex).addPrice(numOf(150));
                    unbounded.getBar(changedIndex).addPrice(numOf(150));
                    BarSeries expectedSeries = changedOffset < 4 ? series : unbounded;
                    Indicator<Num> freshSource = new SMAIndicator(new ClosePriceIndicator(expectedSeries), 5);
                    EMAIndicator expected = new EMAIndicator(
                            wrapped ? UnaryOperationIndicator.abs(freshSource) : freshSource, 2);
                    assertNumEquals(expected.getValue(11), actual.getValue(11));
                    series.barBuilder().closePrice(127).add();
                    unbounded.barBuilder().closePrice(127).add();
                    assertNumEquals(expected.getValue(12), actual.getValue(12));
                }
            }
        }
    }

    @Test
    public void terminalEditOverRawRecursiveSourceKeepsFullHistoryRecurrence() {
        for (boolean observeEdit : List.of(false, true)) {
            BarSeries bounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            bounded.setMaximumBarCount(3);
            EMAIndicator actual = new EMAIndicator(new OnBalanceVolumeIndicator(bounded), 2);
            EMAIndicator expected = new EMAIndicator(new OnBalanceVolumeIndicator(unbounded), 2);
            for (int index = 0; index < 8; index++) {
                double close = 100 + index * 7 % 19;
                bounded.barBuilder().closePrice(close).volume(10 + index).add();
                unbounded.barBuilder().closePrice(close).volume(10 + index).add();
                assertNumEquals(expected.getValue(index), actual.getValue(index));
            }

            bounded.getLastBar().addPrice(numOf(150));
            unbounded.getLastBar().addPrice(numOf(150));
            if (observeEdit) {
                assertNumEquals(expected.getValue(7), actual.getValue(7));
            }
            for (int index = 8; index < 11; index++) {
                double close = 100 + index * 7 % 19;
                bounded.barBuilder().closePrice(close).volume(10 + index).add();
                unbounded.barBuilder().closePrice(close).volume(10 + index).add();
                assertNumEquals(expected.getValue(index), actual.getValue(index));
            }
        }
    }

    @Test
    public void emptySeriesReturnsNaNWithoutRecursing() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        EMAIndicator ema = new EMAIndicator(new ClosePriceIndicator(series), 1);

        assertTrue(new EMAIndicator(new ClosePriceIndicator(series), 3).getValue(0).isNaN());
        assertTrue(ema.getValue(0).isNaN());

        // 空系列读取操作不得留下后续会再次使用的数值。
        EMAIndicator reference = new EMAIndicator(new ClosePriceIndicator(unbounded), 1);
        for (int i = 0; i < 4; i++) {
            series.barBuilder().closePrice(10 + i).add();
            unbounded.barBuilder().closePrice(10 + i).add();
        }
        for (int i = 0; i < 4; i++) {
            assertNumEquals(reference.getValue(i), ema.getValue(i));
        }
    }

    @Test
    public void removedIndexReadServesRetainedFirstAvailableValue() {
        // 一个已移除的索引映射到了第一个可用的 K 线。一旦链条在预热期之后继续运行，该 K
        // 线将保留完整的历史数据，并且两个请求必须达成一致，而不是采用已移除的读取重新播种方式。
        BarSeries moving = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        moving.setMaximumBarCount(3);
        EMAIndicator ema = new EMAIndicator(new ClosePriceIndicator(moving), 2);
        for (int i = 0; i < 8; i++) {
            moving.barBuilder().closePrice(10 + 3 * (i % 3)).add();
            ema.getValue(i);
        }
        int beginIndex = moving.getBeginIndex();
        assertThat(ema.getValue(beginIndex).isNaN()).isFalse();
        assertNumEquals(ema.getValue(beginIndex), ema.getValue(beginIndex - 1));
        assertNumEquals(ema.getValue(beginIndex), ema.getValue(0));
    }

    @Test
    public void readRecomputesWhenHeadAdvancesMidRead() {
        HeadAdvancingSource.assertReadRecomputesAfterMidReadHeadAdvance(numFactory,
                source -> new EMAIndicator(source, 2));
    }

    @Test
    public void continuedChainKeepsFullHistoryWarmUpWhenWindowIsShorterThanWarmUp() {
        TraceTestLogger capture = new TraceTestLogger();
        capture.open();
        try {
            // 窗口（3 根 K 线）比预热期（5 根 K 线）短。预热期是从链种子位置开始计算的，因此连续的链仍然……
            // 在索引 5 处稳定，就像一个无界序列一样；对修剪后的索引的读取不应重新生成活跃链。
            BarSeries moving = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            moving.setMaximumBarCount(3);
            BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            EMAIndicator ema = new EMAIndicator(new ClosePriceIndicator(moving), 5);
            EMAIndicator reference = new EMAIndicator(new ClosePriceIndicator(unbounded), 5);
            for (int i = 0; i < 10; i++) {
                moving.barBuilder().closePrice(10 + i * (i % 2 == 0 ? 1 : -1)).add();
                unbounded.barBuilder().closePrice(10 + i * (i % 2 == 0 ? 1 : -1)).add();
                if (i == 7) {
                    ema.getValue(0);
                }
                Num value = ema.getValue(i);
                assertNumEquals(reference.getValue(i), value);
                assertThat(value.isNaN()).isEqualTo(i < 5);
            }
        } finally {
            capture.close();
        }
    }

    @Test
    public void negativeIndexRemainsNaNDuringWarmup() {
        EMAIndicator ema = new EMAIndicator(new ClosePriceIndicator(data), 2);

        assertThat(Double.isNaN(ema.getValue(-1).doubleValue())).isTrue();
    }

    @Test
    public void removedIndicesMapToRetainedHeadWarmupValue() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5, 6).build();
        series.setMaximumBarCount(5);
        EMAIndicator ema = new EMAIndicator(new ClosePriceIndicator(series), 2);

        assertEquals(1, series.getBeginIndex());
        assertThat(Double.isNaN(ema.getValue(0).doubleValue())).isTrue();
        assertThat(Double.isNaN(ema.getValue(1).doubleValue())).isTrue();
        assertThat(Double.isNaN(ema.getValue(2).doubleValue())).isTrue();
        assertNumEquals(4, ema.getValue(3));
    }

    @Test
    public void removedIndexReadRefreshesToNewRetainedHeadAfterPrune() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4).build();
        series.setMaximumBarCount(3);
        EMAIndicator ema = new EMAIndicator(new ClosePriceIndicator(series), 2);

        assertThat(Double.isNaN(ema.getValue(0).doubleValue())).isTrue();

        series.barBuilder().endTime(series.getLastBar().getEndTime().plusSeconds(1)).closePrice(8).add();

        assertEquals(2, series.getBeginIndex());
        assertThat(Double.isNaN(ema.getValue(0).doubleValue())).isTrue();
        assertThat(Double.isNaN(ema.getValue(series.getBeginIndex()).doubleValue())).isTrue();
        assertNumEquals(8, ema.getValue(4));
    }

    @Test
    public void removedIndexReadDoesNotLookAheadWhenStableBarBecomesAvailable() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4).build();
        series.setMaximumBarCount(3);
        EMAIndicator ema = new EMAIndicator(new ClosePriceIndicator(series), 3);

        assertThat(Double.isNaN(ema.getValue(0).doubleValue())).isTrue();

        series.setMaximumBarCount(4);
        series.barBuilder().endTime(series.getLastBar().getEndTime().plusSeconds(1)).closePrice(5).add();

        assertThat(Double.isNaN(ema.getValue(0).doubleValue())).isTrue();
        assertThat(Double.isNaN(ema.getValue(series.getBeginIndex()).doubleValue())).isTrue();
        assertNumEquals(5, ema.getValue(4));
    }

    @Test
    public void concurrentPruneDoesNotDeadlockRecursiveRead() throws Exception {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4).build();
        series.setMaximumBarCount(4);
        CountDownLatch calculationStarted = new CountDownLatch(1);
        CountDownLatch allowCalculation = new CountDownLatch(1);
        AtomicBoolean blockCurrentIndex = new AtomicBoolean(true);
        Indicator<Num> source = new AbstractIndicator<Num>(series) {
            @Override
            public Num getValue(int index) {
                if (index == 3 && blockCurrentIndex.compareAndSet(true, false)) {
                    calculationStarted.countDown();
                    try {
                        assertTrue(allowCalculation.await(5, TimeUnit.SECONDS),
                                "recursive calculation was not released");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(e);
                    }
                }
                return getBarSeries().getBar(index).getClosePrice();
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        EMAIndicator ema = new EMAIndicator(source, 1);
        ExecutorService executor = Executors.newFixedThreadPool(2, task -> {
            Thread thread = new Thread(task, "ema-prune-regression");
            thread.setDaemon(true);
            return thread;
        });
        CountDownLatch resetReaderStarted = new CountDownLatch(1);
        AtomicReference<Thread> resetReaderThread = new AtomicReference<>();

        try {
            Future<Num> recursiveRead = executor.submit(() -> ema.getValue(3));
            assertTrue(calculationStarted.await(5, TimeUnit.SECONDS), "recursive calculation never started");
            series.barBuilder().endTime(series.getLastBar().getEndTime().plusSeconds(1)).closePrice(5).add();

            Future<Num> resetRead = executor.submit(() -> {
                resetReaderThread.set(Thread.currentThread());
                resetReaderStarted.countDown();
                return ema.getValue(4);
            });
            assertTrue(resetReaderStarted.await(5, TimeUnit.SECONDS), "reset reader never started");

            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            Thread.State resetReaderState;
            do {
                resetReaderState = resetReaderThread.get().getState();
                if (resetReaderState == Thread.State.BLOCKED || resetReaderState == Thread.State.WAITING
                        || resetReaderState == Thread.State.TIMED_WAITING) {
                    break;
                }
                Thread.onSpinWait();
            } while (System.nanoTime() < deadline);
            assertThat(resetReaderState).isIn(Thread.State.BLOCKED, Thread.State.WAITING, Thread.State.TIMED_WAITING);

            allowCalculation.countDown();
            assertNumEquals(4, recursiveRead.get(5, TimeUnit.SECONDS));
            assertNumEquals(5, resetRead.get(5, TimeUnit.SECONDS));
        } finally {
            allowCalculation.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    public void usingBarCount10UsingClosePrice() {
        Indicator<Num> indicator = getIndicator(new ClosePriceIndicator(data), 10);
        // 指数 9 处于不稳定期（barCount=10，因此指数 0-9 均不稳定）
        assertThat(Double.isNaN(indicator.getValue(9).doubleValue())).isTrue();
        // 索引 10 是不稳定期后的第一个有效值——初始值设为当前值
        assertNumEquals(61.33, indicator.getValue(10)); // 不稳定期后的第一个数值 = 当前数值
        // 索引 11 是第一个计算得到的 EMA 值（来自索引 10）。
        // 当 barCount=10 时，乘数=2/(10+1)=2/11≈0.1818
        // EMA(11) = 61.33 + (61.51 - 61.33) * 0.1818 ≈ 61.33 + 0.18 * 0.1818 ≈ 61.33 +
        // 0.0327 ≈ 61.3627
        Num value11 = indicator.getValue(11);
        assertThat(value11.doubleValue()).isGreaterThan(61.33);
        assertThat(value11.doubleValue()).isLessThan(62.0);
    }

    @Test
    public void stackOverflowError() throws Exception {
        var bigSeries = new MockBarSeriesBuilder().build();
        for (int i = 0; i < 10000; i++) {
            bigSeries.barBuilder().closePrice(i).add();
        }
        Indicator<Num> indicator = getIndicator(new ClosePriceIndicator(bigSeries), 10);
        // 如果在这里使用了 StackOverflowError，那么 RecursiveCachedIndicator 就无法按预期正常工作。
        assertNumEquals(9994.5, indicator.getValue(9999));
    }

    @Test
    public void externalData() throws Exception {
        BarSeries xlsSeries = xls.getSeries();
        Indicator<Num> closePrice = new ClosePriceIndicator(xlsSeries);
        Indicator<Num> indicator;

        indicator = getIndicator(closePrice, 1);
        // 当 barCount=1 时，不稳定期为 1，因此索引 0 返回的是 NaN
        // 的值。不稳定期之后的数值最初会有所不同，但最终应该会趋于一致。只需检查最终值即可。
        assertEquals(329.0, indicator.getValue(indicator.getBarSeries().getEndIndex()).doubleValue(),
                TestUtils.GENERAL_OFFSET);

        indicator = getIndicator(closePrice, 3);
        // 当 barCount=3 时，不稳定期为 3，因此索引 0-2 在不稳定期后的返回值最初会有所不同，但最终应趋于一致。只需检查结束值即可。
        assertEquals(327.7748, indicator.getValue(indicator.getBarSeries().getEndIndex()).doubleValue(),
                TestUtils.GENERAL_OFFSET);

        indicator = getIndicator(closePrice, 13);
        // 当 barCount=13 时，不稳定期为 13，因此索引 0-12 在不稳定期后的返回值最初会有所不同，但最终应趋于一致。只需检查结束值即可。
        assertEquals(327.4076, indicator.getValue(indicator.getBarSeries().getEndIndex()).doubleValue(),
                TestUtils.GENERAL_OFFSET);
    }

    @Test
    public void returnsNaNWhenCurrentValueIsNaN() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10, 11, 12, 13, 14).build();
        List<Num> values = Arrays.asList(numFactory.numOf(10.0), numFactory.numOf(11.0), numFactory.numOf(12.0), NaN,
                numFactory.numOf(14.0));
        MockIndicator mockIndicator = new MockIndicator(series, values);
        EMAIndicator ema = new EMAIndicator(mockIndicator, 3);

        // 索引 0、1、2 处于不稳定期（barCount=3）
        assertThat(Double.isNaN(ema.getValue(0).doubleValue())).isTrue();
        assertThat(Double.isNaN(ema.getValue(1).doubleValue())).isTrue();
        assertThat(Double.isNaN(ema.getValue(2).doubleValue())).isTrue();
        // 索引 3：当前值为 NaN，应返回 NaN
        assertThat(Double.isNaN(ema.getValue(3).doubleValue())).isTrue();
    }

    @Test
    public void recoversFromNaNInPreviousValue() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10, 11, 12, 13, 14).build();
        List<Num> values = Arrays.asList(numFactory.numOf(10.0), numFactory.numOf(11.0), numFactory.numOf(12.0), NaN,
                numFactory.numOf(14.0));
        MockIndicator mockIndicator = new MockIndicator(series, values);
        EMAIndicator ema = new EMAIndicator(mockIndicator, 3);

        // 索引 0、1、2 处于不稳定期（barCount=3）
        assertThat(Double.isNaN(ema.getValue(0).doubleValue())).isTrue();
        assertThat(Double.isNaN(ema.getValue(1).doubleValue())).isTrue();
        assertThat(Double.isNaN(ema.getValue(2).doubleValue())).isTrue();

        // 索引 3：当前值为 NaN，应返回 NaN
        assertThat(Double.isNaN(ema.getValue(3).doubleValue())).isTrue();

        // 索引 4 应该恢复——当前一个值为 NaN 时，重置为当前值（14.0）
        Num value4 = ema.getValue(4);
        assertThat(value4).isEqualByComparingTo(numFactory.numOf(14.0));
    }

    @Test
    public void returnsNaNWhenFirstValueIsNaN() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10, 11, 12, 13).build();
        List<Num> values = Arrays.asList(NaN, numFactory.numOf(11.0), numFactory.numOf(12.0), numFactory.numOf(13.0));
        MockIndicator mockIndicator = new MockIndicator(series, values);
        EMAIndicator ema = new EMAIndicator(mockIndicator, 3);

        // 索引 0、1、2 处于不稳定期（barCount=3）
        assertThat(Double.isNaN(ema.getValue(0).doubleValue())).isTrue();
        assertThat(Double.isNaN(ema.getValue(1).doubleValue())).isTrue();
        assertThat(Double.isNaN(ema.getValue(2).doubleValue())).isTrue();
        // 索引 3：在不稳定期之后的第一个有效值，但之前的值为 NaN，因此应返回当前值。
        Num value3 = ema.getValue(3);
        assertThat(value3).isEqualByComparingTo(numFactory.numOf(13.0));
    }

    @Test
    public void handlesNonZeroBeginIndex() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10, 11, 12, 13, 14, 15)
                .build();
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        EMAIndicator ema = new EMAIndicator(closePrice, 3);

        int beginIndex = series.getBeginIndex();
        int unstableBars = ema.getCountOfUnstableBars();
        // 在不稳定时期，应返回 NaN
        for (int i = beginIndex; i < beginIndex + unstableBars; i++) {
            assertThat(Double.isNaN(ema.getValue(i).doubleValue())).isTrue();
        }
        // 在不稳定期过后，应返回有效值
        Num valueAfterUnstable = ema.getValue(beginIndex + unstableBars);
        assertThat(Double.isNaN(valueAfterUnstable.doubleValue())).isFalse();
    }

    @Test
    public void handlesNaNInInputValues() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10, 11, 12, 13).build();
        List<Num> values = Arrays.asList(numFactory.numOf(10.0), numFactory.numOf(11.0), numFactory.numOf(12.0), NaN);
        MockIndicator mockIndicator = new MockIndicator(series, values);
        EMAIndicator ema = new EMAIndicator(mockIndicator, 3);

        // 索引 0、1、2 处于不稳定期（barCount=3）
        assertThat(Double.isNaN(ema.getValue(0).doubleValue())).isTrue();
        assertThat(Double.isNaN(ema.getValue(1).doubleValue())).isTrue();
        assertThat(Double.isNaN(ema.getValue(2).doubleValue())).isTrue();
        // 索引 3：当前值为 NaN，应返回 NaN
        assertThat(Double.isNaN(ema.getValue(3).doubleValue())).isTrue();
    }

    @Test
    public void preventsNaNContamination() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10, 11, 12, 13, 14, 15, 16)
                .build();
        List<Num> values = Arrays.asList(numFactory.numOf(10.0), numFactory.numOf(11.0), numFactory.numOf(12.0), NaN,
                numFactory.numOf(14.0), numFactory.numOf(15.0), numFactory.numOf(16.0));
        MockIndicator mockIndicator = new MockIndicator(series, values);
        EMAIndicator ema = new EMAIndicator(mockIndicator, 3);

        // 索引 0、1、2 处于不稳定期（barCount=3）
        assertThat(Double.isNaN(ema.getValue(0).doubleValue())).isTrue();
        assertThat(Double.isNaN(ema.getValue(1).doubleValue())).isTrue();
        assertThat(Double.isNaN(ema.getValue(2).doubleValue())).isTrue();

        // 索引 3：当前值为 NaN，应返回 NaN
        assertThat(Double.isNaN(ema.getValue(3).doubleValue())).isTrue();

        // 索引 4 应该恢复（重置为当前值 14.0）。
        Num value4 = ema.getValue(4);
        assertThat(value4).isEqualByComparingTo(numFactory.numOf(14.0));

        // 索引 5 应继续正常的 EMA 计算（未受污染）
        Num value5 = ema.getValue(5);
        assertThat(value5).isNotNull();
        assertThat(Double.isNaN(value5.doubleValue())).isFalse();
        // 应该是从 14.0 开始的有效 EMA 计算
        assertThat(value5.doubleValue()).isGreaterThan(14.0);
    }

    @Test
    public void recoversWhenChainedAfterRsiIndicator() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 3, 4, 5).build();
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        RSIIndicator rsi = new RSIIndicator(closePrice, 3);
        EMAIndicator emaOnRsi = new EMAIndicator(rsi, 2);

        // EMA 不稳定期比 RSI 短，因此 NaN 应该能够延续到 RSI 不稳定窗口期间。
        assertThat(Num.isNaNOrNull(emaOnRsi.getValue(0))).isTrue();
        assertThat(Num.isNaNOrNull(emaOnRsi.getValue(1))).isTrue();
        assertThat(Num.isNaNOrNull(emaOnRsi.getValue(2))).isTrue();

        Num firstRsiValue = rsi.getValue(3);
        assertThat(firstRsiValue).isEqualByComparingTo(numFactory.hundred());
        // 恢复：EMA 重新设定为第一个稳定的 RSI 值，而不是保持为 NaN
        assertThat(emaOnRsi.getValue(3)).isEqualByComparingTo(firstRsiValue);

        // 独立计算的参考值：Wilder RSI(3)基于收盘价
        // [1,2,3,4,3,4,5] 表示 RSI(4) = 100 - 100/(1 + (2/3)/(1/3)) = 66.666...，因此
        // EMA(4) = 100 + (66.666... - 100) * 2/3 = 77.777...; RSI(5) 等于 77.777...，
        // 因此，递归运算会导致 EMA(5) = EMA(4) = 77.777...（双方都同意）。
        // GENERAL_OFFSET 内的工厂)。
        assertNumEquals(77.7778, emaOnRsi.getValue(4));
        assertNumEquals(77.7778, emaOnRsi.getValue(5));
    }

    @Test
    public void serializationRoundTrip() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15)
                .build();
        Indicator<Num> base = new ClosePriceIndicator(series);
        EMAIndicator original = new EMAIndicator(base, 5);

        String json = original.toJson();
        @SuppressWarnings("unchecked")
        Indicator<Num> reconstructed = (Indicator<Num>) Indicator.fromJson(series, json);

        assertThat(reconstructed).isInstanceOf(EMAIndicator.class);
        assertThat(reconstructed.toDescriptor()).isEqualTo(original.toDescriptor());

        // 在不稳定时期后比较数值
        int unstableBars = original.getCountOfUnstableBars();
        for (int i = series.getBeginIndex() + unstableBars; i <= series.getEndIndex(); i++) {
            Num expected = original.getValue(i);
            Num actual = reconstructed.getValue(i);
            if (Num.isNaNOrNull(expected) || Num.isNaNOrNull(actual)) {
                assertThat(Num.isNaNOrNull(actual)).isEqualTo(Num.isNaNOrNull(expected));
            } else {
                assertThat(actual).isEqualTo(expected);
            }
        }
    }

    @Test
    @org.junit.jupiter.api.Timeout(value = 30, unit = TimeUnit.SECONDS)
    public void headThatNeverSettlesReturnsUncachedNaNInsteadOfSpinningForever() {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5).build();
        java.util.concurrent.atomic.AtomicInteger reads = new java.util.concurrent.atomic.AtomicInteger();
        AtomicBoolean churn = new AtomicBoolean(true);
        // 模拟一个在每对读取之间执行剪枝操作的写入器：开始索引会交替变化，因此没有任何计算过程中会看到稳定的头部数据。
        BarSeries churning = (BarSeries) java.lang.reflect.Proxy.newProxyInstance(BarSeries.class.getClassLoader(),
                new Class<?>[] { BarSeries.class }, (proxy, method, arguments) -> {
                    if (churn.get() && method.getName().equals("getBeginIndex")) {
                        return reads.getAndIncrement() % 2;
                    }
                    try {
                        return method.invoke(source, arguments);
                    } catch (java.lang.reflect.InvocationTargetException failure) {
                        throw failure.getCause();
                    }
                });
        EMAIndicator ema = new EMAIndicator(new ClosePriceIndicator(churning), 2);

        assertTrue(ema.getValue(3).isNaN());

        churn.set(false);
        assertNumEquals(new EMAIndicator(new ClosePriceIndicator(source), 2).getValue(3), ema.getValue(3));
    }

    @Test
    public void unrepresentableRecurrenceReturnsNaNAndRecovers() {
        NumFactory strict = DecimalNumFactory.getInstance(new MathContext(1, RoundingMode.UNNECESSARY));
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(strict).build();
        for (int close : new int[] { 9, 9, 9, 9, -9, 9 }) {
            series.barBuilder().openPrice(close).lowPrice(close).highPrice(close).closePrice(close).amount(0).add();
        }
        var ema = new EMAIndicator(new ClosePriceIndicator(series), 3);

        assertNumEquals(9, ema.getValue(3));
        // -9 - 9 = -18，需要两个有效数字
        assertSame(NaN, ema.getValue(4));
        assertNumEquals(9, ema.getValue(5));
    }

    @Test
    public void overflowingRecurrenceReturnsNaNAndRecovers() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(1e308, 1e308, 1e308, 1e308, -1e308, 9)
                .build();
        var ema = new EMAIndicator(new ClosePriceIndicator(series), 3);

        assertNumEquals(1e308, ema.getValue(3));
        // -1e308 - 1e308 溢出到负无穷
        assertSame(NaN, ema.getValue(4));
        assertNumEquals(9, ema.getValue(5));
    }
}
