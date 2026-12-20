/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Set;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.DoubleNum;
import org.ta4j.core.num.Num;

/**
 * 阈值通知重放，由百分比变化指标共同决定。
 *
 * <p>
 * 保留上一个回放的轨迹：{@code states[m]} 是 K 线之前的通知，{@code begin + m} 是下一根 K
 * 线。从另一个起始状态开始的回放通常会在几根 K 线中重新进入该轨迹，因此完整的一次通过大约需要一次源读取，而不是为每个前缀重新扫描整个区域。
 * 当源图中的任何序列改变其历史记录、删除 K 线或更改其最后一根 K 线时，该轨迹将被丢弃；而当其中任何一个不跟踪修订时，该轨迹则完全不会被保留。
 */
final class NotificationReplay {

    @FunctionalInterface
    interface Step {
        Num next(Num notification, int index);
    }

    private static final int STATE_FIELDS = 11;

    private final Indicator<Num> source;
    private BarSeries[] graphSeries;
    private Num[] states;
    private int length;
    private int begin;
    private Object[] graphState;

    NotificationReplay(Indicator<Num> source) {
        this.source = source;
    }

    /**
     * @return 在从 {@code start} 开始，对 {@code [beginIndex, index)} 中的每根 K 线应用
     *         {@code step} 后的通知
     */
    synchronized Num replay(Num start, int beginIndex, int index, Step step) {
        Object[] currentState = currentState();
        int knownLength = length;
        if (currentState == null || !Arrays.equals(currentState, graphState) || beginIndex != begin) {
            knownLength = 0;
            length = 0;
            graphState = currentState;
            begin = beginIndex;
        }
        Num state = start;
        int offset = 0;
        while (true) {
            if (offset < knownLength && sameState(state, states[offset])) {
                // 重新连接：已知的轨迹的其余部分也适用于这个起点。
                length = knownLength;
                if (index - beginIndex < knownLength) {
                    return states[index - beginIndex];
                }
                offset = knownLength - 1;
                state = states[offset];
                knownLength = 0;
            } else {
                record(offset, state);
            }
            if (beginIndex + offset == index) {
                return state;
            }
            state = step.next(state, beginIndex + offset);
            offset++;
        }
    }

    synchronized void reset() {
        length = 0;
    }

    // 当源图中的系列不跟踪修订，或者最后一根 K 线无法读取时，结果为 null。
    private Object[] currentState() {
        if (graphSeries == null) {
            graphSeries = collectGraphSeries();
        }
        Object[] current = new Object[STATE_FIELDS * graphSeries.length];
        for (int i = 0; i < graphSeries.length; i++) {
            BarSeries series = graphSeries[i];
            long revision = series.getBarHistoryRevision();
            if (revision < 0) {
                return null;
            }
            int at = STATE_FIELDS * i;
            current[at] = revision;
            // 修剪依赖关系会立即改变已移除索引的读取方式，而无需进行修订。
            current[at + 1] = series.getRemovedBarsCount();
            current[at + 2] = series.getEndIndex();
            if (series.isEmpty()) {
                continue;
            }
            // 一个自定义 K 线直接发布，没有进行任何修改，因此其数值是
            // 状态的一部分；重放可能已经超越它。
            Bar bar = series.getLastBar();
            try {
                current[at + 3] = bar;
                current[at + 4] = bar.getTrades();
                current[at + 5] = bar.getOpenPrice();
                current[at + 6] = bar.getHighPrice();
                current[at + 7] = bar.getLowPrice();
                current[at + 8] = bar.getClosePrice();
                current[at + 9] = bar.getVolume();
                current[at + 10] = bar.getAmount();
            } catch (RuntimeException unreadable) {
                return null;
            }
        }
        return current;
    }

    private BarSeries[] collectGraphSeries() {
        Set<BarSeries> series = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<Indicator<?>> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Indicator<?>> pending = new ArrayDeque<>();
        pending.add(source);
        while (!pending.isEmpty()) {
            Indicator<?> indicator = pending.removeLast();
            if (!visited.add(indicator)) {
                continue;
            }
            if (indicator.getBarSeries() != null) {
                series.add(indicator.getBarSeries());
            }
            pending.addAll(indicator.getDependencies());
        }
        return series.toArray(BarSeries[]::new);
    }

    private void record(int offset, Num state) {
        if (states == null || offset >= states.length) {
            int capacity = states == null ? 16 : states.length;
            while (capacity <= offset) {
                capacity = Math.multiplyExact(capacity, 2);
            }
            states = states == null ? new Num[capacity] : Arrays.copyOf(states, capacity);
        }
        states[offset] = state;
        // 超过偏移量的记录可能属于之前的开始阶段；只有前缀部分与当前的部分相匹配，直到轨迹重新重合。
        length = offset + 1;
    }

    // 仅在后续步骤从任一状态计算出相同的结果时才能重新加入：具有相同但精度不同或四舍五入后的等值数值可能会以不同的方式跨越阈值。
    static boolean sameState(Num left, Num right) {
        if (left == right) {
            return true;
        }
        if (left == null || right == null || left.getClass() != right.getClass()) {
            return false;
        }
        if (left instanceof DecimalNum leftDecimal && right instanceof DecimalNum rightDecimal) {
            return leftDecimal.getMathContext().equals(rightDecimal.getMathContext()) && left.isEqual(right);
        }
        if (left.getClass() == DoubleNum.class) {
            return left.isEqual(right);
        }
        return false;
    }
}
