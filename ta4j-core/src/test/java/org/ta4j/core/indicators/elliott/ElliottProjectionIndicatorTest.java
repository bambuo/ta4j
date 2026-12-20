/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

class ElliottProjectionIndicatorTest {

    private final NumFactory numFactory = DecimalNumFactory.getInstance();

    @Test
    void returnsNaNWhenNoScenarios() {
        BarSeries series = new MockBarSeriesBuilder().build();
        series.barBuilder().openPrice(100).highPrice(100).lowPrice(100).closePrice(100).volume(0).add();

        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator scenarioIndicator = new ElliottScenarioIndicator(swingIndicator);
        ElliottProjectionIndicator projectionIndicator = new ElliottProjectionIndicator(scenarioIndicator);

        Num projection = projectionIndicator.getValue(0);

        // 在没有情景的情况下，预测收益率为 NaN - 通过 Num API 进行验证
        assertThat(Num.isNaNOrNull(projection)).isTrue();
    }

    @Test
    void allTargetsFromPrimaryScenario() {
        BarSeries series = createSeriesWithSwings();
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator scenarioIndicator = new ElliottScenarioIndicator(swingIndicator);
        ElliottProjectionIndicator projectionIndicator = new ElliottProjectionIndicator(scenarioIndicator);

        List<Num> targets = projectionIndicator.allTargets(series.getEndIndex());

        // 列表永远不应为 null（如果没有场景，则返回空列表）。
        assertThat(targets).isNotNull();

        // 检查是否存在主要情景——如果存在，则可能存在目标
        var primaryScenario = scenarioIndicator.primaryScenario(series.getEndIndex());
        if (primaryScenario.isPresent()) {
            // 如果存在场景，目标列表应完全与场景的 fibonacciTargets 匹配。
            List<Num> scenarioTargets = primaryScenario.get().fibonacciTargets();
            assertThat(targets).hasSize(scenarioTargets.size());
            assertThat(targets).containsExactlyElementsOf(scenarioTargets);

            // 如果目标存在，那么它们应该是有效值
            if (!targets.isEmpty()) {
                assertThat(targets).allMatch(t -> Num.isValid(t), "All targets should be valid");
            }
        } else {
            // 如果没有主要情景，则目标应为空
            assertThat(targets).isEmpty();
        }
    }

    @Test
    void calculateWave3Target() {
        List<ElliottSwing> swings = List.of(
                new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(120), ElliottDegree.MINOR), // 第 1 波：
                                                                                                           // +20
                new ElliottSwing(5, 10, numFactory.numOf(120), numFactory.numOf(110), ElliottDegree.MINOR)); // 第二阶段
                                                                                                             // 结束于 110

        BarSeries series = createSeriesWithSwings();
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator scenarioIndicator = new ElliottScenarioIndicator(swingIndicator);
        ElliottProjectionIndicator projectionIndicator = new ElliottProjectionIndicator(scenarioIndicator);

        List<Num> targets = projectionIndicator.calculateTargets(swings, ElliottPhase.WAVE2);

        // 应该有的第三波目标：比第二波目标高出 1.618 倍、2.618 倍和 1.0 倍
        assertThat(targets).isNotEmpty();

        // 第 1 阶段的振幅 = 20，从 110 开始，扩展 1.618 倍后的值为：110 + (20 * 1.618) = 142.36
        boolean has1618Target = targets.stream().anyMatch(t -> Math.abs(t.doubleValue() - 142.36) < 1.0);
        assertThat(has1618Target).isTrue();
    }

    @Test
    void calculateCorrectiveTargets() {
        // A-B-C 修正模式：A 波上升 100 -> 130（振幅 = 30），
        // B 波回弹至 115 点，C 波的移动方向与A 波相反（向下）。
        // 根据艾略特波浪理论，C 波通常等于A 波的振幅。
        // 从B 波结束处（115），C 波目标 = 115 - 30 = 85
        List<ElliottSwing> swings = List.of(
                new ElliottSwing(0, 5, numFactory.numOf(100), numFactory.numOf(130), ElliottDegree.MINOR), // A 波：
                                                                                                           // +30
                new ElliottSwing(5, 10, numFactory.numOf(130), numFactory.numOf(115), ElliottDegree.MINOR)); // B 波
                                                                                                             // 结束于 115

        BarSeries series = createSeriesWithSwings();
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 1, ElliottDegree.MINOR);
        ElliottScenarioIndicator scenarioIndicator = new ElliottScenarioIndicator(swingIndicator);
        ElliottProjectionIndicator projectionIndicator = new ElliottProjectionIndicator(scenarioIndicator);

        List<Num> targets = projectionIndicator.calculateTargets(swings, ElliottPhase.CORRECTIVE_B);

        // 应该有C 波的目标：1.0 的平等性，1.618 的延伸，0.618 的截断
        assertThat(targets).isNotEmpty();

        // 主要目标：C 波等于A 波的振幅（A = C，即相等）
        // B 波在 115 处结束，A 波的振幅为 30，C 波向下移动：115 - 30 = 85
        boolean hasEqualityTarget = targets.stream().anyMatch(t -> Math.abs(t.doubleValue() - 85.0) < 1.0);
        assertThat(hasEqualityTarget).isTrue();
    }

    @Test
    void unstableBarsFromScenarioIndicator() {
        BarSeries series = createSeriesWithSwings();
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, 3, ElliottDegree.MINOR);
        ElliottScenarioIndicator scenarioIndicator = new ElliottScenarioIndicator(swingIndicator);
        ElliottProjectionIndicator projectionIndicator = new ElliottProjectionIndicator(scenarioIndicator);

        assertThat(projectionIndicator.getCountOfUnstableBars()).isEqualTo(scenarioIndicator.getCountOfUnstableBars());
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
}
