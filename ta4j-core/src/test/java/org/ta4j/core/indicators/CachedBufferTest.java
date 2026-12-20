/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link CachedBuffer} 的测试。
 */
public class CachedBufferTest {

    @Test
    public void testBasicGetOrCompute() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(10);
        AtomicInteger computations = new AtomicInteger(0);

        Integer result = buffer.getOrCompute(5, i -> {
            computations.incrementAndGet();
            return i * 2;
        });

        assertEquals(Integer.valueOf(10), result);
        assertEquals(1, computations.get());

        // 第二次调用应使用缓存
        result = buffer.getOrCompute(5, i -> {
            computations.incrementAndGet();
            return i * 2;
        });

        assertEquals(Integer.valueOf(10), result);
        assertEquals(1, computations.get());
    }

    @Test
    public void testSynchronizeShrinksAndLazilyRegrowsCapacity() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(Integer.MAX_VALUE);
        for (int i = 0; i < 10; i++) {
            buffer.put(i, i);
        }

        assertEquals(9, buffer.synchronize(5, 3, -1));
        assertEquals(7, buffer.getFirstCachedIndex());
        assertNull(buffer.get(6));
        assertEquals(Integer.valueOf(7), buffer.get(7));
        assertEquals(Integer.valueOf(9), buffer.get(9));

        buffer.synchronize(7, 6, -1);
        buffer.put(10, 10);
        buffer.put(6, 6);

        assertEquals(6, buffer.getFirstCachedIndex());
        assertEquals(10, buffer.getHighestResultIndex());
        for (int i = 6; i <= 10; i++) {
            assertEquals(Integer.valueOf(i), buffer.get(i));
        }
    }

    @Test
    public void testSynchronizeInvalidatesTailAndDiscardsRemovedPrefix() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(10);
        for (int i = 0; i < 8; i++) {
            buffer.put(i, i);
        }

        assertEquals(4, buffer.synchronize(2, 10, 5));
        assertEquals(2, buffer.getFirstCachedIndex());
        assertEquals(Integer.valueOf(2), buffer.get(2));
        assertEquals(Integer.valueOf(4), buffer.get(4));
        assertNull(buffer.get(5));

        buffer.put(5, 50);
        assertEquals(Integer.valueOf(50), buffer.get(5));
        assertNull(buffer.get(6));
    }

    @Test
    public void testAdjacentReverseExpansionPreservesOverlappingValues() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(4);
        for (int i = 6; i <= 9; i++) {
            buffer.put(i, i);
        }

        for (int i = 5; i >= 0; i--) {
            buffer.put(i, i);
            assertEquals(i, buffer.getFirstCachedIndex());
            assertEquals(i + 3, buffer.getHighestResultIndex());
            for (int retained = i; retained <= i + 3; retained++) {
                assertEquals(Integer.valueOf(retained), buffer.get(retained));
            }
        }
    }

    @Test
    public void testFullInvalidationReleasesExpandedStorageAndRegrowsLazily() {
        CachedBuffer<Object> buffer = CachedBuffer.of(Integer.MAX_VALUE);
        for (int i = 0; i < 600; i++) {
            buffer.put(i, new Object());
        }
        assertEquals(1024, buffer.getCapacity());

        buffer.invalidateFrom(0);

        assertEquals(512, buffer.getCapacity());
        assertEquals(-1, buffer.getFirstCachedIndex());
        assertEquals(-1, buffer.getHighestResultIndex());
        for (int i = 0; i < 600; i++) {
            assertFalse(buffer.isCached(i));
        }

        for (int i = 0; i < 600; i++) {
            buffer.put(i, new Object());
        }
        assertEquals(1024, buffer.getCapacity());
    }

    @Test
    public void testSynchronizeClearsWhenRetentionPassesCachedRange() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(10);
        for (int i = 0; i < 5; i++) {
            buffer.put(i, i);
        }

        assertEquals(-1, buffer.synchronize(9, 10, -1));

        assertEquals(-1, buffer.getFirstCachedIndex());
        assertEquals(-1, buffer.getHighestResultIndex());
        assertFalse(buffer.isCached(4));
    }

    @Test
    public void testGetOrElseDistinguishesMissingFromCachedNull() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(10);
        buffer.put(3, 30);
        buffer.put(4, null);

        assertEquals(30, buffer.getOrElse(3, () -> -1));
        assertNull(buffer.getOrElse(4, () -> -1));
        assertEquals(-1, buffer.getOrElse(5, () -> -1));

        buffer.synchronize(4, 10, -1);

        assertEquals(-1, buffer.getOrElse(3, () -> -1));
    }

    @Test
    public void testSynchronizeClearsWhenChangeIsAtOrBelowFirstCachedIndex() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(10);
        for (int i = 3; i < 8; i++) {
            buffer.put(i, i);
        }

        assertEquals(-1, buffer.synchronize(3, 10, 3));

        assertEquals(-1, buffer.getFirstCachedIndex());
        assertEquals(-1, buffer.getHighestResultIndex());
        assertFalse(buffer.isCached(7));
    }

    @Test
    public void testWriteStampFlipsDuringWriteLockAndReturnsEvenAfterwards() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(10);

        long initialStamp = buffer.getWriteStamp();
        assertEquals(0L, initialStamp & 1L, "writeStamp should start even");

        AtomicLong stampDuringWrite = new AtomicLong(Long.MIN_VALUE);
        buffer.prefillUntil(0, 1, i -> {
            stampDuringWrite.set(buffer.getWriteStamp());
            return i;
        });

        long capturedStamp = stampDuringWrite.get();
        assertEquals(1L, capturedStamp & 1L, "writeStamp should be odd while write lock held");

        long finalStamp = buffer.getWriteStamp();
        assertEquals(0L, finalStamp & 1L, "writeStamp should be even after write completes");
        assertEquals(initialStamp + 2L, finalStamp, "Outer write lock should flip stamp twice");
    }

    @Test
    public void testPrefillUntilReleasesWriteLockAndRestoresEvenStampWhenCalculatorThrows() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(10);

        assertThrows(IllegalStateException.class, () -> buffer.prefillUntil(0, 2, i -> {
            if (i == 1) {
                throw new IllegalStateException("boom");
            }
            return i;
        }));

        assertFalse(buffer.isWriteLockedByCurrentThread(), "write lock should be released after exception");
        assertEquals(0L, buffer.getWriteStamp() & 1L, "writeStamp should return to an even value after exception");
        assertEquals(Integer.valueOf(0), buffer.get(0), "successful values before the exception should remain cached");
        assertNull(buffer.get(1), "failed index should not be cached");
    }

    @Test
    public void testRingBufferEvictionWithSmallCapacity() {
        // 使用较小的 maximumBarCount（3）和超过 10 根 K 线进行测试，以验证数据是否完整。
        CachedBuffer<Integer> buffer = CachedBuffer.of(3);
        AtomicInteger computations = new AtomicInteger(0);

        // 填充索引 0、1、2
        for (int i = 0; i < 3; i++) {
            buffer.getOrCompute(i, x -> {
                computations.incrementAndGet();
                return x * 10;
            });
        }
        assertEquals(3, computations.get());
        assertEquals(0, buffer.getFirstCachedIndex());
        assertEquals(2, buffer.getHighestResultIndex());

        // 添加索引 3、4、5——应释放索引 0、1、2
        for (int i = 3; i < 6; i++) {
            buffer.getOrCompute(i, x -> {
                computations.incrementAndGet();
                return x * 10;
            });
        }
        assertEquals(6, computations.get());
        assertEquals(3, buffer.getFirstCachedIndex());
        assertEquals(5, buffer.getHighestResultIndex());

        // 验证值 3、4、5 仍然被缓存，
        int prevComputations = computations.get();
        assertEquals(Integer.valueOf(30), buffer.get(3));
        assertEquals(Integer.valueOf(40), buffer.get(4));
        assertEquals(Integer.valueOf(50), buffer.get(5));
        assertEquals(prevComputations, computations.get()); // 没有新的计算

        // 值 0、1、2 应被清除（设为 null）
        assertNull(buffer.get(0));
        assertNull(buffer.get(1));
        assertNull(buffer.get(2));

        // 继续推进至 10+以测试完整的回包。
        for (int i = 6; i <= 12; i++) {
            buffer.getOrCompute(i, x -> {
                computations.incrementAndGet();
                return x * 10;
            });
        }

        // 缓冲区应包含 10、11、12
        assertEquals(10, buffer.getFirstCachedIndex());
        assertEquals(12, buffer.getHighestResultIndex());

        assertEquals(Integer.valueOf(100), buffer.get(10));
        assertEquals(Integer.valueOf(110), buffer.get(11));
        assertEquals(Integer.valueOf(120), buffer.get(12));
    }

    @Test
    public void testConcurrentAccessSingleComputationPerIndex() throws InterruptedException {
        CachedBuffer<Integer> buffer = CachedBuffer.of(100);
        AtomicInteger computations = new AtomicInteger(0);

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
                    buffer.getOrCompute(42, x -> {
                        computations.incrementAndGet();
                        // 模拟一些工作
                        try {
                            Thread.sleep(10);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        return x * 2;
                    });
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

        // 尽管存在并发访问，也只应进行一次计算。
        assertEquals(1, computations.get(), "Only one computation should be performed for the same index");
    }

    @Test
    public void testPrefillUntil() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(100);
        AtomicInteger computations = new AtomicInteger(0);

        // 预填充 0 到 9（不包括 10）
        buffer.prefillUntil(0, 10, i -> {
            computations.incrementAndGet();
            return i * 3;
        });

        assertEquals(10, computations.get());
        assertEquals(0, buffer.getFirstCachedIndex());
        assertEquals(9, buffer.getHighestResultIndex());

        // 验证所有数值
        for (int i = 0; i < 10; i++) {
            assertEquals(Integer.valueOf(i * 3), buffer.get(i));
        }

        // 另一个预填充操作不应重新计算现有值。
        computations.set(0);
        buffer.prefillUntil(5, 15, i -> {
            computations.incrementAndGet();
            return i * 3;
        });

        // 应仅计算 10-14 项（5 个数值）
        assertEquals(5, computations.get());
        assertEquals(14, buffer.getHighestResultIndex());
    }

    @Test
    public void testPrefillUntilFillsHolesFromFirstMissingIndex() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(64);

        for (int i = 0; i < 100; i++) {
            buffer.put(i, i);
        }
        // 反向读取会截断保留的尾部，使得[11, 35]这个区间被保留在[10, 73]的范围内。
        buffer.put(10, 10);

        assertFalse(buffer.isCached(20));
        assertTrue(buffer.isCached(50));
        assertEquals(11, buffer.recursivePrefillStart(10, 20));

        // 在孔内部开始的预填充内容必须填满该孔，不能跳过报告中的最高索引位置，也不能跳过该间隙。只有位于请求开始索引位置及以上范围内的内容才会被填充。
        buffer.prefillUntil(15, 40, i -> i);

        assertTrue(buffer.isCached(20));
        assertEquals(Integer.valueOf(20), buffer.get(20));
        assertTrue(buffer.isCached(39));
        assertEquals(Integer.valueOf(50), buffer.get(50));
        assertEquals(11, buffer.recursivePrefillStart(10, 14));

        // 一个以第一个缺失索引为起点的预填充可以填补整个空缺。
        buffer.prefillUntil(11, 40, i -> i);

        assertEquals(14, buffer.recursivePrefillStart(10, 14));
    }

    @Test
    public void testClear() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(10);

        buffer.put(0, 100);
        buffer.put(1, 200);
        buffer.put(2, 300);

        assertEquals(0, buffer.getFirstCachedIndex());
        assertEquals(2, buffer.getHighestResultIndex());

        buffer.clear();

        assertEquals(-1, buffer.getFirstCachedIndex());
        assertEquals(-1, buffer.getHighestResultIndex());
        assertNull(buffer.get(0));
        assertNull(buffer.get(1));
        assertNull(buffer.get(2));
    }

    @Test
    public void testInvalidateFrom() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(10);

        for (int i = 0; i < 5; i++) {
            buffer.put(i, i * 10);
        }

        assertEquals(0, buffer.getFirstCachedIndex());
        assertEquals(4, buffer.getHighestResultIndex());

        // 从索引 2 开始失效
        buffer.invalidateFrom(2);

        assertEquals(0, buffer.getFirstCachedIndex());
        assertEquals(1, buffer.getHighestResultIndex());

        // 值 0、1 仍然需要缓存。
        assertEquals(Integer.valueOf(0), buffer.get(0));
        assertEquals(Integer.valueOf(10), buffer.get(1));

        // 数值 2、3、4 应该被无效化
        assertNull(buffer.get(2));
        assertNull(buffer.get(3));
        assertNull(buffer.get(4));
    }

    @Test
    public void testInvalidateFromNegativeClearsAll() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(10);

        buffer.put(0, 100);
        buffer.put(1, 200);

        buffer.invalidateFrom(-1);

        assertEquals(-1, buffer.getFirstCachedIndex());
        assertEquals(-1, buffer.getHighestResultIndex());
    }

    @Test
    public void testInvalidateFromBeyondHighestIsNoOp() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(10);

        buffer.put(0, 100);
        buffer.put(1, 200);

        buffer.invalidateFrom(10);

        assertEquals(0, buffer.getFirstCachedIndex());
        assertEquals(1, buffer.getHighestResultIndex());
        assertEquals(Integer.valueOf(100), buffer.get(0));
        assertEquals(Integer.valueOf(200), buffer.get(1));
    }

    @Test
    public void testUnboundedBufferGrows() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(Integer.MAX_VALUE);

        // 将数值存储到较大索引中
        buffer.put(0, 0);
        buffer.put(1000, 1000);

        assertEquals(Integer.valueOf(0), buffer.get(0));
        assertEquals(Integer.valueOf(1000), buffer.get(1000));
        assertEquals(0, buffer.getFirstCachedIndex());
        assertEquals(1000, buffer.getHighestResultIndex());
    }

    @Test
    public void testIsInRange() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(10);

        assertFalse(buffer.isInRange(0));

        buffer.put(5, 50);
        buffer.put(7, 70);

        assertTrue(buffer.isInRange(5));
        assertTrue(buffer.isInRange(6));
        assertTrue(buffer.isInRange(7));
        assertFalse(buffer.isInRange(4));
        assertFalse(buffer.isInRange(8));
    }

    @Test
    public void testStoreBeforeFirstCachedIndexInBoundedBuffer() {
        // 在有界缓冲区中，在 firstCachedIndex 之前测试存储索引。这是存在问题的案例：槽位映射变得不一致。
        CachedBuffer<Integer> buffer = CachedBuffer.of(5);

        // 首先，将值存储在索引 10、11、12、13、14 处（成交容量）。
        for (int i = 10; i < 15; i++) {
            buffer.put(i, i * 100);
        }

        assertEquals(10, buffer.getFirstCachedIndex());
        assertEquals(14, buffer.getHighestResultIndex());

        // 验证初始值是否正确
        assertEquals(Integer.valueOf(1000), buffer.get(10));
        assertEquals(Integer.valueOf(1100), buffer.get(11));
        assertEquals(Integer.valueOf(1200), buffer.get(12));
        assertEquals(Integer.valueOf(1300), buffer.get(13));
        assertEquals(Integer.valueOf(1400), buffer.get(14));

        // 现在存储到索引 8（在 firstCachedIndex 之前）。这应该会清除缓冲区，并重新启动，因为槽位映射会被破坏。
        buffer.put(8, 800);

        // 索引 8 的值应可获取
        assertEquals(Integer.valueOf(800), buffer.get(8));

        Integer val10 = buffer.get(10);
        Integer val11 = buffer.get(11);

        // 这些值应该是空值（缓冲区已清除）或正确的值（缓冲区已重建）。它们不应该是由于插槽映射不一致而产生的错误值。
        if (val10 != null) {
            assertEquals(Integer.valueOf(1000), val10, "Value at index 10 should be correct if still cached");
        }
        if (val11 != null) {
            assertEquals(Integer.valueOf(1100), val11, "Value at index 11 should be correct if still cached");
        }
    }

    @Test
    public void testStoreBeforeFirstCachedIndexWithEviction() {
        // 具有反向插入功能的有限缓冲区应被重建，以避免出现过期的槽位
        CachedBuffer<Integer> buffer = CachedBuffer.of(3);

        // 存储在索引 5、6、7 处（占用的容量为 3）
        buffer.put(5, 500);
        buffer.put(6, 600);
        buffer.put(7, 700);

        assertEquals(5, buffer.getFirstCachedIndex());
        assertEquals(7, buffer.getHighestResultIndex());

        // 在 firstCachedIndex 之前插入；缓冲区应重新构建以保持一致性。
        buffer.put(2, 200);

        // 索引 2 的值也应可获取
        assertEquals(Integer.valueOf(200), buffer.get(2));

        // 重建后，firstCachedIndex 应变为 2，而 highestResultIndex 不应超过容量窗口。
        assertEquals(2, buffer.getFirstCachedIndex());
        assertTrue(buffer.getHighestResultIndex() >= 2 && buffer.getHighestResultIndex() <= 4);

        // 任何保留的重叠值必须准确无误，不能出现过时的情况。
        Integer val3 = buffer.get(3);
        Integer val4 = buffer.get(4);
        // 索引 3 和 4 从未被存储，因此它们必须为空。
        assertNull(val3, "Index 3 was never stored, should be null");
        assertNull(val4, "Index 4 was never stored, should be null");
    }

    @Test
    public void testStoreBeforeFirstCachedIndexSlotMappingConsistency() {
        // 此测试专门用于验证在存储后，插槽映射是否保持一致 firstCachedIndex
        CachedBuffer<Integer> buffer = CachedBuffer.of(3);

        // 存储在索引 5、6、7 处。槽位映射：索引 5 对应槽位 0，索引 6 对应槽位 1，索引 7 对应槽位 2。
        buffer.put(5, 555);
        buffer.put(6, 666);
        buffer.put(7, 777);

        // 验证初始状态
        assertEquals(Integer.valueOf(555), buffer.get(5));
        assertEquals(Integer.valueOf(666), buffer.get(6));
        assertEquals(Integer.valueOf(777), buffer.get(7));

        // 现在存储在索引 3 中（在 firstCachedIndex=5 之前）
        buffer.put(3, 333);

        // 我们刚刚存储的值应该是正确的（槽 0 被覆盖了）。
        assertEquals(Integer.valueOf(333), buffer.get(3), "Value at index 3 should be what we stored");

        Integer val4 = buffer.get(4);
        assertNull(val4, "Index 4 was never stored, must be null (not stale value from old index 6)");

        if (buffer.isInRange(5)) {
            Integer val5 = buffer.get(5);
            if (val5 != null) {
                assertEquals(Integer.valueOf(555), val5, "Index 5 should have its original value 555, not stale 777");
            }
        }
    }

    @Test
    public void testNullValueCaching() {
        // 测试是否正确地缓存了空值，并且没有重新计算
        CachedBuffer<String> buffer = CachedBuffer.of(10);
        AtomicInteger computations = new AtomicInteger(0);

        // 首次调用：计算空值
        String result1 = buffer.getOrCompute(5, i -> {
            computations.incrementAndGet();
            return null; // 合法的空返回值
        });

        assertNull(result1, "First call should return null");
        assertEquals(1, computations.get(), "Should have computed once");

        // 第二次调用：应使用缓存的 null 值，无需重新计算
        String result2 = buffer.getOrCompute(5, i -> {
            computations.incrementAndGet();
            return null;
        });

        assertNull(result2, "Second call should return cached null");
        assertEquals(1, computations.get(), "Should not recompute - null is cached");

        // 验证 get()方法也会返回缓存的 null
        String result3 = buffer.get(5);
        assertNull(result3, "get() should return cached null");
    }

    @Test
    public void testIsCachedDistinguishesNotComputedFromCachedNull() {
        CachedBuffer<String> buffer = CachedBuffer.of(10);

        // 索引 5 尚未计算
        assertFalse(buffer.isCached(5), "Index 5 should not be cached initially");
        assertNull(buffer.get(5), "get() should return null for not-computed index");

        // 将索引为 5 的位置缓存为空值
        buffer.getOrCompute(5, i -> null);

        // 现在索引 5 已被缓存（值为空）
        assertTrue(buffer.isCached(5), "Index 5 should be cached after computation");
        assertNull(buffer.get(5), "get() should still return null for cached null value");

        // 索引 6 仍未被缓存
        assertFalse(buffer.isCached(6), "Index 6 should not be cached");
    }

    @Test
    public void testIsCachedWithNonNullValues() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(10);

        assertFalse(buffer.isCached(3), "Index should not be cached initially");

        buffer.put(3, 300);

        assertTrue(buffer.isCached(3), "Index should be cached after put");
        assertEquals(Integer.valueOf(300), buffer.get(3));

        // 超出范围的索引
        assertFalse(buffer.isCached(100), "Out-of-range index should not be cached");
    }

    @Test
    public void testConcurrentBufferGrowthStress() throws InterruptedException {
        // 压力测试：多个线程同时向一个无限增长的缓冲区写入数据。即使线程数量不多，也足以引发竞争条件。
        CachedBuffer<Integer> buffer = CachedBuffer.of(Integer.MAX_VALUE);
        int threads = 8;
        int operationsPerThread = 200;
        AtomicInteger computations = new AtomicInteger(0);

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);

        for (int t = 0; t < threads; t++) {
            final int threadId = t;
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    // 每个线程将其数据写入自己对应的索引范围
                    int baseIndex = threadId * operationsPerThread;
                    for (int i = 0; i < operationsPerThread; i++) {
                        int index = baseIndex + i;
                        buffer.getOrCompute(index, x -> {
                            computations.incrementAndGet();
                            return x * 2;
                        });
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

        // 所有指数应仅计算一次
        assertEquals(threads * operationsPerThread, computations.get(), "Each index should be computed exactly once");

        // 验证所有数值是否正确
        for (int t = 0; t < threads; t++) {
            int baseIndex = t * operationsPerThread;
            for (int i = 0; i < operationsPerThread; i++) {
                int index = baseIndex + i;
                Integer value = buffer.get(index);
                assertEquals(Integer.valueOf(index * 2), value, "Value at index " + index + " should be correct");
            }
        }
    }

    @Test
    public void testConcurrentReadWriteStress() throws InterruptedException {
        // 压力测试：同时运行的读取器和写入器混合使用。
        // 适当的迭代次数可以捕获竞争条件，而不会导致过长的运行时间。
        CachedBuffer<Integer> buffer = CachedBuffer.of(100);
        int threads = 8;
        int iterationsPerThread = 500;
        AtomicInteger computations = new AtomicInteger(0);
        AtomicLong readChecksum = new AtomicLong(0);

        // 预先填充一些值
        for (int i = 0; i < 50; i++) {
            buffer.put(i, i * 10);
        }

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);

        for (int t = 0; t < threads; t++) {
            final int threadId = t;
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    long localChecksum = 0;
                    for (int i = 0; i < iterationsPerThread; i++) {
                        if (threadId % 2 == 0) {
                            // 读者线程：读取随机索引
                            int index = (threadId * 7 + i) % 100;
                            Integer value = buffer.get(index);
                            if (value != null) {
                                localChecksum += value;
                            }
                        } else {
                            // 编写者线程：计算或更新值
                            int index = 50 + (threadId * 3 + i) % 50;
                            buffer.getOrCompute(index, x -> {
                                computations.incrementAndGet();
                                return x * 10;
                            });
                        }
                    }
                    readChecksum.addAndGet(localChecksum);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        ready.await();
        start.countDown();
        assertTrue(done.await(60, TimeUnit.SECONDS), "Mixed read/write stress test did not complete in time");
        executor.shutdownNow();

        // 验证缓冲区的完整性：所有缓存的值应保持一致
        for (int i = 0; i < 100; i++) {
            Integer value = buffer.get(i);
            if (value != null) {
                assertEquals(Integer.valueOf(i * 10), value, "Cached value at index " + i + " should be index * 10");
            }
        }
    }

    @Test
    public void testLargeGapForwardEvictionDoesNotCorruptRange() {
        // 测试缺陷案例：当存在较大的间隙时，需要移除的条目数量比实际缓存的数量更多。firstCachedIndex 的值被计算得到的 evictCount
        // 所替代，而不是根据实际移除的条目数量来确定，这导致了范围的不准确。
        CachedBuffer<Integer> buffer = CachedBuffer.of(5);

        // 索引 0、1、2 处的缓存值（共 3 个条目，容量为 5）必须正确。
        buffer.put(0, 1000);
        buffer.put(1, 1001);
        buffer.put(2, 1002);

        assertEquals(0, buffer.getFirstCachedIndex());
        assertEquals(2, buffer.getHighestResultIndex());

        // 验证初始值
        assertEquals(Integer.valueOf(1000), buffer.get(0));
        assertEquals(Integer.valueOf(1001), buffer.get(1));
        assertEquals(Integer.valueOf(1002), buffer.get(2));

        // 现在将其存储在索引 100 处——这是一个较大的跳跃。
        // newSize = (highestResultIndex - firstCachedIndex + 1) + 差距
        // = (2 - 0 + 1) + (100 - 2) = 3 + 98 = 101
        // evictCount = 101 - 5 = 96
        // 但我们只有 3 个缓存记录（0, 1, 2）！
        // 循环应只清除 3 个条目，而不是将 firstCachedIndex 向前推进 96。
        buffer.put(100, 2000);

        // 存储后，范围应有效：
        // - highestResultIndex 应为 100
        assertEquals(100, buffer.getHighestResultIndex());

        // 关键断言：当由于巨大差异需要清除所有现有开仓时，firstCachedIndex 应被设置为新的索引值（100），而不是通过将 evictCount
        // 加到旧的 firstCachedIndex 上得到的错误值。
        // 错误：firstCachedIndex 应为 96（0 + 96），而不是 100
        assertEquals(100, buffer.getFirstCachedIndex(),
                "When all entries are evicted by large gap, firstCachedIndex should equal new index");

        // 存储的值应正确
        assertEquals(Integer.valueOf(2000), buffer.get(100));

        // 如果“幻影”区间存在的话，那么指数应该不会返回相应的值。
        Integer val96 = buffer.get(96);
        Integer val97 = buffer.get(97);
        Integer val98 = buffer.get(98);
        Integer val99 = buffer.get(99);

        // 所有这些都应该为 null——它们从未被存储过。
        assertNull(val96, "Index 96 was never stored, must be null");
        assertNull(val97, "Index 97 was never stored, must be null");
        assertNull(val98, "Index 98 was never stored, must be null");
        assertNull(val99, "Index 99 was never stored, must be null");

        // 同时，确认旧指标索引已正确清除。
        assertNull(buffer.get(0), "Index 0 should be evicted");
        assertNull(buffer.get(1), "Index 1 should be evicted");
        assertNull(buffer.get(2), "Index 2 should be evicted");
    }

    @Test
    public void testLargeGapForwardEvictionPreservesInvariant() {
        // 附加测试：验证该属性是否保持不变
        // highestResultIndex - firstCachedIndex + 1 <= 容量
        CachedBuffer<Integer> buffer = CachedBuffer.of(10);

        // 缓存 5 个值
        for (int i = 0; i < 5; i++) {
            buffer.put(i, i * 100);
        }

        assertEquals(0, buffer.getFirstCachedIndex());
        assertEquals(4, buffer.getHighestResultIndex());

        // 跳转到索引 1000
        buffer.put(1000, 9999);

        int first = buffer.getFirstCachedIndex();
        int highest = buffer.getHighestResultIndex();
        int rangeSize = highest - first + 1;

        // 该不变量必须满足：rangeSize <= 容量(10)
        assertTrue(rangeSize <= 10, "Range size (" + rangeSize + ") must be <= capacity (10)");

        // 新值应该可以检索到
        assertEquals(Integer.valueOf(9999), buffer.get(1000));
    }

    @Test
    void backwardJumpPastCapacityStartsAtTheInsertedBar() {
        CachedBuffer<Integer> buffer = CachedBuffer.of(5);
        buffer.put(100, 1000);
        buffer.put(101, 1001);

        buffer.put(10, 2000);

        assertEquals(Integer.valueOf(2000), buffer.get(10));
        assertEquals(10, buffer.getHighestResultIndex());
        assertNull(buffer.get(100));
        assertNull(buffer.get(101));
    }

    @Test
    public void testOptimisticReadWithBufferGrowth() throws InterruptedException {
        // 测试这种乐观的读取方式在缓冲区增长时是否能够正确工作。
        // 这验证了使用 localBuffer.length（而非 capacity）进行槽位计算是正确的，因为这与我们实际读取的缓冲区内容相匹配。
        CachedBuffer<Integer> buffer = CachedBuffer.of(Integer.MAX_VALUE); // 无边界。
        int readers = 4;
        int writers = 2;
        int iterations = 2000;
        AtomicInteger incorrectReads = new AtomicInteger(0);
        AtomicInteger maxIndex = new AtomicInteger(0);

        ExecutorService executor = Executors.newFixedThreadPool(readers + writers);
        CountDownLatch ready = new CountDownLatch(readers + writers);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(readers + writers);

        // 写入器线程通过以递增的索引进行写入来扩展缓冲区
        for (int w = 0; w < writers; w++) {
            final int writerId = w;
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    for (int i = 0; i < iterations; i++) {
                        // 将索引值逐步增加至触发缓冲区的增长。
                        int index = writerId * iterations + i;
                        buffer.put(index, index); // 将存储索引作为值进行验证
                        maxIndex.updateAndGet(current -> Math.max(current, index));
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        // 阅读器会验证数值是否正确（当存在时，使用 value == index）
        for (int r = 0; r < readers; r++) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    for (int i = 0; i < iterations * 2; i++) {
                        int index = i % (maxIndex.get() + 1);
                        Integer value = buffer.get(index);
                        // 值应为 null（尚未写入或已驱逐）或等于索引。
                        if (value != null && !value.equals(index)) {
                            incorrectReads.incrementAndGet();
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
        assertTrue(done.await(60, TimeUnit.SECONDS), "Buffer growth read test did not complete in time");
        executor.shutdownNow();

        assertEquals(0, incorrectReads.get(), "No incorrect reads should occur during buffer growth");
    }

    @Test
    public void testOptimisticReadCorrectnessUnderContention() throws InterruptedException {
        // 测试这种乐观的读取方式在写争用情况下是否永远不会返回错误值。
        // 较低的迭代次数足以验证正确性，而无需长时间的运行时间。
        CachedBuffer<Integer> buffer = CachedBuffer.of(1000);
        int readers = 4;
        int writers = 2;
        int iterations = 1000;
        AtomicInteger incorrectReads = new AtomicInteger(0);

        // 用已知值预先填充
        for (int i = 0; i < 1000; i++) {
            buffer.put(i, i);
        }

        ExecutorService executor = Executors.newFixedThreadPool(readers + writers);
        CountDownLatch ready = new CountDownLatch(readers + writers);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(readers + writers);

        // 读者提供的数据已验证数值正确
        for (int r = 0; r < readers; r++) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    for (int i = 0; i < iterations; i++) {
                        int index = i % 1000;
                        Integer value = buffer.get(index);
                        // 值应为 null（已移除）或等于索引
                        if (value != null && !value.equals(index)) {
                            incorrectReads.incrementAndGet();
                        }
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        // Writer 线程无效，需要重新计算
        for (int w = 0; w < writers; w++) {
            final int writerId = w;
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    for (int i = 0; i < iterations / 10; i++) {
                        int index = (writerId * 100 + i) % 1000;
                        buffer.invalidateFrom(index);
                        buffer.put(index, index);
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
        assertTrue(done.await(60, TimeUnit.SECONDS), "Optimistic read test did not complete in time");
        executor.shutdownNow();

        assertEquals(0, incorrectReads.get(), "No incorrect reads should occur under contention");
    }

    @Test
    public void testReadOnlyQueriesInsideWriteLockReturnOwnStateWithoutDeadlock() {
        // 一个递归的 calculate()
        // 函数会在其线程持有写锁（奇数标记）的情况下运行。所有只读查询必须能够在不导致死锁且不会离开已锁定的写锁区域的情况下完成执行。
        CachedBuffer<Integer> buffer = CachedBuffer.of(1000);
        for (int i = 0; i < 10; i++) {
            buffer.put(i, i * 10);
        }
        long stampBefore = buffer.getWriteStamp();
        List<String> failures = new ArrayList<>();

        buffer.prefillUntil(10, 13, i -> {
            if ((buffer.getWriteStamp() & 1L) == 0L) {
                failures.add("stamp should be odd while prefilling " + i);
            }
            if (!buffer.isCached(i - 1) || !Integer.valueOf((i - 1) * 10).equals(buffer.get(i - 1))) {
                failures.add("previous value must be visible to the writer at " + i);
            }
            if (buffer.isCached(i)) {
                failures.add("index " + i + " must not be cached before it is stored");
            }
            if (buffer.getOrElse(i, () -> -1) != -1) {
                failures.add("getOrElse must report a miss at " + i);
            }
            if (buffer.getFirstCachedIndex() != 0 || buffer.getHighestResultIndex() != i - 1) {
                failures.add("range must be [0, " + (i - 1) + "] at " + i);
            }
            if (buffer.recursivePrefillStart(0, i) != i || buffer.recursivePrefillStart(0, i - 1) != i - 1) {
                failures.add("recursivePrefillStart must resume at the miss " + i);
            }
            if (!buffer.isInRange(i - 1) || buffer.isInRange(i) || buffer.getCapacity() < i) {
                failures.add("range/capacity queries inconsistent at " + i);
            }
            // 通过 getOrCompute 进行的嵌套交易，不得重新计算
            Integer previous = buffer.getOrCompute(i - 1, x -> {
                failures.add("cached predecessor recomputed at " + x);
                return -1;
            });
            if (!Integer.valueOf((i - 1) * 10).equals(previous)) {
                failures.add("nested getOrCompute returned " + previous + " at " + i);
            }
            return i * 10;
        });

        assertEquals(List.of(), failures);
        assertFalse(buffer.isWriteLockedByCurrentThread());
        assertEquals(stampBefore + 2L, buffer.getWriteStamp(), "only the outermost write section flips the stamp");
        assertEquals(12, buffer.getHighestResultIndex());
        assertEquals(Integer.valueOf(120), buffer.get(12));
    }

    @Test
    public void testReadOnlyQueriesWaitForActiveWriterOnOtherThread() throws Exception {
        // 当另一个线程持有写锁时，乐观路径必须无法验证。每个查询都是其自身读取器的第一次也是唯一的一次调用，因此每个查询本身必须先挂起读锁，然后观察写入器所发布的状态。
        Map<String, Function<CachedBuffer<Integer>, Object>> queries = new LinkedHashMap<>();
        queries.put("isCached", buffer -> buffer.isCached(1));
        queries.put("get", buffer -> buffer.get(1));
        queries.put("getOrElse", buffer -> buffer.getOrElse(1, () -> -1));
        queries.put("getOrCompute", buffer -> buffer.getOrCompute(1, i -> -1));
        queries.put("getHighestResultIndex", CachedBuffer::getHighestResultIndex);
        queries.put("getFirstCachedIndex", CachedBuffer::getFirstCachedIndex);
        queries.put("isInRange", buffer -> buffer.isInRange(1));
        queries.put("getCapacity", CachedBuffer::getCapacity);
        queries.put("recursivePrefillStart", buffer -> buffer.recursivePrefillStart(0, 1));
        Map<String, Object> expected = Map.of("isCached", true, "get", 42, "getOrElse", 42, "getOrCompute", 42,
                "getHighestResultIndex", 1, "getFirstCachedIndex", 0, "isInRange", true, "getCapacity", 512,
                "recursivePrefillStart", 1);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (Map.Entry<String, Function<CachedBuffer<Integer>, Object>> query : queries.entrySet()) {
                CachedBuffer<Integer> buffer = CachedBuffer.of(1000);
                buffer.put(0, 0);
                CountDownLatch writerInside = new CountDownLatch(1);
                CountDownLatch releaseWriter = new CountDownLatch(1);
                try {
                    Future<Integer> writer = executor.submit(() -> buffer.getOrCompute(1, i -> {
                        writerInside.countDown();
                        try {
                            // 没有自己的超时限制：协调器会限制观察操作的执行时间，而最终阻塞操作会释放 writer 的资源。
                            releaseWriter.await();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        return 42;
                    }));
                    assertTrue(writerInside.await(10, TimeUnit.SECONDS));

                    AtomicReference<Thread> readerThread = new AtomicReference<>();
                    CompletableFuture<Object> reader = CompletableFuture.supplyAsync(() -> {
                        readerThread.set(Thread.currentThread());
                        return query.getValue().apply(buffer);
                    }, executor);
                    // 等待直到读取器停留在锁上，而不是处于睡眠状态。
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                    while (readerThread.get() == null || readerThread.get().getState() != Thread.State.WAITING) {
                        assertTrue(System.nanoTime() < deadline,
                                query.getKey() + " did not block on the active writer");
                        Thread.onSpinWait();
                    }
                    assertFalse(reader.isDone(),
                            query.getKey() + " completed while another thread held the write lock");

                    releaseWriter.countDown();
                    assertEquals(Integer.valueOf(42), writer.get(10, TimeUnit.SECONDS));
                    assertEquals(expected.get(query.getKey()), reader.get(10, TimeUnit.SECONDS), query.getKey());
                } finally {
                    releaseWriter.countDown();
                }
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    public void testOptimisticReadsNeverObserveTornRingState() throws Exception {
        // 一位作家不断进行着各种操作：复制、截断、压缩、缩小以及清理一个小型数组。该数组会重新分配底层数组，并移动逻辑范围。读者仅使用乐观查询路径，并检查不变量，即确保被撕裂的快照（旧数组与新边界，或反之）会导致错误：对于索引i
        // 所读取的值，必须就是存储在该索引处的值。
        CachedBuffer<Integer> buffer = CachedBuffer.of(64);
        int readers = 4;
        AtomicBoolean stop = new AtomicBoolean();
        // 统计已完成的写入者突变。读取器也会存储值（即它们的 getOrCompute
        // 未命中情况），因此只有这个计数器，而不是写入标记，能够表明在读取器的查询过程中，写入者本身对环进行了突变。
        AtomicLong writerMutations = new AtomicLong();
        AtomicReference<String> violation = new AtomicReference<>();
        // 作者只在每个读者完成一次探测后开始变异，然后持续变异（有界变异），直到每个读者都至少有一个乐观查询，且作者在该查询前后的样本之间完成了一次变异。因此，如果读者与作者之间的变异没有重叠，那么测试就无法通过。
        CountDownLatch readersProbing = new CountDownLatch(readers);
        CountDownLatch readersProbedDuringMutation = new CountDownLatch(readers);
        ExecutorService executor = Executors.newFixedThreadPool(readers + 1);
        try {
            List<Future<?>> futures = new ArrayList<>();
            futures.add(executor.submit(() -> {
                assertTrue(readersProbing.await(10, TimeUnit.SECONDS), "readers did not start probing");
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                int next = 0;
                for (int round = 0; (round < 30_000 || readersProbedDuringMutation.getCount() > 0)
                        && violation.get() == null; round++) {
                    // 仅绑定了用于缺失探测的等待时间；定时的 Future#get 调用绑定了固定的轮次
                    assertTrue(readersProbedDuringMutation.getCount() == 0 || System.nanoTime() < deadline,
                            "readers did not probe during mutation");
                    for (int k = 0; k < 40; k++) {
                        buffer.put(next, next);
                        writerMutations.incrementAndGet();
                        next++;
                    }
                    switch (round % 5) {
                    case 0 -> buffer.invalidateFrom(next - 7);
                    case 1 -> buffer.synchronize(Math.max(0, next - 20), 16, -1);
                    case 2 -> buffer.synchronize(Math.max(0, next - 30), 64, next - 3);
                    case 3 -> {
                        int backward = Math.max(0, buffer.getFirstCachedIndex() - 1);
                        buffer.put(backward, backward);
                    }
                    default -> {
                        buffer.clear();
                        next += 17;
                    }
                    }
                    writerMutations.incrementAndGet();
                    next = buffer.getHighestResultIndex() + 1 > 0 ? buffer.getHighestResultIndex() + 1 : next;
                }
                stop.set(true);
                return null;
            }));
            for (int r = 0; r < readers; r++) {
                futures.add(executor.submit(() -> {
                    long probes = 0;
                    boolean probedDuringMutation = false;
                    while (!stop.get() && violation.get() == null) {
                        // 每个查询都会单独进行验证；两个连续的查询可能会同时出现在一个写入操作中，因此只会在每次调用时检查不变性。
                        int highest = buffer.getHighestResultIndex();
                        if (highest < -1 || buffer.getFirstCachedIndex() < -1) {
                            violation.compareAndSet(null, "negative range bound below -1");
                        }
                        int probe = highest < 0 ? (int) (probes % 100) : Math.max(0, highest - (int) (probes % 80));
                        // 这个重叠样本与这个乐观查询相吻合：一个已计数的探针在该单一查询的窗口内完成了写入操作。
                        long mutationsBefore = writerMutations.get();
                        Integer value = buffer.get(probe);
                        boolean overlapped = writerMutations.get() != mutationsBefore;
                        if (value != null && value != probe) {
                            violation.compareAndSet(null, "get(" + probe + ") returned " + value);
                        }
                        // 一个独特的备用方案能够与成功交易区分开来。
                        Integer orElse = buffer.getOrElse(probe, () -> -1 - probe);
                        if (orElse == null || (orElse != probe && orElse != -1 - probe)) {
                            violation.compareAndSet(null, "getOrElse(" + probe + ") returned " + orElse);
                        }
                        int start = buffer.recursivePrefillStart(0, probe);
                        if (start < 0 || start > probe) {
                            violation.compareAndSet(null, "recursivePrefillStart(0, " + probe + ") = " + start);
                        }
                        buffer.isCached(probe);
                        buffer.isInRange(probe);
                        if (probes++ == 0) {
                            readersProbing.countDown();
                        }
                        if (overlapped && !probedDuringMutation) {
                            probedDuringMutation = true;
                            readersProbedDuringMutation.countDown();
                        }
                        // getOrCompute 可能会自行存储缺失值；读取器存储的数据不会被视为重叠，因为样本只读取写入器的计数器。
                        Integer computed = buffer.getOrCompute(probe, i -> i);
                        if (computed == null || computed != probe) {
                            violation.compareAndSet(null, "getOrCompute(" + probe + ") returned " + computed);
                        }
                    }
                    if (violation.get() != null) {
                        // 提前离开，因为一名读者发现存在违规行为：应释放作者，而不是让程序超时等待。
                        if (probes == 0) {
                            readersProbing.countDown();
                        }
                        if (!probedDuringMutation) {
                            readersProbedDuringMutation.countDown();
                        }
                    }
                }));
            }
            for (Future<?> future : futures) {
                try {
                    future.get(60, TimeUnit.SECONDS);
                } catch (ExecutionException e) {
                    // 报告所观察到的违规行为，而非其连锁效应导致的失败。
                    assertNull(violation.get());
                    throw e;
                }
            }
        } finally {
            stop.set(true);
            executor.shutdownNow();
        }
        assertNull(violation.get());
        assertEquals(0L, readersProbedDuringMutation.getCount(), "every reader must probe while the ring mutates");
        assertEquals(0L, buffer.getWriteStamp() & 1L);
    }

    @Test
    public void testOptimisticReadsNeverMissRetainedEntriesDuringResize() throws Exception {
        // 索引从 1024 到 1123
        // 在整个过程中都被缓存：写入者将环形缓冲区的大小扩大超过其初始容量（多次重新分配），然后截断到保留的范围，接着缩小环形缓冲区的大小，最后再次提高上限。保留的索引在不同的环形缓冲区宽度下映射到不同的槽位（例如，索引
        // 1024 在宽度为 520 的环形缓冲区中对应到槽位 504）。因此，将数组与错误的索引配对会导致问题。
        // 错误的结果不会轻易被忽视。由于撕裂或损坏的乐观读取而导致的误判，可能会表现为一个明显不同的回退值，或者需要重新计算。
        int base = 1024;
        int retained = 100;
        CachedBuffer<Integer> buffer = CachedBuffer.of(1_000_000);
        for (int i = base; i < base + retained; i++) {
            buffer.put(i, i);
        }
        int readers = 4;
        AtomicBoolean stop = new AtomicBoolean();
        AtomicReference<String> violation = new AtomicReference<>();
        // 作者只在每个读者完成一次探测后开始变异，然后持续变异（有限制地），直到每个读者都进行了一次乐观查询，且写操作在查询前后样本之间的时间戳有所变化。因此，如果读者从未与写操作产生重叠，则测试无法通过。
        CountDownLatch readersProbing = new CountDownLatch(readers);
        CountDownLatch readersProbedDuringMutation = new CountDownLatch(readers);
        ExecutorService executor = Executors.newFixedThreadPool(readers + 1);
        try {
            List<Future<?>> futures = new ArrayList<>();
            futures.add(executor.submit(() -> {
                assertTrue(readersProbing.await(10, TimeUnit.SECONDS), "readers did not start probing");
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                for (int round = 0; (round < 300 || readersProbedDuringMutation.getCount() > 0)
                        && violation.get() == null; round++) {
                    // 仅绑定了用于缺失探测的等待时间；定时的 Future#get 调用绑定了固定的轮次
                    assertTrue(readersProbedDuringMutation.getCount() == 0 || System.nanoTime() < deadline,
                            "readers did not probe during mutation");
                    for (int i = base + retained; i < base + 3_000; i++) {
                        buffer.put(i, i);
                    }
                    buffer.synchronize(0, 1_000_000, base + retained);
                    buffer.synchronize(0, 520, -1);
                    buffer.synchronize(0, 1_000_000, -1);
                }
                stop.set(true);
                return null;
            }));
            for (int r = 0; r < readers; r++) {
                int offset = r;
                futures.add(executor.submit(() -> {
                    long probes = 0;
                    boolean probedDuringMutation = false;
                    while (!stop.get() && violation.get() == null) {
                        int probe = base + (int) ((probes * 7 + offset) % retained);
                        // 重叠的样本将这一乐观查询排除在外。
                        long stampBefore = buffer.getWriteStamp();
                        Integer orElse = buffer.getOrElse(probe, () -> -1);
                        boolean overlapped = buffer.getWriteStamp() != stampBefore;
                        if (orElse == null || orElse != probe) {
                            violation.compareAndSet(null, "getOrElse(" + probe + ") returned " + orElse);
                        }
                        Integer value = buffer.get(probe);
                        if (value == null || value != probe) {
                            violation.compareAndSet(null, "get(" + probe + ") returned " + value);
                        }
                        if (!buffer.isCached(probe) || !buffer.isInRange(probe)) {
                            violation.compareAndSet(null, "retained index " + probe + " reported as missing");
                        }
                        Integer computed = buffer.getOrCompute(probe, i -> -2);
                        if (computed == null || computed != probe) {
                            violation.compareAndSet(null, "getOrCompute(" + probe + ") returned " + computed);
                        }
                        if (buffer.recursivePrefillStart(base, probe) != probe) {
                            violation.compareAndSet(null,
                                    "recursivePrefillStart(" + base + ", " + probe + ") did not hit");
                        }
                        if (buffer.getFirstCachedIndex() != base) {
                            violation.compareAndSet(null, "first cached index moved off " + base);
                        }
                        if (probes++ == 0) {
                            readersProbing.countDown();
                        }
                        if (overlapped && !probedDuringMutation) {
                            probedDuringMutation = true;
                            readersProbedDuringMutation.countDown();
                        }
                    }
                    if (violation.get() != null) {
                        // 提前离开，因为一名读者发现存在违规行为：应释放作者，而不是让程序超时等待。
                        if (probes == 0) {
                            readersProbing.countDown();
                        }
                        if (!probedDuringMutation) {
                            readersProbedDuringMutation.countDown();
                        }
                    }
                }));
            }
            for (Future<?> future : futures) {
                try {
                    future.get(60, TimeUnit.SECONDS);
                } catch (ExecutionException e) {
                    // 报告所观察到的违规行为，而非其连锁效应导致的失败。
                    assertNull(violation.get());
                    throw e;
                }
            }
        } finally {
            stop.set(true);
            executor.shutdownNow();
        }
        assertNull(violation.get());
        assertEquals(0L, readersProbedDuringMutation.getCount(), "every reader must probe while the ring resizes");
        assertEquals(Integer.valueOf(base + retained - 1), buffer.get(base + retained - 1));
    }
}
