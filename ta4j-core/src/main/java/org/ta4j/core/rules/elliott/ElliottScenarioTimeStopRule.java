/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules.elliott;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.Rule;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.elliott.ElliottScenarioSet;
import org.ta4j.core.num.Num;
import org.ta4j.core.rules.AbstractRule;
import org.ta4j.core.rules.OpenPositionDurationRule;

/**
 * 检查交易持续时间是否超出允许的最大波浪时长。
 *
 * @since 0.22.2
 */
public class ElliottScenarioTimeStopRule extends AbstractRule {

    private final Rule timeStopRule;

    /**
     * 创建时间止损规则。
     *
     * @param scenarioIndicator         提供情景集合的指标
     * @param maxWaveDurationMultiplier 应用于第 3 浪持续时间的倍数
     * @since 0.22.2
     */
    public ElliottScenarioTimeStopRule(final Indicator<ElliottScenarioSet> scenarioIndicator,
            final double maxWaveDurationMultiplier) {
        this(validatedTimeStopRule(scenarioIndicator, maxWaveDurationMultiplier));
    }

    private ElliottScenarioTimeStopRule(final Rule timeStopRule) {
        this.timeStopRule = timeStopRule;
    }

    private static Rule validatedTimeStopRule(final Indicator<ElliottScenarioSet> scenarioIndicator,
            final double maxWaveDurationMultiplier) {
        Indicator<ElliottScenarioSet> validatedScenarioIndicator = Objects.requireNonNull(scenarioIndicator,
                "scenarioIndicator");
        if (maxWaveDurationMultiplier <= 0.0) {
            throw new IllegalArgumentException("maxWaveDurationMultiplier must be positive");
        }
        Num multiplier = validatedScenarioIndicator.getBarSeries().numFactory().numOf(maxWaveDurationMultiplier);
        Indicator<Num> maxBarsIndicator = ElliottScenarioRuleSupport.wave3DurationIndicator(validatedScenarioIndicator,
                multiplier);
        return new OpenPositionDurationRule(maxBarsIndicator);
    }

    @Override
    public boolean isSatisfied(final int index, final TradingRecord tradingRecord) {
        boolean satisfied = timeStopRule.isSatisfied(index, tradingRecord);
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }
}
