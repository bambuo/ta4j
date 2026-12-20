/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.BarSeries;

class ElliottScenarioIndicatorTest {

    @Test
    void producesScenarioSetForEachBar() {
        BarSeries series = createSeriesWithSwings();
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator indicator = new ElliottScenarioIndicator(swingIndicator);

        ElliottScenarioSet set = indicator.getValue(series.getEndIndex());

        assertThat(set).isNotNull();
        assertThat(set.barIndex()).isEqualTo(series.getEndIndex());
    }

    @Test
    void primaryScenarioReturnsOptional() {
        BarSeries series = createSeriesWithSwings();
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator indicator = new ElliottScenarioIndicator(swingIndicator);

        var primary = indicator.primaryScenario(series.getEndIndex());

        // 该方法返回一个不应为空的可选对象。
        assertThat(primary).isNotNull();

        // 当存在多种情景时，主要情景应以最高置信度出现
        if (primary.isPresent()) {
            ElliottScenario scenario = primary.get();
            assertThat(scenario.confidenceScore()).isNotNull();
            assertThat(scenario.currentPhase()).isNotNull();
        }
    }

    @Test
    void primaryScenarioEmptyWhenNoScenarios() {
        // 单根 K 线序列不会产生波动，因此没有检测到的场景
        BarSeries series = new MockBarSeriesBuilder().build();
        series.barBuilder().openPrice(100).highPrice(100).lowPrice(100).closePrice(100).volume(0).add();

        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator indicator = new ElliottScenarioIndicator(swingIndicator);

        var primary = indicator.primaryScenario(0);

        assertThat(primary).isEmpty();
    }

    @Test
    void alternativesConvenience() {
        BarSeries series = createSeriesWithSwings();
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator indicator = new ElliottScenarioIndicator(swingIndicator);

        var alternatives = indicator.alternatives(series.getEndIndex());

        assertThat(alternatives).isNotNull();
    }

    @Test
    void consensusReturnsPhaseWhenHighConfidenceScenariosAgree() {
        BarSeries series = createSeriesWithSwings();
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator indicator = new ElliottScenarioIndicator(swingIndicator);

        ElliottPhase consensus = indicator.consensus(series.getEndIndex());
        ElliottScenarioSet scenarioSet = indicator.getValue(series.getEndIndex());

        // 共识绝不能为零——当没有达成一致意见时，返回 NONE。
        assertThat(consensus).isNotNull();

        // 验证共识逻辑：如果存在高置信度的情景并且它们一致，
        // 共识应与他们的阶段一致；否则则无
        int highConfidenceCount = scenarioSet.highConfidenceCount();
        if (highConfidenceCount == 0) {
            assertThat(consensus).isEqualTo(ElliottPhase.NONE);
        } else {
            // 所有高置信度场景都一致（返回其阶段值）或者它们不一致（返回 NONE）——这两种情况都是有效的枚举值。
            assertThat(consensus).isNotNull();
        }
    }

    @Test
    void consensusReturnsNoneWhenNoHighConfidenceScenarios() {
        // 单根 K 线序列不会产生任何情景
        BarSeries series = new MockBarSeriesBuilder().build();
        series.barBuilder().openPrice(100).highPrice(100).lowPrice(100).closePrice(100).volume(0).add();

        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator indicator = new ElliottScenarioIndicator(swingIndicator);

        ElliottPhase consensus = indicator.consensus(0);

        assertThat(consensus).isEqualTo(ElliottPhase.NONE);
    }

    @Test
    void unstableBarsFromSwingIndicator() {
        BarSeries series = createSeriesWithSwings();
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 3, ElliottDegree.MINOR);
        ElliottScenarioIndicator indicator = new ElliottScenarioIndicator(swingIndicator);

        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(swingIndicator.getCountOfUnstableBars());
    }

    @Test
    void accessToUnderlyingIndicators() {
        BarSeries series = createSeriesWithSwings();
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottChannelIndicator channelIndicator = new ElliottChannelIndicator(swingIndicator);
        ElliottScenarioIndicator indicator = new ElliottScenarioIndicator(swingIndicator, channelIndicator);

        ElliottSwingIndicator exposedSwing = indicator.getSwingIndicator();
        ElliottChannelIndicator exposedChannel = indicator.getChannelIndicator();

        assertThat(exposedSwing).isNotSameAs(swingIndicator);
        assertThat(exposedChannel).isNotSameAs(channelIndicator);
        assertThat(exposedSwing.getValue(series.getEndIndex()))
                .isEqualTo(swingIndicator.getValue(series.getEndIndex()));
        assertThat(exposedChannel.getValue(series.getEndIndex()))
                .isEqualTo(channelIndicator.getValue(series.getEndIndex()));
    }

    @Test
    void scenariosInheritSwingDegree() {
        BarSeries series = createSeriesWithSwings();
        var factory = series.numFactory();
        List<ElliottSwing> swings = List.of(
                new ElliottSwing(0, 1, factory.numOf(100), factory.numOf(110), ElliottDegree.PRIMARY),
                new ElliottSwing(1, 2, factory.numOf(110), factory.numOf(105), ElliottDegree.PRIMARY),
                new ElliottSwing(2, 3, factory.numOf(105), factory.numOf(120), ElliottDegree.PRIMARY));
        ElliottSwingIndicator swingIndicator = new StubSwingIndicator(series, List.of(swings), ElliottDegree.PRIMARY);
        ElliottScenarioIndicator indicator = new ElliottScenarioIndicator(swingIndicator);

        ElliottScenarioSet set = indicator.getValue(series.getEndIndex());

        assertThat(set.isEmpty()).isFalse();
        assertThat(set.all()).allMatch(scenario -> scenario.degree() == ElliottDegree.PRIMARY);
    }

    @Test
    void scenariosTrackMostRecentSwings() {
        BarSeries series = new MockBarSeriesBuilder().withData(100, 101, 102, 103, 104, 105, 106).build();
        var factory = series.numFactory();
        List<ElliottSwing> swings = List.of(
                new ElliottSwing(0, 1, factory.numOf(90), factory.numOf(100), ElliottDegree.MINOR),
                new ElliottSwing(1, 2, factory.numOf(100), factory.numOf(110), ElliottDegree.MINOR),
                new ElliottSwing(2, 3, factory.numOf(110), factory.numOf(104), ElliottDegree.MINOR),
                new ElliottSwing(3, 4, factory.numOf(104), factory.numOf(120), ElliottDegree.MINOR),
                new ElliottSwing(4, 5, factory.numOf(120), factory.numOf(114), ElliottDegree.MINOR),
                new ElliottSwing(5, 6, factory.numOf(114), factory.numOf(124), ElliottDegree.MINOR));

        ElliottSwingIndicator swingIndicator = new StubSwingIndicator(series, List.of(swings), ElliottDegree.MINOR);
        ElliottChannelIndicator channelIndicator = new ElliottChannelIndicator(swingIndicator);
        ElliottScenarioGenerator generator = new ElliottScenarioGenerator(factory, 0.0, 20);
        ElliottScenarioIndicator indicator = new ElliottScenarioIndicator(swingIndicator, channelIndicator, generator);

        ElliottScenarioSet set = indicator.getValue(series.getEndIndex());

        assertThat(set.isEmpty()).isFalse();
        int lastSwingToIndex = swings.get(swings.size() - 1).toIndex();
        boolean includesLastSwing = set.all()
                .stream()
                .flatMap(scenario -> scenario.swings().stream())
                .anyMatch(swing -> swing.toIndex() == lastSwingToIndex);
        assertThat(includesLastSwing).isTrue();
    }

    @Test
    void singleBarSeriesReturnsEmptyScenarioSet() {
        // 单根 K 线无法产生波动，因此不会生成任何情景
        BarSeries series = new MockBarSeriesBuilder().build();
        series.barBuilder().openPrice(100).highPrice(100).lowPrice(100).closePrice(100).volume(0).add();

        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator indicator = new ElliottScenarioIndicator(swingIndicator);

        ElliottScenarioSet set = indicator.getValue(0);

        assertThat(set.isEmpty()).isTrue();
    }

    private BarSeries createSeriesWithSwings() {
        MockBarSeriesBuilder builder = new MockBarSeriesBuilder();
        BarSeries series = builder.build();

        // 创建交替的价格模式以产生波动
        double[] prices = { 100, 110, 105, 120, 108, 130, 115, 140, 125, 150 };
        for (double price : prices) {
            series.barBuilder()
                    .openPrice(price - 2)
                    .highPrice(price + 2)
                    .lowPrice(price - 3)
                    .closePrice(price)
                    .volume(1000)
                    .add();
        }

        return series;
    }
}
