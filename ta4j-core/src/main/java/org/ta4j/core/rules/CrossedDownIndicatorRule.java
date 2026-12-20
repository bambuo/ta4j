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
 * 当第一个指标（{@link Indicator indicator}）的值下穿第二个指标值时，规则成立。
 */
public class CrossedDownIndicatorRule extends AbstractRule {

    /** 交叉指标 */
    /**
     * 按照构造方法的顺序排列操作数。序列化过程会读取规则字段，而交叉指标则单独将它们表示为
     * {@code low}/{@code up}，对于交叉下降的情况，这与构造方法的顺序相反。
     */
    private final Indicator<Num> first;
    private final Indicator<Num> second;
    private final CrossIndicator cross;

    /**
     * 构造方法。
     *
     * @param indicator 指标
     * @param threshold 一个阈值
     */
    public CrossedDownIndicatorRule(Indicator<Num> indicator, Number threshold) {
        this(indicator, indicator.getBarSeries().numFactory().numOf(threshold));
    }

    /**
     * 构造方法。
     *
     * @param indicator 指标
     * @param threshold 一个阈值
     */
    public CrossedDownIndicatorRule(Indicator<Num> indicator, Num threshold) {
        this(indicator, new ConstantIndicator<>(indicator.getBarSeries(), threshold));
    }

    /**
     * 构造方法。
     *
     * @param first  第一个指标
     * @param second 第二个指标
     */
    public CrossedDownIndicatorRule(Indicator<Num> first, Indicator<Num> second) {
        this.first = first;
        this.second = second;
        this.cross = new CrossIndicator(first, second);
    }

    /** 此规则未使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        final boolean satisfied = cross.getValue(index);
        if (isTraceEnabled()) {
            traceIsSatisfied(index, satisfied,
                    traceCrossContext(cross.getUp(), cross.getLow(), index, satisfied, false));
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
