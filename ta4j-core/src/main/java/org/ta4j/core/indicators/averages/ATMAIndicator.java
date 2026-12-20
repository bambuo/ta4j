/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 非对称三角移动平均线指标
 *
 * ATMA
 * 是对简单移动平均线（SMA）的双重平滑处理，但与三角移动平均线（TMA）不同，其修改后的公式能够生成更平滑且略微滞后于实际价格的移动平均线。通过不对称地调整平滑长度，它既保持了对初始价格变化的快速响应，又减少了最终结果中的噪声。
 *
 */
public class ATMAIndicator extends CachedIndicator<Num> {

    private final int barCount;
    private final Indicator<Num> indicator;
    private final transient int slow;
    private final transient int fast;
    private final transient SMAIndicator sma;
    private final transient SMAIndicator smaSma;

    /**
     * 构造方法。
     *
     * @param indicator 指标
     * @param barCount  简单移动平均时间周期。奇数时间周期使用向上取整的半周期作为快速平滑长度。
     */
    public ATMAIndicator(Indicator<Num> indicator, int barCount) {
        super(indicator);

        this.barCount = barCount;
        this.indicator = indicator;
        this.fast = Math.ceilDiv(barCount, 2);
        this.slow = (barCount / 2) + 1;
        this.sma = new SMAIndicator(indicator, slow);
        this.smaSma = new SMAIndicator(sma, fast);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }
        return smaSma.getValue(index);
    }

    @Override
    public int getCountOfUnstableBars() {
        return smaSma.getCountOfUnstableBars();
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount + " fast: " + fast + " slow: " + slow;
    }
}
