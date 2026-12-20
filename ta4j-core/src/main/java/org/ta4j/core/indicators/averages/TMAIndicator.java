/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 三角移动平均线指标。
 *
 * TMA 是简单移动平均线（SMA）的双平滑处理。
 *
 * 三角移动平均线是一种移动平均线，它更重视数据序列的中心部分。 它的计算方式是对简单移动平均线（SMA）进行第二次平滑处理，因此比 SMA
 * 或指数移动平均线（EMA）更加平滑。 由于其双重平滑的特性，TMA 常被用于识别金融市场的长期趋势，减少短期波动带来的噪声。
 */
public class TMAIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int barCount;
    private final transient SMAIndicator sma;
    private final transient SMAIndicator smaSma;

    /**
     * 构造方法。
     *
     * @param indicator 指标
     * @param barCount  简单移动平均线的时间周期
     */
    public TMAIndicator(Indicator<Num> indicator, int barCount) {
        super(indicator);

        this.indicator = indicator;
        this.barCount = barCount;
        this.sma = new SMAIndicator(indicator, barCount);
        this.smaSma = new SMAIndicator(sma, barCount);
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
        return getClass().getSimpleName() + " barCount: " + barCount;
    }
}
