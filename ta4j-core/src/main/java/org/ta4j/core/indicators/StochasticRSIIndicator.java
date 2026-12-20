/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 随机指标 RSI
 *
 * <pre>
 * Stoch RSI = (RSI - MinimumRSIn) / (MaximumRSIn - MinimumRSIn)
 * </pre>
 */
public class StochasticRSIIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int barCount;
    private final transient StochasticIndicator stochasticIndicator;

    /**
     * 构造方法。
     *
     * <p>
     * <b>注意：在大多数情况下，应使用</b>这个构造方法，以避免混淆，从而明确使用哪个指标参数。
     *
     * @param series   K 线序列
     * @param barCount 计算周期
     */
    public StochasticRSIIndicator(BarSeries series, int barCount) {
        this(new ClosePriceIndicator(series), barCount);
    }

    /**
     * 构造方法。
     *
     * @param indicator 指标（通常为 {@link ClosePriceIndicator}）
     * @param barCount  计算周期
     */
    public StochasticRSIIndicator(Indicator<Num> indicator, int barCount) {
        this(new RSIIndicator(indicator, barCount), barCount);
    }

    /**
     * 构造方法。
     *
     * @param rsiIndicator {@link RSIIndicator}
     * @param barCount     计算周期
     */
    public StochasticRSIIndicator(RSIIndicator rsiIndicator, int barCount) {
        this(rsiIndicator, barCount, new StochasticIndicator(rsiIndicator, barCount));
    }

    private StochasticRSIIndicator(RSIIndicator rsiIndicator, int barCount, StochasticIndicator stochasticIndicator) {
        super(rsiIndicator, stochasticIndicator);
        this.indicator = rsiIndicator;
        this.barCount = barCount;
        this.stochasticIndicator = stochasticIndicator;
    }

    @Override
    protected Num calculate(int index) {
        indicator.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }
        return this.stochasticIndicator.getValue(index);
    }

    @Override
    public int getCountOfUnstableBars() {
        return this.stochasticIndicator.getCountOfUnstableBars();
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * 随机指标的零区间链在连续上涨后从保留的头部开始重建，因此每个缓存的条目都是过期的，必须被清除。
     *
     * @return {@code true}，驱逐所有缓存的条目
     */
    @Override
    protected boolean requiresFullCacheInvalidationAfterHeadAdvance() {
        return true;
    }
}
