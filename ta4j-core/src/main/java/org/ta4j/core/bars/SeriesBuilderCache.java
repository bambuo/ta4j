/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.bars;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;

/**
 * 针对具有状态的 K 线构建器，每个序列的构建器缓存是必需的。
 *
 * <p>
 * 密钥的持有情况较弱，并且通过身份进行比较。缓存的构建者仅通过 {@link #weakAppender(BarSeries)}
 * 才能访问其系列，因此由多个短暂系列共享的工厂不再保留它曾经为每一个系列（及其 K 线）所保存的数据。对于收集到的系列，每次访问后都会删除其记录。
 *
 * @param <B> 构建器类型
 */
final class SeriesBuilderCache<B> {

    private final ReferenceQueue<BarSeries> collected = new ReferenceQueue<>();
    private final Map<SeriesKey, B> builders = new HashMap<>();

    synchronized B get(final BarSeries series, final Function<BarSeries, B> factory) {
        Objects.requireNonNull(series);
        expungeCollected();
        final SeriesKey key = new SeriesKey(series, collected);
        final B cached = builders.get(key);
        if (cached != null) {
            return cached;
        }
        final B created = factory.apply(series);
        builders.put(key, created);
        return created;
    }

    synchronized int size() {
        expungeCollected();
        return builders.size();
    }

    /**
     * 在 {@code series} 可访问时添加。一旦没有其他引用该系列，就没有人能观察到其 K 线，因此延迟添加并不会造成任何损失。
     */
    static WeakAppender weakAppender(final BarSeries series) {
        return new WeakAppender(Objects.requireNonNull(series));
    }

    /**
     * 清理并排队等待 {@code series} 的弱键，就像垃圾收集器在系列变得不可达时所做的那样，因此可以在不依赖收集时间的情况下进行测试。
     */
    synchronized void clearKey(final BarSeries series) {
        for (SeriesKey key : builders.keySet()) {
            if (key.get() == series) {
                key.enqueue();
                return;
            }
        }
    }

    private void expungeCollected() {
        Reference<? extends BarSeries> reference;
        while ((reference = collected.poll()) != null) {
            builders.remove(reference);
        }
    }

    /** K 线附加器仅弱性地保持其系列 */
    static final class WeakAppender implements Consumer<Bar> {

        private final WeakReference<BarSeries> target;

        private WeakAppender(final BarSeries series) {
            this.target = new WeakReference<>(series);
        }

        @Override
        public void accept(final Bar bar) {
            final BarSeries live = target.get();
            if (live != null) {
                live.addBar(bar);
            }
        }

        /** 将引用项清除，因为垃圾回收器会处理这些引用项。 */
        void clear() {
            target.clear();
        }
    }

    private static final class SeriesKey extends WeakReference<BarSeries> {

        private final int hash;

        private SeriesKey(final BarSeries series, final ReferenceQueue<BarSeries> queue) {
            super(series, queue);
            this.hash = System.identityHashCode(series);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof SeriesKey key)) {
                return false;
            }
            final BarSeries series = get();
            return series != null && series == key.get();
        }
    }
}
