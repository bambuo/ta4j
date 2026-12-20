/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.supportresistance;

import static org.ta4j.core.num.NaN.NaN;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.RecentSwingIndicator;
import org.ta4j.core.indicators.RecentSwingIndicators;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 摆动回弹水平指标。
 *
 * <p>
 * 返回最新确认的波段低点和波段高点之间固定区间的价格水平：
 *
 * <pre>
 * level(i) = low(i) + ratio * (high(i) - low(i))
 * </pre>
 *
 * 其中，{@code high(i)} 和 {@code low(i)} 分别是在 {@code i} 处提供的波段高点和波段低点的数值；{@code i}
 * 则是截至该时间点上，与 K 线相关的最后几次波动的价格。 A ratio of {@code 0} 表示 Swing Low，{@code 1} 表示
 * Swing High，{@code 0.5} 表示中点。
 * 这个水平总是从低点开始衡量：货币对并没有按照最后出现的波动顺序进行重新排序，因此，从低点上升到高点的上涨之后出现 38.2%的回调，这就是
 * {@code ratio = 0.618}。
 *
 * <p>
 * 该指标具有因果关系。 在 {@code i} 处的值仅在 {@code i} 处读取波段指标，而 {@link RecentSwingIndicator}
 * 在 {@code i} 处仅报告由 {@code i} 的 K 线所确认的波段；因此，当后续 K 线到来时，数值不会发生变化，而每根 K
 * 线的成本包括两次缓存的波段读取以及常数计算。 在确认了波段高点与波段低点之后，该值才为 {@code NaN}。之后，两个波段指标中不稳定 K
 * 线的数量会更大，即 {@link #getCountOfUnstableBars()}。只要任何一个波段的价格不是有限的，例如无限大的
 * {@code DoubleNum} 价格，情况就会如此。
 *
 * <p>
 * 在有界序列中，当头部出现时，数值可能会发生变化：最新的波动可能取决于比该计数更早的 K 线，而波动指标在 K
 * 线被移除后会下降。此时，该指标会丢弃其缓存的级别，并从仍然显示其波动来源的系统中重新计算每个级别。
 *
 * <p>
 * 例如，最近七根 K 线之间的 61.8%水平：
 *
 * <pre>{@code
 * RecentSwingIndicators.Pair swings = RecentSwingIndicators.fractal(series);
 * Indicator<Num> level = new SwingRetracementLevelIndicator(swings.highs(), swings.lows(), 0.618);
 * }</pre>
 *
 * @see RecentSwingIndicators
 * @see <a href=
 *      "https://www.investopedia.com/terms/f/fibonacciretracement.asp">Investopedia:
 *      斐波那契回调水平</a>
 * @since 0.29.1
 */
public class SwingRetracementLevelIndicator extends CachedIndicator<Num> {

    private final RecentSwingIndicator swingHighIndicator;
    private final RecentSwingIndicator swingLowIndicator;
    private final Num ratio;

    /**
     * 构造方法。
     *
     * @param swingHighIndicator 最新确认的高点指标
     * @param swingLowIndicator  同一序列中最新确认的下跌低点的指标。
     * @param ratio              位于波段低点（{@code 0}）与波段高点（{@code 1}）之间的水平位置，例如
     *                           {@code 0.382}、{@code 0.5} 或 {@code 0.618}
     * @throws NullPointerException     如果参数为 {@code null}
     * @throws IllegalArgumentException 如果波段指标使用不同的序列，或者 {@code ratio} 在
     *                                  {@code [0, 1]} 中不是有限值
     * @since 0.29.1
     */
    public SwingRetracementLevelIndicator(RecentSwingIndicator swingHighIndicator,
            RecentSwingIndicator swingLowIndicator, Number ratio) {
        this(validatedConfig(swingHighIndicator, swingLowIndicator, ratio));
    }

    /**
     * 使用规范的 {@link RecentSwingIndicators#defaultFor} 波段对（以 ATR 标度的 ZigZag 表示）的构造方法。
     *
     * @param series K 线序列
     * @param ratio  在波段低点（{@code 0}）和波段高点（{@code 1}）之间的水平位置
     * @throws IllegalArgumentException 如果 {@code ratio} 在 {@code [0, 1]} 中不是有限值
     * @since 0.29.1
     */
    public SwingRetracementLevelIndicator(BarSeries series, Number ratio) {
        this(validatedConfig(RecentSwingIndicators.defaultFor(series), ratio));
    }

    private SwingRetracementLevelIndicator(Config config) {
        super(config.swingHighIndicator(), config.swingLowIndicator());
        this.swingHighIndicator = config.swingHighIndicator();
        this.swingLowIndicator = config.swingLowIndicator();
        this.ratio = config.ratio();
    }

    private static Config validatedConfig(RecentSwingIndicators.Pair swings, Number ratio) {
        return validatedConfig(swings.highs(), swings.lows(), ratio);
    }

    private static Config validatedConfig(RecentSwingIndicator swingHighIndicator,
            RecentSwingIndicator swingLowIndicator, Number ratio) {
        Objects.requireNonNull(swingHighIndicator, "swingHighIndicator");
        Objects.requireNonNull(swingLowIndicator, "swingLowIndicator");
        Objects.requireNonNull(ratio, "ratio");
        final NumFactory numFactory = Objects
                .requireNonNull(swingHighIndicator.getBarSeries(), "swingHighIndicator must reference a bar series")
                .numFactory();
        // 十进制工厂无法表示原始 NaN 或无穷大，因此在转换之前需要先筛选该原始值。
        final Num value = Double.isFinite(ratio.doubleValue()) ? numFactory.numOf(ratio) : NaN;
        if (!Num.isFinite(value) || value.isNegative() || value.isGreaterThan(numFactory.one())) {
            throw new IllegalArgumentException("ratio must be a finite value between 0 and 1, got " + ratio);
        }
        return new Config(swingHighIndicator, swingLowIndicator, value);
    }

    private record Config(RecentSwingIndicator swingHighIndicator, RecentSwingIndicator swingLowIndicator, Num ratio) {
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }
        final Num high = swingHighIndicator.getValue(index);
        final Num low = swingLowIndicator.getValue(index);
        // NaN 检查仅接受以无限原语作为背面的价格。
        if (!Num.isFinite(high) || !Num.isFinite(low)) {
            return NaN;
        }
        return low.plus(ratio.multipliedBy(high.minus(low)));
    }

    /**
     * 一个级别源自最新的波动，而有限序列的波动指标在 K 线被移除后就会下降，因此，在窗口起点前移后，没有任何缓存级别能够存活下来。
     *
     * @return {@code true}
     */
    @Override
    protected boolean requiresFullCacheInvalidationAfterHeadAdvance() {
        return true;
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(swingHighIndicator.getCountOfUnstableBars(), swingLowIndicator.getCountOfUnstableBars());
    }
}
