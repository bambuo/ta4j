/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

/**
 * 修正移动平均线指标。
 *
 * <p>
 * 它类似于指数移动平均线，但平滑过程更缓慢。这种指标被广泛应用于 Welles Wilder 开发的指标中，如 ADX、RSI。
 */
public class MMAIndicator extends AbstractEMAIndicator {

    /**
     * 构造方法。
     *
     * @param indicator 输入指标 {@link Indicator}
     * @param barCount  MMA 时间周期
     */
    public MMAIndicator(Indicator<Num> indicator, int barCount) {
        super(indicator, barCount, 1.0 / barCount);
    }

    @Override
    public int getCountOfUnstableBars() {
        return getBarCount();
    }
}
