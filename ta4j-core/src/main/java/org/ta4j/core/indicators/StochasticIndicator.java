/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.HighestValueIndicator;
import org.ta4j.core.indicators.helpers.LowestValueIndicator;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 随机指标
 *
 * <p>
 * 通过比较指标在当前值与其在回顾周期内的最高值和最低值，来计算该指标的随机值。结果被缩放到 0-100 的等级范围内。
 *
 * <p>
 * 公式：{@code (value - lowest) / (highest - lowest) * 100}
 *
 * <p>
 * 这是一个通用的随机计算方法，可以应用于任何指标。与 {@link StochasticOscillatorKIndicator}
 * 相比，后者是将收盘价与最高价/最低价进行比较。该指标常用于复合指标中，例如 {@link SchaffTrendCycleIndicator}。
 *
 * @see <a href=
 *      "https://www.investopedia.com/terms/s/stochasticoscillator.asp">Investopedia:
 *      随机振荡器</a>
 * @since 0.20
 */
public class StochasticIndicator extends RecursiveCachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final transient HighestValueIndicator highest;
    private final transient LowestValueIndicator lowest;
    private final int lookback;

    /**
     * 构造方法。
     *
     * @param indicator 计算基础 {@link Indicator}，用于计算随机值
     * @param lookback  用于查找最高值和最低值的回溯期
     * @throws IllegalArgumentException 如果 lookback 小于 1
     */
    public StochasticIndicator(Indicator<Num> indicator, int lookback) {
        this(validatedConfig(indicator, lookback));
    }

    private StochasticIndicator(Config config) {
        super(config.indicator());
        this.indicator = config.indicator();
        this.highest = config.highest();
        this.lowest = config.lowest();
        this.lookback = config.lookback();
    }

    private static Config validatedConfig(Indicator<Num> indicator, int lookback) {
        if (lookback < 1) {
            throw new IllegalArgumentException("Stochastic look-back length must be a positive integer");
        }
        HighestValueIndicator highest = new HighestValueIndicator(indicator, lookback);
        LowestValueIndicator lowest = new LowestValueIndicator(indicator, lookback);
        return new Config(indicator, highest, lowest, lookback);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }
        Num value = indicator.getValue(index);
        if (Num.isNaNOrNull(value)) {
            return NaN;
        }
        Num highestValue = highest.getValue(index);
        Num lowestValue = lowest.getValue(index);
        if (Num.isNaNOrNull(highestValue) || Num.isNaNOrNull(lowestValue)) {
            return NaN;
        }
        Num range = highestValue.minus(lowestValue);
        if (range.isZero()) {
            final Num zero = getBarSeries().numFactory().zero();
            if (index <= getBarSeries().getBeginIndex()) {
                return zero;
            }
            final Num previous = getValue(index - 1);
            return Num.isFinite(previous) ? previous : zero;
        }
        return value.minus(lowestValue).dividedBy(range).multipliedBy(getBarSeries().numFactory().hundred());
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(highest.getCountOfUnstableBars(), lowest.getCountOfUnstableBars());
    }

    private record Config(Indicator<Num> indicator, HighestValueIndicator highest, LowestValueIndicator lowest,
            int lookback) {
    }

    /**
     * 当序列头位移动时，会清除整个缓存。
     * 当保留的窗口是平坦的时，零区间分支只会递归到更早的结果。因此，任何缓存的值——无论是递归的还是非递归的——都可以从保留的窗口和开始索引的基础情况中重新计算出来。
     * 仅保留递归派生的时间段，可以避免因被移除的 K 线而计算出的过时结果。 在驱逐之后，继承的
     * {@link RecursiveCachedIndicator} 预填充功能会迭代地重建长时间保持平坦的状态，而不是采用递归方式。
     *
     * @return {@code true}，驱逐所有缓存的条目
     */
    @Override
    protected boolean requiresFullCacheInvalidationAfterHeadAdvance() {
        return true;
    }

}
