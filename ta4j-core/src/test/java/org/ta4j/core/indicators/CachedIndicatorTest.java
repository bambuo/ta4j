/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.ta4j.core.TestUtils.assertNumEquals;
import static org.ta4j.core.TestUtils.saturatedRetainedWindowSeries;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.*;
import org.ta4j.core.TestUtils;
import org.ta4j.core.indicators.averages.EDMAIndicator;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.averages.KAMAIndicator;
import org.ta4j.core.indicators.averages.JMAIndicator;
import org.ta4j.core.indicators.averages.MMAIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.averages.VIDYAIndicator;
import org.ta4j.core.indicators.averages.WildersMAIndicator;
import org.ta4j.core.indicators.averages.ZLEMAIndicator;
import org.ta4j.core.indicators.helpers.AverageIndicator;
import org.ta4j.core.indicators.forecast.EwmaReturnForecastStateIndicator;
import org.ta4j.core.indicators.forecast.state.ReturnForecastState;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.LogReturnIndicator;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.helpers.TRIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.indicators.macd.MACDVIndicator;
import org.ta4j.core.indicators.macd.VolatilityNormalizedMACDIndicator;
import org.ta4j.core.indicators.volume.ChaikinOscillatorIndicator;
import org.ta4j.core.indicators.pivotpoints.FibonacciReversalIndicator;
import org.ta4j.core.indicators.pivotpoints.DeMarkReversalIndicator;
import org.ta4j.core.indicators.pivotpoints.DeMarkPivotPointIndicator;
import org.ta4j.core.indicators.pivotpoints.DeMarkReversalIndicator.DeMarkPivotLevel;
import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.indicators.numeric.UnaryOperationIndicator;
import org.ta4j.core.indicators.pivotpoints.PivotLevel;
import org.ta4j.core.indicators.pivotpoints.PivotPointIndicator;
import org.ta4j.core.indicators.pivotpoints.StandardReversalIndicator;
import org.ta4j.core.indicators.pivotpoints.TimeLevel;
import org.ta4j.core.indicators.statistics.CusumIndicator;
import org.ta4j.core.indicators.statistics.EwmaVarianceIndicator;
import org.ta4j.core.indicators.statistics.PearsonCorrelationIndicator;
import org.ta4j.core.indicators.statistics.ZScoreIndicator;
import org.ta4j.core.indicators.volume.KlingerVolumeOscillatorIndicator;
import org.ta4j.core.indicators.volume.OnBalanceVolumeIndicator;
import org.ta4j.core.indicators.zigzag.ZigZagStateIndicator;
import org.ta4j.core.mocks.MockBarBuilder;
import org.ta4j.core.mocks.MockBarBuilderFactory;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;
import org.ta4j.core.rules.OverIndicatorRule;
import org.ta4j.core.rules.UnderIndicatorRule;
import org.junit.jupiter.api.Timeout;

public class CachedIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private BarSeries series;

    public CachedIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @BeforeEach
    public void setUp() {
        series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 3, 4, 5, 4, 3, 3, 4, 3, 2)
                .build();
    }

    @Test
    public void shortWindowWarningIsAdvisoryAndOncePerDistinctCapacity() {
        TraceTestLogger capture = new TraceTestLogger();
        capture.open("%level|%msg%n");
        try {
            CachedIndicator<Num> indicator = new CachedIndicator<>(series) {
                @Override
                protected Num calculate(int index) {
                    return numFactory.numOf(index);
                }

                @Override
                public int getCountOfUnstableBars() {
                    return 7;
                }
            };
            assertNumEquals(12, indicator.getValue(12));
            series.setMaximumBarCount(7);
            assertNumEquals(12, indicator.getValue(12));
            series.setMaximumBarCount(8);
            assertNumEquals(12, indicator.getValue(12));
            assertThat(capture.getLogOutput().lines().filter(line -> line.startsWith("WARN|"))).isEmpty();
            for (int capacity : new int[] { 6, 5, 6 }) {
                series.setMaximumBarCount(capacity);
                assertNumEquals(12, indicator.getValue(12));
                assertNumEquals(12, indicator.getValue(12));
            }
            List<String> warnings = capture.getLogOutput().lines().filter(line -> line.startsWith("WARN|")).toList();
            assertThat(warnings).hasSize(2);
            assertThat(warnings.get(0)).contains("maximumBarCount 6", "unstable bars 7", "not blocked");
            assertThat(warnings.get(1)).contains("maximumBarCount 5", "unstable bars 7", "not blocked");
        } finally {
            capture.close();
        }
    }

    @Test
    public void cacheHitsServeStoredValuesIncludingNullWithoutRecomputing() {
        AtomicInteger plainCalls = new AtomicInteger();
        CachedIndicator<Num> plain = new CachedIndicator<>(series) {
            @Override
            protected Num calculate(int index) {
                plainCalls.incrementAndGet();
                return index % 2 == 0 ? null : numFactory.numOf(index);
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        AtomicInteger recursiveCalls = new AtomicInteger();
        RecursiveCachedIndicator<Num> recursive = new RecursiveCachedIndicator<>(series) {
            @Override
            protected Num calculate(int index) {
                recursiveCalls.incrementAndGet();
                return index == 0 ? null : numFactory.numOf(index);
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        int lastNonEndIndex = series.getEndIndex() - 1;
        for (int i = 0; i <= lastNonEndIndex; i++) {
            plain.getValue(i);
            recursive.getValue(i);
        }
        int plainComputed = plainCalls.get();
        int recursiveComputed = recursiveCalls.get();

        for (int i = 0; i <= lastNonEndIndex; i++) {
            int index = i;
            if (i % 2 == 0) {
                assertNull(plain.getValue(i));
            } else {
                assertNumEquals(i, plain.getValue(i));
            }
            // 在评估中读取的命中值是一个存储值，而不是瞬态值。
            assertEquals(i == 0, CachedIndicator.readNonTransient(recursive::getValue, index) == null);
        }
        assertEquals(plainComputed, plainCalls.get());
        assertEquals(recursiveComputed, recursiveCalls.get());
    }

    @Test
    public void recursiveCacheHitSynchronizesWithSeriesOnce() {
        AtomicInteger snapshots = new AtomicInteger();
        BarSeries countingSeries = new BaseBarSeries("counting", new ArrayList<>(series.getBarData())) {
            @Override
            public synchronized BarSeries.BarSeriesChangeSnapshot getBarSeriesChangeSnapshot(long sinceRevision) {
                snapshots.incrementAndGet();
                return super.getBarSeriesChangeSnapshot(sinceRevision);
            }
        };
        RecursiveCachedIndicator<Num> recursive = new RecursiveCachedIndicator<>(countingSeries) {
            @Override
            protected Num calculate(int index) {
                return index == 0 ? numFactory.zero() : getValue(index - 1).plus(numFactory.one());
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        int hitIndex = countingSeries.getEndIndex() - 1;
        assertNumEquals(hitIndex, recursive.getValue(hitIndex));

        snapshots.set(0);
        assertNumEquals(hitIndex, recursive.getValue(hitIndex));
        assertEquals(1, snapshots.get(), "a recursive cache hit synchronizes with the series once");
    }

    @Test
    public void shortWindowWarningRechecksDynamicUnstableCount() {
        AtomicInteger unstableBars = new AtomicInteger(3);
        TraceTestLogger capture = new TraceTestLogger();
        capture.open("%level|%msg%n");
        try {
            CachedIndicator<Num> indicator = new CachedIndicator<>(series) {
                @Override
                protected Num calculate(int index) {
                    return numFactory.numOf(index);
                }

                @Override
                public int getCountOfUnstableBars() {
                    return unstableBars.get();
                }
            };
            series.setMaximumBarCount(4);
            assertNumEquals(12, indicator.getValue(12));
            assertThat(capture.getLogOutput().lines().filter(line -> line.startsWith("WARN|"))).isEmpty();
            unstableBars.set(5);
            assertNumEquals(12, indicator.getValue(12));
            unstableBars.set(6);
            assertNumEquals(12, indicator.getValue(12));
            List<String> warnings = capture.getLogOutput().lines().filter(line -> line.startsWith("WARN|")).toList();
            assertThat(warnings).singleElement().asString().contains("maximumBarCount 4", "unstable bars 5");
        } finally {
            capture.close();
        }
    }

    @Test
    public void concurrentReadersWarnOnceForEachIndicatorInstance() throws Exception {
        TraceTestLogger capture = new TraceTestLogger();
        capture.open("%level|%msg%n");
        ExecutorService executor = Executors.newFixedThreadPool(4);
        CountDownLatch ready = new CountDownLatch(4);
        CountDownLatch start = new CountDownLatch(1);
        try {
            CachedIndicator<Num> first = new CachedIndicator<>(series) {
                @Override
                protected Num calculate(int index) {
                    return numFactory.numOf(index);
                }

                @Override
                public int getCountOfUnstableBars() {
                    return 7;
                }
            };
            CachedIndicator<Num> second = new CachedIndicator<>(series) {
                @Override
                protected Num calculate(int index) {
                    return numFactory.numOf(index);
                }

                @Override
                public int getCountOfUnstableBars() {
                    return 7;
                }
            };
            series.setMaximumBarCount(4);
            List<Future<Num>> results = new ArrayList<>();
            for (int reader = 0; reader < 4; reader++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(5, TimeUnit.SECONDS));
                    assertNumEquals(12, first.getValue(12));
                    return second.getValue(12);
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            for (Future<Num> result : results) {
                assertNumEquals(12, result.get(5, TimeUnit.SECONDS));
            }
            List<String> warnings = capture.getLogOutput().lines().filter(line -> line.startsWith("WARN|")).toList();
            assertThat(warnings).hasSize(2)
                    .allSatisfy(warning -> assertThat(warning).contains("maximumBarCount 4", "unstable bars 7",
                            "not blocked"));
            assertThat(warnings.get(0)).isNotEqualTo(warnings.get(1));
        } finally {
            start.countDown();
            executor.shutdownNow();
            try {
                assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
            } finally {
                capture.close();
            }
        }
    }

    @Test
    public void ifCacheWorks() {
        var sma = new SMAIndicator(new ClosePriceIndicator(series), 3);
        Num firstTime = sma.getValue(4);
        Num secondTime = sma.getValue(4);
        assertEquals(firstTime, secondTime);
    }

    @Test
    public void compoundRecursiveStateRemainsBoundedAfterLongContinuation() {
        for (int window : new int[] { 1, 2, 64 }) {
            BarSeries moving = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            moving.setMaximumBarCount(window);
            CachedIndicator<Num> indicator = new JMAIndicator(new ClosePriceIndicator(moving), 3, 50, 2);
            CachedIndicator<?> state = (CachedIndicator<?>) indicator.getDependencies().get(0);
            for (int i = 0; i < 1024; i++) {
                moving.barBuilder().closePrice(20 + (i * 7) % 13).add();
                indicator.getValue(i);
                for (CachedIndicator<?> cached : List.of(indicator, state)) {
                    CachedBuffer<?> buffer = cached.getCache();
                    assertTrue(buffer.getCapacity() <= window, "allocation must stay within the retained window");
                    assertTrue(buffer.getHighestResultIndex() - buffer.getFirstCachedIndex() + 1 <= window,
                            "retained state must not grow with stream length");
                }
            }
        }
    }

    @Test
    public void readOnlySeriesViewIsStableAndDelegatesChangeSnapshots() {
        TestIndicator indicator = new TestIndicator(series);
        BarSeries firstView = indicator.getBarSeries();
        long initialRevision = firstView.getBarHistoryRevision();

        assertSame(firstView, indicator.getBarSeries());
        ((BaseBarSeries) series).replaceBar(1, series.getBar(1));

        assertEquals(initialRevision + 1, firstView.getBarHistoryRevision());
        assertEquals(1, firstView.getBarSeriesChangeSnapshot(initialRevision).earliestChangedIndex());
    }

    @Test
    public void nonTerminalReplacementInvalidatesGenericDownstreamTail() {
        BaseBarSeries barSeries = (BaseBarSeries) new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d)
                .build();
        SMAIndicator sma = new SMAIndicator(new ClosePriceIndicator(barSeries), 3);
        assertNumEquals(3, sma.getValue(3));

        Bar replaced = barSeries.getBar(1);
        Bar replacement = barSeries.barBuilder()
                .timePeriod(replaced.getTimePeriod())
                .endTime(replaced.getEndTime())
                .openPrice(20)
                .highPrice(20)
                .lowPrice(20)
                .closePrice(20)
                .volume(replaced.getVolume())
                .build();
        barSeries.replaceBar(1, replacement);

        assertNumEquals(9, sma.getValue(3));
    }

    @Test
    public void multipleSkippedRevisionsInvalidateFromEarliestChangedIndex() {
        BaseBarSeries barSeries = (BaseBarSeries) new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d)
                .build();
        CountingInvalidatableIndicator indicator = new CountingInvalidatableIndicator(barSeries);
        indicator.getValue(0);
        indicator.getValue(1);
        indicator.getValue(2);
        indicator.getValue(3);

        barSeries.replaceBar(3, barSeries.getBar(3));
        barSeries.replaceBar(1, barSeries.getBar(1));

        indicator.getValue(0);
        indicator.getValue(1);
        indicator.getValue(2);
        indicator.getValue(3);
        assertEquals(7, indicator.getCalculationCount());
    }

    @Test
    public void existingIndicatorReconcilesMaximumBarCountChanges() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(0d, 1d, 2d, 3d, 4d, 5d)
                .build();
        TestIndicator indicator = new TestIndicator(barSeries);
        for (int i = 0; i <= barSeries.getEndIndex(); i++) {
            indicator.getValue(i);
        }

        barSeries.setMaximumBarCount(2);
        assertNumEquals(4, indicator.getValue(4));
        assertNumEquals(5, indicator.getValue(5));

        barSeries.setMaximumBarCount(4);
        Bar lastBar = barSeries.getLastBar();
        barSeries.barBuilder()
                .timePeriod(lastBar.getTimePeriod())
                .endTime(lastBar.getEndTime().plus(lastBar.getTimePeriod()))
                .closePrice(6)
                .add();
        assertNumEquals(6, indicator.getValue(6));
    }

    @Test
    public void concurrentSnapshotSynchronizationRetriesAfterLosingObservationRace() throws Exception {
        BarSeries source = new MockBarSeriesBuilder().withData(0d, 1d, 2d, 3d, 4d, 5d, 6d, 7d, 8d, 9d).build();
        RacingSnapshotSeries barSeries = new RacingSnapshotSeries(source.getBarData());
        TestIndicator indicator = new TestIndicator(barSeries);
        for (int i = 0; i < barSeries.getEndIndex(); i++) {
            indicator.getValue(i);
        }

        barSeries.prepareBlockedSnapshot(8);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Num> olderSnapshotRead = executor.submit(() -> indicator.getValue(barSeries.getEndIndex()));
            assertTrue(barSeries.awaitBlockedSnapshot(), "Older snapshot was not captured");

            barSeries.setSnapshotMaximumBarCount(2);
            Future<Num> newerSnapshotRead = executor.submit(() -> indicator.getValue(barSeries.getEndIndex()));
            assertNumEquals(9, newerSnapshotRead.get(30, TimeUnit.SECONDS));

            barSeries.releaseBlockedSnapshot();
            assertNumEquals(9, olderSnapshotRead.get(30, TimeUnit.SECONDS));
        } finally {
            barSeries.releaseBlockedSnapshot();
            executor.shutdownNow();
        }

        indicator.getValue(6);
        assertEquals(6, indicator.getCache().getFirstCachedIndex());
        assertEquals(7, indicator.getCache().getHighestResultIndex());
    }

    @Test
    public void recursiveIndicatorRewindsBeforeIterativePrefill() {
        double[] data = new double[200];
        Arrays.fill(data, 1d);
        BaseBarSeries barSeries = (BaseBarSeries) new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(data)
                .build();
        SelfReferencingIndicator indicator = new SelfReferencingIndicator(barSeries);
        assertNumEquals(200, indicator.getValue(199));
        assertEquals(200, indicator.getCalculationCount());

        barSeries.replaceBar(50, barSeries.getBar(50));

        assertNumEquals(200, indicator.getValue(199));
        assertEquals(350, indicator.getCalculationCount());
    }

    @Test
    public void mutatedLastBarIsRecomputedAfterItBecomesHistorical() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        assertNumEquals(3, closePrice.getValue(2));

        barSeries.addPrice(30);
        Bar lastBar = barSeries.getLastBar();
        barSeries.barBuilder()
                .timePeriod(lastBar.getTimePeriod())
                .endTime(lastBar.getEndTime().plus(lastBar.getTimePeriod()))
                .closePrice(4)
                .add();

        assertNumEquals(30, closePrice.getValue(2));
    }

    @Test
    public void firstBarValueRefreshesWhenFirstRetainedBarIsReplaced() {
        BaseBarSeries barSeries = (BaseBarSeries) new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d)
                .build();
        barSeries.setMaximumBarCount(3);
        // 已移除的 K 线：0,1 -> 第一个保留的 K 线索引为 2，其收盘价对应索引为 3
        assertEquals(2, barSeries.getRemovedBarsCount());
        FirstBarReadingIndicator indicator = new FirstBarReadingIndicator(barSeries);
        assertNumEquals(3, indicator.getValue(0));

        // 将第一个保留的 K 线（索引 2）替换为新的收盘价 30。
        Bar replaced = barSeries.getBar(2);
        Bar replacement = barSeries.barBuilder()
                .timePeriod(replaced.getTimePeriod())
                .endTime(replaced.getEndTime())
                .openPrice(30)
                .highPrice(30)
                .lowPrice(30)
                .closePrice(30)
                .volume(replaced.getVolume())
                .build();
        barSeries.replaceBar(2, replacement);

        // 被修剪的索引 0 映射到第一个保留的 K 线，其值已发生变化。
        assertNumEquals(30, indicator.getValue(0));
        int countAfterFirstBarRefresh = indicator.getCalculationCount();

        // 负向控制：替换第一个保留索引上方的 K 线时，必须保持缓存中的第一根 K 线值有效（无需重新计算），因此第一根 K 线的缓存不得因无关变化而被清除。
        Bar aboveReplaced = barSeries.getBar(3);
        Bar aboveReplacement = barSeries.barBuilder()
                .timePeriod(aboveReplaced.getTimePeriod())
                .endTime(aboveReplaced.getEndTime())
                .openPrice(40)
                .highPrice(40)
                .lowPrice(40)
                .closePrice(40)
                .volume(aboveReplaced.getVolume())
                .build();
        barSeries.replaceBar(3, aboveReplacement);

        assertNumEquals(30, indicator.getValue(0));
        assertEquals(countAfterFirstBarRefresh, indicator.getCalculationCount());
    }

    @Test // 不应为 null
    public void getValueWithNullBarSeries() {

        ConstantIndicator<Num> constant = new ConstantIndicator<>(
                new BaseBarSeriesBuilder().withNumFactory(numFactory).build(), numFactory.numOf(10));
        assertEquals(numFactory.numOf(10), constant.getValue(0));
        assertEquals(numFactory.numOf(10), constant.getValue(100));
        assertNotNull(constant.getBarSeries());

        SMAIndicator sma = new SMAIndicator(constant, 10);
        assertEquals(numFactory.numOf(10), sma.getValue(0));
        assertEquals(numFactory.numOf(10), sma.getValue(100));
        assertNotNull(sma.getBarSeries());
    }

    @Test
    public void getValueWithCacheLengthIncrease() {
        double[] data = new double[200];
        Arrays.fill(data, 10);
        SMAIndicator sma = new SMAIndicator(
                new ClosePriceIndicator(new MockBarSeriesBuilder().withNumFactory(numFactory).withData(data).build()),
                100);
        assertNumEquals(10, sma.getValue(105));
    }

    @Test
    public void getValueWithOldResultsRemoval() {
        double[] data = new double[20];
        Arrays.fill(data, 1);
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(data).build();
        SMAIndicator sma = new SMAIndicator(new ClosePriceIndicator(barSeries), 10);
        assertNumEquals(1, sma.getValue(5));
        assertNumEquals(1, sma.getValue(10));
        barSeries.setMaximumBarCount(12);
        assertNumEquals(1, sma.getValue(19));
    }

    @Test
    public void strategyExecutionOnCachedIndicatorAndLimitedBarSeries() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(0, 1, 2, 3, 4, 5, 6, 7)
                .build();
        SMAIndicator sma = new SMAIndicator(new ClosePriceIndicator(barSeries), 2);
        // SMA(2)的理论值缓存：0、0.5、1.5、2.5、3.5、4.5、5.5、6.5
        barSeries.setMaximumBarCount(6);
        // SMA(2) 缓存的理论值：null, null, 2, 2.5, 3.5, 4.5, 5.5, 6.5

        Strategy strategy = new BaseStrategy(new OverIndicatorRule(sma, numFactory.numOf(3)),
                new UnderIndicatorRule(sma, numFactory.numOf(3)));
        // 理论 shouldEnter 结果：假，假，假，假，真，真，真理论 shouldExit 结果：假，假，真，真，假，假，假，假

        // 当我们返回第一个为已移除 K 线找到的 K 线/结果时：
        // -> 近似的 ClosePrice 缓存值：2、2、2、3、4、5、6、7
        // -> SMA(2) 缓存的近似值：2、2、2、2.5、3.5、4.5、5.5、6.5

        // 然后的进出操作也会被近似计算：
        // -> shouldEnter 结果：false, false, false, false, true, true, true, true
        // -> shouldExit 结果：true, true, true, true, false, false, false, false

        assertFalse(strategy.shouldEnter(0));
        assertTrue(strategy.shouldExit(0));
        assertFalse(strategy.shouldEnter(1));
        assertTrue(strategy.shouldExit(1));
        assertFalse(strategy.shouldEnter(2));
        assertTrue(strategy.shouldExit(2));
        assertFalse(strategy.shouldEnter(3));
        assertTrue(strategy.shouldExit(3));
        assertTrue(strategy.shouldEnter(4));
        assertFalse(strategy.shouldExit(4));
        assertTrue(strategy.shouldEnter(5));
        assertFalse(strategy.shouldExit(5));
        assertTrue(strategy.shouldEnter(6));
        assertFalse(strategy.shouldExit(6));
        assertTrue(strategy.shouldEnter(7));
        assertFalse(strategy.shouldExit(7));
    }

    @Test
    public void getValueOnResultsCalculatedFromRemovedBarsShouldReturnFirstRemainingResult() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 1, 1, 1, 1).build();
        barSeries.setMaximumBarCount(3);
        assertEquals(2, barSeries.getRemovedBarsCount());

        SMAIndicator sma = new SMAIndicator(new ClosePriceIndicator(barSeries), 2);
        for (int i = 0; i < 5; i++) {
            assertNumEquals(1, sma.getValue(i));
        }
    }

    @Test
    public void prunedIndexCacheInvalidatesWhenRemovedBarsCountChanges() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        CountingIndicator indicator = CountingIndicator.closePrice(barSeries);

        assertNumEquals(1, indicator.getValue(0));
        assertEquals(1, indicator.getCalculationCount());

        // 移除第一根 K 线，从而改变索引 0 的“第一个可用 K 线”。
        barSeries.setMaximumBarCount(2);
        assertEquals(1, barSeries.getRemovedBarsCount());

        assertNumEquals(2, indicator.getValue(0));
        assertEquals(2, indicator.getCalculationCount());

        // 后续的操作应重用为新的 removedBarsCount 所保留的索引缓存。
        assertNumEquals(2, indicator.getValue(0));
        assertEquals(2, indicator.getCalculationCount());
    }

    @Test
    public void recursiveCachedIndicatorOnMovingBarSeriesShouldNotCauseStackOverflow() {
        // 添加至检查问题#120：https://github.com/mdeverdelhan/ta4j/issues/120
        // 另请参见：CachedIndicator#getValue（int 索引）
        series = new MockBarSeriesBuilder().withNumFactory(numFactory).withDefaultData().build();
        series.setMaximumBarCount(5);
        assertEquals(5, series.getBarCount());

        ZLEMAIndicator zlema = new ZLEMAIndicator(new ClosePriceIndicator(series), 1);
        try {
            assertNumEquals(4996, zlema.getValue(8));
        } catch (Throwable t) {
            fail(t.getMessage());
        }
    }

    @Test
    public void recursiveIndicatorKeepsCachedValuesWhenSeriesHeadAdvances() {
        // 递归指标的值依赖于所有历史数据，因此头部上升缓存的底层数据不得清除已声明的不稳定区间：
        // 重新计算仅针对那个与保留窗口相关的频段，这将把缓存区划分为与窗口相关的值和原始系列值。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d, 6d, 7d)
                .build();
        ZLEMAIndicator zlema = new ZLEMAIndicator(new ClosePriceIndicator(barSeries), 2);
        Num beforeAdvance = zlema.getValue(2);

        barSeries.setMaximumBarCount(5);
        assertEquals(2, barSeries.getBeginIndex());

        assertNumEquals(beforeAdvance, zlema.getValue(2));
    }

    @Test
    public void selfRecursiveCachedIndicatorKeepsCachedValuesWhenSeriesHeadAdvances() {
        // 一个 CachedIndicator 子类，其 calculate()方法会读取其前面的值，即使它不扩展
        // RecursiveCachedIndicator，这也是递归的：head-advance
        // 缓存层不得从保留的带中释放该带，并且必须从不同的历史记录中重新设置该带。
        // 此测试使用了一个简单的自递归子类，它保留了默认策略，而不依赖于任何平均化实现。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d, 6d, 7d)
                .build();
        SelfRecursiveKeepingIndicator selfRecursive = new SelfRecursiveKeepingIndicator(barSeries);
        Num beforeAdvance = selfRecursive.getValue(4);

        barSeries.setMaximumBarCount(5);
        assertEquals(2, barSeries.getBeginIndex());

        assertNumEquals(beforeAdvance, selfRecursive.getValue(4));
    }

    @Test
    public void discardingIndicatorDropsWholeCacheWhenSeriesHeadAdvances() {
        // 一个子类，其值可以从保留的窗口中重新计算，可以选择在头部提前时进行全缓存淘汰。在之前
        // 先进索引 4 个缓存 4 个；在先进索引 4 开始之后，相同的读取必须返回保留窗口值 2，而开始索引本身必须解析为基础情况 0。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d, 6d, 7d)
                .build();
        HeadAdvanceDiscardingIndicator indicator = new HeadAdvanceDiscardingIndicator(barSeries);
        assertNumEquals(4, indicator.getValue(4));

        barSeries.setMaximumBarCount(5);
        assertEquals(2, barSeries.getBeginIndex());

        assertNumEquals(2, indicator.getValue(4));
        assertNumEquals(0, indicator.getValue(2));
    }

    @Test
    public void cachedDependentFollowsRebaseliningSourceWhenSeriesHeadAdvances() {
        // 随机重设其整个缓存的窗口起点前移基准线；如果依赖缓存预先推进的源值，则仍会提供陈旧的结果，因此必须使源的全部尾部无效。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(0d, 50d, 50d, 50d, 50d)
                .build();
        StochasticIndicator source = new StochasticIndicator(new ClosePriceIndicator(barSeries), 3);
        EMAIndicator dependent = new EMAIndicator(source, 1);
        assertNumEquals(100, dependent.getValue(4));

        barSeries.setMaximumBarCount(3);
        assertEquals(2, barSeries.getBeginIndex());

        // 保留的[50, 50, 50]窗口范围为 0：重新基准化的源返回值为 0，依赖项必须随之变化，而不是继续使用其过期的缓存值 100。
        assertNumEquals(0, dependent.getValue(3));
        assertNumEquals(0, dependent.getValue(4));
    }

    @Test
    public void cachedDependentFollowsRebaseliningSourceBehindOperationWrapperWhenSeriesHeadAdvances() {
        // 一个被封装在非缓存的 BinaryOperationIndicator 中的随机指标
        // 从直接源路径进行重新定位；传播必须通过非缓存的包装层穿过依赖图，否则 EMA 在窗口起点前移之后仍会继续提供过期的预推进结果。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(0d, 50d, 50d, 50d, 50d)
                .build();
        StochasticIndicator source = new StochasticIndicator(new ClosePriceIndicator(barSeries), 3);
        BinaryOperationIndicator product = BinaryOperationIndicator.product(source, 1);
        EMAIndicator dependent = new EMAIndicator(product, 1);
        assertNumEquals(100, dependent.getValue(4));

        barSeries.setMaximumBarCount(3);
        assertEquals(2, barSeries.getBeginIndex());

        // 保留的[50, 50, 50]窗口范围为零：重新基准化的随机游走收益率为 0，因此包裹后的乘积收益率也为 0，依赖项必须随之变化，而不是保持其旧的缓存值
        // 100。
        assertNumEquals(0, dependent.getValue(3));
        assertNumEquals(0, dependent.getValue(4));
    }

    @Test
    public void multiSourceIndicatorRegistersEveryInputForRebaselinePropagation() {
        // AverageIndicator 消耗了所有提供的输入，但仅记录了
        // 第一个；第二次输入的重基准化可以在窗口起点前移后继续使用已缓存的过时平均值。必须注册每个源，使缓存的值与新的计算结果相匹配。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(0d, 50d, 50d, 50d, 50d)
                .build();
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        StochasticIndicator stochastic = new StochasticIndicator(closePrice, 3);
        AverageIndicator average = new AverageIndicator(closePrice, stochastic);
        // 在无界序列上，（50 + 100）/ 2 = 75。
        assertNumEquals(75, average.getValue(4));

        barSeries.setMaximumBarCount(3);
        assertEquals(2, barSeries.getBeginIndex());

        // 保留的[50, 50, 50]窗口范围为零：重新基准化后
        // 随机收益率为 0，平均值必须达到 (50 + 0) / 2 = 25
        // 而不是继续使用旧的缓存数据 75。
        assertNumEquals(25, average.getValue(3));
        assertNumEquals(25, average.getValue(4));
    }

    @Test
    public void transitiveCachedDependentsFollowRebaseliningSourceWhenSeriesHeadAdvances() {
        // 传播必须经过一系列缓存的依赖对象，而不仅仅是一次级低于重新基线化源头的层次。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(0d, 50d, 50d, 50d, 50d)
                .build();
        StochasticIndicator source = new StochasticIndicator(new ClosePriceIndicator(barSeries), 3);
        EMAIndicator inner = new EMAIndicator(source, 1);
        EMAIndicator outer = new EMAIndicator(inner, 1);
        assertNumEquals(100, outer.getValue(4));

        barSeries.setMaximumBarCount(3);
        assertEquals(2, barSeries.getBeginIndex());

        assertNumEquals(0, outer.getValue(3));
        assertNumEquals(0, outer.getValue(4));
    }

    @Test
    public void nonRecursiveCachedDependentFollowsRebaseliningSourceWhenSeriesHeadAdvances() {
        // 传播不应仅限于递归依赖项：一个非递归依赖项，其自身的不稳定区间未能覆盖重新基准化的源区间，否则该依赖项仍会保留过时条目，且这些条目会处于或高于其默认的缓存下限。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(0d, 50d, 50d, 50d, 50d)
                .build();
        StochasticIndicator source = new StochasticIndicator(new ClosePriceIndicator(barSeries), 3);
        PassingIndicator dependent = new PassingIndicator(source);
        assertNumEquals(100, dependent.getValue(4));

        barSeries.setMaximumBarCount(3);
        assertEquals(2, barSeries.getBeginIndex());

        assertNumEquals(0, dependent.getValue(3));
        assertNumEquals(0, dependent.getValue(4));
    }

    @Test
    public void traversesDeepDependencyGraphsIterativelyWhenSeriesHeadAdvances() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(0d, 50d, 50d, 50d, 50d)
                .build();
        Indicator<Num> source = new StochasticIndicator(new ClosePriceIndicator(barSeries), 3);
        for (int index = 0; index < 32_768; index++) {
            source = new DependencyWrapper(barSeries, source);
        }
        PassingIndicator dependent = new PassingIndicator(source);

        assertNumEquals(100, dependent.getValue(3));

        barSeries.setMaximumBarCount(3);

        assertNumEquals(0, dependent.getValue(3));
    }

    /**
     * 非递归缓存穿透，没有自己的不稳定区间，用于验证源代码的完全无效性是否会传播到依赖项，因为默认缓存下限会导致过时条目保持有效。
     */
    private static final class PassingIndicator extends CachedIndicator<Num> {

        private static final long serialVersionUID = 1L;

        private final Indicator<Num> source;

        PassingIndicator(Indicator<Num> source) {
            super(source);
            this.source = source;
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        @Override
        protected Num calculate(int index) {
            return source.getValue(index);
        }
    }

    /**
     * 具有迭代安全序列和值访问器的身份包装器。
     */
    private static final class DependencyWrapper implements Indicator<Num> {

        private final BarSeries barSeries;
        private final Indicator<Num> source;

        private DependencyWrapper(BarSeries barSeries, Indicator<Num> source) {
            this.barSeries = barSeries;
            this.source = source;
        }

        @Override
        public Num getValue(int index) {
            Indicator<Num> currentSource = source;
            while (currentSource instanceof DependencyWrapper wrapper) {
                currentSource = wrapper.source;
            }
            return currentSource.getValue(index);
        }

        @Override
        public List<Indicator<?>> getDependencies() {
            return List.of(source);
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        @Override
        public BarSeries getBarSeries() {
            return barSeries;
        }
    }

    @Test
    public void unannotatedRecursiveSubclassKeepsCachedValuesWhenSeriesHeadAdvances() {
        // RecursiveCachedIndicator
        // 默认选择头向前推进的豁免条款：一种从其前一个值计算每个值的子类，即使没有自己的钩子覆盖，也能保持预推进的值，因为这些值编码了被移除的历史，而重新计算的不稳定区间无法再现这一历史。非均匀闭合则保持……
        // 预推进的累积值（1+2+1+2+3 = 9）与重新播种的累积值不同。
        // 链从第一个保留的收盘价开始重新计算（1+1+2+3 = 7）。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 1d, 2d, 3d, 4d, 5d)
                .build();
        CumulativeRecursiveIndicator cumulative = new CumulativeRecursiveIndicator(new ClosePriceIndicator(barSeries));
        Num beforeAdvance = cumulative.getValue(4);

        barSeries.setMaximumBarCount(5);
        assertEquals(2, barSeries.getBeginIndex());

        assertNumEquals(beforeAdvance, cumulative.getValue(4));
    }

    @Test
    public void windowedRecursiveIndicatorRecomputesStaleBandWhenSeriesHeadAdvances() {
        // VolumeIndicator
        // 仅用于计算滚动累积值；其数值取决于一个固定的后延窗口，因此在窗口起点前移之后，过期的数据必须被丢弃，并重新根据保留的窗口进行计算，就像其他窗口型指标一样。这里使用的递归豁免机制用于缓存前端推进后的数值。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 7; i++) {
            barSeries.barBuilder().closePrice(i + 1).volume(i + 4).add();
        }
        VolumeIndicator volume = new VolumeIndicator(barSeries, 3);
        assertNumEquals(15, volume.getValue(2)); // 模拟成交量：4 + 5 + 6
        assertNumEquals(18, volume.getValue(3)); // 模拟成交量：5 + 6 + 7

        barSeries.setMaximumBarCount(5);
        assertEquals(2, barSeries.getBeginIndex());

        // 新的值仅涵盖保留的窗口：仅第 2 根 K 线，然后是第 2 条和第 3 根 K 线——不包括第 0 条到第 2 条以及第 0 条到第 3
        // 条之间的过时预算总和。
        assertNumEquals(6, volume.getValue(2));
        assertNumEquals(13, volume.getValue(3)); // 模拟成交量 6 + 7
    }

    @Test
    public void windowedRecursiveCorrelationRecomputesAgainstRetainedWindowWhenSeriesHeadAdvances() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 7; i++) {
            barSeries.barBuilder().closePrice(i + 1).volume(i + 4).add();
        }
        PearsonCorrelationIndicator correlation = new PearsonCorrelationIndicator(new ClosePriceIndicator(barSeries),
                new VolumeIndicator(barSeries, 1), 3);
        // 收盘价（1、2、3）与成交量（4、5、6）完全相关。
        assertNumEquals(1, correlation.getValue(2));

        barSeries.setMaximumBarCount(5);
        assertEquals(2, barSeries.getBeginIndex());

        // 单个保留的观测结果无法定义相关性：陈旧的前推进系数必须能在窗口起点前移过程中保持不变。
        assertTrue(correlation.getValue(2).isNaN());
    }

    @Test
    public void leaveLastBarUncached() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withDefaultData().build();
        var smaIndicator = new SMAIndicator(new ClosePriceIndicator(barSeries), 5);
        assertNumEquals(4998.0, smaIndicator.getValue(barSeries.getEndIndex()));
        barSeries.getLastBar().addTrade(numOf(10), numOf(5));

        // (4996 + 4997 + 4998 + 4999 + 5) / 5
        assertNumEquals(3999, smaIndicator.getValue(barSeries.getEndIndex()));

    }

    @Test
    public void concurrentAccessCachesSingleComputationPerIndex() throws InterruptedException {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5, 6).build();
        CountingIndicator indicator = new CountingIndicator(barSeries);

        int threads = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);

        for (int i = 0; i < threads; i++) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    indicator.getValue(4);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        ready.await();
        start.countDown();
        assertTrue(done.await(5, TimeUnit.SECONDS), "Concurrent tasks did not finish in time");
        executor.shutdownNow();

        assertEquals(1, indicator.getCalculationCount(),
                "Only one calculation should be performed for the requested index despite concurrent access.");
    }

    @Test
    public void lastBarCacheIsThreadSafeAcrossThreads() throws InterruptedException {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5, 6).build();
        CountingIndicator indicator = new CountingIndicator(barSeries);
        int endIndex = barSeries.getEndIndex();

        int threads = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);

        for (int i = 0; i < threads; i++) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    indicator.getValue(endIndex);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        ready.await();
        start.countDown();
        assertTrue(done.await(5, TimeUnit.SECONDS), "Concurrent tasks did not finish in time");
        executor.shutdownNow();

        assertEquals(1, indicator.getCalculationCount(),
                "Only one calculation should be performed for the last bar despite concurrent access.");

        // 将最后一根 K 线值变为无效，以确保进行重新计算
        barSeries.getLastBar().addTrade(numOf(1), numOf(7));
        indicator.getValue(endIndex);
        assertEquals(2, indicator.getCalculationCount(), "Mutation should trigger recomputation of last-bar cache.");
    }

    @Test
    public void lastBarComputationDoesNotDeadlockWhenCacheWriteLockHeldAndAnotherLastBarComputationIsInFlight()
            throws Exception {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        int endIndex = barSeries.getEndIndex();

        WriteLockedLastBarIndicator indicator = new WriteLockedLastBarIndicator(barSeries, endIndex);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Num> writeLockedFuture = executor.submit(() -> indicator.getValue(endIndex - 1));
            assertTrue(indicator.writeLockedCalculationStarted.await(30, TimeUnit.SECONDS),
                    "Write-locked calculation did not start in time");

            Future<Num> lastBarFuture = executor.submit(() -> indicator.getValue(endIndex));
            assertTrue(indicator.lastBarCalculationStarted.await(30, TimeUnit.SECONDS),
                    "Last-bar calculation did not start in time");

            assertNumEquals(endIndex - 1, writeLockedFuture.get(30, TimeUnit.SECONDS));
            assertNumEquals(endIndex, lastBarFuture.get(30, TimeUnit.SECONDS));
            assertTrue(indicator.writeLockedDuringLastBarRead.get(),
                    "Expected last-bar read to occur while holding cache write lock");
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(30, TimeUnit.SECONDS);
        }
    }

    @Test
    public void lastBarCacheInvalidatesWhenLastBarIsReplacedDuringRead() throws Exception {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();

        CountDownLatch tradesReadStarted = new CountDownLatch(1);
        CountDownLatch allowTradesRead = new CountDownLatch(1);
        BlockingTradesBar blockingBar = new BlockingTradesBar(barSeries.barBuilder()
                .closePrice(1)
                .openPrice(1)
                .highPrice(1)
                .lowPrice(1)
                .volume(0)
                .amount(0)
                .trades(0)
                .build(), tradesReadStarted, allowTradesRead);
        barSeries.addBar(blockingBar);

        CountingIndicator indicator = CountingIndicator.closePrice(barSeries);
        int endIndex = barSeries.getEndIndex();

        assertNumEquals(1, indicator.getValue(endIndex));
        assertEquals(1, indicator.getCalculationCount());

        blockingBar.enableBlocking();

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<Num> future = executor.submit(() -> indicator.getValue(endIndex));
            assertTrue(tradesReadStarted.await(30, TimeUnit.SECONDS), "Expected last-bar cache read to start in time");

            barSeries.addBar(barSeries.barBuilder()
                    .closePrice(2)
                    .openPrice(2)
                    .highPrice(2)
                    .lowPrice(2)
                    .volume(0)
                    .amount(0)
                    .trades(0)
                    .build(), true);

            allowTradesRead.countDown();

            assertNumEquals(2, future.get(30, TimeUnit.SECONDS));
            assertEquals(2, indicator.getCalculationCount());
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(30, TimeUnit.SECONDS);
        }
    }

    @Test
    public void highestResultIndexNotAdvancedWhenCalculationFails() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        int failIndex = 1; // 避免出现最后一根 K 线的路径，即使用非最后一个索引
        FailingIndicator indicator = new FailingIndicator(barSeries, failIndex);

        assertEquals(-1, indicator.getHighestResultIndex());
        assertEquals(-1, indicator.getCacheHighestResultIndex());

        try {
            indicator.getValue(failIndex);
            fail("Expected calculation to throw on first attempt");
        } catch (RuntimeException expected) {
            // 预期路径
        }

        // 如果计算失败，highestResultIndex 不应上涨
        assertEquals(-1, indicator.getHighestResultIndex());
        assertEquals(-1, indicator.getCacheHighestResultIndex());
        assertEquals(1, indicator.getCalculationCount());

        // 下一次调用应能够成功计算并推进两个追踪器。
        assertNumEquals(failIndex, indicator.getValue(failIndex));
        assertEquals(failIndex, indicator.getHighestResultIndex());
        assertEquals(failIndex, indicator.getCacheHighestResultIndex());
        assertEquals(2, indicator.getCalculationCount());
    }

    @Test
    public void lastBarCacheDoesNotGetStuckWhenCalculationFails() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        int endIndex = barSeries.getEndIndex();
        FailingIndicator indicator = new FailingIndicator(barSeries, endIndex);

        assertEquals(-1, indicator.getHighestResultIndex());

        try {
            indicator.getValue(endIndex);
            fail("Expected calculation to throw on first attempt");
        } catch (RuntimeException expected) {
            // 预期路径
        }

        assertEquals(-1, indicator.getHighestResultIndex());
        assertEquals(1, indicator.getCalculationCount());

        assertNumEquals(endIndex, indicator.getValue(endIndex));
        assertEquals(endIndex, indicator.getHighestResultIndex());
        assertEquals(2, indicator.getCalculationCount());

        indicator.getValue(endIndex);
        assertEquals(2, indicator.getCalculationCount());
    }

    @Test
    public void invalidateFromCancelsInFlightLastBarComputation() throws Exception {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d, 4d).build();
        int endIndex = barSeries.getEndIndex();

        BlockingLastBarIndicator indicator = new BlockingLastBarIndicator(barSeries, endIndex);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<Num> future = executor.submit(() -> indicator.getValue(endIndex));

            assertTrue(indicator.lastBarCalculationStarted.await(30, TimeUnit.SECONDS),
                    "Last-bar calculation did not start in time");

            indicator.invalidateFrom(endIndex);
            indicator.allowLastBarCalculation.countDown();

            future.get(30, TimeUnit.SECONDS);
            assertEquals(1, indicator.getCalculationCount());

            // 在无效后，飞行中的计算不应重新填充最后的 K 线缓存。
            assertEquals(-1, indicator.getHighestResultIndex());

            // 下一轮读取需要重新计算后再进行缓存。
            indicator.getValue(endIndex);
            assertEquals(2, indicator.getCalculationCount());
            assertEquals(endIndex, indicator.getHighestResultIndex());
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(30, TimeUnit.SECONDS);
        }
    }

    @Test
    public void highestResultIndexUpdatedWhenLastBarAccessedFirst() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        TestIndicator indicator = new TestIndicator(barSeries);

        int endIndex = barSeries.getEndIndex();
        assertEquals(-1, indicator.getHighestResultIndex());

        // 先访问最后一根 K 线 - 应更新 highestResultIndex
        Num value = indicator.getValue(endIndex);
        assertNumEquals(endIndex, value);
        assertEquals(endIndex, indicator.getHighestResultIndex(),
                "highestResultIndex should be updated when last bar is accessed first");
    }

    @Test
    public void highestResultIndexNotDecreasedWhenEarlierIndexAccessedAfterLastBar() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d)
                .build();
        TestIndicator indicator = new TestIndicator(barSeries);

        int endIndex = barSeries.getEndIndex();

        // 先访问最后一根 K 线 - 将 highestResultIndex 设置为 endIndex
        indicator.getValue(endIndex);
        assertEquals(endIndex, indicator.getHighestResultIndex(), "highestResultIndex should be set to endIndex");

        // 访问更早的索引 - 不应减少 highestResultIndex。缓存的 highestResultIndex 可能较小，但我们应该使用最大值。
        int earlierIndex = 1;
        indicator.getValue(earlierIndex);

        // highestResultIndex 应保持在 endIndex（或更高），不应降低。
        assertTrue(indicator.getHighestResultIndex() >= endIndex,
                "highestResultIndex should not decrease when accessing earlier index after last bar");
    }

    @Test
    public void highestResultIndexNotDecreasedWhenInvalidateFromDoesNotAffectLastBarCache() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d)
                .build();
        TestIndicator indicator = new TestIndicator(barSeries);

        int endIndex = barSeries.getEndIndex();

        // 以最近的数据条开始访问 - 通过 last-bar 缓存设置 highestResultIndex
        indicator.getValue(endIndex);
        assertEquals(endIndex, indicator.getHighestResultIndex());

        // 从不影响缓存的 last-bar 索引的索引中使索引失效。
        indicator.invalidateFrom(endIndex + 1);

        assertEquals(endIndex, indicator.getHighestResultIndex(),
                "highestResultIndex should remain at least at the last-bar cached index when last-bar cache remains valid");
    }

    @Test
    public void invalidateFromDoesNotClearLastBarCacheWhenNotAffected() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d)
                .build();
        CountingIndicator indicator = new CountingIndicator(barSeries);

        int endIndex = barSeries.getEndIndex();

        // 缓存最近一根 K 线
        indicator.getValue(endIndex);
        assertEquals(1, indicator.getCalculationCount());

        // 超出 endIndex 无效；最后一根 K 线的缓存应保持有效
        indicator.invalidateFrom(endIndex + 1);

        // 无需重新计算
        indicator.getValue(endIndex);
        assertEquals(1, indicator.getCalculationCount());
    }

    @Test
    public void invalidateFromClearsLastBarCacheWhenAffected() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d)
                .build();
        CountingIndicator indicator = new CountingIndicator(barSeries);

        int endIndex = barSeries.getEndIndex();

        // 缓存最近一根 K 线
        indicator.getValue(endIndex);
        assertEquals(1, indicator.getCalculationCount());

        // 从 endIndex 无效；必须清除最后一根 K 线的缓存
        indicator.invalidateFrom(endIndex);

        // 上一个栏目的下一个读数需要重新计算
        indicator.getValue(endIndex);
        assertEquals(2, indicator.getCalculationCount());
    }

    @Test
    public void invalidateCacheClearsAllValues() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        final var indicator = new CountingInvalidatableIndicator(series);

        assertThat(indicator.getValue(0)).isEqualByComparingTo(numFactory.numOf(1));
        assertThat(indicator.getCalculationCount()).isEqualTo(1);

        // 缓存的结果可以重复用于相同的索引。
        assertThat(indicator.getValue(0)).isEqualByComparingTo(numFactory.numOf(1));
        assertThat(indicator.getCalculationCount()).isEqualTo(1);

        indicator.invalidateCache();

        assertThat(indicator.getValue(0)).isEqualByComparingTo(numFactory.numOf(2));
        assertThat(indicator.getCalculationCount()).isEqualTo(2);
    }

    @Test
    public void invalidateCachedDependencyGraphVisitsSharedAndCyclicNodesOnceWithoutEvaluation() {
        final BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3).build();
        final GraphResetIndicator owner = new GraphResetIndicator(series);
        final GraphResetIndicator shared = new GraphResetIndicator(series);
        final GraphResetIndicator left = new GraphResetIndicator(series);
        final GraphResetIndicator right = new GraphResetIndicator(series);
        owner.dependencies = List.of(left, right);
        left.dependencies = List.of(new DependencyWrapper(series, shared));
        right.dependencies = List.of(shared);
        shared.dependencies = List.of(owner);
        final List<GraphResetIndicator> graph = List.of(owner, left, right, shared);
        for (GraphResetIndicator node : graph) {
            node.getValue(0);
            node.getValue(series.getEndIndex());
        }

        owner.invalidateCacheIncludingDependencies();

        for (GraphResetIndicator node : graph) {
            assertThat(node.invalidations).isEqualTo(1);
            assertThat(node.calculations).isEqualTo(2);
            node.getValue(0);
            node.getValue(series.getEndIndex());
            assertThat(node.calculations).isEqualTo(4);
        }
    }

    @Test
    public void invalidateFromClearsTailOnly() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d, 4d).build();
        final var indicator = new CountingInvalidatableIndicator(series);

        indicator.getValue(0);
        indicator.getValue(1);
        indicator.getValue(2);
        assertThat(indicator.getCalculationCount()).isEqualTo(3);

        indicator.invalidateFrom(1);

        // 索引 0 保持缓存状态
        assertThat(indicator.getValue(0)).isEqualByComparingTo(numFactory.numOf(1));
        assertThat(indicator.getCalculationCount()).isEqualTo(3);

        // 指数 1 和 2 正在重新计算。
        assertThat(indicator.getValue(1)).isEqualByComparingTo(numFactory.numOf(4));
        assertThat(indicator.getValue(2)).isEqualByComparingTo(numFactory.numOf(5));
        assertThat(indicator.getCalculationCount()).isEqualTo(5);
    }

    @Test
    public void invalidateFromNegativeClearsAll() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d).build();
        final var indicator = new CountingInvalidatableIndicator(series);

        indicator.getValue(0);
        assertThat(indicator.getCalculationCount()).isEqualTo(1);

        indicator.invalidateFrom(-1);

        // 应完全清除缓存。
        assertThat(indicator.getValue(0)).isEqualByComparingTo(numFactory.numOf(2));
        assertThat(indicator.getCalculationCount()).isEqualTo(2);
    }

    @Test
    public void invalidateFromBeyondHighestIsNoOp() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d).build();
        final var indicator = new CountingInvalidatableIndicator(series);

        indicator.getValue(0);
        indicator.getValue(1);
        assertThat(indicator.getCalculationCount()).isEqualTo(2);

        indicator.invalidateFrom(5);

        // 缓存的值保持不变。
        assertThat(indicator.getValue(0)).isEqualByComparingTo(numFactory.numOf(1));
        assertThat(indicator.getCalculationCount()).isEqualTo(2);
    }

    @Test
    public void invalidateFromAtFirstCachedClearsAll() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        final var indicator = new CountingInvalidatableIndicator(series);

        indicator.getValue(0);
        indicator.getValue(1);
        assertThat(indicator.getCalculationCount()).isEqualTo(2);

        indicator.invalidateFrom(0);

        // 所有缓存的值都应该被删除。
        assertThat(indicator.getValue(0)).isEqualByComparingTo(numFactory.numOf(3));
        assertThat(indicator.getCalculationCount()).isEqualTo(3);
    }

    @Test
    public void invalidateFromOnEmptyCacheIsSafe() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        final var indicator = new CountingInvalidatableIndicator(series);

        indicator.invalidateFrom(1);

        assertThat(indicator.getValue(0)).isEqualByComparingTo(numFactory.numOf(1));
        assertThat(indicator.getCalculationCount()).isEqualTo(1);
    }

    @Test
    public void evictionWithSmallMaximumBarCountAndWrapAround() {
        // 使用较小的 maximumBarCount (3)和超过 10 根 K 线，测试O(1)驱逐算法
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
                .build();
        barSeries.setMaximumBarCount(3);

        CountingIndicator indicator = new CountingIndicator(barSeries);

        int startIndex = barSeries.getBeginIndex();
        int endIndex = barSeries.getEndIndex();
        for (int i = startIndex; i <= endIndex; i++) {
            Num value = indicator.getValue(i);
            assertNumEquals(i, value);
        }

        // 每个缓存的索引应仅计算一次
        assertEquals(endIndex - startIndex + 1, indicator.getCalculationCount());

        // 重置计数器以验证缓存命中
        indicator.resetCalculationCount();

        // 访问剩余的缓存值（10、11、12） - 应该是缓存命中情况
        for (int i = startIndex; i <= endIndex; i++) {
            assertNumEquals(i, indicator.getValue(i));
        }

        // 缓存的值不应再进行新的计算
        assertEquals(0, indicator.getCalculationCount());
    }

    @Test
    public void lastBarCacheReusesValueWhenUnchanged() {
        // 创建一个具有可更改最后一根 K 线的序列
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        CountingIndicator indicator = new CountingIndicator(barSeries);

        int endIndex = barSeries.getEndIndex();

        // 对最后一根 K 线的首次访问需要重新计算
        Num firstValue = indicator.getValue(endIndex);
        assertNumEquals(endIndex, firstValue);
        assertEquals(1, indicator.getCalculationCount());

        // 多次访问时无需改变 K 线，应重新使用缓存值
        Num secondValue = indicator.getValue(endIndex);
        assertNumEquals(endIndex, secondValue);
        assertEquals(1, indicator.getCalculationCount()); // 无新计算
    }

    @Test
    public void lastBarCacheInvalidatesOnMutation() {
        // 创建一个具有可更改最后一根 K 线的序列
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();

        // 使用一个能够返回收盘价指标的算法来检测突变
        ClosePriceIndicator closePrice = new ClosePriceIndicator(barSeries);
        SMAIndicator sma = new SMAIndicator(closePrice, 2);

        int endIndex = barSeries.getEndIndex();

        // 首次访问：SMA(2, 3) = 2.5
        Num firstValue = sma.getValue(endIndex);
        assertNumEquals(2.5, firstValue);

        // 变异最后一根 K 线
        barSeries.getLastBar().addTrade(numOf(1), numOf(10)); // 收盘价变化达到 10

        // 第二次访问应能够检测变化，并重新计算。
        // (2, 10) 的 SMA = 6.0
        Num secondValue = sma.getValue(endIndex);
        assertNumEquals(6.0, secondValue);
    }

    @Test
    public void lastBarCacheInvalidatesOnReplace() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        CountingIndicator indicator = CountingIndicator.closePrice(barSeries);
        int endIndex = barSeries.getEndIndex();

        assertNumEquals(3, indicator.getValue(endIndex));
        assertEquals(1, indicator.getCalculationCount());

        assertNumEquals(3, indicator.getValue(endIndex));
        assertEquals(1, indicator.getCalculationCount());

        barSeries.addBar(barSeries.barBuilder()
                .closePrice(10)
                .openPrice(10)
                .highPrice(10)
                .lowPrice(10)
                .volume(0)
                .amount(0)
                .trades(0)
                .build(), true);

        assertNumEquals(10, indicator.getValue(endIndex));
        assertEquals(2, indicator.getCalculationCount());
    }

    @Test
    public void recursiveCalculateDoesNotDeadlock() throws Exception {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d)
                .build();
        SelfReferencingIndicator indicator = new SelfReferencingIndicator(barSeries);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<Num> future = executor.submit(() -> indicator.getValue(4));
            Num result = future.get(2, TimeUnit.SECONDS);
            assertNumEquals(5, result);
            assertEquals(5, indicator.getCalculationCount());
        } catch (TimeoutException e) {
            fail("getValue should not deadlock for recursive indicators");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    public void highestResultIndexNotAdvancedWhenLastBarAccessedRecursivelyWhileHoldingWriteLock() throws Exception {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        int endIndex = barSeries.getEndIndex();

        // 一个指标，用于读取第 endIndex 根根（最后一个根根）的数据，该数据来自 calculate(endIndex-1)
        // 的计算结果，同时需要持有缓存写锁。
        RecursiveLastBarAccessIndicator indicator = new RecursiveLastBarAccessIndicator(barSeries, endIndex);

        // 访问非最后一根 K 线以触发递归的最后一根 K 线访问
        Num value = indicator.getValue(endIndex - 1);
        assertNumEquals(endIndex - 1, value);

        // 递归的最后一笔访问不应推进到 highestResultIndex，因为当写锁已经持有时，snapshotInvalidationCount 的值为-1。
        // 只有外部计算（endIndex - 1）才能推进它。
        assertEquals(endIndex - 1, indicator.getHighestResultIndex(),
                "highestResultIndex should only reflect the outer calculation, not the recursive last-bar access");

        // 正常情况下，访问最后一根 K 线应能够更新 highestResultIndex。
        indicator.getValue(endIndex);
        assertEquals(endIndex, indicator.getHighestResultIndex(),
                "highestResultIndex should be updated after normal last-bar access");
    }

    @Test
    public void lastBarWaitTimeoutDoesNotCauseIndefiniteBlock() throws Exception {
        // 测试是否存在因最后一根 K 线计算而无限期阻塞其他线程的情况。超时后，其他线程应能够独立进行计算。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        int endIndex = barSeries.getEndIndex();
        long lastBarWaitTimeoutMs = 50;

        // 创建一个在第一个和最后一根 K 线计算中永久阻塞的指标
        CountDownLatch firstComputationStarted = new CountDownLatch(1);
        CountDownLatch blockForever = new CountDownLatch(1); // 从未计数

        NeverFinishingIndicator indicator = new NeverFinishingIndicator(barSeries, endIndex, firstComputationStarted,
                blockForever, lastBarWaitTimeoutMs);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            // 首先启动那个会一直阻塞的线程
            executor.submit(() -> {
                try {
                    indicator.getValue(endIndex);
                } catch (Exception e) {
                    // 预计最终会被中断
                }
            });

            // 等待第一次计算开始
            assertTrue(firstComputationStarted.await(30, TimeUnit.SECONDS), "First computation should start");

            // 启动第二个线程，该线程在等待时应超时，并独立进行计算
            Future<Num> secondFuture = executor.submit(() -> indicator.getValue(endIndex));

            // 第二个线程应在合理的时间内完成（超时时间加上计算时间），即使第一个线程永远处于阻塞状态。
            try {
                Num result = secondFuture.get(1, TimeUnit.SECONDS);
                // 要么得到计算值，要么在等待过程中超时——这两种情况都是可以接受的。关键在于不要永远阻塞。
                assertNotNull(result, "Second thread should get a result after timeout");
            } catch (TimeoutException e) {
                fail("Second thread should not block forever waiting for first computation");
            }

        } finally {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    public void stressTestConcurrentLastBarAccess() throws InterruptedException {
        // 压力测试：多个线程同时访问最后一根 K 线。
        // 中等并发水平足以引发竞争条件。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d)
                .build();
        CountingIndicator indicator = new CountingIndicator(barSeries);
        int endIndex = barSeries.getEndIndex();

        int threads = 8;
        int iterationsPerThread = 100;
        AtomicInteger successCount = new AtomicInteger(0);

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);

        for (int t = 0; t < threads; t++) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    for (int i = 0; i < iterationsPerThread; i++) {
                        Num value = indicator.getValue(endIndex);
                        if (value != null) {
                            successCount.incrementAndGet();
                        }
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        ready.await();
        start.countDown();
        assertTrue(done.await(60, TimeUnit.SECONDS), "Stress test did not complete in time");
        executor.shutdownNow();

        // 所有读取都应成功
        assertEquals(threads * iterationsPerThread, successCount.get(), "All reads should succeed");

        // 最后一根 K 线应该只计算一次（后续的计算将使用缓存）
        assertEquals(1, indicator.getCalculationCount(), "Last bar should be computed exactly once");
    }

    @Test
    public void stressTestConcurrentLastBarWithMutations() throws InterruptedException {
        // 压力测试：具有周期性突变的同时读取。
        // 适当的迭代次数可以捕获竞争条件，而不会导致过长的运行时间。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d)
                .build();
        CountingIndicator indicator = CountingIndicator.closePrice(barSeries);
        int endIndex = barSeries.getEndIndex();

        int readers = 8;
        int iterations = 50;
        int minimumReads = 100;
        AtomicInteger totalReads = new AtomicInteger(0);
        AtomicBoolean mutationsDone = new AtomicBoolean(false);
        CountDownLatch readsObserved = new CountDownLatch(minimumReads);

        ExecutorService executor = Executors.newFixedThreadPool(readers + 1);
        CountDownLatch ready = new CountDownLatch(readers + 1);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(readers + 1);

        // 读者线程
        for (int r = 0; r < readers; r++) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    while (!mutationsDone.get()) {
                        indicator.getValue(endIndex);
                        int readCount = totalReads.incrementAndGet();
                        if (readCount <= minimumReads) {
                            readsObserved.countDown();
                        }
                        Thread.yield();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        // 修改器线程
        executor.submit(() -> {
            ready.countDown();
            try {
                start.await();
                for (int i = 0; i < iterations; i++) {
                    barSeries.getLastBar().addTrade(numOf(1), numOf(i + 10));
                    Thread.sleep(1);
                }
                readsObserved.await(5, TimeUnit.SECONDS);
                mutationsDone.set(true);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        });

        ready.await();
        start.countDown();
        assertTrue(done.await(60, TimeUnit.SECONDS), "Stress test with mutations did not complete in time");
        executor.shutdownNow();

        // 应执行多次读取操作
        assertTrue(totalReads.get() >= minimumReads, "Should have performed many concurrent reads");

        // 每次突变都应触发重新计算
        assertTrue(indicator.getCalculationCount() > 1, "Should have recomputed after mutations");
    }

    private final static class SelfRecursiveKeepingIndicator extends CachedIndicator<Num> {

        private final ClosePriceIndicator close;

        private SelfRecursiveKeepingIndicator(BarSeries series) {
            super(series);
            this.close = new ClosePriceIndicator(series);
        }

        @Override
        protected Num calculate(int index) {
            if (index == 0) {
                return close.getValue(0);
            }
            return getValue(index - 1).plus(close.getValue(index));
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    private final static class HeadAdvanceDiscardingIndicator extends CachedIndicator<Num> {

        private final int unstableBars;

        private HeadAdvanceDiscardingIndicator(BarSeries series) {
            this(series, 0);
        }

        private HeadAdvanceDiscardingIndicator(BarSeries series, int unstableBars) {
            super(series);
            this.unstableBars = unstableBars;
        }

        @Override
        protected Num calculate(int index) {
            // 数值仅取决于保留的窗口：在起始索引处为 0，然后每步增加一个。
            int beginIndex = getBarSeries().getBeginIndex();
            if (index <= beginIndex) {
                return getBarSeries().numFactory().zero();
            }
            return getValue(index - 1).plus(getBarSeries().numFactory().one());
        }

        @Override
        public int getCountOfUnstableBars() {
            return unstableBars;
        }

        @Override
        protected boolean requiresFullCacheInvalidationAfterHeadAdvance() {
            return true;
        }
    }

    private final static class FailingIndicator extends CachedIndicator<Num> {

        private final AtomicInteger calculations = new AtomicInteger();
        private final AtomicBoolean failFirst = new AtomicBoolean(true);
        private final int failIndex;

        private FailingIndicator(BarSeries series, int failIndex) {
            super(series);
            this.failIndex = failIndex;
        }

        @Override
        protected Num calculate(int index) {
            calculations.incrementAndGet();
            if (index == failIndex && failFirst.compareAndSet(true, false)) {
                throw new RuntimeException("boom");
            }
            return getBarSeries().numFactory().numOf(index);
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        private int getCalculationCount() {
            return calculations.get();
        }

        private int getHighestResultIndex() {
            return highestResultIndex;
        }

        private int getCacheHighestResultIndex() {
            return getCache().getHighestResultIndex();
        }
    }

    private final static class BlockingLastBarIndicator extends CachedIndicator<Num> {

        private final AtomicInteger calculations = new AtomicInteger();
        private final CountDownLatch lastBarCalculationStarted = new CountDownLatch(1);
        private final CountDownLatch allowLastBarCalculation = new CountDownLatch(1);
        private final int endIndex;

        private BlockingLastBarIndicator(BarSeries series, int endIndex) {
            super(series);
            this.endIndex = endIndex;
        }

        @Override
        protected Num calculate(int index) {
            int count = calculations.incrementAndGet();
            if (index == endIndex) {
                lastBarCalculationStarted.countDown();
                try {
                    assertTrue(allowLastBarCalculation.await(30, TimeUnit.SECONDS),
                            "Last-bar calculation was not allowed to proceed in time");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return getBarSeries().numFactory().numOf(count);
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        private int getCalculationCount() {
            return calculations.get();
        }

        private int getHighestResultIndex() {
            return highestResultIndex;
        }
    }

    private final static class WriteLockedLastBarIndicator extends CachedIndicator<Num> {

        private final AtomicBoolean writeLockedDuringLastBarRead = new AtomicBoolean();
        private final CountDownLatch lastBarCalculationStarted = new CountDownLatch(1);
        private final CountDownLatch writeLockedCalculationStarted = new CountDownLatch(1);
        private final int endIndex;

        private WriteLockedLastBarIndicator(BarSeries series, int endIndex) {
            super(series);
            this.endIndex = endIndex;
        }

        @Override
        protected Num calculate(int index) {
            if (index == endIndex) {
                lastBarCalculationStarted.countDown();
                try {
                    assertTrue(writeLockedCalculationStarted.await(30, TimeUnit.SECONDS),
                            "Write-locked calculation did not start in time");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return getValue(0).plus(getBarSeries().numFactory().numOf(index));
            }

            if (index == endIndex - 1) {
                writeLockedCalculationStarted.countDown();
                try {
                    assertTrue(lastBarCalculationStarted.await(30, TimeUnit.SECONDS),
                            "Last-bar calculation did not start in time");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                writeLockedDuringLastBarRead.set(getCache().isWriteLockedByCurrentThread());
                assertNotNull(getValue(endIndex));
                return getBarSeries().numFactory().numOf(index);
            }

            return getBarSeries().numFactory().numOf(index);
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    private static final class GraphResetIndicator extends CachedIndicator<Num> {
        private List<Indicator<?>> dependencies = List.of();
        private int invalidations;
        private int calculations;

        private GraphResetIndicator(BarSeries series) {
            super(series);
        }

        @Override
        protected Num calculate(int index) {
            calculations++;
            return getBarSeries().numFactory().numOf(calculations);
        }

        @Override
        protected void invalidateCache() {
            invalidations++;
            super.invalidateCache();
        }

        @Override
        public List<Indicator<?>> getDependencies() {
            return dependencies;
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    private final static class CountingInvalidatableIndicator extends CachedIndicator<Num> {

        private int calculationCount = 0;

        private CountingInvalidatableIndicator(BarSeries series) {
            super(series);
        }

        @Override
        protected Num calculate(int index) {
            calculationCount++;
            return getBarSeries().numFactory().numOf(calculationCount);
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        int getCalculationCount() {
            return calculationCount;
        }
    }

    private final static class SelfReferencingIndicator extends CachedIndicator<Num> {

        private final AtomicInteger calculationCount = new AtomicInteger();

        private SelfReferencingIndicator(BarSeries series) {
            super(series);
        }

        @Override
        protected Num calculate(int index) {
            calculationCount.incrementAndGet();
            if (index == 0) {
                return getBarSeries().numFactory().one();
            }
            return getValue(index - 1).plus(getBarSeries().numFactory().one());
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        int getCalculationCount() {
            return calculationCount.get();
        }
    }

    private static final class CumulativeRecursiveIndicator extends RecursiveCachedIndicator<Num> {

        private final Indicator<Num> source;

        private CumulativeRecursiveIndicator(Indicator<Num> source) {
            super(source);
            this.source = source;
        }

        @Override
        protected Num calculate(int index) {
            if (index == 0) {
                return source.getValue(0);
            }
            return getValue(index - 1).plus(source.getValue(index));
        }

        @Override
        public int getCountOfUnstableBars() {
            return 3;
        }
    }

    private final static class TestIndicator extends CachedIndicator<Num> {

        private TestIndicator(BarSeries series) {
            super(series);
        }

        @Override
        protected Num calculate(int index) {
            return getBarSeries().numFactory().numOf(index);
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        int getHighestResultIndex() {
            return highestResultIndex;
        }
    }

    private static final class RacingSnapshotSeries extends BaseBarSeries {

        private final AtomicBoolean blockNextSnapshot = new AtomicBoolean();
        private final CountDownLatch snapshotBlocked = new CountDownLatch(1);
        private final CountDownLatch releaseSnapshot = new CountDownLatch(1);
        private volatile int snapshotMaximumBarCount = Integer.MAX_VALUE;
        private volatile int blockTriggerMaximumBarCount = -1;

        private RacingSnapshotSeries(List<Bar> bars) {
            super("racing-snapshot", bars);
        }

        private void prepareBlockedSnapshot(int maximumBarCount) {
            snapshotMaximumBarCount = maximumBarCount;
            blockTriggerMaximumBarCount = maximumBarCount;
            blockNextSnapshot.set(true);
        }

        private boolean awaitBlockedSnapshot() throws InterruptedException {
            return snapshotBlocked.await(30, TimeUnit.SECONDS);
        }

        private void releaseBlockedSnapshot() {
            releaseSnapshot.countDown();
        }

        private void setSnapshotMaximumBarCount(int maximumBarCount) {
            snapshotMaximumBarCount = maximumBarCount;
        }

        @Override
        public BarSeriesChangeSnapshot getBarSeriesChangeSnapshot(long sinceRevision) {
            BarSeriesChangeSnapshot snapshot = super.getBarSeriesChangeSnapshot(sinceRevision);
            int maximumBarCount = snapshotMaximumBarCount;
            if (maximumBarCount == blockTriggerMaximumBarCount && blockNextSnapshot.compareAndSet(true, false)) {
                snapshotBlocked.countDown();
                try {
                    assertTrue(releaseSnapshot.await(30, TimeUnit.SECONDS),
                            "Timed out waiting to release older snapshot");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    fail("Interrupted while waiting to release older snapshot");
                }
            }
            return new BarSeriesChangeSnapshot(snapshot.revision(), snapshot.earliestChangedIndex(),
                    snapshot.removedThroughIndex(), maximumBarCount, snapshot.endIndex());
        }
    }

    private static final class FirstBarReadingIndicator extends CachedIndicator<Num> {

        private final AtomicInteger calculationCount = new AtomicInteger();

        private FirstBarReadingIndicator(BarSeries series) {
            super(series);
        }

        @Override
        protected Num calculate(int index) {
            calculationCount.incrementAndGet();
            return getBarSeries().getBar(index).getClosePrice();
        }

        int getCalculationCount() {
            return calculationCount.get();
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    private final static class RecursiveLastBarAccessIndicator extends CachedIndicator<Num> {

        private final int endIndex;

        private RecursiveLastBarAccessIndicator(BarSeries series, int endIndex) {
            super(series);
            this.endIndex = endIndex;
        }

        @Override
        protected Num calculate(int index) {
            if (index == endIndex - 1) {
                // 在持有缓存写锁的情况下（endIndex - 1），访问最后一根 K 线。
                // 这会触发代码路径，其中 isWriteLockedByCurrentThread()返回了结果
                // true，导致 snapshotInvalidationCount = -1。
                getValue(endIndex);
            }
            return getBarSeries().numFactory().numOf(index);
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        int getHighestResultIndex() {
            return highestResultIndex;
        }
    }

    /**
     * 一种不发布自身突变数据的 K 线，一旦被记录，其收盘价会在其数量被再次读取后立即发生变化。
     */
    private static final class CloseChangingBar extends BaseBar {

        private static final long serialVersionUID = 1L;
        private volatile Num close;
        private volatile Num closeOnNextAmountRead;

        private CloseChangingBar(Bar source) {
            super(source.getTimePeriod(), source.getBeginTime(), source.getEndTime(), source.getOpenPrice(),
                    source.getHighPrice(), source.getLowPrice(), source.getClosePrice(), source.getVolume(),
                    source.getAmount(), source.getTrades());
            close = source.getClosePrice();
        }

        private void changeCloseOnNextAmountRead(Num newClose) {
            closeOnNextAmountRead = newClose;
        }

        @Override
        public Num getClosePrice() {
            return close;
        }

        @Override
        public Num getAmount() {
            Num amount = super.getAmount();
            Num newClose = closeOnNextAmountRead;
            if (newClose != null) {
                closeOnNextAmountRead = null;
                close = newClose;
            }
            return amount;
        }
    }

    private final static class BlockingTradesBar implements Bar {

        private final AtomicBoolean blockingEnabled = new AtomicBoolean();
        private final AtomicBoolean blocked = new AtomicBoolean();
        private final Bar delegate;
        private final CountDownLatch tradesReadStarted;
        private final CountDownLatch allowTradesRead;

        private BlockingTradesBar(Bar delegate, CountDownLatch tradesReadStarted, CountDownLatch allowTradesRead) {
            this.delegate = delegate;
            this.tradesReadStarted = tradesReadStarted;
            this.allowTradesRead = allowTradesRead;
        }

        private void enableBlocking() {
            blockingEnabled.set(true);
        }

        @Override
        public Duration getTimePeriod() {
            return delegate.getTimePeriod();
        }

        @Override
        public Instant getBeginTime() {
            return delegate.getBeginTime();
        }

        @Override
        public Instant getEndTime() {
            return delegate.getEndTime();
        }

        @Override
        public Num getOpenPrice() {
            return delegate.getOpenPrice();
        }

        @Override
        public Num getHighPrice() {
            return delegate.getHighPrice();
        }

        @Override
        public Num getLowPrice() {
            return delegate.getLowPrice();
        }

        @Override
        public Num getClosePrice() {
            return delegate.getClosePrice();
        }

        @Override
        public Num getVolume() {
            return delegate.getVolume();
        }

        @Override
        public Num getAmount() {
            return delegate.getAmount();
        }

        @Override
        public long getTrades() {
            if (blockingEnabled.get() && blocked.compareAndSet(false, true)) {
                tradesReadStarted.countDown();
                try {
                    assertTrue(allowTradesRead.await(30, TimeUnit.SECONDS),
                            "Timed out waiting to allow getTrades to proceed");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return delegate.getTrades();
        }

        @Override
        public void addTrade(Num tradeVolume, Num tradePrice) {
            delegate.addTrade(tradeVolume, tradePrice);
        }

        @Override
        public void addPrice(Num price) {
            delegate.addPrice(price);
        }
    }

    private static final class NeverFinishingIndicator extends CachedIndicator<Num> {

        private final CountDownLatch computationStarted;
        private final CountDownLatch blockLatch;
        private final int targetIndex;
        private final AtomicBoolean firstCall = new AtomicBoolean(true);

        private NeverFinishingIndicator(BarSeries series, int targetIndex, CountDownLatch computationStarted,
                CountDownLatch blockLatch, long lastBarWaitTimeoutMs) {
            super(series, lastBarWaitTimeoutMs);
            this.targetIndex = targetIndex;
            this.computationStarted = computationStarted;
            this.blockLatch = blockLatch;
        }

        @Override
        protected Num calculate(int index) {
            if (index == targetIndex && firstCall.compareAndSet(true, false)) {
                computationStarted.countDown();
                try {
                    // 持续锁定（或直至被中断）
                    blockLatch.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return getBarSeries().numFactory().numOf(index);
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    private static final class CountingDependencyIndicator extends AbstractIndicator<Num> {

        private final List<Indicator<?>> dependencies;
        private int dependenciesInvocations;

        private CountingDependencyIndicator(BarSeries series, List<Indicator<?>> dependencies) {
            super(series);
            this.dependencies = dependencies;
        }

        @Override
        public Num getValue(int index) {
            return NaN.NaN;
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        @Override
        public List<Indicator<?>> getDependencies() {
            dependenciesInvocations++;
            return dependencies;
        }

        private int getDependenciesInvocations() {
            return dependenciesInvocations;
        }

        private void resetDependenciesInvocations() {
            dependenciesInvocations = 0;
        }
    }

    @Test
    @Timeout(value = 5000, unit = TimeUnit.MILLISECONDS)
    public void sharedDependencySubgraphReconciliationStaysBounded() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(0d, 50d, 50d, 50d, 50d)
                .build();
        // 非缓存包装器的钻石结构：每个节点都会作为下一个节点的两个输入，因此协调图中有 2^30
        // 条路径，所有这些路径都会到达同一个非重新基准化的收盘价。在窗口起点前移后协调依赖项时，必须每个节点只被访问一次，而不是每条路径都访问一次。
        Indicator<Num> level = BinaryOperationIndicator.difference(new ClosePriceIndicator(barSeries),
                new ClosePriceIndicator(barSeries));
        for (int i = 1; i < 30; i++) {
            level = BinaryOperationIndicator.difference(level, level);
        }
        // 依赖项将钻石注册为其来源，但从不对其进行评估，因此，匹配过程只是读取操作的一个成本。
        CachedIndicator<Num> dependent = new CachedIndicator<Num>(level) {
            @Override
            protected Num calculate(int index) {
                return NaN.NaN;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        assertTrue(dependent.getValue(3).isNaN());

        barSeries.setMaximumBarCount(3);
        assertEquals(2, barSeries.getBeginIndex());

        // 核对必须访问每个包装器一次，而不是每条路径一次。
        assertTrue(dependent.getValue(3).isNaN());
    }

    @Test
    public void reconciliationSharesOneVisitedSetAcrossAllSources() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        CountingDependencyIndicator shared = new CountingDependencyIndicator(barSeries, List.of());
        CountingDependencyIndicator firstSource = new CountingDependencyIndicator(barSeries, List.of(shared));
        CountingDependencyIndicator secondSource = new CountingDependencyIndicator(barSeries, List.of(shared));
        CachedIndicator<Num> dependent = new CachedIndicator<Num>(firstSource, secondSource) {
            @Override
            protected Num calculate(int index) {
                return NaN.NaN;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        // 构建过程中的依赖关系观察也会遍历图；只有协调路径会共享一个已访问的集合。
        shared.resetDependenciesInvocations();
        assertEquals(0, dependent.minimumCacheableIndexAfterHeadAdvance(0));
        // 共享节点在双源端分别进行一次性检查，而不是每个源端各进行一次。
        assertEquals(1, shared.getDependenciesInvocations());
    }

    @Test
    public void cachedDependencyPathsShareOneVisitedSet() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        CountingDependencyIndicator shared = new CountingDependencyIndicator(barSeries, List.of());
        SMAIndicator sharedCached = new SMAIndicator(shared, 1);
        SMAIndicator firstSource = new SMAIndicator(sharedCached, 1);
        SMAIndicator secondSource = new SMAIndicator(sharedCached, 1);
        CachedIndicator<Num> dependent = new CachedIndicator<Num>(firstSource, secondSource) {
            @Override
            protected Num calculate(int index) {
                return NaN.NaN;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        shared.resetDependenciesInvocations();

        assertEquals(0, dependent.minimumCacheableIndexAfterHeadAdvance(0));
        assertEquals(1, shared.getDependenciesInvocations());
    }

    @Test
    public void propagatesExplicitFullInvalidationWhenDefaultFloorSaturates() {
        HeadAdvanceDiscardingIndicator source = new HeadAdvanceDiscardingIndicator(series, Integer.MAX_VALUE);
        CachedIndicator<Num> dependent = new CachedIndicator<Num>(source) {
            @Override
            protected Num calculate(int index) {
                return NaN.NaN;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };

        assertEquals(Integer.MAX_VALUE, dependent.minimumCacheableIndexAfterHeadAdvance(Integer.MAX_VALUE - 1));
    }

    @Test
    public void multipleSourceConstructorRejectsDifferentSeries() {
        BarSeries otherSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d).build();
        ClosePriceIndicator source = new ClosePriceIndicator(series);
        ClosePriceIndicator otherSource = new ClosePriceIndicator(otherSeries);

        assertThrows(IllegalArgumentException.class, () -> new CachedIndicator<Num>(source, otherSource) {
            @Override
            protected Num calculate(int index) {
                return NaN.NaN;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        });
    }

    @Test
    public void trueRangeIndicatorRegistersEveryInputForRebaselinePropagation() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        barSeries.barBuilder().openPrice(0).closePrice(0).highPrice(60).lowPrice(-1).add();
        for (int i = 0; i < 4; i++) {
            barSeries.barBuilder().openPrice(50).closePrice(50).highPrice(60).lowPrice(49).add();
        }
        HighPriceIndicator high = new HighPriceIndicator(barSeries);
        StochasticIndicator low = new StochasticIndicator(new ClosePriceIndicator(barSeries), 3);
        ClosePriceIndicator close = new ClosePriceIndicator(barSeries);
        TRIndicator trueRange = new TRIndicator(high, low, close);

        // 预热缓存：在整个平尾阶段，随机指标的最低点始终保持在 100。
        assertNumEquals(50, trueRange.getValue(4));

        barSeries.setMaximumBarCount(3);
        assertEquals(2, barSeries.getBeginIndex());

        // 扁平化保留的尾部将随机性重置为零。缓存中的真实波幅必须在末端生效，而不是使用过期的上游带宽值。
        assertNumEquals(60, trueRange.getValue(4));
    }

    @Test
    public void dependentDiscardsWholeCacheWhenSourceRebaselinesBeyondDefaultBand() {
        // 当价格出现上涨趋势时，真实价差会优先移除之前保留的过时记录，并采用高于自身默认不稳定区间的阈值进行筛选。
        // 一个依赖项无法将污染传播限制在一个有限的范围内（其读取深度低于每个缓存的索引是未知的），因此它必须丢弃整个缓存，并针对保留的窗口重新构建。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d)
                .build();
        TRIndicator trueRange = new TRIndicator(barSeries);
        CachedIndicator<Num> dependent = new CachedIndicator<Num>(trueRange) {
            @Override
            protected Num calculate(int index) {
                return trueRange.getValue(index);
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };

        assertEquals(Integer.MAX_VALUE, dependent.minimumCacheableIndexAfterHeadAdvance(1));
    }

    @Test
    public void recursiveDependentFollowsSourceThatExplicitlyRequiresFullInvalidation() {
        // 在窗口起点前移之后，枢轴反转会重置每个数值；递归消费者无法继续在其不连续性之后继续其链条。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d)
                .build();
        PivotPointIndicator pivot = new PivotPointIndicator(barSeries, TimeLevel.BARBASED);
        StandardReversalIndicator reversal = new StandardReversalIndicator(pivot, PivotLevel.RESISTANCE_1);
        EMAIndicator dependent = new EMAIndicator(reversal, 2);

        assertEquals(Integer.MAX_VALUE, dependent.minimumCacheableIndexAfterHeadAdvance(1));
    }

    @Test
    public void oneBarRecursiveChainDiscardsConsumedPredecessorWhenSourceResets() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.setMaximumBarCount(1);
        EMAIndicator dependent = new EMAIndicator(new HeadAdvanceDiscardingIndicator(series), 1);
        for (int index = 0; index < 4; index++) {
            series.barBuilder().closePrice(10 + index).add();
            assertTrue(dependent.getValue(index).isNaN(), "a reset must restart the one-bar warm-up");
        }
    }

    @Test
    public void registeredCompositeHelpersPreserveReadEveryBarContinuation() {
        List<Function<BarSeries, Indicator<Num>>> factories = List.of(
                input -> new MACDIndicator(new ClosePriceIndicator(input), 2, 3),
                input -> new PPOIndicator(new ClosePriceIndicator(input), 2, 3),
                input -> new MassIndexIndicator(input, 2, 3), input -> new RWIHighIndicator(input, 3),
                input -> new RWILowIndicator(input, 3), input -> new MACDVIndicator(input, 2, 3, 1),
                input -> new VolatilityNormalizedMACDIndicator(input, 2, 3, 2),
                input -> new ChaikinOscillatorIndicator(input, 2, 3));
        for (Function<BarSeries, Indicator<Num>> factory : factories) {
            BarSeries moving = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            moving.setMaximumBarCount(8);
            BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            Indicator<Num> actual = factory.apply(moving);
            Indicator<Num> expected = factory.apply(unbounded);
            for (int i = 0; i < 24; i++) {
                int close = 20 + i * 7 % 11;
                for (BarSeries input : List.of(moving, unbounded)) {
                    input.barBuilder()
                            .openPrice(close)
                            .highPrice(close + 2 + i % 3)
                            .lowPrice(close - 2)
                            .closePrice(close)
                            .volume(10 + i)
                            .add();
                }
                assertNumEquals(expected.getValue(i), actual.getValue(i));
                if (i >= 12) {
                    assertThat(actual.getValue(i).isNaN()).as(actual.getClass().getSimpleName()).isFalse();
                }
            }
        }
    }

    @Test
    public void registeredCompositeHelpersPropagateExplicitSourceResetsToRecursiveConsumers() {
        List<Function<BarSeries, Indicator<Num>>> sources = List.of(
                input -> new StochasticIndicator(new ClosePriceIndicator(input), 3),
                input -> new StandardReversalIndicator(new PivotPointIndicator(input, TimeLevel.BARBASED),
                        PivotLevel.RESISTANCE_1),
                input -> new FibonacciReversalIndicator(new PivotPointIndicator(input, TimeLevel.BARBASED), 0.382,
                        FibonacciReversalIndicator.FibReversalTyp.RESISTANCE),
                input -> new DeMarkReversalIndicator(new DeMarkPivotPointIndicator(input, TimeLevel.BARBASED),
                        DeMarkPivotLevel.RESISTANCE));
        List<Function<Indicator<Num>, Indicator<Num>>> consumers = List.of(input -> new MACDIndicator(input, 2, 3),
                input -> new PPOIndicator(input, 2, 3), input -> new MACDVIndicator(input, 2, 3, 1),
                input -> new VolatilityNormalizedMACDIndicator(input, 2, 3, 2));
        for (Function<BarSeries, Indicator<Num>> sourceFactory : sources) {
            for (Function<Indicator<Num>, Indicator<Num>> consumerFactory : consumers) {
                BarSeries input = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
                for (int i = 0; i < 24; i++) {
                    int close = 20 + i * 7 % 11;
                    input.barBuilder()
                            .highPrice(close + 2)
                            .lowPrice(close - 2)
                            .openPrice(close - 1)
                            .closePrice(close)
                            .volume(10 + i)
                            .add();
                }
                Indicator<Num> source = sourceFactory.apply(input);
                Indicator<Num> composite = consumerFactory.apply(source);
                EMAIndicator actual = new EMAIndicator(composite, 2);
                for (int i = 0; i < 24; i++) {
                    actual.getValue(i);
                }
                assertThat(actual.getValue(23).isNaN()).as(composite.getClass().getSimpleName()).isFalse();
                input.setMaximumBarCount(12);
                // 长期价格平均线必须重新开始其三根 K 线的预热期，即使在这种情况下仍然会持续出现外部 EMA。独立的 OHLC/成交量分支保留它们各自已消耗的历史数据。
                for (int i = input.getBeginIndex(); i < input.getBeginIndex() + 3; i++) {
                    assertThat(actual.getValue(i).isNaN())
                            .as("%s over %s at %s", composite.getClass().getSimpleName(),
                                    source.getClass().getSimpleName(), i)
                            .isTrue();
                }
                assertThat(actual.getValue(23).isNaN()).as(composite.getClass().getSimpleName()).isFalse();
            }
        }
    }

    @Test
    public void recursiveDependentContinuesWithStatisticalSources() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        barSeries.setMaximumBarCount(6);
        BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        EMAIndicator expected = new EMAIndicator(new EwmaVarianceIndicator(unbounded, 2, 0.5), 2);
        EMAIndicator dependent = new EMAIndicator(new EwmaVarianceIndicator(barSeries, 2, 0.5), 2);
        int finiteAfterHeadAdvance = 0;
        for (int i = 0; i < 12; i++) {
            barSeries.barBuilder().closePrice(10 + (i * 7) % 5).add();
            unbounded.barBuilder().closePrice(10 + (i * 7) % 5).add();
            Num value = dependent.getValue(i);
            assertNumEquals(expected.getValue(i), value);
            if (barSeries.getBeginIndex() > 0 && !value.isNaN()) {
                finiteAfterHeadAdvance++;
            }
        }

        assertTrue(finiteAfterHeadAdvance > 0);
    }

    @Test
    public void recursiveIndicatorIgnoresResetHookOfSourceOnSeriesThatDidNotAdvance() {
        // 一个显式重置的源只有在其自身的系列数据发生变化时才会进行重置。
        // 当只有消费者的系列前进时，其他系列中的源并没有重置，因此消费者可以继续其链条。
        BarSeries seriesB = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 20; i++) {
            seriesB.barBuilder().closePrice(10 + i % 3).add();
        }
        HeadAdvanceDiscardingIndicator sourceOnB = new HeadAdvanceDiscardingIndicator(seriesB);
        BarSeries seriesA = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        seriesA.setMaximumBarCount(5);
        RecursiveCachedIndicator<Num> chainLength = new RecursiveCachedIndicator<>(seriesA, sourceOnB) {
            @Override
            protected Num calculate(int index) {
                sourceOnB.getValue(index);
                Num one = getBarSeries().numFactory().one();
                return index <= getBarSeries().getBeginIndex() ? one : getValue(index - 1).plus(one);
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };

        for (int i = 0; i < 20; i++) {
            seriesA.barBuilder().closePrice(10).add();
            assertNumEquals(i + 1, chainLength.getValue(i));
        }

        // 一旦源头的系列进展到一定阶段，源头就会重置，消费者也是如此：链条在消费者保留的头部重新开始。
        seriesB.setMaximumBarCount(20);
        seriesB.barBuilder().closePrice(10).add();
        int endIndex = seriesA.getEndIndex();
        assertNumEquals(endIndex - seriesA.getBeginIndex() + 1, chainLength.getValue(endIndex));
    }

    @Test
    public void recursiveChainReplaysFullyRetainedGapAfterConsumedTerminal() {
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
        assertNumEquals(expected.getValue(7), actual.getValue(7));
        assertNumEquals(expected.getValue(6), actual.getValue(6));
        moving.barBuilder().closePrice(17).add();
        unbounded.barBuilder().closePrice(17).add();
        assertNumEquals(expected.getValue(8), actual.getValue(8));
    }

    @Test
    public void recursiveChainReseedsWhenGapInputHasBeenRemoved() {
        BarSeries moving = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        moving.setMaximumBarCount(2);
        EMAIndicator actual = new EMAIndicator(new ClosePriceIndicator(moving), 2);
        for (int index = 0; index < 6; index++) {
            moving.barBuilder().closePrice(10 + index * 7 % 11).add();
            actual.getValue(index);
        }
        for (int index = 6; index < 9; index++) {
            moving.barBuilder().closePrice(10 + index * 7 % 11).add();
        }

        EMAIndicator fresh = new EMAIndicator(new ClosePriceIndicator(moving), 2);
        assertTrue(actual.getValue(8).isNaN());
        assertNumEquals(fresh.getValue(8), actual.getValue(8));
        moving.barBuilder().closePrice(17).add();
        assertNumEquals(fresh.getValue(9), actual.getValue(9));
    }

    @Test
    public void removedIndexReadServesRetainedRecurrenceOfRecursiveIndicator() {
        // 一个已移除的索引映射到了第一个可用的 K 线。对于递归指标，该 K 线包含完整的历史数据，而已移除的索引则必须替代通过
        // calculate(0)重新生成的数据。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        barSeries.setMaximumBarCount(20);
        KAMAIndicator kama = new KAMAIndicator(new ClosePriceIndicator(barSeries), 3, 2, 30);
        for (int i = 0; i < 40; i++) {
            barSeries.barBuilder().closePrice(10 + (i % 5) + i * 0.1).add();
            kama.getValue(i);
        }
        int beginIndex = barSeries.getBeginIndex();

        assertNumEquals(kama.getValue(beginIndex), kama.getValue(beginIndex - 1));
        assertNumEquals(kama.getValue(beginIndex), kama.getValue(0));
    }

    @Test
    public void promotedTerminalValueIsDroppedWhenItsBarChangesDuringPromotion() {
        // 之前的终端条在完整性检查后但在其值到达主缓存之前不会发布自己的变化。一旦不再处于终端状态，就不会再有东西为其添加指纹，因此被提升的值必须被移除，而不是继续参与递归链。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 4; i++) {
            barSeries.barBuilder().closePrice(10 + i).add();
        }
        CloseChangingBar terminal = new CloseChangingBar(barSeries.barBuilder().closePrice(20).build());
        barSeries.addBar(terminal);
        EMAIndicator ema = new EMAIndicator(new ClosePriceIndicator(barSeries), 2);
        assertNumEquals(new EMAIndicator(new ClosePriceIndicator(barSeries), 2).getValue(4), ema.getValue(4));

        terminal.changeCloseOnNextAmountRead(numFactory.numOf(40));
        barSeries.barBuilder().closePrice(22).add();
        Num appended = ema.getValue(5);

        EMAIndicator fresh = new EMAIndicator(new ClosePriceIndicator(barSeries), 2);
        assertNumEquals(40, barSeries.getBar(4).getClosePrice());
        assertNumEquals(fresh.getValue(5), appended);
        assertNumEquals(fresh.getValue(4), ema.getValue(4));
    }

    @Test
    public void vidyaReadsFarRetainedTailIterativelyWhenSeriesHeadAdvances() {
        assertFarRetainedTailRecomputesWithoutRecursing(series -> {
            StochasticIndicator stochastic = new StochasticIndicator(new ClosePriceIndicator(series), 14);
            return new VIDYAIndicator(stochastic, 20, 10);
        }, TestUtils::assertNumEquals);
    }

    @Test
    public void wildersMaReadsFarRetainedTailIterativelyWhenSeriesHeadAdvances() {
        assertFarRetainedTailRecomputesWithoutRecursing(series -> {
            StochasticIndicator stochastic = new StochasticIndicator(new ClosePriceIndicator(series), 14);
            return new WildersMAIndicator(stochastic, 14);
        }, TestUtils::assertNumEquals);
    }

    @Test
    public void zigZagStateReadsFarRetainedTailIterativelyWhenSeriesHeadAdvances() {
        assertFarRetainedTailRecomputesWithoutRecursing(series -> {
            Indicator<Num> price = new ClosePriceIndicator(series);
            StochasticIndicator reversalAmount = new StochasticIndicator(price, 14);
            return new ZigZagStateIndicator(price, price, price, reversalAmount);
        }, (fresh, cached) -> {
            assertEquals(fresh.getTrend(), cached.getTrend());
            assertEquals(fresh.getLastHighIndex(), cached.getLastHighIndex());
            assertEquals(fresh.getLastHighPrice(), cached.getLastHighPrice());
            assertEquals(fresh.getLastLowIndex(), cached.getLastLowIndex());
            assertEquals(fresh.getLastLowPrice(), cached.getLastLowPrice());
            assertEquals(fresh.getLastExtremeIndex(), cached.getLastExtremeIndex());
            assertEquals(fresh.getLastExtremePrice(), cached.getLastExtremePrice());
        });
    }

    @Test
    public void klingerRebuildsDailyMeasurementsAfterSeriesHeadAdvance() {
        final int totalBars = 5101;
        final int retainedBars = 3000;
        BarSeries barSeries = flatTailSeries(totalBars, 500);
        StochasticIndicator stochasticLow = new StochasticIndicator(new ClosePriceIndicator(barSeries), 14);
        KlingerVolumeOscillatorIndicator klinger = new KlingerVolumeOscillatorIndicator(
                new HighPriceIndicator(barSeries), stochasticLow, new ClosePriceIndicator(barSeries),
                new VolumeIndicator(barSeries), 2, 3, 1);

        // 加热整个无界序列。平坦的高原通过其零范围递归将随机值固定在 100，因此每个远端尾部的日常测量都会缓存`high - 100`。
        klinger.getValue(barSeries.getEndIndex());

        // 窗口起点前移：高原部分延伸至保留头部以下，因此随机分布的零范围递归在保留头部处终止，并将整个平坦尾部重新归零。在不稳定带之外的每日测量值是根据推进前的随机分布计算得出的，这些测量值不应持续存在。
        barSeries.setMaximumBarCount(retainedBars);
        assertEquals(totalBars - retainedBars, barSeries.getBeginIndex());
        barSeries.barBuilder()
                .openPrice(flatPlateauClose(500))
                .closePrice(flatPlateauClose(500))
                .highPrice(flatPlateauClose(500) + 1d)
                .lowPrice(flatPlateauClose(500) - 1d)
                .volume(1000d + totalBars - 1)
                .add();
        assertEquals(totalBars - retainedBars + 1, barSeries.getBeginIndex());

        StochasticIndicator freshStochastic = new StochasticIndicator(new ClosePriceIndicator(barSeries), 14);
        KlingerVolumeOscillatorIndicator freshKlinger = new KlingerVolumeOscillatorIndicator(
                new HighPriceIndicator(barSeries), freshStochastic, new ClosePriceIndicator(barSeries),
                new VolumeIndicator(barSeries), 2, 3, 1);
        Num freshValue = freshKlinger.getValue(barSeries.getEndIndex());
        assertTrue(Num.isFinite(freshValue));
        assertNumEquals(freshValue, klinger.getValue(barSeries.getEndIndex()));
    }

    @Test
    public void edmaReadsRebasedSourceLiveAfterSeriesHeadAdvance() {
        final int totalBars = 5101;
        final int retainedBars = 3000;
        BarSeries barSeries = flatTailSeries(totalBars, 500);
        StochasticIndicator stochastic = new StochasticIndicator(new ClosePriceIndicator(barSeries), 14);
        EDMAIndicator edma = new EDMAIndicator(stochastic, 9, 2);

        // 为无界序列加热缓存。
        edma.getValue(barSeries.getEndIndex());

        // 窗口起点前移：随机重定位整个平尾至零，因此预推进产生的 EMA 快照在所有地方都是过时的。必须重新构建被移动的缓存，而不是提供已实化的结果。
        barSeries.setMaximumBarCount(retainedBars);
        assertEquals(totalBars - retainedBars, barSeries.getBeginIndex());
        barSeries.barBuilder()
                .openPrice(flatPlateauClose(500))
                .closePrice(flatPlateauClose(500))
                .highPrice(flatPlateauClose(500) + 1d)
                .lowPrice(flatPlateauClose(500) - 1d)
                .add();
        assertEquals(totalBars - retainedBars + 1, barSeries.getBeginIndex());

        StochasticIndicator freshStochastic = new StochasticIndicator(new ClosePriceIndicator(barSeries), 14);
        EDMAIndicator freshEdma = new EDMAIndicator(freshStochastic, 9, 2);
        Num freshValue = freshEdma.getValue(barSeries.getEndIndex());
        assertTrue(Num.isFinite(freshValue));
        assertNumEquals(freshValue, edma.getValue(barSeries.getEndIndex()));
    }

    @Test
    public void vortexReadsRebasedSourceLiveAfterSeriesHeadAdvance() {
        // 九根 K 线：收盘先上升一次，然后保持平稳状态。因此，随机指标中的低点达到 100
        // 后，股价才会上涨，并且整个保留的尾部在重新定位后降至零。股价继续上升，因此新旧波动窗口存在差异：缓存的波动窗口必须跟随重新定位后的源头，而不是跟随之前的上涨表现。
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 9; i++) {
            barSeries.barBuilder()
                    .openPrice(i == 0 ? 0d : 50d)
                    .closePrice(i == 0 ? 0d : 50d)
                    .highPrice(51d + i)
                    .lowPrice(i == 0 ? 0d : 49d)
                    .add();
        }
        StochasticIndicator stochasticLow = new StochasticIndicator(new ClosePriceIndicator(barSeries), 3);
        VortexIndicator vortex = new VortexIndicator(new HighPriceIndicator(barSeries), stochasticLow,
                new ClosePriceIndicator(barSeries), 2);

        // 为无界序列加热缓存。
        vortex.getValue(8);

        barSeries.setMaximumBarCount(5);
        assertEquals(4, barSeries.getBeginIndex());

        StochasticIndicator freshStochastic = new StochasticIndicator(new ClosePriceIndicator(barSeries), 3);
        VortexIndicator freshVortex = new VortexIndicator(new HighPriceIndicator(barSeries), freshStochastic,
                new ClosePriceIndicator(barSeries), 2);
        Num freshValue = freshVortex.getValue(8);
        assertTrue(Num.isFinite(freshValue));
        assertNumEquals(freshValue, vortex.getValue(8));
    }

    @Test
    public void volumeIndicatorRecomputesRetainedWindowAfterSeriesHeadAdvance() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        barSeries.setMaximumBarCount(3);
        for (int i = 0; i < 3; i++) {
            barSeries.barBuilder().openPrice(1d).closePrice(1d).highPrice(2d).lowPrice(0.5d).volume(i + 1).add();
        }
        VolumeIndicator volume = new VolumeIndicator(barSeries, 3);
        assertNumEquals(3, volume.getValue(1));
        assertNumEquals(6, volume.getValue(2));

        // 添加第四根 K 线会使头部超过索引 0。缓存的窗口总和包括被移除的数据量，因此保留的窗口必须根据剩余的 K 线重新计算这些数值。
        barSeries.barBuilder().openPrice(1d).closePrice(1d).highPrice(2d).lowPrice(0.5d).volume(4d).add();
        assertEquals(1, barSeries.getBeginIndex());
        assertNumEquals(2, volume.getValue(1));
        assertNumEquals(5, volume.getValue(2));
    }

    @Test
    public void pearsonCorrelationRecomputesRetainedWindowAfterSeriesHeadAdvance() {
        TraceTestLogger capture = new TraceTestLogger();
        capture.open();
        try {
            BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            barSeries.setMaximumBarCount(3);
            double[] closes = { 100d, 101d, 105d };
            double[] volumes = { 1d, 2d, 3d };
            for (int i = 0; i < 3; i++) {
                barSeries.barBuilder()
                        .openPrice(closes[i])
                        .closePrice(closes[i])
                        .highPrice(closes[i] + 1d)
                        .lowPrice(closes[i] - 1d)
                        .volume(volumes[i])
                        .add();
            }
            PearsonCorrelationIndicator correlation = new PearsonCorrelationIndicator(
                    new ClosePriceIndicator(barSeries), new VolumeIndicator(barSeries, 3), 3);
            // 收盘价在[100, 101, 105]之间，而成交量在[1, 2, 3]之间，这种关系并非线性。
            Num before = correlation.getValue(2);
            assertTrue(before.isLessThan(numFactory.one()));

            // 添加第四根 K 线条会使得头部超过索引 0。索引 2 的窗口缩小到完全线性的对[101, 105]与[2, 3]，因此缓存的预推进相关性必须不再有效。
            barSeries.barBuilder().openPrice(109d).closePrice(109d).highPrice(110d).lowPrice(108d).volume(4d).add();
            assertEquals(1, barSeries.getBeginIndex());
            assertNumEquals(1, correlation.getValue(2));
        } finally {
            capture.close();
        }
    }

    @Test
    public void cachedIndicatorExposesRegisteredSourcesViaDependencyApi() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d)
                .build();
        ClosePriceIndicator close = new ClosePriceIndicator(barSeries);
        assertEquals(List.of(close), new EMAIndicator(close, 3).getDependencies());

        HighPriceIndicator high = new HighPriceIndicator(barSeries);
        LowPriceIndicator low = new LowPriceIndicator(barSeries);
        assertEquals(List.of(high, low, close), new TRIndicator(high, low, close).getDependencies());

        CachedIndicator<Num> seriesOnly = new CachedIndicator<Num>(barSeries) {
            @Override
            protected Num calculate(int index) {
                return barSeries.getBar(index).getClosePrice();
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        assertEquals(List.of(), seriesOnly.getDependencies());
    }

    private BarSeries flatTailSeries(final int totalBars, final int plateauStart) {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < totalBars; i++) {
            final double close = i < plateauStart ? 100d + i * 0.1d : flatPlateauClose(plateauStart);
            barSeries.barBuilder()
                    .openPrice(close)
                    .closePrice(close)
                    .highPrice(close + 1d)
                    .lowPrice(close - 1d)
                    .volume(1000d + i)
                    .add();
        }
        return barSeries;
    }

    private static double flatPlateauClose(final int plateauStart) {
        return 100d + (plateauStart - 1) * 0.1d;
    }

    private <T> void assertFarRetainedTailRecomputesWithoutRecursing(
            java.util.function.Function<BarSeries, Indicator<T>> indicatorFactory,
            java.util.function.BiConsumer<T, T> verifier) {
        final int retainedBars = 20_000;
        final int totalBars = 2 * retainedBars + 1;
        double[] closes = new double[totalBars];
        for (int i = 0; i < totalBars; i++) {
            closes[i] = 100d + i * 0.1d;
        }
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(Arrays.copyOf(closes, totalBars - 1))
                .build();

        Indicator<T> indicator = indicatorFactory.apply(barSeries);
        indicator.getValue(barSeries.getEndIndex()); // 将缓存预热至整个序列

        // 窗口起点前移：保留的窗口仅包含最近的 20K 根 K 线，因此最远的尾部数据必须通过一个源地址重新定位的缓存来重新计算。
        barSeries.setMaximumBarCount(retainedBars);
        assertEquals(retainedBars, barSeries.getBeginIndex());
        barSeries.barBuilder()
                .openPrice(closes[totalBars - 1])
                .closePrice(closes[totalBars - 1])
                .highPrice(closes[totalBars - 1])
                .lowPrice(closes[totalBars - 1])
                .add();
        assertEquals(retainedBars + 1, barSeries.getBeginIndex());

        Indicator<T> freshIndicator = indicatorFactory.apply(barSeries);
        verifier.accept(freshIndicator.getValue(barSeries.getEndIndex()), indicator.getValue(barSeries.getEndIndex()));
    }

    /**
     * 由不同系列支持的依赖项必须通过依赖项观察来协调：seriesB 的头部变化会改变依赖项的值，而 seriesA
     * 则始终不变，因此依赖项的缓存结果必须被丢弃，并从依赖项的新状态重新计算。
     */
    @Test
    public void crossSeriesDependencyHeadAdvanceInvalidatesDependentCache() {
        BarSeries seriesA = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        BaseBarSeries seriesB = (BaseBarSeries) new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10d, 20d, 30d, 40d, 50d)
                .build();
        RemovedBarsAwareDependency dependency = new RemovedBarsAwareDependency(seriesB);
        CrossSeriesDependentIndicator dependent = new CrossSeriesDependentIndicator(seriesA, dependency);

        Num before = dependent.getValue(1);
        assertNumEquals("22", before); // 关闭(1) + 依赖值在 1 处，removedBarsCount 为 0
        assertEquals(1, dependency.calculations());

        seriesB.setMaximumBarCount(4); // 头部上升，removedBarsCount 变为 1
        Num after = dependent.getValue(1);

        assertNumEquals("23", after); // close(1) + 第 1 条中的依赖值，与 removedBarsCount 1 相关
        assertEquals(2, dependency.calculations());
    }

    @Test
    public void sameSeriesDependencyViewKeepsRetainedCacheAfterHeadAdvance() {
        BaseBarSeries barSeries = (BaseBarSeries) new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1d, 2d, 3d, 4d, 5d)
                .build();
        Indicator<Num> close = new ClosePriceIndicator(barSeries);
        AtomicInteger calculations = new AtomicInteger();
        CachedIndicator<Num> dependent = new CachedIndicator<Num>(barSeries, close) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                calculations.incrementAndGet();
                return close.getValue(index);
            }
        };

        assertNumEquals("3", dependent.getValue(2));
        assertEquals(1, calculations.get());

        barSeries.setMaximumBarCount(4);

        assertNumEquals("3", dependent.getValue(2));
        assertEquals(1, calculations.get());
    }

    /**
     * 一个跨序列依赖关系的历史突变使得在突变索引及以上的依赖缓存条目无效，即使两个序列都没有向前推进。
     */
    @Test
    public void crossSeriesDependencyMutationInvalidatesDependentCache() {
        BarSeries seriesA = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        BaseBarSeries seriesB = (BaseBarSeries) new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10d, 20d, 30d, 40d, 50d)
                .build();
        RemovedBarsAwareDependency dependency = new RemovedBarsAwareDependency(seriesB);
        CrossSeriesDependentIndicator dependent = new CrossSeriesDependentIndicator(seriesA, dependency);

        Num before = dependent.getValue(1);
        assertNumEquals("22", before);

        Bar replaced = new MockBarBuilder(seriesB.numFactory()).openPrice(100d)
                .highPrice(100d)
                .lowPrice(100d)
                .closePrice(100d)
                .build();
        seriesB.replaceBar(1, replaced);
        Num after = dependent.getValue(1);

        assertNumEquals("102", after); // 关闭(1) + 依赖值在 1 处，removedBarsCount 为 0
        assertEquals(2, dependency.calculations());
    }

    /**
     * 仅通过由消费者自身系列支持的中间指标所建立的交叉系列依赖关系仍然需要被观察到，而依赖系列头部的前进则适用与自身系列相同的政策。
     * 窗口化距离需要重新评估，而递归的 EMA 则保持其保留的链。
     */
    @Test
    public void nestedCrossSeriesDependencyHeadAdvanceKeepsRecursiveChain() {
        BarSeries seriesA = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d, 4d, 5d).build();
        BaseBarSeries seriesB = (BaseBarSeries) new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10d, 20d, 30d, 40d, 50d, 60d)
                .build();
        DistanceFromMAIndicator distance = new DistanceFromMAIndicator(seriesA,
                new SMAIndicator(new ClosePriceIndicator(seriesB), 2));
        EMAIndicator ema = new EMAIndicator(distance, 2);
        Num distanceBefore2 = distance.getValue(2);
        Num before2 = ema.getValue(2);
        Num before3 = ema.getValue(3);
        seriesB.setMaximumBarCount(4); // 头部上升；EMA 从未直接达到 seriesB

        // EMA 消耗了距离(2)，而 seriesB 仍然保持完整的窗口，因此其链保持完整的历史值（#1666）……
        assertNumEquals(before2, ema.getValue(2));
        assertNumEquals(before3, ema.getValue(3));
        // ……而窗口距离仍然需要重新根据 seriesB 的保留窗口进行评估。
        assertThat(distance.getValue(2)).isNotEqualTo(distanceBefore2);
    }

    @Test
    public void crossSeriesDependencyHeadAdvanceKeepsConsumerIndexSpace() {
        // seriesB 将窗口起点前移到索引 8，而 seriesA 仍然保留所有 K 线。递归 EMA 的缓存位于 seriesA 的索引空间中，因此
        // seriesB 的头部以下的值不得被清除，必须重新播种。
        BarSeries seriesA = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d, 4d, 5d).build();
        BaseBarSeries seriesB = (BaseBarSeries) new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10d, 20d, 30d, 40d, 50d, 60d, 70d, 80d, 90d, 100d, 110d, 120d)
                .build();
        DistanceFromMAIndicator distance = new DistanceFromMAIndicator(seriesA,
                new SMAIndicator(new ClosePriceIndicator(seriesB), 2));
        EMAIndicator ema = new EMAIndicator(distance, 2);
        Num before2 = ema.getValue(2);
        Num before3 = ema.getValue(3);

        seriesB.setMaximumBarCount(4);
        assertEquals(8, seriesB.getBeginIndex());

        assertNumEquals(before2, ema.getValue(2));
        assertNumEquals(before3, ema.getValue(3));
    }

    @Test
    public void advancingConsumerHeadKeepsPredecessorWhenSourceStillRetainsLookback() {
        BarSeries bounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        BarSeries sourceSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        bounded.setMaximumBarCount(1);
        Indicator<Num> source = new TRIndicator(sourceSeries);
        RecursiveCachedIndicator<Num> actual = cumulativeOn(bounded, source);
        RecursiveCachedIndicator<Num> expected = cumulativeOn(unbounded, source);
        for (int index = 0; index < 6; index++) {
            double close = 100 + index * 7 % 19;
            sourceSeries.barBuilder().highPrice(close + 1).lowPrice(close - 1).closePrice(close).add();
            bounded.barBuilder().closePrice(close).add();
            unbounded.barBuilder().closePrice(close).add();
            assertNumEquals(expected.getValue(index), actual.getValue(index));
        }
    }

    private RecursiveCachedIndicator<Num> cumulativeOn(BarSeries series, Indicator<Num> source) {
        return new RecursiveCachedIndicator<Num>(series, source) {
            @Override
            protected Num calculate(int index) {
                if (index == 0) {
                    return source.getValue(0);
                }
                Num previous = getCachedValueOrNull(index - 1);
                return (previous == null ? getValue(index - 1) : previous).plus(source.getValue(index));
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
    }

    @Test
    public void advancingConsumerHeadKeepsPredecessorWhenRawRecursiveSourceSeriesIsUnpruned() {
        BarSeries bounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        BarSeries sourceSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        bounded.setMaximumBarCount(1);
        Indicator<Num> source = new OnBalanceVolumeIndicator(sourceSeries);
        RecursiveCachedIndicator<Num> actual = cumulativeOn(bounded, source);
        RecursiveCachedIndicator<Num> expected = cumulativeOn(unbounded, source);
        for (int index = 0; index < 6; index++) {
            double close = 100 + index * 7 % 19;
            sourceSeries.barBuilder().closePrice(close).volume(10 + index).add();
            bounded.barBuilder().closePrice(close).add();
            unbounded.barBuilder().closePrice(close).add();
            assertNumEquals(expected.getValue(index), actual.getValue(index));
        }
    }

    @Test
    public void transparentWrappersKeepRecursiveWarmupAcrossOneBarHeadAdvances() {
        BarSeries bounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        bounded.setMaximumBarCount(1);
        EMAIndicator boundedInner = new EMAIndicator(new ClosePriceIndicator(bounded), 3);
        EMAIndicator unboundedInner = new EMAIndicator(new ClosePriceIndicator(unbounded), 3);
        EMAIndicator actual = new EMAIndicator(NumericIndicator.of(UnaryOperationIndicator
                .abs(BinaryOperationIndicator.sum(boundedInner, new ClosePriceIndicator(bounded)))), 3);
        EMAIndicator expected = new EMAIndicator(NumericIndicator.of(UnaryOperationIndicator
                .abs(BinaryOperationIndicator.sum(unboundedInner, new ClosePriceIndicator(unbounded)))), 3);
        for (int index = 0; index < 12; index++) {
            double close = index * 7 % 19 - 9;
            bounded.barBuilder().closePrice(close).add();
            unbounded.barBuilder().closePrice(close).add();
            // 当被包裹的消费者读取时，内部递归已经生效。
            assertNumEquals(unboundedInner.getValue(index), boundedInner.getValue(index));
            Num expectedValue = expected.getValue(index);
            Num actualValue = actual.getValue(index);
            if (Num.isFinite(expectedValue)) {
                assertNumEquals(expectedValue, actualValue);
            } else {
                assertTrue(actualValue.isNaN());
            }
        }
        assertFalse(actual.getValue(11).isNaN());
    }

    @Test
    public void undeclaredRawLookbackDoesNotBridgeRemovedPredecessor() {
        BarSeries moving = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        RecursiveCachedIndicator<Num> actual = rawPriceChanges(moving);
        for (int index = 0; index < 4; index++) {
            moving.barBuilder().closePrice(100 + index * 3).add();
            assertNumEquals(index * 3, actual.getValue(index));
        }
        moving.setMaximumBarCount(1);
        assertNumEquals(9, actual.getValue(3));
        moving.barBuilder().closePrice(115).add();
        assertNumEquals(rawPriceChanges(moving).getValue(4), actual.getValue(4));
    }

    private RecursiveCachedIndicator<Num> rawPriceChanges(BarSeries series) {
        return new RecursiveCachedIndicator<Num>(series) {
            @Override
            protected Num calculate(int index) {
                if (index == 0) {
                    return numOf(0);
                }
                Num previous = getCachedValueOrNull(index - 1);
                return (previous == null ? getValue(index - 1) : previous).plus(series.getBar(index).getClosePrice())
                        .minus(series.getBar(index - 1).getClosePrice());
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
    }

    @Test
    public void rawRecursiveTerminalEditKeepsFullHistoryRecurrenceInPrunedWindow() {
        for (boolean observeEdit : List.of(false, true)) {
            BarSeries bounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            bounded.setMaximumBarCount(3);
            RecursiveCachedIndicator<Num> actual = rawPriceChanges(bounded);
            RecursiveCachedIndicator<Num> expected = rawPriceChanges(unbounded);
            for (int index = 0; index < 8; index++) {
                double close = 100 + index * 7 % 19;
                bounded.barBuilder().closePrice(close).add();
                unbounded.barBuilder().closePrice(close).add();
                assertNumEquals(expected.getValue(index), actual.getValue(index));
            }

            bounded.getLastBar().addPrice(numOf(150));
            unbounded.getLastBar().addPrice(numOf(150));
            if (observeEdit) {
                assertNumEquals(expected.getValue(7), actual.getValue(7));
            }
            for (int index = 8; index < 11; index++) {
                double close = 100 + index * 7 % 19;
                bounded.barBuilder().closePrice(close).add();
                unbounded.barBuilder().closePrice(close).add();
                assertNumEquals(expected.getValue(index), actual.getValue(index));
            }
        }
    }

    /**
     * 直接的交叉序列注册本身必须协调这种依赖性： 移动平均线的上升系列重新构建了缓存的距离值，尽管距离指标自身的系列始终保持不变。
     */
    @Test
    public void distanceFromMovingAverageRecomputesWhenMovingAverageSeriesAdvances() {
        BarSeries seriesA = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d, 4d, 5d).build();
        BaseBarSeries seriesB = (BaseBarSeries) new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10d, 20d, 30d, 40d, 50d, 60d)
                .build();
        DistanceFromMAIndicator distance = new DistanceFromMAIndicator(seriesA,
                new SMAIndicator(new ClosePriceIndicator(seriesB), 2));

        Num before = distance.getValue(2);
        seriesB.setMaximumBarCount(4); // 移动平均线系列单独上升
        Num after = distance.getValue(2);

        DistanceFromMAIndicator freshDistance = new DistanceFromMAIndicator(seriesA,
                new SMAIndicator(new ClosePriceIndicator(seriesB), 2));
        assertNumEquals(freshDistance.getValue(2), after);
        assertThat(after).isNotEqualTo(before);
    }

    /**
     * 依赖项的可变最后一根 K 线并不表示结构上的变化。 其变化仍可能导致缓存中的消费值失效，而该消费值在历史数据中是有效的。
     */
    @Test
    public void distanceFromMovingAverageRecomputesWhenMovingAverageLastBarMutates() {
        BarSeries seriesA = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d, 4d, 5d).build();
        BaseBarSeries seriesB = (BaseBarSeries) new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10d, 20d, 30d)
                .build();
        DistanceFromMAIndicator distance = new DistanceFromMAIndicator(seriesA,
                new SMAIndicator(new ClosePriceIndicator(seriesB), 1));

        Num before = distance.getValue(2);
        seriesB.getLastBar().addPrice(numOf(300));
        Num after = distance.getValue(2);

        DistanceFromMAIndicator freshDistance = new DistanceFromMAIndicator(seriesA,
                new SMAIndicator(new ClosePriceIndicator(seriesB), 1));
        assertNumEquals(freshDistance.getValue(2), after);
        assertThat(after).isNotEqualTo(before);
    }

    /**
     * 多输入指标必须将每个输入源注册为逻辑来源； 仅基于共享序列构建的源，如果它在窗口起点前移过程中丢弃了整个缓存，就无法通过组合的指标传播到完整的无效化楼层。
     */
    @Test
    public void zScorePropagatesSourceFullInvalidationAfterHeadAdvance() {
        HeadAdvanceDiscardingIndicator deviation = new HeadAdvanceDiscardingIndicator(series, 3);
        HeadAdvanceDiscardingIndicator standardDeviation = new HeadAdvanceDiscardingIndicator(series, 3);
        ZScoreIndicator zScore = new ZScoreIndicator(deviation, standardDeviation);

        assertEquals(Integer.MAX_VALUE, zScore.minimumCacheableIndexAfterHeadAdvance(1));
    }

    /**
     * 在 K 线内部移动后恢复依赖项的收盘价仍然会导致高度或低度的永久变化。最后一根 K 线的指纹必须涵盖完整的可变的
     * OHLCV/数量状态，因此极值消费者需要重新计算。
     */
    @Test
    public void distanceFromMovingAverageRecomputesWhenCloseRestoredButExtremaChanged() {
        BarSeries seriesA = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d, 4d, 5d).build();
        BaseBarSeries seriesB = (BaseBarSeries) new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10d, 20d, 30d)
                .build();
        Bar last = seriesB.getLastBar();
        seriesB.replaceBar(2,
                seriesB.barBuilder()
                        .timePeriod(last.getTimePeriod())
                        .endTime(last.getEndTime())
                        .openPrice(30)
                        .highPrice(30)
                        .lowPrice(30)
                        .closePrice(30)
                        .volume(last.getVolume())
                        .build());
        DistanceFromMAIndicator distance = new DistanceFromMAIndicator(seriesA,
                new SMAIndicator(new HighPriceIndicator(seriesB), 1));

        Num before = distance.getValue(2);
        Bar lastBar = seriesB.getLastBar();
        Num originalClose = lastBar.getClosePrice();
        lastBar.addPrice(numOf(300));
        lastBar.addPrice(originalClose);
        Num after = distance.getValue(2);

        DistanceFromMAIndicator freshDistance = new DistanceFromMAIndicator(seriesA,
                new SMAIndicator(new HighPriceIndicator(seriesB), 1));
        assertNumEquals(freshDistance.getValue(2), after);
        assertThat(after).isNotEqualTo(before);
    }

    /**
     * 修改依赖关系的终端 K 线，然后在下一个消费者读取之前添加一根 K 线，必须使之前的终端索引失效，而不仅仅是新添加的后缀。
     */
    @Test
    public void distanceFromMovingAverageRecomputesWhenLastBarMutatesBeforeAppend() {
        BarSeries seriesA = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d, 4d, 5d).build();
        BaseBarSeries seriesB = (BaseBarSeries) new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10d, 20d, 30d)
                .build();
        DistanceFromMAIndicator distance = new DistanceFromMAIndicator(seriesA,
                new SMAIndicator(new ClosePriceIndicator(seriesB), 1));

        Num before = distance.getValue(2);
        seriesB.getLastBar().addPrice(numOf(300));
        seriesB.addBar(seriesB.barBuilder().openPrice(40).highPrice(40).lowPrice(40).closePrice(40).build());
        Num after = distance.getValue(2);

        DistanceFromMAIndicator freshDistance = new DistanceFromMAIndicator(seriesA,
                new SMAIndicator(new ClosePriceIndicator(seriesB), 1));
        assertNumEquals(freshDistance.getValue(2), after);
        assertThat(after).isNotEqualTo(before);
    }

    /**
     * 依赖项分组必须以序列标识为键：两个比较相等的不同序列实例必须各自产生自己的观察结果，因此第二个序列中的变化仍然会使依赖缓存失效。
     */
    @Test
    public void equalsCollidingDependencySeriesAreObservedSeparately() {
        BarSeries seriesA = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1d, 2d, 3d).build();
        BaseBarSeries seriesB = TestUtils.equalsCollidingSeries("B", collidingSeriesBars(10d, 20d, 30d), numFactory);
        BaseBarSeries seriesC = TestUtils.equalsCollidingSeries("C", collidingSeriesBars(10d, 20d, 30d), numFactory);
        SumDependenciesIndicator dependent = new SumDependenciesIndicator(seriesA,
                new RawSeriesClosePriceIndicator(seriesB), new RawSeriesClosePriceIndicator(seriesC));

        Num before = dependent.getValue(1);
        assertNumEquals("40", before);

        Bar replaced = new MockBarBuilder(numFactory).openPrice(100d)
                .highPrice(100d)
                .lowPrice(100d)
                .closePrice(100d)
                .build();
        seriesC.replaceBar(1, replaced);
        Num after = dependent.getValue(1);

        assertNumEquals("120", after);
    }

    private List<Bar> collidingSeriesBars(double... closes) {
        List<Bar> bars = new java.util.ArrayList<>();
        for (double close : closes) {
            bars.add(new MockBarBuilder(numFactory).openPrice(close)
                    .highPrice(close)
                    .lowPrice(close)
                    .closePrice(close)
                    .build());
        }
        return bars;
    }

    private static final class RawSeriesClosePriceIndicator implements Indicator<Num> {

        private final BarSeries series;

        private RawSeriesClosePriceIndicator(BarSeries series) {
            this.series = series;
        }

        @Override
        public Num getValue(int index) {
            return series.getBar(index).getClosePrice();
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        @Override
        public BarSeries getBarSeries() {
            return series;
        }
    }

    private static final class SumDependenciesIndicator extends CachedIndicator<Num> {

        private final Indicator<Num> left;
        private final Indicator<Num> right;

        SumDependenciesIndicator(BarSeries series, Indicator<Num> left, Indicator<Num> right) {
            super(series, left, right);
            this.left = left;
            this.right = right;
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        @Override
        protected Num calculate(int index) {
            return left.getValue(index).plus(right.getValue(index));
        }
    }

    private static final class CrossSeriesDependentIndicator extends CachedIndicator<Num> {

        private final Indicator<Num> dependency;

        CrossSeriesDependentIndicator(BarSeries series, Indicator<Num> dependency) {
            super(series, dependency);
            this.dependency = dependency;
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        @Override
        protected Num calculate(int index) {
            return getBarSeries().getBar(index).getClosePrice().plus(dependency.getValue(index));
        }
    }

    private static final class RemovedBarsAwareDependency extends CachedIndicator<Num> {

        private final AtomicInteger calculations = new AtomicInteger();

        RemovedBarsAwareDependency(BarSeries series) {
            super(series);
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        @Override
        protected Num calculate(int index) {
            calculations.incrementAndGet();
            Num close = getBarSeries().getBar(index).getClosePrice();
            return close.plus(getBarSeries().numFactory().numOf(getBarSeries().getRemovedBarsCount()));
        }

        @Override
        protected boolean requiresFullCacheInvalidationAfterHeadAdvance() {
            return true;
        }

        int calculations() {
            return calculations.get();
        }
    }

    /**
     * 维护头先进入的协调合约，适用于已饱和系列，其保留窗口合法地达到 {@link Integer#MAX_VALUE}，其中“丢弃所有缓存条目”的哨兵值与真实
     * K 线索引相冲突。
     */
    @Test
    public void fullDiscardAfterSaturatedHeadAdvanceRecomputesLastBarValue() {
        BaseBarSeries seeded = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(10, 20)
                .build();
        List<Bar> bars = seeded.getBarData();
        // K 线A 占据整数 MAX_VALUE - 1，K 线B 占据整数 MAX_VALUE。每一个
        // 因此，保留窗口中的索引大于等于 MAX_VALUE - 1，即
        // 确切地说，那个“一切皆被丢弃”的警戒标志位于何处。
        BaseBarSeries series = saturatedRetainedWindowSeries(bars, Integer.MAX_VALUE - 1, Integer.MAX_VALUE,
                Integer.MAX_VALUE - 1);
        CountingFullDiscardIndicator indicator = new CountingFullDiscardIndicator(series);

        Num first = indicator.getValue(series.getEndIndex());
        assertNumEquals("20", first);
        assertEquals(1, indicator.calculations());

        // 在驱逐栏A 时，会将头部移动到整数
        // MAX_VALUE，而不会触及栏B，因此栏内容不会发生变化，最后的栏缓存也会保持原样，除非识别到哨兵信号表示需要丢弃该数据。
        series.setMaximumBarCount(1);
        Num afterAdvance = indicator.getValue(series.getEndIndex());

        assertNumEquals("20", afterAdvance);
        assertEquals(2, indicator.calculations());
    }

    private static final class CountingFullDiscardIndicator extends CachedIndicator<Num> {

        private final AtomicInteger calculations = new AtomicInteger();

        CountingFullDiscardIndicator(BarSeries series) {
            super(series);
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        @Override
        protected Num calculate(int index) {
            calculations.incrementAndGet();
            return getBarSeries().getBar(index).getClosePrice();
        }

        @Override
        protected boolean requiresFullCacheInvalidationAfterHeadAdvance() {
            return true;
        }

        int calculations() {
            return calculations.get();
        }
    }

    private BarSeries transientSeries(int barCount) {
        double[] data = new double[barCount];
        for (int i = 0; i < barCount; i++) {
            data[i] = i + 1;
        }
        return new MockBarSeriesBuilder().withNumFactory(numFactory).withData(data).build();
    }

    static final class TransientFlakySource extends CachedIndicator<Num> {
        private final ClosePriceIndicator close;
        private final int failAt;
        private final AtomicInteger failures;
        private final AtomicInteger calculations = new AtomicInteger();
        private final boolean transientFailure;

        TransientFlakySource(BarSeries series, int failAt, int failures, boolean transientFailure) {
            super(series);
            this.close = new ClosePriceIndicator(series);
            this.failAt = failAt;
            this.failures = new AtomicInteger(failures);
            this.transientFailure = transientFailure;
        }

        @Override
        protected Num calculate(int index) {
            calculations.incrementAndGet();
            if (index == failAt && failures.getAndDecrement() > 0) {
                if (transientFailure) {
                    markResultTransient();
                }
                return NaN.NaN;
            }
            return close.getValue(index);
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    private static final class Positive extends CachedIndicator<Boolean> {
        private final Indicator<Num> source;

        private Positive(Indicator<Num> source) {
            super(source);
            this.source = source;
        }

        @Override
        protected Boolean calculate(int index) {
            Num value = source.getValue(index);
            return !value.isNaN() && value.isPositive();
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    @Test
    public void transientNaNIsNotCachedBySourceOrWrapper() {
        BarSeries series = transientSeries(20);
        TransientFlakySource source = new TransientFlakySource(series, 5, 1, true);
        SMAIndicator sma = new SMAIndicator(source, 3);
        Num expected = new SMAIndicator(new ClosePriceIndicator(series), 3).getValue(7);

        assertTrue(sma.getValue(7).isNaN());
        assertNumEquals(expected, sma.getValue(7));
        assertNumEquals(6, source.getValue(5));
    }

    @Test
    public void deterministicNaNStaysCached() {
        BarSeries series = transientSeries(20);
        TransientFlakySource source = new TransientFlakySource(series, 5, 1, false);

        assertTrue(source.getValue(5).isNaN());
        assertTrue(source.getValue(5).isNaN());
        assertEquals(1, source.calculations.get());
    }

    @Test
    public void nonNumWrapperReturnsItsOwnValueAndRecovers() {
        BarSeries series = transientSeries(20);
        Positive positive = new Positive(new TransientFlakySource(series, 5, 1, true));

        assertFalse(positive.getValue(5));
        assertTrue(positive.getValue(5));
    }

    private static final class NeverSettlingIndicator extends CachedIndicator<Num> {
        private final AtomicBoolean settled = new AtomicBoolean();
        private final AtomicInteger attempts = new AtomicInteger();

        private NeverSettlingIndicator(BarSeries series) {
            super(series);
        }

        @Override
        protected Num calculate(int index) {
            for (int attempt = 0;; attempt++) {
                if (seriesChangeRetriesExhausted(attempt)) {
                    return NaN.NaN;
                }
                attempts.incrementAndGet();
                if (settled.get()) {
                    return getBarSeries().numFactory().numOf(index);
                }
            }
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    @Test
    public void exhaustedSeriesChangeRetriesReturnUncachedNaN() {
        BarSeries data = transientSeries(8);
        NeverSettlingIndicator unsettled = new NeverSettlingIndicator(data);
        SMAIndicator dependent = new SMAIndicator(unsettled, 1);

        assertTrue(unsettled.getValue(3).isNaN());
        assertEquals(CachedIndicator.MAX_SERIES_CHANGE_RETRIES, unsettled.attempts.get());
        assertTrue(dependent.getValue(3).isNaN());

        unsettled.settled.set(true);
        assertNumEquals(3, unsettled.getValue(3));
        assertNumEquals(3, dependent.getValue(3));
    }

    @Test
    @Timeout(30)
    public void retryingIndicatorsReturnNaNWhileSeriesNeverSettlesAndRecoverOnceStable() {
        List<Function<Indicator<Num>, Indicator<Num>>> factories = List
                .of(source -> new EwmaVarianceIndicator(source, 3, 0.94), source -> new CusumIndicator(source, 0, 0));
        for (Function<Indicator<Num>, Indicator<Num>> factory : factories) {
            BarSeries data = transientSeries(6);
            AtomicBoolean churning = new AtomicBoolean();
            ClosePriceIndicator close = new ClosePriceIndicator(data);
            Indicator<Num> editingSource = new AbstractIndicator<>(data) {
                @Override
                public Num getValue(int index) {
                    if (churning.get()) {
                        data.getLastBar().addPrice(data.numFactory().numOf(6));
                    }
                    return close.getValue(index);
                }

                @Override
                public int getCountOfUnstableBars() {
                    return 0;
                }
            };
            Indicator<Num> indicator = factory.apply(editingSource);
            int index = data.getEndIndex();
            indicator.getValue(index - 1);

            churning.set(true);
            assertTrue(indicator.getValue(index).isNaN(), indicator.toString());

            churning.set(false);
            Num expected = factory.apply(close).getValue(index);
            assertFalse(expected.isNaN());
            assertNumEquals(expected, indicator.getValue(index));
        }
    }

    @Test
    @Timeout(30)
    public void returnForecastStateIsUnstableWhileSeriesNeverSettlesAndRecoversOnceStable() {
        BarSeries data = transientSeries(8);
        AtomicBoolean churning = new AtomicBoolean();
        ClosePriceIndicator close = new ClosePriceIndicator(data);
        Indicator<Num> editingSource = new AbstractIndicator<>(data) {
            @Override
            public Num getValue(int index) {
                if (churning.get()) {
                    data.getLastBar().addPrice(data.numFactory().numOf(8));
                }
                return close.getValue(index);
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        EwmaReturnForecastStateIndicator forecast = new EwmaReturnForecastStateIndicator(
                new LogReturnIndicator(editingSource), 2, 0.94);
        int index = data.getEndIndex();
        forecast.getValue(index - 1);

        churning.set(true);
        assertFalse(forecast.getValue(index).isStable());

        churning.set(false);
        ReturnForecastState expected = new EwmaReturnForecastStateIndicator(new LogReturnIndicator(close), 2, 0.94)
                .getValue(index);
        assertTrue(expected.isStable());
        assertEquals(expected, forecast.getValue(index));
    }
}
