/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.num.Num;

/**
 * 判断一个指标（{@link Indicator indicator}）的值是否大于或等于另一个指标值。
 *
 * <p>
 * 当第一个指标（{@link Indicator indicator}）的值大于或等于第二个指标值时，规则成立。
 *
 * <p>
 * 此规则未使用 {@code tradingRecord}。
 *
 * @since 0.22.2
 */
public class OverOrEqualIndicatorRule extends AbstractRule {

    /** 第一个指标 */
    private final Indicator<Num> first;

    /** 第二个指标 */
    private final Indicator<Num> second;

    /**
     * 构造方法。
     *
     * @param indicator 指标
     * @param threshold 阈值
     */
    public OverOrEqualIndicatorRule(Indicator<Num> indicator, Number threshold) {
        this(indicator, indicator.getBarSeries().numFactory().numOf(threshold));
    }

    /**
     * 构造方法。
     *
     * @param indicator 指标
     * @param threshold 阈值
     */
    public OverOrEqualIndicatorRule(Indicator<Num> indicator, Num threshold) {
        this(indicator, new ConstantIndicator<>(indicator.getBarSeries(), threshold));
    }

    /**
     * 构造方法。
     *
     * @param first  第一个指标
     * @param second 第二个指标
     */
    public OverOrEqualIndicatorRule(Indicator<Num> first, Indicator<Num> second) {
        this.first = first;
        this.second = second;
    }

    /** 此规则未使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        Num firstValue = first.getValue(index);
        Num secondValue = second.getValue(index);
        final boolean satisfied = firstValue.isGreaterThanOrEqual(secondValue);
        if (isTraceEnabled()) {
            traceIsSatisfied(index, satisfied, traceContext("firstValue", firstValue, "secondValue", secondValue,
                    "operator", ">=", "reason", satisfied ? "firstAtOrAboveSecond" : "firstBelowSecond"));
        }
        return satisfied;
    }
}
