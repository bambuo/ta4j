/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import org.ta4j.core.BarSeries;
import org.ta4j.core.analysis.elliott.swing.SwingDetector;

/**
 * 将因果检测器的重放记录存储起来，这样每个使用相同检测器配置的用户都可以共享一个重放记录。
 *
 * <p>
 * 重放功能取决于其检测器的供应商身份，并且仅针对特定的序列和结束索引进行共享；缓存会绑定到这些特定的序列和结束索引上；对于其他任何序列（例如空集合成员）或结束索引，则需要进行新的重放操作，且不会进行存储。
 * 该比例关系研究从与研究运行工具在模式设置中相同的缓存中获取各个比例的数据，因此层次结构不会重新检测到研究已经观察到的比例。
 * </p>
 */
final class DetectorReplays {

    private static final DetectorReplays UNCACHED = new DetectorReplays(null, -1);

    private final BarSeries series;
    private final int end;
    private final Map<Supplier<SwingDetector>, ConfirmationTracker.CausalReplay> replays = new IdentityHashMap<>();
    private int computed;

    private DetectorReplays(final BarSeries series, final int end) {
        this.series = series;
        this.end = end;
    }

    /** @return 从不分享回放实例 */
    static DetectorReplays uncached() {
        return UNCACHED;
    }

    /**
     * 将缓存绑定到某个系列和因果结束索引上。
     *
     * @param series 系列中的每个共享回放都观察到
     * @param end    每个共享回放中最后一次观测到的 K 线
     * @return 缓存
     */
    static DetectorReplays forSeries(final BarSeries series, final int end) {
        return new DetectorReplays(Objects.requireNonNull(series, "series"), end);
    }

    /**
     * 返回从 {@code factory} 的探测器到 {@code series} 的因果重放过程，直到
     * {@code endIndex}，当缓存与该系列相关联时，会重用之前相同的重放。
     *
     * @param target   需要观察的序列
     * @param factory  检测器供应商
     * @param endIndex 最后一个观测到的 K 线，包括在内。
     * @return 因果重放
     */
    ConfirmationTracker.CausalReplay replay(final BarSeries target, final Supplier<SwingDetector> factory,
            final int endIndex) {
        Objects.requireNonNull(factory, "detectorFactory");
        if (series == null || target != series || endIndex != end) {
            return compute(target, factory, endIndex);
        }
        final ConfirmationTracker.CausalReplay shared = replays.get(factory);
        if (shared != null) {
            return shared;
        }
        final ConfirmationTracker.CausalReplay fresh = compute(target, factory, endIndex);
        replays.put(factory, fresh);
        return fresh;
    }

    /** @return 本实例实际计算出的重放次数 */
    int computedCount() {
        return computed;
    }

    private ConfirmationTracker.CausalReplay compute(final BarSeries target, final Supplier<SwingDetector> factory,
            final int endIndex) {
        final SwingDetector detector = Objects.requireNonNull(factory.get(), "detectorFactory returned null");
        if (this != UNCACHED) {
            computed++;
        }
        // 基于因果性的截断：在请求的区间之外的 K 线上的检测矛盾不应导致对之前区间的报告被终止。
        return new ConfirmationTracker(detector).observeReplay(target, endIndex);
    }
}
