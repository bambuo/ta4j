/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.indicators.helpers.CrossIndicator;
import org.ta4j.core.num.Num;

/**
 * 当第一个指标（{@link Indicator indicator}）的值上穿第二个指标值时，规则成立。
 */
public class CrossedUpIndicatorRule extends AbstractRule {

    /** 交叉指标 */
    private final CrossIndicator cross;

    /**
     * 构造方法。
     *
     * @param indicator 指标
     * @param threshold 阈值
     */
    public CrossedUpIndicatorRule(Indicator<Num> indicator, Number threshold) {
        this(indicator, indicator.getBarSeries().numFactory().numOf(threshold));
    }

    /**
     * 构造方法。
     *
     * @param indicator 指标
     * @param threshold 阈值
     */
    public CrossedUpIndicatorRule(Indicator<Num> indicator, Num threshold) {
        this(indicator, new ConstantIndicator<>(indicator.getBarSeries(), threshold));
    }

    /**
     * 构造方法。
     *
     * @param first  第一个指标
     * @param second 第二个指标
     */
    public CrossedUpIndicatorRule(Indicator<Num> first, Indicator<Num> second) {
        this.cross = new CrossIndicator(second, first);
    }

    /** 此规则未使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        final boolean satisfied = cross.getValue(index);
        if (isTraceEnabled()) {
            traceIsSatisfied(index, satisfied,
                    traceCrossContext(cross.getLow(), cross.getUp(), index, satisfied, true));
        }
        return satisfied;
    }

    /** @return 初始下界指标 */
    public Indicator<Num> getLow() {
        return cross.getLow();
    }

    /** @return 初始上界指标 */
    public Indicator<Num> getUp() {
        return cross.getUp();
    }
}
