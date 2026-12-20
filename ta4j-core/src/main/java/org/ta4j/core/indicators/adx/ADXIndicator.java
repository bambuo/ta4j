/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.adx;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.averages.MMAIndicator;
import org.ta4j.core.num.Num;

/**
 * ADX 指标。
 *
 * <p>
 * 方向性移动系统的一部分
 *
 * @see <a href=
 *      "https://www.investopedia.com/articles/trading/07/adx-trend-indicator.asp">https://www.investopedia.com/articles/trading/07/adx-trend-indicator.asp</a>
 */
public class ADXIndicator extends CachedIndicator<Num> {

    private final int diBarCount;
    private final int adxBarCount;
    private final transient DXIndicator dxIndicator;
    private final transient MMAIndicator averageDXIndicator;

    /**
     * 构造方法。
     *
     * @param series      K 线序列
     * @param diBarCount  {@link DXIndicator} 的 K 线计数
     * @param adxBarCount {@link #averageDXIndicator} 的 K 线计数
     */
    public ADXIndicator(BarSeries series, int diBarCount, int adxBarCount) {
        this(diBarCount, adxBarCount, new DXIndicator(series, diBarCount));
    }

    private ADXIndicator(int diBarCount, int adxBarCount, DXIndicator dxIndicator) {
        this(diBarCount, adxBarCount, dxIndicator, new MMAIndicator(dxIndicator, adxBarCount));
    }

    private ADXIndicator(int diBarCount, int adxBarCount, DXIndicator dxIndicator, MMAIndicator averageDXIndicator) {
        super(averageDXIndicator);
        this.diBarCount = diBarCount;
        this.adxBarCount = adxBarCount;
        this.dxIndicator = dxIndicator;
        this.averageDXIndicator = averageDXIndicator;
    }

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount {@link DXIndicator} 和 {@link #averageDXIndicator} 的 K 线计数
     */
    public ADXIndicator(BarSeries series, int barCount) {
        this(series, barCount, barCount);
    }

    @Override
    protected Num calculate(int index) {
        // 外部平均值显示的不是 DX，而其自身的链正在预热中。
        dxIndicator.getValue(index);
        return averageDXIndicator.getValue(index);
    }

    @Override
    public int getCountOfUnstableBars() {
        return dxIndicator.getCountOfUnstableBars() + averageDXIndicator.getCountOfUnstableBars();
    }

    /**
     * @return {@code true}，因为 Wilder 平均法保留了完整历史状态
     * @since 0.27.1
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " diBarCount: " + diBarCount + " adxBarCount: " + adxBarCount;
    }
}
