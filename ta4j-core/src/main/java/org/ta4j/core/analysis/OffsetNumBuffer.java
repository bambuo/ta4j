/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.ta4j.core.BarSeries;
import org.ta4j.core.num.Num;

/**
 * 针对绝对序列索引处理的 {@link Num} 值的紧凑、具有偏移感知的存储方式。
 *
 * <p>
 * 分析结果按照绝对序列索引进行编号，但 {@link BarSeries} 保留窗口的起点可能远离零点（在去除领先 K 线后会出现较大的
 * {@code beginIndex}）。 为每个绝对索引（{@code endIndex + 1}）分配一个槽位，会导致 {@code int} 算术在
 * {@link Integer#MAX_VALUE} 附近溢出，并且会浪费内存用于偏移窗口。 这个缓冲区为窗口
 * {@code [startIndex, endIndex]} 中的每个逻辑 K 线存储一个槽位，并将绝对索引映射到相应的持仓位置，索引编号为
 * {@code index - startIndex}。
 *
 * <p>
 * 在窗口之外读取数据时，会返回配置的 {@code neutral} 值，而不是抛出异常。因此，对偏移序列的绝对索引查找永远不会失败。
 * 在窗口之外的变异操作将被忽略，而索引范围将被限制在该窗口内。
 *
 * @since 0.25.1
 */
final class OffsetNumBuffer {

    private final int startIndex;
    private final int endIndex;
    private final List<Num> values;
    private final Num neutral;
    private Num baseline;

    /**
     * 构造方法。
     *
     * @param startIndex   窗口的第一个绝对索引
     * @param endIndex     窗口的最后一个绝对索引
     * @param initialValue 预填充窗口的值
     * @param neutral      对于窗口之外的读取，返回的值将被忽略
     */
    OffsetNumBuffer(int startIndex, int endIndex, Num initialValue, Num neutral) {
        this.startIndex = startIndex;
        this.endIndex = endIndex;
        this.neutral = Objects.requireNonNull(neutral);
        this.values = new ArrayList<>(Collections.nCopies(sizeOf(startIndex, endIndex), initialValue));
        this.baseline = initialValue;
    }

    private OffsetNumBuffer(OffsetNumBuffer source) {
        this.startIndex = source.startIndex;
        this.endIndex = source.endIndex;
        this.neutral = source.neutral;
        this.values = new ArrayList<>(source.values);
        this.baseline = source.baseline;
    }

    /**
     * 返回一个与原始窗口中相同值相同的独立缓冲区，因此更新可以分阶段进行，并且只有在确认有效后才会被发布。
     *
     * @return 副本
     */
    OffsetNumBuffer copy() {
        return new OffsetNumBuffer(this);
    }

    /**
     * 将每个值替换为同一窗口内缓冲区的相应值。
     *
     * @param source 来自此缓冲区的 {@link #copy() copied} 缓冲区
     */
    void replaceWith(OffsetNumBuffer source) {
        for (int position = 0; position < values.size(); position++) {
            values.set(position, source.values.get(position));
        }
        this.baseline = source.baseline;
    }

    /**
     * 返回进入窗口的值：初始值，经过窗口前第一个时段中传入的任何结果调整后的数值。
     *
     * @return 基线
     */
    Num baseline() {
        return baseline;
    }

    /**
     * 将基线值乘以一个系数，该系数包含窗口之前已实现的收益比率。
     *
     * @param factor 持有比率
     */
    void multiplyBaseline(Num factor) {
        baseline = baseline.multipliedBy(factor);
    }

    /**
     * 在基准值的基础上增加，携带了窗口之前已实现的 Delta。
     *
     * @param delta 持有 Delta
     */
    void addBaseline(Num delta) {
        baseline = baseline.plus(delta);
    }

    /**
     * 返回一个不覆盖任何索引的缓冲区；每次读取都会返回 {@code neutral}。
     *
     * @param neutral 每次读取时返回的值
     * @return 空缓冲区
     */
    static OffsetNumBuffer empty(Num neutral) {
        return new OffsetNumBuffer(-1, -1, neutral, neutral);
    }

    private static int sizeOf(int startIndex, int endIndex) {
        if (startIndex == -1 && endIndex == -1) {
            return 0;
        }
        if (startIndex < 0 || endIndex < startIndex) {
            throw new IllegalArgumentException("Offset buffer range must be non-inverted and non-negative: ["
                    + startIndex + ", " + endIndex + "]");
        }
        long span = (long) endIndex - startIndex + 1L;
        if (span >= Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "Offset buffer range is too large to materialize: [" + startIndex + ", " + endIndex + "]");
        }
        return (int) span;
    }

    /**
     * 返回被窗口覆盖的逻辑 K 线的数量。
     *
     * @return 窗口大小
     */
    int size() {
        return values.size();
    }

    /**
     * 检查缓冲区是否为空。
     *
     * @return 如果缓冲区中没有元素，则输出 {@code true}
     */
    boolean isEmpty() {
        return values.isEmpty();
    }

    Stream<Num> stream() {
        return values.stream();
    }

    /**
     * 检查给定的绝对索引是否位于窗口内。
     *
     * @param index 绝对索引
     * @return {@code true} 当索引在 {@code [startIndex, endIndex]} 范围内时
     */
    boolean contains(int index) {
        long position = (long) index - (long) startIndex;
        return position >= 0 && position < values.size();
    }

    /**
     * 返回给定绝对索引处的值，如果索引位于窗口之外，则返回中性值。
     *
     * @param index 绝对索引
     * @return 存储或中立值
     */
    Num get(int index) {
        long position = (long) index - (long) startIndex;
        if (position < 0 || position >= values.size()) {
            return neutral;
        }
        return values.get((int) position);
    }

    /**
     * 将给定的 Delta 加到指数上。窗口之外的指数将被忽略。
     *
     * @param index 绝对索引
     * @param delta 需要增加的 Delta 值
     */
    void add(int index, Num delta) {
        long position = (long) index - (long) startIndex;
        if (position < 0 || position >= values.size()) {
            return;
        }
        values.set((int) position, values.get((int) position).plus(delta));
    }

    /**
     * 在绝对索引范围内加上给定的 Delta，并限制在该窗口内。 完全在窗口之外的范围将被忽略
     *
     * @param fromIndex 范围的第一个绝对索引
     * @param toIndex   范围的最后一个绝对索引
     * @param delta     需要增加的 Delta 值
     */
    void addRange(int fromIndex, int toIndex, Num delta) {
        long from = Math.max((long) fromIndex, (long) startIndex);
        long to = Math.min((long) toIndex, (long) endIndex);
        if (from > to) {
            return;
        }
        int firstPosition = (int) (from - startIndex);
        int lastPosition = (int) Math.min(to - startIndex, values.size() - 1L);
        for (int position = firstPosition; position <= lastPosition; position++) {
            values.set(position, values.get(position).plus(delta));
        }
    }

    /**
     * 将索引的值乘以一个因子。窗口之外的索引将被忽略。
     *
     * @param index  绝对索引
     * @param factor 要乘以的因子
     */
    void multiply(int index, Num factor) {
        long position = (long) index - (long) startIndex;
        if (position < 0 || position >= values.size()) {
            return;
        }
        values.set((int) position, values.get((int) position).multipliedBy(factor));
    }

    /**
     * 将绝对索引范围内的数值乘以该因子，结果被限制在窗口内。完全位于窗口之外的范围将被忽略。
     *
     * @param fromIndex 范围的第一个绝对索引
     * @param toIndex   范围的最后一个绝对索引
     * @param factor    要乘以的因子
     */
    void multiplyRange(int fromIndex, int toIndex, Num factor) {
        long from = Math.max((long) fromIndex, (long) startIndex);
        long to = Math.min((long) toIndex, (long) endIndex);
        if (from > to) {
            return;
        }
        int firstPosition = (int) (from - startIndex);
        int lastPosition = (int) Math.min(to - startIndex, values.size() - 1L);
        for (int position = firstPosition; position <= lastPosition; position++) {
            values.set(position, values.get(position).multipliedBy(factor));
        }
    }

    /**
     * 返回窗口内给定位置的值。
     *
     * @param position 窗口内的零基位置
     * @return 该位置的值
     */
    Num at(int position) {
        return values.get(position);
    }
}
