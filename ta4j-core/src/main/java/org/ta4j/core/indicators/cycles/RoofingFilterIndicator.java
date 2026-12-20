/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.cycles;

import static org.ta4j.core.num.NaN.NaN;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.Num;

/**
 * Ehlers Roofing 过滤器。
 *
 * <p>
 * 约翰·F.设计的带通滤波器 Ehlers 只保留周期在 {@code lowPassPeriod} 和 {@code highPassPeriod} 之间
 * K 线之间的交易。 一个双极点高通滤波器首先去除趋势（周期长于 {@code highPassPeriod} 的波动），然后
 * {@link SuperSmootherIndicator Super Smoother}滤波器去除噪声（周期短于
 * {@code lowPassPeriod} 的波动）。 该输出值围绕零波动，旨在作为振荡器和周期测量的干净输入：
 *
 * <pre>
 * alpha1 = (cos(t) + sin(t) - 1) / cos(t),   t = 2 * pi * 0.707 / highPassPeriod
 * HP     = (1 - alpha1 / 2)^2 * (x - 2 * x[1] + x[2])
 *          + 2 * (1 - alpha1) * HP[1] - (1 - alpha1)^2 * HP[2]
 * Filt   = SuperSmoother(HP, lowPassPeriod)
 * </pre>
 *
 * 其中 {@code [n]} 是 {@code n} 根 K 线之前的值。与 {@link SuperSmootherIndicator}
 * 类似，此实现使用精确常数和弧度，而发布的代码则使用 {@code 0.707}、{@code 1.414}、{@code 3.14159} 和度数。
 *
 * <p>
 * 该过滤器是因果性的。高通滤波阶段从前两根 K 线开始，从零开始，并且在非有限源值之后，线性趋势被精确去除。 前几个
 * {@link #getCountOfUnstableBars()} 数值为 {@code NaN}，而启动阶段的衰减过程逐渐减弱。
 *
 * <p>
 * 在具有最大 K 线数量的有限序列中，当 K 线出现时，会读取指标：然后递归过程会在已移除的 K 线之后继续，并与无限制序列匹配。如果它需要的 K
 * 线在读取之前已被移除，它将从第一个保留的 K 线开始重新读取。
 *
 * @see <a href="https://www.mesasoftware.com/papers/PredictiveIndicators.pdf">
 *      J. F. Ehlers, 有效的交易策略预测指标 (2013 年), 代码列表 2</a>
 * @see "J. F. Ehlers, Cycle Analytics for Traders, Wiley, 2013"
 * @since 0.30.2
 */
public final class RoofingFilterIndicator extends CachedIndicator<Num> {

    /** Ehlers 默认的高通量临界期。 */
    public static final int DEFAULT_HIGH_PASS_PERIOD = 48;

    /** Ehlers 的默认低通量处理（超级平滑器）关键期。 */
    public static final int DEFAULT_LOW_PASS_PERIOD = 10;

    private final Indicator<Num> indicator;
    private final int highPassPeriod;
    private final int lowPassPeriod;
    private final transient Indicator<Num> filter;

    /**
     * 创建一个以 Ehlers 的默认周期（48 和 10 根 K 线）为基础的收盘价过滤工具。
     *
     * @param series K 线序列
     * @since 0.30.2
     */
    public RoofingFilterIndicator(BarSeries series) {
        this(series, DEFAULT_HIGH_PASS_PERIOD, DEFAULT_LOW_PASS_PERIOD);
    }

    /**
     * 创建收盘价的屋顶滤波器
     *
     * @param series         K 线序列
     * @param highPassPeriod 会移除周期长度超过此数量的 K 线，至少 3 个
     * @param lowPassPeriod  周期短于此数量的 K 线将被移除，至少 2 个，且数量少于 {@code highPassPeriod}
     * @throws IllegalArgumentException 如果周期超出范围
     * @since 0.30.2
     */
    public RoofingFilterIndicator(BarSeries series, int highPassPeriod, int lowPassPeriod) {
        this(new ClosePriceIndicator(Objects.requireNonNull(series, "series must not be null")), highPassPeriod,
                lowPassPeriod);
    }

    /**
     * 创建任意数值指标的屋顶滤波器。
     *
     * @param indicator      源值
     * @param highPassPeriod 会移除周期长度超过此数量的 K 线，至少 3 个
     * @param lowPassPeriod  周期短于此数量的 K 线将被移除，至少 2 个，且数量少于 {@code highPassPeriod}
     * @throws IllegalArgumentException 如果周期超出范围
     * @since 0.30.2
     */
    public RoofingFilterIndicator(Indicator<Num> indicator, int highPassPeriod, int lowPassPeriod) {
        this(indicator, highPassPeriod, lowPassPeriod, TwoPoleFilterIndicator.superSmoother(
                TwoPoleFilterIndicator.highPass(validated(indicator, highPassPeriod, lowPassPeriod), highPassPeriod),
                lowPassPeriod));
    }

    private RoofingFilterIndicator(Indicator<Num> indicator, int highPassPeriod, int lowPassPeriod,
            Indicator<Num> filter) {
        super(filter);
        this.indicator = indicator;
        this.highPassPeriod = highPassPeriod;
        this.lowPassPeriod = lowPassPeriod;
        this.filter = filter;
    }

    private static Indicator<Num> validated(Indicator<Num> indicator, int highPassPeriod, int lowPassPeriod) {
        Objects.requireNonNull(indicator, "indicator must not be null");
        // 在 3 个或更多的高通频周期中，cos(t)在阿尔法公式中保持正值。
        if (highPassPeriod < 3) {
            throw new IllegalArgumentException("highPassPeriod must be at least 3");
        }
        if (lowPassPeriod < 2 || lowPassPeriod >= highPassPeriod) {
            throw new IllegalArgumentException("lowPassPeriod must be at least 2 and less than highPassPeriod");
        }
        return indicator;
    }

    @Override
    protected Num calculate(int index) {
        // 在预热过程中也推进过滤器，这样有限制的序列就能保留递归的历史数据，直到早期的气泡被移除。
        Num value = filter.getValue(index);
        return index < warmUpBoundary() ? NaN : value;
    }

    /**
     * 返回源温升加上两个时期：这些阶段按顺序排列，因此它们的起始瞬变叠加在一起。计数在 {@link Integer#MAX_VALUE}
     * 处饱和；极端配置则对每个索引都保持不稳定状态。
     *
     * @return 第一个索引具有稳定值
     */
    @Override
    public int getCountOfUnstableBars() {
        return (int) Math.min(warmUpBoundary(), Integer.MAX_VALUE);
    }

    /** 确切的预热边界，在 {@code long} 中，因此它不会换行。 */
    private long warmUpBoundary() {
        return (long) indicator.getCountOfUnstableBars() + highPassPeriod + lowPassPeriod;
    }

    /**
     * @return 在 K 线图中呈现的高通量关键时期
     * @since 0.30.2
     */
    public int getHighPassPeriod() {
        return highPassPeriod;
    }

    /**
     * @return K 线图中的低通量关键期
     * @since 0.30.2
     */
    public int getLowPassPeriod() {
        return lowPassPeriod;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " highPassPeriod: " + highPassPeriod + " lowPassPeriod: " + lowPassPeriod;
    }
}
