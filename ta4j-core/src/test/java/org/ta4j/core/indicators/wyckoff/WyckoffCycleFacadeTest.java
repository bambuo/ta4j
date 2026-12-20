/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.wyckoff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.ConstrainedSeriesSupport;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class WyckoffCycleFacadeTest extends AbstractIndicatorTest<BarSeries, Num> {

    private BarSeries series;

    /**
     * 创建一个新的 WyckoffCycleFacadeTest 实例。
     */
    public WyckoffCycleFacadeTest(NumFactory numFactory) {
        super(numFactory);
    }

    /**
     * 初始化这些场景中使用的测试夹具。
     */
    @BeforeEach
    public void setUp() {
        series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBar(series, 101, 102, 100, 101, 800);
        addBar(series, 103, 104, 101, 103, 900);
        addBar(series, 100, 101, 99, 100, 900);
        addBar(series, 82, 83, 79, 80, 5000);
        addBar(series, 92, 93, 85, 91, 1500);
        addBar(series, 84, 85, 80, 82, 500);
        addBar(series, 95, 96, 90, 93, 1500);
        addBar(series, 108, 111, 105, 110, 2600);
        addBar(series, 112, 115, 109, 114, 1800);
    }

    /**
     * 验证是否包含暴露阶段和交易区间信息。
     */
    @Test
    public void shouldExposePhaseAndTradingRangeInformation() {
        WyckoffCycleFacade facade = WyckoffCycleFacade.builder(series)
                .withSwingConfiguration(1, 1, 0)
                .withVolumeWindows(1, 4)
                .withTolerances(numOf(0.02), numOf(0.05))
                .withVolumeThresholds(numOf(1.4), numOf(0.6))
                .build();

        WyckoffPhase phaseA = facade.phase().getValue(3);
        assertThat(phaseA.cycleType()).isEqualTo(WyckoffCycleType.ACCUMULATION);
        assertThat(phaseA.phaseType()).isEqualTo(WyckoffPhaseType.PHASE_A);

        WyckoffPhase phaseC = facade.phase().getValue(5);
        assertThat(phaseC.phaseType()).isEqualTo(WyckoffPhaseType.PHASE_C);
        assertThat(facade.tradingRangeLow(5)).isEqualByComparingTo(numOf(79));
        assertThat(facade.tradingRangeHigh(5)).isEqualByComparingTo(numOf(104));

        WyckoffPhase phaseE = facade.phase().getValue(7);
        assertThat(phaseE.phaseType()).isEqualTo(WyckoffPhaseType.PHASE_E);
        assertThat(facade.lastPhaseTransitionIndex(7)).isEqualTo(7);
    }

    /**
     * 将经过限制和精简的界面与一系列新的逻辑 K 线进行比较。
     */
    @Test
    public void constrainedAndPrunedFacadeMatchesFreshLogicalSeries() {
        double[] logicalCloses = { 10, 50, 5, 40 };
        BarSeries logicalOnly = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(logicalCloses).build();
        int beginIndex = 3;
        BarSeries window = ConstrainedSeriesSupport.offsetSeries("wyckoff-window", numFactory, beginIndex,
                beginIndex + logicalCloses.length - 1, 2, 999, 10, 50, 5, 40, 777);
        WyckoffCycleFacade windowFacade = WyckoffCycleFacade.builder(window)
                .withSwingConfiguration(1, 1, 0)
                .withVolumeWindows(1, 4)
                .build();
        WyckoffCycleFacade equivalentFacade = WyckoffCycleFacade.builder(logicalOnly)
                .withSwingConfiguration(1, 1, 0)
                .withVolumeWindows(1, 4)
                .build();

        assertThat(windowFacade.series()).isSameAs(window);
        assertThat(windowFacade.phase().getBarSeries().getBeginIndex()).isEqualTo(beginIndex);
        assertThat(windowFacade.phase().getBarSeries().getEndIndex()).isEqualTo(window.getEndIndex());
        for (int index = beginIndex; index <= window.getEndIndex(); index++) {
            int logicalIndex = index - beginIndex;
            assertThat(windowFacade.phase().getValue(index)).as("phase at logical index " + logicalIndex)
                    .isEqualTo(equivalentFacade.phase().getValue(logicalIndex));
            assertThat(windowFacade.tradingRangeLow(index)).as("range low at logical index " + logicalIndex)
                    .isEqualTo(equivalentFacade.tradingRangeLow(logicalIndex));
            assertThat(windowFacade.tradingRangeHigh(index)).as("range high at logical index " + logicalIndex)
                    .isEqualTo(equivalentFacade.tradingRangeHigh(logicalIndex));
            int equivalentTransition = equivalentFacade.lastPhaseTransitionIndex(logicalIndex);
            int expectedTransition = equivalentTransition < 0 ? equivalentTransition
                    : equivalentTransition + beginIndex;
            assertThat(windowFacade.lastPhaseTransitionIndex(index))
                    .as("transition index at logical index " + logicalIndex)
                    .isEqualTo(expectedTransition);
        }
    }

    /**
     * 这验证了该界面能够展示借入的实时序列，并且新的相位指标仍然与之绑定。
     */
    @Test
    public void returnsLiveSeriesAndPhaseIndicatorsBoundToIt() {
        WyckoffCycleFacade facade = WyckoffCycleFacade.builder(series)
                .withSwingConfiguration(1, 1, 0)
                .withVolumeWindows(1, 4)
                .build();
        BarSeries firstSeries = facade.series();
        BarSeries secondSeries = facade.series();
        WyckoffPhaseIndicator firstPhaseIndicator = facade.phase();
        WyckoffPhaseIndicator secondPhaseIndicator = facade.phase();

        addBar(series, 120, 125, 119, 123, 700);

        assertThat(firstSeries).isSameAs(series);
        assertThat(secondSeries).isSameAs(series);
        assertThat(facade.series().getBarCount()).isEqualTo(10);
        assertThat(firstPhaseIndicator).isNotSameAs(secondPhaseIndicator);
        assertThat(firstPhaseIndicator.getBarSeries().getBarCount()).isEqualTo(10);
        assertThat(secondPhaseIndicator.getBarSeries().getBarCount()).isEqualTo(10);
        assertThat(firstPhaseIndicator.getBarSeries().getEndIndex())
                .isEqualTo(firstPhaseIndicator.getBarSeries().getBarCount() - 1);
    }

    /**
     * 验证拒绝无效的波动配置。
     */
    @Test
    public void shouldRejectInvalidSwingConfiguration() {
        assertThrows(IllegalArgumentException.class,
                () -> WyckoffCycleFacade.builder(series).withSwingConfiguration(0, 1, 0));
    }

    /**
     * 验证拒绝无效公差的情况。
     */
    @Test
    public void shouldRejectInvalidTolerances() {
        assertThrows(IllegalArgumentException.class,
                () -> WyckoffCycleFacade.builder(series).withTolerances(numOf(-0.01), numOf(0.05)));
        assertThrows(IllegalArgumentException.class,
                () -> WyckoffCycleFacade.builder(series).withTolerances(numOf(0.02), numOf(-0.01)));
    }

    /**
     * 验证是否拒绝无效的成交量阈值。
     */
    @Test
    public void shouldRejectInvalidVolumeThresholds() {
        assertThrows(IllegalArgumentException.class,
                () -> WyckoffCycleFacade.builder(series).withVolumeThresholds(numOf(-1.0), numOf(0.6)));
        assertThrows(IllegalArgumentException.class,
                () -> WyckoffCycleFacade.builder(series).withVolumeThresholds(numOf(1.4), numOf(-0.1)));
    }

    /**
     * 添加 K 线。
     */
    private void addBar(BarSeries target, double open, double high, double low, double close, double volume) {
        target.barBuilder().openPrice(open).highPrice(high).lowPrice(low).closePrice(close).volume(volume).add();
    }
}
