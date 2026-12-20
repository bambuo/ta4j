/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;

/**
 * 计算艾略特波浪情景中的整体趋势偏好。
 *
 * <p>
 * 使用该指标可以从给定的场景中得出单一的看涨/看跌/中性信号。它适用于不需要完整场景列表的策略过滤器或仪表板。
 *
 * @since 0.22.2
 */
public class ElliottTrendBiasIndicator extends CachedIndicator<ElliottTrendBias> {

    private final ElliottScenarioIndicator scenarioIndicator;
    private final double neutralThreshold;

    /**
     * 使用默认的中性阈值创建趋势偏好指标。
     *
     * @param scenarioIndicator 场景数据来源
     * @since 0.22.2
     */
    public ElliottTrendBiasIndicator(final ElliottScenarioIndicator scenarioIndicator) {
        this(validatedConfig(scenarioIndicator, ElliottTrendBias.DEFAULT_NEUTRAL_THRESHOLD));
    }

    /**
     * 创建一个具有自定义中性阈值的趋势偏好指标。
     *
     * @param scenarioIndicator 场景数据来源
     * @param neutralThreshold  绝对得分低于此值时，偏差为中性
     * @since 0.22.2
     */
    public ElliottTrendBiasIndicator(final ElliottScenarioIndicator scenarioIndicator, final double neutralThreshold) {
        this(validatedConfig(scenarioIndicator, neutralThreshold));
    }

    private ElliottTrendBiasIndicator(final Config config) {
        super(config.scenarioIndicator());
        this.scenarioIndicator = config.scenarioIndicator();
        this.neutralThreshold = config.neutralThreshold();
    }

    private static Config validatedConfig(final ElliottScenarioIndicator scenarioIndicator,
            final double neutralThreshold) {
        final BarSeries series = requireSeries(scenarioIndicator);
        final ElliottScenarioIndicator validatedScenarioIndicator = Objects
                .requireNonNull(scenarioIndicator, "scenarioIndicator")
                .copy();
        return new Config(series, validatedScenarioIndicator, neutralThreshold);
    }

    private static BarSeries requireSeries(final ElliottScenarioIndicator scenarioIndicator) {
        final BarSeries series = Objects.requireNonNull(scenarioIndicator, "scenarioIndicator").getBarSeries();
        if (series == null) {
            throw new IllegalArgumentException("Scenario indicator must expose a backing series");
        }
        return series;
    }

    @Override
    protected ElliottTrendBias calculate(final int index) {
        ElliottScenarioSet scenarioSet = scenarioIndicator.getValue(index);
        return ElliottTrendBias.fromScenarios(scenarioSet.all(), neutralThreshold);
    }

    @Override
    public int getCountOfUnstableBars() {
        return scenarioIndicator.getCountOfUnstableBars();
    }

    /**
     * @return 潜在情景指标
     * @since 0.22.2
     */
    public ElliottScenarioIndicator getScenarioIndicator() {
        return scenarioIndicator.copy();
    }

    /**
     * @return 中性阈值用于分类偏差
     * @since 0.22.2
     */
    public double getNeutralThreshold() {
        return neutralThreshold;
    }

    ElliottTrendBiasIndicator copy() {
        return new ElliottTrendBiasIndicator(new Config(getBarSeries(), scenarioIndicator.copy(), neutralThreshold));
    }

    private record Config(BarSeries series, ElliottScenarioIndicator scenarioIndicator, double neutralThreshold) {
    }
}
