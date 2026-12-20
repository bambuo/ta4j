/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.Objects;

import org.ta4j.core.Rule;
import org.ta4j.core.TradingRecord;

/**
 * 是两个 {@link Rule rules} 的 XOR 组合。
 *
 * <p>
 * 只要其中一条规则得到满足，即视为满意；如果没有任何规则或所有规则都未得到满足，则视为不满意。
 */
public class XorRule extends AbstractRule {

    private final Rule rule1;
    private final Rule rule2;

    /**
     * 构造方法。
     *
     * @param rule1 一个交易规则
     * @param rule2 另一条交易规则
     */
    public XorRule(Rule rule1, Rule rule2) {
        this.rule1 = Objects.requireNonNull(rule1, "rule1 cannot be null");
        this.rule2 = Objects.requireNonNull(rule2, "rule2 cannot be null");
        setName(createCompositeName(getClass().getSimpleName(), rule1, rule2));
    }

    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        final boolean satisfied = evaluateChildRule(rule1, "rule1", index, tradingRecord)
                ^ evaluateChildRule(rule2, "rule2", index, tradingRecord);
        traceIsSatisfied(index, satisfied);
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
