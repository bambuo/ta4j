/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules.elliott;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.elliott.ElliottScenario;
import org.ta4j.core.indicators.elliott.ElliottScenarioSet;
import org.ta4j.core.rules.AbstractRule;

/**
 * 检查基础场景的方向是否与期望的方向一致。
 *
 * @since 0.22.2
 */
public class ElliottScenarioDirectionRule extends AbstractRule {

    private final Indicator<ElliottScenarioSet> scenarioIndicator;
    private final boolean bullish;

    /**
     * 创建一种匹配方向的规则。
     *
     * @param scenarioIndicator 提供情景集合的指标
     * @param bullish           {@code true} 表示看涨情景，{@code false} 表示看跌情景
     * @since 0.22.2
     */
    public ElliottScenarioDirectionRule(final Indicator<ElliottScenarioSet> scenarioIndicator, final boolean bullish) {
        this.scenarioIndicator = Objects.requireNonNull(scenarioIndicator, "scenarioIndicator");
        this.bullish = bullish;
    }

    @Override
    public boolean isSatisfied(final int index, final TradingRecord tradingRecord) {
        ElliottScenario base = ElliottScenarioRuleSupport.baseScenario(scenarioIndicator, index);
        boolean satisfied = base != null && base.hasKnownDirection() && (bullish ? base.isBullish() : base.isBearish());
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }
}
