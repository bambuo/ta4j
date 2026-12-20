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
 * 超级趋势（SuperTrend）指标的较低波段。
 *
 * <p>
 * 在上涨趋势中，下带线充当动态支撑。当价格低于这条带线时，表明可能出现趋势反转，转为下跌趋势。
 *
 * <h2>公式</h2>
 *
 * <pre>
 * 基础下轨 = (High + Low) / 2 - (Multiplier × ATR)
 *
 * 最终下轨：
 *   - If 基础下轨 &gt; 前一根 K 线的下轨 OR 前收盘价 &lt; 前一根 K 线的下轨:
 *       Lower Band = 基础下轨
 *   - Otherwise:
 *       Lower Band = 前一根 K 线的下轨 (band only moves up, never down)
 * </pre>
 *
 * <p>
 * “逐步上升”的行为（在上涨趋势期间，带状区间只向上移动，从不向下）可以防止支撑水平在价格回调时下降，从而确保带状区间在上涨趋势中逐渐收紧。
 *
 * <h2>NaN 处理</h2>
 * <ul>
 * <li>在不稳定的时期（当 ATR 返回 NaN 时），该指标也返回 NaN，表示当前数值尚不可靠。</li>
 * <li>在从 NaN 状态恢复时，指标会返回当前的基本值，以实现平稳的恢复。</li>
 * </ul>
 *
 * @see SuperTrendIndicator
 * @see SuperTrendUpperBandIndicator
 * @see ATRIndicator
 */
public class SuperTrendLowerBandIndicator extends RecursiveCachedIndicator<Num> {

    private final Indicator<Num> atrIndicator;
    private final Num multiplier;
    private final transient MedianPriceIndicator medianPriceIndicator;

    /**
     * 构造方法，{@code multiplier} = 3。
     *
     * @param barSeries K 线序列
     */
    public SuperTrendLowerBandIndicator(final BarSeries barSeries) {
        this(barSeries, new ATRIndicator(barSeries, 10), 3d);
    }

    /**
     * 构造方法。
     *
     * @param barSeries    K 线序列
     * @param atrIndicator 用于衡量波动率的 {@link ATRIndicator} 指标
     * @param multiplier   决定区间宽度的 ATR 乘数。数值越高，区间越宽（更保守）；数值越低，区间越窄（更敏感）。
     */
    public SuperTrendLowerBandIndicator(final BarSeries barSeries, final ATRIndicator atrIndicator, double multiplier) {
        super(barSeries, atrIndicator);
        this.atrIndicator = atrIndicator;
        this.multiplier = getBarSeries().numFactory().numOf(multiplier);
        this.medianPriceIndicator = new MedianPriceIndicator(barSeries);
    }

    @Override
    protected Num calculate(int index) {
        Num currentBasic = medianPriceIndicator.getValue(index)
                .minus(multiplier.multipliedBy(atrIndicator.getValue(index)));
        // 如果 currentBasic 等于 NaN（在不稳定时期），则返回 NaN。
        if (Num.isNaNOrNull(currentBasic)) {
            return currentBasic;
        }
        if (index == 0) {
            return currentBasic;
        }

        Bar bar = getBarSeries().getBar(index - 1);
        Num previousValue = this.getValue(index - 1);
        // 如果 previousValue 等于 NaN，则通过返回 currentBasic 来恢复
        if (Num.isNaNOrNull(previousValue)) {
            return currentBasic;
        }

        return currentBasic.isGreaterThan(previousValue) || bar.getClosePrice().isLessThan(previousValue) ? currentBasic
                : previousValue;
    }

    @Override
    public int getCountOfUnstableBars() {
        return atrIndicator.getCountOfUnstableBars();
    }

}
