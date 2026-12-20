/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.wyckoff;

import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 一种通过组合结构和量度检测器来推断 Wyckoff 阶段的指标。
 *
 * <p>
 * 大多数用户应该先使用 {@link WyckoffCycleFacade} 来进行类似指标的访问，或者使用
 * {@link WyckoffCycleAnalysisRunner} 来进行一次性分析快照。
 * 该指标是前端界面所使用的底层基础模块，并可用于高级自定义功能。
 *
 * @since 0.22.3
 */
public final class WyckoffPhaseIndicator extends RecursiveCachedIndicator<WyckoffPhase> {

    private final int precedingSwingBars;
    private final int followingSwingBars;
    private final int allowedEqualSwingBars;
    private final int volumeShortWindow;
    private final int volumeLongWindow;
    private final Num breakoutTolerance;
    private final Num retestTolerance;
    private final Num climaxThreshold;
    private final Num dryUpThreshold;

    private final transient WyckoffStructureTracker structureTracker;
    private final transient WyckoffVolumeProfile volumeProfile;
    private final transient WyckoffEventDetector eventDetector;

    private final transient Map<Integer, WyckoffStructureTracker.StructureSnapshot> structureSnapshots;
    /**
     * 每计算一根 K 线时，最后一个阶段转换的索引。就像缓存中的阶段所描述的那样，如果一个条目在头部更新后仍然保留，那么该条目就会持续存在。
     */
    private final transient Map<Integer, Integer> lastTransitionIndices;
    private final transient RevisionBoundCache revisionBoundCache;

    /**
     * 创建具有默认配置的 Wyckoff 阶段指标。
     *
     * @param series 基础 K 线序列
     * @since 0.22.3
     */
    public WyckoffPhaseIndicator(BarSeries series) {
        this(Objects.requireNonNull(series, "series"), 3, 3, 1, 5, 20, series.numFactory().numOf(0.02),
                series.numFactory().numOf(0.05), series.numFactory().numOf(1.6), series.numFactory().numOf(0.7));
    }

    /**
     * 创建一个具有完整配置的 Wyckoff 阶段指标。
     *
     * @param series                基础 K 线序列
     * @param precedingSwingBars    Swing 点之前的 K 线
     * @param followingSwingBars    Swing 点之后的 K 线
     * @param allowedEqualSwingBars 在波段检测中允许存在的相等 K 线的数量
     * @param volumeShortWindow     短期成交量 SMA 窗口
     * @param volumeLongWindow      长期成交量 SMA 窗口
     * @param breakoutTolerance     应用于区间边界的突破容忍度。
     * @param retestTolerance       应用于区间边界的重新测试容忍度
     * @param climaxThreshold       成交量达到的临界比率
     * @param dryUpThreshold        成交量减少的比例
     * @since 0.22.3
     */
    public WyckoffPhaseIndicator(BarSeries series, int precedingSwingBars, int followingSwingBars,
            int allowedEqualSwingBars, int volumeShortWindow, int volumeLongWindow, Num breakoutTolerance,
            Num retestTolerance, Num climaxThreshold, Num dryUpThreshold) {
        super(Objects.requireNonNull(series, "series"));
        int safePrecedingSwingBars = requireAtLeast("precedingSwingBars", precedingSwingBars, 1);
        int safeFollowingSwingBars = requireAtLeast("followingSwingBars", followingSwingBars, 0);
        int safeAllowedEqualSwingBars = requireAtLeast("allowedEqualSwingBars", allowedEqualSwingBars, 0);
        int safeVolumeShortWindow = requireAtLeast("volumeShortWindow", volumeShortWindow, 1);
        if (volumeLongWindow < safeVolumeShortWindow) {
            throw new IllegalArgumentException("volumeLongWindow must be greater than or equal to volumeShortWindow");
        }
        int safeVolumeLongWindow = volumeLongWindow;
        Num safeBreakoutTolerance = requireNonNegativeFinite("breakoutTolerance", breakoutTolerance);
        Num safeRetestTolerance = requireNonNegativeFinite("retestTolerance", retestTolerance);
        Num safeClimaxThreshold = requireNonNegativeFinite("climaxThreshold", climaxThreshold);
        Num safeDryUpThreshold = requireNonNegativeFinite("dryUpThreshold", dryUpThreshold);

        this.precedingSwingBars = safePrecedingSwingBars;
        this.followingSwingBars = safeFollowingSwingBars;
        this.allowedEqualSwingBars = safeAllowedEqualSwingBars;
        this.volumeShortWindow = safeVolumeShortWindow;
        this.volumeLongWindow = safeVolumeLongWindow;
        this.breakoutTolerance = safeBreakoutTolerance;
        this.retestTolerance = safeRetestTolerance;
        this.climaxThreshold = safeClimaxThreshold;
        this.dryUpThreshold = safeDryUpThreshold;
        this.structureTracker = new WyckoffStructureTracker(series, safePrecedingSwingBars, safeFollowingSwingBars,
                safeAllowedEqualSwingBars, this.breakoutTolerance);
        this.volumeProfile = new WyckoffVolumeProfile(series, safeVolumeShortWindow, safeVolumeLongWindow,
                this.climaxThreshold, this.dryUpThreshold);
        this.eventDetector = new WyckoffEventDetector(series, this.retestTolerance);
        this.structureSnapshots = new ConcurrentHashMap<>();
        this.lastTransitionIndices = new ConcurrentHashMap<>();
        this.revisionBoundCache = new RevisionBoundCache(series);
    }

    /**
     * 为该指标创建构建器。
     *
     * @param series 基础 K 线序列
     * @return 配置构建器。
     * @since 0.22.3
     */
    public static Builder builder(BarSeries series) {
        return new Builder(series);
    }

    /**
     * 在请求的索引处计算指标值。
     */
    @Override
    protected WyckoffPhase calculate(int index) {
        if (index < getBarSeries().getBeginIndex() + getCountOfUnstableBars()) {
            return WyckoffPhase.UNKNOWN;
        }
        revisionBoundCache.reconcileRetaining(lastTransitionIndices, structureSnapshots);
        final WyckoffStructureTracker.StructureSnapshot structure = structureTracker.snapshot(index);
        final WyckoffVolumeProfile.VolumeSnapshot volume = volumeProfile.snapshot(index);
        structureSnapshots.put(index, structure);

        final WyckoffPhase previous = index > getBarSeries().getBeginIndex() ? getValue(index - 1)
                : WyckoffPhase.UNKNOWN;
        final WyckoffPhase previousDecayed = previous.withConfidence(Math.max(0.0, previous.confidence() * 0.95));
        final EnumSet<WyckoffEvent> events = eventDetector.detect(index, structure, volume, previous);
        final WyckoffPhase next = transition(previousDecayed, events);

        final int previousTransitionIndex = index > getBarSeries().getBeginIndex()
                ? getLastPhaseTransitionIndex(index - 1)
                : -1;
        final int currentTransitionIndex = hasPhaseChanged(previous, next) ? index : previousTransitionIndex;
        lastTransitionIndices.put(index, currentTransitionIndex);
        return events.isEmpty() ? next : next.withLatestEventIndex(index);
    }

    /**
     * 返回其是否发生了相位变化
     */
    private boolean hasPhaseChanged(WyckoffPhase previous, WyckoffPhase next) {
        return previous.cycleType() != next.cycleType() || previous.phaseType() != next.phaseType();
    }

    /**
     * 实现过渡。
     */
    private WyckoffPhase transition(WyckoffPhase previous, EnumSet<WyckoffEvent> events) {
        WyckoffCycleType cycle = previous.cycleType();
        WyckoffPhaseType phase = previous.phaseType();
        double confidence = previous.confidence();
        boolean transitionedToDistributionPhaseC = false;

        if (events.contains(WyckoffEvent.SELLING_CLIMAX)) {
            cycle = WyckoffCycleType.ACCUMULATION;
            phase = WyckoffPhaseType.PHASE_A;
            confidence = Math.max(confidence, 0.4);
        }
        if (events.contains(WyckoffEvent.AUTOMATIC_RALLY) || events.contains(WyckoffEvent.SECONDARY_TEST)) {
            if (cycle == WyckoffCycleType.ACCUMULATION && phase.ordinal() <= WyckoffPhaseType.PHASE_B.ordinal()) {
                phase = WyckoffPhaseType.PHASE_B;
                confidence = Math.max(confidence, 0.55);
            }
        }
        if (events.contains(WyckoffEvent.SPRING) || events.contains(WyckoffEvent.LAST_POINT_OF_SUPPORT)) {
            if (cycle == WyckoffCycleType.ACCUMULATION && phase.ordinal() <= WyckoffPhaseType.PHASE_C.ordinal()) {
                phase = WyckoffPhaseType.PHASE_C;
                confidence = Math.max(confidence, 0.7);
            }
        }
        if (events.contains(WyckoffEvent.SIGN_OF_STRENGTH)) {
            if (cycle == WyckoffCycleType.ACCUMULATION && phase.ordinal() <= WyckoffPhaseType.PHASE_D.ordinal()) {
                phase = WyckoffPhaseType.PHASE_D;
                confidence = Math.max(confidence, 0.85);
            }
        }
        if (events.contains(WyckoffEvent.RANGE_BREAKOUT)) {
            if (cycle == WyckoffCycleType.ACCUMULATION && phase.ordinal() <= WyckoffPhaseType.PHASE_E.ordinal()) {
                phase = WyckoffPhaseType.PHASE_E;
                confidence = Math.max(confidence, 0.95);
            }
        }
        if (events.contains(WyckoffEvent.BUYING_CLIMAX)) {
            cycle = WyckoffCycleType.DISTRIBUTION;
            phase = WyckoffPhaseType.PHASE_A;
            confidence = Math.max(confidence, 0.4);
        }
        if (events.contains(WyckoffEvent.UPTHRUST) || events.contains(WyckoffEvent.SECONDARY_TEST)) {
            if (cycle == WyckoffCycleType.DISTRIBUTION && phase.ordinal() <= WyckoffPhaseType.PHASE_B.ordinal()) {
                phase = WyckoffPhaseType.PHASE_B;
                confidence = Math.max(confidence, 0.55);
            }
        }
        if (events.contains(WyckoffEvent.UPTHRUST_AFTER_DISTRIBUTION)
                || events.contains(WyckoffEvent.LAST_POINT_OF_SUPPLY)) {
            if (cycle == WyckoffCycleType.DISTRIBUTION && phase.ordinal() <= WyckoffPhaseType.PHASE_C.ordinal()) {
                transitionedToDistributionPhaseC = phase.ordinal() < WyckoffPhaseType.PHASE_C.ordinal();
                phase = WyckoffPhaseType.PHASE_C;
                confidence = Math.max(confidence, 0.7);
            }
        }
        if (events.contains(WyckoffEvent.RANGE_BREAKDOWN)) {
            if (cycle == WyckoffCycleType.DISTRIBUTION && phase.ordinal() <= WyckoffPhaseType.PHASE_E.ordinal()) {
                phase = WyckoffPhaseType.PHASE_E;
                confidence = Math.max(confidence, 0.95);
            }
        }
        if (events.contains(WyckoffEvent.LAST_POINT_OF_SUPPLY) && cycle == WyckoffCycleType.DISTRIBUTION
                && !transitionedToDistributionPhaseC && phase.ordinal() <= WyckoffPhaseType.PHASE_D.ordinal()) {
            phase = WyckoffPhaseType.PHASE_D;
            confidence = Math.max(confidence, 0.85);
        }
        if (confidence < 0.15) {
            cycle = WyckoffCycleType.UNKNOWN;
            phase = WyckoffPhaseType.PHASE_A;
        }
        return new WyckoffPhase(cycle, phase, Math.min(confidence, 1.0), previous.latestEventIndex());
    }

    /**
     * 返回在数值变得可靠之前所需的不稳定 K 线的数量。
     */
    @Override
    public int getCountOfUnstableBars() {
        return computeUnstableBars(precedingSwingBars, followingSwingBars, volumeLongWindow);
    }

    /**
     * 返回 {@code index} 的当前交易范围最高价。
     *
     * @param index K 线索引
     * @return 交易区间最高价或 {@code NaN}
     * @since 0.22.3
     */
    public Num getTradingRangeHigh(int index) {
        return ensureStructureSnapshot(index).rangeHigh();
    }

    /**
     * 返回 {@code index} 的当前交易区间低点。
     *
     * @param index K 线索引
     * @return 交易区间较低或 {@code NaN}
     * @since 0.22.3
     */
    public Num getTradingRangeLow(int index) {
        return ensureStructureSnapshot(index).rangeLow();
    }

    /**
     * 返回截至 {@code index} 为止观察到的最后一个阶段转变的索引。
     *
     * @param index K 线索引
     * @return 最后一个阶段转变的索引，或者如果尚未记录，则为 {@code -1}
     * @since 0.22.3
     */
    public int getLastPhaseTransitionIndex(int index) {
        revisionBoundCache.reconcileRetaining(lastTransitionIndices, structureSnapshots);
        final Integer transition = lastTransitionIndices.get(index);
        if (transition != null) {
            return transition;
        }
        int begin = getBarSeries().getBeginIndex();
        for (int i = index - 1; i >= begin; i--) {
            Integer priorTransition = lastTransitionIndices.get(i);
            if (priorTransition != null) {
                return priorTransition;
            }
        }
        return -1;
    }

    /**
     * 确保结构快照的准确性。
     */
    private WyckoffStructureTracker.StructureSnapshot ensureStructureSnapshot(int index) {
        revisionBoundCache.reconcileRetaining(lastTransitionIndices, structureSnapshots);
        WyckoffStructureTracker.StructureSnapshot snapshot = structureSnapshots.get(index);
        if (snapshot == null) {
            snapshot = structureTracker.snapshot(index);
            structureSnapshots.put(index, snapshot);
        }
        return snapshot;
    }

    /**
     * 进行验证并至少返回结果
     */
    private static int requireAtLeast(String parameterName, int value, int minimum) {
        if (value < minimum) {
            throw new IllegalArgumentException(parameterName + " must be greater than or equal to " + minimum);
        }
        return value;
    }

    /**
     * 验证并返回非负有限的数值。
     */
    private static Num requireNonNegativeFinite(String parameterName, Num value) {
        Num safeValue = Objects.requireNonNull(value, parameterName);
        if (Num.isNaNOrNull(safeValue) || safeValue.isNegative()) {
            throw new IllegalArgumentException(parameterName + " must be finite and >= 0");
        }
        return safeValue;
    }

    /**
     * 计算不稳定的 K 线。
     */
    private static int computeUnstableBars(int precedingSwingBars, int followingSwingBars, int volumeLongWindow) {
        return Math.max(precedingSwingBars + followingSwingBars, Math.max(0, volumeLongWindow - 1));
    }

    /**
     * {@link WyckoffPhaseIndicator} 的流利构建器。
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
         * @param precedingSwingBars Swing 点之前的 K 线
         * @param followingSwingBars Swing 点之后的 K 线
         * @param allowedEqualBars   在波段检测中允许存在的相等 K 线的数量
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
         * @param shortWindow 短期成交量 SMA 窗口
         * @param longWindow  长期成交量 SMA 窗口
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
         * 构建已配置的指标。
         *
         * @return WyckoffPhaseIndicator 实例
         * @since 0.22.3
         */
        public WyckoffPhaseIndicator build() {
            return new WyckoffPhaseIndicator(series, precedingSwingBars, followingSwingBars, allowedEqualSwingBars,
                    volumeShortWindow, volumeLongWindow, breakoutTolerance, retestTolerance, climaxThreshold,
                    dryUpThreshold);
        }
    }
}
