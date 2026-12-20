/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import java.time.Instant;
import java.util.Objects;

/**
 * 控制窗口化分析指标分析方式的选项。
 *
 * <p>
 * 默认设置较为保守且具有确定性：
 * </p>
 * <ul>
 * <li>{@link MissingHistoryPolicy#STRICT}</li>
 * <li>{@link PositionInclusionPolicy#EXIT_IN_WINDOW}</li>
 * <li>{@link OpenPositionHandling#IGNORE}</li>
 * <li>没有明确的锚点/当前状态</li>
 * </ul>
 *
 * @param missingHistoryPolicy    在请求历史数据不可用时的行为
 * @param positionInclusionPolicy 用于包含平仓的策略
 * @param openPositionHandling    处理窗口结束时未平仓头寸的策略；重用现有的共享枚举
 *                                {@link OpenPositionHandling}，其中
 *                                {@link OpenPositionHandling#IGNORE}
 *                                排除未平仓头寸，{@link OpenPositionHandling#MARK_TO_MARKET}
 *                                则进行窗口结束后的估值
 * @param asOf                    可选锚点/当前状态；当为 null 时，使用序列末尾作为回溯窗口
 * @since 0.22.4
 */
public record AnalysisContext(MissingHistoryPolicy missingHistoryPolicy,
        PositionInclusionPolicy positionInclusionPolicy, OpenPositionHandling openPositionHandling, Instant asOf) {

    /**
     * 针对无法使用的历史 K 线制定相应的策略。
     *
     * @since 0.22.4
     */
    public enum MissingHistoryPolicy {
        /**
         * 当请求窗口引用不可用的系列历史时，能够快速失败。
         */
        STRICT,
        /**
         * 将请求的窗口与可用的历史数据相交集。
         */
        CLAMP
    }

    /**
     * 政策规定了哪些平仓操作应被纳入窗口中。
     *
     * @since 0.22.4
     */
    public enum PositionInclusionPolicy {
        /**
         * 当其平仓索引在窗口内时，包含一个已平仓头寸。
         */
        EXIT_IN_WINDOW,
        /**
         * 只有当进入和平仓都在窗口内时，才包含平仓操作。
         */
        FULLY_CONTAINED
    }

    /**
     * 创建默认上下文。
     *
     * @since 0.22.4
     */
    public AnalysisContext() {
        this(MissingHistoryPolicy.STRICT, PositionInclusionPolicy.EXIT_IN_WINDOW, OpenPositionHandling.IGNORE, null);
    }

    /**
     * 验证上下文。
     */
    public AnalysisContext {
        Objects.requireNonNull(missingHistoryPolicy, "missingHistoryPolicy");
        Objects.requireNonNull(positionInclusionPolicy, "positionInclusionPolicy");
        Objects.requireNonNull(openPositionHandling, "openPositionHandling");
    }

    /**
     * 创建默认上下文。
     *
     * @return 默认的窗口分析上下文
     * @since 0.22.4
     */
    public static AnalysisContext defaults() {
        return new AnalysisContext();
    }

    /**
     * 返回一个具有不同缺失历史策略的副本。
     *
     * @param policy 使用策略
     * @return 更新后的上下文
     * @since 0.22.4
     */
    public AnalysisContext withMissingHistoryPolicy(MissingHistoryPolicy policy) {
        return new AnalysisContext(Objects.requireNonNull(policy, "policy"), positionInclusionPolicy,
                openPositionHandling, asOf);
    }

    /**
     * 返回一个具有不同持仓策略的副本。
     *
     * @param policy 使用策略
     * @return 更新后的上下文
     * @since 0.22.4
     */
    public AnalysisContext withPositionInclusionPolicy(PositionInclusionPolicy policy) {
        return new AnalysisContext(missingHistoryPolicy, Objects.requireNonNull(policy, "policy"), openPositionHandling,
                asOf);
    }

    /**
     * 返回一个具有不同开仓处理方式的副本。
     *
     * @param handling 使用的处理工具
     * @return 更新后的上下文
     * @since 0.22.4
     */
    public AnalysisContext withOpenPositionHandling(OpenPositionHandling handling) {
        return new AnalysisContext(missingHistoryPolicy, positionInclusionPolicy,
                Objects.requireNonNull(handling, "handling"), asOf);
    }

    /**
     * 返回一个具有不同锚点/当前时间的副本。
     *
     * @param asOf 回看窗口所使用的锚点时刻，或为空以表示序列结束
     * @return 更新后的上下文
     * @since 0.22.4
     */
    public AnalysisContext withAsOf(Instant asOf) {
        return new AnalysisContext(missingHistoryPolicy, positionInclusionPolicy, openPositionHandling, asOf);
    }
}
