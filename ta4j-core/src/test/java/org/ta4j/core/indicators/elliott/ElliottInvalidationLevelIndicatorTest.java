/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

class ElliottInvalidationLevelIndicatorTest {

    @Test
    void returnsNaNWhenNoScenarios() {
        BarSeries series = new MockBarSeriesBuilder().build();
        series.barBuilder().openPrice(100).highPrice(100).lowPrice(100).closePrice(100).volume(0).add();

        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator scenarioIndicator = new ElliottScenarioIndicator(swingIndicator);
        ElliottInvalidationLevelIndicator indicator = new ElliottInvalidationLevelIndicator(scenarioIndicator);

        Num invalidation = indicator.getValue(0);

        // 没有情景时，无效化返回 NaN - 通过 Num API 检查
        assertThat(Num.isNaNOrNull(invalidation)).isTrue();
    }

    @Test
    void primaryModeUsesTopScenario() {
        BarSeries series = createSeriesWithSwings();
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator scenarioIndicator = new ElliottScenarioIndicator(swingIndicator);
        ElliottInvalidationLevelIndicator indicator = new ElliottInvalidationLevelIndicator(scenarioIndicator,
                ElliottInvalidationLevelIndicator.InvalidationMode.PRIMARY);

        Num invalidation = indicator.getValue(series.getEndIndex());

        // 应该是主要情景的无效化或 NaN
        assertThat(invalidation).isNotNull();
    }

    @Test
    void conservativeModeUsesTightestInvalidation() {
        BarSeries series = createSeriesWithSwings();
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator scenarioIndicator = new ElliottScenarioIndicator(swingIndicator);
        ElliottInvalidationLevelIndicator conservative = new ElliottInvalidationLevelIndicator(scenarioIndicator,
                ElliottInvalidationLevelIndicator.InvalidationMode.CONSERVATIVE);

        Num invalidation = conservative.getValue(series.getEndIndex());

        assertThat(invalidation).isNotNull();
    }

    @Test
    void conservativeModeFoldsBullishAndBearishScenariosSeparately() {
        BarSeries series = seriesWithClose(103);
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator scenarioIndicator = new ElliottScenarioIndicator(swingIndicator);
        ElliottInvalidationLevelIndicator indicator = new ElliottInvalidationLevelIndicator(scenarioIndicator,
                ElliottInvalidationLevelIndicator.InvalidationMode.CONSERVATIVE);

        // 空头确认失效水平（105, 108）和看涨水平（100）：
        // 在第一个场景的指导下，将它们折叠起来，通常用于返回 100。
        // 当方向性指标接近 103 时，必须选择最紧的下跌级别 105（对于看涨情况，选择距离 2 与距离 3 之间的差值）。
        NumFactory numFactory = series.numFactory();
        ElliottScenarioSet set = ElliottScenarioSet.of(List.of(scenario("bearish-tight", false, 105, 0.9, numFactory),
                scenario("bullish", true, 100, 0.85, numFactory),
                scenario("bearish-wide", false, 108, 0.8, numFactory)), 0);

        Num invalidation = indicator.calculateConservativeInvalidation(set, 0);

        assertThat(invalidation).isEqualTo(numFactory.numOf(105));
    }

    @Test
    void aggressiveModeFoldsBullishAndBearishScenariosSeparately() {
        BarSeries series = seriesWithClose(103);
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator scenarioIndicator = new ElliottScenarioIndicator(swingIndicator);
        ElliottInvalidationLevelIndicator indicator = new ElliottInvalidationLevelIndicator(scenarioIndicator,
                ElliottInvalidationLevelIndicator.InvalidationMode.AGGRESSIVE);

        // 将所有情景都置于第一个情景的指挥下
        // return 100; per-direction folds with a close reference of 103 must
        // 选择最宽的下跌级别 108（距离 5 与距离 3）。
        NumFactory numFactory = series.numFactory();
        ElliottScenarioSet set = ElliottScenarioSet.of(List.of(scenario("bullish", true, 100, 0.9, numFactory),
                scenario("bearish-tight", false, 105, 0.85, numFactory),
                scenario("bearish-wide", false, 108, 0.8, numFactory)), 0);

        Num invalidation = indicator.calculateAggressiveInvalidation(set, 0);

        assertThat(invalidation).isEqualTo(numFactory.numOf(108));
    }

    @Test
    void aggressiveModeUsesWidestInvalidation() {
        BarSeries series = createSeriesWithSwings();
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator scenarioIndicator = new ElliottScenarioIndicator(swingIndicator);
        ElliottInvalidationLevelIndicator aggressive = new ElliottInvalidationLevelIndicator(scenarioIndicator,
                ElliottInvalidationLevelIndicator.InvalidationMode.AGGRESSIVE);

        Num invalidation = aggressive.getValue(series.getEndIndex());

        assertThat(invalidation).isNotNull();
    }

    @Test
    void isInvalidatedCheck() {
        BarSeries series = createSeriesWithSwings();
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator scenarioIndicator = new ElliottScenarioIndicator(swingIndicator);
        ElliottInvalidationLevelIndicator indicator = new ElliottInvalidationLevelIndicator(scenarioIndicator);

        // 检查返回结果是否为布尔值，且不会抛出异常
        boolean invalidated = indicator.isInvalidated(series.getEndIndex(), series.numFactory().numOf(50));

        assertThat(invalidated).isIn(true, false);
    }

    @Test
    void distanceToInvalidation() {
        BarSeries series = createSeriesWithSwings();
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator scenarioIndicator = new ElliottScenarioIndicator(swingIndicator);
        ElliottInvalidationLevelIndicator indicator = new ElliottInvalidationLevelIndicator(scenarioIndicator);

        Num distance = indicator.distanceToInvalidation(series.getEndIndex(), series.numFactory().numOf(120));

        // 返回一个有效距离或 NaN
        assertThat(distance).isNotNull();
    }

    @Test
    void distanceToInvalidationFollowsSelectedLevelDirection() {
        BarSeries series = seriesWithClose(103);
        NumFactory numFactory = series.numFactory();
        ElliottScenarioSet set = ElliottScenarioSet.of(List.of(scenario("bullish", true, 100, 0.9, numFactory),
                scenario("bearish-tight", false, 105, 0.85, numFactory)), 0);

        // 保守派选择了 105 这个下跌水平，该水平高于 103 的收盘点：两者之间的差距是 2，而不是从主要情景的看涨方向得出的-2。
        ElliottInvalidationLevelIndicator conservative = new ElliottInvalidationLevelIndicator(
                new StubScenarioIndicator(set, series),
                ElliottInvalidationLevelIndicator.InvalidationMode.CONSERVATIVE);
        assertThat(conservative.distanceToInvalidation(0, numFactory.numOf(103))).isEqualTo(numFactory.numOf(2));

        // PRIMARY 使用看涨的主要水平 100，低于当前价格：距离 3。
        ElliottInvalidationLevelIndicator primary = new ElliottInvalidationLevelIndicator(
                new StubScenarioIndicator(set, series), ElliottInvalidationLevelIndicator.InvalidationMode.PRIMARY);
        assertThat(primary.distanceToInvalidation(0, numFactory.numOf(103))).isEqualTo(numFactory.numOf(3));

        // 退化：选定的空头水平等于当前价格。
        ElliottScenarioSet equalSet = ElliottScenarioSet.of(List.of(scenario("bullish", true, 100, 0.9, numFactory),
                scenario("bearish-equal", false, 103, 0.85, numFactory)), 0);
        ElliottInvalidationLevelIndicator equal = new ElliottInvalidationLevelIndicator(
                new StubScenarioIndicator(equalSet, series),
                ElliottInvalidationLevelIndicator.InvalidationMode.CONSERVATIVE);
        assertThat(equal.distanceToInvalidation(0, numFactory.numOf(103))).isEqualTo(numFactory.numOf(0));
    }

    @Test
    void distanceToInvalidationReportsNegativeWhenSelectedSideIsCrossed() {
        BarSeries series = seriesWithClose(103);
        NumFactory numFactory = series.numFactory();
        // 单一看涨情景：两种折叠模式都选择其等级为 100。当价格为 90 时，已经突破了看涨的边界，因此差值必须是负数（-10），而不是重新解读为看跌的+10。
        ElliottScenarioSet set = ElliottScenarioSet.of(List.of(scenario("bullish", true, 100, 0.9, numFactory)), 0);

        ElliottInvalidationLevelIndicator conservative = new ElliottInvalidationLevelIndicator(
                new StubScenarioIndicator(set, series),
                ElliottInvalidationLevelIndicator.InvalidationMode.CONSERVATIVE);
        assertThat(conservative.distanceToInvalidation(0, numFactory.numOf(90))).isEqualTo(numFactory.numOf(-10));

        ElliottInvalidationLevelIndicator aggressive = new ElliottInvalidationLevelIndicator(
                new StubScenarioIndicator(set, series), ElliottInvalidationLevelIndicator.InvalidationMode.AGGRESSIVE);
        assertThat(aggressive.distanceToInvalidation(0, numFactory.numOf(90))).isEqualTo(numFactory.numOf(-10));
    }

    @Test
    void unstableBarsFromScenarioIndicator() {
        BarSeries series = createSeriesWithSwings();
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 3, ElliottDegree.MINOR);
        ElliottScenarioIndicator scenarioIndicator = new ElliottScenarioIndicator(swingIndicator);
        ElliottInvalidationLevelIndicator indicator = new ElliottInvalidationLevelIndicator(scenarioIndicator);

        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(scenarioIndicator.getCountOfUnstableBars());
    }

    private BarSeries createSeriesWithSwings() {
        MockBarSeriesBuilder builder = new MockBarSeriesBuilder();
        BarSeries series = builder.build();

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

    private BarSeries seriesWithClose(final double close) {
        BarSeries series = new MockBarSeriesBuilder().build();
        series.barBuilder()
                .openPrice(close - 1)
                .highPrice(close + 1)
                .lowPrice(close - 2)
                .closePrice(close)
                .volume(100)
                .add();
        return series;
    }

    private ElliottScenario scenario(final String id, final boolean rising, final double invalidation,
            final double confidence, final NumFactory numFactory) {
        final Num from = numFactory.numOf(rising ? 100 : 150);
        final Num to = numFactory.numOf(rising ? 110 : 140);
        final ElliottSwing swing = new ElliottSwing(0, 1, from, to, ElliottDegree.MINOR);
        final Num zero = numFactory.zero();
        final ElliottConfidence scores = new ElliottConfidence(numFactory.numOf(confidence), zero, zero, zero, zero,
                zero, "test");
        return new ElliottScenario(id, ElliottPhase.WAVE3, List.of(swing), scores, ElliottDegree.MINOR,
                numFactory.numOf(invalidation), numFactory.numOf(130), List.of(), ScenarioType.IMPULSE, 0, null);
    }

    /**
     * 固定场景设置下的 Stub 场景指标，保留在 {@link ElliottInvalidationLevelIndicator} 生成的防御副本中。
     */
    private static final class StubScenarioIndicator extends ElliottScenarioIndicator {

        private final ElliottScenarioSet set;
        private final BarSeries series;

        private StubScenarioIndicator(ElliottScenarioSet set, BarSeries series) {
            super(new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR));
            this.set = set;
            this.series = series;
        }

        @Override
        protected ElliottScenarioSet calculate(int index) {
            return set;
        }

        @Override
        ElliottScenarioIndicator copy() {
            return new StubScenarioIndicator(set, series);
        }
    }
}
