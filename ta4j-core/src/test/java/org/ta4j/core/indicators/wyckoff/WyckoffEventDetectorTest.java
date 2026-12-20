/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.wyckoff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ta4j.core.num.NaN.NaN;

import java.util.EnumSet;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class WyckoffEventDetectorTest extends AbstractIndicatorTest<BarSeries, Num> {

    private BarSeries series;

    /**
     * 创建一个新的 WyckoffEventDetectorTest 实例。
     */
    public WyckoffEventDetectorTest(NumFactory numFactory) {
        super(numFactory);
    }

    /**
     * 初始化这些场景中使用的测试夹具。
     */
    @BeforeEach
    public void setUp() {
        series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBar(series, 11.0, 12.0, 10.5, 11.5);
        addBar(series, 10.5, 11.0, 10.0, 10.6);
        addBar(series, 9.8, 10.2, 9.0, 9.4);
        addBar(series, 10.0, 10.5, 9.5, 10.2);
        addBar(series, 10.6, 11.3, 10.4, 11.3);
        addBar(series, 10.2, 10.6, 10.0, 10.4);
        addBar(series, 9.6, 9.9, 9.1, 9.3);
    }

    /**
     * 验证在范围形成之前检测到极端高点。
     */
    @Test
    public void shouldDetectClimaxExtremesBeforeRangeForms() {
        var detector = new WyckoffEventDetector(series, numOf(0.05));
        var structure = new WyckoffStructureTracker.StructureSnapshot(NaN, NaN, -1, -1, NaN, false, false, false);
        var volume = new WyckoffVolumeProfile.VolumeSnapshot(numOf(9000), numOf(2.0), true, false);

        EnumSet<WyckoffEvent> events = detector.detect(2, structure, volume, WyckoffPhase.UNKNOWN);

        assertThat(events).containsExactly(WyckoffEvent.SELLING_CLIMAX);
    }

    /**
     * 验证是否能够检测区间突破以及强势信号的迹象。
     */
    @Test
    public void shouldDetectRangeBreakoutAndSignOfStrength() {
        var detector = new WyckoffEventDetector(series, numOf(0.05));
        var structure = new WyckoffStructureTracker.StructureSnapshot(numOf(9.0), numOf(11.0), 2, 4, numOf(11.3), false,
                true, false);
        var volume = new WyckoffVolumeProfile.VolumeSnapshot(numOf(1200), numOf(1.6), true, false);
        var previous = new WyckoffPhase(WyckoffCycleType.ACCUMULATION, WyckoffPhaseType.PHASE_C, 0.7, -1);

        EnumSet<WyckoffEvent> events = detector.detect(4, structure, volume, previous);

        assertThat(events).containsExactlyInAnyOrder(WyckoffEvent.RANGE_BREAKOUT, WyckoffEvent.SIGN_OF_STRENGTH);
    }

    /**
     * 验证是否检测到干涸支撑和二次测试。
     */
    @Test
    public void shouldDetectDryUpSupportAndSecondaryTest() {
        var detector = new WyckoffEventDetector(series, numOf(0.05));
        var structure = new WyckoffStructureTracker.StructureSnapshot(numOf(10.0), numOf(11.0), 3, 4, numOf(10.3), true,
                false, false);
        var dryUpVolume = new WyckoffVolumeProfile.VolumeSnapshot(numOf(800), numOf(0.7), false, true);

        EnumSet<WyckoffEvent> dryUpEvents = detector.detect(5, structure, dryUpVolume,
                new WyckoffPhase(WyckoffCycleType.ACCUMULATION, WyckoffPhaseType.PHASE_B, 0.55, -1));
        assertThat(dryUpEvents).contains(WyckoffEvent.LAST_POINT_OF_SUPPORT);
        assertThat(dryUpEvents).doesNotContain(WyckoffEvent.SECONDARY_TEST);

        var neutralVolume = new WyckoffVolumeProfile.VolumeSnapshot(numOf(900), numOf(1.0), false, false);
        EnumSet<WyckoffEvent> neutralEvents = detector.detect(5, structure, neutralVolume,
                new WyckoffPhase(WyckoffCycleType.ACCUMULATION, WyckoffPhaseType.PHASE_B, 0.55, -1));
        assertThat(neutralEvents).contains(WyckoffEvent.SECONDARY_TEST);
    }

    /**
     * 验证在分配后检测到上涨趋势。
     */
    @Test
    public void shouldDetectUpthrustAfterDistribution() {
        var detector = new WyckoffEventDetector(series, numOf(0.05));
        var structure = new WyckoffStructureTracker.StructureSnapshot(numOf(10.0), numOf(11.5), 3, 4, numOf(11.6),
                false, true, false);
        var volume = new WyckoffVolumeProfile.VolumeSnapshot(numOf(600), numOf(0.6), false, true);

        EnumSet<WyckoffEvent> events = detector.detect(4, structure, volume,
                new WyckoffPhase(WyckoffCycleType.DISTRIBUTION, WyckoffPhaseType.PHASE_C, 0.7, -1));

        assertThat(events).contains(WyckoffEvent.UPTHRUST_AFTER_DISTRIBUTION);
        assertThat(events).contains(WyckoffEvent.RANGE_BREAKOUT);
        assertThat(events).contains(WyckoffEvent.UPTHRUST);
    }

    /**
     * 验证仅在与前一周期一致时才会出现峰值
     */
    @Test
    public void shouldOnlyFlagClimaxesWhenCompatibleWithPriorCycle() {
        var detector = new WyckoffEventDetector(series, numOf(0.05));
        var structure = new WyckoffStructureTracker.StructureSnapshot(numOf(10.0), numOf(11.5), 2, 4, numOf(10.05),
                true, false, false);
        var volume = new WyckoffVolumeProfile.VolumeSnapshot(numOf(600), numOf(2.0), true, false);

        EnumSet<WyckoffEvent> distributionEvents = detector.detect(3, structure, volume,
                new WyckoffPhase(WyckoffCycleType.DISTRIBUTION, WyckoffPhaseType.PHASE_B, 0.6, -1));
        assertThat(distributionEvents).doesNotContain(WyckoffEvent.SELLING_CLIMAX);

        EnumSet<WyckoffEvent> accumulationEvents = detector.detect(3, structure, volume,
                new WyckoffPhase(WyckoffCycleType.ACCUMULATION, WyckoffPhaseType.PHASE_B, 0.6, -1));
        assertThat(accumulationEvents).contains(WyckoffEvent.SELLING_CLIMAX);
    }

    /**
     * 验证在范围形成之前仅检测新的极端值。
     */
    @Test
    public void shouldDetectOnlyNewExtremesBeforeRangeForms() {
        var detector = new WyckoffEventDetector(series, numOf(0.05));
        var structure = new WyckoffStructureTracker.StructureSnapshot(NaN, NaN, -1, -1, NaN, false, false, false);
        var volume = new WyckoffVolumeProfile.VolumeSnapshot(numOf(1000), numOf(2.0), true, false);

        EnumSet<WyckoffEvent> firstBarEvents = detector.detect(0, structure, volume, WyckoffPhase.UNKNOWN);
        assertThat(firstBarEvents).contains(WyckoffEvent.BUYING_CLIMAX);
        assertThat(firstBarEvents).contains(WyckoffEvent.SELLING_CLIMAX);

        EnumSet<WyckoffEvent> secondBarEvents = detector.detect(1, structure, volume, WyckoffPhase.UNKNOWN);
        assertThat(secondBarEvents).containsExactly(WyckoffEvent.SELLING_CLIMAX);
    }

    /**
     * 验证在长序列中检测极端值时不会出现递归溢出。
     */
    @Test
    public void shouldDetectExtremesOnLongSeriesWithoutRecursiveOverflow() {
        BarSeries longSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 12000; i++) {
            double base = 200 - (i * 0.001);
            addBar(longSeries, base + 0.5, base + 1.0, base - 1.0, base);
        }
        var detector = new WyckoffEventDetector(longSeries, numOf(0.05));
        var structure = new WyckoffStructureTracker.StructureSnapshot(NaN, NaN, -1, -1, NaN, false, false, false);
        var volume = new WyckoffVolumeProfile.VolumeSnapshot(numOf(1000), numOf(2.0), true, false);

        EnumSet<WyckoffEvent> events = detector.detect(longSeries.getEndIndex(), structure, volume,
                WyckoffPhase.UNKNOWN);

        assertThat(events).contains(WyckoffEvent.SELLING_CLIMAX);
    }

    /**
     * 验证在替换中间序列 K 线后，缓存的极端扫描是否会刷新。
     */
    @Test
    public void shouldMatchFreshDetectorAfterBarReplacement() {
        var detector = new WyckoffEventDetector(series, numOf(0.05));
        var structure = new WyckoffStructureTracker.StructureSnapshot(NaN, NaN, -1, -1, NaN, false, false, false);
        var volume = new WyckoffVolumeProfile.VolumeSnapshot(numOf(9000), numOf(2.0), true, false);

        // 用原始 K 线填充极端缓存。
        detector.detect(3, structure, volume, WyckoffPhase.UNKNOWN);

        ((BaseBarSeries) series).replaceBar(2,
                series.barBuilder()
                        .openPrice(10.4)
                        .highPrice(10.6)
                        .lowPrice(10.1)
                        .closePrice(10.3)
                        .volume(1000)
                        .build());

        // 替换 K 线在保持有效的 OHLC 形态的同时，其开盘价与收盘价之间的差距仍然为 10.1。
        // 其低点仍然高于缓存中的最低点 9.0，因此只有修正值
        // 协调可以刷新缓存；一个已缓存的探测器和一个新的探测器必须一致。
        var fresh = new WyckoffEventDetector(series, numOf(0.05));
        EnumSet<WyckoffEvent> cached = detector.detect(3, structure, volume, WyckoffPhase.UNKNOWN);
        EnumSet<WyckoffEvent> expected = fresh.detect(3, structure, volume, WyckoffPhase.UNKNOWN);

        assertThat(cached).isEqualTo(expected);
        assertThat(cached).contains(WyckoffEvent.SELLING_CLIMAX);
    }

    /**
     * 添加 K 线。
     */
    private void addBar(BarSeries target, double open, double high, double low, double close) {
        target.barBuilder().openPrice(open).highPrice(high).lowPrice(low).closePrice(close).volume(1000).add();
    }
}
