/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.supertrend;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 超级趋势（SuperTrend）指标。
 *
 * <p>
 * SuperTrend 是一个趋势跟随指标，利用平均真实波幅（ATR）来计算动态支撑和阻力水平。该指标被广泛用于识别当前趋势方向以及潜在的趋势反转点。
 *
 * <h2>公式</h2>该指标计算两个区间：
 *
 * <pre>
 * Upper Band = (High + Low) / 2 + (Multiplier × ATR)
 * Lower Band = (High + Low) / 2 - (Multiplier × ATR)
 * </pre>
 *
 * SuperTrend 值根据趋势方向在这些区间之间交替：
 * <ul>
 * <li><b>上升趋势</b>: SuperTrend = 下轨（作为动态支撑）</li>
 * <li><b>下跌趋势</b>: SuperTrend = 上轨（作为动态阻力位）</li>
 * </ul>
 *
 * <h2>交易信号</h2>
 * <ul>
 * <li><b>买入信号：</b>：当价格收盘价高于 SuperTrend 线时（趋势从下降转为上升）</li>
 * <li><b>卖出信号</b>：当价格低于 SuperTrend 线时（趋势从上升变为下降）</li>
 * </ul>
 *
 * <h2>默认参数</h2>
 * <ul>
 * <li>ATR 周期：10</li>
 * <li>乘数：3.0</li>
 * </ul>
 *
 * <h2>使用示例</h2>
 *
 * <pre>
 * SuperTrendIndicator superTrend = new SuperTrendIndicator(series, 10, 3.0);
 *
 * // 检查趋势方向
 * if (superTrend.isUpTrend(index)) {
 *     // 价格位于超级趋势线上方，看涨
 * }
 *
 * // 检测趋势变化以生成开仓信号
 * if (superTrend.trendChanged(index)) {
 *     if (superTrend.isUpTrend(index)) {
 *         // 买入信号，趋势刚刚转为看涨
 *     } else {
 *         // 卖出信号，趋势刚刚转为看跌
 *     }
 * }
 * </pre>
 *
 * <h2>NaN 处理</h2>
 * <ul>
 * <li>在不稳定的时期（当带状指标返回 NaN 时），该指标返回 NaN，以表明该值尚不可靠。</li>
 * <li>在不稳定期过后，指标恢复良好，并产生了有效数值。</li>
 * <li>不稳定的时期等于 ATRK 线的计数，这确保了在生成可靠数值之前，ATR 已经稳定下来。</li>
 * </ul>
 *
 * @see SuperTrendUpperBandIndicator
 * @see SuperTrendLowerBandIndicator
 * @see ATRIndicator
 * @see <a href="https://www.investopedia.com/supertrend-indicator-7976167">
 *      Investopedia: 超级趋势（SuperTrend）指标</a>
 * @see <a href=
 *      "https://www.tradingview.com/support/solutions/43000634738-supertrend/">
 *      TradingView: SuperTrend</a>
 */
public class SuperTrendIndicator extends RecursiveCachedIndicator<Num> {

    private final transient SuperTrendUpperBandIndicator superTrendUpperBandIndicator;
    private final transient SuperTrendLowerBandIndicator superTrendLowerBandIndicator;
    private final int barCount;
    private final double multiplier;

    /**
     * 构造方法，其中 {@code barCount} = 10 且 {@code multiplier} = 3。
     *
     * @param series K 线序列
     */
    public SuperTrendIndicator(final BarSeries series) {
        this(series, 10, 3d);
    }

    /**
     * 构造方法。
     *
     * @param series     K 线序列
     * @param barCount   {@code ATRIndicator} 的时间周期（周期）。 常见的值为 7、10 或 14。
     * @param multiplier 用于计算带宽的 ATR 乘数。常见的数值范围从 1.0 到 4.0，其中 3.0
     *                   是最常用的默认值。较高的数值会生成更宽的带宽（信号较少，可靠性更高），较低的数值则生成更窄的带宽（信号较多，噪声较大）。
     */
    public SuperTrendIndicator(final BarSeries series, int barCount, double multiplier) {
        this(buildConfig(series, barCount, multiplier));
    }

    private SuperTrendIndicator(Config config) {
        super(config.superTrendUpperBandIndicator(), config.superTrendLowerBandIndicator());
        this.barCount = config.barCount();
        this.multiplier = config.multiplier();
        this.superTrendUpperBandIndicator = config.superTrendUpperBandIndicator();
        this.superTrendLowerBandIndicator = config.superTrendLowerBandIndicator();
    }

    private static Config buildConfig(BarSeries series, int barCount, double multiplier) {
        ATRIndicator atrIndicator = new ATRIndicator(series, barCount);
        SuperTrendUpperBandIndicator superTrendUpperBandIndicator = new SuperTrendUpperBandIndicator(series,
                atrIndicator, multiplier);
        SuperTrendLowerBandIndicator superTrendLowerBandIndicator = new SuperTrendLowerBandIndicator(series,
                atrIndicator, multiplier);
        return new Config(superTrendUpperBandIndicator, superTrendLowerBandIndicator, barCount, multiplier);
    }

    @Override
    protected Num calculate(int i) {
        Num lowerBand = superTrendLowerBandIndicator.getValue(i);
        Num upperBand = superTrendUpperBandIndicator.getValue(i);

        // 在不稳定的时期，当带状区域为 NaN 时，返回值应为 NaN
        if (Num.isNaNOrNull(lowerBand) || Num.isNaNOrNull(upperBand)) {
            return NaN;
        }

        if (i == 0) {
            // 在索引 0 处，从较低区间开始（假设为上升趋势）
            return lowerBand;
        }

        Bar bar = getBarSeries().getBar(i);
        Num closePrice = bar.getClosePrice();
        Num previousValue = this.getValue(i - 1);

        // 如果之前的值为 NaN（从不稳定阶段恢复），则以较低的频段重新开始
        if (Num.isNaNOrNull(previousValue)) {
            return lowerBand;
        }

        Num previousUpperBand = superTrendUpperBandIndicator.getValue(i - 1);
        Num previousLowerBand = superTrendLowerBandIndicator.getValue(i - 1);

        if (!Num.isNaNOrNull(previousUpperBand) && previousValue.isEqual(previousUpperBand)) {
            if (closePrice.isLessThanOrEqual(upperBand)) {
                return upperBand;
            } else {
                return lowerBand;
            }
        }

        if (!Num.isNaNOrNull(previousLowerBand) && previousValue.isEqual(previousLowerBand)) {
            if (closePrice.isGreaterThanOrEqual(lowerBand)) {
                return lowerBand;
            } else {
                return upperBand;
            }
        }

        // 回退：使用较低区间
        return lowerBand;
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(superTrendUpperBandIndicator.getCountOfUnstableBars(),
                superTrendLowerBandIndicator.getCountOfUnstableBars());
    }

    /**
     * 确定市场是否在指定索引处处于上涨趋势。
     *
     * <p>
     * 当 SuperTrend 值等于下带时，表明下带正在充当动态支撑，此时为上升趋势。在上升趋势中，价格运行在 SuperTrend 线之上。
     *
     * @param index K 线索引
     * @return {@code true} 表示处于上升趋势（看涨），{@code false} 表示处于下降趋势（看跌），或者在不稳定时期
     */
    public boolean isUpTrend(int index) {
        Num superTrendValue = getValue(index);
        Num lowerBandValue = superTrendLowerBandIndicator.getValue(index);
        // 在不稳定的时期，superTrendValue 变为 NaN
        if (Num.isNaNOrNull(superTrendValue) || Num.isNaNOrNull(lowerBandValue)) {
            return false;
        }
        return superTrendValue.isEqual(lowerBandValue);
    }

    /**
     * 确定市场是否在指定的索引处于下跌趋势。
     *
     * <p>
     * 当 SuperTrend 值等于上带时，表明上带正在充当动态阻力位。在下降趋势中，价格低于 SuperTrend 线。
     *
     * @param index K 线索引
     * @return {@code true} 表示处于下跌趋势（熊市），{@code false} 表示处于上涨趋势（牛市）或处于不稳定时期
     */
    public boolean isDownTrend(int index) {
        Num superTrendValue = getValue(index);
        Num upperBandValue = superTrendUpperBandIndicator.getValue(index);
        // 在不稳定的时期，superTrendValue 变为 NaN
        if (Num.isNaNOrNull(superTrendValue) || Num.isNaNOrNull(upperBandValue)) {
            return false;
        }
        return superTrendValue.isEqual(upperBandValue);
    }

    /**
     * 能够检测在指定的索引处是否发生了趋势变化（反转）。
     *
     * <p>
     * 当 SuperTrend 从上波段转换为下波段（从熊势转为牛市）或反之（从牛市转为熊势）时，即出现趋势变化。这通常用于生成买入/卖出信号：
     * <ul>
     * <li>如果 {@code trendChanged(i)} 等于 {@code true}，且 {@code isUpTrend(i)} 等于
     * {@code true}：<b>为买入信号</b></li>
     * <li>如果 {@code trendChanged(i)} 等于 {@code true}，且 {@code isDownTrend(i)} 等于
     * {@code true}：<b> 卖出信号</b></li>
     * </ul>
     *
     * @param index K 线索引
     * @return {@code true} 表示趋势方向在此索引处发生变化，{@code false} 表示在趋势不稳定期间趋势方向发生变化。
     */
    public boolean trendChanged(int index) {
        if (index <= 0) {
            return false;
        }
        boolean currentUpTrend = isUpTrend(index);
        boolean previousUpTrend = isUpTrend(index - 1);
        boolean currentDownTrend = isDownTrend(index);
        boolean previousDownTrend = isDownTrend(index - 1);

        // 当我们从一种趋势转换到另一种趋势时，就会发生趋势变化。我们还会检查当前趋势和之前趋势是否都属于同一趋势，以避免在不稳定的趋势转换期间出现错误信号。
        return (currentUpTrend && previousDownTrend) || (currentDownTrend && previousUpTrend);
    }

    /** @return 此 SuperTrend 配置下的低波段指标 */
    public SuperTrendLowerBandIndicator getSuperTrendLowerBandIndicator() {
        return new SuperTrendLowerBandIndicator(getBarSeries(), new ATRIndicator(getBarSeries(), barCount), multiplier);
    }

    /** @return 此 SuperTrend 配置的上限指标 */
    public SuperTrendUpperBandIndicator getSuperTrendUpperBandIndicator() {
        return new SuperTrendUpperBandIndicator(getBarSeries(), new ATRIndicator(getBarSeries(), barCount), multiplier);
    }

    private record Config(SuperTrendUpperBandIndicator superTrendUpperBandIndicator,
            SuperTrendLowerBandIndicator superTrendLowerBandIndicator, int barCount, double multiplier) {
    }

}
