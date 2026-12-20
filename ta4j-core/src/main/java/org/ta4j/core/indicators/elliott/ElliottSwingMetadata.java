/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import static java.util.Collections.emptyList;

import java.util.List;
import java.util.Objects;

import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 不可变的波段统计快照，有助于验证艾略特波浪。
 *
 * <p>
 * 在需要快速访问聚合的波动属性（最高/最低价、有效性检查或分割辅助工具）时，无需重新遍历波段列表，可以使用此辅助工具。{@link ElliottPhaseIndicator}
 * 用它来验证冲力段和修正段。
 *
 * @since 0.22.0
 */
public final class ElliottSwingMetadata {

    private final List<ElliottSwing> swings;
    private final boolean valid;
    private final Num highestPrice;
    private final Num lowestPrice;

    private ElliottSwingMetadata(final List<ElliottSwing> swings, final boolean valid, final Num highestPrice,
            final Num lowestPrice) {
        this.swings = swings;
        this.valid = valid;
        this.highestPrice = highestPrice;
        this.lowestPrice = lowestPrice;
    }

    /**
     * 围绕提供的波动历史记录构建元数据。
     *
     * @param swings     由 {@link ElliottSwingIndicator} 生成的有序波段列表
     * @param numFactory 支撑波形的数值工厂
     * @return 不可变元数据视图
     * @since 0.22.0
     */
    public static ElliottSwingMetadata of(final List<ElliottSwing> swings, final NumFactory numFactory) {
        Objects.requireNonNull(numFactory, "numFactory");
        if (swings == null || swings.isEmpty()) {
            return new ElliottSwingMetadata(List.of(), true, numFactory.zero(), numFactory.zero());
        }
        boolean valid = true;
        Num highest = null;
        Num lowest = null;
        for (final ElliottSwing swing : swings) {
            if (swing == null) {
                valid = false;
                break;
            }
            final Num from = swing.fromPrice();
            final Num to = swing.toPrice();
            if (!Num.isValid(from) || !Num.isValid(to)) {
                valid = false;
                break;
            }
            final Num swingHigh = from.max(to);
            final Num swingLow = from.min(to);
            highest = highest == null ? swingHigh : highest.max(swingHigh);
            lowest = lowest == null ? swingLow : lowest.min(swingLow);
        }
        final List<ElliottSwing> copy = valid ? List.copyOf(swings) : List.of();
        if (!valid) {
            highest = numFactory.zero();
            lowest = numFactory.zero();
        }
        return new ElliottSwingMetadata(copy, valid, highest, lowest);
    }

    /**
     * @return 快照中每个波段的报价是否有效（不为空且不为 NaN）
     * @since 0.22.0
     */
    public boolean isValid() {
        return valid;
    }

    /**
     * @return 所代表的波动次数
     * @since 0.22.0
     */
    public int size() {
        return swings.size();
    }

    /**
     * @return {@code true} 表示没有波动
     * @since 0.22.0
     */
    public boolean isEmpty() {
        return swings.isEmpty();
    }

    /**
     * @return 当任何波动或 {@code zero()} 触及时，最高价被触及
     * @since 0.22.0
     */
    public Num highestPrice() {
        return highestPrice;
    }

    /**
     * @return 当无效时，任何波动或 {@code zero()} 触及的最低价
     * @since 0.22.0
     */
    public Num lowestPrice() {
        return lowestPrice;
    }

    /**
     * @param length 请求的前缀长度
     * @return 波段列表的不可变前导部分（已修剪至可用大小）
     * @since 0.22.0
     */
    public List<ElliottSwing> leading(final int length) {
        if (swings.isEmpty() || length <= 0) {
            return emptyList();
        }
        final int toIndex = Math.min(length, swings.size());
        return List.copyOf(swings.subList(0, toIndex));
    }

    /**
     * @param length 请求的后缀长度
     * @return 不可更改的波段列表的尾部部分（已修剪至可用大小）
     * @since 0.22.0
     */
    public List<ElliottSwing> trailing(final int length) {
        if (swings.isEmpty() || length <= 0) {
            return emptyList();
        }
        final int fromIndex = Math.max(0, swings.size() - length);
        return List.copyOf(swings.subList(fromIndex, swings.size()));
    }

    /**
     * @param fromIndex 包含性起始索引。
     * @param toIndex   独占结束索引
     * @return 不可修改的子列表，限制在可用范围内
     * @since 0.22.0
     */
    public List<ElliottSwing> subList(final int fromIndex, final int toIndex) {
        if (swings.isEmpty()) {
            return emptyList();
        }
        final int safeFrom = Math.max(0, Math.min(fromIndex, swings.size()));
        final int safeTo = Math.max(safeFrom, Math.min(toIndex, swings.size()));
        if (safeFrom == safeTo) {
            return emptyList();
        }
        return List.copyOf(swings.subList(safeFrom, safeTo));
    }

    /**
     * @param index 列表中的索引
     * @return 在要求的索引处进行振荡
     * @since 0.22.0
     */
    public ElliottSwing swing(final int index) {
        return swings.get(index);
    }

    /**
     * @return 所有振荡的不可更改的副本
     * @since 0.22.0
     */
    public List<ElliottSwing> swings() {
        return List.copyOf(swings);
    }
}
