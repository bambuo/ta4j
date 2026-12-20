/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.adx;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * DX 指标。
 *
 * <p>
 * 方向性移动系统的一部分
 */
public class DXIndicator extends CachedIndicator<Num> {

    private final int barCount;
    private final transient PlusDIIndicator plusDIIndicator;
    private final transient MinusDIIndicator minusDIIndicator;

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount {@link #plusDIIndicator} 和 {@link #minusDIIndicator} 的 K 线计数
     */
    public DXIndicator(BarSeries series, int barCount) {
        this(barCount, new PlusDIIndicator(series, barCount), new MinusDIIndicator(series, barCount));
    }

    private DXIndicator(int barCount, PlusDIIndicator plusDIIndicator, MinusDIIndicator minusDIIndicator) {
        super(plusDIIndicator, minusDIIndicator);
        this.barCount = barCount;
        this.plusDIIndicator = plusDIIndicator;
        this.minusDIIndicator = minusDIIndicator;
    }

    @Override
    protected Num calculate(int index) {
        Num pdiValue = plusDIIndicator.getValue(index);
        Num mdiValue = minusDIIndicator.getValue(index);
        final var sum = pdiValue.plus(mdiValue);
        if (sum.equals(getBarSeries().numFactory().zero())) {
            return getBarSeries().numFactory().zero();
        }
        return pdiValue.minus(mdiValue).abs().dividedBy(sum).multipliedBy(getBarSeries().numFactory().hundred());
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(plusDIIndicator.getCountOfUnstableBars(), minusDIIndicator.getCountOfUnstableBars());
    }

    /**
     * @return {@code true}，因为两个方向指数都保持 Wilder 的状态
     * @since 0.27.1
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }
}
