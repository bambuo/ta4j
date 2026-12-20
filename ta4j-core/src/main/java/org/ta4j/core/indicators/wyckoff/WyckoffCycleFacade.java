/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.wyckoff;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 创建并协调从单一配置出发的 Wyckoff 周期指标的工具。
 *
 * <p>
 * <b>进入点</b>：当您希望以指标式方式，按根 K 线方式访问 Wyckoff
 * 输出结果，以便将其用于规则和策略时，可以从这里开始。如果您需要在一个或多个程度/配置下进行一次性分析快照，请选择
 * {@link WyckoffCycleAnalysisRunner}。
 *
 * <p>
 * 基本用法：
 *
 * <pre>
 * WyckoffCycleFacade facade = WyckoffCycleFacade.builder(series).build();
 * WyckoffPhase phase = facade.phase().getValue(index);
 * Num rangeHigh = facade.tradingRangeHigh(index);
 * </pre>
 *
 * @since 0.22.3
 */
public final class WyckoffCycleFacade {

    private final BarSeries series;
    private final int precedingSwingBars;
    private final int followingSwingBars;
    private final int allowedEqualSwingBars;
    private final int volumeShortWindow;
    private final int volumeLongWindow;
    private final Num breakoutTolerance;
    private final Num retestTolerance;
    private final Num climaxThreshold;
    private final Num dryUpThreshold;

    private final WyckoffPhaseIndicator phaseIndicator;

    /**
     * 创建一个新的 WyckoffCycleFacade 实例。
     */
    private WyckoffCycleFacade(Builder builder) {
        this.series = Objects.requireNonNull(builder.series, "series");
        this.precedingSwingBars = builder.precedingSwingBars;
        this.followingSwingBars = builder.followingSwingBars;
        this.allowedEqualSwingBars = builder.allowedEqualSwingBars;
        this.volumeShortWindow = builder.volumeShortWindow;
        this.volumeLongWindow = builder.volumeLongWindow;
        this.breakoutTolerance = builder.breakoutTolerance;
        this.retestTolerance = builder.retestTolerance;
        this.climaxThreshold = builder.climaxThreshold;
        this.dryUpThreshold = builder.dryUpThreshold;
        this.phaseIndicator = new WyckoffPhaseIndicator(series, precedingSwingBars, followingSwingBars,
                allowedEqualSwingBars, volumeShortWindow, volumeLongWindow, breakoutTolerance, retestTolerance,
                climaxThreshold, dryUpThreshold);
    }

    /**
     * 创建一个具有默认配置的外观层。
     *
     * @param series 正在分析的 K 线序列
     * @return 配置的外立面
     * @since 0.22.3
     */
    public static WyckoffCycleFacade of(BarSeries series) {
        return builder(series).build();
    }

    /**
     * 为界面创建构建器
     *
     * @param series 正在分析的 K 线序列
     * @return 构建器
     * @since 0.22.3
     */
    public static Builder builder(BarSeries series) {
        return new Builder(series);
    }

    /**
     * 返回基础 K 线序列。
     *
     * @return K 线序列
     * @since 0.22.3
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "Returns the borrowed caller series by contract; "
            + "cycle analysis reads the live series the indicators are bound to.")
    public BarSeries series() {
        return series;
    }

    /**
     * 返回由此接口配置的阶段指标。
     *
     * @return Wyckoff 阶段指标
     * @since 0.22.3
     */
    public WyckoffPhaseIndicator phase() {
        return createPhaseIndicator();
    }

    /**
     * 返回 {@code index} 的 Wyckoff 阶段。
     *
     * @param index K 线索引
     * @return 推断阶段
     * @since 0.22.3
     */
    public WyckoffPhase phase(int index) {
        return phaseIndicator.getValue(index);
    }

    /**
     * 返回 {@code index} 的当前交易范围最高价。
     *
     * @param index K 线索引
     * @return 交易区间最高价或 {@code NaN}
     * @since 0.22.3
     */
    public Num tradingRangeHigh(int index) {
        phaseIndicator.getValue(index);
        return phaseIndicator.getTradingRangeHigh(index);
    }

    /**
     * 返回 {@code index} 的当前交易区间低点。
     *
     * @param index K 线索引
     * @return 交易区间较低或 {@code NaN}
     * @since 0.22.3
     */
    public Num tradingRangeLow(int index) {
        phaseIndicator.getValue(index);
        return phaseIndicator.getTradingRangeLow(index);
    }

    /**
     * 返回截至 {@code index} 为止观测到的最后一个阶段转变索引。
     *
     * @param index K 线索引
     * @return 最近一次阶段转换的索引，如果没有记录，则使用 {@code -1}。
     * @since 0.22.3
     */
    public int lastPhaseTransitionIndex(int index) {
        phaseIndicator.getValue(index);
        return phaseIndicator.getLastPhaseTransitionIndex(index);
    }

    /**
     * 返回配置的阶段指标中不稳定 K 线的数量。
     *
     * @return 不稳定期的 K 线数量
     * @since 0.22.3
     */
    public int unstableBars() {
        return phaseIndicator.getCountOfUnstableBars();
    }

    private WyckoffPhaseIndicator createPhaseIndicator() {
        return new WyckoffPhaseIndicator(series, precedingSwingBars, followingSwingBars, allowedEqualSwingBars,
                volumeShortWindow, volumeLongWindow, breakoutTolerance, retestTolerance, climaxThreshold,
                dryUpThreshold);
    }

    /**
     * {@link WyckoffCycleFacade} 的流利构建器。
     *
     * @since 0.22.3
     */
    public static final class Builder {

        private final BarSeries series;
        private final NumFactory numFactory;
        private int precedingSwingBars = 3;
        private int followingSwingBars = 3;
        private int allowedEqualSwingBars = 1;
        private int volumeShortWindow = 5;
        private int volumeLongWindow = 20;
        private Num breakoutTolerance;
        private Num retestTolerance;
        private Num climaxThreshold;
        private Num dryUpThreshold;

        /**
         * 实现了构建器。
         */
        private Builder(BarSeries series) {
            this.series = Objects.requireNonNull(series, "series");
            this.numFactory = series.numFactory();
            this.breakoutTolerance = numFactory.numOf(0.02);
            this.retestTolerance = numFactory.numOf(0.05);
            this.climaxThreshold = numFactory.numOf(1.6);
            this.dryUpThreshold = numFactory.numOf(0.7);
        }

        /**
         * 设置波段拐点配置。
         *
         * @param precedingSwingBars 在波段拐点之前的 K 线（必须是 {@code >= 1}）
         * @param followingSwingBars 在 Swing 点之后的 K 线（必须是 {@code >= 0}）
         * @param allowedEqualBars   在波段检测中允许出现的相等 K 线数量（必须为 {@code >= 0}）
         * @return 构建器
         * @since 0.22.3
         */
        public Builder withSwingConfiguration(int precedingSwingBars, int followingSwingBars, int allowedEqualBars) {
            if (precedingSwingBars < 1) {
                throw new IllegalArgumentException("precedingSwingBars must be greater than 0");
            }
            if (followingSwingBars < 0) {
                throw new IllegalArgumentException("followingSwingBars must be 0 or greater");
            }
            if (allowedEqualBars < 0) {
                throw new IllegalArgumentException("allowedEqualBars must be 0 or greater");
            }
            this.precedingSwingBars = precedingSwingBars;
            this.followingSwingBars = followingSwingBars;
            this.allowedEqualSwingBars = allowedEqualBars;
            return this;
        }

        /**
         * 设置成交量窗口长度
         *
         * @param shortWindow 短期成交量 SMA 窗口（必须为 {@code >= 1}）
         * @param longWindow  长期成交量 SMA 窗口（必须大于等于 {@code >= shortWindow}）
         * @return 构建器
         * @since 0.22.3
         */
        public Builder withVolumeWindows(int shortWindow, int longWindow) {
            if (shortWindow < 1) {
                throw new IllegalArgumentException("shortWindow must be greater than 0");
            }
            if (longWindow < shortWindow) {
                throw new IllegalArgumentException("longWindow must be greater than or equal to shortWindow");
            }
            this.volumeShortWindow = shortWindow;
            this.volumeLongWindow = longWindow;
            return this;
        }

        /**
         * 设置突破和重新测试的容忍度
         *
         * @param breakoutTolerance 应用于区间边界的突破容忍度。
         * @param retestTolerance   应用于区间边界的重新测试容忍度
         * @return 构建器
         * @since 0.22.3
         */
        public Builder withTolerances(Num breakoutTolerance, Num retestTolerance) {
            Num safeBreakoutTolerance = Objects.requireNonNull(breakoutTolerance, "breakoutTolerance");
            Num safeRetestTolerance = Objects.requireNonNull(retestTolerance, "retestTolerance");
            if (Num.isNaNOrNull(safeBreakoutTolerance) || safeBreakoutTolerance.isNegative()) {
                throw new IllegalArgumentException("breakoutTolerance must be finite and >= 0");
            }
            if (Num.isNaNOrNull(safeRetestTolerance) || safeRetestTolerance.isNegative()) {
                throw new IllegalArgumentException("retestTolerance must be finite and >= 0");
            }
            this.breakoutTolerance = safeBreakoutTolerance;
            this.retestTolerance = safeRetestTolerance;
            return this;
        }

        /**
         * 设置成交量高潮点和干涸阈值。
         *
         * @param climaxThreshold 超过该比例的数据量被视为高潮期
         * @param dryUpThreshold  将低于此比例的成交量视为正在减少
         * @return 构建器
         * @since 0.22.3
         */
        public Builder withVolumeThresholds(Num climaxThreshold, Num dryUpThreshold) {
            Num safeClimaxThreshold = Objects.requireNonNull(climaxThreshold, "climaxThreshold");
            Num safeDryUpThreshold = Objects.requireNonNull(dryUpThreshold, "dryUpThreshold");
            if (Num.isNaNOrNull(safeClimaxThreshold) || safeClimaxThreshold.isNegative()) {
                throw new IllegalArgumentException("climaxThreshold must be finite and >= 0");
            }
            if (Num.isNaNOrNull(safeDryUpThreshold) || safeDryUpThreshold.isNegative()) {
                throw new IllegalArgumentException("dryUpThreshold must be finite and >= 0");
            }
            this.climaxThreshold = safeClimaxThreshold;
            this.dryUpThreshold = safeDryUpThreshold;
            return this;
        }

        /**
         * 构建已配置的外层结构。
         *
         * @return 表面实例
         * @since 0.22.3
         */
        public WyckoffCycleFacade build() {
            return new WyckoffCycleFacade(this);
        }
    }
}
