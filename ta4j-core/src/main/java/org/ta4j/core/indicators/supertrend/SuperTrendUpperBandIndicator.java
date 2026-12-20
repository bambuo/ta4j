/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.supertrend;

import org.ta4j.core.Bar;
import org.ta4j.core.Indicator;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.indicators.helpers.MedianPriceIndicator;
import org.ta4j.core.num.Num;

/**
 * 超级趋势（SuperTrend）指标的上轨。
 *
 * <p>
 * 在上行趋势中，上带线起到动态抵抗的作用。当价格高于这条带线时，表明可能出现趋势反转，转为牛市。
 *
 * <h2>公式</h2>
 *
 * <pre>
 * 基础上轨 = (High + Low) / 2 + (Multiplier × ATR)
 *
 * 最终上轨：
 *   - If 基础上轨 &lt; 前一根 K 线的上轨 OR 前收盘价 &gt; 前一根 K 线的上轨:
 *       Upper Band = 基础上轨
 *   - Otherwise:
 *       Upper Band = 前一根 K 线的上轨 (band only moves down, never up)
 * </pre>
 *
 * <p>
 * “逐步减弱”的行为（在下跌趋势中，带状区间只向下移动，从不上升）可以防止阻力位在价格回弹时上升，从而确保带状区间在下跌趋势中逐渐收紧。
 *
 * <h2>NaN 处理</h2>
 * <ul>
 * <li>在不稳定的时期（当 ATR 返回 NaN 时），该指标也返回 NaN，表示当前数值尚不可靠。</li>
 * <li>在从 NaN 状态恢复时，指标会返回当前的基本值，以实现平稳的恢复。</li>
 * </ul>
 *
 * @see SuperTrendIndicator
 * @see SuperTrendLowerBandIndicator
 * @see ATRIndicator
 */
public class SuperTrendUpperBandIndicator extends RecursiveCachedIndicator<Num> {

    private final Indicator<Num> atrIndicator;
    private final Num multiplier;
    private final transient MedianPriceIndicator medianPriceIndicator;

    /**
     * 构造方法，{@code multiplier} = 3。
     *
     * @param barSeries K 线序列
     */
    public SuperTrendUpperBandIndicator(final BarSeries barSeries) {
        this(barSeries, new ATRIndicator(barSeries, 10), 3d);
    }

    /**
     * 构造方法。
     *
     * @param barSeries    K 线序列
     * @param atrIndicator 用于衡量波动率的 {@link ATRIndicator} 指标
     * @param multiplier   决定区间宽度的 ATR 乘数。数值越高，区间越宽（更保守）；数值越低，区间越窄（更敏感）。
     */
    public SuperTrendUpperBandIndicator(final BarSeries barSeries, final ATRIndicator atrIndicator, double multiplier) {
        super(barSeries, atrIndicator);
        this.atrIndicator = atrIndicator;
        this.multiplier = getBarSeries().numFactory().numOf(multiplier);
        this.medianPriceIndicator = new MedianPriceIndicator(barSeries);
    }

    @Override
    protected Num calculate(int index) {
        Num currentBasic = medianPriceIndicator.getValue(index)
                .plus(multiplier.multipliedBy(atrIndicator.getValue(index)));
        if (Num.isNaNOrNull(currentBasic)) {
            return currentBasic;
        }
        if (index == 0) {
            return currentBasic;
        }

        Bar bar = getBarSeries().getBar(index - 1);
        Num previousValue = this.getValue(index - 1);
        if (Num.isNaNOrNull(previousValue)) {
            return currentBasic;
        }

        return currentBasic.isLessThan(previousValue) || bar.getClosePrice().isGreaterThan(previousValue) ? currentBasic
                : previousValue;
    }

    @Override
    public int getCountOfUnstableBars() {
        return atrIndicator.getCountOfUnstableBars();
    }

}
