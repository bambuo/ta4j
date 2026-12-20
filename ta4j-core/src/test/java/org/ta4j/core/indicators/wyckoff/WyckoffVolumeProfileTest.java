/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.wyckoff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.ta4j.core.num.NaN.NaN;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class WyckoffVolumeProfileTest extends AbstractIndicatorTest<BarSeries, Num> {

    private BarSeries series;

    /**
     * 创建一个新的 WyckoffVolumeProfileTest 实例。
     */
    public WyckoffVolumeProfileTest(NumFactory numFactory) {
        super(numFactory);
    }

    /**
     * 初始化这些场景中使用的测试夹具。
     */
    @BeforeEach
    public void setUp() {
        series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBar(series, 100);
        addBar(series, 110);
        addBar(series, 120);
        addBar(series, 80);
        addBar(series, 60);
        addBar(series, 420);
    }

    /**
     * 验证识别高潮期和干涸条件。
     */
    @Test
    public void shouldIdentifyClimaxAndDryUpConditions() {
        var profile = new WyckoffVolumeProfile(series, 2, 4, numOf(1.4), numOf(0.8));

        var dryUpSnapshot = profile.snapshot(4);
        var expectedDryUpRatio = numOf(80).plus(numOf(60))
                .dividedBy(numOf(2))
                .dividedBy(numOf(110).plus(numOf(120)).plus(numOf(80)).plus(numOf(60)).dividedBy(numOf(4)));
        assertThat(dryUpSnapshot.relativeVolume()).isEqualByComparingTo(expectedDryUpRatio);
        assertThat(dryUpSnapshot.dryUp()).isTrue();
        assertThat(dryUpSnapshot.climax()).isFalse();

        var climaxSnapshot = profile.snapshot(5);
        var expectedClimaxRatio = numOf(60).plus(numOf(420))
                .dividedBy(numOf(2))
                .dividedBy(numOf(120).plus(numOf(80)).plus(numOf(60)).plus(numOf(420)).dividedBy(numOf(4)));
        assertThat(climaxSnapshot.relativeVolume()).isEqualByComparingTo(expectedClimaxRatio);
        assertThat(climaxSnapshot.climax()).isTrue();
        assertThat(climaxSnapshot.dryUp()).isFalse();
    }

    /**
     * 验证成交量为 NaN 时返回空快照。
     */
    @Test
    public void shouldReturnEmptySnapshotWhenVolumeIsNaN() {
        var nanSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        nanSeries.barBuilder().openPrice(1).highPrice(1.1).lowPrice(0.9).closePrice(1.0).volume(NaN).add();
        var profile = new WyckoffVolumeProfile(nanSeries, 1, 2, numOf(1.2), numOf(0.8));

        var snapshot = profile.snapshot(nanSeries.getEndIndex());
        assertThat(snapshot.volume().isNaN()).isTrue();
        assertThat(snapshot.relativeVolume().isNaN()).isTrue();
        assertThat(snapshot.climax()).isFalse();
        assertThat(snapshot.dryUp()).isFalse();
    }

    /**
     * 该公式用于验证需要设置正仓窗口。
     */
    @Test
    public void shouldRequirePositiveShortWindow() {
        assertThrows(IllegalArgumentException.class,
                () -> new WyckoffVolumeProfile(series, 0, 1, numOf(1.2), numOf(0.8)));
    }

    /**
     * 验证需要较长的窗口，且长度不小于较短的窗口。
     */
    @Test
    public void shouldRequireLongWindowNotShorterThanShortWindow() {
        assertThrows(IllegalArgumentException.class,
                () -> new WyckoffVolumeProfile(series, 3, 2, numOf(1.2), numOf(0.8)));
    }

    /**
     * 验证能够优雅地处理处理不可用的情况
     */
    @Test
    public void shouldHandleUnavailableAveragesGracefully() {
        var shortOnlySeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        shortOnlySeries.barBuilder().openPrice(1).highPrice(1.1).lowPrice(0.9).closePrice(1.0).volume(0).add();
        var profile = new WyckoffVolumeProfile(shortOnlySeries, 1, 1, numOf(1.2), numOf(0.8));

        var zeroVolumeSnapshot = profile.snapshot(shortOnlySeries.getEndIndex());
        assertThat(zeroVolumeSnapshot.volume()).isEqualByComparingTo(numOf(0));
        assertThat(zeroVolumeSnapshot.relativeVolume().isNaN()).isTrue();
        assertThat(zeroVolumeSnapshot.climax()).isFalse();
        assertThat(zeroVolumeSnapshot.dryUp()).isFalse();

        var missingAverageSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        missingAverageSeries.barBuilder().openPrice(1).highPrice(1.1).lowPrice(0.9).closePrice(1.0).volume(10).add();
        var missingAverageProfile = new WyckoffVolumeProfile(missingAverageSeries, 1, 3, numOf(1.2), numOf(0.8));

        var missingAverageSnapshot = missingAverageProfile.snapshot(missingAverageSeries.getEndIndex());
        assertThat(missingAverageSnapshot.volume()).isEqualByComparingTo(numOf(10));
        assertThat(missingAverageSnapshot.relativeVolume()).isEqualByComparingTo(numOf(1));
        assertThat(missingAverageSnapshot.climax()).isFalse();
        assertThat(missingAverageSnapshot.dryUp()).isFalse();
    }

    /**
     * 添加 K 线。
     */
    private void addBar(BarSeries target, double volume) {
        target.barBuilder().openPrice(1).highPrice(1.1).lowPrice(0.9).closePrice(1.0).volume(volume).add();
    }
}
