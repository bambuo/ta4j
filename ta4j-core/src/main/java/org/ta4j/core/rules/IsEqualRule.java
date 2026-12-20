/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.num.Num;

/**
 * 当第一个指标（{@link Indicator indicator}）的值等于第二个指标值时，规则成立。
 *
 * <p>
 * 此规则未使用 {@code tradingRecord}。
 */
public class IsEqualRule extends AbstractRule {

    /** 第一个指标 */
    private final Indicator<Num> first;

    /** 第二个指标 */
    private final Indicator<Num> second;

    /**
     * 构造方法。
     *
     * @param indicator 指标
     * @param value     要检查的值
     */
    public IsEqualRule(Indicator<Num> indicator, Number value) {
        this(indicator, indicator.getBarSeries().numFactory().numOf(value));
    }

    /**
     * 构造方法。
     *
     * @param indicator 指标
     * @param value     要检查的值
     */
    public IsEqualRule(Indicator<Num> indicator, Num value) {
        this(indicator, new ConstantIndicator<>(indicator.getBarSeries(), value));
    }

    /**
     * 构造方法。
     *
     * @param first  第一个指标
     * @param second 第二个指标
     */
    public IsEqualRule(Indicator<Num> first, Indicator<Num> second) {
        this.first = first;
        this.second = second;
    }

    /** 此规则未使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        Num firstValue = first.getValue(index);
        Num secondValue = second.getValue(index);
        final boolean satisfied = firstValue.isEqual(secondValue);
        if (isTraceEnabled()) {
            traceIsSatisfied(index, satisfied, traceContext("firstValue", firstValue, "secondValue", secondValue,
                    "operator", "==", "reason", satisfied ? "valuesEqual" : "valuesDiffer"));
        }
        return satisfied;
    }
}
