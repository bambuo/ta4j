/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.macd.MACDVMomentumState;

/**
 * 当动量状态指标与预期状态匹配时视为满足。
 *
 * @since 0.22.3
 */
public class MomentumStateRule extends AbstractRule {

    private final Indicator<MACDVMomentumState> momentumStateIndicator;
    private final MACDVMomentumState expectedState;

    /**
     * 构造方法。
     *
     * @param momentumStateIndicator 动量状态指标
     * @param expectedState          预期的动量状态
     * @since 0.22.3
     */
    public MomentumStateRule(Indicator<MACDVMomentumState> momentumStateIndicator, MACDVMomentumState expectedState) {
        this.momentumStateIndicator = Objects.requireNonNull(momentumStateIndicator, "momentumStateIndicator");
        this.expectedState = Objects.requireNonNull(expectedState, "expectedState");
    }

    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        boolean satisfied = expectedState == momentumStateIndicator.getValue(index);
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }

    /**
     * @return 动量状态指标
     * @since 0.22.3
     */
    public Indicator<MACDVMomentumState> getMomentumStateIndicator() {
        return momentumStateIndicator;
    }

    /**
     * @return 预期的动量状态
     * @since 0.22.3
     */
    public MACDVMomentumState getExpectedState() {
        return expectedState;
    }
}
