/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.num.Num;

/**
 * 当 {@link Indicator indicator} 的值介于另外两个指标或数值之间时，表示满意。
 *
 * <p>
 * 此规则未使用 {@code tradingRecord}。
 */
public class InPipeRule extends AbstractRule {

    /** 上方面板指标 */
    private final Indicator<Num> upper;

    /** 下方面板指标 */
    private final Indicator<Num> lower;

    /** 已评估的指标 */
    private final Indicator<Num> ref;

    /**
     * 构造方法。
     *
     * @param ref   参考指标
     * @param upper 上限阈值
     * @param lower 下限阈值
     */
    public InPipeRule(Indicator<Num> ref, Number upper, Number lower) {
        this(ref, ref.getBarSeries().numFactory().numOf(upper), ref.getBarSeries().numFactory().numOf(lower));
    }

    /**
     * 构造方法。
     *
     * @param ref   参考指标
     * @param upper 上限阈值
     * @param lower 下限阈值
     */
    public InPipeRule(Indicator<Num> ref, Num upper, Num lower) {
        this(ref, new ConstantIndicator<>(ref.getBarSeries(), upper),
                new ConstantIndicator<>(ref.getBarSeries(), lower));
    }

    /**
     * 构造方法。
     *
     * @param ref   参考指标
     * @param upper 上方的指标
     * @param lower 下方的指标
     */
    public InPipeRule(Indicator<Num> ref, Indicator<Num> upper, Indicator<Num> lower) {
        this.upper = upper;
        this.lower = lower;
        this.ref = ref;
    }

    /** 此规则未使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        Num refValue = ref.getValue(index);
        Num upperValue = upper.getValue(index);
        Num lowerValue = lower.getValue(index);
        final boolean satisfied = refValue.isLessThanOrEqual(upperValue) && refValue.isGreaterThanOrEqual(lowerValue);
        if (isTraceEnabled()) {
            traceIsSatisfied(index, satisfied, traceContext("value", refValue, "lowerValue", lowerValue, "upperValue",
                    upperValue, "reason", reason(refValue, lowerValue, upperValue, satisfied)));
        }
        return satisfied;
    }

    private static String reason(Num value, Num lowerValue, Num upperValue, boolean satisfied) {
        if (satisfied) {
            return "withinRange";
        }
        if (value.isGreaterThan(upperValue)) {
            return "aboveUpper";
        }
        if (value.isLessThan(lowerValue)) {
            return "belowLower";
        }
        return "outsideRange";
    }
}
