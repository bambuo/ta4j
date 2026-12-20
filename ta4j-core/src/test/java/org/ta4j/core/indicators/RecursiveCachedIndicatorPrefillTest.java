/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.averages.ZLEMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.ta4j.core.TestUtils.assertNumEquals;

public class RecursiveCachedIndicatorPrefillTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private static final int TARGET_INDEX = 256;

    private BarSeries series;

    public RecursiveCachedIndicatorPrefillTest(NumFactory numFactory) {
        super(numFactory);
    }

    @BeforeEach
    public void setUp() {
        double[] data = new double[TARGET_INDEX + 10];
        for (int i = 0; i < data.length; i++) {
            data[i] = i;
        }
        series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(data).build();
    }

    @Test
    public void prefillGuardPreventsRecursiveOverflow() {
        ReentrantIndicator indicator = new ReentrantIndicator(series, TARGET_INDEX);
        Num value = indicator.getValue(TARGET_INDEX);
        assertNotNull(value);

        LegacyReentrantIndicator legacy = new LegacyReentrantIndicator(series, TARGET_INDEX);
        assertThrows(StackOverflowError.class, () -> legacy.getValue(TARGET_INDEX));
    }

    @Test
    public void largeGapRequestDoesNotCauseStackOverflow() {
        // 创建包含 500 根 K 线的序列
        double[] data = new double[500];
        for (int i = 0; i < data.length; i++) {
            data[i] = i + 1;
        }
        BarSeries largeSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(data).build();

        // ZLEMA 是一个递归指标
        ZLEMAIndicator zlema = new ZLEMAIndicator(new ClosePriceIndicator(largeSeries), 20);

        // 请求值应在最后部分出现——应使用迭代填充方式。
        try {
            Num value = zlema.getValue(499);
            assertNotNull(value);
        } catch (StackOverflowError e) {
            fail("Recursive indicator should not cause stack overflow with large gap");
        }
    }

    @Test
    public void forwardReadAfterDisjointBackwardReadRebuildsTheRecurrence() {
        BarSeries longSeries = transientSeries(5_300);
        RunningSum sum = new RunningSum(new ClosePriceIndicator(longSeries));
        assertNumEquals(5_201.0 * 5_202 / 2, sum.getValue(5_200));
        // 在不包含数百万条输入数据的情况下，模拟缓存的容量上限。
        sum.getCache().synchronize(0, 128, -1);

        assertNumEquals(1, sum.getValue(0));
        assertNumEquals(5_001.0 * 5_002 / 2, sum.getValue(5_000));
    }

    @Test
    public void iterativePrefillComputesValuesCorrectly() {
        // 创建一个简单的递归指标，用于累加之前的值
        double[] data = new double[300];
        for (int i = 0; i < data.length; i++) {
            data[i] = 1; // 所有值均为 1
        }
        BarSeries testSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(data).build();

        SumIndicator sumIndicator = new SumIndicator(testSeries);

        // 索引 200 处的请求值应触发迭代填充。
        Num value = sumIndicator.getValue(200);

        // 每个数值应递增 1（因为总和从 1 开始）。
        assertEquals(numFactory.numOf(201), value);

        // 验证中间值计算是否正确
        assertEquals(numFactory.numOf(1), sumIndicator.getValue(0));
        assertEquals(numFactory.numOf(101), sumIndicator.getValue(100));
        assertEquals(numFactory.numOf(151), sumIndicator.getValue(150));
    }

    @Test
    public void prefillOnlyComputesOncePerIndex() {
        double[] data = new double[300];
        for (int i = 0; i < data.length; i++) {
            data[i] = i;
        }
        BarSeries testSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(data).build();

        CountingRecursiveIndicator indicator = new CountingRecursiveIndicator(testSeries);

        // 第一个请求会触发预填充
        indicator.getValue(250);

        // 获取计算次数
        int firstCount = indicator.getComputationCount();

        // 后续请求应使用缓存
        indicator.getValue(100);
        indicator.getValue(150);
        indicator.getValue(200);
        indicator.getValue(250);

        // 不应进行额外的计算。
        assertEquals(firstCount, indicator.getComputationCount());
    }

    @Test
    public void highestResultIndexSynchronizedAfterPrefill() {
        // 创建一个具有较大间隔的序列以触发预填充。
        double[] data = new double[300];
        for (int i = 0; i < data.length; i++) {
            data[i] = i;
        }
        BarSeries testSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(data).build();

        TestRecursiveIndicator indicator = new TestRecursiveIndicator(testSeries);

        // 最初两者都应为-1
        assertEquals(-1, indicator.getHighestResultIndex());
        assertEquals(-1, indicator.getCacheHighestResultIndex());

        // 索引为 200 的请求值应触发预填充（差距大于 100）
        indicator.getValue(200);

        // 预填充后，指标的 highestResultIndex 应能与缓存同步。
        int indicatorHighest = indicator.getHighestResultIndex();
        int cacheHighest = indicator.getCacheHighestResultIndex();
        assertEquals(cacheHighest, indicatorHighest,
                "highestResultIndex should be synchronized from cache after prefill");
        assertTrue(indicatorHighest >= 200, "highestResultIndex should be >= 200 after prefill");

        // 请求另一个需要预填充的值。
        indicator.getValue(250);

        // 仍应保持同步
        assertEquals(indicator.getCacheHighestResultIndex(), indicator.getHighestResultIndex(),
                "highestResultIndex should remain synchronized after second prefill");
    }

    @Test
    public void highestResultIndexUpdatedWhenLastBarAccessedFirst() {
        // 创建一个序列，在访问最后一根 K 线时首先更新 highestResultIndex。
        double[] data = new double[150];
        for (int i = 0; i < data.length; i++) {
            data[i] = i;
        }
        BarSeries testSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(data).build();

        TestRecursiveIndicator indicator = new TestRecursiveIndicator(testSeries);

        // 最初两者都应为-1
        assertEquals(-1, indicator.getHighestResultIndex());
        assertEquals(-1, indicator.getCacheHighestResultIndex());

        int endIndex = testSeries.getEndIndex();

        // 以最近的数据条开始更新——应该更新 highestResultIndex。这是关键的修复点：现在 getLastBarValue()可以更新
        // highestResultIndex。
        Num value = indicator.getValue(endIndex);
        assertNotNull(value);

        // 当首次访问最后一根 K 线时，应将 highestResultIndex 更新为 endIndex。这确保了
        // RecursiveCachedIndicator 的预填充逻辑能够正常运作。
        assertEquals(endIndex, indicator.getHighestResultIndex(),
                "highestResultIndex should be updated when last bar is accessed first");
    }

    @Test
    public void highestResultIndexDoesNotRegressWhenLastBarComputedDuringPrefill() throws Exception {
        double[] data = new double[600];
        for (int i = 0; i < data.length; i++) {
            data[i] = i;
        }
        BarSeries testSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(data).build();
        int endIndex = testSeries.getEndIndex();

        CountDownLatch prefillBlocked = new CountDownLatch(1);
        CountDownLatch allowPrefillContinue = new CountDownLatch(1);
        BlockingPrefillIndicator indicator = new BlockingPrefillIndicator(testSeries, 150, prefillBlocked,
                allowPrefillContinue);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<Num> prefillFuture = executor.submit(() -> indicator.getValue(200));
            assertTrue(prefillBlocked.await(30, TimeUnit.SECONDS), "Prefill did not reach blocking point in time");

            indicator.forceHighestResultIndex(endIndex);
            assertEquals(endIndex, indicator.getHighestResultIndex());

            allowPrefillContinue.countDown();
            prefillFuture.get(30, TimeUnit.SECONDS);
        } finally {
            allowPrefillContinue.countDown();
            executor.shutdownNow();
            executor.awaitTermination(30, TimeUnit.SECONDS);
        }

        assertEquals(endIndex, indicator.getHighestResultIndex(),
                "highestResultIndex should not regress after last-bar access");
    }

    /**
     * 一个简单的递归指标，从 0 到索引进行求和。
     */
    private final class SumIndicator extends RecursiveCachedIndicator<Num> {

        private SumIndicator(BarSeries series) {
            super(series);
        }

        @Override
        protected Num calculate(int index) {
            if (index == 0) {
                return numFactory.numOf(1);
            }
            return getValue(index - 1).plus(numFactory.numOf(1));
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    /**
     * 递归指标，用于计算计算()被调用的次数。
     */
    private final class CountingRecursiveIndicator extends RecursiveCachedIndicator<Num> {

        private final AtomicInteger computations = new AtomicInteger(0);

        private CountingRecursiveIndicator(BarSeries series) {
            super(series);
        }

        @Override
        protected Num calculate(int index) {
            computations.incrementAndGet();
            if (index == 0) {
                return numFactory.numOf(0);
            }
            return getValue(index - 1).plus(numFactory.numOf(1));
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        int getComputationCount() {
            return computations.get();
        }
    }

    /**
     * 递归指标，用于检测 highestResultIndex。
     */
    private final class TestRecursiveIndicator extends RecursiveCachedIndicator<Num> {

        private TestRecursiveIndicator(BarSeries series) {
            super(series);
        }

        @Override
        protected Num calculate(int index) {
            if (index == 0) {
                return numFactory.numOf(0);
            }
            return getValue(index - 1).plus(numFactory.numOf(1));
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        int getHighestResultIndex() {
            return highestResultIndex;
        }

        int getCacheHighestResultIndex() {
            return getCache().getHighestResultIndex();
        }
    }

    private final class BlockingPrefillIndicator extends RecursiveCachedIndicator<Num> {

        private final int blockIndex;
        private final CountDownLatch prefillBlocked;
        private final CountDownLatch allowPrefillContinue;

        private BlockingPrefillIndicator(BarSeries series, int blockIndex, CountDownLatch prefillBlocked,
                CountDownLatch allowPrefillContinue) {
            super(series);
            this.blockIndex = blockIndex;
            this.prefillBlocked = prefillBlocked;
            this.allowPrefillContinue = allowPrefillContinue;
        }

        @Override
        protected Num calculate(int index) {
            if (index == blockIndex) {
                prefillBlocked.countDown();
                try {
                    assertTrue(allowPrefillContinue.await(30, TimeUnit.SECONDS),
                            "Timed out waiting to allow prefill to continue");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return numFactory.numOf(index);
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        int getHighestResultIndex() {
            return highestResultIndex;
        }

        void forceHighestResultIndex(int index) {
            updateHighestResultIndex(index);
        }
    }

    private final class ReentrantIndicator extends RecursiveCachedIndicator<Num> {

        private final int triggerIndex;

        private ReentrantIndicator(BarSeries series, int triggerIndex) {
            super(series);
            this.triggerIndex = triggerIndex;
        }

        @Override
        protected Num calculate(int index) {
            if (index < triggerIndex) {
                getValue(triggerIndex);
            }
            return numFactory.numOf(index);
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    private abstract static class LegacyRecursiveCachedIndicator<T> extends CachedIndicator<T> {

        private static final int RECURSION_THRESHOLD = 100;

        protected LegacyRecursiveCachedIndicator(BarSeries series) {
            super(series);
        }

        @Override
        public T getValue(int index) {
            BarSeries series = getBarSeries();
            if (series == null || index > series.getEndIndex()) {
                return super.getValue(index);
            }

            int startIndex = Math.max(series.getRemovedBarsCount(), highestResultIndex);
            if (index - startIndex > RECURSION_THRESHOLD) {
                for (int prevIndex = startIndex; prevIndex < index; prevIndex++) {
                    super.getValue(prevIndex);
                }
            }

            return super.getValue(index);
        }
    }

    private final class LegacyReentrantIndicator extends LegacyRecursiveCachedIndicator<Num> {

        private final int triggerIndex;

        private LegacyReentrantIndicator(BarSeries series, int triggerIndex) {
            super(series);
            this.triggerIndex = triggerIndex;
        }

        @Override
        protected Num calculate(int index) {
            if (index < triggerIndex) {
                getValue(triggerIndex);
            }
            return numFactory.numOf(index);
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    private BarSeries transientSeries(int barCount) {
        double[] data = new double[barCount];
        for (int i = 0; i < barCount; i++) {
            data[i] = i + 1;
        }
        return new MockBarSeriesBuilder().withNumFactory(numFactory).withData(data).build();
    }

    private static final class RunningSum extends RecursiveCachedIndicator<Num> {
        private final Indicator<Num> source;

        private RunningSum(Indicator<Num> source) {
            super(source);
            this.source = source;
        }

        @Override
        protected Num calculate(int index) {
            Num value = source.getValue(index);
            return index == 0 ? value : getValue(index - 1).plus(value);
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    @Test
    public void transientValuesRecoverAfterAStackOverflowOnTheSameThread() {
        LegacyReentrantIndicator legacy = new LegacyReentrantIndicator(series, TARGET_INDEX);
        assertThrows(StackOverflowError.class, () -> legacy.getValue(TARGET_INDEX));

        longRecursiveChainOverTransientSourceRecoversWithoutOverflow();
    }

    @Test
    public void longRecursiveChainOverTransientSourceRecoversWithoutOverflow() {
        int bars = 20_000;
        BarSeries series = transientSeries(bars);
        CachedIndicatorTest.TransientFlakySource source = new CachedIndicatorTest.TransientFlakySource(series, 100, 1,
                true);
        RunningSum sum = new RunningSum(source);
        Num expected = new RunningSum(new ClosePriceIndicator(series)).getValue(bars - 1);

        assertTrue(sum.getValue(bars - 1).isNaN());
        assertNumEquals(expected, sum.getValue(bars - 1));
        assertNumEquals(new RunningSum(new ClosePriceIndicator(series)).getValue(99), sum.getValue(99));
    }
}
