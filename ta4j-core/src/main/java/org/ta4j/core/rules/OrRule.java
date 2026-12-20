/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.Objects;

import org.ta4j.core.Rule;
import org.ta4j.core.TradingRecord;

/**
 * 两个 {@link Rule rules} 的 OR 组合。
 *
 * <p>
 * 当其中一条规则得到满足时，也表示满意。具体是哪一条规则并不重要。
 *
 * <p>
 * <b>警告：</b> 如果满足第一条规则，则不会测试第二条规则。
 */
public class OrRule extends AbstractRule {

    private final Rule rule1;
    private final Rule rule2;

    /**
     * 构造方法。
     *
     * @param rule1 一个交易规则
     * @param rule2 另一条交易规则
     */
    public OrRule(Rule rule1, Rule rule2) {
        this.rule1 = Objects.requireNonNull(rule1, "rule1 cannot be null");
        this.rule2 = Objects.requireNonNull(rule2, "rule2 cannot be null");
        setName(createCompositeName(getClass().getSimpleName(), rule1, rule2));
    }

    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        final boolean firstSatisfied = evaluateChildRule(rule1, "rule1", index, tradingRecord);
        final boolean satisfied;
        final boolean secondEvaluated;

        if (firstSatisfied) {
            satisfied = true;
            secondEvaluated = false;
        } else {
            satisfied = evaluateChildRule(rule2, "rule2", index, tradingRecord);
            secondEvaluated = true;
        }
        if (isTraceEnabled()) {
            traceIsSatisfied(index, satisfied, traceContext("rule1", firstSatisfied, "rule2Evaluated", secondEvaluated,
                    "rule2", secondEvaluated ? satisfied : "skipped", "reason", secondEvaluated ? null : "rule1True"));
        }
        return satisfied;
    }

    /** @return 第一条规则 */
    public Rule getRule1() {
        return RuleCopies.copy(rule1);
    }

    /** @return 第二条规则 */
    public Rule getRule2() {
        return RuleCopies.copy(rule2);
    }
}
