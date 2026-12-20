/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.ConstrainedSeriesSupport;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * {@link ElliottWaveFacade} 的测试。
 */
class ElliottWaveFacadeTest {

    @Test
    void fractalFactoryShouldCreateAllIndicators() {
        var series = new MockBarSeriesBuilder().build();
        double[] closes = { 10, 12, 9, 13, 8, 14, 7, 15, 6, 16, 5, 17, 4 };
        for (double close : closes) {
            series.barBuilder().openPrice(close).highPrice(close).lowPrice(close).closePrice(close).volume(0).add();
        }

        var suite = ElliottWaveFacade.fractal(series, 1, ElliottDegree.MINOR);

        BarSeries facadeSeries = suite.series();
        assertThat(facadeSeries).isSameAs(series);
        assertThat(suite.swing()).isNotNull();
        assertThat(suite.phase()).isNotNull();
        assertThat(suite.ratio()).isNotNull();
        assertThat(suite.channel()).isNotNull();
        assertThat(suite.waveCount()).isNotNull();

        assertThat(suite.confluence()).isNotNull();
        assertThat(suite.invalidation()).isNotNull();
    }

    @Test
    void constrainedFacadeMatchesFreshLogicalSeriesWithOriginalIndices() {
        double[] logicalCloses = { 10, 50, 5, 40 };
        BarSeries logicalOnly = new MockBarSeriesBuilder().withData(logicalCloses).build();
        int beginIndex = 3;
        BarSeries window = ConstrainedSeriesSupport.offsetSeries("facade-window", logicalOnly.numFactory(), beginIndex,
                beginIndex + logicalCloses.length - 1, 2, 999, 10, 50, 5, 40, 777);
        ElliottWaveFacade facade = ElliottWaveFacade.fractal(window, 1, ElliottDegree.MINOR);
        ElliottWaveFacade equivalentFacade = ElliottWaveFacade.fractal(logicalOnly, 1, ElliottDegree.MINOR);
        List<ElliottSwing> expectedSwings = equivalentFacade.swing()
                .getValue(logicalOnly.getEndIndex())
                .stream()
                .map(swing -> new ElliottSwing(swing.fromIndex() + beginIndex, swing.toIndex() + beginIndex,
                        swing.fromPrice(), swing.toPrice(), swing.degree()))
                .toList();

        assertThat(facade.series()).isSameAs(window);
        assertThat(facade.series().getBeginIndex()).isEqualTo(beginIndex);
        assertThat(facade.swing().getBarSeries().getBeginIndex()).isEqualTo(beginIndex);
        assertThat(facade.phase().getBarSeries().getEndIndex()).isEqualTo(window.getEndIndex());
        assertThat(facade.swing().getValue(window.getEndIndex())).isEqualTo(expectedSwings);
    }

    @Test
    void accessorsReturnOwnedIndicatorCopies() {
        var series = new MockBarSeriesBuilder().build();
        double[] closes = { 10, 12, 9, 13, 8 };
        for (double close : closes) {
            series.barBuilder().openPrice(close).highPrice(close).lowPrice(close).closePrice(close).volume(0).add();
        }

        var suite = ElliottWaveFacade.fractal(series, 1, ElliottDegree.MINOR);

        var phase1 = suite.phase();
        var phase2 = suite.phase();
        assertThat(phase1).isNotSameAs(phase2);
        assertThat(phase1.getValue(series.getEndIndex())).isEqualTo(phase2.getValue(series.getEndIndex()));

        assertEquivalentRatioCopy(suite.ratio(), suite.ratio(), series.getEndIndex());
        assertEquivalentChannelCopy(suite.channel(), suite.channel(), series.getEndIndex());
        assertThat(suite.confluence()).isNotSameAs(suite.confluence());
        assertThat(suite.invalidation()).isNotSameAs(suite.invalidation());
        assertThat(suite.scenarios()).isNotSameAs(suite.scenarios());
        assertThat(suite.projection()).isNotSameAs(suite.projection());
        assertThat(suite.invalidationLevel()).isNotSameAs(suite.invalidationLevel());
        assertThat(suite.trendBias()).isNotSameAs(suite.trendBias());
    }

    @Test
    void zigZagFactoryShouldCreateIndicators() {
        var series = new MockBarSeriesBuilder().build();
        double[] closes = { 10, 12, 9, 13, 8, 14, 7, 15, 6, 16, 5, 17, 4, 18, 3 };
        for (double close : closes) {
            series.barBuilder().openPrice(close).highPrice(close).lowPrice(close).closePrice(close).volume(0).add();
        }

        var suite = ElliottWaveFacade.zigZag(series, ElliottDegree.INTERMEDIATE);

        assertThat(suite.swing()).isNotNull();
        assertThat(suite.phase().getValue(series.getEndIndex())).isNotNull();
    }

    @Test
    void suiteIndicatorsShareSameSwingSource() {
        var series = new MockBarSeriesBuilder().build();
        double[] closes = { 10, 12, 9, 13, 8, 14, 7, 15, 6 };
        for (double close : closes) {
            series.barBuilder().openPrice(close).highPrice(close).lowPrice(close).closePrice(close).volume(0).add();
        }

        var suite = ElliottWaveFacade.fractal(series, 1, ElliottDegree.MINOR);
        var swing = suite.swing();

        // 访问器返回拥有的副本，这些副本会保留相同的波段值。
        assertEquivalentSwingCopy(suite.phase().getSwingIndicator(), swing, series.getEndIndex());
        assertEquivalentSwingCopy(suite.ratio().getSwingIndicator(), swing, series.getEndIndex());
        assertEquivalentSwingCopy(suite.channel().getSwingIndicator(), swing, series.getEndIndex());
        assertEquivalentSwingCopy(suite.waveCount().getSwingIndicator(), swing, series.getEndIndex());
        assertEquivalentSwingCopy(suite.scenarios().getSwingIndicator(), swing, series.getEndIndex());
    }

    @Test
    void customFibToleranceShouldBeUsed() {
        var series = new MockBarSeriesBuilder().build();
        double[] closes = { 10, 12, 9, 13, 8, 14, 7, 15, 6 };
        for (double close : closes) {
            series.barBuilder().openPrice(close).highPrice(close).lowPrice(close).closePrice(close).volume(0).add();
        }

        var customTolerance = series.numFactory().numOf(0.25);
        var suite = ElliottWaveFacade.fractal(series, 1, ElliottDegree.MINOR, Optional.of(customTolerance),
                Optional.empty());

        // 阶段指标应使用具有自定义容忍度的自定义验证器
        assertThat(suite.phase()).isNotNull();
        assertThat(suite.phase().getValue(series.getEndIndex())).isNotNull();
    }

    /**
     * 回归测试：在界面上配置的自定义 {@code fibTolerance} 也必须达到
     * {@link ElliottWaveFacade#scenarios()}，而不仅仅是 {@code phase()}。
     * 之前，{@code scenarios()} 总是会构建一个默认容忍度的验证器，默默地丢弃了配置的容忍度。
     */
    @Test
    void customFibToleranceShouldBeUsedByScenarios() {
        BarSeries series = borderlineWaveTwoSeries();
        NumFactory numFactory = series.numFactory();
        List<ElliottSwing> swings = borderlineWaveTwoSwings(numFactory);
        ElliottWaveFacade suite = facadeWithSwings(series, swings, Optional.of(numFactory.numOf(0.25)));

        ElliottScenarioSet scenarioSet = suite.scenarios().getValue(series.getEndIndex());

        List<ElliottScenario> waveTwoScenarios = waveTwoImpulseScenarios(scenarioSet);
        assertThat(waveTwoScenarios).hasSize(1);
        ElliottScenario waveTwoScenario = waveTwoScenarios.getFirst();
        assertThat(waveTwoScenario.confidence().fibonacciScore()).isGreaterThan(numFactory.zero());
    }

    /**
     * sanity 对应：在没有自定义容忍度的情况下，相同的第二波回调边界在默认 {@code 0.05} 容忍度下将保持零斐波那契置信度。
     */
    @Test
    void defaultFibToleranceGivesZeroFibonacciConfidenceForBorderlineScenario() {
        BarSeries series = borderlineWaveTwoSeries();
        List<ElliottSwing> swings = borderlineWaveTwoSwings(series.numFactory());
        ElliottWaveFacade suite = facadeWithSwings(series, swings, Optional.empty());

        ElliottScenarioSet scenarioSet = suite.scenarios().getValue(series.getEndIndex());

        List<ElliottScenario> waveTwoScenarios = waveTwoImpulseScenarios(scenarioSet);
        assertThat(waveTwoScenarios).hasSize(1);
        assertThat(waveTwoScenarios.getFirst().confidence().fibonacciScore())
                .isEqualByComparingTo(series.numFactory().zero());
    }

    @Test
    void customCompressorShouldBeUsedForFilteredWaveCount() {
        var series = new MockBarSeriesBuilder().build();
        double[] closes = { 10, 12, 9, 13, 8, 14, 7, 15, 6, 16, 5, 17, 4 };
        for (double close : closes) {
            series.barBuilder().openPrice(close).highPrice(close).lowPrice(close).closePrice(close).volume(0).add();
        }

        var compressor = new ElliottSwingCompressor(series.numFactory().numOf(6), 0);
        var suite = ElliottWaveFacade.fractal(series, 1, ElliottDegree.MINOR, Optional.empty(),
                Optional.of(compressor));

        var basicCount = suite.waveCount();
        var filteredCount = suite.filteredWaveCount();

        // 过滤后的计数应使用压缩器，并可能与基本计数有所不同
        assertThat(filteredCount).isNotNull();
        assertThat(basicCount).isNotNull();
        // 过滤后的计数应小于或等于基本计数
        assertThat(filteredCount.getValue(series.getEndIndex()))
                .isLessThanOrEqualTo(basicCount.getValue(series.getEndIndex()));
    }

    @Test
    void bothCustomConfigurationsShouldWorkTogether() {
        var series = new MockBarSeriesBuilder().build();
        double[] closes = { 10, 12, 9, 13, 8, 14, 7, 15, 6, 16, 5, 17, 4 };
        for (double close : closes) {
            series.barBuilder().openPrice(close).highPrice(close).lowPrice(close).closePrice(close).volume(0).add();
        }

        var customTolerance = series.numFactory().numOf(0.25);
        var compressor = new ElliottSwingCompressor(series.numFactory().numOf(6), 0);
        var suite = ElliottWaveFacade.zigZag(series, ElliottDegree.MINOR, Optional.of(customTolerance),
                Optional.of(compressor));

        assertThat(suite.phase()).isNotNull();
        assertThat(suite.filteredWaveCount()).isNotNull();
        assertThat(suite.waveCount()).isNotNull();
    }

    private static ElliottWaveFacade facadeWithSwings(final BarSeries series, final List<ElliottSwing> swings,
            final Optional<Num> fibTolerance) {
        final List<List<ElliottSwing>> swingsByIndex = List.of(swings, swings, swings);
        final ElliottSwingIndicator swingIndicator = new StubSwingIndicator(series, swingsByIndex, ElliottDegree.MINOR);
        return ElliottWaveFacade.from(swingIndicator, new ClosePriceIndicator(series), fibTolerance, Optional.empty());
    }

    private static BarSeries borderlineWaveTwoSeries() {
        return new MockBarSeriesBuilder().withData(100, 110, 107.5).build();
    }

    private static List<ElliottSwing> borderlineWaveTwoSwings(final NumFactory numFactory) {
        return List.of(new ElliottSwing(0, 1, numFactory.numOf(100), numFactory.numOf(110), ElliottDegree.MINOR),
                new ElliottSwing(1, 2, numFactory.numOf(110), numFactory.numOf(107.5), ElliottDegree.MINOR));
    }

    private static List<ElliottScenario> waveTwoImpulseScenarios(final ElliottScenarioSet scenarioSet) {
        return scenarioSet.all()
                .stream()
                .filter(scenario -> scenario.type() == ScenarioType.IMPULSE
                        && scenario.currentPhase() == ElliottPhase.WAVE2 && scenario.startIndex() == 0)
                .toList();
    }

    private static void assertEquivalentSwingCopy(final ElliottSwingIndicator exposedSwing,
            final ElliottSwingIndicator internalSwing, final int index) {
        assertThat(exposedSwing).isNotSameAs(internalSwing);
        assertThat(exposedSwing.getValue(index)).isEqualTo(internalSwing.getValue(index));
    }

    private static void assertEquivalentRatioCopy(final ElliottRatioIndicator first, final ElliottRatioIndicator second,
            final int index) {
        assertThat(first).isNotSameAs(second);
        assertThat(first.getValue(index)).isEqualTo(second.getValue(index));
    }

    private static void assertEquivalentChannelCopy(final ElliottChannelIndicator first,
            final ElliottChannelIndicator second, final int index) {
        assertThat(first).isNotSameAs(second);
        assertThat(first.getValue(index)).isEqualTo(second.getValue(index));
    }
}
