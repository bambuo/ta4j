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
import org.ta4j.core.rules.OverOrEqualIndicatorRule;
import org.ta4j.core.rules.UnderOrEqualIndicatorRule;

/**
 * 判断价格是否触及或越过调整浪止损位。
 *
 * @since 0.22.2
 */
public class ElliottScenarioStopViolationRule extends AbstractRule {

    private final Rule stopRule;

    /**
     * 创建判断价格是否触及或越过止损位的规则。
     *
     * @param scenarioIndicator 提供情景集合的指标
     * @param priceIndicator    参考价指标
     * @param bullish           {@code true} 表示按看涨方向评估，{@code false} 表示按看跌方向评估
     * @since 0.22.2
     */
    public ElliottScenarioStopViolationRule(final Indicator<ElliottScenarioSet> scenarioIndicator,
            final Indicator<Num> priceIndicator, final boolean bullish) {
        Objects.requireNonNull(scenarioIndicator, "scenarioIndicator");
        Objects.requireNonNull(priceIndicator, "priceIndicator");
        Indicator<Num> stopIndicator = ElliottScenarioRuleSupport.stopIndicator(scenarioIndicator);
        this.stopRule = bullish ? new UnderOrEqualIndicatorRule(priceIndicator, stopIndicator)
                : new OverOrEqualIndicatorRule(priceIndicator, stopIndicator);
    }

    @Override
    public boolean isSatisfied(final int index, final TradingRecord tradingRecord) {
        boolean satisfied = stopRule.isSatisfied(index, tradingRecord);
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }
}
