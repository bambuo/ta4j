/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.Arrays;

import org.ta4j.core.TradingRecord;

/**
 * 当任何指定的 {@code indexes} 与当前 K 线指标或索引匹配时，视为满足条件。
 *
 * <p>
 * 此规则未使用 {@code tradingRecord}。
 */
public class FixedRule extends AbstractRule {

    private final int[] indexes;

    /**
     * 构造方法。
     *
     * @param indexes 一系列需要与当前 K 线索引进行比较的索引
     */
    public FixedRule(int... indexes) {
        this.indexes = Arrays.copyOf(indexes, indexes.length);
    }

    /** 此规则未使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        boolean satisfied = false;
        for (int idx : indexes) {
            if (idx == index) {
                satisfied = true;
                break;
            }
        }
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }
}
