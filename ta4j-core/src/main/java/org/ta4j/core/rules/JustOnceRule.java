/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.Objects;

import org.ta4j.core.Rule;
import org.ta4j.core.TradingRecord;

/**
 * 一次性规则
 *
 * <p>
 * 如果规则首次得到满足，则视为满足，否则不再满足。
 */
public class JustOnceRule extends AbstractRule {

    private final Rule rule;
    private boolean satisfied = false;

    /**
     * 构造方法。
     *
     * <p>
     * 当给定的 {@code rule} 首次得到满足时，会感到满意，但之后就不会再满意了。
     *
     * @param rule 仅在第一时间需要满足的规则
     */
    public JustOnceRule(Rule rule) {
        this.rule = Objects.requireNonNull(rule, "rule cannot be null");
    }

    /**
     * 构造方法。
     *
     * <p>
     * 首次检查后满意，则不再进行
     */
    public JustOnceRule() {
        this.rule = null;
    }

    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        if (satisfied) {
            return false;
        } else if (rule == null) {
            satisfied = true;
            traceIsSatisfied(index, true);
            return true;
        }
        this.satisfied = this.rule.isSatisfied(index, tradingRecord);
        return this.satisfied;
    }
}
