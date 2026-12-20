/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules.elliott;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.elliott.ElliottScenarioSet;
import org.ta4j.core.indicators.elliott.ElliottTrendBias;
import org.ta4j.core.rules.AbstractRule;

/**
 * 检查聚合趋势的偏差是否与方向和强度一致。
 *
 * @since 0.22.2
 */
public class ElliottTrendBiasRule extends AbstractRule {

    private final Indicator<ElliottScenarioSet> scenarioIndicator;
    private final boolean bullish;
    private final double minStrength;

    /**
     * 创建趋势偏好规则。
     *
     * @param scenarioIndicator 提供情景集合的指标
     * @param bullish           {@code true} 表示看涨偏见，{@code false} 表示看跌
     * @param minStrength       最小偏差强度阈值（0.0-1.0）
     * @since 0.22.2
     */
    public ElliottTrendBiasRule(final Indicator<ElliottScenarioSet> scenarioIndicator, final boolean bullish,
            final double minStrength) {
        this(validatedConfig(scenarioIndicator, bullish, minStrength));
    }

    private ElliottTrendBiasRule(final Config config) {
        this.scenarioIndicator = config.scenarioIndicator();
        this.bullish = config.bullish();
        this.minStrength = config.minStrength();
    }

    private static Config validatedConfig(final Indicator<ElliottScenarioSet> scenarioIndicator, final boolean bullish,
            final double minStrength) {
        Indicator<ElliottScenarioSet> validatedScenarioIndicator = Objects.requireNonNull(scenarioIndicator,
                "scenarioIndicator");
        if (minStrength < 0.0 || minStrength > 1.0) {
            throw new IllegalArgumentException("minStrength must be in [0.0, 1.0]");
        }
        return new Config(validatedScenarioIndicator, bullish, minStrength);
    }

    @Override
    public boolean isSatisfied(final int index, final TradingRecord tradingRecord) {
        ElliottScenarioSet scenarioSet = scenarioIndicator.getValue(index);
        if (scenarioSet == null) {
            traceIsSatisfied(index, false);
            return false;
        }
        ElliottTrendBias bias = scenarioSet.trendBias(minStrength);
        boolean satisfied = !bias.isUnknown() && !bias.isNeutral() && (bullish ? bias.isBullish() : bias.isBearish());
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }

    private record Config(Indicator<ElliottScenarioSet> scenarioIndicator, boolean bullish, double minStrength) {
    }
}
