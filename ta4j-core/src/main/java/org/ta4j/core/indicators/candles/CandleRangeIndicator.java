/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * K 线图范围指标。
 *
 * <p>
 * 提供当前 K 线的全范围，即 {@code high - low}. 该数值代表 K 线图的垂直总宽度，等于形态良好的 OHLCK
 * 线中的上影线、主体部分以及下影线的总和。 价格过高或过低，无法记录或数值不明确的 K 线。{@link NaN#NaN}
 * 一个范围在有限减法溢出的情况下（例如 {@code Double.MAX_VALUE} 减去
 * {@code -Double.MAX_VALUE}），会被保留为无限大的数值，而不是被限制：其操作数是有限的，因此与由此构建的阈值进行严格比较时，结果仍然可以判定。
 * <p>
 * 这是<b>而不是</b>真实波幅：真实波幅还考虑了之前的收盘价（有关该数据，请参考 ATR 指标）。这个指标仅依赖于当前的 K 线。
 *
 * @since 0.24.2
 */
public class CandleRangeIndicator extends CachedIndicator<Num> {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public CandleRangeIndicator(BarSeries series) {
        super(series);
    }

    @Override
    protected Num calculate(int index) {
        Bar t = getBarSeries().getBar(index);
        Num high = t.getHighPrice();
        Num low = t.getLowPrice();
        if (!Num.isFinite(high) || !Num.isFinite(low)) {
            return NaN.NaN;
        }
        return high.minus(low);
    }

    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }
}
