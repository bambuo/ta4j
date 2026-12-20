/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast;

import org.ta4j.core.BarSeries;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.indicators.ReturnIndicator;
import org.ta4j.core.indicators.forecast.state.ReturnForecastState;
import org.ta4j.core.indicators.forecast.state.ReturnForecastStateIndicator;
import org.ta4j.core.indicators.helpers.FixedIndicator;
import org.ta4j.core.num.Num;

/**
 * 蒙特卡洛预测测试所共享的确定性返回和时刻状态来源。
 */
final class MonteCarloTestFixtures {

    private MonteCarloTestFixtures() {
    }

    /** 固定的对数收益率或小数形式的收益率，开头的不稳定期长度可配置。 */
    static final class FixedReturnIndicator extends FixedIndicator<Num> implements ReturnIndicator {

        private final ReturnRepresentation representation;
        private final int unstableBars;

        FixedReturnIndicator(BarSeries series, ReturnRepresentation representation, Num... values) {
            this(series, representation, 0, values);
        }

        FixedReturnIndicator(BarSeries series, ReturnRepresentation representation, int unstableBars, Num... values) {
            super(series, values);
            this.representation = representation;
            this.unstableBars = unstableBars;
        }

        @Override
        public ReturnRepresentation getReturnRepresentation() {
            return representation;
        }

        @Override
        public int getCountOfUnstableBars() {
            return unstableBars;
        }
    }

    /** 始终稳定的零时刻状态源自一个返回源。 */
    static final class FixedReturnStateIndicator implements ReturnForecastStateIndicator<ReturnForecastState> {

        private final ReturnIndicator returns;
        private final ReturnRepresentation representation;

        FixedReturnStateIndicator(ReturnIndicator returns, ReturnRepresentation representation) {
            this.returns = returns;
            this.representation = representation;
        }

        @Override
        public ReturnIndicator getReturnIndicator() {
            return returns;
        }

        @Override
        public ReturnRepresentation getReturnRepresentation() {
            return representation;
        }

        @Override
        public ReturnForecastState getValue(int index) {
            Num zero = getBarSeries().numFactory().zero();
            return ReturnForecastState.stable(index, index + 1, representation, zero, zero, zero);
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        @Override
        public BarSeries getBarSeries() {
            return returns.getBarSeries();
        }
    }
}
