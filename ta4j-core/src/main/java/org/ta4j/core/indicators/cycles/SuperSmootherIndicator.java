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
 * 埃勒斯超级平滑滤波器
 *
 * <p>
 * 由 John F. Ehlers 设计的双极点低通滤波器。它能够消除持续时间短于 {@code period} 根 K
 * 线的价格波动，其滞后时间比简单或指数移动平均法要短，且平滑度相当。
 *
 * <pre>
 * a1   = exp(-sqrt(2) * pi / period)
 * c2   = 2 * a1 * cos(sqrt(2) * pi / period)
 * c3   = -a1 * a1
 * c1   = 1 - c2 - c3
 * Filt = c1 * (x + x[1]) / 2 + c2 * Filt[1] + c3 * Filt[2]
 * </pre>
 *
 * 其中 {@code [n]} 是 {@code n} 根 K 线表之前的值。发布的代码将 {@code sqrt(2)} 和 {@code pi}
 * 分别表示为 {@code 1.414} 和 {@code 3.14159}，并且以度为单位传递余弦参数；此实现则使用精确的常数和弧度，这会使每个系数增加约
 * 0.02%。
 *
 * <p>
 * 该滤波器是因果的：某个索引处的值仅使用到该索引的源值。它从前两根 K 线上的源值开始，在非有限的源值后以相同方式重新开始。由于系数之和为
 * 1，恒定的源值保持不变。最初的 {@link #getCountOfUnstableBars()} 值变为
 * {@code NaN}，而初始的瞬变过程会逐渐衰减。
 *
 * <p>
 * 在具有最大 K 线数量的有限序列中，当 K 线出现时，会读取指标：然后递归过程会在已移除的 K 线之后继续，并与无限制序列匹配。如果它需要的 K
 * 线在读取之前已被移除，它将从第一个保留的 K 线开始重新读取。
 *
 * @see <a href="https://www.mesasoftware.com/papers/PredictiveIndicators.pdf">
 *      J. F. Ehlers, 有效的交易策略预测指标（2013 年），代码列表 1</a>
 * @see "J. F. Ehlers, Cycle Analytics for Traders, Wiley, 2013"
 * @since 0.30.2
 */
public final class SuperSmootherIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int period;
    private final transient Indicator<Num> filter;

    /**
     * 创建收盘价的超级平滑器
     *
     * @param series K 线序列
     * @param period 在 K 线中的关键时期，至少 2 个（Ehlers 使用 10 个）
     * @throws IllegalArgumentException 如果 {@code period < 2}
     * @since 0.30.2
     */
    public SuperSmootherIndicator(BarSeries series, int period) {
        this(new ClosePriceIndicator(Objects.requireNonNull(series, "series must not be null")), period);
    }

    /**
     * 创建任意数字指标的超级平滑器。
     *
     * @param indicator 源值
     * @param period    在 K 线中的关键时期，至少 2 个（Ehlers 使用 10 个）
     * @throws IllegalArgumentException 如果 {@code period < 2}
     * @since 0.30.2
     */
    public SuperSmootherIndicator(Indicator<Num> indicator, int period) {
        this(indicator, period, TwoPoleFilterIndicator.superSmoother(validated(indicator, period), period));
    }

    private SuperSmootherIndicator(Indicator<Num> indicator, int period, Indicator<Num> filter) {
        super(filter);
        this.indicator = indicator;
        this.period = period;
        this.filter = filter;
    }

    private static Indicator<Num> validated(Indicator<Num> indicator, int period) {
        Objects.requireNonNull(indicator, "indicator must not be null");
        if (period < 2) {
            throw new IllegalArgumentException("period must be at least 2");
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
     * 返回源温升加上 {@code period} 根 K 线，之后初始的短暂波动基本已经衰减。计数在 {@link Integer#MAX_VALUE}
     * 处达到饱和点；极端情况下，每个索引都会保持不稳定状态。
     *
     * @return 第一个索引具有稳定值
     */
    @Override
    public int getCountOfUnstableBars() {
        return (int) Math.min(warmUpBoundary(), Integer.MAX_VALUE);
    }

    /** 确切的预热边界，在 {@code long} 中，因此它不会换行。 */
    private long warmUpBoundary() {
        return (long) indicator.getCountOfUnstableBars() + period;
    }

    /**
     * @return 关键时期在 K 线中
     * @since 0.30.2
     */
    public int getPeriod() {
        return period;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " period: " + period;
    }
}
