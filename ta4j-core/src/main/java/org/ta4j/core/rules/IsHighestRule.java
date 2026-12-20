/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.helpers.HighestValueIndicator;
import org.ta4j.core.num.Num;

/**
 * 当 {@link Indicator indicator} 的值在 {@code barCount} 期间达到最高时感到满意。
 *
 * <p>
 * 此规则未使用 {@code tradingRecord}。
 */
public class IsHighestRule extends AbstractRule {

    /** 实际指标 */
    private final Indicator<Num> ref;

    /** 回溯的 K 线数量。 */
    private final int barCount;
    private final transient HighestValueIndicator highest;

    /**
     * 构造方法。
     *
     * @param ref      指标
     * @param barCount 计算周期
     */
    public IsHighestRule(Indicator<Num> ref, int barCount) {
        this.ref = ref;
        this.barCount = barCount;
        this.highest = new HighestValueIndicator(ref, barCount);
    }

    /** 此规则未使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        Num highestVal = highest.getValue(index);
        Num refVal = ref.getValue(index);

        final boolean satisfied = !refVal.isNaN() && !highestVal.isNaN() && refVal.equals(highestVal);
        if (isTraceEnabled()) {
            traceIsSatisfied(index, satisfied,
                    traceContext("currentValue", refVal, "highestValue", highestVal, "barCount", barCount,
                            "windowStart", Math.max(0, index - barCount + 1), "windowEnd", index, "reason",
                            satisfied ? "currentIsHighest" : "currentBelowHighest"));
        }
        return satisfied;
    }
}
