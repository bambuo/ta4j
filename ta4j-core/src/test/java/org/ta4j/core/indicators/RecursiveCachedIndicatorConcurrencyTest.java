/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.junit.jupiter.api.Test;
import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.ConcurrentBarSeries;
import org.ta4j.core.ConcurrentBarSeriesBuilder;
import org.ta4j.core.mocks.MockBarBuilderFactory;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;

/**
 * 与 {@code NumFactory} 参数化无关的、针对 {@link RecursiveCachedIndicator} 的并发回归测试：重装
 * 200K 的 K 线预填充场景，每个套件运行一次，而不是每个工厂运行一次。
 */
public class RecursiveCachedIndicatorConcurrencyTest {

    @Test
    public void recursivePrefillSurvivesConcurrentSeriesRevisionChange() throws Exception {
        // 递归指标的迭代填充必须能够承受并发系列修订更改。通过移动系列缓存同步引入的快照协调会截断嵌套结构中的环形缓冲区。
        // getValue()
        // 在飞行中的预填充调用；该间隙无法被重复填充（预填充深度保护机制会跳过嵌套的预填充），然后递归回退机制会按索引顺序处理该间隙，直到堆栈溢出。
        int barCount = 200_000;
        int latchIndex = 150_000;
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withBarBuilderFactory(new MockBarBuilderFactory())
                .build();
        for (int i = 0; i < barCount; i++) {
            series.barBuilder().closePrice(1).add();
        }

        LatchingSelfReferencingIndicator indicator = new LatchingSelfReferencingIndicator(series, latchIndex);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            AtomicReference<Throwable> readerFailure = new AtomicReference<>();
            Future<?> reader = pool.submit(() -> {
                try {
                    indicator.getValue(barCount - 1);
                } catch (Throwable t) {
                    readerFailure.set(t);
                }
            });

            // 在预填充处于锁定索引时，等待预填充完成，然后在计算函数内部，当读取器被阻塞时，修改预填充位置下方的 K 线。这样，下一个嵌套的
            // getValue()就会确定性地观察到修订变化（该修改不会被预填充所覆盖）。
            assertTrue(indicator.reached.await(120, TimeUnit.SECONDS), "prefill never reached the latch index");
            Bar bar = series.getBar(latchIndex);
            Bar replacement = series.barBuilder()
                    .timePeriod(bar.getTimePeriod())
                    .endTime(bar.getEndTime())
                    .openPrice(500)
                    .highPrice(500)
                    .lowPrice(500)
                    .closePrice(500)
                    .volume(bar.getVolume())
                    .build();
            series.replaceBar(latchIndex - 50_000, replacement);
            indicator.proceed.countDown();

            reader.get(120, TimeUnit.SECONDS);
            assertNull(readerFailure.get(), "recursive read crashed: " + readerFailure.get());
            assertNumEquals(barCount, indicator.getValue(barCount - 1));
        } finally {
            pool.shutdownNow();
        }
    }

    private static final class LatchingSelfReferencingIndicator extends RecursiveCachedIndicator<Num> {

        private final int latchIndex;
        private final CountDownLatch reached = new CountDownLatch(1);
        private final CountDownLatch proceed = new CountDownLatch(1);

        private LatchingSelfReferencingIndicator(BarSeries series, int latchIndex) {
            super(series);
            this.latchIndex = latchIndex;
        }

        @Override
        protected Num calculate(int index) {
            if (index == latchIndex) {
                reached.countDown();
                try {
                    assertTrue(proceed.await(120, TimeUnit.SECONDS), "prefill did not resume in time");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            if (index == 0) {
                return getBarSeries().numFactory().one();
            }
            return getValue(index - 1).plus(getBarSeries().numFactory().one());
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }
}
