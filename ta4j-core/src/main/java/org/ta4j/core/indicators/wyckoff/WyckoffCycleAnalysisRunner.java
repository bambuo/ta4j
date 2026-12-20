/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.wyckoff;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.analysis.AnalysisRunner;
import org.ta4j.core.analysis.SeriesSelector;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * Runs Wyckoff 周期一次性分析，可以应用于一个或多个级别或配置。
 *
 * <p>
 * 这是用于工作流的分析入口点，在这里您希望获得完整的快照（相位转换以及最新的推断状态），而不是每 K 线一个指标的输出。
 *
 * <p>
 * 如需以指标形式查看（规则/策略和图表叠加），请使用 {@link WyckoffCycleFacade}。
 *
 * <h2>度</h2>度
 * <p>
 * 与艾略特波浪不同，此包未定义规范的枚举级别。
 * 该分析将“度数”视为与基础配置相比的配置偏移量：较高度的偏移通常采用更粗糙的波段检测方式和更长的成交量窗口；较低度的偏移通常采用更精细的波段检测方式和更短的窗口。
 *
 * <p>
 * 默认的 {@link DegreeConfigurationProvider} 基于度偏移应用了一个小的线性缩放。为了获得完全控制，可以通过
 * {@link Builder#configurationProvider} 提供一个自定义配置提供者。
 *
 * @since 0.22.4
 */
public final class WyckoffCycleAnalysisRunner {

    /**
     * 从基础配置生成特定程度的配置。
     *
     * @since 0.22.4
     */
    @FunctionalInterface
    public interface DegreeConfigurationProvider {

        /**
         * 返回用于 {@code degreeOffset} 的配置
         *
         * @param series            本次筛选出的序列
         * @param degreeOffset      度数偏移（基数为 {@code 0}）
         * @param baseConfiguration 标准化为系列 {@link NumFactory} 的基础配置
         * @return 度数偏移配置
         * @since 0.22.4
         */
        WyckoffCycleAnalysisResult.DegreeConfiguration configurationFor(BarSeries series, int degreeOffset,
                WyckoffCycleAnalysisResult.DegreeConfiguration baseConfiguration);
    }

    private static final int DEFAULT_PRECEDING_SWING_BARS = 3;
    private static final int DEFAULT_FOLLOWING_SWING_BARS = 3;
    private static final int DEFAULT_ALLOWED_EQUAL_SWING_BARS = 1;
    private static final int DEFAULT_VOLUME_SHORT_WINDOW = 5;
    private static final int DEFAULT_VOLUME_LONG_WINDOW = 20;
    private static final double DEFAULT_BREAKOUT_TOLERANCE = 0.02;
    private static final double DEFAULT_RETEST_TOLERANCE = 0.05;
    private static final double DEFAULT_CLIMAX_THRESHOLD = 1.6;
    private static final double DEFAULT_DRY_UP_THRESHOLD = 0.7;

    private final int baseDegreeOffset;
    private final int higherDegrees;
    private final int lowerDegrees;
    private final SeriesSelector<Integer> seriesSelector;
    private final DegreeConfigurationProvider configurationProvider;
    private final AnalysisRunner<WyckoffCycleAnalysisResult.DegreeConfiguration, WyckoffCycleAnalysisResult.CycleSnapshot> analysisRunner;

    private final int precedingSwingBars;
    private final int followingSwingBars;
    private final int allowedEqualSwingBars;
    private final int volumeShortWindow;
    private final int volumeLongWindow;
    private final Number breakoutTolerance;
    private final Number retestTolerance;
    private final Number climaxThreshold;
    private final Number dryUpThreshold;

    /**
     * 创建一个新的 WyckoffCycleAnalysisRunner 实例。
     */
    private WyckoffCycleAnalysisRunner(final Builder builder) {
        this.baseDegreeOffset = 0;
        this.higherDegrees = builder.higherDegrees;
        this.lowerDegrees = builder.lowerDegrees;
        this.seriesSelector = builder.seriesSelector == null ? defaultSeriesSelector() : builder.seriesSelector;
        this.configurationProvider = builder.configurationProvider == null ? defaultDegreeConfigurationProvider()
                : builder.configurationProvider;
        this.analysisRunner = builder.analysisRunner == null ? this::runDefaultAnalysis : builder.analysisRunner;

        this.precedingSwingBars = builder.precedingSwingBars;
        this.followingSwingBars = builder.followingSwingBars;
        this.allowedEqualSwingBars = builder.allowedEqualSwingBars;
        this.volumeShortWindow = builder.volumeShortWindow;
        this.volumeLongWindow = builder.volumeLongWindow;
        this.breakoutTolerance = builder.breakoutTolerance;
        this.retestTolerance = builder.retestTolerance;
        this.climaxThreshold = builder.climaxThreshold;
        this.dryUpThreshold = builder.dryUpThreshold;
    }

    /**
     * 创建一个新的构建器
     *
     * @return 构建器
     * @since 0.22.4
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * 对提供的序列进行运行分析。
     *
     * <p>
     * 结果始终包含基础度分析。如果 {@link Builder#higherDegrees(int)} 或
     * {@link Builder#lowerDegrees(int)} 被配置为正值，则包含支持度分析。
     *
     * @param series 根序列
     * @return 分析结果
     * @since 0.22.4
     */
    public WyckoffCycleAnalysisResult analyze(final BarSeries series) {
        Objects.requireNonNull(series, "series");
        if (series.isEmpty()) {
            throw new IllegalArgumentException("series cannot be empty");
        }

        final List<String> notes = new ArrayList<>();
        final List<Integer> degreeOffsets = degreeOffsetsToAnalyze(higherDegrees, lowerDegrees);
        final List<WyckoffCycleAnalysisResult.DegreeAnalysis> analyses = new ArrayList<>(degreeOffsets.size());

        WyckoffCycleAnalysisResult.DegreeAnalysis baseAnalysis = null;

        for (final int offset : degreeOffsets) {
            final BarSeries selected = seriesSelector.select(series, offset);
            if (selected == null || selected.isEmpty()) {
                notes.add("Skipped degreeOffset=" + offset + " analysis: selected series was empty");
                continue;
            }

            final Duration barDuration = safeBarDuration(selected);
            final int barCount = selected.getBarCount();

            final WyckoffCycleAnalysisResult.DegreeConfiguration baseConfiguration = baseConfiguration(selected);
            final WyckoffCycleAnalysisResult.DegreeConfiguration configuration = configurationProvider
                    .configurationFor(selected, offset, baseConfiguration);
            if (configuration == null) {
                notes.add("Skipped degreeOffset=" + offset + " analysis: configuration provider returned null");
                continue;
            }

            final WyckoffCycleAnalysisResult.CycleSnapshot snapshot = analysisRunner.analyze(selected, configuration);
            if (snapshot == null) {
                notes.add("Skipped degreeOffset=" + offset + " analysis: runner returned null snapshot");
                continue;
            }

            final WyckoffCycleAnalysisResult.DegreeAnalysis degreeAnalysis = new WyckoffCycleAnalysisResult.DegreeAnalysis(
                    offset, barCount, barDuration, configuration, snapshot);
            analyses.add(degreeAnalysis);

            if (offset == baseDegreeOffset) {
                baseAnalysis = degreeAnalysis;
            }
        }

        if (baseAnalysis == null) {
            throw new IllegalStateException("Base degreeOffset=" + baseDegreeOffset + " analysis was not available");
        }

        return new WyckoffCycleAnalysisResult(baseDegreeOffset, analyses, notes);
    }

    private WyckoffCycleAnalysisResult.CycleSnapshot runDefaultAnalysis(final BarSeries series,
            final WyckoffCycleAnalysisResult.DegreeConfiguration configuration) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(configuration, "configuration");

        final WyckoffCycleFacade facade = WyckoffCycleFacade.builder(series)
                .withSwingConfiguration(configuration.precedingSwingBars(), configuration.followingSwingBars(),
                        configuration.allowedEqualSwingBars())
                .withVolumeWindows(configuration.volumeShortWindow(), configuration.volumeLongWindow())
                .withTolerances(configuration.breakoutTolerance(), configuration.retestTolerance())
                .withVolumeThresholds(configuration.climaxThreshold(), configuration.dryUpThreshold())
                .build();

        final WyckoffPhaseIndicator indicator = facade.phase();
        final int beginIndex = series.getBeginIndex();
        final int endIndex = series.getEndIndex();
        final int unstableBars = indicator.getCountOfUnstableBars();
        final int startIndex = beginIndex + unstableBars;

        final List<WyckoffCycleAnalysisResult.PhaseTransition> transitions = new ArrayList<>();
        if (startIndex <= endIndex) {
            for (int i = startIndex; i <= endIndex; i++) {
                final WyckoffPhase phase = indicator.getValue(i);
                if (phase == null || phase.cycleType() == WyckoffCycleType.UNKNOWN) {
                    continue;
                }
                if (facade.lastPhaseTransitionIndex(i) != i) {
                    continue;
                }
                transitions.add(new WyckoffCycleAnalysisResult.PhaseTransition(i, phase, facade.tradingRangeLow(i),
                        facade.tradingRangeHigh(i)));
            }
        }

        final WyckoffPhase finalPhase = indicator.getValue(endIndex);
        final Num rangeLow = facade.tradingRangeLow(endIndex);
        final Num rangeHigh = facade.tradingRangeHigh(endIndex);
        final int lastTransitionIndex = facade.lastPhaseTransitionIndex(endIndex);

        return new WyckoffCycleAnalysisResult.CycleSnapshot(startIndex, endIndex, unstableBars, finalPhase, rangeLow,
                rangeHigh, lastTransitionIndex, transitions);
    }

    /**
     * 实现基础配置。
     */
    private WyckoffCycleAnalysisResult.DegreeConfiguration baseConfiguration(BarSeries series) {
        final NumFactory numFactory = series.numFactory();
        return new WyckoffCycleAnalysisResult.DegreeConfiguration(precedingSwingBars, followingSwingBars,
                allowedEqualSwingBars, volumeShortWindow, volumeLongWindow, numFactory.numOf(breakoutTolerance),
                numFactory.numOf(retestTolerance), numFactory.numOf(climaxThreshold), numFactory.numOf(dryUpThreshold));
    }

    /**
     * 实现安全的 K 线持续时间。
     */
    private static Duration safeBarDuration(BarSeries series) {
        Duration duration = series.getFirstBar().getTimePeriod();
        return duration == null ? Duration.ZERO : duration;
    }

    /**
     * 实现了级别偏移以进行分析
     */
    private static List<Integer> degreeOffsetsToAnalyze(final int higher, final int lower) {
        final int safeHigher = Math.max(0, higher);
        final int safeLower = Math.max(0, lower);

        final List<Integer> offsets = new ArrayList<>(safeHigher + 1 + safeLower);
        for (int i = safeHigher; i >= 1; i--) {
            offsets.add(i);
        }
        offsets.add(0);
        for (int i = 1; i <= safeLower; i++) {
            offsets.add(-i);
        }
        return List.copyOf(offsets);
    }

    /**
     * 构建默认的序列选择器。
     */
    private static SeriesSelector<Integer> defaultSeriesSelector() {
        return (series, degreeOffset) -> {
            Objects.requireNonNull(series, "series");
            if (degreeOffset == 0) {
                return series;
            }
            return series;
        };
    }

    /**
     * 构建默认的度配置提供程序。
     */
    private static DegreeConfigurationProvider defaultDegreeConfigurationProvider() {
        return (series, degreeOffset, baseConfiguration) -> {
            Objects.requireNonNull(series, "series");
            Objects.requireNonNull(baseConfiguration, "baseConfiguration");
            if (degreeOffset == 0) {
                return baseConfiguration;
            }
            int precedingSwingBars = Math.max(1, baseConfiguration.precedingSwingBars() + degreeOffset);
            int followingSwingBars = Math.max(0, baseConfiguration.followingSwingBars() + degreeOffset);
            int allowedEqualSwingBars = Math.max(0, baseConfiguration.allowedEqualSwingBars());

            int volumeShortWindow = Math.max(1, baseConfiguration.volumeShortWindow() + degreeOffset);
            int desiredLongWindow = baseConfiguration.volumeLongWindow() + (2 * degreeOffset);
            int volumeLongWindow = Math.max(volumeShortWindow, desiredLongWindow);

            return new WyckoffCycleAnalysisResult.DegreeConfiguration(precedingSwingBars, followingSwingBars,
                    allowedEqualSwingBars, volumeShortWindow, volumeLongWindow, baseConfiguration.breakoutTolerance(),
                    baseConfiguration.retestTolerance(), baseConfiguration.climaxThreshold(),
                    baseConfiguration.dryUpThreshold());
        };
    }

    /**
     * {@link WyckoffCycleAnalysisRunner} 的构建器
     *
     * @since 0.22.4
     */
    public static final class Builder {

        private int higherDegrees;
        private int lowerDegrees;
        private SeriesSelector<Integer> seriesSelector;
        private DegreeConfigurationProvider configurationProvider;
        private AnalysisRunner<WyckoffCycleAnalysisResult.DegreeConfiguration, WyckoffCycleAnalysisResult.CycleSnapshot> analysisRunner;

        private int precedingSwingBars = DEFAULT_PRECEDING_SWING_BARS;
        private int followingSwingBars = DEFAULT_FOLLOWING_SWING_BARS;
        private int allowedEqualSwingBars = DEFAULT_ALLOWED_EQUAL_SWING_BARS;
        private int volumeShortWindow = DEFAULT_VOLUME_SHORT_WINDOW;
        private int volumeLongWindow = DEFAULT_VOLUME_LONG_WINDOW;
        private Number breakoutTolerance = DEFAULT_BREAKOUT_TOLERANCE;
        private Number retestTolerance = DEFAULT_RETEST_TOLERANCE;
        private Number climaxThreshold = DEFAULT_CLIMAX_THRESHOLD;
        private Number dryUpThreshold = DEFAULT_DRY_UP_THRESHOLD;

        /**
         * 实现了构建器。
         */
        private Builder() {
        }

        /**
         * 设置应分析多少高阶偏移量。
         *
         * @param higherDegrees 更高阶偏移的数量
         * @return 构建器
         * @since 0.22.4
         */
        public Builder higherDegrees(int higherDegrees) {
            this.higherDegrees = higherDegrees;
            return this;
        }

        /**
         * 设置应分析多少低阶偏移量。
         *
         * @param lowerDegrees 较低度偏移的数量
         * @return 构建器
         * @since 0.22.4
         */
        public Builder lowerDegrees(int lowerDegrees) {
            this.lowerDegrees = lowerDegrees;
            return this;
        }

        /**
         * 设置用于提供特定阶段数据切片的系列选择器。
         *
         * @param seriesSelector 系列选择器
         * @return 构建器
         * @since 0.22.4
         */
        public Builder seriesSelector(SeriesSelector<Integer> seriesSelector) {
            this.seriesSelector = seriesSelector;
            return this;
        }

        /**
         * 设置用于推导特定度数的配置的配置提供程序。
         *
         * @param configurationProvider 配置提供程序
         * @return 构建器
         * @since 0.22.4
         */
        public Builder configurationProvider(DegreeConfigurationProvider configurationProvider) {
            this.configurationProvider = configurationProvider;
            return this;
        }

        /**
         * 设置用于执行单度分析的分析执行器。
         *
         * @param analysisRunner 分析执行器
         * @return 构建器
         * @since 0.22.4
         */
        public Builder analysisRunner(
                AnalysisRunner<WyckoffCycleAnalysisResult.DegreeConfiguration, WyckoffCycleAnalysisResult.CycleSnapshot> analysisRunner) {
            this.analysisRunner = analysisRunner;
            return this;
        }

        /**
         * 设置波段拐点配置。
         *
         * @param precedingSwingBars 在波段拐点之前的 K 线（必须是 {@code >= 1}）
         * @param followingSwingBars 在 Swing 点之后的 K 线（必须是 {@code >= 0}）
         * @param allowedEqualBars   在波段检测中允许出现的相等 K 线数量（必须为 {@code >= 0}）
         * @return 构建器
         * @since 0.22.4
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
         * @since 0.22.4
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
         * @param breakoutTolerance 将突破容忍度应用于区间边界（必须是有限的，且 {@code >= 0}）
         * @param retestTolerance   对区间边界应用的重新测试容忍度（必须是有限的，且不小于 {@code >= 0}）
         * @return 构建器
         * @since 0.22.4
         */
        public Builder withTolerances(Number breakoutTolerance, Number retestTolerance) {
            Objects.requireNonNull(breakoutTolerance, "breakoutTolerance");
            Objects.requireNonNull(retestTolerance, "retestTolerance");
            double breakout = breakoutTolerance.doubleValue();
            double retest = retestTolerance.doubleValue();
            if (!Double.isFinite(breakout) || breakout < 0.0) {
                throw new IllegalArgumentException("breakoutTolerance must be finite and >= 0");
            }
            if (!Double.isFinite(retest) || retest < 0.0) {
                throw new IllegalArgumentException("retestTolerance must be finite and >= 0");
            }
            this.breakoutTolerance = breakoutTolerance;
            this.retestTolerance = retestTolerance;
            return this;
        }

        /**
         * 设置成交量高潮点和干涸阈值。
         *
         * @param climaxThreshold 比率超过该数值时，成交量被视为阶段性高点（该数值必须为有限数值，且大于等于 {@code >= 0}）。
         * @param dryUpThreshold  低于此比例的成交量被视为逐渐减少（该比例必须为有限数值，且不小于 {@code >= 0}）。
         * @return 构建器
         * @since 0.22.4
         */
        public Builder withVolumeThresholds(Number climaxThreshold, Number dryUpThreshold) {
            Objects.requireNonNull(climaxThreshold, "climaxThreshold");
            Objects.requireNonNull(dryUpThreshold, "dryUpThreshold");
            double climax = climaxThreshold.doubleValue();
            double dryUp = dryUpThreshold.doubleValue();
            if (!Double.isFinite(climax) || climax < 0.0) {
                throw new IllegalArgumentException("climaxThreshold must be finite and >= 0");
            }
            if (!Double.isFinite(dryUp) || dryUp < 0.0) {
                throw new IllegalArgumentException("dryUpThreshold must be finite and >= 0");
            }
            this.climaxThreshold = climaxThreshold;
            this.dryUpThreshold = dryUpThreshold;
            return this;
        }

        /**
         * 构建配置好的分析编排器。
         *
         * @return 分析实例
         * @since 0.22.4
         */
        public WyckoffCycleAnalysisRunner build() {
            return new WyckoffCycleAnalysisRunner(this);
        }
    }
}
