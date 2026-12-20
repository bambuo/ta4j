/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 不可更改、无度数的、已确认的转势历史数据，具有确定的归一化处理。
 *
 * <p>
 * 规范化策略（确定性，失败则关闭）：
 * <ul>
 * <li>枢轴指数必须严格递增；</li>
 * <li>连续出现相同类型的 pivots 会收敛到更极端的价格；相同的极端价格会维持后续的 pivots；</li>
 * <li>存活下来的枢轴保持其自身的确认来源；</li>
 * <li>已折叠的历史记录必须交替类型或结构失败。</li>
 * </ul>
 *
 * <p>
 * 截至视图会截断到确认指数在或低于请求级别的 K 线，因此未来的确认不会向后泄漏到更早的状态。
 */
final class PivotHistory {

    private final List<ConfirmedPivot> pivots;

    private PivotHistory(final List<ConfirmedPivot> pivots) {
        this.pivots = List.copyOf(pivots);
    }

    /**
     * 从原始跟踪的 pivots 中创建标准化历史记录。
     *
     * @param raw 由确认观察员追踪的预定转折点
     * @return 标准化不变的历史记录。
     * @throws IllegalArgumentException 关于不增加指数的
     * @throws IllegalStateException    在无法正常化为交替序列的矛盾历史中。
     */
    static PivotHistory of(final List<ConfirmedPivot> raw) {
        Objects.requireNonNull(raw, "raw");
        final List<ConfirmedPivot> normalized = new ArrayList<>(raw.size());
        for (final ConfirmedPivot pivot : raw) {
            if (!normalized.isEmpty()) {
                final ConfirmedPivot previous = normalized.get(normalized.size() - 1);
                if (pivot.pivotIndex() <= previous.pivotIndex()) {
                    throw new IllegalArgumentException("pivot indices must strictly increase");
                }
                if (pivot.type() == previous.type()) {
                    normalized.set(normalized.size() - 1, chooseMoreExtreme(previous, pivot));
                    continue;
                }
            }
            normalized.add(pivot);
        }
        return new PivotHistory(normalized);
    }

    private static ConfirmedPivot chooseMoreExtreme(final ConfirmedPivot first, final ConfirmedPivot second) {
        final boolean secondMoreExtreme = switch (second.type()) {
        case HIGH -> second.price().isGreaterThan(first.price());
        case LOW -> second.price().isLessThan(first.price());
        };
        if (secondMoreExtreme) {
            return second;
        }
        final boolean firstMoreExtreme = switch (second.type()) {
        case HIGH -> first.price().isGreaterThan(second.price());
        case LOW -> first.price().isLessThan(second.price());
        };
        // 相等的极端决定了后续的转折点
        return firstMoreExtreme ? first : second;
    }

    /**
     * @return 标准化的确认枢轴点
     */
    List<ConfirmedPivot> pivots() {
        return pivots;
    }

    /**
     * @return 保留枢轴点的数量
     */
    int size() {
        return pivots.size();
    }

    /**
     * 返回该历史在某一 K 线索引中的因果视图。
     *
     * @param barIndex 观测点的 K 线索引
     * @return 在 {@code barIndex} 或之前确认的转折点
     */
    List<ConfirmedPivot> asOf(final int barIndex) {
        // 在枢轴索引中，确认时间不必是单调的：检测器可以在较新的枢轴已被确认后重新接纳较旧的枢轴。因此，前缀扫描会在第一个尚未可见的条目处停止，并隐藏那些已经被确认后的后续条目。相反，应该对每个条目进行过滤，并恢复视图中枢轴索引的升序排列。
        final List<ConfirmedPivot> visible = new ArrayList<>();
        for (final ConfirmedPivot pivot : pivots) {
            if (pivot.confirmedAt(barIndex)) {
                visible.add(pivot);
            }
        }
        if (visible.isEmpty()) {
            return List.of();
        }
        // 隐藏未确认的内部枢轴可能会导致连续出现的可见枢轴具有相同的类型，这违反了规范化的交替原则。
        // 重新执行相同的标准化过程，使用已发布的歷史数据。
        return PivotHistory.of(visible).pivots();
    }

    @Override
    public boolean equals(final Object other) {
        return other instanceof PivotHistory history && pivots.equals(history.pivots);
    }

    @Override
    public int hashCode() {
        return pivots.hashCode();
    }
}
