/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * McGinley 移动平均线（McGinleyMA）指标。
 *
 * McGinley 移动平均线是由 John McGinley 开发的一种技术分析工具，旨在解决传统移动平均线存在的滞后现象以及对市场波动的响应不足的问题。
 * 该工具旨在通过引入一个平滑因子来动态适应不断变化的市场条件，该平滑因子会根据价格变动的速度自动进行调整。
 * 这样使得该系统更不容易产生虚假信号，并且在波动率和稳定的市场中都能更可靠地识别趋势。
 *
 */
public class MCGinleyMAIndicator extends RecursiveCachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int barCount;

    /**
     * 构造方法。
     *
     * @param indicator 指标
     * @param barCount  简单移动平均线的时间周期
     */
    public MCGinleyMAIndicator(Indicator<Num> indicator, int barCount) {
        super(indicator);

        this.indicator = indicator;
        this.barCount = barCount;

    }

    @Override
    protected Num calculate(int index) {
        if (index <= getBarSeries().getBeginIndex()) {
            // 在第一个保留的 K 线中放置种子：对于完整的序列来说，这就是
            // 第一个数据点；对于有界序列，在向前推进后，重新锚定递归过程，从而驱逐了之前的种子。
            return indicator.getValue(index);
        }

        // McGinley_t = McGinley_(t-1) + (Price_t - McGinley_(t-1)) / (barCount *
        // (Price_t / McGinley_(t-1))^4)

        // 获取之前的 McGinley 值
        Num previousMcGinley = getValue(index - 1);

        // 当前价格
        Num currentPrice = indicator.getValue(index);

        try {
            // 速度比例（平滑因子）
            Num numBars = indicator.getBarSeries().numFactory().numOf(barCount);
            Num speedRatio = numBars.multipliedBy(currentPrice.dividedBy(previousMcGinley).pow(4));
            if (!Num.isFinite(speedRatio)) {
                // 通过除以一个溢出的速度比例，可以隐藏溢出现象，因为不会发生任何变化。
                return NaN.NaN;
            }

            // McGinley 公式
            Num mcGinley = previousMcGinley.plus(currentPrice.minus(previousMcGinley).dividedBy(speedRatio));
            return Num.isFinite(mcGinley) ? mcGinley : NaN.NaN;
        } catch (ArithmeticException exception) {
            // 数字上下文在四舍五入后无法表示结果
            return NaN.NaN;
        }

    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + barCount;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

}
