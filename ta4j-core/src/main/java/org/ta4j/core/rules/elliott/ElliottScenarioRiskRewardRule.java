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
import org.ta4j.core.rules.RiskRewardRatioRule;

/**
 * 检查基础情景是否提供最低的风险收益比。
 *
 * @since 0.22.2
 */
public class ElliottScenarioRiskRewardRule extends AbstractRule {

    private final Rule riskRewardRule;

    /**
     * 使用数字阈值创建风险收益规则。
     *
     * @param scenarioIndicator 提供情景集合的指标
     * @param priceIndicator    参考价指标
     * @param bullish           {@code true} 表示按看涨方向评估，{@code false} 表示按看跌方向评估
     * @param minRiskReward     可接受的最低风险收益比
     * @since 0.22.2
     */
    public ElliottScenarioRiskRewardRule(final Indicator<ElliottScenarioSet> scenarioIndicator,
            final Indicator<Num> priceIndicator, final boolean bullish, final Number minRiskReward) {
        this(scenarioIndicator, priceIndicator, bullish,
                priceIndicator.getBarSeries().numFactory().numOf(minRiskReward));
    }

    /**
     * 使用 Num 阈值创建风险收益规则。
     *
     * @param scenarioIndicator 提供情景集合的指标
     * @param priceIndicator    参考价指标
     * @param bullish           {@code true} 表示按看涨方向评估，{@code false} 表示按看跌方向评估
     * @param minRiskReward     可接受的最低风险收益比
     * @since 0.22.2
     */
    public ElliottScenarioRiskRewardRule(final Indicator<ElliottScenarioSet> scenarioIndicator,
            final Indicator<Num> priceIndicator, final boolean bullish, final Num minRiskReward) {
        Objects.requireNonNull(scenarioIndicator, "scenarioIndicator");
        Objects.requireNonNull(priceIndicator, "priceIndicator");
        Objects.requireNonNull(minRiskReward, "minRiskReward");
        Indicator<Num> stopIndicator = ElliottScenarioRuleSupport.stopIndicator(scenarioIndicator);
        Indicator<Num> targetIndicator = ElliottScenarioRuleSupport.targetIndicator(scenarioIndicator, bullish);
        this.riskRewardRule = new RiskRewardRatioRule(priceIndicator, stopIndicator, targetIndicator, bullish,
                minRiskReward);
    }

    @Override
    public boolean isSatisfied(final int index, final TradingRecord tradingRecord) {
        boolean satisfied = riskRewardRule.isSatisfied(index, tradingRecord);
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }
}
