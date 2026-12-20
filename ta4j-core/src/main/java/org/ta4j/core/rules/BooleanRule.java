/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import org.ta4j.core.TradingRecord;

/**
 * 当规则以 {@code true} 初始化时，该条件成立。
 */
public class BooleanRule extends AbstractRule {

    /** 一个始终成立的规则。 */
    public static final BooleanRule TRUE = new BooleanRule(true);

    /** 一条始终为假的规则。 */
    public static final BooleanRule FALSE = new BooleanRule(false);

    private final boolean satisfied;

    /**
     * 构造方法。
     *
     * @param satisfied 当规则始终得到满足时为“true”，从不得到满足时为“false”。
     */
    public BooleanRule(boolean satisfied) {
        this.satisfied = satisfied;
    }

    /** 此规则未使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }
}
