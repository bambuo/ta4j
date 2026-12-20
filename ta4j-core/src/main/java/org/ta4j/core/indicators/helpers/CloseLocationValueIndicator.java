/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 关闭位置值（CLV）指标。
 *
 * <p>
 * {@code CLV = ((close - low) - (high - close)) / (high - low)}，从
 * {@code -1}（低开）到 {@code 1}（高开）。 一个没有区间的 K 线（{@code high == low}）会返回
 * {@code 0}：其收盘价既不在中点以上，也不在中点以下，因此该 K 线不会为
 * {@link org.ta4j.core.indicators.volume.AccumulationDistributionIndicator} 和
 * {@link org.ta4j.core.indicators.volume.ChaikinMoneyFlowIndicator} 增加任何资金流量，就像
 * TA-Lib 的 {@code AD} 模型所描述的那样。 未定义或无限的价格返回 {@code NaN}，同样适用于溢出结果、中间结果或无法由活跃
 * {@code MathContext} 表示的商（例如： {@code UNLIMITED}，或者
 * {@code RoundingMode.UNNECESSARY}，在需要四舍五入的情况下。
 *
 * @see <a href="http://www.investopedia.com/terms/c/close_location_value.asp">
 *      http://www.investopedia.com/terms/c/close_location_value.asp</a>
 */
public class CloseLocationValueIndicator extends CachedIndicator<Num> {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public CloseLocationValueIndicator(BarSeries series) {
        super(series);
    }

    @Override
    protected Num calculate(int index) {
        final Bar bar = getBarSeries().getBar(index);
        final Num low = bar.getLowPrice();
        final Num high = bar.getHighPrice();
        final Num close = bar.getClosePrice();

        // 数字 isFinite 也捕获了原始的双精度数 NaN，而 DoubleNum 的无穷大值则被 isNaN()标记为错误
        if (!Num.isFinite(high) || !Num.isFinite(low) || !Num.isFinite(close)) {
            return NaN.NaN;
        }
        try {
            final Num diffHighLow = high.minus(low);
            if (!Num.isFinite(diffHighLow)) {
                return NaN.NaN;
            }
            if (diffHighLow.isZero()) {
                return getBarSeries().numFactory().zero();
            }
            final Num clv = ((close.minus(low)).minus(high.minus(close))).dividedBy(diffHighLow);
            return Num.isFinite(clv) ? clv : NaN.NaN;
        } catch (ArithmeticException unrepresentable) {
            // 活跃的 MathContext 不能表示中间结果或最终结果，例如在 RoundingMode 下为无限循环小数或四舍五入的差值。
            return NaN.NaN;
        }
    }

    /** @return {@code 0} */
    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }
}
