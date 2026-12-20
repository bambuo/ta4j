/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.Objects;

import org.ta4j.core.Rule;
import org.ta4j.core.TradingRecord;

/**
 * 一个相反的规则（即一个作为另一个规则否定规则的规则）。
 *
 * <p>
 * 当规则不满足时，表示不满足。<br>
 * 当规则满足时，表示不满足。
 */
public class NotRule extends AbstractRule {

    /** 要否定的交易规则。 */
    private final Rule ruleToNegate;

    /**
     * 构造方法。
     *
     * @param ruleToNegate 否定交易规则
     */
    public NotRule(Rule ruleToNegate) {
        this.ruleToNegate = Objects.requireNonNull(ruleToNegate, "ruleToNegate cannot be null");
        setName(createCompositeName(getClass().getSimpleName(), ruleToNegate));
    }

    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        final boolean childSatisfied = evaluateChildRule(ruleToNegate, "ruleToNegate", index, tradingRecord);
        final boolean satisfied = !childSatisfied;
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }

    /** @return {@link #ruleToNegate} */
    public Rule getRuleToNegate() {
        return RuleCopies.copy(ruleToNegate);
    }
}
