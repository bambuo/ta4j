/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.volume;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 移动成交量加权平均价格（MVWAP）指标。
 *
 * @see <a href=
 *      "http://www.investopedia.com/articles/trading/11/trading-with-vwap-mvwap.asp">
 *      http://www.investopedia.com/articles/trading/11/trading-with-vwap-mvwap.asp</a>
 */
public class MVWAPIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> vwap;
    private final int barCount;
    private final transient Indicator<Num> sma;

    /**
     * 构造方法。
     *
     * @param vwap     虚拟看跌期权
     * @param barCount 计算周期
     */
    public MVWAPIndicator(VWAPIndicator vwap, int barCount) {
        super(vwap);
        this.vwap = vwap;
        this.barCount = barCount;
        this.sma = new SMAIndicator(vwap, barCount);
    }

    /**
     * 在请求的索引处计算指标值。
     */
    @Override
    protected Num calculate(int index) {
        if (index < getBarSeries().getBeginIndex() + getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        Num value = sma.getValue(index);
        return Num.isNaNOrNull(value) ? NaN.NaN : value;
    }

    /**
     * 返回在数值变得可靠之前所需的不稳定 K 线的数量。
     */
    @Override
    public int getCountOfUnstableBars() {
        return sma.getCountOfUnstableBars();
    }
}
