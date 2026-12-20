/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import java.lang.invoke.VarHandle;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;

/**
 * 支持环形缓冲器支持的缓存机制，用于指标值的存储，具有O(1)的淘汰性能，并且采用读取优化的锁定机制。
 *
 * <p>
 * 这个类使用动态大小的循环缓冲区来管理缓存的指标结果。它跟踪 {@code firstCachedIndex} 和
 * {@code highestResultIndex}，以高效地将序列索引映射到缓冲区槽位。
 * 当缓冲区满时，最旧的记录会通过推进逻辑范围在O(1)时间内被清除。
 *
 * <p>
 * 线程安全是通过 {@link ReentrantReadWriteLock}
 * 实现的，同时对于每个只读查询（缓存命中、{@link #isCached(int)}、范围边界和
 * {@link #recursivePrefillStart}），都采用了一种乐观的、无锁的快速路径。 在验证 {@code writeStamp}
 * 序列计数器后，只有在验证失败的情况下，即当写入者处于活动状态或写入操作与乐观读取重叠时，才会回退到读取锁。如果某个线程已经持有写入锁（例如在预填充或缓存未命中时运行的递归
 * {@code calculate()}），则该线程可以直接进行读取，因为其他线程无法修改缓冲区。 缓存未命中会导致无效化获取写锁。
 * 这种可重入性使得递归指标能够安全地从 calculate() 内部调用 getValue()，而不会出现死锁的情况。
 *
 * <h2>内存使用量</h2>
 * <p>
 * 每个 {@code CachedBuffer} 分配一个 {@code Object[]} 数组：
 * <ul>
 * <li><strong>有限序列</strong> (maximumBarCount 设置)：初始容量最多为 512，并缓慢增长至
 * {@code maximumBarCount} 与 1,000,000 之间的较小值。</li>
 * <li><strong>Unbounded 系列</strong>：初始容量为 512，根据需要可扩展到 1,000,000。</li>
 * </ul>
 *
 * <p>
 * 在具有许多指标的大型无界序列中，内存使用量可能会非常显著。考虑在序列上设置 {@code maximumBarCount}
 * 以限制内存消耗，特别是在实时交易场景中，只有最近的 K 线才是相关的。
 *
 * <h2>空值处理</h2>
 * <p>
 * 此缓存能够正确地区分“未计算”和“计算结果为空”的情况，使用的是内部哨兵对象。然而，{@link #get(int)} 方法在两种情况下都会返回
 * {@code null}。使用 {@link #isCached(int)} 可以明确检查一个索引是否有缓存值（包括缓存的空值）。
 *
 * @param <T> 缓存值的类型
 *
 * @since 0.22.0
 */
class CachedBuffer<T> {

    /** 当 maximumBarCount 无界时，默认容量。 */
    private static final int DEFAULT_UNBOUNDED_CAPACITY = 512;

    /** 设定了最大合理容量，以防止过度内存使用。 */
    private static final int MAX_CAPACITY = 1_000_000;

    /**
     * 用于表示缓存中“未计算”的 Sentinel 对象。这允许将空值正确缓存，因为对于某些指标来说，空值是一个合法的返回值。
     */
    private static final Object NOT_COMPUTED = new Object();

    /**
     * 用于表示缓存中的空值的哨兵对象。这区分了“未计算”和“已计算但为空”的情况。
     */
    private static final Object NULL_VALUE = new Object();

    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock(false);

    /**
     * 用于乐观读取的标记。
     *
     * <p>
     * 这是一个<em>序列计数器</em>（采用 seqlock
     * 风格），用于验证无锁缓存命中。在进入<em>外部最外层</em>写锁区域时，写入操作会将其从偶数-&gt;奇数状态切换为奇数-&gt;偶数状态；当受保护状态再次稳定时，该计数器会恢复其原始状态。
     *
     * <p>
     * 重要提示：在仍然保持最外层的写锁为</em>的情况下，会在 {@code unlock()} 之前执行奇数-偶数转换操作，即&gt;到<em>的转换。
     * 这确保了每个成功获得写锁的写入者都只会看到一次相同的标记（防止连续的写入者始终带有相同的标记）。
     *
     * <p>
     * 读者在无需锁定的情况下推测性地读取缓存数据，并通过检查标记是否未改变来验证读取结果的正确性。
     */
    private final AtomicLong writeStamp = new AtomicLong();

    /**
     * 用于存储缓存值的环形缓冲区。使用 {@link #NOT_COMPUTED} 表示“未计算”，从而能够正确缓存空值。
     */
    private Object[] buffer;

    /** 当前分配的缓冲区容量。 */
    private int capacity;

    /** 当前缓存容量上限由 series.getMaximumBarCount()决定。 */
    private int maximumCapacity;

    /** 第一个（最旧的）缓存值的分级索引。 */
    private int firstCachedIndex = -1;

    /** 最后一个缓存值的系列索引。 */
    private int highestResultIndex = -1;

    /**
     * 创建新的缓存缓冲区
     *
     * @param maximumBarCount 该序列的最大 K 线数量，或者对于无限制的情况为 {@code Integer.MAX_VALUE}。
     * @return 一个新的空白缓冲区
     * @throws IllegalArgumentException 当 {@code maximumBarCount} 不是严格正数时
     */
    static <T> CachedBuffer<T> of(int maximumBarCount) {
        return new CachedBuffer<>(effectiveMaximumCapacity(maximumBarCount));
    }

    /**
     * 创建了一个具有验证过的容量上限的新缓存缓冲区。
     *
     * @param maximumCapacity 有效容量上限，严格为正值
     */
    private CachedBuffer(int maximumCapacity) {
        this.maximumCapacity = maximumCapacity;
        this.capacity = Math.min(DEFAULT_UNBOUNDED_CAPACITY, this.maximumCapacity);
        this.buffer = new Object[capacity];
    }

    /**
     * 获取缓存值，必要时进行计算。
     *
     * @param index      序列索引
     * @param calculator 计算值的函数，如果未缓存则进行计算
     * @return 缓存或计算的值
     */
    T getOrCompute(int index, IntFunction<T> calculator) {
        return getOrCompute(index, calculator, null);
    }

    T getOrCompute(int index, IntFunction<T> calculator, IntConsumer onComputedIndex) {
        // 对于缓存命中，采用乐观快速路径（无锁机制）。
        long stampBefore = writeStamp.get();
        Object cached = readAtOptimistic(index);
        if (cached != NOT_COMPUTED) {
            if (cached == NULL_VALUE) {
                return null;
            }
            @SuppressWarnings("unchecked")
            T result = (T) cached;
            return result;
        }

        boolean bufferUnchangedSinceAttempt = stampBefore == writeStamp.get() && (stampBefore & 1L) == 0L;
        if (!bufferUnchangedSinceAttempt) {
            // 一位作者处于活跃状态：在“已读”锁定下重新阅读，或者当此线程属于该作者时直接进行重新阅读（在预填充中的递归调用 calculate()）。
            cached = readAtLocked(index);
            if (cached != NOT_COMPUTED) {
                if (cached == NULL_VALUE) {
                    return null;
                }
                @SuppressWarnings("unchecked")
                T result = (T) cached;
                return result;
            }
        }
        // 否则，自乐观尝试以来没有编写者修改过缓冲区，因此该槽位仍然未计算：跳过多余的读取锁定检查，直接进行计算-写入锁定操作。

        // 女士：计算写入锁（可重入，适用于递归指标）
        lock.writeLock().lock();
        onWriteLockAcquired();
        try {
            cached = readAtUnlocked(index);
            if (cached == NOT_COMPUTED) {
                T result = calculator.apply(index);
                store(index, result);
                if (onComputedIndex != null) {
                    onComputedIndex.accept(index);
                }
                return result;
            }
            if (cached == NULL_VALUE) {
                return null;
            }
            @SuppressWarnings("unchecked")
            T result = (T) cached;
            return result;
        } finally {
            onBeforeWriteLockReleased();
            lock.writeLock().unlock();
        }
    }

    /**
     * 如果缺失，则获取缓存值，无需进行计算。
     *
     * <p>
     * <strong>重要：</strong> 该方法在“未缓存”和“缓存为空”的情况下都会返回
     * {@code null}。为了区分这两种情况，请在调用此方法之前使用 {@link #isCached(int)}。
     *
     * @param index 序列索引
     * @return 缓存值，或者如果未缓存或缓存值为 null，则为空
     * @see #isCached(int)
     */
    T get(int index) {
        Object cached = readAt(index);
        if (cached == NOT_COMPUTED) {
            return null;
        }
        if (cached == NULL_VALUE) {
            return null;
        }
        @SuppressWarnings("unchecked")
        T result = (T) cached;
        return result;
    }

    /**
     * 获取缓存的值，或者当索引未缓存时，返回 {@code ifMissing} 的结果。查找操作是单次验证的读取，因此并发淘汰机制不会将缓存条目转换为
     * {@code null} 结果。{@code ifMissing}
     * 操作在查找之后执行，此时缓冲区的读锁尚未锁定；当调用者已经持有写锁时，该操作仍然在写锁下执行（即递归的 {@code calculate()}）。
     *
     * @param index     序列索引
     * @param ifMissing 在索引未缓存时提供该值
     * @return 缓存的值（可能是缓存的 {@code null}），或提供的值
     */
    T getOrElse(int index, Supplier<? extends T> ifMissing) {
        Object cached = readAt(index);
        if (cached == NOT_COMPUTED) {
            return ifMissing.get();
        }
        if (cached == NULL_VALUE) {
            return null;
        }
        @SuppressWarnings("unchecked")
        T result = (T) cached;
        return result;
    }

    /**
     * 检查指定索引的值是否已被缓存。
     *
     * <p>
     * 如果索引在缓存中有计算值，该方法会返回 {@code true}，包括该值等于 {@code null} 的情况。使用此方法来区分“未计算”和“计算为
     * null”的情况。
     *
     * @param index 序列索引
     * @return {@code true}：如果索引具有缓存值（包括缓存的 null 值），{@code false}：如果未计算或超出范围。
     * @see #get(int)
     */
    boolean isCached(int index) {
        return readAt(index) != NOT_COMPUTED;
    }

    /**
     * 将值存储到缓存中
     *
     * @param index 序列索引
     * @param value 要存储的值
     */
    void put(int index, T value) {
        lock.writeLock().lock();
        try {
            onWriteLockAcquired();
            try {
                store(index, value);
            } finally {
                onBeforeWriteLockReleased();
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * 填充目标索引范围内（但不包含该索引）的缺失值。
     *
     * <p>
     * 通常从已缓存的最大索引之后开始向前填充。若窗口前移使前缀失效而后缀仍保留，调用方可以从 {@code firstCachedIndex}
     * 之前开始补齐缺失的前缀，无需重算已有值。向后读取也可能在缓存范围内留下未计算的空位。 填充时从第一个缺失的索引继续，不能假设已缓存的值连续。
     *
     * @param startIndex  开始填充的索引
     * @param targetIndex 目标索引（不含）
     * @param calculator  用于计算数值的函数
     */
    void prefillUntil(int startIndex, int targetIndex, IntFunction<T> calculator) {
        lock.writeLock().lock();
        try {
            onWriteLockAcquired();
            try {
                int fillStart = startIndex;
                if (firstCachedIndex >= 0 && startIndex >= firstCachedIndex) {
                    fillStart = highestResultIndex == Integer.MAX_VALUE ? Integer.MAX_VALUE
                            : Math.max(startIndex, highestResultIndex + 1);
                    int scanEnd = highestResultIndex == Integer.MAX_VALUE ? targetIndex
                            : (int) Math.min((long) targetIndex, (long) highestResultIndex + 1L);
                    for (int i = startIndex; i < scanEnd; i++) {
                        if (readAtUnlocked(i) == NOT_COMPUTED) {
                            fillStart = i;
                            break;
                        }
                    }
                }
                for (int i = fillStart; i < targetIndex; i++) {
                    if (readAtUnlocked(i) == NOT_COMPUTED) {
                        T value = calculator.apply(i);
                        store(i, value);
                    }
                }
            } finally {
                onBeforeWriteLockReleased();
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * 找到需要重新开始递归计算的位置。反向读取既可以降低缓存的上限，也会在表示范围内留下未计算过的空白区域。
     *
     * @param firstRetainedIndex 第一个可用的系列索引
     * @param targetIndex        请求的序列索引
     * @return 第一个需要预填充的索引，或者对于缓存命中的 {@code targetIndex}
     */
    int recursivePrefillStart(int firstRetainedIndex, int targetIndex) {
        long stamp = writeStamp.get();
        if ((stamp & 1L) == 0L) {
            Object[] ringBuffer = buffer;
            int first = firstCachedIndex;
            int highest = highestResultIndex;
            // 稳定的范围永远不会超过环的宽度。更宽的范围只能是一个损坏的快照：跳过该区域扫描，否则在验证过程中会遍历整个虚假的跨度，最终导致验证失败。
            if ((long) highest - first + 1L <= ringBuffer.length) {
                int result = recursivePrefillStart(ringBuffer, first, highest, firstRetainedIndex, targetIndex);
                if (validate(stamp)) {
                    return result;
                }
            }
        }
        if (lock.isWriteLockedByCurrentThread()) {
            return recursivePrefillStart(buffer, firstCachedIndex, highestResultIndex, firstRetainedIndex, targetIndex);
        }
        lock.readLock().lock();
        try {
            return recursivePrefillStart(buffer, firstCachedIndex, highestResultIndex, firstRetainedIndex, targetIndex);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * 根据环形缓冲区的一次状态快照计算
     * {@link #recursivePrefillStart(int, int)}。乐观读取可能得到不一致的快照，调用方仅在写入戳验证通过时保留结果。槽位使用
     * {@code ringBuffer.length} 映射，在所有稳定状态下该值都等于
     * {@code capacity}，因此即使快照不一致，索引也不会越界。
     */
    private static int recursivePrefillStart(Object[] ringBuffer, int first, int highest, int firstRetainedIndex,
            int targetIndex) {
        if (targetIndex < first) {
            return firstRetainedIndex;
        }
        if (targetIndex > highest) {
            return Math.max(firstRetainedIndex, highest + 1);
        }
        if (readSlot(ringBuffer, first, highest, targetIndex) != NOT_COMPUTED) {
            return targetIndex;
        }
        for (int i = Math.max(firstRetainedIndex, first); i < targetIndex; i++) {
            if (readSlot(ringBuffer, first, highest, i) == NOT_COMPUTED) {
                return i;
            }
        }
        return targetIndex;
    }

    /**
     * 清除所有缓存值。
     */
    void clear() {
        lock.writeLock().lock();
        try {
            onWriteLockAcquired();
            try {
                clearInternal();
            } finally {
                onBeforeWriteLockReleased();
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * 清除指定索引（包括该索引）及之后的缓存值。
     *
     * @param index 第一个使指标失效的索引；如果结果为负数，则清除所有指标。
     */
    void invalidateFrom(int index) {
        lock.writeLock().lock();
        try {
            onWriteLockAcquired();
            try {
                if (firstCachedIndex < 0 || index > highestResultIndex) {
                    return;
                }
                if (index < 0 || index <= firstCachedIndex) {
                    clearInternal();
                    return;
                }
                highestResultIndex = index - 1;
            } finally {
                onBeforeWriteLockReleased();
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * 将逻辑范围与当前系列快照中的容量进行匹配。
     *
     * @param firstRetainedIndex 仍然可用的第一个系列索引。
     * @param maximumBarCount    当前最多保留的 K 线数量
     * @param invalidateFrom     首先更改索引以使其失效，或者当没有已发布的值发生变化时，使用 {@code -1}。
     * @return 最高缓存的索引，或为空时为 {@code -1}
     */
    int synchronize(int firstRetainedIndex, int maximumBarCount, int invalidateFrom) {
        lock.writeLock().lock();
        try {
            onWriteLockAcquired();
            try {
                maximumCapacity = effectiveMaximumCapacity(maximumBarCount);

                if (firstCachedIndex >= 0 && firstRetainedIndex > firstCachedIndex) {
                    if (firstRetainedIndex > highestResultIndex) {
                        clearInternal();
                    } else {
                        firstCachedIndex = firstRetainedIndex;
                    }
                }

                if (firstCachedIndex >= 0 && invalidateFrom >= 0 && invalidateFrom <= highestResultIndex) {
                    if (invalidateFrom <= firstCachedIndex) {
                        clearInternal();
                    } else {
                        highestResultIndex = invalidateFrom - 1;
                    }
                }

                if (firstCachedIndex >= 0) {
                    long rangeSize = (long) highestResultIndex - firstCachedIndex + 1L;
                    if (rangeSize > maximumCapacity) {
                        firstCachedIndex = highestResultIndex - maximumCapacity + 1;
                    }
                }

                if (capacity > maximumCapacity) {
                    resizeBuffer(maximumCapacity);
                }
                return highestResultIndex;
            } finally {
                onBeforeWriteLockReleased();
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * @return 最高的缓存系列索引，如果为空则设为-1
     */
    int getHighestResultIndex() {
        long stamp = writeStamp.get();
        if ((stamp & 1L) == 0L) {
            int value = highestResultIndex;
            if (validate(stamp)) {
                return value;
            }
        }
        if (lock.isWriteLockedByCurrentThread()) {
            return highestResultIndex;
        }
        lock.readLock().lock();
        try {
            return highestResultIndex;
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * @return 第一个缓存的系列索引，或为空时为正-1
     */
    int getFirstCachedIndex() {
        long stamp = writeStamp.get();
        if ((stamp & 1L) == 0L) {
            int value = firstCachedIndex;
            if (validate(stamp)) {
                return value;
            }
        }
        if (lock.isWriteLockedByCurrentThread()) {
            return firstCachedIndex;
        }
        lock.readLock().lock();
        try {
            return firstCachedIndex;
        } finally {
            lock.readLock().unlock();
        }
    }

    int getCapacity() {
        long stamp = writeStamp.get();
        if ((stamp & 1L) == 0L) {
            int value = capacity;
            if (validate(stamp)) {
                return value;
            }
        }
        if (lock.isWriteLockedByCurrentThread()) {
            return capacity;
        }
        lock.readLock().lock();
        try {
            return capacity;
        } finally {
            lock.readLock().unlock();
        }
    }

    boolean isWriteLockedByCurrentThread() {
        return lock.isWriteLockedByCurrentThread();
    }

    long getWriteStamp() {
        return writeStamp.get();
    }

    private void onWriteLockAcquired() {
        if (lock.getWriteHoldCount() == 1) {
            writeStamp.incrementAndGet();
        }
    }

    private void onBeforeWriteLockReleased() {
        if (lock.getWriteHoldCount() == 1) {
            writeStamp.incrementAndGet();
        }
    }

    /**
     * 无锁定的单次读取，已针对 {@link #writeStamp} 进行验证。
     *
     * @return 当索引未缓存或印章验证失败时，存储的值即为 {@link #NOT_COMPUTED}（调用方随后会采用锁定读取方式访问该值）
     */
    private Object readAtOptimistic(int index) {
        long stamp = writeStamp.get();
        if ((stamp & 1L) != 0L) {
            return NOT_COMPUTED;
        }
        Object value = readSlot(buffer, firstCachedIndex, highestResultIndex, index);
        if (value == NOT_COMPUTED || !validate(stamp)) {
            return NOT_COMPUTED;
        }
        return value;
    }

    /**
     * 乐观地读取一个时隙。当印章验证失败（即写者处于活动状态或写入操作与读取操作重叠）时，在读取锁下重新读取，或者当当前线程持有写锁时直接重新读取。
     *
     * @return 存储的值，{@link #NULL_VALUE} 或 {@link #NOT_COMPUTED}
     */
    private Object readAt(int index) {
        long stamp = writeStamp.get();
        if ((stamp & 1L) == 0L) {
            Object value = readSlot(buffer, firstCachedIndex, highestResultIndex, index);
            if (validate(stamp)) {
                return value;
            }
        }
        return readAtLocked(index);
    }

    /**
     * 在读写锁下读取一个槽位，或者当当前线程持有写锁时无需锁定即可读取：此时其他线程无法修改该环，而获取可重入的读写锁只会增加开销。
     */
    private Object readAtLocked(int index) {
        if (lock.isWriteLockedByCurrentThread()) {
            return readAtUnlocked(index);
        }
        lock.readLock().lock();
        try {
            return readAtUnlocked(index);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * 验证以偶数标记 {@code stamp} 开始的乐观读取。
     *
     * <p>
     * 收购围栏可以防止在重新读取印章后，环形状态中的先前读取顺序被重新排序（如 {@code StampedLock.validate}
     * 所示）。写入者会在第一次突变之前将印章翻转为奇数，在最后一次突变之后又恢复为偶数，因此，未改变的偶数印章表明没有突变影响到读取结果。
     */
    private boolean validate(long stamp) {
        VarHandle.acquireFence();
        return writeStamp.get() == stamp;
    }

    /**
     * 从环形状态的快照中读取一个槽位。使用 {@code ringBuffer.length}（而不是
     * {@code capacity}）来表示该槽位，这样即使有一个旧的缓冲区与新容量配对形成的乐观快照，也不会超出索引范围；在每个稳定状态下，这两个值都是相等的。
     */
    private static Object readSlot(Object[] ringBuffer, int first, int highest, int index) {
        if (first < 0 || index < first || index > highest) {
            return NOT_COMPUTED;
        }
        Object value = ringBuffer[index % ringBuffer.length];
        if (value == null || value == NOT_COMPUTED) {
            return NOT_COMPUTED;
        }
        return value;
    }

    /**
     * 检查某个索引是否在当前缓存的范围内。
     *
     * <p>
     * 该方法采用乐观读取方式，并在 Stamp 验证失败时（即存在活跃写入者或写入操作与读取操作冲突时）回退到读取锁状态。如果锁已经被持有，则使用
     * {@link #isInRangeUnlocked(int)} 进行内部操作。
     *
     * @param index 序列索引
     * @return 如果索引在缓存范围内，则为真（可能仍需要计算）
     */
    boolean isInRange(int index) {
        long stamp = writeStamp.get();
        if ((stamp & 1L) == 0L) {
            int first = firstCachedIndex;
            int highest = highestResultIndex;
            if (validate(stamp)) {
                return first >= 0 && index >= first && index <= highest;
            }
        }
        if (lock.isWriteLockedByCurrentThread()) {
            return isInRangeUnlocked(index);
        }
        lock.readLock().lock();
        try {
            return isInRangeUnlocked(index);
        } finally {
            lock.readLock().unlock();
        }
    }

    // --- 内部方法（调用时必须持有相应的锁） ---

    /**
     * 检查一个索引是否在当前缓存的范围内，而不需要获取锁。调用方在调用此方法之前必须持有读取锁或写入锁。
     *
     * @param index 序列索引
     * @return 如果索引在缓存范围内，则为真（可能仍需要计算）
     */
    private boolean isInRangeUnlocked(int index) {
        return firstCachedIndex >= 0 && index >= firstCachedIndex && index <= highestResultIndex;
    }

    /**
     * 从缓存中读取一个值，无需获取锁。如果索引不在范围内或尚未计算，则返回 {@link #NOT_COMPUTED}。
     *
     * @param index 序列索引
     * @return 缓存的值，如果已缓存则 NULL_VALUE，如果未计算则 NOT_COMPUTED
     */
    private Object readAtUnlocked(int index) {
        return readSlot(buffer, firstCachedIndex, highestResultIndex, index);
    }

    private void store(int index, T value) {
        // 将空值用 NULL_VALUE 哨兵标记，以区别于“未计算到”
        Object valueToStore = (value == null) ? NULL_VALUE : value;
        if (firstCachedIndex < 0) {
            // 第一个值被缓存
            firstCachedIndex = index;
            highestResultIndex = index;
            ensureCapacity(1);
            int slot = indexToSlot(index);
            buffer[slot] = valueToStore;
            return;
        }

        if (index > highestResultIndex) {
            // 向前延伸
            int previousHighestIndex = highestResultIndex;
            long requestedRangeSize = (long) index - firstCachedIndex + 1L;
            int newFirstIndex = requestedRangeSize > maximumCapacity ? index - maximumCapacity + 1 : firstCachedIndex;
            if (newFirstIndex > previousHighestIndex) {
                newFirstIndex = index;
            }
            int requiredSize = index - newFirstIndex + 1;
            ensureCapacity(requiredSize);
            clearRange(Math.max(previousHighestIndex + 1, newFirstIndex), index - 1);
            firstCachedIndex = Math.max(firstCachedIndex, newFirstIndex);
            highestResultIndex = index;
            int slot = indexToSlot(index);
            buffer[slot] = valueToStore;

        } else if (index >= firstCachedIndex) {
            // 在现有范围内；只需更新
            int slot = indexToSlot(index);
            buffer[slot] = valueToStore;

        } else {
            // 在原位置向后扩展。绝对槽位映射意味着相邻的反向读取会完全覆盖从高端被移除的槽位。
            int previousFirstIndex = firstCachedIndex;
            long requestedRangeSize = (long) highestResultIndex - index + 1L;
            int newHighestIndex = requestedRangeSize > maximumCapacity ? index + maximumCapacity - 1
                    : highestResultIndex;
            if (newHighestIndex < previousFirstIndex) {
                newHighestIndex = index;
            }
            int requiredSize = newHighestIndex - index + 1;
            ensureCapacity(requiredSize);
            clearRange(index + 1, Math.min(previousFirstIndex - 1, newHighestIndex));
            firstCachedIndex = index;
            highestResultIndex = newHighestIndex;
            int slot = indexToSlot(index);
            buffer[slot] = valueToStore;
        }
    }

    private void ensureCapacity(int requiredSize) {
        if (requiredSize > capacity) {
            growBuffer(requiredSize);
        }
    }

    private void growBuffer(int requiredSize) {
        int newCapacity = (int) Math.min(Math.max((long) capacity * 2L, requiredSize), maximumCapacity);
        resizeBuffer(newCapacity);
    }

    private void resizeBuffer(int newCapacity) {
        Object[] newBuffer = new Object[newCapacity];

        // 使用绝对槽位映射将现有值复制到新缓冲区中。
        if (firstCachedIndex >= 0) {
            if ((long) highestResultIndex - firstCachedIndex + 1L > newCapacity) {
                firstCachedIndex = highestResultIndex - newCapacity + 1;
            }
            if (firstCachedIndex > highestResultIndex) {
                // 不一致的空范围：采用空调整大缓冲区，而不是进入复制循环。复制循环仅受 highestResultIndex 的边界限制，否则会无限循环直到整数回绕。
                buffer = newBuffer;
                capacity = newCapacity;
                return;
            }
            for (int i = firstCachedIndex;; i++) {
                int oldSlot = indexToSlot(i);
                int newSlot = i % newCapacity;
                newBuffer[newSlot] = buffer[oldSlot];
                if (i == highestResultIndex) {
                    break;
                }
            }
        }

        buffer = newBuffer;
        capacity = newCapacity;
    }

    private void clearRange(int fromIndex, int toIndex) {
        for (int i = fromIndex; i <= toIndex; i++) {
            buffer[indexToSlot(i)] = NOT_COMPUTED;
            // 在 toIndex 处中断，而不是仅依赖于i <= toIndex：
            // 当 toIndex == Integer.MAX_VALUE 时，保护机制还防止i++溢出。
            if (i == toIndex) {
                break;
            }
        }
    }

    private static int effectiveMaximumCapacity(int maximumBarCount) {
        if (maximumBarCount <= 0) {
            throw new IllegalArgumentException("Maximum bar count must be strictly positive");
        }
        return initialMaximumCapacity(maximumBarCount);
    }

    private static int initialMaximumCapacity(int maximumBarCount) {
        return maximumBarCount == Integer.MAX_VALUE ? MAX_CAPACITY : Math.min(maximumBarCount, MAX_CAPACITY);
    }

    /**
     * 使用绝对索引将系列索引映射到一个缓冲槽位。这样可以确保无论发生什么情况，槽位的映射都是稳定的。
     */
    private int indexToSlot(int index) {
        return index % capacity;
    }

    private void clearInternal() {
        capacity = Math.min(DEFAULT_UNBOUNDED_CAPACITY, maximumCapacity);
        buffer = new Object[capacity];
        firstCachedIndex = -1;
        highestResultIndex = -1;
    }
}
