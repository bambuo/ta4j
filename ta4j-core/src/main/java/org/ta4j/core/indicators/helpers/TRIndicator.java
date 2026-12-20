/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 真实波动指标
 *
 * <pre>
 * TrueRange = MAX(high - low, high - previousClose, previousClose - low)
 * </pre>
 */
public class TRIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> highPriceIndicator;
    private final Indicator<Num> lowPriceIndicator;
    private final Indicator<Num> closePriceIndicator;

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public TRIndicator(BarSeries series) {
        this(new HighPriceIndicator(series), new LowPriceIndicator(series), new ClosePriceIndicator(series));
    }

    /**
     * 构造方法。
     *
     * @param highPriceIndicator  高价指标
     * @param lowPriceIndicator   低价格指标
     * @param closePriceIndicator 关闭价格指标
     * @since 0.22.3
     */
    public TRIndicator(Indicator<Num> highPriceIndicator, Indicator<Num> lowPriceIndicator,
            Indicator<Num> closePriceIndicator) {
        // 所有源都被注册了：如果低源或接近源在一系列窗口起点前移后失效，那么整个缓存都必须被清除，而不仅仅是高源不稳定的部分。
        super(validatedHigh(highPriceIndicator, lowPriceIndicator, closePriceIndicator), lowPriceIndicator,
                closePriceIndicator);
        this.highPriceIndicator = highPriceIndicator;
        this.lowPriceIndicator = lowPriceIndicator;
        this.closePriceIndicator = closePriceIndicator;
    }

    private static Indicator<Num> validatedHigh(Indicator<Num> highPriceIndicator, Indicator<Num> lowPriceIndicator,
            Indicator<Num> closePriceIndicator) {
        IndicatorUtils.requireSameSeries(highPriceIndicator, lowPriceIndicator, closePriceIndicator);
        return highPriceIndicator;
    }

    @Override
    protected Num calculate(int index) {
        Num high = highPriceIndicator.getValue(index);
        Num low = lowPriceIndicator.getValue(index);
        Num previousClose = index > getBarSeries().getBeginIndex() ? closePriceIndicator.getValue(index - 1) : null;
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }

        if (Num.isNaNOrNull(high) || Num.isNaNOrNull(low)) {
            return NaN;
        }
        Num hl = high.minus(low).abs();
        if (index <= getBarSeries().getBeginIndex()) {
            return hl;
        }

        if (Num.isNaNOrNull(previousClose)) {
            return NaN;
        }
        Num hc = high.minus(previousClose).abs();
        Num cl = previousClose.minus(low).abs();
        return hl.max(hc).max(cl);

    }

    /**
     * 只有当收盘输入本身具有预热窗口时，才会包含一条额外的 K 线，因为真实波幅的计算会读取 {@code close(index - 1)}。
     */
    @Override
    public int getCountOfUnstableBars() {
        int highUnstable = highPriceIndicator.getCountOfUnstableBars();
        int lowUnstable = lowPriceIndicator.getCountOfUnstableBars();
        int closeUnstable = closePriceIndicator.getCountOfUnstableBars();
        int previousCloseUnstable = closeUnstable == 0 ? 0 : closeUnstable + 1;
        return Math.max(highUnstable, Math.max(lowUnstable, previousCloseUnstable));
    }

    /**
     * 当该指标没有显示不稳定的 K
     * 线时，第一个保留的索引值是通过之前的收盘价计算得出的，而之前的收盘价则被窗口起点前移所移除。这一单独的数据点被清除（高于该点的数据仅取决于保留的 K
     * 线），而底部波动则会被传播到那些原本会将这一无效数据视为有效基线的依赖者身上。
     *
     * @param firstRetainedIndex 可供使用的第一个序列索引
     * @return {@code firstRetainedIndex + 1} 当没有不稳定的 K 线被宣告，且源基线没有超出其默认区间时，否则采用默认下限
     */
    @Override
    protected int minimumCacheableIndexAfterHeadAdvance(int firstRetainedIndex) {
        int propagatedFloor = super.minimumCacheableIndexAfterHeadAdvance(firstRetainedIndex);
        if (propagatedFloor != Integer.MAX_VALUE && getCountOfUnstableBars() == 0) {
            long floor = (long) firstRetainedIndex + 1L;
            return floor >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) floor;
        }
        return propagatedFloor;
    }
}
