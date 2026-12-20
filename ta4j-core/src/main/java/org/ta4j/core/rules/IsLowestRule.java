/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.helpers.LowestValueIndicator;
import org.ta4j.core.num.Num;

/**
 * 当 {@link Indicator indicator} 的值在 {@code barCount} 范围内处于最低水平时，表示满足条件。
 *
 * 此规则未使用 {@code tradingRecord}。
 */
public class IsLowestRule extends AbstractRule {

    /** 实际指标 */
    private final Indicator<Num> ref;

    /** 回溯的 K 线数量。 */
    private final int barCount;
    private final transient LowestValueIndicator lowest;

    /**
     * 构造方法。
     *
     * @param ref      指标
     * @param barCount 计算周期
     */
    public IsLowestRule(Indicator<Num> ref, int barCount) {
        this.ref = ref;
        this.barCount = barCount;
        this.lowest = new LowestValueIndicator(ref, barCount);
    }

    /** 此规则未使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        Num lowestVal = lowest.getValue(index);
        Num refVal = ref.getValue(index);

        final boolean satisfied = !refVal.isNaN() && !lowestVal.isNaN() && refVal.equals(lowestVal);
        if (isTraceEnabled()) {
            traceIsSatisfied(index, satisfied,
                    traceContext("currentValue", refVal, "lowestValue", lowestVal, "barCount", barCount, "windowStart",
                            Math.max(0, index - barCount + 1), "windowEnd", index, "reason",
                            lowestReason(refVal, lowestVal, satisfied)));
        }
        return satisfied;
    }

    private static String lowestReason(Num refVal, Num lowestVal, boolean satisfied) {
        if (refVal.isNaN() || lowestVal.isNaN()) {
            return "valueNaN";
        }
        return satisfied ? "currentIsLowest" : "currentAboveLowest";
    }
}
